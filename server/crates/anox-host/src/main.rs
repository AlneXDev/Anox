//! Anox host.
//!
//! Phase 1: the cursor actually moves.
//! - control plane: length-prefixed JSON over TCP, pairing with a code + P-256 ECDH
//! - input plane: AES-256-GCM sealed UDP packets, replay-protected, injected via SendInput
//! - discovery and TLS pinning arrive with QR pairing (see docs/protocol.md)

use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::net::{IpAddr, SocketAddr, UdpSocket};
use std::path::{Path, PathBuf};
use std::process::ExitCode;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use anyhow::{Context, Result, bail};
use base64::Engine;
use base64::engine::general_purpose::STANDARD as BASE64;
use clap::Parser;
use anox_input::InputEvent;
use anox_net::discovery::MdnsAdvertiser;
use anox_net::protocol::{
    self, AppEntrySpec, AudioSessionSpec, ClientFrame, GamepadMode, MediaSessionSpec, MonitorSpec,
    ServerFrame, ZoomMode, ZoomPhase,
};
use anox_net::{ControlServer, DEFAULT_PORT};
use anox_platform::gamepad::{GamepadEngine, GamepadProfile, PadInput, is_vigem_available};
use anox_platform::input::{
    Injector, KeyInjector, ZoomInjector, ZoomMode as PlatformZoomMode,
    ZoomPhase as PlatformZoomPhase, cursor_position, set_cursor_position,
};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::sync::{Notify, mpsc};
use tracing::{debug, info, warn};
use tracing_subscriber::EnvFilter;

mod actions;
mod bluetooth;
mod clipboard_sync;
mod foreground_sync;
mod input_plane;
mod ipc_server;
mod session;
mod tray;

use clipboard_sync::Hub;
use foreground_sync::Hub as ForegroundHub;
use session::HostState;

#[derive(Debug, Parser)]
#[command(name = "anox-host", version, about = "Anox — Windows host")]
struct Args {
    /// Run without the tray icon (pure headless server).
    #[arg(long)]
    headless: bool,

    /// Launch the `anox-app` Control Center window immediately alongside the daemon.
    #[arg(long)]
    open_ui: bool,

    /// Control-plane port. The UDP input plane uses the next port up.
    #[arg(long, default_value_t = DEFAULT_PORT)]
    port: u16,

    /// Name shown on the phone's device list.
    #[arg(long, default_value = "Anox Host")]
    name: String,

    /// Fixed pair code. Without this, a fresh code is generated on every start.
    #[arg(long)]
    pair_code: Option<String>,

    /// Disable clipboard sharing entirely: neither direction can touch the PC clipboard.
    #[arg(long)]
    no_clipboard: bool,

    /// Permit `shell` actions from the phone, which run as `cmd /C <command>`.
    /// Off by default: a paired client must not get an arbitrary shell otherwise.
    #[arg(long)]
    allow_shell: bool,

    /// Move the cursor in a square and put it back, to prove injection works on this
    /// machine. Harmless: it restores the original position.
    #[arg(long)]
    selftest: bool,

    /// Add Windows Firewall inbound rules for the control (TCP) and input (UDP) ports
    /// and exit. Requires an elevated terminal.
    #[arg(long)]
    install_firewall: bool,
}

fn main() -> Result<ExitCode> {
    anox_platform::enable_per_monitor_dpi();
    let args = Args::parse();

    tracing_subscriber::fmt()
        .with_env_filter(
            EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info")),
        )
        .with_target(false)
        .init();

    info!(version = env!("CARGO_PKG_VERSION"), name = %args.name, "anox-host starting");
    if args.allow_shell {
        warn!("shell actions enabled by --allow-shell");
    }

    if args.selftest {
        return run_selftest();
    }

    if args.install_firewall {
        return install_firewall_rules(args.port);
    }

    let headless = args.headless;
    let open_ui = args.open_ui;
    let shutdown = Arc::new(Notify::new());
    let shutdown_flag = Arc::new(AtomicBool::new(false));
    if headless {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .context("building tokio runtime")?;
        return rt.block_on(run_server(args, shutdown, shutdown_flag, None));
    }

    let shutdown_bg = Arc::clone(&shutdown);
    let shutdown_flag_bg = Arc::clone(&shutdown_flag);
    let (ready_tx, ready_rx) = std::sync::mpsc::channel::<Result<tray::HostUiInfo>>();

    let server_thread = std::thread::Builder::new()
        .name("anox-server".into())
        .spawn(move || -> Result<ExitCode> {
            let rt = tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .context("building tokio runtime")?;
            rt.block_on(run_server(args, shutdown_bg, shutdown_flag_bg, Some(ready_tx)))
        })
        .context("spawning server thread")?;

    let ui_info = ready_rx
        .recv()
        .context("server thread exited before initialization")??;

    if open_ui {
        tray::launch_dashboard_app();
    }

    let ui_result = tray::run_lightweight_tray(ui_info);
    shutdown_flag.store(true, Ordering::Release);
    shutdown.notify_waiters();

    let server_result = server_thread
        .join()
        .map_err(|_| anyhow::anyhow!("server thread panicked"))?;

    ui_result?;
    server_result
}

