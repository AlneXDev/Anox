//! Background worker & authenticated loopback IPC client for `anox-app`.
//!
//! Keeps all COM / Win32 / socket / filesystem polling strictly off the `eframe`
//! render thread so animations and sliders remain completely hitch-free.

use std::fs;
use std::io::{BufRead, BufReader, Write};
use std::net::{SocketAddr, TcpStream};
use std::os::windows::process::CommandExt;
use std::path::PathBuf;
use std::process::Command;
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, UNIX_EPOCH};

use anox_net::ipc::{
    AuthenticatedRequest, DaemonCommand, DaemonDiscovery, DaemonResponse, DaemonSnapshot,
};
use anox_platform::Monitor;
use anox_platform::apps::DesktopApp;
use anox_platform::audio::AudioSessionInfo;
use anox_platform::media::MediaSnapshot;

const CREATE_NO_WINDOW: u32 = 0x0800_0000;
const RUN_KEY_PATH: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
const RUN_VALUE_NAME: &str = "AnoxHost";

#[derive(Debug, Clone)]
pub struct InboxFileEntry {
    pub name: String,
    pub path: PathBuf,
    pub size_bytes: u64,
    pub modified_secs: u64,
}

#[derive(Debug, Clone)]
pub struct LiveState {
    pub daemon_online: bool,
    pub daemon: Option<DaemonSnapshot>,
    pub qr_modules: Option<(usize, Vec<bool>)>,
    pub qr_source_uri: String,
    pub selected_media_id: Option<String>,
    pub media: MediaSnapshot,
    pub audio_sessions: Vec<AudioSessionInfo>,
    pub monitors: Vec<Monitor>,
    pub apps: Vec<DesktopApp>,
    pub inbox_files: Vec<InboxFileEntry>,
    pub autostart_enabled: bool,
    pub status_notice: Option<(String, bool, Instant)>,
    pub status_seq: u64,
}

impl Default for LiveState {
    fn default() -> Self {
        Self {
            daemon_online: false,
            daemon: None,
            qr_modules: None,
            qr_source_uri: String::new(),
            selected_media_id: None,
            media: MediaSnapshot::default(),
            audio_sessions: Vec::new(),
            monitors: anox_platform::monitors(),
            apps: Vec::new(),
            inbox_files: Vec::new(),
            autostart_enabled: query_autostart_enabled(),
            status_notice: None,
            status_seq: 0,
        }
    }
}

pub enum WorkerAction {
    DaemonCmd(DaemonCommand),
    SelectMediaSession(Option<String>),
    MediaTransport { cmd: String, target_id: Option<String> },
    MediaSeek { position_ms: i64, target_id: Option<String> },
    SetAudioVolume { pid: u32, volume: f32 },
    SetAudioMute { pid: u32, muted: bool },
    AppFocus(u32),
    AppMaximize(u32),
    AppClose(u32),
    AppLaunch(String),
    PowerAction(String),
    SetAutostart(bool),
    StartOrEnsureDaemon,
    RefreshAll,
}

pub struct DashboardBridge {
    pub shared: Arc<Mutex<Arc<LiveState>>>,
    tx: Sender<WorkerAction>,
}

impl DashboardBridge {
    pub fn spawn(ctx: eframe::egui::Context) -> Self {
        let shared = Arc::new(Mutex::new(Arc::new(LiveState::default())));
        let (tx, rx) = mpsc::channel::<WorkerAction>();
        let shared_bg = Arc::clone(&shared);

        let _ = std::thread::Builder::new()
            .name("anox-app-worker".into())
            .spawn(move || worker_loop(ctx, shared_bg, rx));

        Self { shared, tx }
    }

    pub fn send(&self, action: WorkerAction) {
        let _ = self.tx.send(action);
    }

    /// Sends `Shutdown` synchronously so closing the UI immediately doesn't drop the IPC call.
    pub fn send_shutdown_sync(&self) -> bool {
        let Some(disc) = read_discovery() else {
            return false;
        };
        send_ipc(&disc, DaemonCommand::Shutdown).is_ok()
    }

