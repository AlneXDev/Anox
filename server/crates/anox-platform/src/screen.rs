//! Ultra-fast Windows screen capture (DXGI Desktop Duplication + crisp bilinear scaling +
//! hardware-accelerated WIC JPEG encoding, with GDI HALFTONE fallback) plus normalized
//! touch-to-screen pointer injection for the Android Screen Viewer.

use std::mem::{size_of, zeroed};

use anox_input::{Button, InputEvent};
use image::codecs::jpeg::JpegEncoder;
use windows::Win32::Foundation::{HGLOBAL, HMODULE, RECT};
use windows::Win32::Graphics::Direct3D::D3D_DRIVER_TYPE_UNKNOWN;
use windows::Win32::Graphics::Direct3D11::{
    D3D11_CPU_ACCESS_READ, D3D11_CREATE_DEVICE_BGRA_SUPPORT, D3D11_MAP_READ,
    D3D11_MAPPED_SUBRESOURCE, D3D11_SDK_VERSION, D3D11_TEXTURE2D_DESC, D3D11_USAGE_STAGING,
    D3D11CreateDevice, ID3D11Device, ID3D11DeviceContext, ID3D11Texture2D,
};
use windows::Win32::Graphics::Dxgi::Common::{
    DXGI_FORMAT_B8G8R8A8_UNORM, DXGI_MODE_ROTATION_IDENTITY, DXGI_SAMPLE_DESC,
};
use windows::Win32::Graphics::Dxgi::{
    CreateDXGIFactory1, DXGI_ERROR_ACCESS_LOST, DXGI_ERROR_INVALID_CALL,
    DXGI_ERROR_WAIT_TIMEOUT, DXGI_OUTDUPL_FRAME_INFO, IDXGIFactory1, IDXGIOutput1,
    IDXGIOutputDuplication, IDXGIResource,
};
use windows::Win32::Graphics::Gdi::{
    BI_RGB, BITMAPINFO, BITMAPINFOHEADER, CreateCompatibleDC, CreateDIBSection, DIB_RGB_COLORS,
    DeleteDC, DeleteObject, GdiFlush, GetDC, HALFTONE, HDC, HGDIOBJ, ReleaseDC, SRCCOPY,
    SelectObject, SetBrushOrgEx, SetStretchBltMode, StretchBlt,
};
use windows::Win32::Graphics::Imaging::{
    CLSID_WICImagingFactory, GUID_ContainerFormatJpeg, GUID_WICPixelFormat24bppBGR,
    GUID_WICPixelFormat32bppBGR, IWICBitmapEncoder, IWICBitmapFrameEncode, IWICImagingFactory,
    WICBitmapEncoderNoCache,
};
use windows::Win32::System::Com::StructuredStorage::{
    CreateStreamOnHGlobal, GetHGlobalFromStream, IPropertyBag2, PROPBAG2,
};
use windows::Win32::System::Com::{
    CLSCTX_INPROC_SERVER, COINIT_MULTITHREADED, CoCreateInstance, CoInitializeEx, CoUninitialize,
    IStream, STATFLAG_NONAME, STATSTG,
};
use windows::Win32::System::Memory::{GlobalLock, GlobalUnlock};
use windows::Win32::System::Variant::VARIANT;
use windows::Win32::UI::Accessibility::{
    CUIAutomation, IUIAutomation, IUIAutomationTextEditPattern, IUIAutomationValuePattern,
    UIA_ComboBoxControlTypeId, UIA_DocumentControlTypeId, UIA_EditControlTypeId,
    UIA_CustomControlTypeId, UIA_TextEditPatternId, UIA_ValuePatternId,
};
use windows::Win32::UI::WindowsAndMessaging::{
    CURSOR_SHOWING, CURSORINFO, DI_NORMAL, DrawIconEx, GUI_CARETBLINKING, GUITHREADINFO,
    GetClassNameW, GetCursorInfo, GetForegroundWindow, GetGUIThreadInfo, GetIconInfo,
    GetWindowLongW, GetWindowThreadProcessId, GWL_STYLE, ICONINFO,
};
use windows::core::Interface;

use crate::input::{Injector, set_cursor_position};
use crate::{Monitor, monitors};

#[derive(Debug, Clone)]
pub struct CapturedScreen {
    pub monitor_index: usize,
    pub width: u32,
    pub height: u32,
    pub jpeg: Vec<u8>,
}

struct ScreenDcGuard(HDC);
impl Drop for ScreenDcGuard {
    fn drop(&mut self) {
        if !self.0.is_invalid() {
            unsafe { ReleaseDC(None, self.0) };
        }
    }
}

struct MemDcGuard(HDC);
impl Drop for MemDcGuard {
    fn drop(&mut self) {
        if !self.0.is_invalid() {
            unsafe {
                let _ = DeleteDC(self.0);
            }
        }
    }
}

struct ReusableDib {
    mem_dc: HDC,
    hbm: HGDIOBJ,
    prev: HGDIOBJ,
    bits_ptr: *mut core::ffi::c_void,
    w: u32,
    h: u32,
}

impl Drop for ReusableDib {
    fn drop(&mut self) {
        if !self.mem_dc.is_invalid() && !self.prev.is_invalid() {
            unsafe { SelectObject(self.mem_dc, self.prev) };
        }
        if !self.hbm.is_invalid() {
            unsafe {
                let _ = DeleteObject(self.hbm);
            }
        }
    }
}

