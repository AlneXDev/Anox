# Anox — Build Plan

A phone-as-input-device app for Windows. Android client, Rust host.
Goal: beat Unified Remote and Remote Mouse on the two things they're both bad at —
**input latency** and **not being a dumb grid of buttons**.

Codename: `anox` · namespace `dev.anox.remote` · LAN-first, zero cloud.

---

## 1. Why this wins

| What they do | Where they lose | What we do |
|---|---|---|
| Cloud relay / account login | Round-trip through a server, breaks offline, adds 40–120 ms | Direct LAN UDP, no account, no relay. Optional WAN via your existing Tailscale. |
| Emulated "mouse move" events | Choppy, no OS-level gestures | **OS-level gesture chords + kinetic scroll** — atomic scancode chords reach the same Task View, desktop, and Search actions without a kernel driver. |
| Fixed button grids | Every app needs a shipped layout | Layout JSON + in-app drag/drop editor + per-app auto-switch. |
| Fake keypress keyboards | Can't type in IME apps, breaks in games, no clipboard | Phone's system IME with commit-only diffing + scancode injection + free two-way clipboard. |
| One monitor | Can't reach the left screen | Monitor map, cursor jump, virtual desktop switching. |

Non-goals for v1: internet relay, screen mirroring, iOS, account system, telemetry of any kind.

### 1b. Feature Comparison vs. Existing Remote Apps

This checklist compares capabilities against common PC remote apps: where existing tools lock
features behind paywalls or cloud relays, Anox delivers them free and locally over LAN/Bluetooth.

