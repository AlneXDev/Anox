# Feature Verification — Anox

Verified against a Windows host and an Android device (API 33) over wireless ADB.

## Host (Rust)

| Check | Result |
|---|---|
| `cargo clippy --workspace --all-targets -- -D warnings` | clean |
| `cargo test --workspace` | 75 passed, 0 failed (`anox_host` 16, `anox_input` 5, `anox_net` 28, `anox_platform` 26) |
| `cargo build --release --bin anox-host --bin anox-app` | succeeded |
| `cargo build --release --bin anox-setup` | succeeded |
| `cargo run -- --selftest` | drew a square, returned to origin with 1 px drift |
| Protocol handshake / bad pair code / `ping` | `hello_ack` v6, `pair_error`, `pong` |
| Unicode text injection | `insert_text` with CJK + emoji accepted (surrogate pairs) |
| Clipboard push -> request -> paste | ack, matching snapshot, Ctrl+V chord emitted |
| Macro `key + delay(250 ms) + text` | one `action_ack`, answered in 295 ms |
| Shell action, default host | refused with a clear message, nothing executed |
| Shell action, `--allow-shell` host | accepted, `ok=true` |
| Direct `launch` action | spawned the target executable, `ok=true` |
| Malformed action / unknown frame | connection closed cleanly by design |
| Sensitive clipboard formats | withheld (unit test) |

## Android Build

`.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease` succeeds cleanly (`lintVitalRelease` clean, R8-minified release APK).

## Device & Input Verification

| Surface | Verified |
|---|---|
| Pairing & Session | QR / pair-code / saved-device pairing verified; latency HUD reported 4-16 ms; active session Disconnect & DisconnectPeer verified |
| Pad | One-finger tap = left click; two-finger tap = right click; two-finger drag = scroll + kinetic fling; three-finger swipe = Win+Tab; three-finger tap = Win+S; long-press right click past 420 ms threshold; pinch `zoom` `begin`/`update`/`end`; edge-resting palm contact rejected |
| Keys | ASCII, CJK, and emoji committed through system IME; Ctrl + typed letter emitted clean chord with no phantom Shift; Fn layer emitted F1-F12; expandable matte key deck & Draft buffer verified |
| Clip & Files | Text copy/paste/scrollback, PNG/DIB image sync, and chunked two-way `CF_HDROP` file transfer verified with echo suppression |
| Deck | OBS, VLC, Discord, Spotify, VS Code, Blender, and Slides presets load, switch automatically via `foreground_app`, and persist edits |
| Media & Audio | Multi-session Windows SMTC switcher, seek scrubber (`-10S`/`+10S`), Play/Pause transport, `Browser tabs` controls, and retractable CoreAudio per-app mixer verified |
| Apps | `48x48` extracted Windows app icons (`CoInitializeEx` + `SHGetFileInfoW`), switch/maximize/close/launch, and fast icon-free daemon polling verified |
| Theme Engine & Appearance | Role derivation (WCAG + CIEDE2000), 32 theme packs + Material You, 6 surface styles + `GlassLookStyle` (`Glossy`/`Clear`/`Frosted`), 15 AGSL live looks, GPU backdrop blur (`0.25x` RenderEffect on API 31+), Gaussian shadows, `AnoxToastHost` specular shine, and Welcome Setup 3-step onboarding verified |

## Desktop Split Architecture & DX12 Control Center

| Check | Result |
|---|---|
| Architecture split (`anox-host` vs `anox-app`) | Removed GUI/QR crates from `anox-host.exe` with Win32 `tray-icon` + authenticated localhost JSON IPC bridge ([ipc.rs](../server/crates/anox-net/src/ipc.rs), [ipc_server.rs](../server/crates/anox-host/src/ipc_server.rs), [tray.rs](../server/crates/anox-host/src/tray.rs)). Dedicated `anox-app.exe` ([main.rs](../server/crates/anox-app/src/main.rs), [ipc_client.rs](../server/crates/anox-app/src/ipc_client.rs), [theme.rs](../server/crates/anox-app/src/theme.rs)) runs on hardware-accelerated DX12/`wgpu` with cached `256x256` 4x4-SSAA splash/logo textures, DisconnectPeer control, and Turn Off Daemon action. |
| Performance & UI verification | Virtualized Android `Apps` list (`9 ms` median GPU frame time in `Glass` scroll) and DX12 `wgpu` desktop dashboard verified across `Forest`, `Anox`, `Ocean`, and `Sunset` themes. |

## Known Limits

- Elevated (UAC) windows reject `SendInput` unless `anox-host` runs elevated; genuine Precision Touchpad injection requires a signed HID driver.
- Modifier chords hold ~30 ms so target apps reliably sample key combinations.
- Drag-ghost reorder and shared-element editor transitions remain optional polish items.
