//! Authenticated localhost-only JSON IPC server for `anox-app` Control Center.

use std::fs;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use anyhow::{Context, Result};
use anox_net::crypto::constant_time_eq;
use anox_net::ipc::{
    AuthenticatedRequest, DaemonCommand, DaemonDiscovery, DaemonResponse, DaemonSnapshot,
};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::Notify;
use tracing::{debug, info, warn};

use crate::clipboard_sync::Hub as ClipboardHub;
use crate::foreground_sync::Hub as ForegroundHub;
use crate::session::HostState;

pub struct IpcContext {
    pub state: Arc<HostState>,
    pub clipboard: Arc<ClipboardHub>,
    pub foreground: Arc<ForegroundHub>,
    pub lan_ip: String,
    pub control_addr: SocketAddr,
    pub bt_active: bool,
    pub allow_shell: bool,
    pub shutdown: Arc<Notify>,
    pub shutdown_flag: Arc<AtomicBool>,
}

pub struct DiscoveryGuard {
    path: Option<PathBuf>,
}

impl Drop for DiscoveryGuard {
    fn drop(&mut self) {
        if let Some(ref p) = self.path {
            let _ = fs::remove_file(p);
        }
    }
}

pub fn discovery_file_path(data_dir: Option<&Path>) -> Option<PathBuf> {
    data_dir
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("LOCALAPPDATA").map(|v| PathBuf::from(v).join("AnoxRemote")))
        .map(|dir| dir.join("daemon.json"))
}

fn generate_hex_token() -> Result<String> {
    let mut raw = [0u8; 24];
    getrandom::fill(&mut raw).map_err(|e| anyhow::anyhow!("entropy error: {e}"))?;
    let mut hex = String::with_capacity(raw.len() * 2);
    for b in raw {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{b:02x}");
    }
    Ok(hex)
}

pub async fn start(ctx: Arc<IpcContext>) -> Result<DiscoveryGuard> {
    let listener = TcpListener::bind(("127.0.0.1", 0))
        .await
        .context("binding localhost IPC listener")?;
    let ipc_port = listener.local_addr()?.port();
    let token = generate_hex_token()?;

    let path = discovery_file_path(ctx.state.data_dir().as_deref());
    if let Some(ref p) = path {
        if let Some(parent) = p.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let info = DaemonDiscovery {
            pid: std::process::id(),
            ipc_port,
            token: token.clone(),
            host_name: ctx.state.host_name.clone(),
        };
        if let Ok(json) = serde_json::to_string_pretty(&info) {
            let tmp = p.with_extension("tmp");
            if fs::write(&tmp, json).is_ok() {
                let _ = fs::remove_file(p);
                let _ = fs::rename(&tmp, p);
            }
        }
    }

    info!(ipc_port, "localhost IPC bridge listening");

    let token_arc = Arc::new(token);
    tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((stream, _)) => {
                    let ctx_c = Arc::clone(&ctx);
                    let tok_c = Arc::clone(&token_arc);
                    tokio::spawn(async move {
                        if let Err(err) = handle_ipc_conn(stream, ctx_c, tok_c).await {
                            debug!(%err, "IPC connection closed");
                        }
                    });
                }
                Err(err) => {
                    warn!(%err, "IPC accept error");
                    break;
                }
            }
        }
    });

    Ok(DiscoveryGuard { path })
}

async fn handle_ipc_conn(
    stream: TcpStream,
    ctx: Arc<IpcContext>,
    expected_token: Arc<String>,
) -> Result<()> {
    let (rx, mut tx) = stream.into_split();
    let mut reader = BufReader::new(rx);
    let mut line = String::new();

    loop {
        line.clear();
        let n = reader.read_line(&mut line).await?;
        if n == 0 {
            break;
        }
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }

        let resp = match serde_json::from_str::<AuthenticatedRequest>(trimmed) {
            Ok(req) => {
                if !constant_time_eq(req.token.as_bytes(), expected_token.as_bytes()) {
                    DaemonResponse {
                        ok: false,
                        message: Some("unauthorized IPC token".into()),
                        snapshot: None,
                    }
                } else {
                    execute_command(&ctx, req.command)
                }
            }
            Err(err) => DaemonResponse {
                ok: false,
                message: Some(format!("malformed request: {err}")),
                snapshot: None,
            },
        };

        let mut encoded = serde_json::to_string(&resp)?;
        encoded.push('\n');
        tx.write_all(encoded.as_bytes()).await?;
    }

    Ok(())
}

