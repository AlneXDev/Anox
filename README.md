# Anox

Phone-as-input-device for Windows. Built to beat Unified Remote and Remote Mouse on the two
things they both get wrong: input latency, and being a grid of dumb buttons.

- **Android client** — Kotlin + Compose
- **Windows host** — Rust, no runtime, no installer dependencies
- **LAN-first** — no account, no cloud relay, no telemetry

Full design and roadmap: [`PLAN.md`](PLAN.md).

## Features

- **120 Hz zero-recomposition touchpad** — pointer acceleration, natural kinetic scroll, two-finger pinch zoom (`PT_TOUCH` + `Ctrl+Wheel` fallback), three/four-finger chords, palm/edge rejection, and calibrated gyro mouse.
- **Keys, Media, Web & Apps** — full system-IME text sync, 4-pane `Win` super key, hardware volume + SMTC media scrubber, CoreAudio per-app mixer, live launcher with Windows app icons, two-way clipboard (text + image + `CF_HDROP` file transfer), and custom macro decks.
- **LAN-first E2E encryption** — P-256 ECDH + AES-256-GCM over TCP/UDP (`47632/tcp`, `47633/udp`), QR pairing with host-key pinning, mDNS (`_anox._udp`) discovery, Tailscale detection, Wake-on-LAN, and offline Classic Bluetooth RFCOMM fallback.
- **Windows Control Center & Tray Host** — split DX12/`wgpu` desktop dashboard (`anox-app.exe`), 6 MB background daemon (`anox-host.exe`), session disconnect & daemon shutdown controls, and single-file installer (`anox-setup.exe`).
- **Android Material / Compose UI** — 32 theme packs + Material You, OLED black mode, AGSL live shaders, guided Welcome Setup, and one-tap Reconnect / Wake / Forget / Disconnect controls.

## Download

Grab the latest Windows installer (`anox-setup.exe`), standalone Windows executables (`anox-app.exe` + `anox-host.exe`), and Android APK (`anox-release.apk`) from [GitHub Releases](../../releases).

## Status

| Phase | State |
|---|---|
| 0 — Bootstrap | **done** — workspace builds, APK installs, host serves a handshake |
| 1 — Pairing & discovery | **done** — mDNS `_anox._udp` discovery, QR scan with host-key pin, remembered hosts in Android Keystore, per-IP rate limiting, exponential auto-reconnect, offline Classic Bluetooth RFCOMM/SPP fallback (same E2E crypto) |
| 2 — Touchpad gestures | **done** — zero-recomposition 120 Hz pad surface, pointer acceleration, per-app precision scaling, kinetic scroll (natural default + adjustable speed), optional double-tap-and-drag & one-hand scroll rail, three/four-finger chords, palm/edge rejection, configurable gesture map, long-press right click with haptic detent, semantic pinch zoom (`PT_TOUCH` + `Ctrl+wheel` fallback), and optional unified mouse bar |
| 3 — Text, keys, clipboard & files | **done** — system-IME text (Enter sends & clears, full text selection copy/paste), 4-pane Windows logo super key (tap Start / hold or latch `Win+X` combos), multi-line send buffer with unsent undo, layout-aware numpad, per-surface haptic/visual echo switches, two-way text + image + file transfer (`CF_HDROP` pull + phone upload to `Downloads\Anox`) with secret withholding |
| 4 — Layouts & dock | **done** — pages of cells, key/text/launch/shell/delay/media actions, instant top pack switcher, action-glyph cards, on-phone editor, OBS/VLC/Discord/Spotify/VS Code/Blender/Slides presets, reorderable/hideable dock with foreground auto-order |
| 5 — Smart remote | **done** — Windows SMTC media session state + live timeline seek scrubber (`−10S`/`+10S`), CoreAudio per-app & master volume mixer, local app list with extracted Windows app icons (`icon_b64`) & friendly names (`switch`/`maximize`/`close`/`launch`), icon-driven Web Remote + local bookmarks |
| 6 — Multi-monitor, power, extras | **done** — monitor map + cursor jump + edge-wrap, confirmed power actions with Wi-Fi guard, Wake-on-LAN (`WAKE`) for saved hosts, PNG/DIB image clipboard with TTL & secret withholding, calibrated gyro mouse, left-handed dock, hardware volume keys |
| 7 — Polish & hardening | **done** — Windows `tray-icon` + DX12/`wgpu` desktop control center (`anox-app.exe`), split lightweight tray daemon (`anox-host.exe`), single-file `anox-setup.exe` installer, OOB first-install Welcome Setup with interactive live theme preview defaulting to `Forest` + `Glass` + `Aurora` + `Mint`, dynamic transport detection (`Tailscale`/`Wi-Fi`/`LAN`/`Bluetooth`), optical tracking trackpad canvas (`PadOpticalTrackingCanvas`), zero-FBO Gaussian shadows & vsync-synced AGSL shaders, Appearance Studio (32 theme packs + Material You, Light/Dark/System, True Black OLED Saver, 6 surface styles + Corner/Spacing fine-tuning, 15 GPU AGSL live shaders + intensity, Text Size, Motion `Full`/`Calm`/`Off`), low-battery haptic guard, on-demand guide/diagnostics, `--install-firewall` CLI |

## Build

### Host, Control Center & Installer (Windows)

```powershell
cd server
cargo build --release --bin anox-host --bin anox-app
cargo build --release --bin anox-setup
cargo test --workspace

cargo run --bin anox-host              # tray daemon + control/input listener
cargo run --bin anox-app               # DX12 Control Center UI
cargo run --bin anox-host -- --headless --install-firewall
```

Toolchain is pinned by `server/rust-toolchain.toml` to `1.98.1-x86_64-pc-windows-msvc`.
Linking needs the MSVC build tools (Visual Studio with the C++ workload).

### Client (Android)

```powershell
cd android
# Set JAVA_HOME to your JDK 17+ path
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`local.properties` (git-ignored) points Gradle at the Android SDK. The project targets
**compileSdk 37** and builds cleanly with JDK 17+ under Gradle 9.x.

## Ports

| Port | Plane |
|---|---|
| 47632/tcp | control — ordered, reliable, TLS in Phase 1 |
| 47633/udp | input — unordered, fire-and-forget pointer deltas |
