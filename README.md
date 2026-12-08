<div align="center">

<img src="docs/anox-mark.svg" alt="Anox logo" width="88" height="88" />

# Anox

**Low-latency LAN-first Android touchpad, keyboard, media deck & control center for Windows.**

Built with a native Rust host/DX12 UI and Kotlin + Jetpack Compose — zero accounts, zero cloud relays, zero paywalls.

[![Release](https://img.shields.io/badge/release-v0.1.0-111318?style=flat-square&logo=github)](https://github.com/AlneXDev/anox/releases/tag/v0.1.0)
[![Windows](https://img.shields.io/badge/Windows-Rust%20%2B%20DX12%20%2F%20wgpu-1f2937?style=flat-square&logo=windows)](server/Cargo.toml)
[![Android](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-10b981?style=flat-square&logo=android)](android/app/build.gradle.kts)
[![Crypto](https://img.shields.io/badge/crypto-P--256%20%2B%20AES--256--GCM-2563eb?style=flat-square)](docs/protocol.md)
[![License](https://img.shields.io/badge/license-MIT-4b5563?style=flat-square)](server/Cargo.toml)

<p>
  <a href="https://github.com/AlneXDev/anox/releases/latest"><strong>Download Latest Release</strong></a>
  &nbsp;·&nbsp;
  <a href="#features">Features</a>
  &nbsp;·&nbsp;
  <a href="#architecture">Architecture</a>
  &nbsp;·&nbsp;
  <a href="#build-from-source">Build from Source</a>
</p>

</div>

---

## Download

Grab prebuilt binaries from the [**v0.1.0 Release**](https://github.com/AlneXDev/anox/releases/tag/v0.1.0):

| Target | Asset | Notes |
|---|---|---|
| **Windows (Installer)** | `anox-setup.exe` | Recommended single-file installer — sets up Control Center, tray daemon, shortcuts, and Windows Firewall rules |
| **Windows (Standalone)** | `anox-app.exe` | Self-contained executable — automatically stages & starts the embedded `anox-host.exe` service if absent |
| **Windows (Portable ZIP)** | `Anox-Windows-Portable-v0.1.0.zip` | Both `anox-app.exe` and `anox-host.exe` side-by-side |
| **Android** | `anox-release.apk` | Signed ARM64 / universal APK (`minSdk 26`) |

---

## Features

<table>
<tr>
<td width="50%" valign="top">

### Precision Input
- **120 Hz zero-recomposition trackpad** with pointer acceleration and per-app sensitivity profiles
- **Natural kinetic scroll**, one-hand scroll rail, double-tap-and-drag, and optional mouse button bar (`L`/`MID`/`R`/`X1`/`X2`)
- **Semantic pinch zoom** (`PT_TOUCH` with `Ctrl+Wheel` fallback) & OS-level 3/4-finger chords
- **Edge-palm rejection**, desktop cursor edge-wrap, and calibrated gyroscope mouse

</td>
<td width="50%" valign="top">

### Control, Media & Clipboard
- **System-IME keyboard** with diffing commit bar, toggleable matte key deck, Windows Super key, `Nav`/`Fn`/`Num` modes, and multi-line `Draft` buffer
- **Windows SMTC media deck** with multi-player switcher, live timeline scrubber (`-10S`/`+10S`), browser tab buttons, and **CoreAudio per-app mixer**
- **Window & app launcher** extracting real `48×48` Windows app icons (`switch`/`maximize`/`close`/`launch`)
- **Two-way clipboard & files**: text, PNG/DIB images, and `CF_HDROP` file transfer with secret-format withholding

</td>
</tr>
<tr>
<td width="50%" valign="top">

### Security & Networking
- **P-256 ECDH → HKDF-SHA256 → AES-256-GCM** encrypted control (`47632/tcp`) and UDP input plane (`47633/udp`)
- **QR & pair-code onboarding** with SPKI host-key pinning, per-IP rate limiting, and Android Keystore trust tokens
- **mDNS (`_anox._udp.local.`)** auto-discovery, Tailscale transport detection, Wake-on-LAN (`WAKE`), and exponential auto-reconnect
- **Offline Bluetooth RFCOMM/SPP** fallback carrying the exact same E2E crypto framing

</td>
<td width="50%" valign="top">

### Split Desktop & Material Studio
- **Lightweight `anox-host.exe`** tray daemon (~6 MB memory) communicating over authenticated localhost IPC
- **Hardware-accelerated DX12/`wgpu` Control Center** (`anox-app.exe`) with supersampled splash mark, one-click phone **Disconnect**, and **Turn Off Daemon**
- **32 Android theme packs** + Material You, True Black OLED mode, 6 surface schools (`Glass`, `Solid`, `Soft`, `Brutal`, `Paper`, `Signal`), and 15 AGSL live shaders
- **Customizable macro decks** with OBS, VLC, Discord, Spotify, VS Code, Blender, and Slides presets

</td>
</tr>
</table>

---

## Architecture

```text
  Android (Kotlin + Jetpack Compose)                  Windows (Rust Workspace)
 ┌──────────────────────────────────┐               ┌───────────────────────────────────┐
 │  PadOpticalTrackingCanvas (120Hz)│── UDP :47633 ─▶│  anox-host (TIME_CRITICAL thread) │
 │  Keys · Media · Apps · Clip · Web│               │   ├─ SendInput / PT_TOUCH / Coalescer
 │  NsdManager + Keystore + CameraX │◀─ TCP :47632 ─│   ├─ SMTC · CoreAudio · Clipboard   │
 │  Bluetooth RFCOMM fallback       │  (AES-GCM E2E)│   └─ Tray Icon + Localhost IPC      │
 └──────────────────────────────────┘               └──────────────────┬────────────────┘
                                                                       │ authenticated IPC
                                                    ┌──────────────────▼────────────────┐
                                                    │  anox-app (DX12 / wgpu Dashboard) │
                                                    └───────────────────────────────────┘
```

| Channel | Port / Protocol | Purpose |
|---|---|---|
| **Control** | `47632/tcp` | Length-prefixed JSON frames (pairing, clipboard, media, SMTC/CoreAudio, apps, macros, power) |
| **Input** | `47633/udp` | Sealed binary fire-and-forget pointer deltas, scroll, clicks, and touch events |
| **Discovery** | `_anox._udp.local.` | Local mDNS host advertisement carrying host metadata & SPKI pin |
| **Offline** | Bluetooth RFCOMM | Fallback control + sealed input framing when Wi-Fi/LAN is unavailable |

---

## Build from Source

<details>
<summary><strong>Windows Host, Control Center & Installer (Rust 1.98 MSVC)</strong></summary>

Requires Windows with Visual Studio C++ Build Tools & Windows 10/11 SDK (`rc.exe` for icon/version resources). Toolchain is pinned via `server/rust-toolchain.toml`.

```powershell
cd server

# Build binaries in order so anox-app embeds anox-host and anox-setup embeds both
cargo build --release --bin anox-host
cargo build --release --bin anox-app
cargo build --release --bin anox-setup

# Lint & test workspace
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace

# Run manually
cargo run --bin anox-host              # tray daemon
cargo run --bin anox-app               # DX12 Control Center UI
cargo run --bin anox-host -- --headless --install-firewall
```

</details>

<details>
<summary><strong>Android Client (Kotlin / Jetpack Compose, compileSdk 37)</strong></summary>

Requires JDK 17+ (`JAVA_HOME`) and Android SDK configured in `android/local.properties`.

```powershell
cd android

.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease

adb install -r app\build\outputs\apk\debug\app-debug.apk
```

</details>

<details>
<summary><strong>Repository Documentation</strong></summary>

| Document | Contents |
|---|---|
| [`PLAN.md`](PLAN.md) | Architecture, protocol choices, and phase breakdown |
| [`HANDOFF.md`](HANDOFF.md) | Crate/module overview and build/launch recipes |
| [`docs/protocol.md`](docs/protocol.md) | Wire protocol frames and cryptographic specification |
| [`docs/design.md`](docs/design.md) | Surface design language, typography, and motion rules |
| [`docs/test-report.md`](docs/test-report.md) | Hardware verification, latency, and frame-time logs |

</details>
