//! Dual-mode PC Gamepad engine:
//! 1. Native virtual Xbox 360 controller via ViGEmBus (`vigem-client`) when the driver is installed.
//! 2. Zero-driver hardware-scancode + smooth mouse-camera fallback (`WasdMouse` / `Arrows`)
//!    so the controller works immediately in games even without ViGEmBus.

use std::collections::HashSet;
use std::mem::size_of;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use vigem_client::{Client as VigemClient, TargetId, XButtons, XGamepad, Xbox360Wired};
use windows::Win32::UI::Input::KeyboardAndMouse::{
    INPUT, INPUT_0, INPUT_KEYBOARD, INPUT_MOUSE, KEYBD_EVENT_FLAGS, KEYBDINPUT,
    KEYEVENTF_EXTENDEDKEY, KEYEVENTF_KEYUP, KEYEVENTF_SCANCODE, MOUSE_EVENT_FLAGS,
    MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP, MOUSEEVENTF_MOVE, MOUSEEVENTF_RIGHTDOWN,
    MOUSEEVENTF_RIGHTUP, MOUSEINPUT, SendInput, VIRTUAL_KEY,
};

pub const BTN_A: u16 = 1 << 0;
pub const BTN_B: u16 = 1 << 1;
pub const BTN_X: u16 = 1 << 2;
pub const BTN_Y: u16 = 1 << 3;
pub const BTN_LB: u16 = 1 << 4;
pub const BTN_RB: u16 = 1 << 5;
pub const BTN_BACK: u16 = 1 << 6;
pub const BTN_START: u16 = 1 << 7;
pub const BTN_L3: u16 = 1 << 8;
pub const BTN_R3: u16 = 1 << 9;
pub const BTN_DPAD_UP: u16 = 1 << 10;
pub const BTN_DPAD_DOWN: u16 = 1 << 11;
pub const BTN_DPAD_LEFT: u16 = 1 << 12;
pub const BTN_DPAD_RIGHT: u16 = 1 << 13;
pub const BTN_GUIDE: u16 = 1 << 14;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GamepadProfile {
    Auto,
    XInput,
    WasdMouse,
    Arrows,
}

#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct PadInput {
    pub profile: Option<GamepadProfile>,
    pub buttons: u16,
    pub lx: f32,
    pub ly: f32,
    pub rx: f32,
    pub ry: f32,
    pub lt: f32,
    pub rt: f32,
}

/// Checks if the ViGEmBus kernel driver is installed and accepting connections.
/// Result is cached briefly so repeated status polls are cheap.
pub fn is_vigem_available() -> bool {
    static CACHE: OnceLock<Mutex<(Instant, bool)>> = OnceLock::new();
    let lock = CACHE.get_or_init(|| {
        let ok = VigemClient::connect().is_ok();
        Mutex::new((Instant::now(), ok))
    });
    if let Ok(mut guard) = lock.lock() {
        if guard.0.elapsed() >= Duration::from_secs(10) {
            guard.1 = VigemClient::connect().is_ok();
            guard.0 = Instant::now();
        }
        return guard.1;
    }
    false
}

pub struct GamepadEngine {
    vigem: Option<Xbox360Wired<VigemClient>>,
    vigem_retry_at: Option<Instant>,
    held_keys: HashSet<(u16, bool)>,
    held_left_mouse: bool,
    held_right_mouse: bool,
    rx: f32,
    ry: f32,
    camera_active: bool,
    rem_x: f32,
    rem_y: f32,
}

impl Default for GamepadEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl GamepadEngine {
    pub fn new() -> Self {
        Self {
            vigem: None,
            vigem_retry_at: None,
            held_keys: HashSet::new(),
            held_left_mouse: false,
            held_right_mouse: false,
            rx: 0.0,
            ry: 0.0,
            camera_active: false,
            rem_x: 0.0,
            rem_y: 0.0,
        }
    }

    pub fn uses_mouse_camera(&self) -> bool {
        self.camera_active
    }