fn execute_command(ctx: &IpcContext, cmd: DaemonCommand) -> DaemonResponse {
    let mut msg = None;
    let mut ok = true;

    match cmd {
        DaemonCommand::Snapshot => {}
        DaemonCommand::SetEdgeWrap { enabled } => {
            ctx.state.set_edge_wrap(enabled);
            msg = Some(if enabled {
                "Display edge wrap enabled".into()
            } else {
                "Display edge wrap disabled".into()
            });
        }
        DaemonCommand::SetClipboardEnabled { enabled } => {
            ctx.clipboard.set_enabled(enabled);
            ctx.state.push_event(
                "action",
                if enabled {
                    "Clipboard sharing enabled"
                } else {
                    "Clipboard sharing paused"
                },
            );
            msg = Some(if enabled {
                "Clipboard sharing enabled".into()
            } else {
                "Clipboard sharing paused".into()
            });
        }
        DaemonCommand::RevokeDevice { device_id } => {
            ok = ctx.state.revoke_trusted(&device_id);
            msg = Some(if ok {
                format!("Revoked {device_id}")
            } else {
                format!("Device {device_id} not found")
            });
        }
        DaemonCommand::RevokeAllDevices => {
            let removed = ctx.state.revoke_all_trusted();
            msg = Some(format!("Revoked {removed} trusted device(s)"));
        }
        DaemonCommand::RotatePairCode => {
            let next = ctx.state.rotate_pair_code();
            msg = Some(format!("New pairing code: {next}"));
        }
        DaemonCommand::SetPairingLocked { enabled } => {
            ctx.state.set_pairing_locked(enabled);
            msg = Some(if enabled {
                "Pairing lock active — new unknown phones blocked".into()
            } else {
                "Pairing unlocked — ready for QR or code pairing".into()
            });
        }
        DaemonCommand::ClearEvents => {
            ctx.state.clear_events();
            msg = Some("Cleared host activity log".into());
        }
        DaemonCommand::ReleaseStuckKeys => {
            anox_platform::input::release_stuck_keys();
            ctx.state.push_event("action", "Released all held modifier/input keys");
            msg = Some("Released held modifier keys".into());
        }
        DaemonCommand::DisconnectPeer => {
            let had_peer = ctx.state.disconnect_active_peer();
            msg = Some(if had_peer {
                "Disconnected active phone".into()
            } else {
                "No phone was connected".into()
            });
        }
        DaemonCommand::Shutdown => {
            ctx.state.push_event("warn", "Daemon shutdown requested by Control Center");
            ctx.shutdown_flag.store(true, Ordering::Release);
            ctx.shutdown.notify_waiters();
            msg = Some("Daemon shutting down".into());
        }
    }

    DaemonResponse {
        ok,
        message: msg,
        snapshot: Some(build_snapshot(ctx)),
    }
}

fn build_snapshot(ctx: &IpcContext) -> DaemonSnapshot {
    let fg = ctx.foreground.latest();
    let pair_code = ctx.state.pair_code();
    let pair_uri = crate::build_pair_uri(
        &ctx.lan_ip,
        ctx.control_addr.port(),
        &pair_code,
        ctx.state.pin(),
        &ctx.state.host_name,
    );
    DaemonSnapshot {
        pid: std::process::id(),
        uptime_secs: ctx.state.uptime_secs(),
        host_name: ctx.state.host_name.clone(),
        lan_ip: ctx.lan_ip.clone(),
        control_port: ctx.control_addr.port(),
        input_port: ctx.state.input_port,
        pair_code,
        pair_uri,
        pin: ctx.state.pin().to_string(),
        connected_peer: ctx.state.connected_peer(),
        edge_wrap: ctx.state.edge_wrap(),
        clipboard_enabled: ctx.clipboard.enabled(),
        allow_shell: ctx.allow_shell,
        trusted_ids: ctx.state.trusted_ids(),
        downloads_dir: Some(crate::downloads_inbox_dir().display().to_string()),
        data_dir: ctx.state.data_dir().map(|p| p.display().to_string()),
        foreground_app: fg.as_ref().map(|f| f.exe.clone()),
        foreground_title: fg.map(|f| f.title),
        vigem_available: anox_platform::gamepad::is_vigem_available(),
        pairing_locked: ctx.state.pairing_locked(),
        failed_pair_attempts: ctx.state.failed_attempts(),
        bt_active: ctx.bt_active,
        events: ctx.state.events(),
    }
}
