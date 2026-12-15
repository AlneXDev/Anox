//! Windows integration. This is the only crate allowed to contain `unsafe`.
//!
//! Phase 0 ships display topology, because the phone needs monitor bounds before it can
//! offer a monitor map or edge-wrapping. SendInput / precision-touchpad injection land
//! here in Phase 1–2.

#![allow(unsafe_code)]

pub mod apps;
pub mod audio;
pub mod clipboard;
pub mod foreground;
pub mod gamepad;
pub mod input;
pub mod media;
pub mod power;
pub mod screen;

use std::fmt;
use windows::Win32::Foundation::{HWND, LPARAM, RECT};
use windows::Win32::Graphics::Dwm::{DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND, DwmSetWindowAttribute};
use windows::Win32::Graphics::Gdi::{
    EnumDisplayMonitors, GetMonitorInfoW, HDC, HMONITOR, MONITORINFO,
};
use windows::Win32::UI::HiDpi::{
    DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2, SetProcessDpiAwarenessContext,
};
use windows::Win32::UI::WindowsAndMessaging::MONITORINFOF_PRIMARY;
use windows::core::BOOL;

/// Opts the current process into Per-Monitor V2 DPI awareness so monitor capture and
/// cursor coordinates stay native 1:1 physical pixels regardless of Windows display scaling.
pub fn enable_per_monitor_dpi() {
    unsafe {
        let _ = SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    }
}

/// One physical or virtual display.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Monitor {
    pub x: i32,
    pub y: i32,
    pub width: i32,
    pub height: i32,
    /// Usable area, excluding the taskbar and docked appbars.
    pub work: (i32, i32, i32, i32),
    pub primary: bool,
}

impl Monitor {
    pub fn right(&self) -> i32 {
        self.x + self.width
    }

    pub fn bottom(&self) -> i32 {
        self.y + self.height
    }
}

impl fmt::Display for Monitor {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "{}x{} at ({}, {})",
            self.width, self.height, self.x, self.y
        )?;
        if self.primary {
            write!(f, " [primary]")?;
        }
        Ok(())
    }
}

unsafe extern "system" fn collect(
    monitor: HMONITOR,
    _dc: HDC,
    _rect: *mut RECT,
    data: LPARAM,
) -> BOOL {
    // SAFETY: `data` is the `&mut Vec<Monitor>` we passed in `monitors()`; it outlives the
    // enumeration and Windows calls back synchronously on this thread.
    let out = unsafe { &mut *(data.0 as *mut Vec<Monitor>) };

    let mut info = MONITORINFO {
        cbSize: std::mem::size_of::<MONITORINFO>() as u32,
        ..Default::default()
    };

    // SAFETY: `info` is a valid, correctly-sized MONITORINFO for this call.
    if unsafe { GetMonitorInfoW(monitor, &mut info) }.as_bool() {
        out.push(Monitor {
            x: info.rcMonitor.left,
            y: info.rcMonitor.top,
            width: info.rcMonitor.right - info.rcMonitor.left,
            height: info.rcMonitor.bottom - info.rcMonitor.top,
            work: (
                info.rcWork.left,
                info.rcWork.top,
                info.rcWork.right - info.rcWork.left,
                info.rcWork.bottom - info.rcWork.top,
            ),
            primary: info.dwFlags & MONITORINFOF_PRIMARY != 0,
        });
    }
    BOOL(1)
}

/// Every attached display, in Windows' enumeration order.
pub fn monitors() -> Vec<Monitor> {
    let mut out: Vec<Monitor> = Vec::with_capacity(2);
    // SAFETY: passing a valid out-parameter that the callback writes through; the call is
    // synchronous, so the borrow cannot outlive `out`.
    unsafe {
        let _ = EnumDisplayMonitors(
            None,
            None,
            Some(collect),
            LPARAM(&mut out as *mut _ as isize),
        );
    }
    out
}