| Remote Mouse feature | Anox status | Decision |
|---|---|---|
| Wi-Fi auto-discovery (UDP :2008 / TCP :1978) | mDNS `_anox._udp` planned | Keep mDNS (no broadcast storm, carries SPKI pin); add manual IP fallback in the pair sheet. |
| Manual connect by IP | missing | **Add** to pairing (Phase 1). |
| QR connect | planned QR pairing | Keep — ours also pins the host key. |
| BLE connect | not planned | **Add as a fallback, better:** BLE carries the same ECDH + SPKI pin as Wi-Fi, so it is secure when Wi-Fi is unavailable instead of a separate weaker path. |
| Connection history / last server | last host remembered | **Better:** short device list with last-connected marker, measured latency and one-tap reconnect — not just the last IP. |
| Auto-reconnect to last computer | foreground service keeps a live session; no reconnect yet | **Better:** exponential backoff that resumes the same sealed session, not just a TCP retry. |
| Remember code/password | none | **Better:** opt-in per-device trust badge in encrypted prefs; no reusable password and no account. |
| Desktop-helper download by email | none | **Better:** in-app download with SHA-256 verification and a copyable checksum — no email, no account. |
| Trackpad move / tap / two-finger tap / drag / scroll | all present, plus kinetic fling and OS-level three/four-finger chords | Keep ours. |
| Long-press = right click | two-finger tap = right click | **Better:** add long-press with an adjustable threshold and a haptic detent, while two-finger tap stays the no-travel gesture. |
| Pinch zoom | missing | **Better:** semantic pinch zoom with a Ctrl+wheel fallback, so it works in apps that ignore touch zoom. |
| Three-finger drag | three-finger swipe → Task View/desktops | Keep ours — matches Windows Precision Touchpad destinations. |
| Dedicated mouse button bar (left/right/middle/wheel lock) | left/right only | **Better:** middle click, X1/X2, wheel lock and per-button haptics — Remote Mouse's bar has none of the last three. |
| System-IME keyboard text | present, commit-only diffing | Keep ours. |
| Keyboard buffer (type then send) | inline compose strip sends on commit | **Better:** an explicit multi-line buffer with undo of *unsent* edits and send-now, so a wrong autocorrect never reaches the PC. |
| Show Input Feedback | haptic-only | **Better:** user chooses haptic, visual echo, or both; haptics stay the default. |
| Send Modifiers on Tap | sticky one-shot modifiers, including typed letters | Already better — no change. |
| Dock/App Remote: launch, switch, close apps, fullscreen; running dot; long-press options | `launch` action exists; no app list | **Better:** local app list with running marker, long-press menu, per-app volume and foreground-aware ordering — all on LAN, no Wi-Fi-only entitlement. |
| Power: sleep / restart / shutdown / log off | sleep/lock/shutdown planned | **Better:** add restart and log off, with per-action confirmation and a Wi-Fi-only guard for destructive actions. |
| Gyro mouse, swing control | missing | **Better:** calibrated deadzone, sensitivity curve and pause-on-idle — motion control that does not drift the cursor. |
| One-Hand Slider, left-handed mode | missing | **Better:** one-hand slider plus left-handed dock that moves primary controls to the reachable thumb. |
| Customizable panel order / hide panels | fixed dock | **Better:** reorder/hide *and* foreground-aware auto-order, so the right surface is already where the thumb is. |
| Media Remote (PRO) | MEDIA tab beside KEYS, free | **Better:** adapt to the foreground player and show real media-session state instead of only firing keys; hardware volume buttons become shortcuts. |
| Browser/Web Remote (PRO) | missing | **Better:** free web panel with back/forward, refresh, home, new tab/window, close tab, zoom ±, fullscreen and local bookmarks; optional device-to-device sync over Tailscale instead of their cloud account. |
| Shortcuts bar / Ctrl keys (PRO) | modifier row + chords, free | Already covered — no change. |
| Numeric & function keys (PRO) | F1–F12; no numpad | **Better:** layout-aware numeric pad that follows the PC keyboard layout, not a fixed scan-code guess. |
| Cross-device clipboard, text + images (PRO) | text both directions, free | **Better:** images plus a retention TTL and host-side withholding of marked secrets — Remote Mouse keeps copies indefinitely. |
| No ads (PRO) | no ads, no paywall | Already true — no change. |
| Touchpad speed/natural scroll/acceleration/precision settings | sensitivity only | **Better:** per-app sensitivity profiles chosen from the foreground app, on top of the global sliders. |
| Input feedback / keyboard buffer toggles | haptics; no switches | **Better:** per-surface feedback switches, so a fast typist can silence keys without losing gesture ticks. |
| Click sound, auto-reconnect, disable screen sleep, lock rotation | screen-off session exists; no toggles | **Better:** all four switches plus a low-battery guard that disables haptics before the phone dies. |
| Theme light/dark/system, wallpaper, language | dark-first tokens | **Better:** theme choice and localization built on the same tokens — light mode cannot drift into a second design language. |
| Account, cloud sync of settings/bookmarks | explicitly excluded | Skip by design: local settings and bookmarks, optional Tailscale device sync. No account to breach. |
| Intro, guide, FAQ, share, rate, feedback, what's new, update prompt | none | **Better:** skippable, on-demand help rather than an onboarding carousel; update prompt verifies the local installer checksum. |

Anox keeps the advantages Remote Mouse does not have: no paywall, no account, no cloud,
one atomic frame per shortcut, scancode + Unicode injection, real OS gesture destinations,
portable layout JSON, and foreground-driven decks.

---

## 2. Architecture

```
┌────────────────────┐                        ┌──────────────────────────────┐
│  Android (Kotlin)   │                        │  Windows host (Rust)         │
│                     │                        │                              │
│  TouchpadSurface ───┼── UDP :47633 (AEAD) ──▶│  input plane (plain threads) │
│  (raw historical    │   fire-and-forget     │   recv loop ─▶ coalescer ─▶  │
│   MotionEvents)     │                        │   Injector (TIME_CRITICAL)   │
│                     │                        │                              │
│  AnoxImeService ───┼── TCP :47632 (TLS1.3)─▶│  control plane (tokio)       │
│  LayoutEngine   ────┤   ordered, reliable   │   ├─ clipboard, keys, macros │
│  Settings/Editor ───┤                       │   ├─ foreground app watcher  │
│                     │◀── events/pushes ─────│   └─ monitors, power, audio  │
│  NsdManager ────────┼── mDNS _anox._udp ───▶│  mdns-sd                     │
└────────────────────┘                        └──────────────────────────────┘
```

