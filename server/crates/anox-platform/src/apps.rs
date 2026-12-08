//! Local Windows app enumeration, icon extraction, and window management (switch, maximize, close, launch).

use std::collections::{HashMap, HashSet};
use std::io::Cursor;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use base64::Engine;
use base64::engine::general_purpose::STANDARD as BASE64;
use image::{DynamicImage, ImageFormat, RgbaImage, imageops::FilterType};
use windows::Win32::Foundation::{CloseHandle, ERROR_ALREADY_EXISTS, GetLastError, HANDLE, HWND, LPARAM, WPARAM};
use windows::Win32::Graphics::Gdi::{
    BI_RGB, BITMAP, BITMAPINFO, BITMAPINFOHEADER, CreateCompatibleDC, DIB_RGB_COLORS, DeleteDC,
    DeleteObject, GetDIBits, GetObjectW,
};
use windows::Win32::Storage::FileSystem::FILE_FLAGS_AND_ATTRIBUTES;
use windows::Win32::System::Com::{COINIT_APARTMENTTHREADED, CoInitializeEx, CoUninitialize};
use windows::Win32::System::Diagnostics::ToolHelp::{
    CreateToolhelp32Snapshot, PROCESSENTRY32W, Process32FirstW, Process32NextW, TH32CS_SNAPPROCESS,
};
use windows::Win32::System::Threading::{
    AttachThreadInput, CreateMutexW, GetCurrentThreadId, GetExitCodeProcess, OpenProcess,
    PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION, PROCESS_TERMINATE,
    QueryFullProcessImageNameW, TerminateProcess,
};
use windows::Win32::UI::Shell::{SHFILEINFOW, SHGFI_ICON, SHGFI_LARGEICON, SHGetFileInfoW, ShellExecuteW};
use windows::Win32::UI::WindowsAndMessaging::{
    BringWindowToTop, DestroyIcon, DispatchMessageW, EnumWindows, GetForegroundWindow, GetIconInfo,
    GetWindowTextLengthW, GetWindowTextW, GetWindowThreadProcessId, HICON, ICONINFO, IsIconic,
    IsWindowVisible, MSG, PM_REMOVE, PeekMessageW, PostMessageW, SW_MAXIMIZE, SW_RESTORE,
    SW_SHOW, SW_SHOWNORMAL, SetForegroundWindow, ShowWindow, TranslateMessage, WM_CLOSE, WM_QUIT,
};
use windows::core::{BOOL, PCWSTR, PWSTR};

#[derive(Debug, Clone)]
pub struct DesktopApp {
    pub name: String,
    pub exe: String,
    pub path: String,
    pub pid: Option<u32>,
    pub running: bool,
    pub focused: bool,
    pub title: Option<String>,
    pub icon_b64: Option<String>,
}

struct EnumState {
    fg: HWND,
    seen_pids: HashSet<u32>,
    entries: Vec<DesktopApp>,
    fetch_icons: bool,
}

unsafe extern "system" fn collect_window(hwnd: HWND, data: LPARAM) -> BOOL {
    // SAFETY: `data` points to `EnumState` for the synchronous `EnumWindows` call.
    let state = unsafe { &mut *(data.0 as *mut EnumState) };
    if !unsafe { IsWindowVisible(hwnd) }.as_bool() {
        return BOOL(1);
    }
    let len = unsafe { GetWindowTextLengthW(hwnd) };
    if len <= 0 {
        return BOOL(1);
    }
    let mut title_buf = vec![0u16; (len as usize + 1).min(256)];
    let written = unsafe { GetWindowTextW(hwnd, &mut title_buf) };
    if written <= 0 {
        return BOOL(1);
    }
    let title = String::from_utf16_lossy(&title_buf[..written as usize]);
    if title.is_empty() || title == "Program Manager" {
        return BOOL(1);
    }

    let mut pid = 0u32;
    unsafe { GetWindowThreadProcessId(hwnd, Some(&mut pid)) };
    if pid == 0 {
        return BOOL(1);
    }

    let Some((exe, full_path)) = process_paths(pid) else {
        return BOOL(1);
    };
    if exe != "applicationframehost.exe" && !state.seen_pids.insert(pid) {
        return BOOL(1);
    }
    if exe == "textinputhost.exe" {
        return BOOL(1);
    }

    let icon_b64 = if state.fetch_icons {
        cached_icon_b64(&full_path)
    } else {
        None
    };
    let friendly = friendly_app_name(&exe, &title);
    let window_title = if friendly.eq_ignore_ascii_case(&title) {
        None
    } else {
        Some(title)
    };

    state.entries.push(DesktopApp {
        name: friendly,
        exe,
        path: full_path,
        pid: Some(pid),
        running: true,
        focused: hwnd == state.fg,
        title: window_title,
        icon_b64,
    });
    BOOL(1)
}

