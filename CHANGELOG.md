# Changelog

All notable changes to **Anox** are documented in this file.

## [0.2.6] - 2026-12-16

### Added
- **Adaptive Fast Screen Streaming (`StreamPacing`):** Automatically steps `Fast` screen streaming down under sustained latency (`>= 125 ms`) and restores full `Fast` pacing once link health recovers (`<= 60 ms` and `>= 15 fps`), displaying a subtle `Fast ↓` indicator while scaled back and deferring quality transitions mid-drag.

### Changed
- **Screen, Pad & Dock UI Polish:** Refined `ScreenSurface` controls with compact icon-based screen visibility and display-switcher actions, upgraded `PadSurfaceGuides` and `PadPointerOverlay` with an optical sensor dot matrix and quadrant reticle arcs, and updated the active bottom navigation dock tab to filled `Accent` / `OnAccent` styling.

### Fixed
- **Screen Stream Reliability & Drag Cleanup:** Kept `StreamMeter` FPS sampling active in fullscreen mode, added zero-dimension frame and `Bitmap.DENSITY_NONE` guards in `DesktopVideo`, re-keyed screen gesture `pointerInput` cleanly across monitor/mode/connection changes, and released held drags reliably on gesture cancellation.

### Performance
- **True Reduced-Resolution Wallpaper & Lower Idle Overhead:** Applied `CompositingStrategy.Offscreen` to `LiveBackgroundShaderSurface`'s scaled `shaderLayer` so AGSL shaders execute strictly at reduced offscreen resolution before upscaling, paused wallpaper motion on video surfaces (`Gamepad` and `Screen`), and switched pad button/label fade collectors to `collectLatest`.

## [0.2.5] - 2026-12-15

### Added
- **Flux Theme (Out-of-Box Default):** Introduced the **Flux** light aqua-cyan & lime fluid gradient theme across both Windows Control Center (`DesktopTheme::Flux`) and Android (`ThemePack.Flux`), paired with **Mesh** (`Normal` intensity) live wallpaper and cyan-to-lime gradient primary CTAs.
- **Liquid Marbled Anox Iconography:** Replaced monochrome branding with a continuous 4-stop marbled liquid **A** mark across Windows (transparent bare icon in `.ico`, window, taskbar, tray, and Control Center) and Android (white Light Alabaster launcher card + liquid emblem).
- **Android App Icon Theme Picker:** Added an **App icon** selector under **Settings → Appearance → Colours** with 10 white-card icon presets (`Flux`, `Mint`, `Teal`, `Blue`, `Indigo`, `Violet`, `Pink`, `Coral`, `Amber`, `Mono`) that apply cleanly on app exit (`onStop`) without interrupting theme browsing.
- **Windows Theme-Synced Icons:** `anox-app` window/taskbar/sidebar icons and `anox-host` system-tray icons dynamically update to match the active desktop theme.
- **Desktop Bento Redesign & Security Controls:** Redesigned Control Center Home into a clean Bento layout with streamlined Topbar, custom vector transport icons (`Prev` / `Play` / `Pause` / `Next`), expanded theme palettes (`Flux`, `Obsidian`, `Alabaster`, `Forest`, `Cobalt`), and enhanced host security controls.

### Fixed
- **Live Wallpaper Theme Sync & Pair Modal Blackout:** Fixed `LiveBackgroundShaderSurface` uniform/layer updates so switching theme packs updates the wallpaper and thumbnails synchronously on Frame 1, and removed stale full-resolution `srcLayer` caching in `GlassBackdrop` that caused the wallpaper to stay black after opening **Pair a PC** on paused tabs.
- **Theme-Switch Stability:** Stabilized `ThemePicker` pack row keys and removed mid-browse `<activity-alias>` switching so changing themes never closes the foreground Android activity or triggers launcher *"App is not available"* delays.

### Performance
- **Android Glass & Shader Optimization (Zero Visual Loss):** Moved `LiveBackgroundLayer` backdrop version reads strictly into the draw phase (`versionProvider`) to eliminate 12 Hz full-layer Compose recompositions, cached `ShaderBrush` per style/size, throttled `frostedLayer` Gaussian blur refreshes (~680 ms cadence + instant config updates), halved preview thumbnail shader resolution, and removed per-card offscreen `saveLayer` FBO passes and scroll-card blur shadows in `SurfaceDecoration`.

## [0.2.0] - 2026-12-15
- Initial `0.2.0` Windows Host, Control Center (`anox-app`), Installer (`anox-setup`), and Android remote app release with 120 Hz trackpad, gamepad, screen viewer, apps/media/clipboard decks, and encrypted pairing.

## [0.1.0] - 2026-12-08
- Initial public preview release.
