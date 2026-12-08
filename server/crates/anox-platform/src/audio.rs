//! Per-app and master volume mixer backed by Windows CoreAudio (`IAudioSessionManager2`
//! and `IAudioEndpointVolume`).

use std::collections::HashSet;

use windows::Win32::Foundation::{CloseHandle, HANDLE};
use windows::Win32::Media::Audio::Endpoints::IAudioEndpointVolume;
use windows::Win32::Media::Audio::{
    AudioSessionStateExpired, IAudioSessionControl2, IAudioSessionManager2, IMMDevice,
    IMMDeviceEnumerator, ISimpleAudioVolume, MMDeviceEnumerator, eMultimedia, eRender,
};
use windows::Win32::System::Com::{
    CLSCTX_ALL, COINIT_MULTITHREADED, CoCreateInstance, CoInitializeEx, CoUninitialize,
    CoTaskMemFree,
};
use windows::Win32::System::Diagnostics::ToolHelp::{
    CreateToolhelp32Snapshot, PROCESSENTRY32W, Process32FirstW, Process32NextW, TH32CS_SNAPPROCESS,
};
use windows::Win32::System::Threading::{
    OpenProcess, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION, QueryFullProcessImageNameW,
};
use windows::core::{Interface, PWSTR};

#[derive(Debug, Clone)]
pub struct AudioSessionInfo {
    pub pid: u32,
    pub name: String,
    pub exe: String,
    pub volume: f32,
    pub muted: bool,
    pub is_master: bool,
}

struct ComGuard {
    uninit: bool,
}

impl ComGuard {
    fn enter() -> Self {
        // SAFETY: initializes COM on the calling thread for CoreAudio calls; if already
        // initialized with another apartment model, leave cleanup to that owner.
        let hr = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
        Self { uninit: hr.is_ok() }
    }
}

impl Drop for ComGuard {
    fn drop(&mut self) {
        if self.uninit {
            // SAFETY: matches a successful CoInitializeEx on this thread.
            unsafe { CoUninitialize() };
        }
    }
}

fn default_render_device() -> Option<IMMDevice> {
    // SAFETY: standard COM activation of the default multimedia render endpoint.
    unsafe {
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok()?;
        enumerator.GetDefaultAudioEndpoint(eRender, eMultimedia).ok()
    }
}

pub fn list_sessions() -> Vec<AudioSessionInfo> {
    let _com = ComGuard::enter();
    let Some(device) = default_render_device() else {
        return Vec::new();
    };

    let mut out = Vec::new();

    // Master endpoint volume first (pid = 0).
    // SAFETY: valid device COM interface.
    if let Ok(endpoint) = unsafe { device.Activate::<IAudioEndpointVolume>(CLSCTX_ALL, None) } {
        let volume = unsafe { endpoint.GetMasterVolumeLevelScalar() }.unwrap_or(1.0);
        let muted = unsafe { endpoint.GetMute() }.map(|b| b.as_bool()).unwrap_or(false);
        out.push(AudioSessionInfo {
            pid: 0,
            name: "Master".to_string(),
            exe: "system".to_string(),
            volume: volume.clamp(0.0, 1.0),
            muted,
            is_master: true,
        });
    }

    // Per-app audio sessions.
    let Ok(manager) = (unsafe { device.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None) }) else {
        return out;
    };
    let Ok(enumerator) = (unsafe { manager.GetSessionEnumerator() }) else {
        return out;
    };
    let count = unsafe { enumerator.GetCount() }.unwrap_or(0);
    let mut seen_pids = HashSet::new();

    for idx in 0..count {
        let Ok(control) = (unsafe { enumerator.GetSession(idx) }) else {
            continue;
        };
        let state = unsafe { control.GetState() }.ok();
        if state == Some(AudioSessionStateExpired) {
            continue;
        }
        let Ok(control2) = control.cast::<IAudioSessionControl2>() else {
            continue;
        };
        let pid = unsafe { control2.GetProcessId() }.unwrap_or(0);
        if pid == 0 || !seen_pids.insert(pid) {
            continue;
        }
        let Ok(simple) = control.cast::<ISimpleAudioVolume>() else {
            continue;
        };
        let volume = unsafe { simple.GetMasterVolume() }.unwrap_or(1.0);
        let muted = unsafe { simple.GetMute() }.map(|b| b.as_bool()).unwrap_or(false);
        let (name, exe) = resolve_session_labels(&control2, pid);

        out.push(AudioSessionInfo {
            pid,
            name,
            exe,
            volume: volume.clamp(0.0, 1.0),
            muted,
            is_master: false,
        });
    }

    out
}