pub fn list_apps() -> Vec<DesktopApp> {
    list_apps_inner(true)
}

/// Fast process + Start Menu enumeration skipping icon extraction & PNG encoding.
pub fn list_apps_no_icons() -> Vec<DesktopApp> {
    list_apps_inner(false)
}

fn list_apps_inner(fetch_icons: bool) -> Vec<DesktopApp> {
    let co = unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) };
    let fg = unsafe { GetForegroundWindow() };
    let mut state = EnumState {
        fg,
        seen_pids: HashSet::new(),
        entries: Vec::new(),
        fetch_icons,
    };

    unsafe {
        let _ = EnumWindows(Some(collect_window), LPARAM(&mut state as *mut _ as isize));
    }

    let running_exes: HashSet<String> = state.entries.iter().map(|e| e.exe.clone()).collect();
    let mut installed = cached_start_menu(&running_exes, fetch_icons);
    state.entries.append(&mut installed);
    if co.is_ok() {
        unsafe { CoUninitialize() };
    }
    state.entries
}

type ShortcutCache = Mutex<Option<(Instant, bool, Vec<DesktopApp>)>>;
static SHORTCUT_CACHE: OnceLock<ShortcutCache> = OnceLock::new();
const SHORTCUT_TTL: Duration = Duration::from_secs(60);

fn cached_start_menu(running_exes: &HashSet<String>, fetch_icons: bool) -> Vec<DesktopApp> {
    let lock = SHORTCUT_CACHE.get_or_init(|| Mutex::new(None));
    if let Ok(mut guard) = lock.lock() {
        let fresh = !matches!(
            guard.as_ref(),
            Some((at, has_icons, _)) if at.elapsed() < SHORTCUT_TTL && (*has_icons || !fetch_icons)
        );
        if fresh {
            *guard = Some((
                Instant::now(),
                fetch_icons,
                scan_start_menu(&HashSet::new(), fetch_icons),
            ));
        }
        if let Some((_, _, list)) = guard.as_ref() {
            return list
                .iter()
                .filter(|app| !running_exes.contains(&app.exe))
                .cloned()
                .collect();
        }
    }
    scan_start_menu(running_exes, fetch_icons)
}

fn bring_to_foreground(hwnd: HWND, maximize: bool) -> bool {
    unsafe {
        if IsIconic(hwnd).as_bool() {
            let _ = ShowWindow(hwnd, SW_RESTORE);
        }
        let fg = GetForegroundWindow();
        let fg_tid = if !fg.0.is_null() {
            GetWindowThreadProcessId(fg, None)
        } else {
            0
        };
        let cur_tid = GetCurrentThreadId();
        let attached = fg_tid != 0 && fg_tid != cur_tid && AttachThreadInput(cur_tid, fg_tid, true).as_bool();
        let _ = ShowWindow(hwnd, if maximize { SW_MAXIMIZE } else { SW_SHOW });
        let _ = BringWindowToTop(hwnd);
        let ok = SetForegroundWindow(hwnd).as_bool();
        if attached {
            let _ = AttachThreadInput(cur_tid, fg_tid, false);
        }
        ok
    }
}