/// Bounding box covering every display: `(x, y, width, height)`.
pub fn virtual_bounds() -> Option<(i32, i32, i32, i32)> {
    let monitors = monitors();
    let first = monitors.first()?;
    let (mut left, mut top, mut right, mut bottom) =
        (first.x, first.y, first.right(), first.bottom());
    for m in &monitors[1..] {
        left = left.min(m.x);
        top = top.min(m.y);
        right = right.max(m.right());
        bottom = bottom.max(m.bottom());
    }
    Some((left, top, right - left, bottom - top))
}

/// Returns the primary non-zero network adapter MAC address formatted as `AA:BB:CC:DD:EE:FF`.
pub fn primary_mac_address() -> Option<String> {
    use windows::Win32::NetworkManagement::IpHelper::{GetAdaptersInfo, IP_ADAPTER_INFO};

    let mut size = 0u32;
    // SAFETY: first call queries required byte length.
    unsafe { GetAdaptersInfo(None, &mut size) };
    if size == 0 {
        return None;
    }
    let mut buf = vec![0u8; size as usize];
    let head = buf.as_mut_ptr() as *mut IP_ADAPTER_INFO;
    // SAFETY: `buf` is at least `size` bytes and properly aligned for `IP_ADAPTER_INFO`?
    // Allocate a Vec of IP_ADAPTER_INFO structs so alignment is guaranteed.
    let count = (size as usize).div_ceil(std::mem::size_of::<IP_ADAPTER_INFO>());
    let mut structs: Vec<IP_ADAPTER_INFO> = vec![unsafe { std::mem::zeroed() }; count];
    let mut actual = (structs.len() * std::mem::size_of::<IP_ADAPTER_INFO>()) as u32;
    let err = unsafe { GetAdaptersInfo(Some(structs.as_mut_ptr()), &mut actual) };
    let _ = head;
    if err != 0 {
        return None;
    }

    let mut cur: *const IP_ADAPTER_INFO = structs.as_ptr();
    while !cur.is_null() {
        // SAFETY: `cur` points within `structs` linked list populated by Windows.
        let info = unsafe { &*cur };
        if info.AddressLength == 6 {
            let mac = &info.Address[..6];
            if mac.iter().any(|&b| b != 0) {
                return Some(format!(
                    "{:02X}:{:02X}:{:02X}:{:02X}:{:02X}:{:02X}",
                    mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]
                ));
            }
        }
        cur = info.Next;
    }
    None
}

/// Raises the calling thread to time-critical and asks Windows for 1 ms timer resolution.
///
/// Called once on the input thread. The scheduler hint is per-thread; the timer resolution
/// is process-wide, which is what we want for a latency-critical path.
pub fn boost_current_thread() {
    use windows::Win32::Media::timeBeginPeriod;
    use windows::Win32::System::Threading::{
        GetCurrentThread, SetThreadPriority, THREAD_PRIORITY_TIME_CRITICAL,
    };

    // SAFETY: both calls take plain values and affect only this process/thread.
    unsafe {
        let _ = SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL);
        let _ = timeBeginPeriod(1);
    }
}

type Poly2D = Vec<(f32, f32)>;