    pub fn apply(&mut self, input: PadInput) {
        let profile = input.profile.unwrap_or(GamepadProfile::Auto);
        let try_xinput = match profile {
            GamepadProfile::XInput => true,
            GamepadProfile::Auto => self.ensure_vigem(),
            GamepadProfile::WasdMouse | GamepadProfile::Arrows => false,
        };

        if try_xinput && self.ensure_vigem() {
            let report = to_xgamepad(input);
            let update_ok = self
                .vigem
                .as_mut()
                .is_some_and(|target| target.update(&report).is_ok());
            if update_ok {
                self.release_keyboard_mouse();
                self.camera_active = false;
                self.rx = 0.0;
                self.ry = 0.0;
                return;
            }
            // Drop dead controller so Auto can recover onto fallback immediately
            self.vigem = None;
            self.vigem_retry_at = Some(Instant::now() + Duration::from_secs(5));
            if profile == GamepadProfile::XInput {
                return;
            }
        }

        // Release ViGEm state if switching from XInput to key/mouse mode
        if let Some(target) = self.vigem.as_mut() {
            let _ = target.update(&XGamepad::default());
        }

        let is_arrows = profile == GamepadProfile::Arrows;
        let target_keys = compute_key_set(input, is_arrows);
        self.sync_keys(&target_keys);

        if is_arrows {
            self.camera_active = false;
            self.rx = 0.0;
            self.ry = 0.0;
            self.sync_mouse_buttons(false, false);
        } else {
            let want_lmb = input.rt > 0.35;
            let want_rmb = input.lt > 0.35;
            self.sync_mouse_buttons(want_lmb, want_rmb);
            self.rx = apply_deadzone(input.rx, 0.12);
            self.ry = apply_deadzone(input.ry, 0.12);
            self.camera_active = self.rx.abs() > 0.0 || self.ry.abs() > 0.0;
        }
    }

    /// Emits smooth right-stick camera look deltas at ~60 Hz when in `WasdMouse` mode.
    pub fn tick_camera(&mut self) {
        if !self.camera_active {
            self.rem_x = 0.0;
            self.rem_y = 0.0;
            return;
        }
        // Smooth quadratic response curve up to ~22 px per 16 ms tick
        let speed = 22.0_f32;
        let dx = self.rx.signum() * self.rx.abs().powf(1.55) * speed + self.rem_x;
        let dy = -self.ry.signum() * self.ry.abs().powf(1.55) * speed + self.rem_y;
        let ix = dx.trunc() as i32;
        let iy = dy.trunc() as i32;
        self.rem_x = dx - ix as f32;
        self.rem_y = dy - iy as f32;
        if ix != 0 || iy != 0 {
            let inp = [INPUT {
                r#type: INPUT_MOUSE,
                Anonymous: INPUT_0 {
                    mi: MOUSEINPUT {
                        dx: ix,
                        dy: iy,
                        mouseData: 0,
                        dwFlags: MOUSEEVENTF_MOVE,
                        time: 0,
                        dwExtraInfo: 0,
                    },
                },
            }];
            unsafe {
                SendInput(&inp, size_of::<INPUT>() as i32);
            }
        }
    }

    pub fn release_all(&mut self) {
        self.release_keyboard_mouse();
        self.camera_active = false;
        self.rx = 0.0;
        self.ry = 0.0;
        self.rem_x = 0.0;
        self.rem_y = 0.0;
        if let Some(target) = self.vigem.as_mut() {
            let _ = target.update(&XGamepad::default());
        }
    }

    fn ensure_vigem(&mut self) -> bool {
        if self.vigem.is_some() {
            return true;
        }
        if let Some(until) = self.vigem_retry_at
            && Instant::now() < until
        {
            return false;
        }
        let Ok(client) = VigemClient::connect() else {
            self.vigem_retry_at = Some(Instant::now() + Duration::from_secs(5));
            return false;
        };
        let mut target = Xbox360Wired::new(client, TargetId::XBOX360_WIRED);
        if target.plugin().is_err() || target.wait_ready().is_err() {
            self.vigem_retry_at = Some(Instant::now() + Duration::from_secs(5));
            return false;
        }
        self.vigem_retry_at = None;
        self.vigem = Some(target);
        true
    }

    fn sync_keys(&mut self, target: &HashSet<(u16, bool)>) {
        let mut batch: Vec<INPUT> = Vec::new();
        let to_release: Vec<(u16, bool)> = self
            .held_keys
            .iter()
            .copied()
            .filter(|k| !target.contains(k))
            .collect();
        for (sc, ext) in to_release {
            self.held_keys.remove(&(sc, ext));
            batch.push(scancode_input(sc, ext, false));
        }
        for &(sc, ext) in target {
            if self.held_keys.insert((sc, ext)) {
                batch.push(scancode_input(sc, ext, true));
            }
        }
        if !batch.is_empty() {
            unsafe {
                SendInput(&batch, size_of::<INPUT>() as i32);
            }
        }
    }

    fn sync_mouse_buttons(&mut self, want_left: bool, want_right: bool) {
        let mut batch: Vec<INPUT> = Vec::with_capacity(2);
        if want_left != self.held_left_mouse {
            self.held_left_mouse = want_left;
            batch.push(mouse_flag_input(if want_left {
                MOUSEEVENTF_LEFTDOWN
            } else {
                MOUSEEVENTF_LEFTUP
            }));
        }
        if want_right != self.held_right_mouse {
            self.held_right_mouse = want_right;
            batch.push(mouse_flag_input(if want_right {
                MOUSEEVENTF_RIGHTDOWN
            } else {
                MOUSEEVENTF_RIGHTUP
            }));
        }
        if !batch.is_empty() {
            unsafe {
                SendInput(&batch, size_of::<INPUT>() as i32);
            }
        }
    }