pub fn pump_messages_once() -> bool {
    let mut msg = MSG::default();
    // SAFETY: pumps pending Win32 messages on the calling thread's message queue (for tray-icon).
    unsafe {
        while PeekMessageW(&mut msg, None, 0, 0, PM_REMOVE).as_bool() {
            if msg.message == WM_QUIT {
                return false;
            }
            let _ = TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
    true
}

struct FindPrefix {
    prefix: String,
    hwnd: Option<HWND>,
}

unsafe extern "system" fn match_title_prefix(hwnd: HWND, data: LPARAM) -> BOOL {
    let state = unsafe { &mut *(data.0 as *mut FindPrefix) };
    if !unsafe { IsWindowVisible(hwnd) }.as_bool() {
        return BOOL(1);
    }
    let len = unsafe { GetWindowTextLengthW(hwnd) };
    if len <= 0 {
        return BOOL(1);
    }
    let mut buf = vec![0u16; (len as usize + 1).min(256)];
    let written = unsafe { GetWindowTextW(hwnd, &mut buf) };
    if written <= 0 {
        return BOOL(1);
    }
    let title = String::from_utf16_lossy(&buf[..written as usize]);
    let mut pid = 0u32;
    unsafe { GetWindowThreadProcessId(hwnd, Some(&mut pid)) };
    if pid != 0
        && title.starts_with(&state.prefix)
        && process_paths(pid).is_some_and(|(exe, _)| exe == "anox-app.exe")
    {
        state.hwnd = Some(hwnd);
        return BOOL(0);
    }
    BOOL(1)
}

pub struct SingleInstanceGuard(HANDLE);

impl Drop for SingleInstanceGuard {
    fn drop(&mut self) {
        if !self.0.is_invalid() {
            // SAFETY: owns mutex handle returned by CreateMutexW.
            let _ = unsafe { CloseHandle(self.0) };
        }
    }
}

/// Acquires a named Win32 mutex; returns `None` when another instance already owns it.
pub fn acquire_single_instance(name: &str) -> Option<SingleInstanceGuard> {
    let wide: Vec<u16> = name.encode_utf16().chain(std::iter::once(0)).collect();
    // SAFETY: valid NUL-terminated UTF-16 string.
    let handle = unsafe { CreateMutexW(None, false, PCWSTR(wide.as_ptr())) }.ok()?;
    let already = unsafe { GetLastError() } == ERROR_ALREADY_EXISTS;
    if already {
        let _ = unsafe { CloseHandle(handle) };
        None
    } else {
        Some(SingleInstanceGuard(handle))
    }
}

pub fn is_pid_alive(pid: u32) -> bool {
    if pid == 0 {
        return false;
    }
    // SAFETY: queries process exit status with limited query handle and closes immediately.
    unsafe {
        let Ok(handle) = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) else {
            return false;
        };
        let mut code = 0u32;
        let ok = GetExitCodeProcess(handle, &mut code).is_ok();
        let _ = CloseHandle(handle);
        ok && code == 259 // STILL_ACTIVE
    }
}

pub fn focus_window_by_prefix(prefix: &str) -> bool {
    let mut state = FindPrefix {
        prefix: prefix.to_string(),
        hwnd: None,
    };
    unsafe {
        let _ = EnumWindows(
            Some(match_title_prefix),
            LPARAM(&mut state as *mut _ as isize),
        );
    }
    match state.hwnd {
        Some(hwnd) => bring_to_foreground(hwnd, false),
        None => false,
    }
}

pub fn round_own_windows() {
    let pid = std::process::id();
    if let Some(hwnd) = find_hwnd_for_pid(pid) {
        unsafe {
            if !IsWindowVisible(hwnd).as_bool() {
                let _ = ShowWindow(hwnd, SW_SHOWNORMAL);
            }
        }
        crate::enable_win11_rounded_corners(hwnd.0 as isize);
    }
}

struct FindAnoxApp {
    self_pid: u32,
    hwnd: Option<HWND>,
}

unsafe extern "system" fn match_anox_app_hwnd(hwnd: HWND, data: LPARAM) -> BOOL {
    let state = unsafe { &mut *(data.0 as *mut FindAnoxApp) };
    let mut pid = 0u32;
    unsafe { GetWindowThreadProcessId(hwnd, Some(&mut pid)) };
    if pid != 0
        && pid != state.self_pid
        && process_paths(pid).is_some_and(|(exe, _)| exe == "anox-app.exe")
    {
        let mut rect = windows::Win32::Foundation::RECT::default();
        if unsafe { windows::Win32::UI::WindowsAndMessaging::GetWindowRect(hwnd, &mut rect) }.is_ok()
            && (rect.right - rect.left) > 120
            && (rect.bottom - rect.top) > 120
        {
            state.hwnd = Some(hwnd);
            return BOOL(0);
        }
    }
    BOOL(1)
}

/// Finds an existing `anox-app.exe` main window (even if borderless with empty title or
/// hidden) and brings it to the foreground. Returns `false` if no GUI window exists.
pub fn focus_existing_anox_app() -> bool {
    let mut state = FindAnoxApp {
        self_pid: std::process::id(),
        hwnd: None,
    };
    unsafe {
        let _ = EnumWindows(
            Some(match_anox_app_hwnd),
            LPARAM(&mut state as *mut _ as isize),
        );
    }
    if let Some(hwnd) = state.hwnd {
        unsafe {
            let _ = ShowWindow(hwnd, SW_SHOWNORMAL);
        }
        bring_to_foreground(hwnd, false);
        true
    } else {
        false
    }
}

/// Terminates any hung/windowless `anox-app.exe` processes holding the singleton lock without a window.
pub fn reclaim_windowless_anox_app() {
    let self_pid = std::process::id();
    let Ok(snap) = (unsafe { CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) }) else {
        return;
    };
    let mut entry = PROCESSENTRY32W {
        dwSize: std::mem::size_of::<PROCESSENTRY32W>() as u32,
        ..Default::default()
    };
    let mut killed_any = false;
    if unsafe { Process32FirstW(snap, &mut entry) }.is_ok() {
        loop {
            let pid = entry.th32ProcessID;
            if pid != 0 && pid != self_pid {
                let end = entry
                    .szExeFile
                    .iter()
                    .position(|&c| c == 0)
                    .unwrap_or(entry.szExeFile.len());
                let exe = String::from_utf16_lossy(&entry.szExeFile[..end]);
                if exe.eq_ignore_ascii_case("anox-app.exe")
                    && find_hwnd_for_pid(pid).is_none()
                    && let Ok(proc_h) = unsafe { OpenProcess(PROCESS_TERMINATE, false, pid) }
                {
                    let _ = unsafe { TerminateProcess(proc_h, 1) };
                    let _ = unsafe { CloseHandle(proc_h) };
                    killed_any = true;
                }
            }
            if unsafe { Process32NextW(snap, &mut entry) }.is_err() {
                break;
            }
        }
    }
    let _ = unsafe { CloseHandle(snap) };
    if killed_any {
        std::thread::sleep(Duration::from_millis(180));
    }
}