async fn run_server(
    args: Args,
    shutdown: Arc<Notify>,
    shutdown_flag: Arc<AtomicBool>,
    ready_tx: Option<std::sync::mpsc::Sender<Result<tray::HostUiInfo>>>,
) -> Result<ExitCode> {
    let init = init_server(&args).await;
    let (state, monitors, mac_address, clipboard, foreground, server, addr, input_port, _mdns) =
        match init {
            Ok(parts) => parts,
            Err(err) => {
                let msg = format!("{err:#}");
                if let Some(tx) = ready_tx {
                    let _ = tx.send(Err(anyhow::anyhow!(msg.clone())));
                }
                bail!("{msg}");
            }
        };

    let lan_ip = match local_ipv4() {
        Some(ip) => ip.to_string(),
        None => addr.ip().to_string(),
    };
    let initial_code = state.pair_code();
    let pair_uri = build_pair_uri(&lan_ip, addr.port(), &initial_code, state.pin(), &args.name);
    print_banner(&lan_ip, &addr, input_port, &initial_code, state.pin(), &args.name, &pair_uri);
    info!(%addr, input_port, "control plane listening");

    // Unadorned line so scripts and the Phase 0 acceptance check can grep it.
    println!("anox-host listening on {addr}");

    let bt_ctx = SessionContext {
        state: Arc::clone(&state),
        monitors: Arc::clone(&monitors),
        mac_address: mac_address.clone(),
        clipboard: Arc::clone(&clipboard),
        foreground: Arc::clone(&foreground),
        allow_shell: args.allow_shell,
    };
    let _bt = bluetooth::start(tokio::runtime::Handle::current(), bt_ctx);

    let _ipc_guard = ipc_server::start(Arc::new(ipc_server::IpcContext {
        state: Arc::clone(&state),
        clipboard: Arc::clone(&clipboard),
        foreground: Arc::clone(&foreground),
        lan_ip: lan_ip.clone(),
        control_addr: addr,
        bt_active: _bt.is_some(),
        allow_shell: args.allow_shell,
        shutdown: Arc::clone(&shutdown),
        shutdown_flag: Arc::clone(&shutdown_flag),
    }))
    .await?;

    if let Some(tx) = ready_tx {
        let _ = tx.send(Ok(tray::HostUiInfo {
            state: Arc::clone(&state),
            control_addr: addr,
            lan_ip,
            shutdown: Arc::clone(&shutdown),
            shutdown_flag: Arc::clone(&shutdown_flag),
        }));
    }

    loop {
        if shutdown_flag.load(Ordering::Acquire) {
            break;
        }
        tokio::select! {
            accepted = server.accept() => {
                match accepted {
                    Ok((stream, peer)) => {
                        let ctx = SessionContext {
                            state: Arc::clone(&state),
                            monitors: Arc::clone(&monitors),
                            mac_address: mac_address.clone(),
                            clipboard: Arc::clone(&clipboard),
                            foreground: Arc::clone(&foreground),
                            allow_shell: args.allow_shell,
                        };
                        tokio::spawn(async move {
                            let (rx, tx) = stream.into_split();
                            let ip = peer.ip();
                            let label = ip.to_string();
                            if let Err(err) = handle_client(rx, tx, ip, label, ctx).await {
                                debug!(%peer, %err, "client session ended");
                            }
                        });
                    }
                    Err(err) => warn!(%err, "accept failed"),
                }
            }
            _ = tokio::signal::ctrl_c() => {
                info!("shutdown requested");
                shutdown_flag.store(true, Ordering::Release);
                shutdown.notify_waiters();
                break;
            }
            _ = shutdown.notified() => {
                info!("shutdown signal received");
                shutdown_flag.store(true, Ordering::Release);
                break;
            }
        }
    }

    Ok(ExitCode::SUCCESS)
}

#[allow(clippy::type_complexity)]
async fn init_server(
    args: &Args,
) -> Result<(
    Arc<HostState>,
    Arc<Vec<MonitorSpec>>,
    Option<String>,
    Arc<Hub>,
    Arc<ForegroundHub>,
    ControlServer,
    SocketAddr,
    u16,
    Option<MdnsAdvertiser>,
)> {
    let monitors = anox_platform::monitors();
    if let Some(bounds) = anox_platform::virtual_bounds() {
        info!(
            x = bounds.0,
            y = bounds.1,
            w = bounds.2,
            h = bounds.3,
            "virtual desktop"
        );
    }
    for monitor in &monitors {
        info!(%monitor, "display");
    }
    let mac_address = anox_platform::primary_mac_address();
    let monitor_list = Arc::new(
        monitors
            .iter()
            .map(|m| MonitorSpec {
                x: m.x,
                y: m.y,
                width: m.width,
                height: m.height,
                primary: m.primary,
            })
            .collect::<Vec<_>>(),
    );
    if monitors.is_empty() {
        warn!("no displays detected — input injection will be useless");
    }

    let input_port = args.port.checked_add(1).context("port overflow")?;
    let state = Arc::new(
        HostState::new(args.name.clone(), input_port, args.pair_code.clone())
            .context("initialising host state")?,
    );

    input_plane::spawn(Arc::clone(&state), input_port).context("binding the input plane")?;

    let clipboard = Hub::start(!args.no_clipboard);
    let foreground = ForegroundHub::start();

    let server = ControlServer::bind(args.port)
        .await
        .with_context(|| format!("binding control port {}", args.port))?;
    let addr = server.local_addr()?;

    let mdns = match MdnsAdvertiser::start(
        &args.name,
        addr.port(),
        input_port,
        state.pin(),
        protocol::PROTOCOL_VERSION,
        local_ipv4(),
    ) {
        Ok(advertiser) => Some(advertiser),
        Err(err) => {
            warn!(%err, "mDNS advertisement unavailable");
            None
        }
    };

    Ok((
        state,
        monitor_list,
        mac_address,
        clipboard,
        foreground,
        server,
        addr,
        input_port,
        mdns,
    ))
}

pub(crate) fn build_pair_uri(ip: &str, port: u16, pair_code: &str, pin: &str, name: &str) -> String {
    format!(
        "anox://pair?host={ip}&port={port}&code={pair_code}&pin={pin}&name={}",
        url_encode_component(name),
    )
}

fn print_banner(
    ip: &str,
    addr: &SocketAddr,
    input_port: u16,
    pair_code: &str,
    pin: &str,
    name: &str,
    pair_uri: &str,
) {
    let host = format!("{ip}:{}", addr.port());
    let short_pin = &pin[..pin.len().min(12)];

    println!();
    println!("  +---------------------------------------------");
    println!("  |  Anox  ·  {name}");
    println!("  |  host    {host}");
    println!("  |  input   udp 0.0.0.0:{input_port}");
    println!("  |  code    {pair_code}");
    println!("  |  pin     {short_pin}...");
    println!("  |  uri     {pair_uri}");
    println!("  +---------------------------------------------");
    println!();
}

fn url_encode_component(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for b in value.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            use std::fmt::Write as _;
            let _ = write!(out, "%{b:02X}");
        }
    }
    out
}

/// Best-effort LAN address. `connect` on a UDP socket sends no packets; it just asks the
/// routing table which local address would be used.
fn local_ipv4() -> Option<IpAddr> {
    let socket = UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect("8.8.8.8:80").ok()?;
    socket.local_addr().ok().map(|addr| addr.ip())
}

async fn read_frame<R: AsyncRead + Unpin>(stream: &mut R) -> Result<Option<ClientFrame>> {
    let mut len_bytes = [0u8; 4];
    match stream.read_exact(&mut len_bytes).await {
        Ok(_) => {}
        Err(err) if err.kind() == std::io::ErrorKind::UnexpectedEof => return Ok(None),
        Err(err) => return Err(err.into()),
    }

    let len = u32::from_be_bytes(len_bytes) as usize;
    if len == 0 || len > protocol::MAX_FRAME_BYTES {
        bail!("rejecting frame of {len} bytes");
    }

    let mut buf = vec![0u8; len];
    stream.read_exact(&mut buf).await?;
    Ok(Some(
        serde_json::from_slice(&buf).context("decoding client frame")?,
    ))
}

async fn write_frame<W: AsyncWrite + Unpin>(stream: &mut W, frame: &ServerFrame) -> Result<()> {
    let payload = serde_json::to_vec(frame)?;
    stream
        .write_all(&(payload.len() as u32).to_be_bytes())
        .await?;
    stream.write_all(&payload).await?;
    stream.flush().await?;
    Ok(())
}