struct DxgiMonitorDup {
    monitor_rect: (i32, i32, i32, i32),
    src_w: u32,
    src_h: u32,
    _device: ID3D11Device,
    ctx: ID3D11DeviceContext,
    dup: IDXGIOutputDuplication,
    staging: ID3D11Texture2D,
    scaled: ScaledDesktop,
    has_frame: bool,
}

impl DxgiMonitorDup {
    fn open_for_monitor(mon: &Monitor) -> Option<Self> {
        let factory: IDXGIFactory1 = unsafe { CreateDXGIFactory1() }.ok()?;
        let want_left = mon.x;
        let want_top = mon.y;
        let want_right = mon.right();
        let want_bottom = mon.bottom();

        let mut adapter_idx = 0u32;
        while let Ok(adapter) = unsafe { factory.EnumAdapters1(adapter_idx) } {
            adapter_idx += 1;
            let mut out_idx = 0u32;
            while let Ok(output) = unsafe { adapter.EnumOutputs(out_idx) } {
                out_idx += 1;
                let Ok(desc) = (unsafe { output.GetDesc() }) else {
                    continue;
                };
                if !desc.AttachedToDesktop.as_bool() {
                    continue;
                }
                let r: RECT = desc.DesktopCoordinates;
                if r.left != want_left
                    || r.top != want_top
                    || r.right != want_right
                    || r.bottom != want_bottom
                {
                    continue;
                }

                let mut device: Option<ID3D11Device> = None;
                let mut ctx: Option<ID3D11DeviceContext> = None;
                let res = unsafe {
                    D3D11CreateDevice(
                        &adapter,
                        D3D_DRIVER_TYPE_UNKNOWN,
                        HMODULE::default(),
                        D3D11_CREATE_DEVICE_BGRA_SUPPORT,
                        None,
                        D3D11_SDK_VERSION,
                        Some(&mut device),
                        None,
                        Some(&mut ctx),
                    )
                };
                if res.is_err() {
                    continue;
                }
                let (Some(device), Some(ctx)) = (device, ctx) else {
                    continue;
                };
                let Ok(out1) = output.cast::<IDXGIOutput1>() else {
                    continue;
                };
                let Ok(dup) = (unsafe { out1.DuplicateOutput(&device) }) else {
                    continue;
                };
                let dup_desc = unsafe { dup.GetDesc() };
                if dup_desc.Rotation != DXGI_MODE_ROTATION_IDENTITY {
                    // Rotated outputs use GDI StretchBlt cleanly in desktop coordinates.
                    continue;
                }
                let src_w = dup_desc.ModeDesc.Width.max(1);
                let src_h = dup_desc.ModeDesc.Height.max(1);

                let tex_desc = D3D11_TEXTURE2D_DESC {
                    Width: src_w,
                    Height: src_h,
                    MipLevels: 1,
                    ArraySize: 1,
                    Format: DXGI_FORMAT_B8G8R8A8_UNORM,
                    SampleDesc: DXGI_SAMPLE_DESC {
                        Count: 1,
                        Quality: 0,
                    },
                    Usage: D3D11_USAGE_STAGING,
                    BindFlags: 0,
                    CPUAccessFlags: D3D11_CPU_ACCESS_READ.0 as u32,
                    MiscFlags: 0,
                };
                let mut staging: Option<ID3D11Texture2D> = None;
                if unsafe { device.CreateTexture2D(&tex_desc, None, Some(&mut staging)) }.is_err() {
                    continue;
                }
                let Some(staging) = staging else {
                    continue;
                };

                return Some(Self {
                    monitor_rect: (want_left, want_top, want_right, want_bottom),
                    src_w,
                    src_h,
                    _device: device,
                    ctx,
                    dup,
                    staging,
                    scaled: ScaledDesktop::default(),
                    has_frame: false,
                });
            }
        }
        None
    }

    /// Acquires and scales the newest desktop before overlaying the cursor.
    /// - `Ok(true)` if the scaled pixels changed
    /// - `Ok(false)` if desktop was unchanged (`WAIT_TIMEOUT`) while `has_frame` is true
    /// - `Err(lost)` if duplication handle was lost/timed out on initial frame and needs fallback/reopen
    fn acquire_desktop(&mut self, timeout_ms: u32, dst_w: u32, dst_h: u32) -> Result<bool, bool> {
        // A resize needs a fresh source. The previous staging texture stays valid
        // even when DXGI has no new desktop image to offer.
        let resize = self.has_frame && self.scaled.size != (dst_w, dst_h);
        let mut info = DXGI_OUTDUPL_FRAME_INFO::default();
        let mut res: Option<IDXGIResource> = None;
        let hr = unsafe { self.dup.AcquireNextFrame(timeout_ms, &mut info, &mut res) };
        match hr {
            Ok(()) => {
                let mut copied = false;
                let has_image = info.LastPresentTime != 0
                    || info.TotalMetadataBufferSize > 0
                    || !self.has_frame;
                if has_image
                    && let Some(r) = res
                    && let Ok(tex) = r.cast::<ID3D11Texture2D>()
                {
                    unsafe {
                        self.ctx.CopyResource(&self.staging, &tex);
                    }
                    copied = true;
                }
                unsafe {
                    let _ = self.dup.ReleaseFrame();
                }
                if has_image && !copied {
                    return Err(true);
                }
                if copied || resize {
                    self.rescale_staging(dst_w, dst_h)?;
                    self.has_frame = true;
                }
                Ok(copied || resize)
            }
            Err(e) if e.code() == DXGI_ERROR_WAIT_TIMEOUT => {
                if resize {
                    self.rescale_staging(dst_w, dst_h)?;
                    Ok(true)
                } else if self.has_frame {
                    Ok(false)
                } else {
                    Err(false)
                }
            }
            Err(e) if e.code() == DXGI_ERROR_ACCESS_LOST || e.code() == DXGI_ERROR_INVALID_CALL => {
                Err(true)
            }
            Err(_) => Err(true),
        }
    }