fn anox_polygons() -> (Poly2D, Poly2D) {
    fn push_quad(pts: &mut Vec<(f32, f32)>, p0: (f32, f32), p1: (f32, f32), p2: (f32, f32)) {
        for i in 1..=8 {
            let t = (i as f32) / 8.0;
            let u = 1.0 - t;
            pts.push((
                u * u * p0.0 + 2.0 * u * t * p1.0 + t * t * p2.0,
                u * u * p0.1 + 2.0 * u * t * p1.1 + t * t * p2.1,
            ));
        }
    }

    let mut white_poly = vec![(0.245, 0.725), (0.460, 0.255)];
    push_quad(&mut white_poly, (0.460, 0.255), (0.500, 0.185), (0.540, 0.255));
    white_poly.push((0.632, 0.455));
    push_quad(&mut white_poly, (0.632, 0.455), (0.646, 0.485), (0.614, 0.500));
    white_poly.push((0.515, 0.415));
    push_quad(&mut white_poly, (0.515, 0.415), (0.495, 0.398), (0.478, 0.432));
    white_poly.push((0.365, 0.725));
    push_quad(&mut white_poly, (0.365, 0.725), (0.355, 0.760), (0.305, 0.760));
    push_quad(&mut white_poly, (0.305, 0.760), (0.235, 0.760), (0.245, 0.725));

    let mut shade_poly = vec![(0.578, 0.572), (0.654, 0.532)];
    push_quad(&mut shade_poly, (0.654, 0.532), (0.678, 0.520), (0.692, 0.555));
    shade_poly.push((0.755, 0.725));
    push_quad(&mut shade_poly, (0.755, 0.725), (0.765, 0.760), (0.695, 0.760));
    shade_poly.push((0.642, 0.760));
    push_quad(&mut shade_poly, (0.642, 0.760), (0.625, 0.760), (0.614, 0.725));
    shade_poly.push((0.568, 0.605));
    push_quad(&mut shade_poly, (0.568, 0.605), (0.556, 0.584), (0.578, 0.572));

    (white_poly, shade_poly)
}

fn point_in_poly(px: f32, py: f32, poly: &[(f32, f32)]) -> bool {
    let mut inside = false;
    let n = poly.len();
    let mut j = n - 1;
    for i in 0..n {
        let (xi, yi) = poly[i];
        let (xj, yj) = poly[j];
        let intersect = ((yi > py) != (yj > py))
            && (px < (xj - xi) * (py - yi) / ((yj - yi).abs().max(1e-6) * (yj - yi).signum()) + xi);
        if intersect {
            inside = !inside;
        }
        j = i;
    }
    inside
}

/// Renders anti-aliased white-alpha RGBA masks (`size`×`size`, 4×4 SSAA) for the primary ribbon
/// and shaded wing so GPU UIs can tint and animate the mark at retina crispness.
pub fn build_anox_mark_masks_rgba(size: u32) -> (Vec<u8>, Vec<u8>) {
    let s = size.max(32) as usize;
    let mut arm_rgba = vec![0u8; s * s * 4];
    let mut wing_rgba = vec![0u8; s * s * 4];
    let (white_poly, shade_poly) = anox_polygons();

    for y in 0..s {
        for x in 0..s {
            let mut acc_arm = 0.0f32;
            let mut acc_wing = 0.0f32;
            for sy in 0..4 {
                for sx in 0..4 {
                    let fx = (x as f32 + (sx as f32 + 0.5) * 0.25) / (s as f32);
                    let fy = (y as f32 + (sy as f32 + 0.5) * 0.25) / (s as f32);
                    if point_in_poly(fx, fy, &white_poly) {
                        acc_arm += 255.0;
                    }
                    if point_in_poly(fx, fy, &shade_poly) {
                        acc_wing += 255.0;
                    }
                }
            }
            let idx = (y * s + x) * 4;
            let a_arm = (acc_arm / 16.0).round() as u8;
            if a_arm > 0 {
                arm_rgba[idx] = 255;
                arm_rgba[idx + 1] = 255;
                arm_rgba[idx + 2] = 255;
                arm_rgba[idx + 3] = a_arm;
            }
            let a_wing = (acc_wing / 16.0).round() as u8;
            if a_wing > 0 {
                wing_rgba[idx] = 255;
                wing_rgba[idx + 1] = 255;
                wing_rgba[idx + 2] = 255;
                wing_rgba[idx + 3] = a_wing;
            }
        }
    }
    (arm_rgba, wing_rgba)
}

#[inline]
fn liquid_hash(x: i32, y: i32) -> f32 {
    let mut n = x.wrapping_mul(374_761_393).wrapping_add(y.wrapping_mul(668_265_263));
    n = (n ^ (n >> 13)).wrapping_mul(1_274_126_177);
    ((n ^ (n >> 16)) & 0x7fff_ffff) as f32 / (0x7fff_ffff_u32 as f32)
}