#[derive(Clone)]
pub(crate) struct SessionContext {
    pub(crate) state: Arc<HostState>,
    monitors: Arc<Vec<MonitorSpec>>,
    mac_address: Option<String>,
    clipboard: Arc<Hub>,
    foreground: Arc<ForegroundHub>,
    allow_shell: bool,
}

pub(crate) async fn handle_client<R, W>(
    mut reader: R,
    mut writer: W,
    peer_ip: IpAddr,
    peer_label: String,
    ctx: SessionContext,
) -> Result<()>
where
    R: AsyncRead + Unpin + Send + 'static,
    W: AsyncWrite + Unpin + Send + 'static,
{
    let SessionContext {
        state,
        monitors: monitor_list,
        mac_address,
        clipboard,
        foreground,
        allow_shell,
    } = ctx;
    let monitors = monitor_list.len();
    let peer = peer_label;
    // Reads and writes are split because the session must react to two independent sources:
    // this client's frames and the host's clipboard. A `select!` over a direct `read_frame`
    // would cancel a partially-read frame and corrupt the stream; the reader task owns the
    // read half, and the loop only ever waits on channel receipts.
    let (frames_tx, mut frames_rx) = mpsc::channel::<Option<ClientFrame>>(16);

    let reader_task = tokio::spawn(async move {
        loop {
            match read_frame(&mut reader).await {
                Ok(Some(frame)) => {
                    if frames_tx.send(Some(frame)).await.is_err() {
                        break;
                    }
                }
                Ok(None) => {
                    let _ = frames_tx.send(None).await;
                    break;
                }
                Err(err) => {
                    debug!(%err, "control read ended");
                    let _ = frames_tx.send(None).await;
                    break;
                }
            }
        }
    });

    // Chords are atomic, so nothing is normally left down; the injector still owns the
    // gesture so a future press/release keyboard can release everything on disconnect.
    let mut keyboard = KeyInjector::new();
    let mut zoom = ZoomInjector::new();
    let mut gamepad = GamepadEngine::new();
    let mut touch_guard = ScreenTouchGuard {
        injector: Injector::new(),
        state: anox_platform::screen::ScreenTouchState::default(),
    };
    let mut touch_monitors = anox_platform::monitors();
    let (input_focus_tx, mut input_focus_rx) = mpsc::channel::<bool>(4);
    let input_probe_gen = Arc::new(std::sync::atomic::AtomicU64::new(0));
    let mut cam_interval = tokio::time::interval(Duration::from_millis(16));
    cam_interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
    let mut gamepad_cam_active = false;
    let mut screen_streaming_active = false;
    let mut active_screen_rev: u64 = 0;

    let screen_state = Arc::new((
        std::sync::Mutex::new(ScreenStreamCfg::default()),
        std::sync::Condvar::new(),
    ));
    let (screen_tx, mut screen_rx) =
        mpsc::channel::<(anox_platform::screen::CapturedScreen, u32, u64)>(1);
    let screen_state_bg = Arc::clone(&screen_state);
    let screen_thread = std::thread::Builder::new()
        .name("anox-screen".into())
        .spawn(move || {
            let (cfg_lock, cvar) = &*screen_state_bg;
            let mut capturer: Option<anox_platform::screen::ScreenCapturer> = None;
            let mut seq: u32 = 0;
            loop {
                let cfg = {
                    let mut guard = match cfg_lock.lock() {
                        Ok(g) => g,
                        Err(_) => break,
                    };
                    while !guard.active && !guard.stop {
                        capturer = None;
                        guard = match cvar.wait(guard) {
                            Ok(g) => g,
                            Err(_) => return,
                        };
                    }
                    if guard.stop {
                        break;
                    }
                    *guard
                };

                // Keep only one frame ahead of the writer on a slow link.
                let frame_start = std::time::Instant::now();
                let permit = match screen_tx.try_reserve() {
                    Ok(p) => p,
                    Err(tokio::sync::mpsc::error::TrySendError::Closed(_)) => break,
                    Err(tokio::sync::mpsc::error::TrySendError::Full(_)) => {
                        std::thread::sleep(Duration::from_millis(4));
                        continue;
                    }
                };

                if capturer.is_none() {
                    match anox_platform::screen::ScreenCapturer::new() {
                        Ok(c) => capturer = Some(c),
                        Err(err) => {
                            drop(permit);
                            debug!(%err, "screen capturer init failed");
                            std::thread::sleep(Duration::from_millis(200));
                            continue;
                        }
                    }
                }

                let cap_res = capturer.as_mut().and_then(|c| {
                    c.capture_if_changed(cfg.monitor_index, cfg.max_width, cfg.quality, cfg.revision)
                        .ok()
                        .flatten()
                });

                if let Some(frame) = cap_res {
                    seq = seq.wrapping_add(1);
                    permit.send((frame, seq, cfg.revision));
                } else {
                    drop(permit);
                }

                let frame_budget = Duration::from_secs(1) / u32::from(cfg.fps.clamp(4, 60));
                if let Some(remaining) = frame_budget.checked_sub(frame_start.elapsed())
                    && !remaining.is_zero()
                    && let Ok(guard) = cfg_lock.lock()
                    && guard.active
                    && !guard.stop
                    && guard.revision == cfg.revision
                {
                    let _ = cvar.wait_timeout(guard, remaining);
                }
            }
        })
        .ok();
    let mut screen_packet_buf: Vec<u8> = Vec::with_capacity(128 * 1024);
    let mut screen_guard = ScreenWorkerGuard {
        state: Arc::clone(&screen_state),
    };

    let mut peer_guard = PeerGuard {
        state: Arc::clone(&state),
        session_gen: 0,
    };

    let mut clipboard_tick = clipboard.subscribe();
    let mut clipboard_live = clipboard.enabled();
    let mut last_clip: Option<String> = None;

    let mut foreground_tick = foreground.subscribe();
    let mut foreground_live = true;
    let mut current_foreground_exe = foreground.latest().map(|app| app.exe);
    let mut incoming_transfers: HashMap<String, IncomingTransfer> = HashMap::new();

    loop {
        tokio::select! {
            biased;

            frame = frames_rx.recv() => {
                // Prioritize incoming input/stop commands ahead of screen frame writes
                let Some(Some(frame)) = frame else {
                    break;
                };

                let reply = match frame {
                    ClientFrame::Hello {
                        device_name,
                        app_version,
                        protocol: theirs,
                    } => {
                        if theirs != protocol::PROTOCOL_VERSION {
                            warn!(%peer, theirs, ours = protocol::PROTOCOL_VERSION, "protocol mismatch");
                        }
                        info!(%peer, %device_name, %app_version, "client connected");
                        Some(ServerFrame::HelloAck {
                            host_name: state.host_name.clone(),
                            host_version: env!("CARGO_PKG_VERSION").into(),
                            protocol: protocol::PROTOCOL_VERSION,
                            monitors,
                            monitor_list: (*monitor_list).clone(),
                            vigem_available: is_vigem_available(),
                        })
                    }
                    ClientFrame::PairRequest {
                        code,
                        pubkey,
                        device_id,
                        trust_token,
                        remember,
                    } => match state.pair(
                        peer_ip,
                        &code,
                        &pubkey,
                        device_id.as_deref(),
                        trust_token.as_deref(),
                        remember,
                    ) {
                        Ok(grant) => {
                            info!(%peer, "paired — input keys installed");
                            peer_guard.session_gen = state.claim_peer_session(peer.clone());
                            Some(ServerFrame::PairOk {
                                host_name: state.host_name.clone(),
                                host_pubkey: grant.host_pubkey,
                                salt: grant.salt_b64,
                                nonce_prefix: grant.nonce_prefix,
                                input_port: state.input_port,
                                monitors,
                                host_pin: Some(grant.host_pin),
                                trust_token: grant.trust_token,
                                mac_address: mac_address.clone(),
                                monitor_list: (*monitor_list).clone(),
                                vigem_available: is_vigem_available(),
                            })
                        }
                        Err(message) => {
                            warn!(%peer, %message, "pairing refused");
                            Some(ServerFrame::PairError { message })
                        }
                    },
                    ClientFrame::Ping { ts_us } => Some(ServerFrame::Pong { ts_us }),
                    ClientFrame::KeyChord { keys } => {
                        // A chord is a handful of keys. Anything larger is a malformed
                        // client or a peer trying to make the host emit thousands of
                        // events in one frame.
                        if keys.is_empty() || keys.len() > 8 {
                            warn!(%peer, keys = keys.len(), "rejecting malformed chord");
                        } else {
                            let strokes: Vec<(u16, bool)> = keys
                                .iter()
                                .map(|key| (key.scancode, key.extended))
                                .collect();
                            let emitted = keyboard.chord(&strokes);
                            debug!(
                                %peer,
                                keys = strokes.len(),
                                emitted,
                                scancodes = ?strokes,
                                "key chord"
                            );
                        }
                        // TCP is already reliable; there is nothing useful to say back.
                        None
                    }
                    ClientFrame::RunActions { id, actions } => {
                        // One batch, one ack — including on the first refusal. `run`
                        // validates the whole batch before any action has side effects.
                        let outcome = crate::actions::run(&actions, allow_shell, &mut keyboard).await;
                        debug!(%peer, id, ok = outcome.ok, ?outcome.message, "run actions");
                        Some(ServerFrame::ActionAck {
                            id,
                            ok: outcome.ok,
                            message: outcome.message,
                        })
                    }
                    ClientFrame::Zoom { phase, delta, mode } => {
                        debug!(%peer, ?phase, delta, ?mode, "zoom");
                        let p_phase = match phase {
                            ZoomPhase::Begin => PlatformZoomPhase::Begin,
                            ZoomPhase::Update => PlatformZoomPhase::Update,
                            ZoomPhase::End => PlatformZoomPhase::End,
                        };
                        let p_mode = match mode {
                            ZoomMode::Auto => PlatformZoomMode::Auto,
                            ZoomMode::Touch => PlatformZoomMode::Touch,
                            ZoomMode::CtrlWheel => PlatformZoomMode::CtrlWheel,
                        };
                        zoom.handle(p_phase, delta, p_mode, current_foreground_exe.as_deref());
                        None
                    }
                    ClientFrame::InsertText { text } => {
                        if text.len() > protocol::MAX_TEXT_BYTES {
                            warn!(%peer, bytes = text.len(), "rejecting oversized text");
                            Some(ServerFrame::Error {
                                message: "text frame too large".into(),
                            })
                        } else {
                            let emitted = keyboard.type_text(&text);
                            debug!(
                                %peer,
                                chars = text.chars().count(),
                                emitted,
                                "inserted text"
                            );
                            None
                        }
                    }
                    ClientFrame::ClipboardPaste { text } => {
                        if text.len() > protocol::MAX_TEXT_BYTES {
                            warn!(%peer, bytes = text.len(), "rejecting oversized clipboard");
                            Some(ServerFrame::Error {
                                message: "clipboard frame too large".into(),
                            })
                        } else {
                            match clipboard.set_from_phone(&text) {
                                Ok(()) => {
                                    // Set and paste in one handler: the clipboard write is
                                    // synchronous, so Ctrl+V cannot land on the old contents.
                                    let emitted = keyboard.chord(&[(0x1D, false), (0x2F, false)]);
                                    debug!(
                                        %peer,
                                        chars = text.chars().count(),
                                        emitted,
                                        "clipboard pasted"
                                    );
                                    last_clip = Some(text);
                                    Some(ServerFrame::ClipboardAck)
                                }
                                Err(message) => {
                                    warn!(%peer, %message, "clipboard paste refused");
                                    Some(ServerFrame::Error { message })
                                }
                            }
                        }
                    }
                    ClientFrame::ClipboardPush { text } => {
                        if text.len() > protocol::MAX_TEXT_BYTES {
                            warn!(%peer, bytes = text.len(), "rejecting oversized clipboard");
                            Some(ServerFrame::Error {
                                message: "clipboard frame too large".into(),
                            })
                        } else {
                            match clipboard.set_from_phone(&text) {
                                Ok(()) => {
                                    debug!(%peer, chars = text.chars().count(), "clipboard written");
                                    // The phone already has this text; remember it so the
                                    // watcher does not send it straight back.
                                    last_clip = Some(text);
                                    Some(ServerFrame::ClipboardAck)
                                }
                                Err(message) => {
                                    warn!(%peer, %message, "clipboard write refused");
                                    Some(ServerFrame::Error { message })
                                }
                            }
                        }
                    }
                    ClientFrame::ClipboardRequest => {
                        let text = clipboard.current();
                        if last_clip.is_none() {
                            last_clip = text.clone();
                        }
                        Some(ServerFrame::ClipboardSync { text })
                    }
                    ClientFrame::MediaSessionRequest { session_id } => {
                        let snap = tokio::task::spawn_blocking(move || {
                            anox_platform::media::current_snapshot(session_id.as_deref())
                        })
                        .await
                        .ok()
                        .unwrap_or_default();
                        Some(media_snapshot_frame(snap))
                    }
                    ClientFrame::MediaTransport {
                        command,
                        session_id,
                    } => {
                        let snap = tokio::task::spawn_blocking(move || {
                            let target = session_id.as_deref();
                            anox_platform::media::transport(&command, target);
                            anox_platform::media::current_snapshot(target)
                        })
                        .await
                        .ok()
                        .unwrap_or_default();
                        Some(media_snapshot_frame(snap))
                    }
                    ClientFrame::MediaSeek {
                        position_ms,
                        session_id,
                    } => {
                        let snap = tokio::task::spawn_blocking(move || {
                            let target = session_id.as_deref();
                            anox_platform::media::seek(position_ms, target);
                            anox_platform::media::current_snapshot(target)
                        })
                        .await
                        .ok()
                        .unwrap_or_default();
                        Some(media_snapshot_frame(snap))
                    }
                    ClientFrame::AudioListRequest => {
                        let sessions = tokio::task::spawn_blocking(anox_platform::audio::list_sessions)
                            .await
                            .unwrap_or_default()
                            .into_iter()
                            .map(|s| AudioSessionSpec {
                                pid: s.pid,
                                name: s.name,
                                exe: s.exe,
                                volume: s.volume,
                                muted: s.muted,
                                is_master: s.is_master,
                            })
                            .collect();
                        Some(ServerFrame::AudioSessions { sessions })
                    }
                    ClientFrame::AudioSetVolume { pid, volume } => {
                        let _ = tokio::task::spawn_blocking(move || {
                            anox_platform::audio::set_volume(pid, volume);
                        })
                        .await;
                        None
                    }
                    ClientFrame::AudioSetMute { pid, muted } => {
                        let _ = tokio::task::spawn_blocking(move || {
                            anox_platform::audio::set_mute(pid, muted);
                        })
                        .await;
                        None
                    }
                    ClientFrame::AppListRequest => {
                        let apps = tokio::task::spawn_blocking(anox_platform::apps::list_apps)
                            .await
                            .unwrap_or_default()
                            .into_iter()
                            .map(|a| AppEntrySpec {
                                name: a.name,
                                exe: a.exe,
                                path: a.path,
                                pid: a.pid,
                                running: a.running,
                                background: a.background,
                                focused: a.focused,
                                title: a.title,
                                icon_b64: a.icon_b64,
                            })
                            .collect();
                        Some(ServerFrame::AppList { apps })
                    }
                    ClientFrame::AppAction { action, pid, path } => {
                        let _ = tokio::task::spawn_blocking(move || match action.as_str() {
                            "focus" => {
                                if let Some(pid) = pid {
                                    anox_platform::apps::focus_pid(pid);
                                }
                            }
                            "maximize" => {
                                if let Some(pid) = pid {
                                    anox_platform::apps::maximize_pid(pid);
                                }
                            }
                            "close" => {
                                if let Some(pid) = pid {
                                    anox_platform::apps::close_pid(pid);
                                }
                            }
                            "end" => {
                                if let Some(pid) = pid {
                                    anox_platform::apps::end_pid(pid);
                                }
                            }
                            "launch" => {
                                if let Some(path) = path {
                                    anox_platform::apps::launch_path(&path);
                                }
                            }
                            _ => {}
                        })
                        .await;
                        None
                    }
                    ClientFrame::ClipboardImageRequest => {
                        if !clipboard.enabled() {
                            Some(ServerFrame::ClipboardImageSync { png_b64: None })
                        } else {
                            let png_b64 = tokio::task::spawn_blocking(|| {
                                match anox_platform::clipboard::image_snapshot() {
                                    anox_platform::clipboard::ImageSnapshot::Png(bytes) => {
                                        Some(BASE64.encode(bytes))
                                    }
                                    _ => None,
                                }
                            })
                            .await
                            .ok()
                            .flatten();
                            Some(ServerFrame::ClipboardImageSync { png_b64 })
                        }
                    }
                    ClientFrame::ClipboardImagePush { png_b64 } => {
                        if !clipboard.enabled() {
                            Some(ServerFrame::Error {
                                message: "clipboard sharing is disabled on the host".into(),
                            })
                        } else {
                            let res = tokio::task::spawn_blocking(move || {
                                match BASE64.decode(png_b64.trim()) {
                                    Ok(bytes) => anox_platform::clipboard::set_image_png(&bytes),
                                    Err(_) => Err("invalid base64 image".into()),
                                }
                            })
                            .await
                            .unwrap_or_else(|e| Err(format!("image task failed: {e}")));
                            match res {
                                Ok(()) => Some(ServerFrame::ClipboardAck),
                                Err(message) => Some(ServerFrame::Error { message }),
                            }
                        }
                    }
                    ClientFrame::MonitorJump { x, y } => {
                        set_cursor_position(x, y);
                        None
                    }
                    ClientFrame::SetEdgeWrap { enabled } => {
                        state.set_edge_wrap(enabled);
                        None
                    }
                    ClientFrame::PowerAction { action } => {
                        let res = tokio::task::spawn_blocking(move || {
                            anox_platform::power::execute(&action)
                        })
                        .await
                        .unwrap_or_else(|e| Err(format!("power task failed: {e}")));
                        match res {
                            Ok(()) => None,
                            Err(message) => Some(ServerFrame::Error { message }),
                        }
                    }
                    ClientFrame::FileTransferStart { id, name, size } => {
                        if size > MAX_TRANSFER_BYTES {
                            Some(ServerFrame::FileTransferAck {
                                id,
                                ok: false,
                                saved_path: None,
                                message: Some(format!("file exceeds {} MB limit", MAX_TRANSFER_BYTES / (1024 * 1024))),
                            })
                        } else if incoming_transfers.contains_key(&id) || incoming_transfers.len() >= 4 {
                            Some(ServerFrame::FileTransferAck {
                                id,
                                ok: false,
                                saved_path: None,
                                message: Some("too many active transfers or duplicate id".into()),
                            })
                        } else {
                            match begin_incoming_transfer(&name) {
                                Ok(transfer) => {
                                    incoming_transfers.insert(id, transfer);
                                    None
                                }
                                Err(message) => Some(ServerFrame::FileTransferAck {
                                    id,
                                    ok: false,
                                    saved_path: None,
                                    message: Some(message),
                                }),
                            }
                        }
                    }
                    ClientFrame::FileTransferChunk { id, data_b64 } => {
                        if let Some(t) = incoming_transfers.get_mut(&id) {
                            match BASE64.decode(data_b64.trim()) {
                                Ok(bytes) => {
                                    if t.written + bytes.len() as u64 > MAX_TRANSFER_BYTES {
                                        incoming_transfers.remove(&id);
                                        Some(ServerFrame::FileTransferAck {
                                            id,
                                            ok: false,
                                            saved_path: None,
                                            message: Some("transfer size limit exceeded".into()),
                                        })
                                    } else if t.file.as_mut().is_none_or(|f| f.write_all(&bytes).is_err()) {
                                        incoming_transfers.remove(&id);
                                        Some(ServerFrame::FileTransferAck {
                                            id,
                                            ok: false,
                                            saved_path: None,
                                            message: Some("write failed".into()),
                                        })
                                    } else {
                                        t.written += bytes.len() as u64;
                                        None
                                    }
                                }
                                Err(_) => {
                                    incoming_transfers.remove(&id);
                                    Some(ServerFrame::FileTransferAck {
                                        id,
                                        ok: false,
                                        saved_path: None,
                                        message: Some("corrupt file chunk".into()),
                                    })
                                }
                            }
                        } else {
                            None
                        }
                    }
                    ClientFrame::FileTransferEnd { id } => {
                        if let Some(mut t) = incoming_transfers.remove(&id) {
                            let flushed = t.file.as_mut().map(|f| f.flush()).unwrap_or(Ok(()));
                            let _ = t.file.take();
                            let saved = t.path.to_string_lossy().into_owned();
                            match flushed {
                                Ok(()) => {
                                    t.committed = true;
                                    info!(%peer, path = %saved, bytes = t.written, "received file from phone");
                                    let file_label = t
                                        .path
                                        .file_name()
                                        .and_then(|s| s.to_str())
                                        .unwrap_or("file");
                                    state.push_event(
                                        "info",
                                        format!("Received file: {file_label} ({} KB)", (t.written / 1024).max(1)),
                                    );
                                    Some(ServerFrame::FileTransferAck {
                                        id,
                                        ok: true,
                                        saved_path: Some(saved),
                                        message: None,
                                    })
                                }
                                Err(err) => Some(ServerFrame::FileTransferAck {
                                    id,
                                    ok: false,
                                    saved_path: None,
                                    message: Some(format!("flush failed: {err}")),
                                }),
                            }
                        } else {
                            None
                        }
                    }
                    ClientFrame::ClipboardFilesRequest => {
                        let files = tokio::task::spawn_blocking(anox_platform::clipboard::copied_files)
                            .await
                            .unwrap_or_default();
                        let Some(path) = files.into_iter().next() else {
                            write_frame(
                                &mut writer,
                                &ServerFrame::Error {
                                    message: "No file copied on PC clipboard (copy a file in Explorer first).".into(),
                                },
                            )
                            .await?;
                            continue;
                        };
                        let meta = match fs::metadata(&path) {
                            Ok(m) => m,
                            Err(err) => {
                                write_frame(
                                    &mut writer,
                                    &ServerFrame::Error {
                                        message: format!("Cannot read file: {err}"),
                                    },
                                )
                                .await?;
                                continue;
                            }
                        };
                        if meta.len() > MAX_TRANSFER_BYTES {
                            write_frame(
                                &mut writer,
                                &ServerFrame::Error {
                                    message: "Copied PC file exceeds 128 MB transfer limit.".into(),
                                },
                            )
                            .await?;
                            continue;
                        }
                        let file_name = path
                            .file_name()
                            .and_then(|s| s.to_str())
                            .unwrap_or("pc-file")
                            .to_string();
                        let transfer_id = format!("pc-{}", meta.len());
                        write_frame(
                            &mut writer,
                            &ServerFrame::FileOffer {
                                id: transfer_id.clone(),
                                name: file_name,
                                size: meta.len(),
                            },
                        )
                        .await?;
                        let (chunk_tx, mut chunk_rx) = mpsc::channel::<std::io::Result<Vec<u8>>>(4);
                        let path_bg = path.clone();
                        let reader_handle = tokio::task::spawn_blocking(move || {
                            let mut f = match File::open(&path_bg) {
                                Ok(file) => file,
                                Err(err) => {
                                    let _ = chunk_tx.blocking_send(Err(err));
                                    return;
                                }
                            };
                            let mut buf = vec![0u8; 192 * 1024];
                            loop {
                                match f.read(&mut buf) {
                                    Ok(0) => break,
                                    Ok(n) => {
                                        if chunk_tx.blocking_send(Ok(buf[..n].to_vec())).is_err() {
                                            break;
                                        }
                                    }
                                    Err(err) => {
                                        let _ = chunk_tx.blocking_send(Err(err));
                                        break;
                                    }
                                }
                            }
                        });
                        let mut stream_res: Result<()> = Ok(());
                        while let Some(item) = chunk_rx.recv().await {
                            match item {
                                Ok(bytes) => {
                                    write_frame(
                                        &mut writer,
                                        &ServerFrame::FileChunk {
                                            id: transfer_id.clone(),
                                            data_b64: BASE64.encode(&bytes),
                                        },
                                    )
                                    .await?;
                                }
                                Err(err) => {
                                    stream_res = Err(err.into());
                                    break;
                                }
                            }
                        }
                        let _ = reader_handle.await;
                        match stream_res {
                            Ok(()) => {
                                write_frame(
                                    &mut writer,
                                    &ServerFrame::FileEnd {
                                        id: transfer_id,
                                        ok: true,
                                        message: None,
                                    },
                                )
                                .await?;
                            }
                            Err(err) => {
                                write_frame(
                                    &mut writer,
                                    &ServerFrame::FileEnd {
                                        id: transfer_id,
                                        ok: false,
                                        message: Some(format!("Read error: {err}")),
                                    },
                                )
                                .await?;
                            }
                        }
                        None
                    }
                    ClientFrame::GamepadState {
                        mode,
                        buttons,
                        lx,
                        ly,
                        rx,
                        ry,
                        lt,
                        rt,
                    } => {
                        let profile = match mode {
                            GamepadMode::Auto => GamepadProfile::Auto,
                            GamepadMode::XInput => GamepadProfile::XInput,
                            GamepadMode::WasdMouse => GamepadProfile::WasdMouse,
                            GamepadMode::Arrows => GamepadProfile::Arrows,
                        };
                        gamepad.apply(PadInput {
                            profile: Some(profile),
                            buttons,
                            lx,
                            ly,
                            rx,
                            ry,
                            lt,
                            rt,
                        });
                        gamepad_cam_active = gamepad.uses_mouse_camera();
                        None
                    }
                    ClientFrame::GamepadRelease => {
                        gamepad.release_all();
                        gamepad_cam_active = false;
                        None
                    }
                    ClientFrame::ScreenStreamStart {
                        monitor_index,
                        max_width,
                        quality,
                        fps,
                    } => {
                        touch_monitors = anox_platform::monitors();
                        touch_guard.state.release_if_held(&mut touch_guard.injector);
                        screen_streaming_active = true;
                        if let Ok(mut cfg) = screen_state.0.lock() {
                            cfg.active = true;
                            cfg.monitor_index = monitor_index;
                            cfg.max_width = max_width.clamp(480, 1920);
                            cfg.quality = quality.clamp(35, 92);
                            cfg.fps = fps.clamp(4, 60);
                            cfg.revision = cfg.revision.wrapping_add(1);
                            active_screen_rev = cfg.revision;
                        }
                        while screen_rx.try_recv().is_ok() {}
                        screen_state.1.notify_all();
                        None
                    }
                    ClientFrame::ScreenStreamStop => {
                        screen_streaming_active = false;
                        touch_guard.state.release_if_held(&mut touch_guard.injector);
                        if let Ok(mut cfg) = screen_state.0.lock() {
                            cfg.active = false;
                            cfg.revision = cfg.revision.wrapping_add(1);
                            active_screen_rev = cfg.revision;
                        }
                        while screen_rx.try_recv().is_ok() {}
                        screen_state.1.notify_all();
                        None
                    }
                    ClientFrame::ScreenTouch {
                        monitor_index,
                        norm_x,
                        norm_y,
                        action,
                    } => {
                        if action != "probe" {
                            if action != "move" || touch_monitors.is_empty() {
                                touch_monitors = anox_platform::monitors();
                            }
                            anox_platform::screen::apply_screen_touch_tracked(
                                &mut touch_guard.injector,
                                &mut touch_guard.state,
                                &touch_monitors,
                                monitor_index,
                                norm_x,
                                norm_y,
                                &action,
                            );
                        }
                        if action == "tap" || action == "probe" {
                            let probe_id = input_probe_gen
                                .fetch_add(1, std::sync::atomic::Ordering::Relaxed)
                                + 1;
                            let gen_ref = Arc::clone(&input_probe_gen);
                            let tx = input_focus_tx.clone();
                            tokio::spawn(async move {
                                tokio::time::sleep(Duration::from_millis(45)).await;
                                if gen_ref.load(std::sync::atomic::Ordering::Relaxed) != probe_id {
                                    return;
                                }
                                if let Ok(Ok(true)) = tokio::time::timeout(
                                    Duration::from_millis(120),
                                    tokio::task::spawn_blocking(
                                        anox_platform::screen::is_focused_input_editable,
                                    ),
                                )
                                .await
                                    && gen_ref.load(std::sync::atomic::Ordering::Relaxed) == probe_id
                                {
                                    let _ = tx.try_send(true);
                                }
                            });
                        }
                        None
                    }
                };

                if let Some(reply) = reply {
                    write_frame(&mut writer, &reply).await?;
                }
            }

            changed = clipboard_tick.changed(), if clipboard_live => {
                if changed.is_err() {
                    // The hub is gone (host shutting down); stop waiting on it.
                    clipboard_live = false;
                    continue;
                }
                let fresh = clipboard
                    .latest()
                    .filter(|text| last_clip.as_deref() != Some(text.as_str()));
                if let Some(text) = fresh {
                    write_frame(
                        &mut writer,
                        &ServerFrame::ClipboardSync {
                            text: Some(text.clone()),
                        },
                    )
                    .await?;
                    last_clip = Some(text);
                }
            }

            changed = foreground_tick.changed(), if foreground_live => {
                if changed.is_err() {
                    // The hub is gone (host shutting down); stop waiting on it.
                    foreground_live = false;
                    continue;
                }
                // The hub debounces: a tick means the exe or the title changed.
                if let Some(app) = foreground.latest() {
                    current_foreground_exe = Some(app.exe.clone());
                    write_frame(
                        &mut writer,
                        &ServerFrame::ForegroundApp {
                            exe: app.exe,
                            title: app.title,
                        },
                    )
                    .await?;
                }
            }

            Some(editable) = input_focus_rx.recv() => {
                write_frame(&mut writer, &ServerFrame::ScreenInputFocus { editable }).await?;
            }

            _ = cam_interval.tick(), if gamepad_cam_active => {
                gamepad.tick_camera();
            }

            Some((frame, seq, rev)) = screen_rx.recv() => {
                if !screen_streaming_active || rev != active_screen_rev || frame.jpeg.is_empty() {
                    continue;
                }
                // Binary 0x02 ScreenFrame: zero Base64 / zero JSON allocation overhead
                let body_len = 10 + frame.jpeg.len();
                if let Ok(len_u32) = u32::try_from(body_len) {
                    screen_packet_buf.clear();
                    screen_packet_buf.reserve(4 + body_len);
                    screen_packet_buf.extend_from_slice(&len_u32.to_be_bytes());
                    screen_packet_buf.push(0x02);
                    screen_packet_buf.push((frame.monitor_index.min(255)) as u8);
                    screen_packet_buf.extend_from_slice(&(frame.width.min(u16::MAX as u32) as u16).to_be_bytes());
                    screen_packet_buf.extend_from_slice(&(frame.height.min(u16::MAX as u32) as u16).to_be_bytes());
                    screen_packet_buf.extend_from_slice(&seq.to_be_bytes());
                    screen_packet_buf.extend_from_slice(&frame.jpeg);
                    tokio::time::timeout(Duration::from_secs(4), async {
                        writer.write_all(&screen_packet_buf).await?;
                        writer.flush().await
                    })
                    .await
                    .context("screen frame write timed out")??;
                }
            }

            _ = state.wait_disconnect_signal(), if peer_guard.session_gen != 0 => {
                if state.is_session_revoked(peer_guard.session_gen) {
                    info!(%peer, "client disconnected by host control center");
                    break;
                }
            }
        }
    }

    screen_guard.stop_now();
    drop(screen_rx);
    if let Some(handle) = screen_thread {
        let _ = tokio::task::spawn_blocking(move || {
            let _ = handle.join();
        })
        .await;
    }
    reader_task.abort();
    touch_guard.state.release_if_held(&mut touch_guard.injector);
    gamepad.release_all();
    zoom.release_all();
    debug!(%peer, "client disconnected");
    Ok(())
}

