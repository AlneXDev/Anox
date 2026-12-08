//! The Windows clipboard, as little of it as this product needs.
//!
//! Three operations: write Unicode text, read a snapshot, and notice when it changed. The
//! last one is what makes copying on the PC show up on the phone without polling text on
//! every frame — `GetClipboardSequenceNumber` is a single cheap call and changes exactly
//! when the clipboard does.
//!
//! **Withheld text.** Password managers and Windows itself mark secrets with a registered
//! format that tells clipboard viewers to stay away. A remote-control tool that ignores
//! that marker would exfiltrate every password the user copies. [`Snapshot::Withheld`] is
//! therefore a first-class outcome, not an error: the phone is told there is nothing, and
//! the secret never crosses the wire.

use std::io::Cursor;
use std::path::PathBuf;
use std::ptr;

use image::{DynamicImage, ImageFormat, RgbaImage, imageops::FilterType};
use windows::Win32::Foundation::{HANDLE, HGLOBAL};
use windows::Win32::System::DataExchange::{
    CloseClipboard, EmptyClipboard, GetClipboardData, GetClipboardSequenceNumber,
    IsClipboardFormatAvailable, OpenClipboard, RegisterClipboardFormatW, SetClipboardData,
};
use windows::Win32::System::Memory::{
    GMEM_MOVEABLE, GlobalAlloc, GlobalLock, GlobalSize, GlobalUnlock,
};
use windows::Win32::System::Ole::{CF_DIB, CF_HDROP, CF_UNICODETEXT};
use windows::Win32::UI::Shell::{DragQueryFileW, HDROP};
use windows::core::PCWSTR;

/// Clipboard formats that mean "do not put this on another machine".
const WITHHELD_FORMATS: [&str; 2] = [
    // Set by KeePass, 1Password, Bitwarden and Windows' own credential UI.
    "ExcludeClipboardContentFromMonitorProcessing",
    // The pre-Windows 10 convention. Still used by a few older tools.
    "Clipboard Viewer Ignore",
];

/// Upper bound on a clipboard read, in UTF-16 code units. Four million units is 8 MiB of
/// text: more than any real paste, small enough that a broken owner cannot exhaust memory.
const MAX_UNITS: usize = 4 * 1024 * 1024;

/// What the clipboard looked like when asked.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Snapshot {
    Text(String),
    /// Opened, but there was no Unicode text.
    Empty,
    /// A password manager (or Windows) asked viewers not to look.
    Withheld,
    /// Another process held the clipboard open, or the window station is unavailable.
    /// Transient: the caller should try again on the next tick.
    Unavailable,
}

/// Writes Unicode text to the clipboard.
pub fn set_text(text: &str) -> Result<(), String> {
    // A NUL terminates CF_UNICODETEXT, so embedded NULs cannot be represented. Dropping them
    // is better than silently truncating the whole string.
    let mut wide: Vec<u16> = text.encode_utf16().collect();
    wide.retain(|unit| *unit != 0);
    wide.push(0);

    // SAFETY: every handle is checked before use, the clipboard is closed on every path,
    // and the buffer written into global memory is exactly `wide.len()` units.
    unsafe {
        OpenClipboard(None).map_err(|err| format!("opening the clipboard: {err}"))?;

        let result = write_locked(&wide);
        let _ = CloseClipboard();
        result
    }
}

