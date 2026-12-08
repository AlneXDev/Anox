//! Identity of the foreground window, read from Win32 on the host's polling thread.
//!
//! Everything here is best-effort: a locked workstation, a process that exits between
//! `GetWindowThreadProcessId` and `OpenProcess`, or a window that disappears mid-poll all
//! produce `None`. The watcher simply skips that tick rather than sending a stale or empty
//! frame. All Win32 access stays in this crate; the host only sees plain Rust values.

use windows::Win32::Foundation::{CloseHandle, HANDLE, HWND};
use windows::Win32::System::Threading::{
    OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION, QueryFullProcessImageNameW,
};
use windows::Win32::UI::WindowsAndMessaging::{
    GetForegroundWindow, GetWindowTextW, GetWindowThreadProcessId,
};
use windows::core::PWSTR;

/// Longest window title sent to the phone, in UTF-16 code units.
pub const MAX_TITLE_CHARS: usize = 256;

/// Room for a long path. `QueryFullProcessImageNameW` reports how much it actually wrote.
const EXE_UNITS: usize = 2048;

/// The foreground window at one instant.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ForegroundApp {
    /// File name only, lowercased: e.g. `discord.exe`.
    pub exe: String,
    /// Window caption, truncated to [`MAX_TITLE_CHARS`] characters.
    pub title: String,
}

/// Reads the current foreground window, or `None` when no desktop/window is available.
pub fn foreground_app() -> Option<ForegroundApp> {
    // SAFETY: every call below uses checked handles and buffers that outlive the call.
    unsafe {
        let hwnd = GetForegroundWindow();
        if hwnd.0.is_null() {
            return None;
        }

        let mut pid = 0u32;
        let _thread = GetWindowThreadProcessId(hwnd, Some(&mut pid));
        if pid == 0 {
            return None;
        }

        let Ok(process) = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) else {
            return None;
        };
        let exe = process_file_name(process);
        let _ = CloseHandle(process);
        let exe = exe?;

        Some(ForegroundApp {
            exe,
            title: window_title(hwnd),
        })
    }
}

/// Must be called with an open handle carrying `PROCESS_QUERY_LIMITED_INFORMATION`.
unsafe fn process_file_name(process: HANDLE) -> Option<String> {
    let mut buffer = vec![0u16; EXE_UNITS];
    let mut written = buffer.len() as u32;
    // SAFETY: `buffer` is writable, `written` describes its length, and the buffer outlives
    // the synchronous call.
    unsafe {
        QueryFullProcessImageNameW(
            process,
            PROCESS_NAME_WIN32,
            PWSTR(buffer.as_mut_ptr()),
            &mut written,
        )
        .ok()?;
    }
    let units = written as usize;
    if units == 0 || units > buffer.len() {
        return None;
    }
    file_name_lower(&String::from_utf16_lossy(&buffer[..units]))
}

/// File name component of a path, lowercased. Pure so the normalisation is unit-testable.
fn file_name_lower(path: &str) -> Option<String> {
    let name = path.rsplit(['\\', '/']).next().unwrap_or(path);
    if name.is_empty() {
        return None;
    }
    Some(name.to_lowercase())
}

/// Must be called with a valid window handle.
unsafe fn window_title(hwnd: HWND) -> String {
    // One spare unit for the NUL `GetWindowTextW` may append when the text fills the buffer.
    let mut buffer = vec![0u16; MAX_TITLE_CHARS + 1];
    // SAFETY: `buffer` is writable and outlives the synchronous call.
    let written = unsafe { GetWindowTextW(hwnd, &mut buffer) };
    let units = if written > 0 {
        (written as usize).min(MAX_TITLE_CHARS)
    } else {
        0
    };
    title_from_units(&buffer[..units])
}

/// Caption from the UTF-16 units Windows wrote, cut at [`MAX_TITLE_CHARS`] characters.
fn title_from_units(units: &[u16]) -> String {
    String::from_utf16_lossy(&units[..units.len().min(MAX_TITLE_CHARS)])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn executable_is_lowercased_file_name_only() {
        assert_eq!(
            file_name_lower(r"C:\Program Files\Discord\Discord.EXE").as_deref(),
            Some("discord.exe")
        );
        assert_eq!(
            file_name_lower(r"C:\Windows\System32\cmd.exe").as_deref(),
            Some("cmd.exe")
        );
        assert_eq!(file_name_lower("chrome.exe").as_deref(), Some("chrome.exe"));
        assert_eq!(file_name_lower(r"C:\path\"), None);
    }

    #[test]
    fn title_is_truncated_to_256_characters() {
        let units = vec![b'a' as u16; 300];
        let title = title_from_units(&units);
        assert_eq!(title.len(), MAX_TITLE_CHARS);
        assert!(title.chars().all(|c| c == 'a'));
        assert_eq!(title_from_units(&[b'h' as u16, b'i' as u16]), "hi");
    }
}