struct ScreenTouchGuard {
    injector: Injector,
    state: anox_platform::screen::ScreenTouchState,
}

impl Drop for ScreenTouchGuard {
    fn drop(&mut self) {
        self.state.release_if_held(&mut self.injector);
    }
}

struct ScreenWorkerGuard {
    state: Arc<(std::sync::Mutex<ScreenStreamCfg>, std::sync::Condvar)>,
}

impl ScreenWorkerGuard {
    fn stop_now(&mut self) {
        if let Ok(mut cfg) = self.state.0.lock() {
            cfg.active = false;
            cfg.stop = true;
        }
        self.state.1.notify_all();
    }
}

impl Drop for ScreenWorkerGuard {
    fn drop(&mut self) {
        self.stop_now();
    }
}

#[derive(Clone, Copy)]
struct ScreenStreamCfg {
    active: bool,
    stop: bool,
    monitor_index: usize,
    max_width: u32,
    quality: u8,
    fps: u8,
    revision: u64,
}

impl Default for ScreenStreamCfg {
    fn default() -> Self {
        Self {
            active: false,
            stop: false,
            monitor_index: 0,
            max_width: 960,
            quality: 68,
            fps: 16,
            revision: 0,
        }
    }
}

/// Proves `SendInput` reaches the desktop on this machine, then puts the cursor back.
/// Kept as a real flag rather than a test so it can be run on hardware that CI cannot see.
fn run_selftest() -> Result<ExitCode> {
    let origin = cursor_position().context("querying cursor position")?;
    info!(x = origin.0, y = origin.1, "cursor origin");

    let mut injector = Injector::new();
    let edges = [(5.0f32, 0.0f32), (0.0, 5.0), (-5.0, 0.0), (0.0, -5.0)];
    let steps_per_edge = 40;

    for (dx, dy) in edges {
        for _ in 0..steps_per_edge {
            injector.apply(&[InputEvent::Pointer { dx, dy }]);
            std::thread::sleep(Duration::from_millis(2));
        }
    }

    let landed = cursor_position().unwrap_or((-1, -1));
    set_cursor_position(origin.0, origin.1);

    let error_x = (landed.0 - origin.0).abs();
    let error_y = (landed.1 - origin.1).abs();
    println!(
        "selftest: drew a square, landed at ({}, {}) from ({}, {}) — drift {error_x},{error_y} px",
        landed.0, landed.1, origin.0, origin.1
    );

    if error_x <= 2 && error_y <= 2 {
        println!("selftest: OK — injection works and the cursor is restored");
        Ok(ExitCode::SUCCESS)
    } else {
        bail!("selftest failed: cursor drifted {error_x},{error_y} px");
    }
}