/// Must be called with the clipboard open. Split out so `CloseClipboard` has one caller.
unsafe fn write_locked(wide: &[u16]) -> Result<(), String> {
    // SAFETY: the clipboard is open on this thread.
    unsafe { EmptyClipboard() }.map_err(|err| format!("emptying the clipboard: {err}"))?;

    let bytes = std::mem::size_of_val(wide);
    // SAFETY: a plain size, and the handle is checked below.
    let handle = unsafe { GlobalAlloc(GMEM_MOVEABLE, bytes) }
        .map_err(|err| format!("allocating clipboard memory: {err}"))?;

    // SAFETY: `handle` came from GlobalAlloc just above.
    let target = unsafe { GlobalLock(handle) };
    if target.is_null() {
        let _ = unsafe { windows::Win32::Foundation::GlobalFree(Some(handle)) };
        return Err("locking clipboard memory failed".into());
    }

    // SAFETY: the block is `bytes` long and `wide` is exactly that long; the regions
    // cannot overlap because one is freshly allocated.
    unsafe { ptr::copy_nonoverlapping(wide.as_ptr(), target as *mut u16, wide.len()) };
    // SAFETY: matching unlock for the successful lock above. The FALSE return with
    // ERROR_SUCCESS when the count reaches zero is expected, so the result is ignored.
    let _ = unsafe { GlobalUnlock(handle) };

    // SAFETY: the clipboard is open and the handle is moveable. On success the system owns
    // the memory; on failure we still own it and must free it.
    match unsafe { SetClipboardData(CF_UNICODETEXT.0 as u32, Some(HANDLE(handle.0))) } {
        Ok(_) => Ok(()),
        Err(err) => {
            let _ = unsafe { windows::Win32::Foundation::GlobalFree(Some(handle)) };
            Err(format!("setting clipboard data: {err}"))
        }
    }
}

/// Reads the clipboard, refusing anything the owner marked as sensitive.
pub fn snapshot() -> Snapshot {
    // SAFETY: the clipboard is opened before any access and closed on every path.
    unsafe {
        if OpenClipboard(None).is_err() {
            return Snapshot::Unavailable;
        }

        let snapshot = read_locked();
        let _ = CloseClipboard();
        snapshot
    }
}

/// Must be called with the clipboard open.
unsafe fn read_locked() -> Snapshot {
    for name in WITHHELD_FORMATS {
        if unsafe { format_is_set(name) } {
            return Snapshot::Withheld;
        }
    }

    // SAFETY: the clipboard is open on this thread.
    let Ok(handle) = (unsafe { GetClipboardData(CF_UNICODETEXT.0 as u32) }) else {
        return Snapshot::Empty;
    };
    if handle.0.is_null() {
        return Snapshot::Empty;
    }

    let max_units = unsafe { GlobalSize(HGLOBAL(handle.0)) / 2 }.min(MAX_UNITS);
    if max_units == 0 {
        return Snapshot::Empty;
    }

    // SAFETY: the handle came from GetClipboardData for CF_UNICODETEXT.
    let source = unsafe { GlobalLock(HGLOBAL(handle.0)) } as *const u16;
    if source.is_null() {
        return Snapshot::Empty;
    }

    let mut units = Vec::new();
    // SAFETY: bounded both by GlobalSize and MAX_UNITS against non-NUL-terminated buffers.
    unsafe {
        for index in 0..max_units {
            let unit = *source.add(index);
            if unit == 0 {
                break;
            }
            units.push(unit);
        }
        let _ = GlobalUnlock(HGLOBAL(handle.0));
    }

    if units.is_empty() {
        Snapshot::Empty
    } else {
        Snapshot::Text(String::from_utf16_lossy(&units))
    }
}

/// True when the named registered format is present on the clipboard.
///
/// Must be called with the clipboard open for a coherent answer.
unsafe fn format_is_set(name: &str) -> bool {
    let wide: Vec<u16> = name.encode_utf16().chain(std::iter::once(0)).collect();
    // SAFETY: `wide` is NUL-terminated and outlives the call.
    let id = unsafe { RegisterClipboardFormatW(PCWSTR(wide.as_ptr())) };
    id != 0 && unsafe { IsClipboardFormatAvailable(id) }.is_ok()
}

/// Upper bound on an image read/write (2 MiB PNG).
pub const MAX_IMAGE_BYTES: usize = 2 * 1024 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ImageSnapshot {
    Png(Vec<u8>),
    Empty,
    Withheld,
    Unavailable,
}

/// Reads an image from the Windows clipboard as PNG bytes, respecting secret-withholding formats.
pub fn image_snapshot() -> ImageSnapshot {
    unsafe {
        if OpenClipboard(None).is_err() {
            return ImageSnapshot::Unavailable;
        }
        let result = read_image_locked();
        let _ = CloseClipboard();
        result
    }
}