    fn rescale_staging(&mut self, dst_w: u32, dst_h: u32) -> Result<(), bool> {
        let mut mapped = D3D11_MAPPED_SUBRESOURCE::default();
        unsafe { self.ctx.Map(&self.staging, 0, D3D11_MAP_READ, 0, Some(&mut mapped)) }
            .map_err(|_| true)?;
        let pitch = mapped.RowPitch as usize;
        let len = pitch * self.src_h as usize;
        // SAFETY: mapped is live until Unmap, with RowPitch bytes per staging row.
        let src = unsafe { std::slice::from_raw_parts(mapped.pData.cast::<u8>(), len) };
        self.scaled.update(src, pitch, self.src_w, self.src_h, dst_w, dst_h);
        unsafe { self.ctx.Unmap(&self.staging, 0) };
        Ok(())
    }
}

#[derive(Default)]
struct ScaledDesktop {
    size: (u32, u32),
    src_size: (u32, u32),
    x_lut: Vec<(usize, usize, u32)>,
    pixels: Vec<u8>,
}

impl ScaledDesktop {
    fn update(&mut self, src: &[u8], pitch: usize, sw: u32, sh: u32, dw: u32, dh: u32) {
        self.size = (dw, dh);
        let stride = dw as usize * 4;
        self.pixels.resize(stride * dh as usize, 0);
        if (sw, sh) == (dw, dh) {
            for (row, out) in src.chunks_exact(pitch).zip(self.pixels.chunks_exact_mut(stride)) {
                out.copy_from_slice(&row[..stride]);
            }
        } else {
            if self.src_size != (sw, dw) || self.x_lut.len() != dw as usize {
                fill_x_lut(&mut self.x_lut, sw as usize, dw as usize);
                self.src_size = (sw, dw);
            }
            scale_pitched_bgra_with_lut(src, pitch, sh, &self.x_lut, &mut self.pixels, dw, dh);
        }
    }
}

pub fn pick_monitor(list: &[Monitor], index: usize) -> Option<(usize, Monitor)> {
    if list.is_empty() {
        return None;
    }
    let idx = index.min(list.len() - 1);
    Some((idx, list[idx]))
}

pub fn scaled_dimensions(src_w: i32, src_h: i32, max_width: u32) -> (u32, u32) {
    let sw = src_w.max(1) as u32;
    let sh = src_h.max(1) as u32;
    let target_w = max_width.clamp(320, 1920).min(sw);
    let mut dst_w = (target_w / 2).max(160) * 2;
    let mut dst_h = ((sh as u64 * dst_w as u64) / sw as u64).max(160) as u32;
    if !dst_h.is_multiple_of(2) {
        dst_h += 1;
    }
    if !dst_w.is_multiple_of(2) {
        dst_w += 1;
    }
    (dst_w, dst_h)
}

/// High-speed persistent capture engine combining:
/// 1) DXGI Desktop Duplication (hardware desktop frames in ~1-2 ms, zero DWM stall)
/// 2) Crisp fixed-point bilinear downscaler + live cursor overlay
/// 3) Windows native SIMD WIC JPEG encoder (falls back to `image` crate if WIC unavailable)
pub struct ScreenCapturer {
    // Drop order: DIB unselects from mem_dc BEFORE DeleteDC; COM interfaces drop BEFORE CoUninitialize.
    dib: Option<ReusableDib>,
    mem_dc: MemDcGuard,
    screen_dc: ScreenDcGuard,
    wic_factory: Option<IWICImagingFactory>,
    dxgi: Option<DxgiMonitorDup>,
    dxgi_cooldown: u8,
    rgb_fallback: Vec<u8>,
    last_cursor_sig: u64,
    last_revision: u64,
    try_wic_32: bool,
    _com: ComMtaGuard,
}

impl ScreenCapturer {
    pub fn new() -> Result<Self, String> {
        let com = ComMtaGuard::init();
        let wic_factory = unsafe {
            CoCreateInstance(&CLSID_WICImagingFactory, None, CLSCTX_INPROC_SERVER).ok()
        };

        let screen_dc = ScreenDcGuard(unsafe { GetDC(None) });
        if screen_dc.0.is_invalid() {
            return Err("GetDC failed".into());
        }
        let mem_dc = MemDcGuard(unsafe { CreateCompatibleDC(Some(screen_dc.0)) });
        if mem_dc.0.is_invalid() {
            return Err("CreateCompatibleDC failed".into());
        }

        Ok(Self {
            dib: None,
            mem_dc,
            screen_dc,
            wic_factory,
            dxgi: None,
            dxgi_cooldown: 0,
            rgb_fallback: Vec::new(),
            last_cursor_sig: u64::MAX,
            last_revision: u64::MAX,
            try_wic_32: true,
            _com: com,
        })
    }

