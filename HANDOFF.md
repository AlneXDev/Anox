# Handoff — Anox

Read this first, then `PLAN.md`, `docs/protocol.md`, `docs/design.md`, `docs/test-report.md`,
and `README.md`.

## 1. Design Principles

Build a low-latency remote mouse and touchpad where an Android phone controls a Windows host,
focusing on responsiveness, native ergonomics, and a clean surface language instead of generic button grids.

- **Local-first, zero paywall, zero cloud.** Every feature runs locally with no accounts, ads, telemetry, or cloud relays.
- **Minimal, dark-first, haptic-first surfaces.** Unified palette tokens, crisp edges, `48 dp` interactive targets, and responsive tactile feedback.

## 2. Repository Architecture

- Branch: `main`.
- Rust workspace: `server/crates/{anox-app,anox-host,anox-setup,anox-net,anox-input,anox-platform}`.
- Android client: single Kotlin/Compose app (`minSdk 26`), under `android/app/src/main/java/dev/anox/remote/`.
- Protocol version: **6**.
- Baseline checks: `cargo clippy --workspace --all-targets -- -D warnings`, `cargo test --workspace`, `cargo build --release`, and `gradlew.bat testDebugUnitTest assembleRelease`.
- Detailed verification logs live in `docs/test-report.md`.

### Implemented Capabilities

- **Control & Transport**: TCP `:47632`, length-prefixed JSON frames, pair code or QR (`anox://pair?...`),
  persistent P-256 identity + SHA-256 pubkey pin, per-IP rate limiting, trusted device tokens
  (Android Keystore AES-256-GCM on phone, SHA-256 hashed on host), exponential auto-reconnect,
  mDNS `_anox._udp.local.` discovery (`NsdManager` on phone, `mdns-sd` on host), and offline
  Classic Bluetooth RFCOMM/SPP fallback (`e87f3d50-4a12-4c9b-9c3f-7a5af8000001`) multiplexing length-prefixed
  JSON control and sealed `GR` input packets with P-256 ECDH -> HKDF-SHA256 -> AES-256-GCM.
- **Input Plane**: relative pointer deltas (zero-allocation client encoding), pointer acceleration, configurable speed/scroll speed, per-app sensitivity profiles, vertical + horizontal wheel, double-tap-drag, optional one-hand scroll rail, click/right/middle/X1/X2, UDP `:47633` fire-and-forget at 120 Hz, optional desktop edge-wrap, calibrated gyro steering, and Wake-on-LAN (`WAKE`) from `PairSheet`.
- **Gestures**: one finger steers (or scrolls when scroll-lock is active), tap = left click, stationary
  long-press = right click (adjustable 250-800 ms threshold + haptic detent), two-finger tap =
  right click, two-finger natural scroll (toggleable) with kinetic fling, semantic pinch zoom
  (`PT_TOUCH` on touch-native apps / `Ctrl+wheel` fallback), three/four-finger chords,
  configurable gesture map, palm/edge rejection, and an optional unified mouse bar (`<`/`L`/`MID`/scroll-lock/`R`/`>`).
- **Android Shell & Surfaces**: reorderable/hideable dock (`Pad` / `Keys` / `Media` / `Web` / `Apps` / `Clip` / `Deck` / `System`)
  with foreground-aware auto-order, left-handed mirror, unified floating header capsule, non-colliding `AnoxToastHost`, edge-to-edge scrolling beneath blurred chrome with status/nav dissolve veils, compact `28 dp` `Buttons`/`Gestures` pills, `PairSheet` active-session **DISCONNECT** + `System` Connection controls, first-install Welcome Setup (`Forest` + `Glass` + `Aurora` + `Mint` default with live `AnoxThemePreviewCard`, `AnoxThemeOptionCard`, `AnoxStyleOptionCard`, and `AnoxLookOptionCard` previews), dynamic `Tailscale` / `Wi-Fi` / `LAN` / `Bluetooth` transport detection, Dark/Light/System modes, and Appearance Studio (32 theme packs + Material You, True Black OLED Saver, 6 surface styles + Corner & Spacing fine-tuning, 15 GPU AGSL live shaders + intensity, Text Size `XS`-`L`, Motion `Full`/`Calm`/`Off`).
  - `Keys`: distraction-free typing bar with persisted `Keys`/`Hide keys` toggle pill revealing a borderless matte key deck, unified `Ctrl`/`Alt`/`Shift`/`Win` bar, 4-pane Windows Super key, arrow cluster, `Nav`/`Fn`/`Num` modes, IME commit diffing, and multi-line `Draft` buffer with undo.
  - `Media`: multi-session SMTC switcher, Now Playing console card, `Browser tabs` switcher, seek scrubber (`-10S`/`+10S`), Play/Pause transport, retractable `Audio mixer`, and hardware volume keys.
  - `Web`: vector browser shortcuts and JSON-exportable local bookmarks.
  - `Apps`: extracted `48x48` Windows app icons (`CoInitializeEx` + `SHGetFileInfoW`, `icon_b64` cached on host) with monogram toggle and switch/maximize/close/launch/volume controls.
  - `Clip`: two-way text, PNG/DIB image clipboard with TTL & save-to-phone, and chunked two-way file transfers (`Downloads\Anox` on PC and `MediaStore.Downloads/Anox` on Android via `CF_HDROP`).
  - `Deck`: top pack switcher chips, 2-column action-glyph cards, OBS/VLC/Discord/Spotify/VS Code/Blender/Slides presets, and on-phone editor.
  - `System`: active connection status/disconnect, monitor map + cursor jump, PC power controls, and 4 settings pages (`Appearance`, `Touchpad & gyro`, `Dock & feedback`, `General`).