pub fn focus_pid(pid: u32) -> bool {
    let Some(hwnd) = find_hwnd_for_pid(pid) else {
        return false;
    };
    bring_to_foreground(hwnd, false)
}

pub fn maximize_pid(pid: u32) -> bool {
    let Some(hwnd) = find_hwnd_for_pid(pid) else {
        return false;
    };
    bring_to_foreground(hwnd, true)
}

pub fn close_pid(pid: u32) -> bool {
    let Some(hwnd) = find_hwnd_for_pid(pid) else {
        return false;
    };
    unsafe { PostMessageW(Some(hwnd), WM_CLOSE, WPARAM(0), LPARAM(0)).is_ok() }
}

pub fn launch_path(path: &str) -> bool {
    if path.is_empty() || path.as_bytes().contains(&0) {
        return false;
    }
    let verb: Vec<u16> = "open\0".encode_utf16().collect();
    let target: Vec<u16> = path.encode_utf16().chain(std::iter::once(0)).collect();
    let res = unsafe {
        ShellExecuteW(
            None,
            PCWSTR(verb.as_ptr()),
            PCWSTR(target.as_ptr()),
            None,
            None,
            SW_SHOWNORMAL,
        )
    };
    res.0 as usize > 32
}

struct FindPid {
    pid: u32,
    hwnd: Option<HWND>,
}