    fn ensure_dib(&mut self, dst_w: u32, dst_h: u32) -> Result<*mut u8, String> {
        let needs_new = match self.dib.as_ref() {
            Some(existing) => existing.w != dst_w || existing.h != dst_h,
            None => true,
        };
        if needs_new {
            self.dib = None;
            let mut bmi: BITMAPINFO = unsafe { zeroed() };
            bmi.bmiHeader = BITMAPINFOHEADER {
                biSize: size_of::<BITMAPINFOHEADER>() as u32,
                biWidth: dst_w as i32,
                biHeight: -(dst_h as i32), // top-down DIB
                biPlanes: 1,
                biBitCount: 32,
                biCompression: BI_RGB.0,
                ..Default::default()
            };
            let mut bits_ptr: *mut core::ffi::c_void = core::ptr::null_mut();
            let hbm = unsafe {
                CreateDIBSection(
                    Some(self.mem_dc.0),
                    &bmi,
                    DIB_RGB_COLORS,
                    &mut bits_ptr,
                    None,
                    0,
                )
            }
            .map_err(|e| format!("CreateDIBSection failed: {e}"))?;
            if bits_ptr.is_null() {
                unsafe {
                    let _ = DeleteObject(HGDIOBJ(hbm.0));
                }
                return Err("CreateDIBSection returned null buffer".into());
            }
            let prev = unsafe { SelectObject(self.mem_dc.0, HGDIOBJ(hbm.0)) };
            if prev.is_invalid() {
                unsafe {
                    let _ = DeleteObject(HGDIOBJ(hbm.0));
                }
                return Err("SelectObject failed for DIB".into());
            }
            self.dib = Some(ReusableDib {
                mem_dc: self.mem_dc.0,
                hbm: HGDIOBJ(hbm.0),
                prev,
                bits_ptr,
                w: dst_w,
                h: dst_h,
            });
        }
        Ok(self.dib.as_ref().expect("dib allocated").bits_ptr as *mut u8)
    }

    pub fn capture_if_changed(
        &mut self,
        monitor_index: usize,
        max_width: u32,
        quality: u8,
        revision: u64,
    ) -> Result<Option<CapturedScreen>, String> {
        let mons = monitors();
        let (idx, mon) = pick_monitor(&mons, monitor_index)
            .ok_or_else(|| "no displays detected".to_string())?;
        let (dst_w, dst_h) = scaled_dimensions(mon.width, mon.height, max_width);
        let bits_ptr = self.ensure_dib(dst_w, dst_h)?;
        let dst_len = (dst_w as usize) * (dst_h as usize) * 4;
        let force = self.last_revision != revision;

        // Open or switch DXGI output duplication if needed
        let want_rect = (mon.x, mon.y, mon.right(), mon.bottom());
        if self
            .dxgi
            .as_ref()
            .is_some_and(|d| d.monitor_rect != want_rect)
        {
            self.dxgi = None;
        }
        if self.dxgi.is_none() && self.dxgi_cooldown == 0 {
            self.dxgi = DxgiMonitorDup::open_for_monitor(&mon);
            if self.dxgi.is_none() {
                self.dxgi_cooldown = 30;
            }
        } else if self.dxgi_cooldown > 0 {
            self.dxgi_cooldown -= 1;
        }

        let mut used_dxgi = false;
        let mut desktop_changed = force;

        if let Some(dup) = self.dxgi.as_mut() {
            match dup.acquire_desktop(if dup.has_frame { 0 } else { 4 }, dst_w, dst_h) {
                Ok(updated) => {
                    used_dxgi = true;
                    if updated {
                        desktop_changed = true;
                    }
                    let cursor_sig = query_cursor_sig(&mon, dst_w, dst_h);
                    if cursor_sig != self.last_cursor_sig {
                        desktop_changed = true;
                    }
                    if !desktop_changed {
                        return Ok(None);
                    }
                    let dst_bgra = unsafe { std::slice::from_raw_parts_mut(bits_ptr, dst_len) };
                    dst_bgra.copy_from_slice(&dup.scaled.pixels);
                    self.last_cursor_sig = draw_cursor_overlay(self.mem_dc.0, &mon, dst_w, dst_h);
                }
                Err(lost) => {
                    if lost {
                        self.dxgi = None;
                        self.dxgi_cooldown = 30;
                    }
                }
            }
        }

        if !used_dxgi {
            let blt_ok = unsafe {
                let _ = SetStretchBltMode(self.mem_dc.0, HALFTONE);
                let _ = SetBrushOrgEx(self.mem_dc.0, 0, 0, None);
                let ok = StretchBlt(
                    self.mem_dc.0,
                    0,
                    0,
                    dst_w as i32,
                    dst_h as i32,
                    Some(self.screen_dc.0),
                    mon.x,
                    mon.y,
                    mon.width,
                    mon.height,
                    SRCCOPY,
                )
                .as_bool();
                let _ = GdiFlush();
                ok
            };
            if !blt_ok {
                return Err("StretchBlt failed".into());
            }
            self.last_cursor_sig = draw_cursor_overlay(self.mem_dc.0, &mon, dst_w, dst_h);
        }

        let bgra = unsafe { std::slice::from_raw_parts(bits_ptr as *const u8, dst_len) };
        let q = quality.clamp(35, 95);
        let mut jpeg = Vec::with_capacity(64 * 1024);

        let px_count = (dst_w as usize) * (dst_h as usize);
        let encoded_wic = self.wic_factory.as_ref().is_some_and(|f| {
            // Fast path: encode directly from 32bpp BGRA/BGR slice without copying to 24bpp
            if self.try_wic_32
                && encode_jpeg_wic_32bpp(f, bgra, dst_w, dst_h, q, &mut jpeg).is_ok()
                && !jpeg.is_empty()
            {
                return true;
            }
            // Fallback 24bpp packed BGR if driver doesn't expose 32bppBGR on WIC JPEG
            self.rgb_fallback.resize(px_count * 3, 0);
            for (src, dst) in bgra
                .as_chunks::<4>()
                .0
                .iter()
                .zip(self.rgb_fallback.as_chunks_mut::<3>().0)
            {
                dst[0] = src[0];
                dst[1] = src[1];
                dst[2] = src[2];
            }
            let ok = encode_jpeg_wic(f, &self.rgb_fallback, dst_w, dst_h, q, &mut jpeg).is_ok()
                && !jpeg.is_empty();
            if ok {
                self.try_wic_32 = false;
            }
            ok
        });

        if !encoded_wic {
            self.rgb_fallback.resize(px_count * 3, 0);
            for (src, dst) in bgra
                .as_chunks::<4>()
                .0
                .iter()
                .zip(self.rgb_fallback.as_chunks_mut::<3>().0)
            {
                dst[0] = src[2];
                dst[1] = src[1];
                dst[2] = src[0];
            }
            jpeg.clear();
            let mut enc = JpegEncoder::new_with_quality(&mut jpeg, q);
            enc.encode(&self.rgb_fallback, dst_w, dst_h, image::ExtendedColorType::Rgb8)
                .map_err(|e| format!("jpeg encode failed: {e}"))?;
        }
        if jpeg.is_empty() {
            return Err("jpeg encode produced empty output".into());
        }

        self.last_revision = revision;

        Ok(Some(CapturedScreen {
            monitor_index: idx,
            width: dst_w,
            height: dst_h,
            jpeg,
        }))
    }
}

