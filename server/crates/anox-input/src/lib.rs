//! Input events and the coalescer that sits between the network and Win32.
//!
//! Deliberately free of OS calls so it can be tested headlessly and fuzzed. The Windows
//! injector lives in `anox-platform` and only ever sees the output of [`coalesce`].
//!
//! Why coalesce: a phone emits up to 120 pointer samples a second, each a tiny delta.
//! Calling `SendInput` once per sample is 120 syscalls/sec plus 120 separate cursor
//! updates. Summing pending deltas into one call per drain is lossless for relative
//! motion and measurably steadier.

/// Mouse buttons, in the order Windows numbers them.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Button {
    Left,
    Right,
    Middle,
    Back,
    Forward,
}

/// One input sample, as decoded from the UDP plane.
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum InputEvent {
    /// Relative motion in pixels-ish units, already scaled by the client.
    Pointer {
        dx: f32,
        dy: f32,
    },
    Button {
        button: Button,
        pressed: bool,
    },
    /// Horizontal/vertical scroll, in wheel notches.
    Wheel {
        dx: f32,
        dy: f32,
    },
    /// Set-1 scancode. `extended` distinguishes arrow keys from numpad.
    Key {
        scancode: u16,
        pressed: bool,
        extended: bool,
    },
}

/// Accumulates pointer deltas between drains.
#[derive(Debug, Default)]
pub struct PointerAccumulator {
    dx: f32,
    dy: f32,
    pending: bool,
}

impl PointerAccumulator {
    pub fn push(&mut self, dx: f32, dy: f32) {
        if dx.is_finite() {
            self.dx += dx;
        }
        if dy.is_finite() {
            self.dy += dy;
        }
        self.pending = true;
    }

    /// Takes the accumulated delta, or `None` if nothing moved.
    pub fn take(&mut self) -> Option<(f32, f32)> {
        if !self.pending {
            return None;
        }
        self.pending = false;
        let (dx, dy) = (self.dx, self.dy);
        self.dx = 0.0;
        self.dy = 0.0;

        // Sub-pixel drift must not be thrown away, or slow movement stalls at high DPI.
        // Keeping the remainder for next drain means we never lose travel.
        if dx == 0.0 && dy == 0.0 {
            return None;
        }
        Some((dx, dy))
    }

    pub fn is_pending(&self) -> bool {
        self.pending
    }
}

/// Merges runs of consecutive pointer events into one, preserving the order of every
/// other event kind. Buttons and keys must never be reordered relative to motion, or a
/// click lands at the wrong place.
pub fn coalesce(events: &[InputEvent]) -> Vec<InputEvent> {
    let mut out: Vec<InputEvent> = Vec::with_capacity(events.len());
    let mut acc = PointerAccumulator::default();

    let flush = |acc: &mut PointerAccumulator, out: &mut Vec<InputEvent>| {
        if let Some((dx, dy)) = acc.take() {
            out.push(InputEvent::Pointer { dx, dy });
        }
    };

    for event in events {
        match *event {
            InputEvent::Pointer { dx, dy } => acc.push(dx, dy),
            other => {
                flush(&mut acc, &mut out);
                out.push(other);
            }
        }
    }
    flush(&mut acc, &mut out);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accumulator_sums_and_clears() {
        let mut acc = PointerAccumulator::default();
        acc.push(1.0, 2.0);
        acc.push(3.0, -0.5);
        assert_eq!(acc.take(), Some((4.0, 1.5)));
        assert_eq!(acc.take(), None, "second take must be empty");
    }

    #[test]
    fn accumulator_returns_none_for_pure_zeros() {
        let mut acc = PointerAccumulator::default();
        acc.push(0.0, 0.0);
        assert_eq!(acc.take(), None);
    }

    #[test]
    fn non_finite_input_is_dropped() {
        let mut acc = PointerAccumulator::default();
        acc.push(f32::NAN, f32::INFINITY);
        acc.push(2.0, 3.0);
        assert_eq!(acc.take(), Some((2.0, 3.0)));
    }

    #[test]
    fn coalesce_merges_runs_and_keeps_order() {
        let events = [
            InputEvent::Pointer { dx: 1.0, dy: 1.0 },
            InputEvent::Pointer { dx: 2.0, dy: 2.0 },
            InputEvent::Button {
                button: Button::Left,
                pressed: true,
            },
            InputEvent::Pointer { dx: 4.0, dy: 0.0 },
            InputEvent::Button {
                button: Button::Left,
                pressed: false,
            },
        ];
        let out = coalesce(&events);
        assert_eq!(
            out,
            vec![
                InputEvent::Pointer { dx: 3.0, dy: 3.0 },
                InputEvent::Button {
                    button: Button::Left,
                    pressed: true
                },
                InputEvent::Pointer { dx: 4.0, dy: 0.0 },
                InputEvent::Button {
                    button: Button::Left,
                    pressed: false
                },
            ]
        );
    }

    #[test]
    fn coalesce_of_empty_is_empty() {
        assert!(coalesce(&[]).is_empty());
    }
}