struct PeerGuard {
    state: Arc<HostState>,
    session_gen: u64,
}

const MAX_TRANSFER_BYTES: u64 = 128 * 1024 * 1024;

struct IncomingTransfer {
    file: Option<File>,
    path: PathBuf,
    written: u64,
    committed: bool,
}

impl Drop for IncomingTransfer {
    fn drop(&mut self) {
        let _ = self.file.take();
        if !self.committed {
            let _ = fs::remove_file(&self.path);
        }
    }
}

pub(crate) fn downloads_inbox_dir() -> PathBuf {
    if let Some(profile) = std::env::var_os("USERPROFILE") {
        let p = PathBuf::from(profile).join("Downloads").join("Anox");
        if fs::create_dir_all(&p).is_ok() {
            return p;
        }
    }
    let fallback = std::env::temp_dir().join("Anox");
    let _ = fs::create_dir_all(&fallback);
    fallback
}

fn is_reserved_dos_name(stem: &str) -> bool {
    let upper = stem.to_ascii_uppercase();
    matches!(
        upper.as_str(),
        "CON"
            | "PRN"
            | "AUX"
            | "NUL"
            | "COM1"
            | "COM2"
            | "COM3"
            | "COM4"
            | "COM5"
            | "COM6"
            | "COM7"
            | "COM8"
            | "COM9"
            | "LPT1"
            | "LPT2"
            | "LPT3"
            | "LPT4"
            | "LPT5"
            | "LPT6"
            | "LPT7"
            | "LPT8"
            | "LPT9"
    )
}

