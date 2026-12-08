//! Mouse injection through `SendInput`.
//!
//! Three things here matter more than they look:
//!
//! 1. **Residual accumulation.** The client sends fractional deltas. Rounding each batch
//!    would truncate slow movement to zero and the cursor would stutter. The injector keeps
//!    the fractional remainder between calls, so travel is never lost.
//! 2. **One `SendInput` per batch.** `anox_input::coalesce` already merged the pointer
//!    samples; this turns the whole batch into a single kernel call.
//! 3. **Relative motion only.** Never absolute coordinates — the OS acceleration curve then
//!    behaves exactly as it does for a real mouse, and DPI scaling stops mattering.

use std::mem::size_of;
use std::time::Duration;

use anox_input::{Button, InputEvent};
use windows::Win32::Foundation::{POINT, RECT};
use windows::Win32::UI::Controls::{
    CreateSyntheticPointerDevice, HSYNTHETICPOINTERDEVICE, POINTER_FEEDBACK_NONE,
    POINTER_TYPE_INFO, POINTER_TYPE_INFO_0,
};
use windows::Win32::UI::Input::KeyboardAndMouse::{
    INPUT, INPUT_0, INPUT_KEYBOARD, INPUT_MOUSE, KEYBD_EVENT_FLAGS, KEYBDINPUT,
    KEYEVENTF_EXTENDEDKEY, KEYEVENTF_KEYUP, KEYEVENTF_SCANCODE, KEYEVENTF_UNICODE,
    MOUSE_EVENT_FLAGS, MOUSEEVENTF_HWHEEL, MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP,
    MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP, MOUSEEVENTF_MOVE, MOUSEEVENTF_RIGHTDOWN,
    MOUSEEVENTF_RIGHTUP, MOUSEEVENTF_WHEEL, MOUSEEVENTF_XDOWN, MOUSEEVENTF_XUP, MOUSEINPUT,
    SendInput, VK_MEDIA_NEXT_TRACK, VK_MEDIA_PLAY_PAUSE, VK_MEDIA_PREV_TRACK, VK_MEDIA_STOP,
    VK_VOLUME_DOWN, VK_VOLUME_MUTE, VK_VOLUME_UP, VIRTUAL_KEY,
};
use windows::Win32::UI::Input::Pointer::{
    InjectSyntheticPointerInput, POINTER_FLAG_DOWN, POINTER_FLAG_INCONTACT, POINTER_FLAG_INRANGE,
    POINTER_FLAG_PRIMARY, POINTER_FLAG_UP, POINTER_FLAG_UPDATE, POINTER_FLAGS, POINTER_INFO,
    POINTER_TOUCH_INFO,
};
use windows::Win32::UI::WindowsAndMessaging::{GetCursorPos, PT_TOUCH, SetCursorPos};

/// One wheel notch, as Windows defines it.
const WHEEL_DELTA: f32 = 120.0;

/// XBUTTON1 / XBUTTON2 for back and forward.
const XBUTTON1: u32 = 1;
const XBUTTON2: u32 = 2;

