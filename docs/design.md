# Design

The app must feel premium, minimal and professional. This file is the contract; `PLAN.md` §4
explains the intent, this is the checklist.

## Tokens

Code: `android/app/src/main/java/dev/anox/remote/ui/theme/Tokens.kt`.
The host's egui pane reuses the same hex values so phone and PC read as one product.

| Token | Value |
|---|---|
| `Base` / `Raised` / `Overlay` | `#0A0B0D` / `#121418` / `#1A1D23` |
| `Hairline` | `#23262C` |
| `TextPrimary` / `TextSecondary` / `TextTertiary` | `#F2F4F7` / `#9BA3AF` / `#6B7280` |
| `Accent` / `AccentPressed` | `#7A5AF8` / `#6A48F0` |
| `Success` / `Danger` | `#34D399` / `#F87171` |
| Radii | 12 / 16 / 24 dp |
| Spacing | 4 dp grid — 4, 8, 12, 16, 24, 32 |
| Type | Sans — 11 / 13 / 15 / 17 / 22 / 28 sp, tabular numerals for readouts |
| Icons | 1.5 dp stroke, rounded caps, never filled |
| Elevation | exactly one: `Overlay` + 1 dp hairline. No blur shadows. |

## Motion

| Interaction | Spec |
|---|---|
| Surface enter / exit | spring, stiffness 400, damping 0.85 |
| State change (toggle, row) | 140 ms `easeOutQuint` |
| Page / modal push | 220 ms `easeOutQuint`, shared element for the touched control |
| Gesture threshold cross | haptic detent, no visual flash |
| Touchpad fling | 0.28 s exponential decay, stops at 110 px/s or 1.1 s |
| Contact echo after lift | 800 ms fade |
| Press / keycap | 60 ms scale to 0.96 |
| Scroll | native `FlingBehavior`; no custom deceleration |

## Haptics

| Event | Feedback |
|---|---|
| Finger contact | faint tick |
| Tap-click | crisp click |
| Two-finger tap / Long-press | heavier pulse (`secondaryClick`) |
| Pinch zoom threshold / step | confirm pulse on engage, light detent every 0.5 notch (min 55 ms) |
| Scroll notch | light detent, at most one per 55 ms |
| Scroll fling | same detents, never a second tick for the same notch |
| 3-finger gesture threshold | detent, once, when the swipe crosses 56 dp |
| 3-finger tap (Search) / 4-finger tap (Action Center) | one confirm pulse |
| Cursor hits a screen edge | double tick |
| Key press | tick, ramped while repeating |

## Surface standards

| Surface | Look | Feel |
|---|---|---|
| Touchpad | Chrome-free, 1 dp contact ring that fades 800 ms after lift, subtle top-right `BUTTONS` and `GESTURES` entries that fade during contact, optional unified hairline mouse bar (`‹` / `L` / middle / scroll-lock / `R` / `›`) | Net per-frame deltas (never replays history), 1:1 finger-to-delta, travel never clicks, palm/edge rejection on side edges and bottom corners, stationary long-press with adjustable delay + detent, two-finger scroll/pinch disambiguation, scroll-lock for one-handed scrolling, configurable gesture map |
| Keyboard / IME | 12 dp pill keycaps, 1 dp hairline, no shadow, 44–48 dp keys, segmented mod row, 4-way arrow cluster. Text uses the system IME in a 52 dp inline strip, so Chinese/emoji/autocorrect are the user's own keyboard; the mounted command keys sit above it | 60 ms press, ramped repeat, no stuck keys (the whole chord is one TCP frame, with a ~30 ms modifier hold on the host), composer text is sent only when the IME commits; a sticky modifier turns the next Gboard character into a scancode chord instead of text |
| Text send / clipboard | Inline expanding field, never a modal; host clips are a 1 dp-separated scrollback, not cards; SETTINGS is a hairline panel with two switches, no stock sheet | Spring grow, send morphs to `PASTED` for 1.2 s then back, single tick on success; PC → PHONE and PHONE → PC are both opt-in and off by default, secrets are withheld at the host, and a copy that came from the PC is never echoed back |
| Layout deck | 12 dp cards in a 3-column grid, one accent for the active cell, 1 dp hairline, one title and one subtitle line; a PC app readout sits under the title, and AUTO-SWITCH BY APP opts out of foreground-driven swaps | 60 ms press to 0.96 with a click tick; ack morphs to `SENT` for 1.1 s then back; page chips crossfade with the rest of the shell |
| Media | A fifth dock tab beside KEYS, seven 96 dp keys, one accent glyph and one label, no transport chrome | 60 ms press with a click tick; the ack morphs to `SENT`; stateless virtual-key presses, so no progress bar or fake playback state |
| Layout editor | Inline sheet with hairline fields, 48 dp controls, one accent for the active step; no stock switch or ripple | Snap haptic on reorder, no overshoot; drag ghost and shared-element transition remain for the polish pass |
| Pairing / QR | One screen, one action, corner-bracket viewfinder, no scanner chrome | Brackets converge with a spring, tick + auto-dismiss, one 120 ms shake on failure |
| Device list | 56 dp rows, 6 dp status dot, one metadata line | Staggered 40 ms fade-in, hairline progress line instead of a spinner |
| Monitor map | Scaled rectangles, hairline borders, active monitor on `Overlay` | Tap to jump, haptic at boundaries |
| Media / volume | 3 dp track, single accent fill, tabular numerals | Thumb 1.15× on grab, springs back; tick every 5% |
| Settings | Grouped rows, 1 dp dividers, no card-in-card | 220 ms push, 140 ms toggles, one-thumb reach |
| Host tray (egui) | Same tokens, 4 dp grid, one ~360 px pane, no wizard | 120 ms hover fades, nothing over 200 ms |

## Definition of done for any surface

1. Tokens only — no hardcoded color, radius, or font size at the call site.
2. One written motion spec per interaction (this file).
3. A haptics decision — including a reasoned "none here".
4. A 10 s `gfxinfo` trace with no frame over 8 ms.
5. Dark, light, large font, landscape, reduced motion all checked.
6. No stock framework component left visible.

## Banned

Neon or gamer gradients · default Material purple · any spinner over 400 ms · confirmation
dialogs for reversible actions · full-screen "what's new" screens · layout shift after first
frame.