- **Actions (`run_actions`)**: `key`, `text`, `launch`, `shell` (host requires `--allow-shell`), `delay`, `media` — validated atomically per batch with `action_ack`.
- **Foreground Push**: host pushes `foreground_app` (exe + title) every 350 ms on change.
- **Desktop Split Architecture**: lightweight background tray daemon (`anox-host.exe`, Win32 `tray-icon`, authenticated localhost JSON IPC via `anox_net::ipc` & `daemon.json`, `DisconnectPeer` session revocation, `--headless` / `--open-ui`), paired with DX12/`wgpu` Desktop Control Center (`anox-app.exe`: 5 sections — `Overview` QR/endpoints/Disconnect/Turn Off Daemon/power, `Media & Mixer`, `Displays & Apps`, `Devices & Inbox`, `Settings & Theme`), plus single-file `anox-setup.exe` installer.

### Protocol Frames

Client -> Host: `hello`, `pair_request`, `ping`, `key_chord`, `insert_text`, `run_actions`,
`clipboard_push`, `clipboard_paste`, `clipboard_request`, `clipboard_image_request`,
`clipboard_image_push`, `clipboard_files_request`, `file_transfer_start`, `file_transfer_chunk`,
`file_transfer_end`, `zoom`, `media_session_request`, `media_transport`, `media_seek`,
`audio_list_request`, `audio_set_volume`, `audio_set_mute`, `app_list_request`, `app_action`,
`monitor_jump`, `set_edge_wrap`, `power_action`.

Host -> Client: `hello_ack`, `pair_ok`, `pair_error`, `pong`, `action_ack`, `clipboard_sync`,
`clipboard_image_sync`, `clipboard_ack`, `file_transfer_ack`, `file_offer`, `file_chunk`,
`file_end`, `error`, `foreground_app`, `media_session`, `audio_sessions`, `app_list`.

## 3. Build and Test Commands

```powershell
# Host, Control Center & Installer (Windows)
cd server
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
cargo build --release --bin anox-host --bin anox-app
cargo build --release --bin anox-setup

# Start headless host daemon
$env:RUST_LOG = "anox_host=debug,info"
.\target\release\anox-host.exe --headless --pair-code LIVE-01

# Android
cd android
# Ensure JAVA_HOME points to JDK 17+
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

Device launch via ADB:

```powershell
adb -s <device-serial> shell input keyevent KEYCODE_WAKEUP
adb -s <device-serial> shell wm dismiss-keyguard
adb -s <device-serial> shell am start -n dev.anox.remote/.MainActivity `
  --es host <host-ip> --es code LIVE-01
```

Debug build self-test extras: `--es selftest <scenario>` (`tap1`, `tap2`, `scroll2`, `fling2`, `swipe3`,
`tap3`, `longpress`, `pinch`, `palm`, `clip_auto`).

## 4. Known Limitations

- `SendInput` cannot cross UIPI into UAC-elevated windows unless the host runs elevated.
- Genuine Precision Touchpad injection (`PT_TOUCHPAD`) is restricted to signed kernel HID drivers on Windows; system gesture destinations are dispatched cleanly via scancode chords instead.
- Malformed frames or unknown frame `type` values close the connection immediately by design.
- Debug self-test instrumentation lives in `debug/GestureSelfTest.kt` and is excluded from release builds.

## 5. Roadmap & Polish Items

- Phases 1-7 implemented and verified across Windows host, Desktop Control Center, and Android client.
- Optional future items: signed release keystore configuration, WiX MSI packaging, BLE GATT fallback alongside RFCOMM, optional ViGEmBus gamepad bridge, and low-bitrate screen glance preview.