fn encode_jpeg_wic_32bpp(
    factory: &IWICImagingFactory,
    bgra32: &[u8],
    width: u32,
    height: u32,
    quality: u8,
    out: &mut Vec<u8>,
) -> windows::core::Result<()> {
    encode_jpeg_wic_fmt(
        factory,
        bgra32,
        width,
        height,
        width * 4,
        GUID_WICPixelFormat32bppBGR,
        quality,
        out,
    )
}

fn encode_jpeg_wic(
    factory: &IWICImagingFactory,
    bgr24: &[u8],
    width: u32,
    height: u32,
    quality: u8,
    out: &mut Vec<u8>,
) -> windows::core::Result<()> {
    encode_jpeg_wic_fmt(
        factory,
        bgr24,
        width,
        height,
        width * 3,
        GUID_WICPixelFormat24bppBGR,
        quality,
        out,
    )
}

#[allow(clippy::too_many_arguments)]
fn encode_jpeg_wic_fmt(
    factory: &IWICImagingFactory,
    pixels: &[u8],
    width: u32,
    height: u32,
    stride: u32,
    target_fmt: windows::core::GUID,
    quality: u8,
    out: &mut Vec<u8>,
) -> windows::core::Result<()> {
    unsafe {
        let stream: IStream = CreateStreamOnHGlobal(HGLOBAL::default(), true)?;
        let encoder: IWICBitmapEncoder =
            factory.CreateEncoder(&GUID_ContainerFormatJpeg, std::ptr::null())?;
        encoder.Initialize(&stream, WICBitmapEncoderNoCache)?;

        let mut frame: Option<IWICBitmapFrameEncode> = None;
        let mut props: Option<IPropertyBag2> = None;
        encoder.CreateNewFrame(&mut frame, &mut props)?;
        let frame = frame.ok_or_else(windows::core::Error::from_thread)?;

        if let Some(bag) = props {
            let opt = PROPBAG2 {
                pstrName: windows::core::PWSTR(
                    windows::core::w!("ImageQuality").as_ptr() as *mut u16,
                ),
                ..Default::default()
            };
            let val = VARIANT::from(f32::from(quality) / 100.0_f32);
            let _ = bag.Write(1, &opt, &val);
            frame.Initialize(&bag)?;
        } else {
            frame.Initialize(None)?;
        }

        frame.SetSize(width, height)?;
        let mut fmt = target_fmt;
        frame.SetPixelFormat(&mut fmt)?;
        if fmt != target_fmt {
            return Err(windows::core::Error::from_thread());
        }

        frame.WritePixels(height, stride, pixels)?;
        frame.Commit()?;
        encoder.Commit()?;

        let mut stat = STATSTG::default();
        stream.Stat(&mut stat, STATFLAG_NONAME)?;
        let byte_len = stat.cbSize as usize;
        if byte_len == 0 {
            return Err(windows::core::Error::from_thread());
        }
        let hglobal = GetHGlobalFromStream(&stream)?;
        let ptr = GlobalLock(hglobal);
        if ptr.is_null() {
            return Err(windows::core::Error::from_thread());
        }
        let slice = std::slice::from_raw_parts(ptr as *const u8, byte_len);
        out.clear();
        out.extend_from_slice(slice);
        let _ = GlobalUnlock(hglobal);
    }
    Ok(())
}

fn fill_x_lut(out: &mut Vec<(usize, usize, u32)>, sw: usize, dw: usize) {
    out.clear();
    out.reserve(dw);
    for x in 0..dw {
        let fx = ((x as u64) * ((sw - 1) as u64) * 256) / (dw.max(2) - 1) as u64;
        let x0 = (fx >> 8) as usize;
        let x1 = (x0 + 1).min(sw - 1);
        let wx = (fx & 0xff) as u32;
        out.push((x0 * 4, x1 * 4, wx));
    }
}