fn liquid_noise(x: f32, y: f32) -> f32 {
    let ix = x.floor() as i32;
    let iy = y.floor() as i32;
    let fx = x - (ix as f32);
    let fy = y - (iy as f32);
    let ux = fx * fx * (3.0 - 2.0 * fx);
    let uy = fy * fy * (3.0 - 2.0 * fy);
    let a = liquid_hash(ix, iy);
    let b = liquid_hash(ix + 1, iy);
    let c = liquid_hash(ix, iy + 1);
    let d = liquid_hash(ix + 1, iy + 1);
    let top = a + (b - a) * ux;
    let bot = c + (d - c) * ux;
    top + (bot - top) * uy
}

fn liquid_fbm(mut x: f32, mut y: f32) -> f32 {
    let mut v = 0.0f32;
    let mut a = 0.55f32;
    for _ in 0..4 {
        v += a * liquid_noise(x, y);
        let nx = x * 1.9 - y * 0.7;
        let ny = x * 0.7 + y * 1.9;
        x = nx;
        y = ny;
        a *= 0.5;
    }
    v
}

/// Default Flux liquid cyan-lime 4-stop color ramp.
pub const FLUX_EMBLEM_STOPS: [(u8, u8, u8); 4] = [
    (20, 108, 255),
    (0, 212, 255),
    (46, 238, 168),
    (166, 255, 58),
];

/// Returns the 4-stop marbled emblem ramp matching a desktop theme ID (`flux`, `anox`, `paper`, `forest`, `ocean`).
pub fn theme_emblem_stops(theme_id: &str) -> [(u8, u8, u8); 4] {
    match theme_id.trim().to_ascii_lowercase().as_str() {
        "anox" | "obsidian" => [
            (138, 152, 178),
            (195, 204, 220),
            (232, 237, 245),
            (255, 255, 255),
        ],
        "paper" | "alabaster" | "light" => [
            (18, 22, 28),
            (48, 56, 70),
            (84, 94, 114),
            (122, 134, 156),
        ],
        "forest" => [
            (16, 148, 98),
            (35, 168, 115),
            (60, 224, 148),
            (144, 247, 174),
        ],
        "ocean" | "cobalt" => [
            (30, 100, 228),
            (53, 176, 255),
            (53, 214, 200),
            (148, 242, 255),
        ],
        _ => FLUX_EMBLEM_STOPS,
    }
}

/// Evaluates a marbled 4-stop fluid water-caustic shader continuously across `(fx, fy)` in `[0, 1]^2`.
#[inline]
fn marbled_emblem_rgb(fx: f32, fy: f32, stops: [(u8, u8, u8); 4]) -> (f32, f32, f32) {
    let wx = liquid_fbm(fx * 3.8 + 1.2, fy * 3.8 + 0.7);
    let wy = liquid_fbm(fx * 3.8 + 5.4, fy * 3.8 + 2.9);
    let flow = liquid_fbm(fx * 3.2 + wx * 1.65, fy * 3.2 + wy * 1.65);

    let dir = ((fx - 0.25) * 0.68 + (fy - 0.22) * 0.52) / 0.66;
    let grad = (dir * 0.85 + (flow - 0.5) * 0.62).clamp(0.0, 1.0);

    let (a, c, raw_t) = if grad < 0.34 {
        (stops[0], stops[1], grad / 0.34)
    } else if grad < 0.68 {
        (stops[1], stops[2], (grad - 0.34) / 0.34)
    } else {
        (stops[2], stops[3], (grad - 0.68) / 0.32)
    };
    let lt = raw_t * raw_t * (3.0 - 2.0 * raw_t);

    let mut r = a.0 as f32 + (c.0 as f32 - a.0 as f32) * lt;
    let mut g = a.1 as f32 + (c.1 as f32 - a.1 as f32) * lt;
    let mut b = a.2 as f32 + (c.2 as f32 - a.2 as f32) * lt;

    let caustic = (1.0 - (flow - 0.52).abs() * 6.5).max(0.0);
    let sheen = caustic * caustic * 58.0;
    let rim_top = (1.0 - fy * 1.45).max(0.0) * 24.0;
    r = (r + sheen * 0.78 + rim_top * 0.45).min(255.0);
    g = (g + sheen * 0.96 + rim_top * 0.78).min(255.0);
    b = (b + sheen * 0.88 + rim_top * 0.92).min(255.0);
    (r, g, b)
}