unsafe extern "system" fn match_pid(hwnd: HWND, data: LPARAM) -> BOOL {
    let state = unsafe { &mut *(data.0 as *mut FindPid) };
    if !unsafe { IsWindowVisible(hwnd) }.as_bool() {
        return BOOL(1);
    }
    if unsafe { GetWindowTextLengthW(hwnd) } <= 0 {
        return BOOL(1);
    }
    let mut pid = 0u32;
    unsafe { GetWindowThreadProcessId(hwnd, Some(&mut pid)) };
    if pid == state.pid {
        state.hwnd = Some(hwnd);
        return BOOL(0);
    }
    BOOL(1)
}

fn find_hwnd_for_pid(pid: u32) -> Option<HWND> {
    let mut state = FindPid { pid, hwnd: None };
    unsafe {
        let _ = EnumWindows(Some(match_pid), LPARAM(&mut state as *mut _ as isize));
    }
    state.hwnd
}

fn process_paths(pid: u32) -> Option<(String, String)> {
    unsafe {
        let handle: HANDLE = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
        let mut buf = vec![0u16; 1024];
        let mut len = buf.len() as u32;
        let ok = QueryFullProcessImageNameW(
            handle,
            PROCESS_NAME_WIN32,
            PWSTR(buf.as_mut_ptr()),
            &mut len,
        )
        .is_ok();
        let _ = CloseHandle(handle);
        if !ok || len == 0 {
            return None;
        }
        let full = String::from_utf16_lossy(&buf[..len as usize]);
        let exe = full.rsplit(['\\', '/']).next()?.to_lowercase();
        Some((exe, full))
    }
}

fn scan_start_menu(running_exes: &HashSet<String>, fetch_icons: bool) -> Vec<DesktopApp> {
    let mut roots: Vec<PathBuf> = Vec::new();
    if let Some(ad) = std::env::var_os("APPDATA") {
        roots.push(PathBuf::from(ad).join(r"Microsoft\Windows\Start Menu\Programs"));
    }
    if let Some(pd) = std::env::var_os("ProgramData") {
        roots.push(PathBuf::from(pd).join(r"Microsoft\Windows\Start Menu\Programs"));
    }

    let mut out = Vec::new();
    let mut seen_names = HashSet::new();
    for root in roots {
        collect_shortcuts(&root, 0, running_exes, fetch_icons, &mut seen_names, &mut out);
    }
    out.sort_by_key(|a| a.name.to_lowercase());
    out.truncate(64);
    out
}

fn collect_shortcuts(
    dir: &Path,
    depth: u8,
    running_exes: &HashSet<String>,
    fetch_icons: bool,
    seen_names: &mut HashSet<String>,
    out: &mut Vec<DesktopApp>,
) {
    if depth > 2 || out.len() >= 120 {
        return;
    }
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        if out.len() >= 64 {
            break;
        }
        let path = entry.path();
        if path.is_dir() {
            collect_shortcuts(&path, depth + 1, running_exes, fetch_icons, seen_names, out);
            continue;
        }
        if path.extension().and_then(|s| s.to_str()).map(|s| s.eq_ignore_ascii_case("lnk"))
            != Some(true)
        {
            continue;
        }
        let Some(stem) = path.file_stem().and_then(|s| s.to_str()) else {
            continue;
        };
        let lower = stem.to_lowercase();
        if lower.contains("uninstall") || lower.contains("help") || lower.contains("readme") {
            continue;
        }
        if !seen_names.insert(lower.clone()) {
            continue;
        }
        let guessed_exe = format!("{lower}.exe");
        if running_exes.contains(&guessed_exe) {
            continue;
        }
        let full_path = path.to_string_lossy().into_owned();
        let icon_b64 = if fetch_icons {
            cached_icon_b64(&full_path)
        } else {
            None
        };
        out.push(DesktopApp {
            name: stem.to_string(),
            exe: guessed_exe,
            path: full_path,
            pid: None,
            running: false,
            focused: false,
            title: None,
            icon_b64,
        });
    }
}