/// Fast 16-bit fixed-point bilinear downsampler over packed 32bpp BGRA frames.
pub fn downscale_bgra_bilinear(
    src: &[u8],
    src_w: u32,
    src_h: u32,
    dst: &mut [u8],
    dst_w: u32,
    dst_h: u32,
) {
    let sw = src_w as usize;
    let dw = dst_w as usize;
    if sw == 0 || src_h == 0 || dw == 0 || dst_h == 0 {
        return;
    }
    let mut lut = Vec::new();
    fill_x_lut(&mut lut, sw, dw);
    scale_pitched_bgra_with_lut(src, sw * 4, src_h, &lut, dst, dst_w, dst_h);
}

fn scale_pitched_bgra_with_lut(
    src: &[u8],
    src_stride: usize,
    src_h: u32,
    x_coords: &[(usize, usize, u32)],
    dst: &mut [u8],
    dst_w: u32,
    dst_h: u32,
) {
    let sh = src_h as usize;
    let dw = dst_w as usize;
    let dh = dst_h as usize;
    let dst_stride = dw * 4;
    if sh == 0 || dw == 0 || dh == 0 || x_coords.len() != dw
        || src.len() < sh * src_stride || dst.len() < dh * dst_stride
    {
        return;
    }

    for y in 0..dh {
        let fy = ((y as u64) * ((sh - 1) as u64) * 256) / (dh.max(2) - 1) as u64;
        let y0 = (fy >> 8) as usize;
        let y1 = (y0 + 1).min(sh - 1);
        let wy = (fy & 0xff) as u32;
        let wy_inv = 256 - wy;

        let row0 = &src[y0 * src_stride..(y0 + 1) * src_stride];
        let row1 = &src[y1 * src_stride..(y1 + 1) * src_stride];
        let out_row = &mut dst[y * dst_stride..(y + 1) * dst_stride];

        for (dx, &(o0, o1, wx)) in x_coords.iter().enumerate() {
            let wx_inv = 256 - wx;
            let w00 = wx_inv * wy_inv;
            let w10 = wx * wy_inv;
            let w01 = wx_inv * wy;
            let w11 = wx * wy;
            let doff = dx * 4;
            out_row[doff] = ((u32::from(row0[o0]) * w00
                + u32::from(row0[o1]) * w10
                + u32::from(row1[o0]) * w01
                + u32::from(row1[o1]) * w11
                + 32768)
                >> 16) as u8;
            out_row[doff + 1] = ((u32::from(row0[o0 + 1]) * w00
                + u32::from(row0[o1 + 1]) * w10
                + u32::from(row1[o0 + 1]) * w01
                + u32::from(row1[o1 + 1]) * w11
                + 32768)
                >> 16) as u8;
            out_row[doff + 2] = ((u32::from(row0[o0 + 2]) * w00
                + u32::from(row0[o1 + 2]) * w10
                + u32::from(row1[o0 + 2]) * w01
                + u32::from(row1[o1 + 2]) * w11
                + 32768)
                >> 16) as u8;
            out_row[doff + 3] = 255;
        }
    }
}

/// Captures the requested Windows monitor scaled to `max_width` and JPEG-encoded.
pub fn capture_monitor_jpeg(
    monitor_index: usize,
    max_width: u32,
    quality: u8,
) -> Result<CapturedScreen, String> {
    let mut cap = ScreenCapturer::new()?;
    cap.capture_if_changed(monitor_index, max_width, quality, 0)?
        .ok_or_else(|| "empty capture".to_string())
}

fn cursor_sig_for(ci: &CURSORINFO, mon: &Monitor, dst_w: u32, dst_h: u32) -> u64 {
    let sx = (dst_w as f32) / (mon.width.max(1) as f32);
    let sy = (dst_h as f32) / (mon.height.max(1) as f32);
    let dx = ((ci.ptScreenPos.x - mon.x) as f32 * sx).round() as i32;
    let dy = ((ci.ptScreenPos.y - mon.y) as f32 * sy).round() as i32;
    ((dx as u64) << 32) ^ (dy as u64 & 0xffff_ffff) ^ (ci.hCursor.0 as usize as u64)
}

fn query_cursor_sig(mon: &Monitor, dst_w: u32, dst_h: u32) -> u64 {
    let mut ci = CURSORINFO {
        cbSize: size_of::<CURSORINFO>() as u32,
        ..Default::default()
    };
    if unsafe { GetCursorInfo(&mut ci) }.is_err() {
        return 0;
    }
    if ci.flags.0 & CURSOR_SHOWING.0 == 0 || ci.hCursor.is_invalid() {
        return 0;
    }
    if ci.ptScreenPos.x < mon.x
        || ci.ptScreenPos.x >= mon.right()
        || ci.ptScreenPos.y < mon.y
        || ci.ptScreenPos.y >= mon.bottom()
    {
        return 0;
    }
    cursor_sig_for(&ci, mon, dst_w, dst_h)
}