**Three channels, on purpose:**

1. **Control (TCP + TLS 1.3, length-prefixed JSON frames)** — pairing, auth, capability
   negotiation, keyboard/text events, clipboard, macro results, server→client pushes
   (foreground app changed, monitor list, latency probe). Ordered and reliable because
   a dropped key-up or a garbled clipboard is worse than 20 ms of extra latency.
2. **Input (raw UDP, AEAD, unordered, no retransmit)** — pointer deltas, wheel, touch
   contacts. Stale packets are worthless, so reliability would only add jitter.
   Batched: one datagram carries N events.
3. **Discovery (mDNS)** — hosts advertise `_anox._udp.local` with name, port, device id,
   and TLS SPKI fingerprint. No manual IP entry, ever.

Session keys: X25519 ECDH over the TLS control channel → HKDF → per-direction
XChaCha20-Poly1305 keys for the UDP channel. TCP gives us the secure bootstrap without
writing a transport.

**Latency is the design constraint.** The input plane is deliberately *not* async:
a blocking `recv_from` loop on its own thread, a coalescer that sums pending pointer
deltas into one `SendInput` call, and a `TIME_CRITICAL` injector thread. No waker
scheduling, no allocation per event, `SO_RCVBUF` raised, socket drained in a loop.
Tokio owns only the control plane, where ordering and backpressure actually matter.

**Elevation caveat (documented, not hidden):** `SendInput` cannot cross the UIPI boundary
into a UAC-elevated window. Mitigation: run the host elevated when needed (CLI flag +
manifest), and later an optional elevated helper service. Both competitors have this bug;
we'll just say so plainly.

---

## 3. Wire format (input channel)

Header, 16 bytes: `ver u8 | type u8 | flags u8 | count u8 | seq u32 | ts_us u48 | nonce u16`
then `count` events.

```
0x01 POINTER   dx f32, dy f32              (relative — behaves like a real mouse)
0x02 BUTTON    button u8, state u8
0x03 WHEEL     dx f32, dy f32
0x04 TOUCH     contact u8, phase u8, x f32, y f32   (precision-touchpad mode)
0x05 TEXT      utf8[n]
0x06 PING      client_ts_us u48          → PONG echoes, client computes RTT
```

Relative deltas, not absolute coordinates: no DPI-scaling math, no 65535 quantization,
acceleration curves behave exactly like the real device. Pointer sent at up to 120 Hz,
coalesced per frame.

---

## 4. Design & feel

**The app must feel premium, minimal and professional.** That is a hard requirement, not
a coat of paint. It shows up as rules, not adjectives.

### Principles
- **Dark first.** Graphite base, one accent, hairline separators. No decorative gradients,
  no glows, no gamer neon, no drop shadows beyond a single elevation token.
- **Motion is the product.** Nothing snaps into place. Springs on surfaces, shared-element
  transitions in the layout editor, 120 Hz throughout. Frame budget: no frame over 8 ms.
- **The touchpad disappears.** Chrome recedes while typing or dragging; hairlines fade in on
  touch and out 800 ms later. The user looks at the PC, not the phone — so feedback is
  **haptic first, visual second**.
- **One-handed reach.** Primary controls in the bottom third. No top-edge buttons.
- **Quiet by default.** No sounds, no toasts, no onboarding carousel. One short first-run
  setup, then never again.

### Tokens
| Token | Value |
|---|---|
| `bg.base` / `bg.raised` / `bg.overlay` | `#0A0B0D` / `#121418` / `#1A1D23` |
| `line.hairline` | `#23262C` |
| `text.primary` / `text.secondary` / `text.tertiary` | `#F2F4F7` / `#9BA3AF` / `#6B7280` |
| `accent` (single) | `#7A5AF8` |
| `accent.press` / `success` / `danger` | `#6A48F0` / `#34D399` / `#F87171` |
| Radii | `12 / 16 / 24 dp`, full pill for the mod row |
| Spacing | 4 dp grid · `8 · 12 · 16 · 24 · 32` |
| Type | Inter — `11/13/15/17/22/28`, tabular numerals for readouts |
| Icons | 1.5 dp stroke, rounded caps, no filled icons |
| Elevation | exactly one — `bg.overlay` + 1 dp hairline. No blur shadows. |