unsafe fn read_image_locked() -> ImageSnapshot {
    for name in WITHHELD_FORMATS {
        if unsafe { format_is_set(name) } {
            return ImageSnapshot::Withheld;
        }
    }

    let png_fmt = register_format("PNG");
    if png_fmt != 0
        && let Ok(handle) = unsafe { GetClipboardData(png_fmt) }
        && !handle.0.is_null()
        && let Some(bytes) = unsafe { read_hglobal_bytes(HGLOBAL(handle.0), 24 * 1024 * 1024) }
    {
        if bytes.len() <= MAX_IMAGE_BYTES {
            return ImageSnapshot::Png(bytes);
        }
        if let Ok(decoded) = image::load_from_memory_with_format(&bytes, ImageFormat::Png)
            && let Some(resized) = encode_rgba_within_limit(decoded.to_rgba8(), MAX_IMAGE_BYTES)
        {
            return ImageSnapshot::Png(resized);
        }
    }

    let Ok(handle) = (unsafe { GetClipboardData(CF_DIB.0 as u32) }) else {
        return ImageSnapshot::Empty;
    };
    if handle.0.is_null() {
        return ImageSnapshot::Empty;
    }
    let Some(dib) = (unsafe { read_hglobal_bytes(HGLOBAL(handle.0), 32 * 1024 * 1024) }) else {
        return ImageSnapshot::Empty;
    };
    match dib_to_png(&dib) {
        Some(png) if png.len() <= MAX_IMAGE_BYTES => ImageSnapshot::Png(png),
        _ => ImageSnapshot::Empty,
    }
}

/// Writes PNG bytes to the Windows clipboard (both `PNG` and `CF_DIB` formats).
pub fn set_image_png(png_bytes: &[u8]) -> Result<(), String> {
    if png_bytes.is_empty() || png_bytes.len() > MAX_IMAGE_BYTES {
        return Err("image payload size out of bounds".into());
    }
    let decoded = image::load_from_memory_with_format(png_bytes, ImageFormat::Png)
        .map_err(|e| format!("invalid PNG image: {e}"))?
        .to_rgba8();
    let dib = rgba_to_dib(&decoded);

    unsafe {
        OpenClipboard(None).map_err(|err| format!("opening the clipboard: {err}"))?;
        let res = write_image_locked(png_bytes, &dib);
        let _ = CloseClipboard();
        res
    }
}

unsafe fn write_image_locked(png_bytes: &[u8], dib: &[u8]) -> Result<(), String> {
    unsafe { EmptyClipboard() }.map_err(|err| format!("emptying the clipboard: {err}"))?;
    let png_fmt = register_format("PNG");
    if png_fmt != 0 {
        unsafe { set_raw_format(png_fmt, png_bytes)? };
    }
    unsafe { set_raw_format(CF_DIB.0 as u32, dib)? };
    Ok(())
}

unsafe fn set_raw_format(format: u32, data: &[u8]) -> Result<(), String> {
    let handle = unsafe { GlobalAlloc(GMEM_MOVEABLE, data.len()) }
        .map_err(|err| format!("allocating clipboard memory: {err}"))?;
    let target = unsafe { GlobalLock(handle) };
    if target.is_null() {
        let _ = unsafe { windows::Win32::Foundation::GlobalFree(Some(handle)) };
        return Err("locking clipboard memory failed".into());
    }
    unsafe { ptr::copy_nonoverlapping(data.as_ptr(), target as *mut u8, data.len()) };
    let _ = unsafe { GlobalUnlock(handle) };
    match unsafe { SetClipboardData(format, Some(HANDLE(handle.0))) } {
        Ok(_) => Ok(()),
        Err(err) => {
            let _ = unsafe { windows::Win32::Foundation::GlobalFree(Some(handle)) };
            Err(format!("setting clipboard data: {err}"))
        }
    }
}

unsafe fn read_hglobal_bytes(hglobal: HGLOBAL, max_bytes: usize) -> Option<Vec<u8>> {
    let size = unsafe { GlobalSize(hglobal) };
    if size == 0 || size > max_bytes {
        return None;
    }
    let ptr = unsafe { GlobalLock(hglobal) } as *const u8;
    if ptr.is_null() {
        return None;
    }
    let bytes = unsafe { std::slice::from_raw_parts(ptr, size) }.to_vec();
    let _ = unsafe { GlobalUnlock(hglobal) };
    Some(bytes)
}