    fn release_keyboard_mouse(&mut self) {
        if !self.held_keys.is_empty() {
            let batch: Vec<INPUT> = self
                .held_keys
                .drain()
                .map(|(sc, ext)| scancode_input(sc, ext, false))
                .collect();
            unsafe {
                SendInput(&batch, size_of::<INPUT>() as i32);
            }
        }
        self.sync_mouse_buttons(false, false);
    }
}

impl Drop for GamepadEngine {
    fn drop(&mut self) {
        self.release_all();
    }
}

fn scancode_input(scancode: u16, extended: bool, pressed: bool) -> INPUT {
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
                wVk: VIRTUAL_KEY(0),
                wScan: scancode,
                dwFlags: KEYBD_EVENT_FLAGS(flags.0),
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn mouse_flag_input(flags: MOUSE_EVENT_FLAGS) -> INPUT {
    INPUT {
        r#type: INPUT_MOUSE,
        Anonymous: INPUT_0 {
            mi: MOUSEINPUT {
                dx: 0,
                dy: 0,
                mouseData: 0,
                dwFlags: flags,
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn apply_deadzone(v: f32, deadzone: f32) -> f32 {
    if !v.is_finite() {
        return 0.0;
    }
    let clamped = v.clamp(-1.0, 1.0);
    if clamped.abs() <= deadzone {
        0.0
    } else {
        (clamped.abs() - deadzone) / (1.0 - deadzone) * clamped.signum()
    }
}

fn axis_to_i16(v: f32) -> i16 {
    if !v.is_finite() {
        return 0;
    }
    let c = v.clamp(-1.0, 1.0);
    if c >= 0.0 {
        (c * 32767.0).round() as i16
    } else {
        (c * 32768.0).round() as i16
    }
}

fn trigger_to_u8(v: f32) -> u8 {
    if !v.is_finite() {
        return 0;
    }
    (v.clamp(0.0, 1.0) * 255.0).round() as u8
}

pub fn to_xgamepad(input: PadInput) -> XGamepad {
    let b = input.buttons;
    let mut raw: u16 = 0;
    if b & BTN_A != 0 {
        raw |= XButtons::A;
    }
    if b & BTN_B != 0 {
        raw |= XButtons::B;
    }
    if b & BTN_X != 0 {
        raw |= XButtons::X;
    }
    if b & BTN_Y != 0 {
        raw |= XButtons::Y;
    }
    if b & BTN_LB != 0 {
        raw |= XButtons::LB;
    }
    if b & BTN_RB != 0 {
        raw |= XButtons::RB;
    }
    if b & BTN_BACK != 0 {
        raw |= XButtons::BACK;
    }
    if b & BTN_START != 0 {
        raw |= XButtons::START;
    }
    if b & BTN_L3 != 0 {
        raw |= XButtons::LTHUMB;
    }
    if b & BTN_R3 != 0 {
        raw |= XButtons::RTHUMB;
    }
    if b & BTN_DPAD_UP != 0 {
        raw |= XButtons::UP;
    }
    if b & BTN_DPAD_DOWN != 0 {
        raw |= XButtons::DOWN;
    }
    if b & BTN_DPAD_LEFT != 0 {
        raw |= XButtons::LEFT;
    }
    if b & BTN_DPAD_RIGHT != 0 {
        raw |= XButtons::RIGHT;
    }
    if b & BTN_GUIDE != 0 {
        raw |= XButtons::GUIDE;
    }
    XGamepad {
        buttons: XButtons(raw),
        left_trigger: trigger_to_u8(input.lt),
        right_trigger: trigger_to_u8(input.rt),
        thumb_lx: axis_to_i16(input.lx),
        thumb_ly: axis_to_i16(input.ly),
        thumb_rx: axis_to_i16(input.rx),
        thumb_ry: axis_to_i16(input.ry),
    }
}

pub fn compute_key_set(input: PadInput, arrows_mode: bool) -> HashSet<(u16, bool)> {
    let mut keys = HashSet::new();
    let b = input.buttons;
    let stick_thresh = 0.28_f32;

    if arrows_mode {
        if input.ly > stick_thresh || (b & BTN_DPAD_UP != 0) {
            keys.insert((0x48, true)); // Up
        }
        if input.ly < -stick_thresh || (b & BTN_DPAD_DOWN != 0) {
            keys.insert((0x50, true)); // Down
        }
        if input.lx < -stick_thresh || (b & BTN_DPAD_LEFT != 0) {
            keys.insert((0x4B, true)); // Left
        }
        if input.lx > stick_thresh || (b & BTN_DPAD_RIGHT != 0) {
            keys.insert((0x4D, true)); // Right
        }
        if b & BTN_A != 0 {
            keys.insert((0x39, false)); // Space
        }
        if b & BTN_B != 0 {
            keys.insert((0x2C, false)); // Z
        }
        if b & BTN_X != 0 {
            keys.insert((0x2D, false)); // X
        }
        if b & BTN_Y != 0 {
            keys.insert((0x2E, false)); // C
        }
        if (b & BTN_LB != 0) || (b & BTN_L3 != 0) {
            keys.insert((0x2A, false)); // Left Shift
        }
        if b & BTN_RB != 0 {
            keys.insert((0x12, false)); // E
        }
        if input.lt > 0.35 {
            keys.insert((0x10, false)); // Q
        }
        if input.rt > 0.35 {
            keys.insert((0x1C, false)); // Enter
        }
        if b & BTN_BACK != 0 {
            keys.insert((0x0E, false)); // Backspace
        }
        if b & BTN_START != 0 {
            keys.insert((0x01, false)); // Esc
        }
        if b & BTN_GUIDE != 0 {
            keys.insert((0x5B, true)); // Left Win
        }
    } else {
        // WasdMouse mode
        if input.ly > stick_thresh {
            keys.insert((0x11, false)); // W
        }
        if input.ly < -stick_thresh {
            keys.insert((0x1F, false)); // S
        }
        if input.lx < -stick_thresh {
            keys.insert((0x1E, false)); // A
        }
        if input.lx > stick_thresh {
            keys.insert((0x20, false)); // D
        }
        if b & BTN_A != 0 {
            keys.insert((0x39, false)); // Space (Jump)
        }
        if b & BTN_B != 0 {
            keys.insert((0x1D, false)); // Left Ctrl (Crouch)
        }
        if b & BTN_X != 0 {
            keys.insert((0x13, false)); // R (Reload)
        }
        if b & BTN_Y != 0 {
            keys.insert((0x21, false)); // F (Interact)
        }
        if b & BTN_LB != 0 {
            keys.insert((0x10, false)); // Q
        }
        if b & BTN_RB != 0 {
            keys.insert((0x12, false)); // E
        }
        if b & BTN_L3 != 0 {
            keys.insert((0x2A, false)); // Left Shift (Sprint)
        }
        if b & BTN_R3 != 0 {
            keys.insert((0x2F, false)); // V (Melee)
        }
        if b & BTN_BACK != 0 {
            keys.insert((0x0F, false)); // Tab
        }
        if b & BTN_START != 0 {
            keys.insert((0x01, false)); // Esc
        }
        if b & BTN_GUIDE != 0 {
            keys.insert((0x5B, true)); // Left Win
        }
        if b & BTN_DPAD_UP != 0 {
            keys.insert((0x02, false)); // 1
        }
        if b & BTN_DPAD_RIGHT != 0 {
            keys.insert((0x03, false)); // 2
        }
        if b & BTN_DPAD_DOWN != 0 {
            keys.insert((0x04, false)); // 3
        }
        if b & BTN_DPAD_LEFT != 0 {
            keys.insert((0x05, false)); // 4
        }
    }
    keys
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn xgamepad_conversion_maps_buttons_and_axes() {
        let xg = to_xgamepad(PadInput {
            profile: Some(GamepadProfile::XInput),
            buttons: BTN_A | BTN_RB | BTN_DPAD_UP,
            lx: 1.0,
            ly: -1.0,
            rx: 0.0,
            ry: 0.5,
            lt: 0.0,
            rt: 1.0,
        });
        assert_eq!(xg.buttons, XButtons(XButtons::A | XButtons::RB | XButtons::UP));
        assert_eq!(xg.thumb_lx, i16::MAX);
        assert_eq!(xg.thumb_ly, i16::MIN);
        assert_eq!(xg.right_trigger, 255);
        assert_eq!(xg.left_trigger, 0);
    }

    #[test]
    fn wasd_and_arrows_mappings_handle_deadzone_and_buttons() {
        let keys = compute_key_set(
            PadInput {
                profile: None,
                buttons: BTN_A | BTN_START,
                lx: 0.15, // inside 0.28 deadzone
                ly: 0.80, // W
                ..Default::default()
            },
            false,
        );
        assert!(keys.contains(&(0x11, false))); // W
        assert!(keys.contains(&(0x39, false))); // Space
        assert!(keys.contains(&(0x01, false))); // Esc
        assert!(!keys.contains(&(0x20, false))); // D not triggered inside deadzone

        let arrows = compute_key_set(
            PadInput {
                profile: Some(GamepadProfile::Arrows),
                buttons: BTN_DPAD_LEFT | BTN_B,
                ..Default::default()
            },
            true,
        );
        assert!(arrows.contains(&(0x4B, true))); // Left arrow
        assert!(arrows.contains(&(0x2C, false))); // Z
    }
}