### Motion
| Interaction | Spec |
|---|---|
| Surface enter/exit | spring, stiffness 400, damping 0.85 |
| State change (toggles, rows) | 140 ms `easeOutQuint` |
| Page / modal | 220 ms `easeOutQuint`, shared element for the touched control |
| Gesture threshold cross | haptic detent — no visual flash |
| Scroll | native `FlingBehavior`, no custom deceleration |

### Haptics
Faint tick on contact · crisp click on tap · heavier pulse on two-finger tap (right click) ·
detent once per scroll notch, including through the fling · single detent when a
three-finger swipe crosses its threshold · confirm pulse on a three-finger tap · double-tick
when the cursor hits a screen edge. Tunable, never blocking.

### Surface standards — every feature, same bar

There are no "utility screens" that get away with default styling. Each surface below is
held to the same token set, the same springs, and its own jank budget. Unstyled framework
components (raw Material buttons, default dialogs, stock switches) are not allowed anywhere.

| Surface | Look | Feel |
|---|---|---|
| **Touchpad** | Chrome-free. A 1 dp contact ring that fades 800 ms after lift, nothing else - no fake cursor, no decorative texture. | Net per-frame deltas (segments sum to the endpoint, so history would only cost packets), 1:1 finger-to-relative-delta, travel never clicks, haptic tick on tap-click and per scroll notch. |
| **Keyboard / IME** | Pill keycaps, 12 dp radius, 1 dp hairline, zero shadows, uniform 44 dp height, mod row as one segmented pill, arrows as a 4-way cluster. Proportions matched to the system keyboard so muscle memory transfers. | 60 ms press (scale 0.96 + tick), release spring, repeat ramp accelerates then caps, shifted layer crossfades in 120 ms, no key ever "sticks". |
| **Text send / clipboard** | One inline field that expands in place. Never a modal for a one-line action. | Field grows with a spring, send button morphs into a progress ring, success is a single tick — no toast. |
| **Layout deck** | 24 dp cards on the 4 dp grid, hairline borders, one accent per held/active state, no per-button colors. | Press 60 ms, hold-to-edit long-press with a lifted 1.04 scale, shared-element transition into the editor. |
| **Layout editor** | Drag ghost at 1.04 scale with the single elevation token; grid guides appear only while dragging. | Snap haptic per grid cell, reorder springs never overshoot into neighbours, undo is instant and silent. |
| **Pairing / QR** | One screen, one action, one sentence of explanation. Camera viewfinder with a corner-bracket frame — no scanner chrome. | Brackets converge on lock as a spring, success tick + auto-dismiss, failure shakes 120 ms once. |
| **Device / server list** | Rows of 56 dp, name + one metadata line in `text.secondary`, online state as a 6 dp dot. | Rows fade in staggered 40 ms apart, pull-to-refresh glow is off — a hairline progress line instead. |
| **Monitor map** | Scaled rectangles, 1 dp hairline, active monitor at `bg.overlay`. | Tap to jump, drag to map edges, haptic at the boundary. |
| **Media / volume** | Thin 3 dp track, single accent fill, scrubbing numerals in tabular type. | Grab enlarges the thumb 1.15×, release springs back; volume steps tick at each 5%. |
| **Settings** | Grouped rows, 1 dp dividers, no card-inside-card, no nested scroll. | Sub-page push 220 ms, toggles 140 ms, everything one-thumb reachable. |
| **Host tray / settings (Rust)** | Same hex tokens and 4 dp grid in egui. One pane, ~360 px wide, no wizard. | 120 ms hover fades, no animation over 200 ms in a desktop utility. |