fn register_format(name: &str) -> u32 {
    let wide: Vec<u16> = name.encode_utf16().chain(std::iter::once(0)).collect();
    unsafe { RegisterClipboardFormatW(PCWSTR(wide.as_ptr())) }
}

fn dib_to_png(dib: &[u8]) -> Option<Vec<u8>> {
    if dib.len() < 40 {
        return None;
    }
    let header_size = u32::from_le_bytes(dib[0..4].try_into().ok()?) as usize;
    if header_size < 40 || dib.len() < header_size {
        return None;
    }
    let width = i32::from_le_bytes(dib[4..8].try_into().ok()?);
    let height_raw = i32::from_le_bytes(dib[8..12].try_into().ok()?);
    let bpp = u16::from_le_bytes(dib[14..16].try_into().ok()?);
    let compression = u32::from_le_bytes(dib[16..20].try_into().ok()?);
    if width <= 0 || height_raw == 0 || (bpp != 24 && bpp != 32) || (compression != 0 && compression != 3) {
        return None;
    }
    let height = height_raw.unsigned_abs();
    let w = width as u32;
    let top_down = height_raw < 0;
    // For BITMAPV4HEADER (108) and BITMAPV5HEADER (124), BI_BITFIELDS masks live inside header_size.
    let pixel_offset = header_size + if compression == 3 && header_size == 40 { 12 } else { 0 };
    let row_bytes = (w as usize * bpp as usize).div_ceil(32) * 4;
    let needed = pixel_offset.checked_add(row_bytes.checked_mul(height as usize)?)?;
    if dib.len() < needed {
        return None;
    }
    let pixels = &dib[pixel_offset..];
    let mut img = RgbaImage::new(w, height);
    let mut has_alpha = false;
    for y in 0..height {
        let src_y = if top_down { y } else { height - 1 - y };
        let row = &pixels[(src_y as usize * row_bytes)..];
        for x in 0..w {
            let i = x as usize * (bpp as usize / 8);
            let b = row[i];
            let g = row[i + 1];
            let r = row[i + 2];
            let a = if bpp == 32 { row[i + 3] } else { 255 };
            if a != 0 {
                has_alpha = true;
            }
            img.put_pixel(x, y, image::Rgba([r, g, b, a]));
        }
    }
    // Windows 32-bpp BI_RGB DIBs from screenshots/browsers often leave byte 3 zeroed.
    if bpp == 32 && compression == 0 && !has_alpha {
        for pixel in img.pixels_mut() {
            pixel.0[3] = 255;
        }
    }
    encode_rgba_within_limit(img, MAX_IMAGE_BYTES)
}

fn encode_rgba_within_limit(img: RgbaImage, max_bytes: usize) -> Option<Vec<u8>> {
    let mut current = DynamicImage::ImageRgba8(img);
    for attempt in 0..5 {
        let mut out = Vec::new();
        current.write_to(&mut Cursor::new(&mut out), ImageFormat::Png).ok()?;
        if out.len() <= max_bytes {
            return Some(out);
        }
        if attempt == 4 {
            break;
        }
        let next_w = ((current.width() as f32) * 0.72).round().max(64.0) as u32;
        let next_h = ((current.height() as f32) * 0.72).round().max(64.0) as u32;
        current = current.resize(next_w, next_h, FilterType::Triangle);
    }
    None
}

fn rgba_to_dib(img: &RgbaImage) -> Vec<u8> {
    let w = img.width();
    let h = img.height();
    let row_bytes = (w as usize) * 4;
    let mut out = Vec::with_capacity(40 + row_bytes * h as usize);
    out.extend_from_slice(&40u32.to_le_bytes());
    out.extend_from_slice(&(w as i32).to_le_bytes());
    out.extend_from_slice(&(h as i32).to_le_bytes());
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&32u16.to_le_bytes());
    out.extend_from_slice(&0u32.to_le_bytes());
    out.extend_from_slice(&((row_bytes * h as usize) as u32).to_le_bytes());
    out.extend_from_slice(&[0u8; 16]);
    for y in (0..h).rev() {
        for x in 0..w {
            let p = img.get_pixel(x, y).0;
            out.extend_from_slice(&[p[2], p[1], p[0], p[3]]);
        }
    }
    out
}