fn friendly_app_name(exe: &str, window_title: &str) -> String {
    let known = match exe {
        "code.exe" => Some("Visual Studio Code"),
        "chrome.exe" => Some("Google Chrome"),
        "msedge.exe" => Some("Microsoft Edge"),
        "firefox.exe" => Some("Firefox"),
        "brave.exe" => Some("Brave"),
        "opera.exe" => Some("Opera"),
        "discord.exe" => Some("Discord"),
        "spotify.exe" => Some("Spotify"),
        "explorer.exe" => Some("File Explorer"),
        "windowsterminal.exe" | "wt.exe" => Some("Windows Terminal"),
        "powershell.exe" | "pwsh.exe" => Some("PowerShell"),
        "cmd.exe" => Some("Command Prompt"),
        "notepad.exe" => Some("Notepad"),
        "notepad++.exe" => Some("Notepad++"),
        "obs64.exe" | "obs32.exe" => Some("OBS Studio"),
        "vlc.exe" => Some("VLC Media Player"),
        "steam.exe" | "steamwebhelper.exe" => Some("Steam"),
        "winword.exe" => Some("Microsoft Word"),
        "excel.exe" => Some("Microsoft Excel"),
        "powerpnt.exe" => Some("Microsoft PowerPoint"),
        "onenote.exe" => Some("OneNote"),
        "outlook.exe" | "olk.exe" => Some("Outlook"),
        "slack.exe" => Some("Slack"),
        "teams.exe" | "ms-teams.exe" => Some("Microsoft Teams"),
        "telegram.exe" => Some("Telegram"),
        "whatsapp.exe" => Some("WhatsApp"),
        "blender.exe" => Some("Blender"),
        "photoshop.exe" => Some("Adobe Photoshop"),
        "premiere.exe" | "adobe premiere pro.exe" => Some("Premiere Pro"),
        "taskmgr.exe" => Some("Task Manager"),
        "systemsettings.exe" | "applicationframehost.exe" => None,
        _ => None,
    };
    if let Some(name) = known {
        return name.to_string();
    }
    if let Some((_, tail)) = window_title.rsplit_once(" - ") {
        let trimmed = tail.trim();
        if !trimmed.is_empty() && trimmed.len() <= 36 {
            return trimmed.to_string();
        }
    }
    let stem = exe.strip_suffix(".exe").unwrap_or(exe);
    let mut chars = stem.chars();
    match chars.next() {
        Some(first) => format!("{}{}", first.to_uppercase(), chars.as_str()),
        None => window_title.to_string(),
    }
}

static ICON_CACHE: OnceLock<Mutex<HashMap<String, Option<String>>>> = OnceLock::new();

fn cached_icon_b64(path: &str) -> Option<String> {
    let lock = ICON_CACHE.get_or_init(|| Mutex::new(HashMap::new()));
    if let Ok(guard) = lock.lock()
        && let Some(cached) = guard.get(path)
    {
        return cached.clone();
    }
    let extracted = extract_icon_png_b64(path);
    if let Ok(mut guard) = lock.lock() {
        if guard.len() > 256 {
            guard.clear();
        }
        guard.insert(path.to_string(), extracted.clone());
    }
    extracted
}

fn extract_icon_png_b64(path: &str) -> Option<String> {
    if path.is_empty() || path.as_bytes().contains(&0) {
        return None;
    }
    let wide: Vec<u16> = path.encode_utf16().chain(std::iter::once(0)).collect();
    let mut shfi = SHFILEINFOW::default();
    let res = unsafe {
        SHGetFileInfoW(
            PCWSTR(wide.as_ptr()),
            FILE_FLAGS_AND_ATTRIBUTES(0),
            Some(&mut shfi),
            std::mem::size_of::<SHFILEINFOW>() as u32,
            SHGFI_ICON | SHGFI_LARGEICON,
        )
    };
    if res == 0 || shfi.hIcon.is_invalid() {
        return None;
    }
    let rgba = hicon_to_rgba(shfi.hIcon);
    let _ = unsafe { DestroyIcon(shfi.hIcon) };
    let img = rgba?;
    let resized = if img.width() > 48 || img.height() > 48 {
        DynamicImage::ImageRgba8(img)
            .resize_exact(48, 48, FilterType::Triangle)
            .to_rgba8()
    } else {
        img
    };
    let mut png = Vec::new();
    DynamicImage::ImageRgba8(resized)
        .write_to(&mut Cursor::new(&mut png), ImageFormat::Png)
        .ok()?;
    Some(BASE64.encode(png))
}