### Definition of done for any surface
1. Tokens only — zero hardcoded colors, radii, or font sizes.
2. One motion spec per interaction, written down in `docs/design.md`.
3. A haptics map (or an explicit "no haptics here" reason).
4. A 10 s `gfxinfo` trace with no frame over 8 ms.
5. Dark + light, large-font, landscape, and reduced-motion all checked.
6. No stock framework component left visible.

### Quality bar
44 dp minimum targets · AA contrast on every text token · `prefers-reduced-motion` collapses
all springs to 120 ms fades · cold start under 400 ms · no layout shift after first frame.

### Anti-patterns (explicitly banned)
Neon/gamer gradients · default Material purple · animated loading spinners over 400 ms ·
confirmation dialogs for reversible actions · any full-screen "what's new" screen.

Design tokens live in `android/.../ui/theme/Tokens.kt` and are mirrored in `docs/design.md`;
the host's egui settings pane uses the same hex values so phone and PC read as one product.

---

## 5. Repo layout

```
anox/
  PLAN.md  README.md  docs/{protocol,security,layouts,design}.md
  proto/            input-channel.md, control-frames.schema.json, layout.schema.json
  server/
    Cargo.toml                 # workspace
    rust-toolchain.toml        # pinned to 1.98.1-x86_64-pc-windows-msvc
    crates/
      anox-host/       # binary: tray, CLI, orchestration, config
      anox-net/        # discovery, tls, control server, udp channel, crypto
      anox-input/      # InputEvent, coalescer, wheel quantisation  (no GUI, unit tested)
      anox-platform/   # SendInput mouse/keyboard, monitors, clipboard, power, audio
  android/
    gradlew  settings.gradle.kts  gradle/libs.versions.toml
    app/src/main/java/dev/anox/remote/
      ui/       theme/Tokens.kt  touchpad/  pair/  layout/  settings/
      net/      Discovery.kt  ControlClient.kt  InputSocket.kt  Crypto.kt
      ime/      AnoxImeService.kt
      service/  InputForegroundService.kt
```

`proto/` is the single source of truth for both sides — spec-first, so the Kotlin and Rust
implementations can't drift.

### Host crates

| Need | Crate |
|---|---|
| Win32 / COM interop | `windows` (windows-rs), `windows-core` |
| Async control plane | `tokio` (net, io-util, sync, time) |
| TLS 1.3 + self-signed cert | `tokio-rustls`, `rustls`, `rcgen` |
| mDNS advertise | `mdns-sd` |
| Crypto | `x25519-dalek`, `chacha20poly1305`, `hkdf`, `sha2` |
| Frames / config / layouts | `serde`, `serde_json` |
| Tray + settings pane | `tray-icon`, `eframe`/`egui` |
| Errors / logs / CLI | `thiserror`, `anyhow`, `tracing`, `tracing-subscriber`, `clap` |
| Cross-thread handoff | `crossbeam-channel` (bounded, drop-oldest for pointer) |

Deliberately no GC, no runtime, no installer framework. A single ~4 MB `anox-host.exe`.

---

## 6. Phases

### Phase 0 — Bootstrap
- `git init` + initial workspace commit.
- `rust-toolchain.toml` pinned to `1.98.1-x86_64-pc-windows-msvc` for clean Win32/COM linking.
- Cargo workspace with the core crates; `--headless` flag on `anox-host` so the daemon runs without a GUI window.
- Android: Gradle wrapper + AGP with **JDK 21 toolchain** via foojay resolver (supports building cleanly when system `JAVA_HOME` is newer, e.g., JDK 27).
- Verify `cargo build`, `gradlew assembleDebug`, and `adb install` on an Android device.
- **Done when:** APK runs on Android and `anox-host --headless` starts listening.

### Phase 1 — Vertical slice: the cursor moves (2–3 days)
Discovery → QR pairing → UDP input → cursor.
- Host: mDNS advertise, TLS 1.3 self-signed cert, `SendInput` mouse, coalescing injector,
  minimal tray (name, port, connected device, sensitivity, **panic key-release**).