fn mouse_input(dx: i32, dy: i32, data: u32, flags: MOUSE_EVENT_FLAGS) -> INPUT {
    INPUT {
        r#type: INPUT_MOUSE,
        Anonymous: INPUT_0 {
            mi: MOUSEINPUT {
                dx,
                dy,
                mouseData: data,
                dwFlags: flags,
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn send(inputs: &[INPUT]) -> u32 {
    if inputs.is_empty() {
        return 0;
    }
    // SAFETY: `inputs` is a valid slice; `size_of::<INPUT>()` is the struct size SendInput
    // requires, and the slice outlives the call.
    unsafe { SendInput(inputs, size_of::<INPUT>() as i32) }
}

fn key_input(scancode: u16, extended: bool, pressed: bool) -> INPUT {
    let mut flags = KEYEVENTF_SCANCODE;
    if extended {
        flags |= KEYEVENTF_EXTENDEDKEY;
    }
    if !pressed {
        flags |= KEYEVENTF_KEYUP;
    }

    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 {
            ki: KEYBDINPUT {
                // Scancode-only injection: the key means the same on every layout.
                wVk: VIRTUAL_KEY(0),
                wScan: scancode,
                dwFlags: KEYBD_EVENT_FLAGS(flags.0),
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

/// One UTF-16 code unit as text. `KEYEVENTF_UNICODE` makes Windows deliver it as a
/// character instead of looking up a key, which is the only way Chinese, emoji, and
/// layout-independent punctuation can arrive intact.
fn unicode_input(unit: u16, pressed: bool) -> INPUT {
    let mut flags = KEYEVENTF_UNICODE;
    if !pressed {
        flags |= KEYEVENTF_KEYUP;
    }

    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 {
            ki: KEYBDINPUT {
                wVk: VIRTUAL_KEY(0),
                wScan: unit,
                dwFlags: KEYBD_EVENT_FLAGS(flags.0),
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

/// One virtual-key event with `KEYEVENTF_EXTENDEDKEY`, used for media keys.
///
/// Media keys are not scancodes: applications and the shell listen for these virtual keys,
/// so this builds a `KEYBDINPUT` with `wVk` set instead of going through `key_input`.
fn extended_vk_input(vk: VIRTUAL_KEY, pressed: bool) -> INPUT {
    let mut flags = KEYEVENTF_EXTENDEDKEY;
    if !pressed {
        flags |= KEYEVENTF_KEYUP;
    }

    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 {
            ki: KEYBDINPUT {
                wVk: vk,
                wScan: 0,
                dwFlags: KEYBD_EVENT_FLAGS(flags.0),
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

/// Maps a media key name from the control protocol to its Windows virtual key.
///
/// The names are the wire values of `ActionSpec::Media`; an unknown name returns `None` so
/// the caller can refuse the whole action batch before any side effect.
pub fn media_key_vk(key: &str) -> Option<VIRTUAL_KEY> {
    match key {
        "play_pause" => Some(VK_MEDIA_PLAY_PAUSE),
        "next" => Some(VK_MEDIA_NEXT_TRACK),
        "prev" => Some(VK_MEDIA_PREV_TRACK),
        "stop" => Some(VK_MEDIA_STOP),
        "volume_up" => Some(VK_VOLUME_UP),
        "volume_down" => Some(VK_VOLUME_DOWN),
        "mute" => Some(VK_VOLUME_MUTE),
        _ => None,
    }
}

/// Injects one media key as a virtual-key press and release in a single `SendInput` call.
///
/// Returns how many events Windows accepted; an unknown key injects nothing and returns 0.
pub fn press_media_key(key: &str) -> usize {
    let Some(vk) = media_key_vk(key) else {
        return 0;
    };
    let inputs = [extended_vk_input(vk, true), extended_vk_input(vk, false)];
    send(&inputs) as usize
}

/// Current cursor position in virtual-desktop coordinates.
pub fn cursor_position() -> Option<(i32, i32)> {
    let mut point = POINT::default();
    // SAFETY: valid out-parameter.
    unsafe { GetCursorPos(&mut point).ok()? };
    Some((point.x, point.y))
}

/// Teleports the cursor. Used for recovery, monitor jump, edge wrap, and the self-test.
pub fn set_cursor_position(x: i32, y: i32) -> bool {
    // SAFETY: plain Win32 call with plain integers.
    unsafe { SetCursorPos(x, y).is_ok() }
}

/// Wraps the cursor to the opposite virtual-desktop boundary when `edge_wrap` is enabled
/// and a relative move pushed it onto an outer edge.
pub fn wrap_cursor_at_edges(dx: i32, dy: i32) {
    if dx == 0 && dy == 0 {
        return;
    }
    let Some((x, y)) = cursor_position() else {
        return;
    };
    let Some((vx, vy, vw, vh)) = crate::virtual_bounds() else {
        return;
    };
    if vw < 4 || vh < 4 {
        return;
    }
    let right = vx + vw - 1;
    let bottom = vy + vh - 1;
    let mut nx = x;
    let mut ny = y;
    let mut wrapped = false;
    if dx < 0 && x <= vx {
        nx = right - 2;
        wrapped = true;
    } else if dx > 0 && x >= right {
        nx = vx + 2;
        wrapped = true;
    }
    if dy < 0 && y <= vy {
        ny = bottom - 2;
        wrapped = true;
    } else if dy > 0 && y >= bottom {
        ny = vy + 2;
        wrapped = true;
    }
    if wrapped {
        let monitors = crate::monitors();
        if !monitors.is_empty()
            && !monitors
                .iter()
                .any(|m| nx >= m.x && nx < m.right() && ny >= m.y && ny < m.bottom())
        {
            // Keep wrapped point inside a real monitor on asymmetric/L-shaped setups.
            if let Some(best) = monitors.iter().min_by_key(|m| {
                let cx = nx.clamp(m.x, m.right() - 1);
                let cy = ny.clamp(m.y, m.bottom() - 1);
                (nx - cx).abs() as i64 + (ny - cy).abs() as i64
            }) {
                nx = nx.clamp(best.x + 2, (best.right() - 3).max(best.x));
                ny = ny.clamp(best.y + 2, (best.bottom() - 3).max(best.y));
            }
        }
        set_cursor_position(nx, ny);
    }
}

/// Stateful injector. Holds the sub-pixel remainder between batches.
#[derive(Debug, Default)]
pub struct Injector {
    residual_x: f32,
    residual_y: f32,
    /// Fractional wheel notches not yet sent. Two-finger scrolling produces many small
    /// deltas; without this a slow scroll rounds to nothing and the page never moves.
    wheel_residual: f32,
    hwheel_residual: f32,
}

impl Injector {
    pub fn new() -> Self {
        Self::default()
    }

    /// Splits a fractional delta into whole pixels plus a retained remainder.
    fn quantize(&mut self, dx: f32, dy: f32) -> (i32, i32) {
        let total_x = self.residual_x + if dx.is_finite() { dx } else { 0.0 };
        let total_y = self.residual_y + if dy.is_finite() { dy } else { 0.0 };

        // Truncate toward zero so direction reversals don't creep.
        let whole_x = total_x.trunc();
        let whole_y = total_y.trunc();

        self.residual_x = total_x - whole_x;
        self.residual_y = total_y - whole_y;

        (whole_x as i32, whole_y as i32)
    }

    /// Splits fractional wheel notches into whole notches plus a retained remainder.
    fn quantize_wheel(&mut self, dy: f32) -> i32 {
        Self::quantize_axis(&mut self.wheel_residual, dy)
    }

    fn quantize_hwheel(&mut self, dx: f32) -> i32 {
        Self::quantize_axis(&mut self.hwheel_residual, dx)
    }

    fn quantize_axis(residual: &mut f32, delta: f32) -> i32 {
        if !delta.is_finite() {
            return 0;
        }
        *residual += delta;
        let whole = residual.trunc();
        *residual -= whole;
        whole as i32
    }

    /// Applies a batch of events with a single `SendInput` call.
    ///
    /// Returns how many Windows input events were emitted (pointer motion may be dropped
    /// when it rounds to zero — the remainder stays queued for the next batch).
    pub fn apply(&mut self, events: &[InputEvent]) -> usize {
        self.apply_tracked(events).0
    }

    /// Applies a batch of events and returns `(emitted_events, net_dx, net_dy)`.
    pub fn apply_tracked(&mut self, events: &[InputEvent]) -> (usize, i32, i32) {
        let mut inputs: Vec<INPUT> = Vec::with_capacity(events.len());
        let mut net_dx = 0i32;
        let mut net_dy = 0i32;

        for event in events {
            match *event {
                InputEvent::Pointer { dx, dy } => {
                    let (dx, dy) = self.quantize(dx, dy);
                    if dx != 0 || dy != 0 {
                        net_dx = net_dx.saturating_add(dx);
                        net_dy = net_dy.saturating_add(dy);
                        inputs.push(mouse_input(dx, dy, 0, MOUSEEVENTF_MOVE));
                    }
                }
                InputEvent::Button { button, pressed } => {
                    let (flags, data) = match (button, pressed) {
                        (Button::Left, true) => (MOUSEEVENTF_LEFTDOWN, 0),
                        (Button::Left, false) => (MOUSEEVENTF_LEFTUP, 0),
                        (Button::Right, true) => (MOUSEEVENTF_RIGHTDOWN, 0),
                        (Button::Right, false) => (MOUSEEVENTF_RIGHTUP, 0),
                        (Button::Middle, true) => (MOUSEEVENTF_MIDDLEDOWN, 0),
                        (Button::Middle, false) => (MOUSEEVENTF_MIDDLEUP, 0),
                        (Button::Back, true) => (MOUSEEVENTF_XDOWN, XBUTTON1),
                        (Button::Back, false) => (MOUSEEVENTF_XUP, XBUTTON1),
                        (Button::Forward, true) => (MOUSEEVENTF_XDOWN, XBUTTON2),
                        (Button::Forward, false) => (MOUSEEVENTF_XUP, XBUTTON2),
                    };
                    inputs.push(mouse_input(0, 0, data, flags));
                }
                InputEvent::Wheel { dx, dy } => {
                    let whole = self.quantize_wheel(dy);
                    if whole != 0 {
                        inputs.push(mouse_input(
                            0,
                            0,
                            (whole as f32 * WHEEL_DELTA) as i32 as u32,
                            MOUSEEVENTF_WHEEL,
                        ));
                    }
                    let hwhole = self.quantize_hwheel(dx);
                    if hwhole != 0 {
                        inputs.push(mouse_input(
                            0,
                            0,
                            (hwhole as f32 * WHEEL_DELTA) as i32 as u32,
                            MOUSEEVENTF_HWHEEL,
                        ));
                    }
                }
                // Keys never ride the UDP plane: a lost key-up would be a stuck key, so
                // they go over TCP (`key_chord` / `insert_text`).
                InputEvent::Key { .. } => {}
            }
        }

        (send(&inputs) as usize, net_dx, net_dy)
    }
}

/// How [`ZoomInjector`] applies a semantic pinch gesture.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ZoomMode {
    Auto,
    Touch,
    CtrlWheel,
}

/// Lifecycle phase of a pinch-zoom gesture.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ZoomPhase {
    Begin,
    Update,
    End,
}

/// Thread-safe owner for a Win32 synthetic pointer device handle.
///
/// The handle is only ever accessed through `&mut ZoomInjector`, so it is never shared
/// across threads concurrently even though the async session task may migrate across
/// Tokio worker threads between awaits.
#[derive(Debug)]
struct SyntheticTouchDevice(HSYNTHETICPOINTERDEVICE);

// SAFETY: Access is serialized by `&mut ZoomInjector`; Win32 user32 synthetic pointer
// handles are process-wide kernel objects, not thread-affine.
unsafe impl Send for SyntheticTouchDevice {}

impl Drop for SyntheticTouchDevice {
    fn drop(&mut self) {
        use windows::core::Free as _;
        // SAFETY: `self.0` was created by `CreateSyntheticPointerDevice` and is owned solely
        // by this wrapper.
        unsafe { self.0.free() };
    }
}

/// Stateful pinch-zoom injector: prefers `PT_TOUCH` synthetic pinch when touch-native
/// apps are targeted or explicitly requested, and falls back to `Ctrl + wheel` for apps
/// that ignore touch zoom or if synthetic touch injection is unavailable.
///
/// Tracks whether `Ctrl` or synthetic touch contacts are currently held down so a client
/// disconnect never strands a modifier or contact.
#[derive(Debug, Default)]
pub struct ZoomInjector {
    ctrl_held: bool,
    wheel_residual: f32,
    touch_device: Option<SyntheticTouchDevice>,
    touch_active: bool,
    touch_center: (i32, i32),
    touch_span_px: f32,
}

impl ZoomInjector {
    const SCANCODE_LCTRL: u16 = 0x1D;
    const INITIAL_SPAN_PX: f32 = 80.0;
    const MIN_SPAN_PX: f32 = 24.0;
    const MAX_SPAN_PX: f32 = 380.0;
    const PX_PER_NOTCH: f32 = 64.0;
    /// Fine wheel step so `Ctrl + wheel` zooms smoothly in browsers/editors without losing
    /// sub-notch fractions on legacy Win32 controls.
    const WHEEL_UNIT: f32 = WHEEL_DELTA;

    pub fn new() -> Self {
        Self::default()
    }

    /// Processes one semantic zoom frame from the control plane.
    pub fn handle(
        &mut self,
        phase: ZoomPhase,
        delta: f32,
        mode: ZoomMode,
        foreground_exe: Option<&str>,
    ) {
        match phase {
            ZoomPhase::Begin => self.begin(mode, foreground_exe),
            ZoomPhase::Update => self.update(delta, mode, foreground_exe),
            ZoomPhase::End => self.release_all(),
        }
    }

    /// Releases any held modifier or touch contacts. Safe to call on disconnect.
    pub fn release_all(&mut self) {
        if self.touch_active {
            if let Some(ref device) = self.touch_device {
                let _ = Self::inject_touch_pair(
                    device.0,
                    self.touch_center,
                    self.touch_span_px,
                    POINTER_FLAG_UP,
                    false,
                );
            }
            self.touch_active = false;
        }
        if self.ctrl_held {
            send(&[key_input(Self::SCANCODE_LCTRL, false, false)]);
            self.ctrl_held = false;
        }
        self.wheel_residual = 0.0;
    }

    fn begin(&mut self, mode: ZoomMode, foreground_exe: Option<&str>) {
        self.release_all();
        if Self::should_use_touch(mode, foreground_exe) && self.begin_touch() {
            return;
        }
        self.begin_ctrl_wheel();
    }

    fn update(&mut self, delta: f32, mode: ZoomMode, foreground_exe: Option<&str>) {
        if !delta.is_finite() || delta == 0.0 {
            return;
        }
        if !self.touch_active && !self.ctrl_held {
            self.begin(mode, foreground_exe);
        }

        if self.touch_active {
            let next_span = (self.touch_span_px + delta * Self::PX_PER_NOTCH)
                .clamp(Self::MIN_SPAN_PX, Self::MAX_SPAN_PX);
            if let Some(ref device) = self.touch_device {
                let flags = POINTER_FLAG_UPDATE | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT;
                if Self::inject_touch_pair(device.0, self.touch_center, next_span, flags, true).is_ok()
                {
                    self.touch_span_px = next_span;
                    return;
                }
            }
            // Touch injection failed mid-gesture: lift contacts and fall back to Ctrl+wheel.
            self.release_all();
            self.begin_ctrl_wheel();
        }

        let step = Self::quantize_zoom_wheel(&mut self.wheel_residual, delta);
        if step != 0 {
            send(&[mouse_input(0, 0, step as u32, MOUSEEVENTF_WHEEL)]);
        }
    }

    fn begin_ctrl_wheel(&mut self) {
        if !self.ctrl_held {
            send(&[key_input(Self::SCANCODE_LCTRL, false, true)]);
            std::thread::sleep(Duration::from_millis(MODIFIER_SETTLE_MS));
            self.ctrl_held = true;
        }
        self.wheel_residual = 0.0;
    }

    fn begin_touch(&mut self) -> bool {
        let Some(center) = cursor_position() else {
            return false;
        };
        let device = match self.touch_device {
            Some(ref existing) => existing.0,
            None => {
                // SAFETY: valid enum and feedback constant; handle is cleaned up in Drop.
                let created =
                    unsafe { CreateSyntheticPointerDevice(PT_TOUCH, 2, POINTER_FEEDBACK_NONE) };
                let Ok(created) = created else {
                    return false;
                };
                self.touch_device = Some(SyntheticTouchDevice(created));
                created
            }
        };

        let span = Self::INITIAL_SPAN_PX;
        let flags = POINTER_FLAG_DOWN | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT;
        if Self::inject_touch_pair(device, center, span, flags, true).is_err() {
            return false;
        }
        self.touch_active = true;
        self.touch_center = center;
        self.touch_span_px = span;
        true
    }

    fn inject_touch_pair(
        device: HSYNTHETICPOINTERDEVICE,
        center: (i32, i32),
        span_px: f32,
        flags: POINTER_FLAGS,
        primary_on_first: bool,
    ) -> windows::core::Result<()> {
        let half = span_px.round() as i32;
        let p0 = Self::clamp_to_virtual((center.0 - half, center.1));
        let p1 = Self::clamp_to_virtual((center.0 + half, center.1));
        let f0 = if primary_on_first {
            flags | POINTER_FLAG_PRIMARY
        } else {
            flags
        };
        let infos = [
            Self::touch_info(0, p0, f0),
            Self::touch_info(1, p1, flags),
        ];
        // SAFETY: `device` is a live synthetic touch device and `infos` contains two
        // initialized `POINTER_TYPE_INFO` entries for the duration of the call.
        unsafe { InjectSyntheticPointerInput(device, &infos) }
    }

    fn touch_info(id: u32, point: (i32, i32), flags: POINTER_FLAGS) -> POINTER_TYPE_INFO {
        let pt = POINT {
            x: point.0,
            y: point.1,
        };
        let rc = RECT {
            left: point.0 - 2,
            top: point.1 - 2,
            right: point.0 + 2,
            bottom: point.1 + 2,
        };
        POINTER_TYPE_INFO {
            r#type: PT_TOUCH,
            Anonymous: POINTER_TYPE_INFO_0 {
                touchInfo: POINTER_TOUCH_INFO {
                    pointerInfo: POINTER_INFO {
                        pointerType: PT_TOUCH,
                        pointerId: id,
                        pointerFlags: flags,
                        ptPixelLocation: pt,
                        ..Default::default()
                    },
                    rcContact: rc,
                    rcContactRaw: rc,
                    orientation: 90,
                    pressure: 512,
                    ..Default::default()
                },
            },
        }
    }

    fn clamp_to_virtual(point: (i32, i32)) -> (i32, i32) {
        let Some((vx, vy, vw, vh)) = crate::virtual_bounds() else {
            return point;
        };
        let max_x = (vx + vw - 1).max(vx);
        let max_y = (vy + vh - 1).max(vy);
        (point.0.clamp(vx, max_x), point.1.clamp(vy, max_y))
    }

    fn should_use_touch(mode: ZoomMode, foreground_exe: Option<&str>) -> bool {
        match mode {
            ZoomMode::Touch => true,
            ZoomMode::CtrlWheel => false,
            ZoomMode::Auto => matches!(
                foreground_exe,
                Some(
                    "microsoft.photos.exe"
                        | "photos.exe"
                        | "maps.exe"
                        | "drawboardpdf.exe"
                        | "onenote.exe"
                )
            ),
        }
    }

    fn quantize_zoom_wheel(residual: &mut f32, delta: f32) -> i32 {
        if !delta.is_finite() {
            return 0;
        }
        *residual += delta * Self::WHEEL_UNIT;
        let whole = residual.trunc();
        *residual -= whole;
        whole as i32
    }
}

impl Drop for ZoomInjector {
    fn drop(&mut self) {
        self.release_all();
    }
}

/// Releases every modifier key and primary mouse button. Used by panic-release in the host
/// tray and disconnect cleanup so a session can never strand a key down.
pub fn panic_release_all() {
    let mut inputs: Vec<INPUT> = Vec::with_capacity(12);
    for (scancode, extended) in [
        (0x1D, false),
        (0x1D, true),
        (0x2A, false),
        (0x36, false),
        (0x38, false),
        (0x38, true),
        (0x5B, true),
        (0x5C, true),
    ] {
        inputs.push(key_input(scancode, extended, false));
    }
    inputs.push(mouse_input(0, 0, 0, MOUSEEVENTF_LEFTUP));
    inputs.push(mouse_input(0, 0, 0, MOUSEEVENTF_RIGHTUP));
    inputs.push(mouse_input(0, 0, 0, MOUSEEVENTF_MIDDLEUP));
    send(&inputs);
}

/// Injects keyboard chords from set-1 scancodes, and Unicode text.
///
/// A chord is press-in-order, release-in-reverse. Modifiers are held for a short, fixed
/// window so an application's message loop actually sees `Ctrl` down before `C` down —
/// a single `SendInput` batch releases everything within a few milliseconds, which
/// browser keyboard testers render as a bare `C`. The three calls are made synchronously
/// inside one frame handler: there is no network boundary between them, so a lost packet
/// cannot leave a modifier down.
#[derive(Debug, Default)]
pub struct KeyInjector;

impl KeyInjector {
    pub fn new() -> Self {
        Self
    }

    /// Returns how many key events Windows accepted.
    pub fn chord(&mut self, keys: &[(u16, bool)]) -> usize {
        if keys.is_empty() {
            return 0;
        }

        let (modifiers, rest) = split_chord(keys);
        if modifiers.is_empty() || rest.is_empty() {
            return send(&chord_inputs(keys)) as usize;
        }

        let downs: Vec<INPUT> = modifiers
            .iter()
            .map(|&(scancode, extended)| key_input(scancode, extended, true))
            .collect();
        let mut emitted = send(&downs) as usize;
        std::thread::sleep(Duration::from_millis(MODIFIER_SETTLE_MS));

        emitted += send(&chord_inputs(&rest)) as usize;
        std::thread::sleep(Duration::from_millis(MODIFIER_HOLD_MS));

        let ups: Vec<INPUT> = modifiers
            .iter()
            .rev()
            .map(|&(scancode, extended)| key_input(scancode, extended, false))
            .collect();
        emitted += send(&ups) as usize;
        emitted
    }

    /// Types text into the focused window.
    ///
    /// Newlines and tabs become real Enter and Tab keys; other control characters are
    /// dropped rather than injected as invisible garbage. Everything else, including
    /// surrogate pairs for emoji, goes through `KEYEVENTF_UNICODE`.
    ///
    /// Work is sent in batches so a large paste cannot build millions of `INPUT` structs
    /// in one allocation. Returns the number of events Windows accepted.
    pub fn type_text(&mut self, text: &str) -> usize {
        const MAX_EVENTS_PER_CALL: usize = 1024;

        let mut emitted = 0usize;
        let mut inputs: Vec<INPUT> = Vec::with_capacity(MAX_EVENTS_PER_CALL);
        let mut chars = text.chars().peekable();

        while let Some(ch) = chars.next() {
            // Leave room for the largest single character (a surrogate pair: four events).
            if inputs.len() + 4 > MAX_EVENTS_PER_CALL {
                emitted += send(&inputs) as usize;
                inputs.clear();
            }

            if ch == '\r' {
                // CRLF is one Enter, not two.
                if chars.peek() == Some(&'\n') {
                    chars.next();
                }
                push_key(&mut inputs, 0x1C, false);
            } else {
                push_text_char(&mut inputs, ch);
            }
        }

        if !inputs.is_empty() {
            emitted += send(&inputs) as usize;
        }
        emitted
    }
}

/// Appends the events for one already-normalised character.
fn push_text_char(inputs: &mut Vec<INPUT>, ch: char) {
    match ch {
        '\n' => push_key(inputs, 0x1C, false),
        '\t' => push_key(inputs, 0x0F, false),
        c if c.is_control() => {}
        c => {
            let mut buf = [0u16; 2];
            for unit in c.encode_utf16(&mut buf) {
                inputs.push(unicode_input(*unit, true));
                inputs.push(unicode_input(*unit, false));
            }
        }
    }
}

/// Press and release one key, for text control characters.
fn push_key(inputs: &mut Vec<INPUT>, scancode: u16, extended: bool) {
    inputs.push(key_input(scancode, extended, true));
    inputs.push(key_input(scancode, extended, false));
}

/// Releases left/right Ctrl, Shift, Alt, and Win modifiers in case a remote chord was interrupted.
pub fn release_stuck_keys() -> u32 {
    let inputs = [
        key_input(0x1D, false, false), // LCtrl
        key_input(0x1D, true, false),  // RCtrl
        key_input(0x2A, false, false), // LShift
        key_input(0x36, false, false), // RShift
        key_input(0x38, false, false), // LAlt
        key_input(0x38, true, false),  // RAlt
        key_input(0x5B, true, false),  // LWin
        key_input(0x5C, true, false),  // RWin
    ];
    send(&inputs)
}

/// Both left and right modifiers, in set-1 scancodes.
const MODIFIER_SCANCODES: [u16; 8] = [0x1D, 0x2A, 0x38, 0x5B, 0x9D, 0x36, 0xB8, 0x5C];

/// Time for the desktop to settle after the modifier down, and for the key to be seen
/// before the modifier comes back up. Together ~30 ms: long enough for a browser, short
/// enough that a shortcut still feels instantaneous.
const MODIFIER_SETTLE_MS: u64 = 12;
const MODIFIER_HOLD_MS: u64 = 18;

type Scancode = (u16, bool);

/// Separates held modifiers from the keys they modify, preserving order within each half.
fn split_chord(keys: &[Scancode]) -> (Vec<Scancode>, Vec<Scancode>) {
    let modifiers = keys
        .iter()
        .copied()
        .filter(|(scancode, _)| MODIFIER_SCANCODES.contains(scancode))
        .collect();
    let rest = keys
        .iter()
        .copied()
        .filter(|(scancode, _)| !MODIFIER_SCANCODES.contains(scancode))
        .collect();
    (modifiers, rest)
}

/// Builds the press/release sequence for a chord. Split from `Injector::chord` so the
/// ordering can be unit-tested without a desktop to inject into.
fn chord_inputs(keys: &[(u16, bool)]) -> Vec<INPUT> {
    if keys.is_empty() {
        return Vec::new();
    }

    let mut inputs: Vec<INPUT> = Vec::with_capacity(keys.len() * 2);
    for &(scancode, extended) in keys {
        inputs.push(key_input(scancode, extended, true));
    }
    for &(scancode, extended) in keys.iter().rev() {
        inputs.push(key_input(scancode, extended, false));
    }
    inputs
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn media_keys_map_to_the_expected_virtual_keys() {
        let cases = [
            ("play_pause", VK_MEDIA_PLAY_PAUSE, 0xB3),
            ("next", VK_MEDIA_NEXT_TRACK, 0xB0),
            ("prev", VK_MEDIA_PREV_TRACK, 0xB1),
            ("stop", VK_MEDIA_STOP, 0xB2),
            ("volume_up", VK_VOLUME_UP, 0xAF),
            ("volume_down", VK_VOLUME_DOWN, 0xAE),
            ("mute", VK_VOLUME_MUTE, 0xAD),
        ];
        for (name, vk, code) in cases {
            assert_eq!(vk.0, code, "wrong constant for {name}");
            assert_eq!(media_key_vk(name), Some(vk), "unmapped key {name}");
        }
        for unknown in ["", "PLAY_PAUSE", "play-pause", "rewind"] {
            assert_eq!(media_key_vk(unknown), None, "unexpectedly accepted {unknown}");
        }
    }

    #[test]
    fn media_press_and_release_use_extended_virtual_keys() {
        let inputs = [
            extended_vk_input(VK_MEDIA_PLAY_PAUSE, true),
            extended_vk_input(VK_MEDIA_PLAY_PAUSE, false),
        ];
        // SAFETY: both inputs were built as keyboard events by extended_vk_input.
        let read = |input: &INPUT| unsafe { (input.Anonymous.ki.wVk, input.Anonymous.ki.dwFlags) };

        let (vk, down) = read(&inputs[0]);
        let (vk_up, up) = read(&inputs[1]);
        assert_eq!(vk, VK_MEDIA_PLAY_PAUSE);
        assert_eq!(vk.0, 0xB3);
        assert_eq!(vk_up, vk);
        assert!(down.contains(KEYEVENTF_EXTENDEDKEY));
        assert!(!down.contains(KEYEVENTF_KEYUP));
        assert!(up.contains(KEYEVENTF_EXTENDEDKEY));
        assert!(up.contains(KEYEVENTF_KEYUP));
    }

    #[test]
    fn residual_survives_slow_motion() {
        let mut injector = Injector::default();
        // Ten 0.3 px steps is 3 px of travel; naive rounding would emit nothing at all.
        let mut emitted = 0;
        for _ in 0..10 {
            emitted += injector.quantize(0.3, 0.0).0;
        }
        assert_eq!(emitted, 3);
    }

    #[test]
    fn residual_is_bounded() {
        let mut injector = Injector::default();
        for _ in 0..1000 {
            injector.quantize(0.7, 0.7);
        }
        assert!(injector.residual_x.abs() < 1.0);
        assert!(injector.residual_y.abs() < 1.0);
    }

    #[test]
    fn reversals_do_not_creep() {
        let mut injector = Injector::default();
        let (mut x, mut y) = (0i32, 0i32);
        for _ in 0..100 {
            let (dx, dy) = injector.quantize(1.5, 1.5);
            x += dx;
            y += dy;
            let (dx, dy) = injector.quantize(-1.5, -1.5);
            x += dx;
            y += dy;
        }
        assert!(x.abs() <= 1 && y.abs() <= 1, "creep: {x},{y}");
    }

    #[test]
    fn non_finite_deltas_are_ignored() {
        let mut injector = Injector::default();
        assert_eq!(injector.quantize(f32::NAN, f32::INFINITY), (0, 0));
        assert_eq!(injector.quantize(2.0, 2.0), (2, 2));
    }

    #[test]
    fn slow_scroll_accumulates_to_whole_notches() {
        let mut injector = Injector::default();
        // Eight eighths of a notch is exactly one notch.
        let mut notches = 0;
        for _ in 0..8 {
            notches += injector.quantize_wheel(0.125);
        }
        assert_eq!(notches, 1);
        assert!(injector.wheel_residual.abs() < 1e-6);
    }

    #[test]
    fn wheel_direction_is_preserved() {
        let mut injector = Injector::default();
        assert_eq!(injector.quantize_wheel(-1.0), -1);
        assert_eq!(injector.quantize_wheel(-0.5), 0);
        assert_eq!(injector.quantize_wheel(-0.5), -1);
    }

    #[test]
    fn chord_presses_in_order_and_releases_in_reverse() {
        let keys = [(0x1Du16, false), (0x5Bu16, true), (0x4Du16, true)];
        let inputs = chord_inputs(&keys);
        assert_eq!(inputs.len(), keys.len() * 2);

        let read = |input: &INPUT| {
            // SAFETY: every input here was built by `key_input` as a keyboard event.
            unsafe { (input.Anonymous.ki.wScan, input.Anonymous.ki.dwFlags) }
        };

        for (index, &(scancode, extended)) in keys.iter().enumerate() {
            let (scan, flags) = read(&inputs[index]);
            assert_eq!(scan, scancode);
            assert!(flags.contains(KEYEVENTF_SCANCODE));
            assert!(!flags.contains(KEYEVENTF_KEYUP));
            assert_eq!(flags.contains(KEYEVENTF_EXTENDEDKEY), extended);
        }

        for (offset, &(scancode, extended)) in keys.iter().rev().enumerate() {
            let (scan, flags) = read(&inputs[keys.len() + offset]);
            assert_eq!(scan, scancode);
            assert!(flags.contains(KEYEVENTF_KEYUP));
            assert_eq!(flags.contains(KEYEVENTF_EXTENDEDKEY), extended);
        }
    }

    #[test]
    fn empty_chord_builds_nothing() {
        assert!(chord_inputs(&[]).is_empty());
    }

    #[test]
    fn modifiers_are_split_out_without_reordering() {
        let keys = [(0x1Du16, false), (0x2A, false), (0x2E, false), (0x5B, true)];
        let (modifiers, rest) = split_chord(&keys);
        assert_eq!(modifiers, vec![(0x1D, false), (0x2A, false), (0x5B, true)]);
        assert_eq!(rest, vec![(0x2E, false)]);
    }

    fn read(input: &INPUT) -> (u16, KEYBD_EVENT_FLAGS) {
        // SAFETY: every input here is built by `key_input` or `unicode_input`.
        unsafe { (input.Anonymous.ki.wScan, input.Anonymous.ki.dwFlags) }
    }

    #[test]
    fn unicode_text_does_not_use_a_scancode() {
        let mut inputs = Vec::new();
        push_text_char(&mut inputs, '你');
        assert_eq!(inputs.len(), 2, "one code unit, down and up");

        let (scan, down) = read(&inputs[0]);
        let (_, up) = read(&inputs[1]);
        assert_eq!(scan, '你' as u16);
        assert!(down.contains(KEYEVENTF_UNICODE));
        assert!(!down.contains(KEYEVENTF_SCANCODE));
        assert!(!down.contains(KEYEVENTF_KEYUP));
        assert!(up.contains(KEYEVENTF_KEYUP));
    }

    #[test]
    fn emoji_is_sent_as_a_surrogate_pair() {
        let mut inputs = Vec::new();
        push_text_char(&mut inputs, '🚀');
        assert_eq!(inputs.len(), 4, "two code units, each down and up");

        let units: Vec<u16> = inputs
            .iter()
            .step_by(2)
            .map(|input| read(input).0)
            .collect();
        assert_eq!(units, vec![0xD83D, 0xDE80]);
        assert!(inputs.iter().all(|input| {
            let (_, flags) = read(input);
            flags.contains(KEYEVENTF_UNICODE)
        }));
    }

    #[test]
    fn newline_and_tab_become_real_keys() {
        let mut inputs = Vec::new();
        push_text_char(&mut inputs, '\n');
        push_text_char(&mut inputs, '\t');
        assert_eq!(inputs.len(), 4);

        let scans: Vec<u16> = inputs.iter().map(|input| read(input).0).collect();
        assert_eq!(scans, vec![0x1C, 0x1C, 0x0F, 0x0F]);
        assert!(read(&inputs[0]).1.contains(KEYEVENTF_SCANCODE));
        assert!(read(&inputs[1]).1.contains(KEYEVENTF_KEYUP));
    }

    #[test]
    fn control_characters_are_dropped() {
        let mut inputs = Vec::new();
        push_text_char(&mut inputs, '\u{7}');
        assert!(inputs.is_empty());
    }

    #[test]
    fn horizontal_scroll_accumulates_to_whole_notches() {
        let mut injector = Injector::default();
        let mut notches = 0;
        for _ in 0..4 {
            notches += injector.quantize_hwheel(0.25);
        }
        assert_eq!(notches, 1);
        assert!(injector.hwheel_residual.abs() < 1e-6);
    }

    #[test]
    fn zoom_mode_selects_touch_only_when_appropriate() {
        assert!(ZoomInjector::should_use_touch(ZoomMode::Touch, Some("code.exe")));
        assert!(!ZoomInjector::should_use_touch(ZoomMode::CtrlWheel, Some("photos.exe")));
        assert!(ZoomInjector::should_use_touch(ZoomMode::Auto, Some("microsoft.photos.exe")));
        assert!(!ZoomInjector::should_use_touch(ZoomMode::Auto, Some("code.exe")));
        assert!(!ZoomInjector::should_use_touch(ZoomMode::Auto, None));
    }

    #[test]
    fn zoom_wheel_quantizer_retains_sub_notch_fractions() {
        let mut residual = 0.0f32;
        assert_eq!(ZoomInjector::quantize_zoom_wheel(&mut residual, 0.25), 30);
        assert_eq!(ZoomInjector::quantize_zoom_wheel(&mut residual, 0.005), 0);
        assert_eq!(ZoomInjector::quantize_zoom_wheel(&mut residual, 0.005), 1);
        assert_eq!(ZoomInjector::quantize_zoom_wheel(&mut residual, f32::NAN), 0);
    }
}