fn render_palette_emblem_scaled(size: u32, zoom_in: f32, stops: [(u8, u8, u8); 4]) -> Vec<u8> {
    let s = size.max(16) as usize;
    let mut out = vec![0u8; s * s * 4];
    let (white_poly, shade_poly) = anox_polygons();

    for y in 0..s {
        for x in 0..s {
            let mut acc_r = 0.0f32;
            let mut acc_g = 0.0f32;
            let mut acc_b = 0.0f32;
            let mut acc_a = 0.0f32;

            for sy in 0..4 {
                for sx in 0..4 {
                    let u = (x as f32 + (sx as f32 + 0.5) * 0.25) / (s as f32);
                    let v = (y as f32 + (sy as f32 + 0.5) * 0.25) / (s as f32);
                    let fx = (u - 0.5) * zoom_in + 0.5;
                    let fy = (v - 0.48) * zoom_in + 0.48;

                    if point_in_poly(fx, fy, &white_poly) || point_in_poly(fx, fy, &shade_poly) {
                        let (r, g, b) = marbled_emblem_rgb(fx, fy, stops);
                        acc_r += r;
                        acc_g += g;
                        acc_b += b;
                        acc_a += 255.0;
                    }
                }
            }

            let idx = (y * s + x) * 4;
            let cov = (acc_a / 16.0).round() as u8;
            if cov > 0 {
                let norm = acc_a / 255.0;
                out[idx] = (acc_r / norm).round().min(255.0) as u8;
                out[idx + 1] = (acc_g / norm).round().min(255.0) as u8;
                out[idx + 2] = (acc_b / norm).round().min(255.0) as u8;
                out[idx + 3] = cov;
            }
        }
    }

    out
}

/// Renders an anti-aliased bare transparent themed marbled Anox emblem (`size`×`size`, 4×4 SSAA).
pub fn build_anox_themed_emblem_rgba(size: u32, stops: [(u8, u8, u8); 4]) -> Vec<u8> {
    render_palette_emblem_scaled(size, 1.0, stops)
}

/// Renders the bare transparent themed Anox emblem padded for OS/launcher icons (`size`×`size`, 4×4 SSAA).
pub fn build_anox_themed_icon_rgba(size: u32, stops: [(u8, u8, u8); 4]) -> Vec<u8> {
    render_palette_emblem_scaled(size, 0.72, stops)
}

/// Renders the bare transparent Anox emblem for Android adaptive-icon foreground (`size`×`size`, 4×4 SSAA)
/// scaled cleanly inside the 66/108dp safe zone.
pub fn build_anox_android_foreground_rgba(size: u32, stops: [(u8, u8, u8); 4]) -> Vec<u8> {
    render_palette_emblem_scaled(size, 1.32, stops)
}

/// Renders a bare transparent non-adaptive Anox launcher icon (`size`×`size`, 4×4 SSAA, no background).
pub fn build_anox_android_icon_rgba(size: u32, stops: [(u8, u8, u8); 4]) -> Vec<u8> {
    render_palette_emblem_scaled(size, 0.78, stops)
}

