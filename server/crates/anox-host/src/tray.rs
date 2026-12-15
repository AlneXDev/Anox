//! Lightweight Win32 system-tray host without any GUI framework or GPU context.
//!
//! Keeps idle background memory minimal; clicking the tray icon or selecting
//! "Open Control Center" launches or focuses the sibling `anox-app.exe` desktop UI.

use std::net::SocketAddr;
use std::process::Command;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use anyhow::Result;
use tokio::sync::Notify;
use tracing::{info, warn};
use tray_icon::menu::{Menu, MenuEvent, MenuItem, PredefinedMenuItem};
use tray_icon::{Icon, MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};

use crate::session::HostState;

pub const APP_WINDOW_PREFIX: &str = "Anox · Control Center";

pub struct HostUiInfo {
    pub state: Arc<HostState>,
    pub control_addr: SocketAddr,
    pub lan_ip: String,
    pub shutdown: Arc<Notify>,
    pub shutdown_flag: Arc<AtomicBool>,
}

static LAST_LAUNCH: OnceLock<Mutex<Option<Instant>>> = OnceLock::new();

pub fn launch_dashboard_app() {
    if anox_platform::apps::focus_window_by_prefix(APP_WINDOW_PREFIX) {
        return;
    }

    // Prevent rapid double-click / click+double-click races while the window initializes.
    let gate = LAST_LAUNCH.get_or_init(|| Mutex::new(None));
    if let Ok(mut guard) = gate.lock() {
        if guard.is_some_and(|t| t.elapsed() < Duration::from_millis(1400)) {
            return;
        }
        *guard = Some(Instant::now());
    }

    let mut candidates: Vec<std::path::PathBuf> = Vec::new();
    if let Ok(cur_exe) = std::env::current_exe()
        && let Some(dir) = cur_exe.parent()
    {
        candidates.push(dir.join("anox-app.exe"));
    }
    if let Some(env_app) = std::env::var_os("ANOX_APP_EXE") {
        candidates.push(std::path::PathBuf::from(env_app));
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        candidates.push(std::path::PathBuf::from(local).join("Anox").join("anox-app.exe"));
    }

    let Some(app_exe) = candidates.into_iter().find(|p| p.is_file()) else {
        warn!("anox-app.exe not found beside anox-host.exe or in install folder");
        return;
    };

    match Command::new(&app_exe).spawn() {
        Ok(_) => info!(path = %app_exe.display(), "launched anox-app Control Center"),
        Err(err) => warn!(%err, "failed to launch anox-app Control Center"),
    }
}

fn read_desktop_theme_id() -> String {
    let Some(local) = std::env::var_os("LOCALAPPDATA") else {
        return "flux".to_string();
    };
    let path = std::path::PathBuf::from(local)
        .join("AnoxRemote")
        .join("desktop_theme.txt");
    std::fs::read_to_string(path)
        .ok()
        .map(|s| s.trim().to_ascii_lowercase())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "flux".to_string())
}

pub fn run_lightweight_tray(info: HostUiInfo) -> Result<()> {
    let mut active_theme_id = read_desktop_theme_id();
    let icon_rgba = anox_platform::build_anox_themed_icon_rgba(
        32,
        anox_platform::theme_emblem_stops(&active_theme_id),
    );
    let tray_icon = Icon::from_rgba(icon_rgba, 32, 32)
        .map_err(|e| anyhow::anyhow!("creating tray icon: {e}"))?;

    let menu_open = MenuItem::new("Open Control Center", true, None);
    let initial_code = info.state.pair_code();
    let menu_copy = MenuItem::new(
        format!("Copy Pair Code ({initial_code})"),
        true,
        None,
    );
    let menu_panic = MenuItem::new("Release Stuck Keys", true, None);
    let menu_quit = MenuItem::new("Quit Daemon", true, None);

    let open_id = menu_open.id().clone();
    let copy_id = menu_copy.id().clone();
    let panic_id = menu_panic.id().clone();
    let quit_id = menu_quit.id().clone();

    let menu = Menu::new();
    let _ = menu.append(&menu_open);
    let _ = menu.append(&menu_copy);
    let _ = menu.append(&menu_panic);
    let _ = menu.append(&PredefinedMenuItem::separator());
    let _ = menu.append(&menu_quit);

    let _tray = TrayIconBuilder::new()
        .with_menu(Box::new(menu))
        .with_menu_on_left_click(false)
        .with_tooltip(format!(
            "Anox — {}:{} ({})",
            info.lan_ip,
            info.control_addr.port(),
            initial_code
        ))
        .with_icon(tray_icon)
        .build()
        .map_err(|e| anyhow::anyhow!("building Win32 tray icon: {e}"))?;

    let tray_rx = TrayIconEvent::receiver();
    let menu_rx = MenuEvent::receiver();
    let mut last_theme_poll = Instant::now();

    while !info.shutdown_flag.load(Ordering::Acquire) {
        if !anox_platform::apps::pump_messages_once() {
            break;
        }

        while let Ok(ev) = tray_rx.try_recv() {
            match ev {
                TrayIconEvent::Click {
                    button: MouseButton::Left,
                    button_state: MouseButtonState::Up,
                    ..
                }
                | TrayIconEvent::DoubleClick {
                    button: MouseButton::Left,
                    ..
                } => launch_dashboard_app(),
                _ => {}
            }
        }

        while let Ok(ev) = menu_rx.try_recv() {
            if ev.id == open_id {
                launch_dashboard_app();
            } else if ev.id == copy_id {
                let code = info.state.pair_code();
                let _ = anox_platform::clipboard::set_text(&code);
                info!("pair code copied from tray menu");
            } else if ev.id == panic_id {
                anox_platform::input::release_stuck_keys();
                info.state.push_event("action", "Released held keys via tray");
            } else if ev.id == quit_id {
                info.shutdown_flag.store(true, Ordering::Release);
                break;
            }
        }

        if last_theme_poll.elapsed() >= Duration::from_millis(1200) {
            last_theme_poll = Instant::now();
            let next_theme_id = read_desktop_theme_id();
            if next_theme_id != active_theme_id {
                let next_rgba = anox_platform::build_anox_themed_icon_rgba(
                    32,
                    anox_platform::theme_emblem_stops(&next_theme_id),
                );
                if let Ok(next_icon) = Icon::from_rgba(next_rgba, 32, 32) {
                    let _ = _tray.set_icon(Some(next_icon));
                    active_theme_id = next_theme_id;
                }
            }
        }

        std::thread::sleep(Duration::from_millis(45));
    }

    info.shutdown_flag.store(true, Ordering::Release);
    info.shutdown.notify_waiters();
    Ok(())
}