    pub fn snapshot(&self) -> Arc<LiveState> {
        self.shared
            .lock()
            .map(|g| Arc::clone(&*g))
            .unwrap_or_else(|_| Arc::new(LiveState::default()))
    }
}

pub fn discovery_path() -> Option<PathBuf> {
    std::env::var_os("LOCALAPPDATA")
        .map(|v| PathBuf::from(v).join("AnoxRemote").join("daemon.json"))
}

pub fn read_discovery() -> Option<DaemonDiscovery> {
    let path = discovery_path()?;
    let raw = fs::read_to_string(&path).ok()?;
    let disc = serde_json::from_str::<DaemonDiscovery>(&raw).ok()?;
    if !anox_platform::apps::is_pid_alive(disc.pid) {
        let _ = fs::remove_file(&path);
        return None;
    }
    Some(disc)
}

fn send_ipc(disc: &DaemonDiscovery, command: DaemonCommand) -> Result<DaemonResponse, String> {
    let addr: SocketAddr = format!("127.0.0.1:{}", disc.ipc_port)
        .parse()
        .map_err(|_| "invalid IPC port".to_string())?;
    let mut stream = TcpStream::connect_timeout(&addr, Duration::from_millis(650))
        .map_err(|e| format!("daemon unreachable: {e}"))?;
    let _ = stream.set_read_timeout(Some(Duration::from_millis(1200)));
    let _ = stream.set_write_timeout(Some(Duration::from_millis(800)));

    let req = AuthenticatedRequest {
        token: disc.token.clone(),
        command,
    };
    let mut payload = serde_json::to_string(&req).map_err(|e| e.to_string())?;
    payload.push('\n');
    stream
        .write_all(payload.as_bytes())
        .map_err(|e| format!("IPC write failed: {e}"))?;

    let mut reader = BufReader::new(stream);
    let mut line = String::new();
    reader
        .read_line(&mut line)
        .map_err(|e| format!("IPC read failed: {e}"))?;

    serde_json::from_str::<DaemonResponse>(line.trim())
        .map_err(|e| format!("malformed IPC response: {e}"))
}

#[cfg(has_embedded_host)]
const EMBEDDED_HOST_BYTES: &[u8] = include_bytes!(env!("ANOX_HOST_EXE"));

fn find_or_extract_host_exe() -> Result<std::path::PathBuf, String> {
    let mut candidates: Vec<std::path::PathBuf> = Vec::new();
    if let Ok(cur_exe) = std::env::current_exe()
        && let Some(dir) = cur_exe.parent()
    {
        candidates.push(dir.join("anox-host.exe"));
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        let local = std::path::PathBuf::from(local);
        candidates.push(local.join("Anox").join("anox-host.exe"));
        candidates.push(local.join("AnoxRemote").join("bin").join("anox-host.exe"));
    }
    if let Some(pf) = std::env::var_os("ProgramFiles") {
        candidates.push(std::path::PathBuf::from(pf).join("Anox").join("anox-host.exe"));
    }

    if let Some(existing) = candidates.into_iter().find(|p| p.is_file()) {
        // Refresh the cached fallback copy if it came from our embedded bin dir and size differs.
        #[cfg(has_embedded_host)]
        if let Some(local) = std::env::var_os("LOCALAPPDATA") {
            let fallback = std::path::PathBuf::from(local)
                .join("AnoxRemote")
                .join("bin")
                .join("anox-host.exe");
            if existing == fallback
                && existing
                    .metadata()
                    .is_ok_and(|m| m.len() != EMBEDDED_HOST_BYTES.len() as u64)
            {
                let tmp = fallback.with_extension("exe.tmp");
                if std::fs::write(&tmp, EMBEDDED_HOST_BYTES).is_ok() {
                    let _ = std::fs::rename(&tmp, &fallback);
                }
            }
        }
        return Ok(existing);
    }

    #[cfg(has_embedded_host)]
    {
        let bin_dir = std::env::var_os("LOCALAPPDATA")
            .map(|b| std::path::PathBuf::from(b).join("AnoxRemote").join("bin"))
            .or_else(|| {
                std::env::current_exe()
                    .ok()
                    .and_then(|p| p.parent().map(|d| d.to_path_buf()))
            })
            .ok_or_else(|| "Unable to resolve writable folder for anox-host.exe".to_string())?;
        std::fs::create_dir_all(&bin_dir)
            .map_err(|e| format!("Failed creating {}: {e}", bin_dir.display()))?;
        let target = bin_dir.join("anox-host.exe");
        let tmp = bin_dir.join("anox-host.exe.tmp");
        std::fs::write(&tmp, EMBEDDED_HOST_BYTES)
            .map_err(|e| format!("Failed extracting anox-host.exe: {e}"))?;
        let _ = std::fs::remove_file(&target);
        std::fs::rename(&tmp, &target)
            .map_err(|e| format!("Failed staging anox-host.exe: {e}"))?;
        Ok(target)
    }

    #[cfg(not(has_embedded_host))]
    Err("anox-host.exe not found next to anox-app.exe — install with anox-setup.exe or download both EXEs together".to_string())
}

