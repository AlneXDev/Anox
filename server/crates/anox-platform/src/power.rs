//! Power actions for the Windows host: lock, sleep, log off, restart, and shutdown.

use std::process::Command;

use windows::Win32::System::Power::SetSuspendState;
use windows::Win32::System::Shutdown::{EWX_LOGOFF, ExitWindowsEx, LockWorkStation, SHUTDOWN_REASON};

pub fn execute(action: &str) -> Result<(), String> {
    match action {
        "lock" => {
            // SAFETY: plain Win32 call.
            unsafe { LockWorkStation() }.map_err(|e| format!("lock failed: {e}"))
        }
        "sleep" => {
            // SAFETY: suspends system (hibernate=false, force=false, wake_events_disabled=false).
            let ok = unsafe { SetSuspendState(0, 0, 0) };
            if ok != 0 {
                Ok(())
            } else {
                Err("sleep request rejected by Windows".into())
            }
        }
        "log_off" => {
            // SAFETY: plain Win32 logoff for current session.
            unsafe { ExitWindowsEx(EWX_LOGOFF, SHUTDOWN_REASON(0)) }
                .map_err(|e| format!("log off failed: {e}"))
        }
        "restart" => Command::new("shutdown")
            .args(["/r", "/t", "0"])
            .spawn()
            .map(|_| ())
            .map_err(|e| format!("restart failed: {e}")),
        "shutdown" => Command::new("shutdown")
            .args(["/s", "/t", "0"])
            .spawn()
            .map(|_| ())
            .map_err(|e| format!("shutdown failed: {e}")),
        other => Err(format!("unknown power action: {other}")),
    }
}