fn hicon_to_rgba(icon: HICON) -> Option<RgbaImage> {
    let mut info = ICONINFO::default();
    unsafe { GetIconInfo(icon, &mut info).ok()? };
    let color_bmp = info.hbmColor;
    let mask_bmp = info.hbmMask;

    let result = if !color_bmp.is_invalid() {
        read_bitmap_rgba(color_bmp, mask_bmp)
    } else {
        None
    };

    if !color_bmp.is_invalid() {
        let _ = unsafe { DeleteObject(color_bmp.into()) };
    }
    if !mask_bmp.is_invalid() {
        let _ = unsafe { DeleteObject(mask_bmp.into()) };
    }
    result
}

fn read_bitmap_rgba(
    color_bmp: windows::Win32::Graphics::Gdi::HBITMAP,
    mask_bmp: windows::Win32::Graphics::Gdi::HBITMAP,
) -> Option<RgbaImage> {
    let mut bmp = BITMAP::default();
    let got = unsafe {
        GetObjectW(
            color_bmp.into(),
            std::mem::size_of::<BITMAP>() as i32,
            Some(&mut bmp as *mut _ as *mut _),
        )
    };
    if got == 0 || bmp.bmWidth <= 0 || bmp.bmHeight <= 0 || bmp.bmWidth > 256 || bmp.bmHeight > 256 {
        return None;
    }
    let w = bmp.bmWidth as u32;
    let h = bmp.bmHeight as u32;
    let hdc = unsafe { CreateCompatibleDC(None) };
    if hdc.is_invalid() {
        return None;
    }

    let mut bmi = BITMAPINFO {
        bmiHeader: BITMAPINFOHEADER {
            biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
            biWidth: bmp.bmWidth,
            biHeight: -bmp.bmHeight,
            biPlanes: 1,
            biBitCount: 32,
            biCompression: BI_RGB.0,
            ..Default::default()
        },
        ..Default::default()
    };

    let mut bgra = vec![0u8; (w as usize) * (h as usize) * 4];
    let lines = unsafe {
        GetDIBits(
            hdc,
            color_bmp,
            0,
            h,
            Some(bgra.as_mut_ptr() as *mut _),
            &mut bmi,
            DIB_RGB_COLORS,
        )
    };
    if lines == 0 {
        let _ = unsafe { DeleteDC(hdc) };
        return None;
    }

    let has_alpha = bgra.as_chunks::<4>().0.iter().any(|px| px[3] != 0);
    let mut mask_bgra = Vec::new();
    if !has_alpha && !mask_bmp.is_invalid() {
        mask_bgra.resize(bgra.len(), 0u8);
        let _ = unsafe {
            GetDIBits(
                hdc,
                mask_bmp,
                0,
                h,
                Some(mask_bgra.as_mut_ptr() as *mut _),
                &mut bmi,
                DIB_RGB_COLORS,
            )
        };
    }
    let _ = unsafe { DeleteDC(hdc) };

    let mut img = RgbaImage::new(w, h);
    for y in 0..h {
        for x in 0..w {
            let idx = ((y as usize) * (w as usize) + (x as usize)) * 4;
            let b = bgra[idx];
            let g = bgra[idx + 1];
            let r = bgra[idx + 2];
            let a = if has_alpha {
                bgra[idx + 3]
            } else if !mask_bgra.is_empty() && mask_bgra[idx] > 127 {
                0
            } else {
                255
            };
            img.put_pixel(x, y, image::Rgba([r, g, b, a]));
        }
    }
    Some(img)
}