pub fn set_volume(pid: u32, volume: f32) -> bool {
    let clamped = if volume.is_finite() {
        volume.clamp(0.0, 1.0)
    } else {
        return false;
    };
    let _com = ComGuard::enter();
    let Some(device) = default_render_device() else {
        return false;
    };

    if pid == 0 {
        let Ok(endpoint) = (unsafe { device.Activate::<IAudioEndpointVolume>(CLSCTX_ALL, None) })
        else {
            return false;
        };
        return unsafe { endpoint.SetMasterVolumeLevelScalar(clamped, std::ptr::null()) }.is_ok();
    }

    let mut applied = false;
    if let Ok(manager) = unsafe { device.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None) }
        && let Ok(enumerator) = unsafe { manager.GetSessionEnumerator() }
    {
        let count = unsafe { enumerator.GetCount() }.unwrap_or(0);
        for idx in 0..count {
            let Ok(control) = (unsafe { enumerator.GetSession(idx) }) else {
                continue;
            };
            let Ok(control2) = control.cast::<IAudioSessionControl2>() else {
                continue;
            };
            if unsafe { control2.GetProcessId() }.unwrap_or(0) == pid
                && let Ok(simple) = control.cast::<ISimpleAudioVolume>()
                && unsafe { simple.SetMasterVolume(clamped, std::ptr::null()) }.is_ok()
            {
                applied = true;
            }
        }
    }
    applied
}

pub fn set_mute(pid: u32, muted: bool) -> bool {
    let _com = ComGuard::enter();
    let Some(device) = default_render_device() else {
        return false;
    };

    if pid == 0 {
        let Ok(endpoint) = (unsafe { device.Activate::<IAudioEndpointVolume>(CLSCTX_ALL, None) })
        else {
            return false;
        };
        return unsafe { endpoint.SetMute(muted, std::ptr::null()) }.is_ok();
    }

    let mut applied = false;
    if let Ok(manager) = unsafe { device.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None) }
        && let Ok(enumerator) = unsafe { manager.GetSessionEnumerator() }
    {
        let count = unsafe { enumerator.GetCount() }.unwrap_or(0);
        for idx in 0..count {
            let Ok(control) = (unsafe { enumerator.GetSession(idx) }) else {
                continue;
            };
            let Ok(control2) = control.cast::<IAudioSessionControl2>() else {
                continue;
            };
            if unsafe { control2.GetProcessId() }.unwrap_or(0) == pid
                && let Ok(simple) = control.cast::<ISimpleAudioVolume>()
                && unsafe { simple.SetMute(muted, std::ptr::null()) }.is_ok()
            {
                applied = true;
            }
        }
    }
    applied
}

fn resolve_session_labels(control2: &IAudioSessionControl2, pid: u32) -> (String, String) {
    let exe = process_exe(pid)
        .or_else(|| exe_from_session_id(control2))
        .or_else(|| process_exe_toolhelp(pid));

    let display = unsafe { control2.GetDisplayName() }.ok().and_then(|pw| {
        let s = unsafe { pw.to_string() }.ok();
        unsafe { CoTaskMemFree(Some(pw.0 as *const _)) };
        s.map(|v| v.trim().to_string())
            .filter(|v| !v.is_empty() && !v.starts_with('@'))
    });

    match (display, exe) {
        (Some(disp), Some(e)) => (disp, e),
        (None, Some(e)) => {
            let short = e.strip_suffix(".exe").unwrap_or(&e);
            (capitalize_first(short), e)
        }
        (Some(disp), None) => (disp.clone(), format!("pid {pid}")),
        (None, None) => (format!("Pid {pid}"), format!("pid {pid}")),
    }
}

fn exe_from_session_id(control2: &IAudioSessionControl2) -> Option<String> {
    let pw = unsafe { control2.GetSessionIdentifier() }.ok()?;
    let raw = unsafe { pw.to_string() }.ok();
    unsafe { CoTaskMemFree(Some(pw.0 as *const _)) };
    let text = raw?;
    // Identifier embeds `...|\Device\...\app.exe%b{guid}`
    let pipe_part = text.split('|').nth(1)?;
    let path_part = pipe_part.split("%b").next().unwrap_or(pipe_part);
    let tail = path_part.rsplit(['\\', '/']).next()?.trim();
    if tail.is_empty() {
        None
    } else {
        Some(tail.to_lowercase())
    }
}

fn process_exe_toolhelp(target_pid: u32) -> Option<String> {
    unsafe {
        let snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0).ok()?;
        let mut entry = PROCESSENTRY32W {
            dwSize: std::mem::size_of::<PROCESSENTRY32W>() as u32,
            ..Default::default()
        };
        let mut result = None;
        if Process32FirstW(snap, &mut entry).is_ok() {
            loop {
                if entry.th32ProcessID == target_pid {
                    let end = entry
                        .szExeFile
                        .iter()
                        .position(|&c| c == 0)
                        .unwrap_or(entry.szExeFile.len());
                    let name = String::from_utf16_lossy(&entry.szExeFile[..end]);
                    if !name.is_empty() {
                        result = Some(name.to_lowercase());
                    }
                    break;
                }
                if Process32NextW(snap, &mut entry).is_err() {
                    break;
                }
            }
        }
        let _ = CloseHandle(snap);
        result
    }
}

fn process_exe(pid: u32) -> Option<String> {
    // SAFETY: queries process image name with limited handle and closes it immediately.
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
        full.rsplit(['\\', '/']).next().map(|s| s.to_lowercase())
    }
}

fn capitalize_first(value: &str) -> String {
    let mut chars = value.chars();
    match chars.next() {
        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
        None => String::new(),
    }
}