/// Renders the anti-aliased bare transparent bluish-lime liquid Anox emblem (`size`×`size`, 4×4 SSAA)
/// in standard emblem bounds matching `build_anox_mark_masks_rgba`.
pub fn build_anox_liquid_emblem_rgba(size: u32) -> Vec<u8> {
    build_anox_themed_emblem_rgba(size, FLUX_EMBLEM_STOPS)
}

/// Renders the bare transparent bluish-lime liquid Anox emblem for Windows `.ico`, tray, and titlebar icons
/// (`size`×`size`, 4×4 subpixel supersampled, with no background box).
pub fn build_anox_icon_rgba(size: u32) -> Vec<u8> {
    build_anox_themed_icon_rgba(size, FLUX_EMBLEM_STOPS)
}

/// Enables native Windows 11 rounded corners on a borderless HWND (safe no-op on Win10).
pub fn enable_win11_rounded_corners(hwnd_raw: isize) {
    if hwnd_raw == 0 {
        return;
    }
    let hwnd = HWND(hwnd_raw as *mut std::ffi::c_void);
    let pref = DWMWCP_ROUND;
    // SAFETY: valid HWND and stack-allocated u32 preference.
    unsafe {
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_WINDOW_CORNER_PREFERENCE,
            std::ptr::from_ref(&pref).cast(),
            std::mem::size_of_val(&pref) as u32,
        );
    }
}

/// Encodes multi-size (16, 32, 48, 64, 128, 256 px) PNG-compressed Windows `.ico` bytes for the Anox mark.
pub fn build_anox_ico_bytes() -> Vec<u8> {
    let sizes = [16u32, 32u32, 48u32, 64u32, 128u32, 256u32];
    let mut pngs = Vec::with_capacity(sizes.len());
    for s in sizes {
        let rgba = build_anox_icon_rgba(s);
        let Some(img) = image::RgbaImage::from_raw(s, s, rgba) else {
            continue;
        };
        let mut buf = Vec::new();
        let mut cursor = std::io::Cursor::new(&mut buf);
        if img.write_to(&mut cursor, image::ImageFormat::Png).is_ok() {
            pngs.push((s, buf));
        }
    }

    let count = pngs.len() as u16;
    let mut out = Vec::new();
    // ICONDIR header (6 bytes)
    out.extend_from_slice(&0u16.to_le_bytes());
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&count.to_le_bytes());

    let mut offset = 6u32 + (pngs.len() as u32) * 16u32;
    for (s, data) in &pngs {
        let dim = if *s >= 256 { 0u8 } else { *s as u8 };
        out.push(dim);
        out.push(dim);
        out.push(0); // color count
        out.push(0); // reserved
        out.extend_from_slice(&1u16.to_le_bytes()); // planes
        out.extend_from_slice(&32u16.to_le_bytes()); // bpp
        out.extend_from_slice(&(data.len() as u32).to_le_bytes());
        out.extend_from_slice(&offset.to_le_bytes());
        offset += data.len() as u32;
    }
    for (_, data) in pngs {
        out.extend_from_slice(&data);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn anox_ico_has_valid_header_and_entries() {
        let ico = build_anox_ico_bytes();
        assert!(ico.len() > 256);
        assert_eq!(&ico[0..6], &[0, 0, 1, 0, 6, 0]);
    }

    #[test]
    fn enumeration_finds_at_least_one_display() {
        // True on any interactive Windows session; CI without a desktop would skip.
        let monitors = monitors();
        assert!(!monitors.is_empty(), "no monitors enumerated");
        assert!(monitors.iter().filter(|m| m.primary).count() <= 1);
        for m in &monitors {
            assert!(m.width > 0 && m.height > 0, "degenerate monitor: {m}");
        }
    }

    #[test]
    fn virtual_bounds_covers_every_monitor() {
        let monitors = monitors();
        let Some((vx, vy, vw, vh)) = virtual_bounds() else {
            return;
        };
        for m in &monitors {
            assert!(m.x >= vx && m.y >= vy);
            assert!(m.right() <= vx + vw);
            assert!(m.bottom() <= vy + vh);
        }
    }
}