fn draw_cursor_overlay(mem_dc: HDC, mon: &Monitor, dst_w: u32, dst_h: u32) -> u64 {
    let mut ci = CURSORINFO {
        cbSize: size_of::<CURSORINFO>() as u32,
        ..Default::default()
    };
    if unsafe { GetCursorInfo(&mut ci) }.is_err() {
        return 0;
    }
    if ci.flags.0 & CURSOR_SHOWING.0 == 0 || ci.hCursor.is_invalid() {
        return 0;
    }
    if ci.ptScreenPos.x < mon.x
        || ci.ptScreenPos.x >= mon.right()
        || ci.ptScreenPos.y < mon.y
        || ci.ptScreenPos.y >= mon.bottom()
    {
        return 0;
    }
    let sig = cursor_sig_for(&ci, mon, dst_w, dst_h);

    let mut hot_x = 0i32;
    let mut hot_y = 0i32;
    let mut icon_info: ICONINFO = unsafe { zeroed() };
    if unsafe { GetIconInfo(ci.hCursor.into(), &mut icon_info) }.is_ok() {
        hot_x = icon_info.xHotspot as i32;
        hot_y = icon_info.yHotspot as i32;
        if !icon_info.hbmMask.is_invalid() {
            unsafe {
                let _ = DeleteObject(HGDIOBJ(icon_info.hbmMask.0));
            }
        }
        if !icon_info.hbmColor.is_invalid() {
            unsafe {
                let _ = DeleteObject(HGDIOBJ(icon_info.hbmColor.0));
            }
        }
    }

    let sx = (dst_w as f32) / (mon.width.max(1) as f32);
    let sy = (dst_h as f32) / (mon.height.max(1) as f32);
    let dx = ((ci.ptScreenPos.x - mon.x - hot_x) as f32 * sx).round() as i32;
    let dy = ((ci.ptScreenPos.y - mon.y - hot_y) as f32 * sy).round() as i32;
    let icon_sz = (24.0 * sx.max(0.65)).round().clamp(16.0, 36.0) as i32;

    unsafe {
        let _ = DrawIconEx(
            mem_dc,
            dx,
            dy,
            ci.hCursor.into(),
            icon_sz,
            icon_sz,
            0,
            None,
            DI_NORMAL,
        );
    }

    sig
}

#[derive(Default)]
pub struct ScreenTouchState {
    left_down: bool,
}

impl ScreenTouchState {
    pub fn release_if_held(&mut self, injector: &mut Injector) {
        if self.left_down {
            self.left_down = false;
            injector.apply(&[InputEvent::Button {
                button: Button::Left,
                pressed: false,
            }]);
        }
    }
}

/// Stateful variant of `apply_screen_touch_with_monitors` tracking left button state so stop /
/// disconnect cleanup can guarantee no stuck button-down state.
pub fn apply_screen_touch_tracked(
    injector: &mut Injector,
    touch_state: &mut ScreenTouchState,
    list: &[Monitor],
    monitor_index: usize,
    norm_x: f32,
    norm_y: f32,
    action: &str,
) {
    if action == "probe" {
        return;
    }
    let Some((_, mon)) = pick_monitor(list, monitor_index) else {
        return;
    };
    let nx = if norm_x.is_finite() {
        norm_x.clamp(0.0, 1.0)
    } else {
        0.5
    };
    let ny = if norm_y.is_finite() {
        norm_y.clamp(0.0, 1.0)
    } else {
        0.5
    };
    let px = mon.x + ((mon.width.saturating_sub(1)) as f32 * nx).round() as i32;
    let py = mon.y + ((mon.height.saturating_sub(1)) as f32 * ny).round() as i32;
    set_cursor_position(px, py);

    match action {
        "down" => {
            if !touch_state.left_down {
                touch_state.left_down = true;
                injector.apply(&[InputEvent::Button {
                    button: Button::Left,
                    pressed: true,
                }]);
            }
        }
        "up" => {
            touch_state.release_if_held(injector);
        }
        "tap" => {
            touch_state.release_if_held(injector);
            injector.apply(&[
                InputEvent::Button {
                    button: Button::Left,
                    pressed: true,
                },
                InputEvent::Button {
                    button: Button::Left,
                    pressed: false,
                },
            ]);
        }
        "right_tap" => {
            injector.apply(&[
                InputEvent::Button {
                    button: Button::Right,
                    pressed: true,
                },
                InputEvent::Button {
                    button: Button::Right,
                    pressed: false,
                },
            ]);
        }
        _ => {}
    }
}

/// Maps normalized `(0..1, 0..1)` coordinates inside `monitor_index` against `list` to virtual
/// desktop coordinates, moves the cursor there, and runs `"move"`, `"down"`, `"up"`, `"tap"`, or `"right_tap"`.
pub fn apply_screen_touch_with_monitors(
    injector: &mut Injector,
    list: &[Monitor],
    monitor_index: usize,
    norm_x: f32,
    norm_y: f32,
    action: &str,
) {
    let mut dummy = ScreenTouchState::default();
    apply_screen_touch_tracked(injector, &mut dummy, list, monitor_index, norm_x, norm_y, action);
}

pub fn apply_screen_touch(
    injector: &mut Injector,
    monitor_index: usize,
    norm_x: f32,
    norm_y: f32,
    action: &str,
) {
    let mons = monitors();
    apply_screen_touch_with_monitors(injector, &mons, monitor_index, norm_x, norm_y, action);
}

struct ComMtaGuard(bool);

impl ComMtaGuard {
    fn init() -> Self {
        let hr = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
        Self(hr.is_ok())
    }
}

impl Drop for ComMtaGuard {
    fn drop(&mut self) {
        if self.0 {
            unsafe { CoUninitialize() };
        }
    }
}