fn sanitize_filename(raw: &str) -> String {
    let base = Path::new(raw)
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("received-file");
    let cleaned: String = base
        .chars()
        .map(|c| {
            if matches!(c, '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*') || c.is_control() {
                '_'
            } else {
                c
            }
        })
        .collect();
    let trimmed = cleaned.trim_matches([' ', '.']).to_string();
    if trimmed.is_empty() {
        return "received-file".to_string();
    }
    let stem = Path::new(&trimmed)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("");
    if is_reserved_dos_name(stem) {
        format!("_{trimmed}")
    } else {
        trimmed
    }
}

fn begin_incoming_transfer(raw_name: &str) -> Result<IncomingTransfer, String> {
    let dir = downloads_inbox_dir();
    let clean = sanitize_filename(raw_name);
    let stem = Path::new(&clean)
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("file");
    let ext = Path::new(&clean).extension().and_then(|s| s.to_str());
    for counter in 0..512u32 {
        let candidate = if counter == 0 {
            dir.join(&clean)
        } else {
            let next_name = match ext {
                Some(e) => format!("{stem} ({counter}).{e}"),
                None => format!("{stem} ({counter})"),
            };
            dir.join(next_name)
        };
        match OpenOptions::new().write(true).create_new(true).open(&candidate) {
            Ok(file) => {
                return Ok(IncomingTransfer {
                    file: Some(file),
                    path: candidate,
                    written: 0,
                    committed: false,
                });
            }
            Err(err) if err.kind() == std::io::ErrorKind::AlreadyExists => continue,
            Err(err) => return Err(format!("cannot create file: {err}")),
        }
    }
    Err("could not allocate unique download filename".into())
}