fn ensure_daemon_running() -> Result<(), String> {
    if let Some(disc) = read_discovery()
        && send_ipc(&disc, DaemonCommand::Snapshot).is_ok()
    {
        return Ok(());
    }

    let host_exe = find_or_extract_host_exe()?;
    let mut cmd = Command::new(&host_exe);
    cmd.creation_flags(CREATE_NO_WINDOW);
    if let Ok(cur_exe) = std::env::current_exe() {
        cmd.env("ANOX_APP_EXE", cur_exe);
    }
    cmd.spawn()
        .map_err(|e| format!("Failed launching {}: {e}", host_exe.display()))?;

    for _ in 0..24 {
        std::thread::sleep(Duration::from_millis(150));
        if let Some(disc) = read_discovery()
            && send_ipc(&disc, DaemonCommand::Snapshot).is_ok()
        {
            return Ok(());
        }
    }
    Err("anox-host.exe started but local IPC bridge did not respond in time".to_string())
}

#[derive(Default, PartialEq, Eq)]
struct MediaPollSig {
    sessions: usize,
    selected: Option<(String, String, u64, bool)>,
    any_muted: bool,
    vol_hash: usize,
}

fn worker_loop(
    ctx: eframe::egui::Context,
    shared: Arc<Mutex<Arc<LiveState>>>,
    rx: Receiver<WorkerAction>,
) {
    // Auto-start lightweight background tray daemon if it isn't running yet.
    if let Err(err) = ensure_daemon_running()
        && let Ok(mut guard) = shared.lock()
    {
        push_notice(Arc::make_mut(&mut *guard), err, true);
    }

    let mut selected_media: Option<String> = None;
    let mut last_slow_poll = Instant::now() - Duration::from_secs(10);
    let mut last_media_poll = Instant::now() - Duration::from_secs(10);
    let mut last_ipc_poll = Instant::now() - Duration::from_secs(10);
    let mut last_media_sig = MediaPollSig::default();
    let mut last_slow_sig: (usize, usize, usize, Option<u32>) = (0, 0, 0, None);
    let mut last_ipc_sig: (bool, Option<String>, String, bool, bool, usize) =
        (false, None, String::new(), false, false, 0);
    let mut last_uptime_paint = Instant::now();

    loop {
        if let Ok(first) = rx.recv_timeout(Duration::from_millis(120)) {
            let mut pending = Some(first);
            while let Some(action) = pending.take().or_else(|| rx.try_recv().ok()) {
                match action {
                    WorkerAction::DaemonCmd(cmd) => {
                        if let Some(disc) = read_discovery() {
                            match send_ipc(&disc, cmd) {
                                Ok(resp) => {
                                    if let Ok(mut guard) = shared.lock() {
                                        let g = Arc::make_mut(&mut *guard);
                                        g.daemon_online = true;
                                        if let Some(snap) = resp.snapshot {
                                            update_snapshot_into(g, snap);
                                        }
                                        if let Some(msg) = resp.message {
                                            push_notice(g, msg, !resp.ok);
                                        }
                                    }
                                }
                                Err(err) => {
                                    if let Ok(mut guard) = shared.lock() {
                                        let g = Arc::make_mut(&mut *guard);
                                        g.daemon_online = false;
                                        push_notice(g, err, true);
                                    }
                                }
                            }
                        } else if let Ok(mut guard) = shared.lock() {
                            let g = Arc::make_mut(&mut *guard);
                            g.daemon_online = false;
                            push_notice(g, "Daemon is offline — start daemon first".into(), true);
                        }
                        ctx.request_repaint();
                    }
                    WorkerAction::SelectMediaSession(id) => {
                        selected_media = id.clone();
                        if let Ok(mut guard) = shared.lock() {
                            Arc::make_mut(&mut *guard).selected_media_id = id;
                        }
                        last_media_poll = Instant::now() - Duration::from_secs(5);
                    }
                    WorkerAction::MediaTransport { cmd, target_id } => {
                        anox_platform::media::transport(&cmd, target_id.as_deref());
                        std::thread::sleep(Duration::from_millis(80));
                        last_media_poll = Instant::now() - Duration::from_secs(5);
                    }
                    WorkerAction::MediaSeek {
                        position_ms,
                        target_id,
                    } => {
                        anox_platform::media::seek(position_ms, target_id.as_deref());
                        last_media_poll = Instant::now() - Duration::from_secs(5);
                    }
                    WorkerAction::SetAudioVolume { pid, volume } => {
                        anox_platform::audio::set_volume(pid, volume);
                        last_media_poll = Instant::now() - Duration::from_millis(700);
                    }
                    WorkerAction::SetAudioMute { pid, muted } => {
                        anox_platform::audio::set_mute(pid, muted);
                        last_media_poll = Instant::now() - Duration::from_secs(5);
                    }
                    WorkerAction::AppFocus(pid) => {
                        anox_platform::apps::focus_pid(pid);
                        last_slow_poll = Instant::now() - Duration::from_secs(10);
                    }
                    WorkerAction::AppMaximize(pid) => {
                        anox_platform::apps::maximize_pid(pid);
                        last_slow_poll = Instant::now() - Duration::from_secs(10);
                    }
                    WorkerAction::AppClose(pid) => {
                        anox_platform::apps::close_pid(pid);
                        last_slow_poll = Instant::now() - Duration::from_secs(10);
                    }
                    WorkerAction::AppLaunch(path) => {
                        let ok = anox_platform::apps::launch_path(&path);
                        if let Ok(mut guard) = shared.lock() {
                            push_notice(
                                Arc::make_mut(&mut *guard),
                                if ok {
                                    "Launched application".into()
                                } else {
                                    "Could not launch app".into()
                                },
                                !ok,
                            );
                        }
                        ctx.request_repaint();
                    }
                    WorkerAction::PowerAction(act) => {
                        let res = anox_platform::power::execute(&act);
                        if let Ok(mut guard) = shared.lock() {
                            let g = Arc::make_mut(&mut *guard);
                            match res {
                                Ok(()) => push_notice(g, format!("Executed: {act}"), false),
                                Err(e) => push_notice(g, e, true),
                            }
                        }
                        ctx.request_repaint();
                    }
                    WorkerAction::SetAutostart(enabled) => {
                        let ok = set_autostart_enabled(enabled);
                        let current = query_autostart_enabled();
                        if let Ok(mut guard) = shared.lock() {
                            let g = Arc::make_mut(&mut *guard);
                            g.autostart_enabled = current;
                            push_notice(
                                g,
                                if ok {
                                    if enabled {
                                        "Daemon startup enabled".into()
                                    } else {
                                        "Daemon startup disabled".into()
                                    }
                                } else {
                                    "Failed updating Windows startup entry".into()
                                },
                                !ok,
                            );
                        }
                        ctx.request_repaint();
                    }
                    WorkerAction::StartOrEnsureDaemon => {
                        let res = ensure_daemon_running();
                        if let Ok(mut guard) = shared.lock() {
                            match res {
                                Ok(()) => push_notice(
                                    Arc::make_mut(&mut *guard),
                                    "Lightweight daemon connected".to_string(),
                                    false,
                                ),
                                Err(err) => push_notice(Arc::make_mut(&mut *guard), err, true),
                            }
                        }
                        last_ipc_poll = Instant::now() - Duration::from_secs(5);
                        ctx.request_repaint();
                    }
                    WorkerAction::RefreshAll => {
                        last_ipc_poll = Instant::now() - Duration::from_secs(10);
                        last_media_poll = Instant::now() - Duration::from_secs(10);
                        last_slow_poll = Instant::now() - Duration::from_secs(10);
                    }
                }
            }
        }

        let mut changed = false;

        if last_ipc_poll.elapsed() >= Duration::from_millis(1000) {
            last_ipc_poll = Instant::now();
            match read_discovery().and_then(|d| send_ipc(&d, DaemonCommand::Snapshot).ok()) {
                Some(DaemonResponse {
                    ok: true,
                    snapshot: Some(snap),
                    ..
                }) => {
                    let sig = (
                        true,
                        snap.connected_peer.clone(),
                        snap.pair_code.clone(),
                        snap.edge_wrap,
                        snap.clipboard_enabled,
                        snap.trusted_ids.len(),
                    );
                    let sig_changed = sig != last_ipc_sig || last_uptime_paint.elapsed() >= Duration::from_secs(5);
                    if sig_changed {
                        last_ipc_sig = sig;
                        last_uptime_paint = Instant::now();
                        changed = true;
                    }
                    if let Ok(mut guard) = shared.lock() {
                        let g = Arc::make_mut(&mut *guard);
                        g.daemon_online = true;
                        update_snapshot_into(g, snap);
                    }
                }
                _ => {
                    if let Ok(mut guard) = shared.lock()
                        && guard.daemon_online
                    {
                        Arc::make_mut(&mut *guard).daemon_online = false;
                        last_ipc_sig.0 = false;
                        changed = true;
                    }
                }
            }
        }

        if last_media_poll.elapsed() >= Duration::from_millis(1200) {
            last_media_poll = Instant::now();
            let media = anox_platform::media::current_snapshot(selected_media.as_deref());
            let audio = anox_platform::audio::list_sessions();
            let sig = MediaPollSig {
                sessions: media.sessions.len(),
                selected: media
                    .selected
                    .as_ref()
                    .map(|s| (s.id.clone(), s.title.clone(), s.position_ms / 1000, s.playing)),
                any_muted: audio.iter().any(|a| a.muted),
                vol_hash: audio
                    .iter()
                    .map(|a| ((a.volume * 100.0) as usize).wrapping_mul(a.pid as usize + 1))
                    .sum(),
            };
            if sig != last_media_sig {
                last_media_sig = sig;
                if let Ok(mut guard) = shared.lock() {
                    let g = Arc::make_mut(&mut *guard);
                    g.media = media;
                    g.audio_sessions = audio;
                }
                changed = true;
            }
        }

        if last_slow_poll.elapsed() >= Duration::from_millis(5000) {
            last_slow_poll = Instant::now();
            let monitors = anox_platform::monitors();
            let apps = anox_platform::apps::list_apps_no_icons();
            let downloads_dir = shared
                .lock()
                .ok()
                .and_then(|g| g.daemon.as_ref().and_then(|d| d.downloads_dir.clone()));
            let inbox = downloads_dir
                .map(|p| scan_inbox_files(&PathBuf::from(p)))
                .unwrap_or_default();
            let focused_pid = apps.iter().find(|a| a.focused).and_then(|a| a.pid);
            let sig = (monitors.len(), apps.len(), inbox.len(), focused_pid);
            if sig != last_slow_sig {
                last_slow_sig = sig;
                if let Ok(mut guard) = shared.lock() {
                    let g = Arc::make_mut(&mut *guard);
                    g.monitors = monitors;
                    g.apps = apps;
                    g.inbox_files = inbox;
                }
                changed = true;
            }
        }

        if changed {
            ctx.request_repaint();
        }
    }
}