/// Returns true if the currently focused Windows UI element (after a tap/click) is an editable
/// text input field where a software keyboard should appear automatically.
pub fn is_focused_input_editable() -> bool {
    let gui_info = unsafe {
        let fg = GetForegroundWindow();
        if fg.is_invalid() {
            None
        } else {
            let tid = GetWindowThreadProcessId(fg, None);
            if tid == 0 {
                None
            } else {
                let mut gui = GUITHREADINFO {
                    cbSize: size_of::<GUITHREADINFO>() as u32,
                    ..zeroed()
                };
                if GetGUIThreadInfo(tid, &mut gui).is_ok() {
                    Some(gui)
                } else {
                    None
                }
            }
        }
    };

    let caret_blinking = gui_info.as_ref().is_some_and(|g| {
        (g.flags & GUI_CARETBLINKING) != Default::default()
            && !g.hwndCaret.is_invalid()
            && g.rcCaret.bottom > g.rcCaret.top
    });

    if let Some(ref gui) = gui_info
        && !gui.hwndFocus.is_invalid()
    {
        let mut buf = [0u16; 64];
        let len = unsafe { GetClassNameW(gui.hwndFocus, &mut buf) };
        if len > 0 {
            let cls = String::from_utf16_lossy(&buf[..len as usize]);
            if matches!(
                cls.as_str(),
                "Edit" | "RICHEDIT50W" | "RichEdit20W" | "RichEditD2DPT" | "Scintilla"
            ) {
                const ES_READONLY_MASK: i32 = 0x0800;
                let style = unsafe { GetWindowLongW(gui.hwndFocus, GWL_STYLE) };
                return (style & ES_READONLY_MASK) == 0;
            }
        }
    }

    let _com = ComMtaGuard::init();
    if let Ok(uia) =
        unsafe { CoCreateInstance::<_, IUIAutomation>(&CUIAutomation, None, CLSCTX_INPROC_SERVER) }
        && let Ok(el) = unsafe { uia.GetFocusedElement() }
    {
        let enabled = unsafe { el.CurrentIsEnabled() }.is_ok_and(|b| b.as_bool());
        if !enabled {
            return false;
        }
        if let Ok(ctrl) = unsafe { el.CurrentControlType() } {
            let is_readonly_value = unsafe {
                el.GetCurrentPatternAs::<IUIAutomationValuePattern>(UIA_ValuePatternId)
            }
            .ok()
            .and_then(|vp| unsafe { vp.CurrentIsReadOnly() }.ok())
            .map(|b| b.as_bool());

            if ctrl == UIA_EditControlTypeId {
                return is_readonly_value != Some(true);
            }
            if ctrl == UIA_ComboBoxControlTypeId {
                return is_readonly_value == Some(false);
            }
            if ctrl == UIA_DocumentControlTypeId || ctrl == UIA_CustomControlTypeId {
                if unsafe {
                    el.GetCurrentPatternAs::<IUIAutomationTextEditPattern>(UIA_TextEditPatternId)
                }
                .is_ok()
                {
                    return is_readonly_value != Some(true);
                }
                if is_readonly_value == Some(false) {
                    return true;
                }
                if ctrl == UIA_DocumentControlTypeId && caret_blinking {
                    return true;
                }
            }
        }
        return false;
    }

    caret_blinking
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scaled_dimensions_preserves_aspect_and_even_bounds() {
        let (w, h) = scaled_dimensions(1920, 1080, 960);
        assert_eq!(w, 960);
        assert_eq!(h, 540);

        let (w2, h2) = scaled_dimensions(2560, 1440, 10000);
        assert_eq!(w2, 1920);
        assert_eq!(h2, 1080);
    }

    #[test]
    fn pick_monitor_clamps_to_available_range() {
        let list = vec![
            Monitor {
                x: 0,
                y: 0,
                width: 1920,
                height: 1080,
                work: (0, 0, 1920, 1040),
                primary: true,
            },
            Monitor {
                x: 1920,
                y: 0,
                width: 1280,
                height: 720,
                work: (1920, 0, 1280, 720),
                primary: false,
            },
        ];
        assert_eq!(pick_monitor(&list, 0).map(|(i, _)| i), Some(0));
        assert_eq!(pick_monitor(&list, 5).map(|(i, _)| i), Some(1));
        assert!(pick_monitor(&[], 0).is_none());
    }

    #[test]
    fn bilinear_downscale_averages_pixels_cleanly() {
        // 4x2 solid bright white -> 2x1 white
        let src = vec![255u8; 32];
        let mut dst = vec![0u8; 8];
        downscale_bgra_bilinear(&src, 4, 2, &mut dst, 2, 1);
        assert_eq!(dst, vec![255u8; 8]);
    }

    #[test]
    fn cached_desktop_skips_pitch_padding_and_handles_resize() {
        let mut scaled = ScaledDesktop::default();
        let mut rows = vec![99u8; 32];
        rows[..12].fill(10);
        rows[16..28].fill(20);
        scaled.update(&rows, 16, 3, 2, 3, 2);
        assert_eq!(&scaled.pixels[..12], &[10; 12]);
        assert_eq!(&scaled.pixels[12..], &[20; 12]);
        scaled.update(&rows, 16, 3, 2, 2, 2);
        assert_eq!(scaled.size, (2, 2));
        assert_eq!(scaled.pixels, [10, 10, 10, 255, 10, 10, 10, 255, 20, 20, 20, 255, 20, 20, 20, 255]);
    }

    #[test]
    fn wic_jpeg_encoder_produces_valid_jpeg() {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
        }
        let factory: IWICImagingFactory =
            unsafe { CoCreateInstance(&CLSID_WICImagingFactory, None, CLSCTX_INPROC_SERVER) }
                .expect("WIC factory");
        let bgr = vec![120u8; 64 * 64 * 3];
        let mut out = Vec::new();
        encode_jpeg_wic(&factory, &bgr, 64, 64, 80, &mut out).expect("WIC JPEG encode");
        assert!(out.len() > 100);
        // Standard JPEG SOI marker 0xFF 0xD8
        assert_eq!(&out[..2], &[0xFF, 0xD8]);
    }
}