impl Drop for PeerGuard {
    fn drop(&mut self) {
        if self.session_gen != 0 {
            self.state.release_peer_session(self.session_gen);
        }
    }
}

fn media_snapshot_frame(snap: anox_platform::media::MediaSnapshot) -> ServerFrame {
    let sessions: Vec<MediaSessionSpec> = snap
        .sessions
        .into_iter()
        .map(|m| MediaSessionSpec {
            id: m.id,
            title: m.title,
            artist: m.artist,
            app: m.app,
            playing: m.playing,
            can_next: m.can_next,
            can_prev: m.can_prev,
            position_ms: m.position_ms,
            duration_ms: m.duration_ms,
            can_seek: m.can_seek,
        })
        .collect();
    match snap.selected {
        Some(m) => ServerFrame::MediaSession {
            title: m.title,
            artist: m.artist,
            app: m.app,
            playing: m.playing,
            can_next: m.can_next,
            can_prev: m.can_prev,
            position_ms: m.position_ms,
            duration_ms: m.duration_ms,
            can_seek: m.can_seek,
            session_id: Some(m.id),
            sessions,
        },
        None => ServerFrame::MediaSession {
            title: String::new(),
            artist: String::new(),
            app: String::new(),
            playing: false,
            can_next: false,
            can_prev: false,
            position_ms: 0,
            duration_ms: 0,
            can_seek: false,
            session_id: None,
            sessions,
        },
    }
}

pub(crate) fn install_firewall_rules(control_port: u16) -> Result<ExitCode> {
    let input_port = control_port.checked_add(1).context("port overflow")?;
    for (name, proto, port) in [
        ("Anox Control (TCP)", "TCP", control_port),
        ("Anox Input (UDP)", "UDP", input_port),
    ] {
        let status = std::process::Command::new("netsh")
            .args([
                "advfirewall",
                "firewall",
                "add",
                "rule",
                &format!("name={name}"),
                "dir=in",
                "action=allow",
                &format!("protocol={proto}"),
                &format!("localport={port}"),
            ])
            .status()
            .with_context(|| format!("running netsh for {name}"))?;
        if !status.success() {
            bail!("netsh failed for {name} (run elevated as Administrator)");
        }
        println!("firewall rule installed: {name} ({proto} {port})");
    }
    Ok(ExitCode::SUCCESS)
}