- Client: mDNS browse, QR scan pairing (X25519 key + SPKI pin + one-time token + PC-side
  confirm dialog so a stranger on the LAN can't pair), foreground service with
  WiFiLock in high-perf mode, touchpad surface sending net per-frame deltas (summing
  segments equals the endpoint delta, so replaying history would only cost packets).
- Gestures: 1-finger move, tap = left click, 2-finger scroll, 2-finger tap = right click.
- Ping/Pong latency HUD on the phone.
- Beat the inventory on pairing: manual IP fallback and QR scan both keep the host SPKI pin;
  a device list shows last-connected marker and measured latency; auto-reconnect resumes the
  sealed session with backoff; remembered trust is a per-device badge in encrypted prefs, not
  a reusable password. Optional BLE fallback uses the same crypto.
- **Acceptance:** 120 events/s, RTT p50 < 10 ms on 5 GHz LAN, cursor indistinguishable
  from a wired mouse at normal sensitivity, phone screen off still works. Touchpad screen
  already carries the real token set and springs — no placeholder styling, no frame over
  8 ms in a 10 s `gfxinfo` trace.

### Phase 2 — Touchpad gestures (the differentiator)

- **Hardware finding:** `CreateSyntheticPointerDevice` accepts only `PT_TOUCH` and `PT_PEN`.
  `PT_TOUCHPAD` returns `E_INVALIDARG` on Windows 11 build 26300, and the documented
  contract says the same. A genuine Precision Touchpad would need a signed kernel HID
  driver, which is not worth the install friction. So the same destinations are reached
  through the existing input planes instead:
- Kinetic two-finger scroll on the client: measured centroid velocity carries past lift,
  decaying exponentially (0.28 s) for at most 1.1 s. Haptic detents stay one per notch.
- Three-finger gesture map, sent as atomic scancode chords over TCP:
  swipe up = Task View · swipe down = Show desktop · swipe left/right = previous/next
  virtual desktop · tap = Search · four-finger tap = Action Center.
- A three-finger contact never scrolls and never moves the cursor; the leftover-finger
  path preserves the last full-contact centroid so the swipe direction stays correct.
- Remaining Phase 2 work, each taken one step past the competitor: long-press right click with
  an adjustable threshold and detent, semantic pinch zoom with Ctrl+wheel fallback, a button
  bar with middle/X1/X2 and wheel lock, palm/edge rejection, and a configurable gesture map.
  Three-finger drag stays mapped to Windows' own destinations rather than inventing another
  gesture vocabulary.
- Absolute "pen tablet" mode (`PT_PEN`) is still viable for drawing in Photoshop/Blender.
- **Acceptance:** the three-finger destinations match the laptop's real touchpad, the surface
  stays chrome-free, and a flick keeps scrolling after the fingers lift. Verified on hardware:
  Win+Tab, Win+S, and 15.2 wheel notches from a 6-frame drag plus a 10.0-notch coast.

### Phase 3 - Text, keys, clipboard
- Text goes through the phone's **real IME** in an inline compose strip, not a hand-built
  `InputMethodService` keyboard. Gboard already does Chinese, emoji and autocorrect better
  than a from-scratch IME can; the strip forwards only committed text, which the host injects
  with `KEYEVENTF_UNICODE`.
- A scancode command surface does what the system keyboard cannot: modifier row, arrows,
  Home/End/PgUp/PgDn, Del, F1-F12, repeat-on-hold, and Copy/Paste/Undo shortcuts. Modifiers
  are sticky one-shot toggles: they apply to the next command key **or** the next character
  committed by Gboard, then clear. IME auto-capitalisation never adds a hidden Shift — only
  the SHIFT chip does. Every shortcut is one TCP frame; the host holds the modifier ~30 ms
  so applications (and keyboard testers) see the combination rather than a bare letter.
- Two-way clipboard: explicit send (Copy / Paste on the PC), plus SETTINGS with two opt-in
  switches — PC → PHONE keeps a scrollback, PHONE → PC watches the phone clipboard and pushes
  new text automatically. Both are off by default. A clipboard listener is registered only
  while PHONE → PC is on, and text that came from the PC is marked so it is never echoed back.
  The host withholds anything a password manager marks with
  `ExcludeClipboardContentFromMonitorProcessing` or `Clipboard Viewer Ignore`.
- Also from the inventory, improved: a multi-line send buffer that can undo *unsent* edits,
  per-surface haptic/visual feedback switches, and a layout-aware numeric pad alongside F1–F12.
- **Acceptance:** type Chinese/emoji into Notepad through the phone IME; Ctrl+C on PC
  appears on phone scrollback. Keyboard passes the surface standard: token-styled pill keys,
  60 ms press with tick, ramped repeat, positioned to match the system keyboard's layout so
  muscle memory carries over.

### Phase 4 — Layouts & macro deck
- Layouts are plain JSON (`pages → cells → actions`), stored on the phone and portable as a
  pack through the clipboard. Built-in OBS and VLC decks are starting points, not templates
  you have to keep.
- Actions: scancode chord, committed Unicode text, direct app launch, `cmd /C` shell (refused
  unless the host was started with `--allow-shell`), and delay steps. A cell is a list of
  steps sent in one `run_actions` frame; the host validates the whole batch before it starts
  and replies once with `action_ack`. HTTP requests and toggle/hold variants remain for the
  smart-remote phase.
- The editor runs entirely on the phone: add, rename, recolour, reorder, and step-edit cells,
  then export/import the whole layout. Reorder uses a snap tick with no overshoot.
- Dock surfaces become reorderable and hideable, plus foreground-aware auto-order — the right
  surface moves to the thumb before the user has to look, without turning the shell into a
  configurable grid of dumb buttons.
- **Acceptance:** build a 12-button OBS/VLC deck in under 3 minutes without leaving the app.
  The deck and the editor meet the surface standard: one accent for active state, snap haptics,
  48 dp targets, 60 ms press, no stock switch or ripple.

### Phase 5 — Smart remote
- **Done (slice):** the host polls the foreground window every 350 ms and pushes `foreground_app`
  (lower-cased exe + title). The deck swaps to OBS / VLC / Discord automatically; it is a client
  preference in DECK → EDIT, so a manual layout is never overwritten.
- **Done (slice):** a MEDIA tab beside KEYS with play/pause, next, prev, stop, volume and mute.
  These are Windows virtual keys sent through the same one-frame `run_actions` path.
- Also from the inventory, improved: a free Web Remote panel (back/forward, refresh, home,
  new tab/window, close tab, zoom ±, fullscreen, local bookmarks with optional Tailscale device
  sync), a local app list with running marker, long-press actions and per-app volume, media
  controls that adapt to the foreground player with real session state, and hardware volume
  buttons as shortcuts. Every one is free — no entitlement checks.
- Next: OBS WebSocket / Spotify Web API / VLC HTTP / VS Code / Blender integrations, real media
  session state, and a per-app volume mixer (CoreAudio `IAudioSessionManager2`). The current
  media buttons are stateless key presses, not a media-session readout.

### Phase 6 — Multi-monitor, power, extras
- Monitor map + cursor jump + edge-wrap, virtual desktop switching (`Ctrl+Win+←/→`).
- Wake-on-LAN magic packet, sleep/lock/shutdown, **restart and log off**, custom "go to bed"
  sequence.
- Touchpad settings from the inventory: tracking speed, scrolling speed, natural scroll,
  acceleration, high-precision mode, reduce-latency mode, and per-gesture toggles.
- Image clipboard (phone ↔ PC) with a retention TTL and the same host-side secret withholding
  as text; one-hand slider, left-handed dock, and calibrated gyro/swing motion control.
- General settings: click sound, disable screen sleep, lock rotation, auto-reconnect and a
  low-battery guard; per-app touchpad sensitivity profiles chosen from the foreground app.
- Optional: ViGEmBus virtual gamepad (explicit driver-install prompt).
- Optional: low-bitrate H.264 "glance preview" so you can see the screen without a full
  remote-desktop stack.

### Phase 7 — Harden & ship
- Design QA sweep: walk every screen against `docs/design.md` (tokens, motion, haptics,
  contrast, target sizes), fix jank with a Macrobenchmark baseline, verify reduced-motion
  and large-font modes.
- Signed release APK, MSI installer (WiX), host auto-update prompt that points at the local
  release, not a cloud account.
- Light/dark/system theme choice, wallpaper and full localization built on the same tokens;
  on-demand guide, FAQ, share, rate, feedback and what's-new screens — no onboarding carousel.
- Firewall rule install on first run, Doze/battery onboarding, WiFi-only guard for
  destructive actions.
- Security review: pin rotation, replay window, rate limiting on pairing, panic release
  on disconnect (never leave a key stuck down).

---

## 7. Decisions already made

| Choice | Why |
|---|---|
| **Rust host, `windows` crate** | Zero-GC, no runtime, direct Win32/COM access for SendInput, pointer injection, CoreAudio, SetWinEventHook. Tokio only where ordering matters. Single static-ish exe, no installer dependencies. |
| **Rust workspace split into 4 crates** | `anox-input` and `anox-net` get unit-tested and fuzzed without a GUI or a real device — that's where the bugs that matter live. |
| **Sync threads for input, tokio for control** | Async waker scheduling is jitter inside a 120 Hz input path. Blocking `recv` + coalescer is measurably steadier. |
| **Kotlin + Compose, minSdk 26** | API 26 covers ~99% of devices and gives TLS 1.3 + `NsdManager` + `getHistoricalX/Y`. |
| **Relative pointer deltas** | Correct acceleration, no DPI math, no quantization. |
| **Keys over TCP, pointer over UDP** | A lost key-up is a stuck key. A lost pointer frame is one dropped pixel. |
| **JSON control + binary input** | Control isn't latency-critical; JSON keeps iteration fast. Binary only where it matters. |
| **LAN-only, Tailscale for WAN** | Works over local Wi-Fi or an existing private Tailscale mesh without running any cloud relay. |
| **No account, no telemetry** | Nothing to breach, nothing to sell. |
| **Design tokens are code, shared by phone and host** | `Tokens.kt` + `docs/design.md` + the same hex values in egui. One product, not two apps that vaguely match. Every surface is reviewed against §4's surface table before it's called done. |

---

## 8. Risks

1. **Rust GUI is the weakest link** — `tray-icon` + `egui` are fine for a settings pane but
   not for a polished app. Mitigation: keep the host headless-by-default (`--headless`),
   tray is a thin shell, all logic lives in testable crates. If the tray gets painful we
   swap it later without touching the protocol.
2. **Windows MSVC toolchain** — pinned via `rust-toolchain.toml` (`windows-msvc`); requires Visual Studio C++ build tools.
3. **Elevated apps** — SendInput blocked by UIPI. Elevated host mode + documented.
4. **Windows Firewall prompt** — first run must offer to add rules; otherwise discovery dies
   silently. Phase 1, not Phase 7.
5. **Android Doze + Wi-Fi power save** — foreground service, `WifiLock` high-perf, and a
   keepalive that surfaces degradation in the latency HUD instead of hiding it.
6. **Precision touchpad injection API** — **Resolved in Phase 2:** `PT_TOUCHPAD` is not
   accepted by `CreateSyntheticPointerDevice` (only `PT_TOUCH`/`PT_PEN`); verified with a
   spike. Gesture parity is delivered with chords over TCP instead of a kernel HID driver.
7. **AGP vs JDK 27** — Gradle toolchain auto-provisioning to JDK 21. Handled in Phase 0.

---

## 9. Next actions

1. Phase 0 scaffold: workspace, `rust-toolchain.toml`, four empty crates that build,
   Android skeleton. ~1 session.
2. Phase 1 host: discovery + TLS + injector + `--headless` test harness. Then client
   touchpad. ~2 sessions.
3. Test on an Android device, tune sensitivity constants, then iterate on gesture polish.

Milestone 1 is **"phone moves cursor at 120 Hz with sub-10 ms p50 RTT."**
Everything after that is adding surface area to a working spine.