fn push_notice(g: &mut LiveState, msg: String, is_error: bool) {
    g.status_seq = g.status_seq.wrapping_add(1);
    g.status_notice = Some((msg, is_error, Instant::now() + Duration::from_millis(2600)));
}

fn update_snapshot_into(g: &mut LiveState, snap: DaemonSnapshot) {
    if g.qr_source_uri != snap.pair_uri {
        g.qr_source_uri = snap.pair_uri.clone();
        g.qr_modules = qrcode::QrCode::with_error_correction_level(
            snap.pair_uri.as_bytes(),
            qrcode::EcLevel::Q,
        )
        .or_else(|_| qrcode::QrCode::new(snap.pair_uri.as_bytes()))
        .ok()
        .map(|code| {
            let width = code.width();
            let cells = code
                .to_colors()
                .into_iter()
                .map(|c| c == qrcode::Color::Dark)
                .collect();
            (width, cells)
        });
    }
    g.daemon = Some(snap);
}

fn scan_inbox_files(dir: &PathBuf) -> Vec<InboxFileEntry> {
    let Ok(entries) = fs::read_dir(dir) else {
        return Vec::new();
    };
    let mut list: Vec<InboxFileEntry> = entries
        .flatten()
        .filter_map(|e| {
            let meta = e.metadata().ok()?;
            if !meta.is_file() {
                return None;
            }
            let modified_secs = meta
                .modified()
                .ok()
                .and_then(|m| m.duration_since(UNIX_EPOCH).ok())
                .map(|d| d.as_secs())
                .unwrap_or(0);
            Some(InboxFileEntry {
                name: e.file_name().to_string_lossy().into_owned(),
                path: e.path(),
                size_bytes: meta.len(),
                modified_secs,
            })
        })
        .collect();
    list.sort_by_key(|a| std::cmp::Reverse(a.modified_secs));
    list.truncate(30);
    list
}

fn query_autostart_enabled() -> bool {
    Command::new("reg")
        .args(["query", RUN_KEY_PATH, "/v", RUN_VALUE_NAME])
        .creation_flags(CREATE_NO_WINDOW)
        .output()
        .is_ok_and(|o| o.status.success())
}

fn set_autostart_enabled(enabled: bool) -> bool {
    if enabled {
        let Ok(cur) = std::env::current_exe() else {
            return false;
        };
        let Some(dir) = cur.parent() else {
            return false;
        };
        let host_exe = dir.join("anox-host.exe");
        let cmd_val = format!("\"{}\"", host_exe.display());
        Command::new("reg")
            .args([
                "add",
                RUN_KEY_PATH,
                "/v",
                RUN_VALUE_NAME,
                "/t",
                "REG_SZ",
                "/d",
                &cmd_val,
                "/f",
            ])
            .creation_flags(CREATE_NO_WINDOW)
            .status()
            .is_ok_and(|s| s.success())
    } else {
        Command::new("reg")
            .args(["delete", RUN_KEY_PATH, "/v", RUN_VALUE_NAME, "/f"])
            .creation_flags(CREATE_NO_WINDOW)
            .status()
            .is_ok_and(|s| s.success())
    }
}