/// Changes exactly when the clipboard changes — including changes made by other processes.
pub fn sequence_number() -> u32 {
    // SAFETY: no parameters, no ownership.
    unsafe { GetClipboardSequenceNumber() }
}

/// Reads file paths copied on the Windows clipboard (`CF_HDROP`), respecting secret markers.
pub fn copied_files() -> Vec<PathBuf> {
    unsafe {
        if OpenClipboard(None).is_err() {
            return Vec::new();
        }
        let files = read_files_locked();
        let _ = CloseClipboard();
        files
    }
}

unsafe fn read_files_locked() -> Vec<PathBuf> {
    for name in WITHHELD_FORMATS {
        if unsafe { format_is_set(name) } {
            return Vec::new();
        }
    }
    let Ok(handle) = (unsafe { GetClipboardData(CF_HDROP.0 as u32) }) else {
        return Vec::new();
    };
    if handle.0.is_null() {
        return Vec::new();
    }
    let hdrop = HDROP(handle.0);
    let count = unsafe { DragQueryFileW(hdrop, u32::MAX, None) }.min(8);
    let mut out = Vec::with_capacity(count as usize);
    for i in 0..count {
        let len = unsafe { DragQueryFileW(hdrop, i, None) };
        if len == 0 || len > 4096 {
            continue;
        }
        let mut buf = vec![0u16; len as usize + 1];
        let written = unsafe { DragQueryFileW(hdrop, i, Some(&mut buf)) };
        if written > 0 {
            let s = String::from_utf16_lossy(&buf[..written as usize]);
            let pb = PathBuf::from(s);
            if pb.is_file() {
                out.push(pb);
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn withheld_format_names_resolve() {
        // Registering is idempotent and side-effect free; the point is that Windows gives
        // these names stable non-zero ids so the clipboard check can find them.
        assert!(format_is_set_name("ExcludeClipboardContentFromMonitorProcessing"));
        assert!(format_is_set_name("Clipboard Viewer Ignore"));
    }

    fn format_is_set_name(name: &str) -> bool {
        let wide: Vec<u16> = name.encode_utf16().chain(std::iter::once(0)).collect();
        // SAFETY: NUL-terminated buffer that outlives the call.
        unsafe { RegisterClipboardFormatW(PCWSTR(wide.as_ptr())) != 0 }
    }

    #[test]
    fn round_trip_unicode_text() {
        // Touch the real clipboard; skipped when the session has no window station (CI).
        let previous = snapshot();
        if previous == Snapshot::Unavailable {
            return;
        }
        let marker = format!("anox-clipboard-test-{} — 你好", std::process::id());
        if set_text(&marker).is_err() {
            return;
        }
        assert_eq!(snapshot(), Snapshot::Text(marker));

        // Leave the developer's clipboard as it was, not with a test marker on it.
        match previous {
            Snapshot::Text(previous) => {
                let _ = set_text(&previous);
            }
            _ => {
                let _ = set_text("");
            }
        }
    }

    #[test]
    fn dib_png_round_trip_preserves_pixels() {
        let mut img = RgbaImage::new(2, 2);
        img.put_pixel(0, 0, image::Rgba([255, 10, 20, 255]));
        img.put_pixel(1, 0, image::Rgba([30, 200, 40, 255]));
        img.put_pixel(0, 1, image::Rgba([50, 60, 210, 255]));
        img.put_pixel(1, 1, image::Rgba([120, 130, 140, 255]));

        let dib = rgba_to_dib(&img);
        let png = dib_to_png(&dib).expect("valid DIB should convert to PNG");
        let decoded = image::load_from_memory_with_format(&png, ImageFormat::Png)
            .unwrap()
            .to_rgba8();
        assert_eq!(decoded, img);
    }
}
