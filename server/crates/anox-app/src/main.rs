//! Anox — Minimalist Desktop Control Center & First-Run Welcome Setup (`eframe`/`egui`).
//!
//! Connects over authenticated localhost IPC to `anox-host.exe` so the tray daemon stays
//! tiny while the desktop UI opens cleanly on demand and frees 100% of GPU memory when closed.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::collections::HashMap;
use std::fs;
use std::os::windows::process::CommandExt;
use std::path::PathBuf;
use std::process::Command;
use std::time::{Duration, Instant};

use anyhow::Result;
use eframe::egui::{
    self, Align, Color32, CornerRadius, FontFamily, FontId, Frame, Layout, Margin, Pos2, Rect,
    RichText, Sense, Stroke, StrokeKind, Vec2, ViewportCommand,
};
use anox_net::ipc::DaemonCommand;

mod ipc_client;
mod theme;

use ipc_client::{DashboardBridge, LiveState, WorkerAction};
use theme::{
    DesktopTheme, NavIcon, Palette, WindowControlKind, accent_pill_button, animated_pill_switch,
    app_monogram_badge, apply_dark_theme, blend_color, build_app_icon_rgba, chrome_window_button,
    danger_pill_button, device_icon_badge, draw_glass_panel, file_ext_badge, glass_slider,
    group_action_row, group_info_row, group_toggle_row, hairline_divider, install_system_fonts,
    paint_anox_badge, paint_anox_logo, paint_anox_splash_mark, paint_aurora_backdrop,
    paint_check_icon, paint_live_link_visual, paint_nav_icon, paint_soft_glow,
    paint_speaker_icon, primary_pill_button, render_floating_toast, section_caption, semibold_font,
    status_chip, subtle_pill_button, with_alpha,
};

const CREATE_NO_WINDOW: u32 = 0x0800_0000;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum NavSection {
    Home,
    Overview,
    Media,
    DisplaysApps,
    DevicesInbox,
    Settings,
}

impl NavSection {
    const ALL: [Self; 6] = [
        Self::Home,
        Self::Overview,
        Self::Media,
        Self::DisplaysApps,
        Self::DevicesInbox,
        Self::Settings,
    ];

    fn title(self) -> &'static str {
        match self {
            Self::Home => "Home",
            Self::Overview => "Pairing",
            Self::Media => "Media",
            Self::DisplaysApps => "Displays",
            Self::DevicesInbox => "Devices",
            Self::Settings => "Settings",
        }
    }

    fn subtitle(self) -> &'static str {
        match self {
            Self::Home => "Live session, now playing & quick controls",
            Self::Overview => "Instant QR pairing, pair code & endpoints",
            Self::Media => "SMTC media players & per-app audio mixer",
            Self::DisplaysApps => "Multi-monitor cursor jump & app launcher",
            Self::DevicesInbox => "Trusted phones, file inbox & live events",
            Self::Settings => "Daemon startup, firewall rules & themes",
        }
    }

    fn icon(self) -> NavIcon {
        match self {
            Self::Home => NavIcon::Home,
            Self::Overview => NavIcon::Overview,
            Self::Media => NavIcon::Media,
            Self::DisplaysApps => NavIcon::Displays,
            Self::DevicesInbox => NavIcon::Devices,
            Self::Settings => NavIcon::Settings,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum WelcomeStep {
    Meet = 0,
    StyleSystem = 1,
    PairPhone = 2,
}

struct LaunchArgs {
    section: NavSection,
    force_welcome: bool,
    no_splash: bool,
}

fn parse_launch_args() -> LaunchArgs {
    let mut section = NavSection::Home;
    let mut force_welcome = false;
    let mut no_splash = false;
    let mut args = std::env::args().skip(1);
    while let Some(arg) = args.next() {
        if arg == "--welcome" {
            force_welcome = true;
        } else if arg == "--no-splash" {
            no_splash = true;
        } else if arg == "--section"
            && let Some(val) = args.next()
        {
            section = match val.to_lowercase().as_str() {
                "overview" | "pair" => NavSection::Overview,
                "media" => NavSection::Media,
                "displays" | "apps" => NavSection::DisplaysApps,
                "devices" | "inbox" => NavSection::DevicesInbox,
                "settings" | "theme" => NavSection::Settings,
                _ => NavSection::Home,
            };
        }
    }
    LaunchArgs {
        section,
        force_welcome,
        no_splash,
    }
}

fn app_state_dir() -> Option<PathBuf> {
    std::env::var_os("LOCALAPPDATA").map(|v| PathBuf::from(v).join("AnoxRemote"))
}

fn request_window_close(ctx: &egui::Context) {
    std::thread::spawn(|| {
        std::thread::sleep(Duration::from_millis(120));
        std::process::exit(0);
    });
    ctx.send_viewport_cmd(ViewportCommand::Close);
}

fn theme_file_path() -> Option<PathBuf> {
    app_state_dir().map(|d| d.join("desktop_theme.txt"))
}

fn welcome_done_path() -> Option<PathBuf> {
    app_state_dir().map(|d| d.join("welcome_done.txt"))
}

fn mark_welcome_done() {
    if let Some(p) = welcome_done_path() {
        if let Some(parent) = p.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let _ = fs::write(p, "done");
    }
}

fn main() -> Result<()> {
    let _instance_guard =
        match anox_platform::apps::acquire_single_instance("Local\\AnoxControlCenterSingleton") {
            Some(g) => g,
            None => {
                if anox_platform::apps::focus_existing_anox_app() {
                    return Ok(());
                }
                anox_platform::apps::reclaim_windowless_anox_app();
                match anox_platform::apps::acquire_single_instance(
                    "Local\\AnoxControlCenterSingleton",
                ) {
                    Some(g) => g,
                    None => {
                        let _ = anox_platform::apps::focus_existing_anox_app();
                        return Ok(());
                    }
                }
            }
        };

    let icon_rgba = build_app_icon_rgba();
    let app_icon = egui::IconData {
        rgba: icon_rgba,
        width: 32,
        height: 32,
    };

    let launch = parse_launch_args();

    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_title("Anox · Control Center")
            .with_inner_size([1080.0, 720.0])
            .with_min_inner_size([880.0, 600.0])
            .with_decorations(false)
            .with_resizable(true)
            .with_icon(app_icon),
        ..Default::default()
    };

    let res = eframe::run_native(
        "anox-app",
        options,
        Box::new(move |cc| Ok(Box::new(AnoxDashboardApp::new(cc, launch)))),
    )
    .map_err(|err| anyhow::anyhow!("anox-app exited with error: {err}"));
    drop(_instance_guard);
    if res.is_ok() {
        std::process::exit(0);
    }
    res
}

struct AnoxDashboardApp {
    bridge: DashboardBridge,
    section: NavSection,
    theme: DesktopTheme,
    theme_path: Option<PathBuf>,
    show_welcome: bool,
    welcome_step: WelcomeStep,
    show_splash: bool,
    splash_started: Instant,
    firewall_prompted: bool,
    rounded_applied: bool,
    is_maximized: bool,
    app_search: String,
    show_launcher_apps: bool,
    local_notice: Option<(String, bool, Instant)>,
    last_worker_notice_seq: u64,
    audio_override: HashMap<u32, (f32, Instant)>,
    seek_override: Option<(String, f32, Instant)>,
    confirm_logoff: bool,
    confirm_quit_daemon: bool,
}

impl AnoxDashboardApp {
    fn new(cc: &eframe::CreationContext<'_>, launch: LaunchArgs) -> Self {
        install_system_fonts(&cc.egui_ctx);

        let theme_path = theme_file_path();
        let theme = theme_path
            .as_deref()
            .and_then(|p| fs::read_to_string(p).ok())
            .map(|raw| DesktopTheme::from_id(&raw))
            .unwrap_or(DesktopTheme::Anox);
        apply_dark_theme(&cc.egui_ctx, theme.palette());

        let show_welcome =
            launch.force_welcome || !welcome_done_path().is_some_and(|p| p.exists());

        let bridge = DashboardBridge::spawn(cc.egui_ctx.clone());

        Self {
            bridge,
            section: launch.section,
            theme,
            theme_path,
            show_welcome,
            welcome_step: WelcomeStep::Meet,
            show_splash: !launch.no_splash,
            splash_started: Instant::now(),
            firewall_prompted: false,
            rounded_applied: false,
            is_maximized: false,
            app_search: String::new(),
            show_launcher_apps: false,
            local_notice: None,
            last_worker_notice_seq: 0,
            audio_override: HashMap::new(),
            seek_override: None,
            confirm_logoff: false,
            confirm_quit_daemon: false,
        }
    }

    fn set_notice(&mut self, msg: impl Into<String>, is_error: bool) {
        self.local_notice = Some((
            msg.into(),
            is_error,
            Instant::now() + Duration::from_millis(2400),
        ));
    }

    fn select_theme(&mut self, ctx: &egui::Context, next: DesktopTheme) {
        self.theme = next;
        apply_dark_theme(ctx, next.palette());
        if let Some(ref p) = self.theme_path {
            if let Some(parent) = p.parent() {
                let _ = fs::create_dir_all(parent);
            }
            let _ = fs::write(p, next.id());
        }
        self.set_notice(format!("{} theme applied", next.label()), false);
    }

    fn finish_welcome(&mut self) {
        mark_welcome_done();
        self.show_welcome = false;
        self.section = NavSection::Home;
    }
}

impl eframe::App for AnoxDashboardApp {
    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        if ctx.input(|i| i.viewport().close_requested()) {
            std::thread::spawn(|| {
                std::thread::sleep(Duration::from_millis(120));
                std::process::exit(0);
            });
        }
        if !self.rounded_applied {
            anox_platform::apps::round_own_windows();
            self.rounded_applied = true;
        }
        let snap = self.bridge.snapshot();

        if snap.status_seq != self.last_worker_notice_seq {
            self.last_worker_notice_seq = snap.status_seq;
            if let Some(n) = &snap.status_notice {
                self.local_notice = Some(n.clone());
            }
        }
        if let Some((_, _, until)) = &self.local_notice
            && Instant::now() >= *until
        {
            self.local_notice = None;
        }

        if let Some(vp_max) = ctx.input(|i| i.viewport().maximized) {
            self.is_maximized = vp_max;
        }
        if !snap.daemon_online {
            self.confirm_quit_daemon = false;
        }

        if !self.show_welcome && !ctx.egui_wants_keyboard_input() {
            ctx.input(|i| {
                let mut switched = false;
                if i.key_pressed(egui::Key::Num1) {
                    self.section = NavSection::Home;
                    switched = true;
                } else if i.key_pressed(egui::Key::Num2) {
                    self.section = NavSection::Overview;
                    switched = true;
                } else if i.key_pressed(egui::Key::Num3) {
                    self.section = NavSection::Media;
                    switched = true;
                } else if i.key_pressed(egui::Key::Num4) {
                    self.section = NavSection::DisplaysApps;
                    switched = true;
                } else if i.key_pressed(egui::Key::Num5) {
                    self.section = NavSection::DevicesInbox;
                    switched = true;
                } else if i.key_pressed(egui::Key::Num6) {
                    self.section = NavSection::Settings;
                    switched = true;
                }
                if switched {
                    self.confirm_logoff = false;
                    self.confirm_quit_daemon = false;
                }
            });
        }

        let p = self.theme.palette();

        egui::CentralPanel::default()
            .frame(Frame::new().fill(p.ground).inner_margin(Margin::ZERO))
            .show(ui, |ui| {
                let win_rect = ui.max_rect();
                paint_aurora_backdrop(ui.painter(), win_rect, p);

                if self.show_welcome {
                    self.render_welcome_flow(ui, &ctx, win_rect, p, &snap);
                } else {
                    self.render_shell(ui, &ctx, win_rect, p, &snap);
                }

                ui.painter().rect_stroke(
                    win_rect.shrink(0.5),
                    CornerRadius::ZERO,
                    Stroke::new(1.0, p.rim_subtle),
                    StrokeKind::Inside,
                );

                if let Some((msg, is_err, _)) = &self.local_notice {
                    render_floating_toast(ui, win_rect, p, msg, *is_err);
                }

                if self.show_splash {
                    self.render_splash_overlay(&ctx, win_rect, p);
                }
            });
    }
}

fn ease_out_cubic(t: f32) -> f32 {
    let x = 1.0 - t.clamp(0.0, 1.0);
    1.0 - x * x * x
}

fn ease_out_expo(t: f32) -> f32 {
    let x = 1.0 - t.clamp(0.0, 1.0);
    1.0 - x * x * x * x
}

fn unit_step(t: f32, start: f32, end: f32) -> f32 {
    ((t - start) / (end - start)).clamp(0.0, 1.0)
}

impl AnoxDashboardApp {
    fn render_splash_overlay(&mut self, ctx: &egui::Context, win_rect: Rect, p: Palette) {
        let elapsed = self.splash_started.elapsed().as_secs_f32();
        const TOTAL_SECS: f32 = 1.62;
        if elapsed >= TOTAL_SECS {
            self.show_splash = false;
            return;
        }
        ctx.request_repaint();

        let badge_fade = ease_out_cubic(unit_step(elapsed, 0.0, 0.22));
        let badge_scale = 0.78 + 0.22 * ease_out_cubic(unit_step(elapsed, 0.0, 0.28));
        let ribbon_t = ease_out_cubic(unit_step(elapsed, 0.10, 0.42));
        let wing_t = ease_out_cubic(unit_step(elapsed, 0.26, 0.52));
        let glint_x = -0.4 + 1.8 * ease_out_cubic(unit_step(elapsed, 0.26, 0.84));
        let word_t = ease_out_cubic(unit_step(elapsed, 0.32, 0.64));

        let logo_exit = ease_out_cubic(unit_step(elapsed, 1.12, 1.42));
        let veil_exit = ease_out_expo(unit_step(elapsed, 1.18, TOTAL_SECS));

        let veil_alpha = 1.0 - veil_exit;
        let mark_alpha = badge_fade * (1.0 - logo_exit);
        let mark_lift_y = -logo_exit * 14.0;
        let mark_scale = badge_scale * (1.0 + logo_exit * 0.04);

        egui::Area::new(egui::Id::unique("anox-splash-overlay"))
            .order(egui::Order::Foreground)
            .fixed_pos(win_rect.min)
            .show(ctx, |ui| {
                ui.set_min_size(win_rect.size());
                let (rect, resp) = ui.allocate_exact_size(win_rect.size(), Sense::click());
                if (resp.clicked()
                    || ctx.input(|i| {
                        i.key_pressed(egui::Key::Space)
                            || i.key_pressed(egui::Key::Enter)
                            || i.key_pressed(egui::Key::Escape)
                    }))
                    && elapsed < 1.18
                {
                    self.splash_started = Instant::now() - Duration::from_secs_f32(1.18);
                }

                // Pure translucent frosted theme veil (zero circular haze)
                let base_a = if p.is_light { 228.0 } else { 218.0 };
                let veil_col = Color32::from_rgba_unmultiplied(
                    p.ground.r(),
                    p.ground.g(),
                    p.ground.b(),
                    (base_a * veil_alpha) as u8,
                );
                let top_wash = Color32::from_rgba_unmultiplied(
                    p.accent.r(),
                    p.accent.g(),
                    p.accent.b(),
                    (14.0 * veil_alpha) as u8,
                );
                ui.painter().rect_filled(rect, CornerRadius::ZERO, veil_col);
                ui.painter().rect_filled(
                    Rect::from_min_max(rect.min, Pos2::new(rect.right(), rect.top() + rect.height() * 0.45)),
                    CornerRadius::ZERO,
                    top_wash,
                );

                // Floating box-free animated Anox emblem
                let center = rect.center() + Vec2::new(0.0, mark_lift_y - 14.0);
                let mark_size = 96.0 * mark_scale;
                let mark_rect = Rect::from_center_size(center, Vec2::splat(mark_size));
                paint_anox_splash_mark(
                    ui.painter(),
                    mark_rect,
                    ribbon_t,
                    wing_t,
                    glint_x,
                    mark_alpha,
                    p,
                );

                // Tracked ANOX wordmark gliding gently up below
                let word_alpha = word_t * (1.0 - logo_exit);
                if word_alpha > 0.01 {
                    let word_y = center.y + 52.0 + (1.0 - word_t) * 8.0;
                    let text_col = Color32::from_rgba_unmultiplied(
                        p.text_primary.r(),
                        p.text_primary.g(),
                        p.text_primary.b(),
                        (245.0 * word_alpha) as u8,
                    );
                    ui.painter().text(
                        Pos2::new(center.x, word_y),
                        egui::Align2::CENTER_CENTER,
                        "A  N  O  X",
                        semibold_font(13.5),
                        text_col,
                    );
                }

                ui.painter().rect_stroke(
                    rect.shrink(0.5),
                    CornerRadius::ZERO,
                    Stroke::new(1.0, p.rim_subtle),
                    StrokeKind::Inside,
                );
            });
    }
}

impl AnoxDashboardApp {
    fn render_shell(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        win_rect: Rect,
        p: Palette,
        snap: &LiveState,
    ) {
        ui.allocate_ui_with_layout(
            win_rect.size(),
            Layout::left_to_right(Align::Min),
            |ui| {
                let rail_rect = Rect::from_min_size(win_rect.min, Vec2::new(224.0, win_rect.height()));
                ui.painter().rect_filled(rail_rect, CornerRadius::ZERO, p.rail_bg);
                ui.painter().line_segment(
                    [
                        Pos2::new(rail_rect.right(), rail_rect.top()),
                        Pos2::new(rail_rect.right(), rail_rect.bottom()),
                    ],
                    Stroke::new(1.0, p.hairline),
                );

                ui.allocate_ui_with_layout(
                    rail_rect.size(),
                    Layout::top_down(Align::Min),
                    |ui| self.render_rail(ui, ctx, p, snap),
                );

                let work_w = (win_rect.width() - rail_rect.width()).max(320.0);
                ui.allocate_ui_with_layout(
                    Vec2::new(work_w, win_rect.height()),
                    Layout::top_down(Align::Min),
                    |ui| {
                        Frame::NONE
                            .inner_margin(Margin::symmetric(28, 20))
                            .show(ui, |ui| {
                                self.render_topbar(ui, ctx, p, snap);
                                ui.add_space(18.0);

                                egui::ScrollArea::vertical()
                                    .auto_shrink([false, false])
                                    .show(ui, |ui| {
                                        Frame::NONE
                                            .inner_margin(Margin {
                                                left: 0,
                                                right: 12,
                                                top: 0,
                                                bottom: 8,
                                            })
                                            .show(ui, |ui| {
                                                match self.section {
                                                    NavSection::Home => {
                                                        self.render_home(ui, ctx, p, snap);
                                                    }
                                                    NavSection::Overview => {
                                                        self.render_overview(ui, ctx, p, snap);
                                                    }
                                                    NavSection::Media => {
                                                        self.render_media_mixer(ui, p, snap);
                                                    }
                                                    NavSection::DisplaysApps => {
                                                        self.render_displays_apps(ui, p, snap);
                                                    }
                                                    NavSection::DevicesInbox => {
                                                        self.render_devices_inbox(ui, p, snap);
                                                    }
                                                    NavSection::Settings => {
                                                        self.render_settings(ui, ctx, p, snap);
                                                    }
                                                }
                                                ui.add_space(24.0);
                                            });
                                    });
                            });
                    },
                );
            },
        );
    }

    fn render_welcome_flow(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        win_rect: Rect,
        p: Palette,
        snap: &LiveState,
    ) {
        Frame::NONE
            .inner_margin(Margin::symmetric(28, 20))
            .show(ui, |ui| {
                ui.set_min_size(win_rect.size() - Vec2::new(56.0, 40.0));

                // Minimal Top Header Bar (Drag + Step Indicator + Skip + Window Controls)
                let header_resp = ui.horizontal(|ui| {
                    let (logo_rect, _) = ui.allocate_exact_size(Vec2::splat(26.0), Sense::hover());
                    paint_anox_badge(ui.painter(), logo_rect, 7, p);
                    ui.add_space(6.0);
                    ui.label(
                        RichText::new("Anox")
                            .font(semibold_font(14.5))
                            .color(p.text_primary),
                    );

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if chrome_window_button(ui, WindowControlKind::Close, p).clicked() {
                            request_window_close(ctx);
                        }
                        if chrome_window_button(ui, WindowControlKind::Minimize, p).clicked() {
                            ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
                        }
                        ui.add_space(10.0);
                        if subtle_pill_button(ui, "Skip setup", p).clicked() {
                            self.finish_welcome();
                        }
                    });
                });

                let drag_rect = Rect::from_min_max(
                    header_resp.response.rect.min,
                    Pos2::new(header_resp.response.rect.right() - 180.0, header_resp.response.rect.bottom()),
                );
                let drag = ui.interact(drag_rect, ui.make_persistent_id("welcome-drag"), Sense::drag());
                if drag.drag_started() {
                    ctx.send_viewport_cmd(ViewportCommand::StartDrag);
                }

                ui.add_space(18.0);

                // Quiet Step Dots
                ui.vertical_centered(|ui| {
                    ui.horizontal(|ui| {
                        let steps = [
                            (WelcomeStep::Meet, "1 · Welcome"),
                            (WelcomeStep::StyleSystem, "2 · Appearance & System"),
                            (WelcomeStep::PairPhone, "3 · Pair Phone"),
                        ];
                        let total_w = 420.0;
                        let pad = ((ui.available_width() - total_w) * 0.5).max(0.0);
                        ui.add_space(pad);
                        for (idx, (step, label)) in steps.into_iter().enumerate() {
                            if idx > 0 {
                                ui.add_space(6.0);
                            }
                            let active = self.welcome_step == step;
                            let passed = (step as usize) < (self.welcome_step as usize);
                            let pill_col = if active {
                                p.accent
                            } else if passed {
                                with_alpha(p.success, 34)
                            } else {
                                p.control_fill
                            };
                            let text_col = if active {
                                p.on_accent
                            } else if passed {
                                p.success
                            } else {
                                p.text_secondary
                            };
                            let resp = Frame::NONE
                                .fill(pill_col)
                                .corner_radius(CornerRadius::same(14))
                                .inner_margin(Margin::symmetric(12, 5))
                                .show(ui, |ui| {
                                    ui.label(RichText::new(label).font(semibold_font(11.5)).color(text_col));
                                });
                            if ui
                                .interact(
                                    resp.response.rect,
                                    ui.make_persistent_id(format!("wstep-{idx}")),
                                    Sense::click(),
                                )
                                .on_hover_cursor(egui::CursorIcon::PointingHand)
                                .clicked()
                            {
                                self.welcome_step = step;
                            }
                        }
                    });
                });

                ui.add_space(28.0);

                // Center Content Card (Max 780px width, top-down layout so columns wrap cleanly)
                let avail_w = ui.available_width();
                let max_w = 780.0f32.min(avail_w);
                let avail_h = (ui.available_height() - 16.0).max(200.0);
                let side_pad = ((avail_w - max_w) * 0.5).max(0.0);
                ui.horizontal(|ui| {
                    ui.add_space(side_pad);
                    ui.allocate_ui_with_layout(
                        Vec2::new(max_w, avail_h),
                        Layout::top_down(Align::Min),
                        |ui| {
                            ui.set_min_width(max_w);
                            ui.set_max_width(max_w);
                            egui::ScrollArea::vertical()
                                .id_salt("welcome-scroll")
                                .auto_shrink([false, true])
                                .show(ui, |ui| {
                                    Frame::NONE
                                        .inner_margin(Margin {
                                            left: 0,
                                            right: 10,
                                            top: 0,
                                            bottom: 10,
                                        })
                                        .show(ui, |ui| match self.welcome_step {
                                            WelcomeStep::Meet => self.render_welcome_step1(ui, p),
                                            WelcomeStep::StyleSystem => {
                                                self.render_welcome_step2(ui, ctx, p, snap);
                                            }
                                            WelcomeStep::PairPhone => {
                                                self.render_welcome_step3(ui, ctx, p, snap);
                                            }
                                        });
                                });
                        },
                    );
                });
            });
    }

    fn render_welcome_step1(&mut self, ui: &mut egui::Ui, p: Palette) {
        draw_glass_panel(ui, 22, true, p, Some(Margin::same(34)), |ui| {
            ui.vertical_centered(|ui| {
                let (badge_rect, _) = ui.allocate_exact_size(Vec2::splat(64.0), Sense::hover());
                paint_anox_badge(ui.painter(), badge_rect, 16, p);

                ui.add_space(18.0);
                ui.label(
                    RichText::new("Welcome to Anox")
                        .font(semibold_font(28.0))
                        .color(p.text_primary),
                );
                ui.add_space(6.0);
                ui.label(
                    RichText::new("Turn your phone into a silent, zero-latency trackpad, media console, and command deck for Windows.")
                        .size(14.0)
                        .color(p.text_secondary),
                );
                ui.add_space(26.0);
            });

            ui.columns(3, |cols| {
                let cards = [
                    ("120 Hz Trackpad", "Sub-frame pointer, pinch zoom & inertial scroll over UDP or Bluetooth."),
                    ("End-to-End Local", "Encrypted ECDH + AES-GCM link with password-manager clipboard shield."),
                    ("Studio & Apps", "Live media switcher, CoreAudio mixer, monitor jump & window control."),
                ];
                for (i, (title, desc)) in cards.into_iter().enumerate() {
                    cols[i].vertical(|ui| {
                        draw_glass_panel(ui, 16, false, p, Some(Margin::same(16)), |ui| {
                            ui.set_min_height(88.0);
                            ui.label(
                                RichText::new(title)
                                    .font(semibold_font(13.5))
                                    .color(p.text_primary),
                            );
                            ui.add_space(5.0);
                            ui.label(RichText::new(desc).size(11.5).color(p.text_secondary));
                        });
                    });
                }
            });

            ui.add_space(28.0);
            ui.vertical_centered(|ui| {
                if primary_pill_button(ui, "Get Started", p).clicked() {
                    self.welcome_step = WelcomeStep::StyleSystem;
                }
            });
        });
    }

    fn render_welcome_step2(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        draw_glass_panel(ui, 22, true, p, Some(Margin::same(28)), |ui| {
            ui.label(
                RichText::new("Choose your look & Windows setup")
                    .font(semibold_font(20.0))
                    .color(p.text_primary),
            );
            ui.add_space(4.0);
            ui.label(
                RichText::new("Select a minimal surface finish and configure background startup.")
                    .size(12.5)
                    .color(p.text_secondary),
            );
            ui.add_space(18.0);

            self.render_theme_cards(ui, ctx, p);
            ui.add_space(18.0);

            draw_glass_panel(ui, 16, false, p, Some(Margin::ZERO), |ui| {
                if group_toggle_row(
                    ui,
                    "wel-autostart",
                    "Start Anox silently with Windows",
                    "Runs the lightweight 6 MB tray daemon on login without opening this window",
                    snap.autostart_enabled,
                    p,
                ) {
                    self.bridge
                        .send(WorkerAction::SetAutostart(!snap.autostart_enabled));
                }
                hairline_divider(ui, 20.0, p);
                let ctrl_port = snap.daemon.as_ref().map(|d| d.control_port).unwrap_or(47632);
                group_action_row(
                    ui,
                    "Windows Firewall",
                    &format!("Allow inbound phone traffic on TCP :{ctrl_port} and UDP :{}", ctrl_port + 1),
                    if self.firewall_prompted {
                        "Prompted ✓"
                    } else {
                        "Allow Access"
                    },
                    p,
                    || match install_firewall_uac(ctrl_port) {
                        Ok(()) => {
                            self.firewall_prompted = true;
                            self.set_notice("Firewall prompt opened", false);
                        }
                        Err(err) => self.set_notice(err, true),
                    },
                );
            });

            ui.add_space(22.0);
            ui.horizontal(|ui| {
                if subtle_pill_button(ui, "Back", p).clicked() {
                    self.welcome_step = WelcomeStep::Meet;
                }
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if primary_pill_button(ui, "Continue to Pairing", p).clicked() {
                        if !snap.daemon_online {
                            self.bridge.send(WorkerAction::StartOrEnsureDaemon);
                        }
                        self.welcome_step = WelcomeStep::PairPhone;
                    }
                });
            });
        });
    }

    fn render_welcome_step3(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        draw_glass_panel(ui, 22, true, p, Some(Margin::same(28)), |ui| {
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Pair your Android phone")
                            .font(semibold_font(20.0))
                            .color(p.text_primary),
                    );
                    ui.label(
                        RichText::new("Scan the QR code in the Anox mobile app or enter the 6-character code.")
                            .size(12.5)
                            .color(p.text_secondary),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let connected_ip = snap.daemon.as_ref().and_then(|d| d.connected_peer.as_deref());
                    let badge_col = if connected_ip.is_some() {
                        p.success
                    } else if snap.daemon_online {
                        p.accent
                    } else {
                        p.text_tertiary
                    };
                    let badge_txt = match (connected_ip, snap.daemon_online) {
                        (Some(ip), _) => format!("Connected · {ip}"),
                        (None, true) => "Listening for phone…".to_string(),
                        (None, false) => "Starting host…".to_string(),
                    };
                    Frame::NONE
                        .fill(with_alpha(badge_col, 24))
                        .corner_radius(CornerRadius::same(14))
                        .inner_margin(Margin::symmetric(12, 6))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                let (r, _) = ui.allocate_exact_size(Vec2::splat(7.0), Sense::hover());
                                ui.painter().circle_filled(r.center(), 3.0, badge_col);
                                ui.label(RichText::new(badge_txt).font(semibold_font(11.5)).color(badge_col));
                            });
                        });
                });
            });

            ui.add_space(20.0);

            if let Some(d) = snap.daemon.as_ref() {
                ui.columns(2, |cols| {
                    cols[0].vertical_centered(|ui| {
                        self.render_qr_card(ui, &snap.qr_modules, 196.0, p);
                    });

                    cols[1].vertical(|ui| {
                        draw_glass_panel(ui, 16, false, p, Some(Margin::same(18)), |ui| {
                            ui.label(RichText::new("Manual pair code").size(11.5).color(p.text_secondary));
                            ui.add_space(4.0);
                            ui.label(
                                RichText::new(&d.pair_code)
                                    .font(FontId::new(28.0, FontFamily::Monospace))
                                    .color(p.text_primary)
                                    .strong(),
                            );
                            ui.add_space(10.0);
                            ui.horizontal(|ui| {
                                if subtle_pill_button(ui, "Copy Code", p).clicked() {
                                    ctx.copy_text(d.pair_code.clone());
                                    self.set_notice("Pair code copied", false);
                                }
                                if subtle_pill_button(ui, "Copy Link", p).clicked() {
                                    ctx.copy_text(d.pair_uri.clone());
                                    self.set_notice("Pair link copied", false);
                                }
                            });
                        });
                        ui.add_space(12.0);
                        draw_glass_panel(ui, 16, false, p, Some(Margin::same(16)), |ui| {
                            ui.label(RichText::new("1. Open Anox on your phone").size(12.0).color(p.text_secondary));
                            ui.add_space(3.0);
                            ui.label(RichText::new("2. Tap Pair Host and scan the QR").size(12.0).color(p.text_secondary));
                            ui.add_space(3.0);
                            ui.label(RichText::new(format!("3. Or enter {} + code", d.lan_ip)).size(12.0).color(p.text_secondary));
                        });
                    });
                });
            } else {
                ui.vertical_centered(|ui| {
                    ui.add_space(24.0);
                    ui.label(RichText::new("Starting background host…").size(13.0).color(p.text_secondary));
                    ui.add_space(10.0);
                    if subtle_pill_button(ui, "Retry Start", p).clicked() {
                        self.bridge.send(WorkerAction::StartOrEnsureDaemon);
                    }
                    ui.add_space(24.0);
                });
            }

            ui.add_space(24.0);
            ui.horizontal(|ui| {
                if subtle_pill_button(ui, "Back", p).clicked() {
                    self.welcome_step = WelcomeStep::StyleSystem;
                }
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let is_paired = snap.daemon.as_ref().is_some_and(|d| d.connected_peer.is_some());
                    let cta = if is_paired {
                        "Launch Control Center"
                    } else {
                        "Finish Setup"
                    };
                    if primary_pill_button(ui, cta, p).clicked() {
                        self.finish_welcome();
                    }
                });
            });
        });
    }

    fn render_rail(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        Frame::NONE.inner_margin(Margin::symmetric(16, 20)).show(ui, |ui| {
            // Minimal Brand Lockup
            let brand_resp = ui.horizontal(|ui| {
                let (logo_rect, _) = ui.allocate_exact_size(Vec2::splat(28.0), Sense::hover());
                paint_anox_badge(ui.painter(), logo_rect, 7, p);

                ui.add_space(8.0);
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new("Anox")
                            .font(semibold_font(15.5))
                            .color(p.text_primary),
                    );
                    let peer = snap.daemon.as_ref().and_then(|d| d.connected_peer.as_deref());
                    let (status_lbl, status_col) = match (snap.daemon_online, peer) {
                        (false, _) => ("Offline", p.danger),
                        (true, Some(_)) => ("Connected", p.success),
                        (true, None) => ("Ready", p.text_tertiary),
                    };
                    ui.horizontal(|ui| {
                        let (r, _) = ui.allocate_exact_size(Vec2::splat(6.0), Sense::hover());
                        ui.painter().circle_filled(r.center(), 2.6, status_col);
                        ui.label(RichText::new(status_lbl).size(11.0).color(p.text_tertiary));
                    });
                });
            });
            let brand_drag = ui.interact(
                brand_resp.response.rect,
                ui.make_persistent_id("rail-brand-drag"),
                Sense::drag(),
            );
            if brand_drag.drag_started() {
                ctx.send_viewport_cmd(ViewportCommand::StartDrag);
            }

            ui.add_space(26.0);

            let trusted_n = snap.daemon.as_ref().map(|d| d.trusted_ids.len()).unwrap_or(0);
            let players_n = snap.media.sessions.len();
            let displays_n = snap.monitors.len();

            for sec in NavSection::ALL {
                if sec == NavSection::Settings {
                    ui.add_space(6.0);
                    hairline_divider(ui, 6.0, p);
                    ui.add_space(8.0);
                }
                let active = self.section == sec;
                let badge = match sec {
                    NavSection::Media if players_n > 0 => Some(format!("{players_n}")),
                    NavSection::DisplaysApps if displays_n > 1 => Some(format!("{displays_n}")),
                    NavSection::DevicesInbox if trusted_n > 0 => Some(format!("{trusted_n}")),
                    _ => None,
                };

                let (row_rect, resp) = ui.allocate_exact_size(
                    Vec2::new(ui.available_width(), 38.0),
                    Sense::click(),
                );
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                let hov_t = ui.ctx().animate_bool_with_time(
                    ui.make_persistent_id(format!("nav-hov-{}", sec.title())),
                    resp.hovered(),
                    0.10,
                );
                let bg = if active {
                    if p.is_light {
                        with_alpha(p.accent, 16)
                    } else {
                        with_alpha(p.accent, 24)
                    }
                } else if hov_t > 0.02 {
                    with_alpha(p.control_fill, (hov_t * 165.0) as u8)
                } else {
                    Color32::TRANSPARENT
                };
                if bg != Color32::TRANSPARENT {
                    ui.painter().rect_filled(row_rect, CornerRadius::same(10), bg);
                    if active {
                        ui.painter().rect_stroke(
                            row_rect,
                            CornerRadius::same(10),
                            Stroke::new(1.0, with_alpha(p.accent, 42)),
                            StrokeKind::Inside,
                        );
                        let indicator = Rect::from_center_size(
                            Pos2::new(row_rect.left() + 4.5, row_rect.center().y),
                            Vec2::new(3.0, 18.0),
                        );
                        ui.painter()
                            .rect_filled(indicator, CornerRadius::same(2), p.accent);
                    }
                }

                let fg = if active || resp.hovered() {
                    p.text_primary
                } else {
                    p.text_secondary
                };
                let icon_col = if active { p.accent } else { p.text_tertiary };

                let icon_rect = Rect::from_center_size(
                    Pos2::new(row_rect.left() + 20.0, row_rect.center().y),
                    Vec2::splat(15.0),
                );
                paint_nav_icon(ui.painter(), icon_rect, sec.icon(), icon_col);

                ui.painter().text(
                    Pos2::new(row_rect.left() + 40.0, row_rect.center().y),
                    egui::Align2::LEFT_CENTER,
                    sec.title(),
                    if active {
                        semibold_font(13.0)
                    } else {
                        FontId::proportional(13.0)
                    },
                    fg,
                );

                if let Some(b) = badge {
                    let pill_w = if b.len() >= 3 { 28.0 } else { 22.0 };
                    let pill = Rect::from_center_size(
                        Pos2::new(row_rect.right() - (pill_w * 0.5 + 7.0), row_rect.center().y),
                        Vec2::new(pill_w, 18.0),
                    );
                    ui.painter().rect_filled(
                        pill,
                        CornerRadius::same(9),
                        if active {
                            with_alpha(p.accent, 34)
                        } else {
                            p.control_fill
                        },
                    );
                    ui.painter().text(
                        pill.center(),
                        egui::Align2::CENTER_CENTER,
                        b,
                        semibold_font(10.0),
                        if active { p.accent } else { p.text_secondary },
                    );
                }

                if resp.clicked() {
                    self.section = sec;
                    self.confirm_logoff = false;
                    self.confirm_quit_daemon = false;
                }
                ui.add_space(3.0);
            }

            // Structured Daemon Footer Card
            let spacer = (ui.available_height() - 88.0).max(12.0);
            ui.add_space(spacer);

            draw_glass_panel(ui, 12, false, p, Some(Margin::same(12)), |ui| {
                ui.horizontal(|ui| {
                    let (dot_r, _) = ui.allocate_exact_size(Vec2::splat(8.0), Sense::hover());
                    let dot_c = if snap.daemon_online { p.success } else { p.danger };
                    ui.painter().circle_filled(dot_r.center(), 3.2, dot_c);
                    ui.label(
                        RichText::new(if snap.daemon_online {
                            "Host Active"
                        } else {
                            "Host Offline"
                        })
                        .font(semibold_font(11.5))
                        .color(p.text_primary),
                    );
                });
                ui.add_space(8.0);
                if !snap.daemon_online {
                    if primary_pill_button(ui, "Start Host", p).clicked() {
                        self.bridge.send(WorkerAction::StartOrEnsureDaemon);
                    }
                } else if !self.confirm_quit_daemon {
                    ui.horizontal(|ui| {
                        if subtle_pill_button(ui, "Refresh", p).clicked() {
                            self.bridge.send(WorkerAction::RefreshAll);
                            self.set_notice("Refreshed host & media state", false);
                        }
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if danger_pill_button(ui, "Off", p).clicked() {
                                self.confirm_quit_daemon = true;
                            }
                        });
                    });
                } else {
                    ui.horizontal(|ui| {
                        if danger_pill_button(ui, "Turn Off", p).clicked() {
                            self.confirm_quit_daemon = false;
                            if self.bridge.send_shutdown_sync() {
                                self.set_notice("Daemon turned off", false);
                            } else {
                                self.set_notice("Daemon is already offline", false);
                            }
                            self.bridge.send(WorkerAction::RefreshAll);
                        }
                        if subtle_pill_button(ui, "Cancel", p).clicked() {
                            self.confirm_quit_daemon = false;
                        }
                    });
                }
            });
        });
    }

    fn render_topbar(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        let (title_rect, controls_rect) = ui.horizontal(|ui| {
            let title_rect = ui
                .vertical(|ui| {
                    ui.label(
                        RichText::new(self.section.title())
                            .font(semibold_font(21.0))
                            .color(p.text_primary),
                    );
                    ui.label(
                        RichText::new(self.section.subtitle())
                            .size(11.5)
                            .color(p.text_secondary),
                    );
                })
                .response
                .rect;

            let controls_rect = ui
                .with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if chrome_window_button(ui, WindowControlKind::Close, p)
                        .on_hover_text("Close Control Center (host stays in tray)")
                        .clicked()
                    {
                        request_window_close(ctx);
                    }
                    let max_kind = if self.is_maximized {
                        WindowControlKind::Restore
                    } else {
                        WindowControlKind::Maximize
                    };
                    if chrome_window_button(ui, max_kind, p)
                        .on_hover_text("Maximize / Restore")
                        .clicked()
                    {
                        self.is_maximized = !self.is_maximized;
                        ctx.send_viewport_cmd(ViewportCommand::Maximized(self.is_maximized));
                    }
                    if chrome_window_button(ui, WindowControlKind::Minimize, p)
                        .on_hover_text("Minimize")
                        .clicked()
                    {
                        ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
                    }

                    ui.add_space(10.0);

                    let peer = snap.daemon.as_ref().and_then(|d| d.connected_peer.as_deref());
                    let (chip_txt, chip_col) = match (&snap.daemon, snap.daemon_online, peer) {
                        (_, false, _) => ("Host Offline".to_string(), p.danger),
                        (Some(d), true, Some(ip)) => (
                            format!("Paired · {ip} · {}", format_duration(d.uptime_secs)),
                            p.success,
                        ),
                        (Some(d), true, None) => (
                            format!("Ready · {}", d.lan_ip),
                            p.text_secondary,
                        ),
                        (None, true, _) => ("Ready".to_string(), p.text_secondary),
                    };

                    Frame::NONE
                        .fill(if peer.is_some() || !snap.daemon_online {
                            with_alpha(chip_col, 22)
                        } else {
                            p.control_fill
                        })
                        .corner_radius(CornerRadius::same(14))
                        .inner_margin(Margin::symmetric(12, 5))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                let (r, _) = ui.allocate_exact_size(Vec2::splat(6.0), Sense::hover());
                                let dot_col = if peer.is_some() || !snap.daemon_online {
                                    chip_col
                                } else {
                                    p.success
                                };
                                ui.painter().circle_filled(r.center(), 2.8, dot_col);
                                ui.label(
                                    RichText::new(chip_txt)
                                        .font(semibold_font(11.5))
                                        .color(chip_col),
                                );
                            });
                        });

                    ui.add_space(6.0);
                    let theme_pill = Frame::NONE
                        .fill(p.control_fill)
                        .stroke(Stroke::new(1.0, p.rim_subtle))
                        .corner_radius(CornerRadius::same(14))
                        .inner_margin(Margin::symmetric(10, 5))
                        .show(ui, |ui| {
                            ui.horizontal(|ui| {
                                let (tr, _) = ui.allocate_exact_size(Vec2::splat(7.0), Sense::hover());
                                ui.painter().circle_filled(tr.center(), 3.2, p.accent);
                                ui.label(
                                    RichText::new(self.theme.label())
                                        .font(semibold_font(11.0))
                                        .color(p.text_secondary),
                                );
                            });
                        });
                    if ui
                        .interact(
                            theme_pill.response.rect,
                            ui.make_persistent_id("topbar-theme-cycle"),
                            Sense::click(),
                        )
                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                        .on_hover_text("Switch theme")
                        .clicked()
                    {
                        self.select_theme(ctx, self.theme.next());
                    }
                })
                .response
                .rect;
            (title_rect, controls_rect)
        })
        .inner;

        let drag_rect = Rect::from_min_max(
            title_rect.min,
            Pos2::new(
                controls_rect.left() - 6.0,
                controls_rect.max.y.max(title_rect.max.y),
            ),
        );
        let drag = ui.interact(
            drag_rect,
            ui.make_persistent_id("topbar-drag"),
            Sense::click_and_drag(),
        );
        if drag.drag_started() {
            ctx.send_viewport_cmd(ViewportCommand::StartDrag);
        }
        if drag.double_clicked() {
            self.is_maximized = !self.is_maximized;
            ctx.send_viewport_cmd(ViewportCommand::Maximized(self.is_maximized));
        }
        ui.add_space(10.0);
        hairline_divider(ui, 0.0, p);
    }

    fn render_home(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        let daemon = snap.daemon.as_ref();
        let peer_ip = daemon.and_then(|d| d.connected_peer.as_deref());

        // Hero Landing Stage: editorial copy + primary actions on the left, prominent live QR/link card on the right
        draw_glass_panel(ui, 22, true, p, Some(Margin::same(24)), |ui| {
            let total_w = ui.available_width();
            let right_w = 224.0f32.min((total_w * 0.36).max(196.0));
            let left_w = (total_w - right_w - 24.0).max(260.0);

            ui.horizontal(|ui| {
                ui.allocate_ui_with_layout(
                    Vec2::new(left_w, 0.0),
                    Layout::top_down(Align::Min),
                    |ui| {
                        ui.set_min_height(244.0);
                        ui.add_space(16.0);
                        let (chip_txt, headline, accent_col, subline) =
                            match (snap.daemon_online, daemon, peer_ip) {
                                (true, Some(_), Some(ip)) => (
                                    "CONNECTED",
                                    format!("Paired with {ip}"),
                                    p.success,
                                    "Low-latency 120 Hz trackpad, Windows media console, and encrypted clipboard sync are live.".to_string(),
                                ),
                                (true, Some(_), None) => (
                                    "READY TO PAIR",
                                    "Your PC, ready for Anox.".to_string(),
                                    p.accent,
                                    "Scan with the Anox Android app for a silent 120 Hz trackpad, per-app mixer, and command deck.".to_string(),
                                ),
                                (true, None, _) => (
                                    "STARTING",
                                    "Connecting to local host…".to_string(),
                                    p.text_secondary,
                                    "Reading local daemon endpoints and trusted device keys.".to_string(),
                                ),
                                (false, _, _) => (
                                    "OFFLINE",
                                    "Background host is paused.".to_string(),
                                    p.danger,
                                    "Start the lightweight Anox tray daemon to accept phone connections and input.".to_string(),
                                ),
                            };

                        ui.horizontal(|ui| {
                            status_chip(ui, chip_txt, accent_col);
                            ui.add_space(4.0);
                            let cap_tag = if daemon.is_some_and(|d| d.vigem_available) {
                                "120 Hz · Xbox ViGEm · Screen"
                            } else {
                                "120 Hz · Gamepad · Screen"
                            };
                            ui.label(
                                RichText::new(cap_tag)
                                    .size(11.0)
                                    .color(p.text_tertiary),
                            );
                        });

                        ui.add_space(14.0);
                        ui.label(
                            RichText::new(headline)
                                .font(semibold_font(25.0))
                                .color(p.text_primary),
                        );
                        ui.add_space(8.0);
                        ui.label(
                            RichText::new(subline)
                                .size(13.0)
                                .color(p.text_secondary),
                        );

                        ui.add_space(26.0);
                        ui.horizontal_wrapped(|ui| {
                            if !snap.daemon_online {
                                if primary_pill_button(ui, "Start Host", p).clicked() {
                                    self.bridge.send(WorkerAction::StartOrEnsureDaemon);
                                }
                                if subtle_pill_button(ui, "Settings", p).clicked() {
                                    self.section = NavSection::Settings;
                                }
                            } else {
                                if primary_pill_button(
                                    ui,
                                    if peer_ip.is_some() {
                                        "Pair QR"
                                    } else {
                                        "Open Pairing"
                                    },
                                    p,
                                )
                                .clicked()
                                {
                                    self.section = NavSection::Overview;
                                }
                                if let Some(ip) = peer_ip {
                                    if subtle_pill_button(ui, "Devices", p).clicked() {
                                        self.section = NavSection::DevicesInbox;
                                    }
                                    if danger_pill_button(ui, "Disconnect", p).clicked() {
                                        self.bridge.send(WorkerAction::DaemonCmd(
                                            DaemonCommand::DisconnectPeer,
                                        ));
                                        self.set_notice(format!("Disconnecting {ip}"), false);
                                    }
                                } else if let Some(d) = daemon
                                    && subtle_pill_button(
                                        ui,
                                        &format!("Copy {}", d.pair_code),
                                        p,
                                    )
                                    .clicked()
                                {
                                    ctx.copy_text(d.pair_code.clone());
                                    self.set_notice("Pair code copied", false);
                                }
                                if subtle_pill_button(ui, "Turn Off", p).clicked() {
                                    if self.bridge.send_shutdown_sync() {
                                        self.set_notice("Daemon turned off", false);
                                    } else {
                                        self.set_notice("Daemon is already offline", false);
                                    }
                                    self.bridge.send(WorkerAction::RefreshAll);
                                }
                            }
                        });
                    },
                );

                ui.add_space(24.0);

                // Right-hand Hero Visual Stage (Tight, crisp 176px QR when unpaired; Live Link when paired)
                let stage_fill = if p.is_light {
                    p.control_fill
                } else {
                    with_alpha(p.control_fill, 110)
                };
                let stage_resp = Frame::NONE
                    .fill(stage_fill)
                    .stroke(Stroke::new(
                        1.0,
                        if peer_ip.is_some() {
                            with_alpha(p.success, 75)
                        } else {
                            p.rim_subtle
                        },
                    ))
                    .corner_radius(CornerRadius::same(18))
                    .inner_margin(Margin::symmetric(14, 14))
                    .show(ui, |ui| {
                        ui.set_min_size(Vec2::new(right_w - 28.0, 216.0));
                        ui.vertical_centered(|ui| {
                            if let (true, Some(d), None) = (snap.daemon_online, daemon, peer_ip) {
                                let qr_sz = (right_w - 48.0).clamp(150.0, 176.0);
                                self.render_qr_card(ui, &snap.qr_modules, qr_sz, p);
                                ui.add_space(10.0);
                                Frame::NONE
                                    .fill(if p.is_light {
                                        p.glass_fill
                                    } else {
                                        with_alpha(p.ground, 200)
                                    })
                                    .stroke(Stroke::new(1.0, p.rim_subtle))
                                    .corner_radius(CornerRadius::same(8))
                                    .inner_margin(Margin::symmetric(10, 4))
                                    .show(ui, |ui| {
                                        ui.label(
                                            RichText::new(&d.pair_code)
                                                .font(FontId::new(13.5, FontFamily::Monospace))
                                                .color(p.text_primary)
                                                .strong(),
                                        );
                                    });
                                ui.add_space(3.0);
                                ui.label(
                                    RichText::new(format!("{}:{}", d.lan_ip, d.control_port))
                                        .size(10.5)
                                        .color(p.text_tertiary),
                                );
                            } else {
                                let connected = snap.daemon_online && peer_ip.is_some();
                                let pulse = if connected {
                                    ctx.request_repaint_after(Duration::from_millis(33));
                                    ((self.splash_started.elapsed().as_secs_f32() * 0.75) % 1.0)
                                        .clamp(0.0, 1.0)
                                } else {
                                    0.0
                                };
                                ui.add_space(12.0);
                                let (vis_rect, _) = ui.allocate_exact_size(
                                    Vec2::new(right_w - 36.0, 134.0),
                                    Sense::hover(),
                                );
                                paint_live_link_visual(ui.painter(), vis_rect, connected, pulse, p);
                                ui.add_space(12.0);
                                let (title, sub) = match (snap.daemon_online, daemon, peer_ip) {
                                    (true, Some(d), Some(_)) => (
                                        "Encrypted Link Active".to_string(),
                                        format!(
                                            "UDP :{} · Uptime {}",
                                            d.input_port,
                                            format_duration(d.uptime_secs)
                                        ),
                                    ),
                                    (true, None, _) => (
                                        "Connecting…".to_string(),
                                        "Probing local host".to_string(),
                                    ),
                                    _ => (
                                        "Host Offline".to_string(),
                                        "Start host to pair".to_string(),
                                    ),
                                };
                                ui.label(
                                    RichText::new(title)
                                        .font(semibold_font(13.5))
                                        .color(if connected { p.success } else { p.text_primary }),
                                );
                                ui.label(
                                    RichText::new(sub)
                                        .size(11.0)
                                        .color(p.text_tertiary),
                                );
                            }
                        });
                    });
                if snap.daemon_online
                    && ui
                        .interact(
                            stage_resp.response.rect,
                            ui.make_persistent_id("home-hero-stage"),
                            Sense::click(),
                        )
                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                        .on_hover_text("Open Pairing")
                        .clicked()
                {
                    self.section = NavSection::Overview;
                }
            });
        });

        ui.add_space(18.0);

        // Curated 3-Card Bento Grid (fits cleanly above the fold on 1080x720)
        ui.columns(3, |cols| {
            // Card 1: Now Playing & Quick Transport
            cols[0].vertical(|ui| {
                draw_glass_panel(ui, 18, false, p, Some(Margin::same(18)), |ui| {
                    ui.set_min_height(190.0);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Now Playing")
                                .font(semibold_font(13.5))
                                .color(p.text_primary),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if let Some(sel) = snap.media.selected.as_ref() {
                                let col = if sel.playing { p.success } else { p.text_tertiary };
                                status_chip(ui, if sel.playing { "PLAYING" } else { "PAUSED" }, col);
                            } else {
                                status_chip(ui, "IDLE", p.text_tertiary);
                            }
                        });
                    });

                    ui.add_space(12.0);

                    if let Some(sel) = snap.media.selected.as_ref() {
                        let title = if sel.title.is_empty() {
                            friendly_app_label(&sel.app).to_string()
                        } else {
                            truncate(&sel.title, 26)
                        };
                        let meta = if sel.artist.is_empty() {
                            friendly_app_label(&sel.app).to_string()
                        } else {
                            format!(
                                "{} · {}",
                                truncate(&sel.artist, 18),
                                friendly_app_label(&sel.app)
                            )
                        };
                        ui.label(
                            RichText::new(title)
                                .font(semibold_font(15.0))
                                .color(p.text_primary),
                        );
                        ui.add_space(3.0);
                        ui.label(RichText::new(meta).size(12.0).color(p.text_secondary));
                        if sel.duration_ms > 0 {
                            ui.add_space(10.0);
                            let frac = (sel.position_ms as f32 / sel.duration_ms.max(1) as f32)
                                .clamp(0.0, 1.0);
                            let (bar_r, _) = ui.allocate_exact_size(
                                Vec2::new(ui.available_width(), 3.0),
                                Sense::hover(),
                            );
                            ui.painter().rect_filled(
                                bar_r,
                                CornerRadius::same(2),
                                p.control_fill,
                            );
                            let fill_w = (bar_r.width() * frac).max(if frac > 0.0 { 4.0 } else { 0.0 });
                            if fill_w > 0.0 {
                                ui.painter().rect_filled(
                                    Rect::from_min_size(bar_r.min, Vec2::new(fill_w, bar_r.height())),
                                    CornerRadius::same(2),
                                    p.accent,
                                );
                            }
                            ui.add_space(13.0);
                        } else {
                            ui.add_space(26.0);
                        }
                        let tid = Some(sel.id.clone());
                        ui.horizontal(|ui| {
                            if subtle_pill_button(ui, "Prev", p).clicked() {
                                self.bridge.send(WorkerAction::MediaTransport {
                                    cmd: "prev".into(),
                                    target_id: tid.clone(),
                                });
                            }
                            let play_lbl = if sel.playing { "Pause" } else { "Play" };
                            if primary_pill_button(ui, play_lbl, p).clicked() {
                                self.bridge.send(WorkerAction::MediaTransport {
                                    cmd: "play_pause".into(),
                                    target_id: tid.clone(),
                                });
                            }
                            if subtle_pill_button(ui, "Next", p).clicked() {
                                self.bridge.send(WorkerAction::MediaTransport {
                                    cmd: "next".into(),
                                    target_id: tid,
                                });
                            }
                        });
                    } else {
                        ui.label(
                            RichText::new("No active media")
                                .font(semibold_font(14.5))
                                .color(p.text_primary),
                        );
                        ui.add_space(4.0);
                        ui.label(
                            RichText::new("Play music or video on Windows to control tracks and per-app audio.")
                                .size(12.0)
                                .color(p.text_secondary),
                        );
                        ui.add_space(22.0);
                        if subtle_pill_button(ui, "Open Mixer →", p).clicked() {
                            self.section = NavSection::Media;
                        }
                    }
                });
            });

            // Card 2: Displays & Windows Mini Preview
            cols[1].vertical(|ui| {
                draw_glass_panel(ui, 18, false, p, Some(Margin::same(18)), |ui| {
                    ui.set_min_height(190.0);
                    let mon_n = snap.monitors.len();
                    let win_n = snap.apps.iter().filter(|a| a.running).count();
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Displays")
                                .font(semibold_font(13.5))
                                .color(p.text_primary),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.label(
                                RichText::new(format!("{mon_n} screen(s)"))
                                    .size(11.5)
                                    .color(p.text_tertiary),
                            );
                        });
                    });

                    ui.add_space(10.0);
                    let (canvas, _) = ui.allocate_exact_size(
                        Vec2::new(ui.available_width(), 74.0),
                        Sense::hover(),
                    );
                    let map_bg = if p.is_light {
                        p.control_fill
                    } else {
                        with_alpha(p.ground, 180)
                    };
                    ui.painter().rect_filled(canvas, CornerRadius::same(12), map_bg);

                    if !snap.monitors.is_empty() {
                        let min_x = snap.monitors.iter().map(|m| m.x).min().unwrap_or(0) as f32;
                        let min_y = snap.monitors.iter().map(|m| m.y).min().unwrap_or(0) as f32;
                        let max_x =
                            snap.monitors.iter().map(|m| m.right()).max().unwrap_or(1920) as f32;
                        let max_y =
                            snap.monitors.iter().map(|m| m.bottom()).max().unwrap_or(1080) as f32;
                        let span_w = (max_x - min_x).max(1.0);
                        let span_h = (max_y - min_y).max(1.0);
                        let inner = canvas.shrink(10.0);
                        let scale = (inner.width() / span_w).min(inner.height() / span_h);
                        let origin = Pos2::new(
                            inner.center().x - (span_w * scale) * 0.5,
                            inner.center().y - (span_h * scale) * 0.5,
                        );
                        for m in &snap.monitors {
                            let mr = Rect::from_min_size(
                                Pos2::new(
                                    origin.x + ((m.x as f32 - min_x) * scale),
                                    origin.y + ((m.y as f32 - min_y) * scale),
                                ),
                                Vec2::new(
                                    ((m.width as f32 * scale) - 4.0).max(14.0),
                                    ((m.height as f32 * scale) - 4.0).max(12.0),
                                ),
                            );
                            ui.painter().rect(
                                mr,
                                CornerRadius::same(5),
                                if m.primary {
                                    with_alpha(p.accent, 38)
                                } else {
                                    p.control_fill
                                },
                                Stroke::new(
                                    1.0,
                                    if m.primary {
                                        with_alpha(p.accent, 175)
                                    } else {
                                        p.rim_subtle
                                    },
                                ),
                                StrokeKind::Inside,
                            );
                            let tb = Rect::from_min_max(
                                Pos2::new(mr.left() + 5.0, mr.bottom() - 4.5),
                                Pos2::new(mr.right() - 5.0, mr.bottom() - 3.0),
                            );
                            ui.painter().rect_filled(
                                tb,
                                CornerRadius::same(1),
                                with_alpha(if m.primary { p.accent } else { p.text_secondary }, 105),
                            );
                        }
                    }

                    ui.add_space(12.0);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new(format!("{win_n} open windows"))
                                .size(12.0)
                                .color(p.text_secondary),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if subtle_pill_button(ui, "Manage →", p).clicked() {
                                self.section = NavSection::DisplaysApps;
                            }
                        });
                    });
                });
            });

            // Card 3: Quick Controls & Shield
            cols[2].vertical(|ui| {
                draw_glass_panel(ui, 18, false, p, Some(Margin::same(18)), |ui| {
                    ui.set_min_height(190.0);
                    let saved_n = daemon.map(|d| d.trusted_ids.len()).unwrap_or(0);
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Quick Controls")
                                .font(semibold_font(13.5))
                                .color(p.text_primary),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.label(
                                RichText::new(format!("{saved_n} trusted"))
                                    .size(11.5)
                                    .color(p.text_tertiary),
                            );
                        });
                    });

                    ui.add_space(14.0);
                    if let Some(d) = daemon {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("Edge Wrap")
                                    .size(12.5)
                                    .color(p.text_primary),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if animated_pill_switch(ui, "home-edge-wrap", d.edge_wrap, p)
                                    .clicked()
                                {
                                    self.bridge.send(WorkerAction::DaemonCmd(
                                        DaemonCommand::SetEdgeWrap {
                                            enabled: !d.edge_wrap,
                                        },
                                    ));
                                }
                            });
                        });
                        ui.add_space(10.0);
                        hairline_divider(ui, 0.0, p);
                        ui.add_space(10.0);
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("Clipboard Sync")
                                    .size(12.5)
                                    .color(p.text_primary),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if animated_pill_switch(
                                    ui,
                                    "home-clipboard",
                                    d.clipboard_enabled,
                                    p,
                                )
                                .clicked()
                                {
                                    self.bridge.send(WorkerAction::DaemonCmd(
                                        DaemonCommand::SetClipboardEnabled {
                                            enabled: !d.clipboard_enabled,
                                        },
                                    ));
                                }
                            });
                        });
                        ui.add_space(20.0);
                        ui.horizontal(|ui| {
                            if subtle_pill_button(ui, "Release Keys", p).clicked() {
                                self.bridge
                                    .send(WorkerAction::DaemonCmd(DaemonCommand::ReleaseStuckKeys));
                            }
                            if let Some(ref dl) = d.downloads_dir
                                && subtle_pill_button(ui, "Inbox", p).clicked()
                            {
                                open_path_in_shell(dl);
                            }
                        });
                    } else {
                        ui.label(
                            RichText::new("Host service offline")
                                .font(semibold_font(14.0))
                                .color(p.text_primary),
                        );
                        ui.add_space(4.0);
                        ui.label(
                            RichText::new("Start anox-host.exe to toggle clipboard sync, edge wrap, and pairing.")
                                .size(12.0)
                                .color(p.text_secondary),
                        );
                        ui.add_space(22.0);
                        if primary_pill_button(ui, "Start Host", p).clicked() {
                            self.bridge.send(WorkerAction::StartOrEnsureDaemon);
                        }
                    }
                });
            });
        });
    }

    fn render_overview(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        let Some(d) = snap.daemon.as_ref() else {
            self.render_offline_banner(ui, p);
            return;
        };

        ui.columns(2, |cols| {
            // Left: Minimal Hero Pairing Canvas
            cols[0].vertical(|ui| {
                section_caption(
                    ui,
                    "Instant Pairing",
                    Some(if d.connected_peer.is_some() {
                        "Connected"
                    } else {
                        "Scan with Anox"
                    }),
                    p,
                );
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::same(24)), |ui| {
                    ui.vertical_centered(|ui| {
                        self.render_qr_card(ui, &snap.qr_modules, 216.0, p);
                        ui.add_space(18.0);
                        ui.label(
                            RichText::new("PAIR CODE")
                                .font(semibold_font(10.0))
                                .color(p.text_tertiary),
                        );
                        ui.add_space(4.0);
                        ui.label(
                            RichText::new(&d.pair_code)
                                .font(FontId::new(26.0, FontFamily::Monospace))
                                .color(p.text_primary)
                                .strong(),
                        );
                        ui.add_space(14.0);
                        ui.columns(2, |cols| {
                            cols[0].with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if primary_pill_button(ui, "Copy Code", p).clicked() {
                                    ctx.copy_text(d.pair_code.clone());
                                    self.set_notice("Pair code copied", false);
                                }
                            });
                            cols[1].with_layout(Layout::left_to_right(Align::Center), |ui| {
                                if subtle_pill_button(ui, "Copy Link", p).clicked() {
                                    ctx.copy_text(d.pair_uri.clone());
                                    self.set_notice("Pair link copied", false);
                                }
                            });
                        });
                    });
                });
            });

            // Right: Calm 2-Card Architecture
            cols[1].vertical(|ui| {
                section_caption(ui, "Host Summary", None, p);
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                    let conn_badge = d
                        .connected_peer
                        .clone()
                        .unwrap_or_else(|| format!("{}:{}", d.lan_ip, d.control_port));
                    group_info_row(
                        ui,
                        if d.connected_peer.is_some() {
                            "Active Session"
                        } else {
                            "Local Endpoint"
                        },
                        "",
                        &conn_badge,
                        p,
                    );
                    hairline_divider(ui, 20.0, p);
                    group_info_row(
                        ui,
                        "Input Link",
                        "",
                        &format!("120 Hz · UDP :{} + BT", d.input_port),
                        p,
                    );
                    hairline_divider(ui, 20.0, p);
                    group_info_row(
                        ui,
                        "Trusted Devices",
                        "",
                        &format!("{} saved", d.trusted_ids.len()),
                        p,
                    );
                });

                ui.add_space(18.0);
                section_caption(ui, "Quick Controls", None, p);
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                    if let Some(ref peer_ip) = d.connected_peer {
                        group_action_row(
                            ui,
                            "Connected Phone",
                            &format!("Active session · {peer_ip}"),
                            "Disconnect",
                            p,
                            || {
                                self.bridge
                                    .send(WorkerAction::DaemonCmd(DaemonCommand::DisconnectPeer));
                                self.set_notice(format!("Disconnecting {peer_ip}"), false);
                            },
                        );
                        hairline_divider(ui, 20.0, p);
                    }
                    group_action_row(
                        ui,
                        "Background Daemon",
                        "Turn off anox-host.exe service (stays offline until started again)",
                        "Turn Off",
                        p,
                        || {
                            if self.bridge.send_shutdown_sync() {
                                self.set_notice("Daemon turned off", false);
                            } else {
                                self.set_notice("Daemon is already offline", false);
                            }
                            self.bridge.send(WorkerAction::RefreshAll);
                        },
                    );
                    hairline_divider(ui, 20.0, p);
                    if group_toggle_row(
                        ui,
                        "ov-edge-wrap",
                        "Cursor Edge Wrap",
                        "Wrap pointer seamlessly across display borders",
                        d.edge_wrap,
                        p,
                    ) {
                        self.bridge
                            .send(WorkerAction::DaemonCmd(DaemonCommand::SetEdgeWrap {
                                enabled: !d.edge_wrap,
                            }));
                    }
                    hairline_divider(ui, 20.0, p);
                    if group_toggle_row(
                        ui,
                        "ov-clipboard",
                        "Clipboard Sync",
                        "Two-way text & image sync with password protection",
                        d.clipboard_enabled,
                        p,
                    ) {
                        self.bridge
                            .send(WorkerAction::DaemonCmd(DaemonCommand::SetClipboardEnabled {
                                enabled: !d.clipboard_enabled,
                            }));
                    }
                    hairline_divider(ui, 20.0, p);
                    group_action_row(
                        ui,
                        "Release Stuck Keys",
                        "Clear any held Ctrl / Alt / Shift / Win modifiers",
                        "Release",
                        p,
                        || {
                            self.bridge
                                .send(WorkerAction::DaemonCmd(DaemonCommand::ReleaseStuckKeys));
                        },
                    );
                    hairline_divider(ui, 20.0, p);
                    Frame::NONE
                        .inner_margin(Margin::symmetric(20, 12))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal_wrapped(|ui| {
                                if subtle_pill_button(ui, "Lock", p).clicked() {
                                    self.bridge.send(WorkerAction::PowerAction("lock".into()));
                                }
                                if subtle_pill_button(ui, "Sleep", p).clicked() {
                                    self.bridge.send(WorkerAction::PowerAction("sleep".into()));
                                }
                                if !self.confirm_logoff {
                                    if danger_pill_button(ui, "Log Off", p).clicked() {
                                        self.confirm_logoff = true;
                                    }
                                } else {
                                    if danger_pill_button(ui, "Confirm Log Off", p).clicked() {
                                        self.confirm_logoff = false;
                                        self.bridge.send(WorkerAction::PowerAction("log_off".into()));
                                    }
                                    if subtle_pill_button(ui, "Cancel", p).clicked() {
                                        self.confirm_logoff = false;
                                    }
                                }
                                if let Some(ref dl) = d.downloads_dir
                                    && subtle_pill_button(ui, "Inbox", p).clicked()
                                {
                                    open_path_in_shell(dl);
                                }
                            });
                        });
                });
            });
        });
    }

    fn render_media_mixer(&mut self, ui: &mut egui::Ui, p: Palette, snap: &LiveState) {
        section_caption(
            ui,
            "Media Players",
            Some(&format!("{} active", snap.media.sessions.len())),
            p,
        );
        ui.add_space(10.0);

        draw_glass_panel(ui, 18, false, p, None, |ui| {
            if snap.media.sessions.is_empty() {
                ui.label(
                    RichText::new("No active media players detected")
                        .font(semibold_font(13.5))
                        .color(p.text_primary),
                );
                ui.add_space(4.0);
                ui.label(
                    RichText::new("Play audio or video in Spotify, Chrome, Edge, or VLC to control it here.")
                        .size(12.0)
                        .color(p.text_secondary),
                );
            } else {
                ui.horizontal_wrapped(|ui| {
                    for s in &snap.media.sessions {
                        let is_selected = snap
                            .media
                            .selected
                            .as_ref()
                            .is_some_and(|sel| sel.id == s.id);
                        let short_app = friendly_app_label(&s.app);
                        let label = if s.title.is_empty() {
                            short_app.to_string()
                        } else {
                            format!("{short_app} · {}", truncate(&s.title, 26))
                        };
                        let chip_text = if s.playing { format!("▶  {label}") } else { label };
                        let resp = if is_selected {
                            accent_pill_button(ui, &chip_text, p)
                        } else {
                            subtle_pill_button(ui, &chip_text, p)
                        };
                        if resp.clicked() {
                            self.bridge.send(WorkerAction::SelectMediaSession(Some(s.id.clone())));
                        }
                    }
                });

                if let Some(sel) = &snap.media.selected {
                    ui.add_space(16.0);
                    hairline_divider(ui, 0.0, p);
                    ui.add_space(16.0);

                    ui.horizontal(|ui| {
                        ui.vertical(|ui| {
                            ui.label(
                                RichText::new(if sel.title.is_empty() {
                                    "Untitled media"
                                } else {
                                    &sel.title
                                })
                                .font(semibold_font(17.5))
                                .color(p.text_primary),
                            );
                            let meta = if sel.artist.is_empty() {
                                friendly_app_label(&sel.app).to_string()
                            } else {
                                format!("{} · {}", sel.artist, friendly_app_label(&sel.app))
                            };
                            ui.label(RichText::new(meta).size(12.5).color(p.text_secondary));
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            let badge_col = if sel.playing { p.success } else { p.text_tertiary };
                            status_chip(
                                ui,
                                if sel.playing { "PLAYING" } else { "PAUSED" },
                                badge_col,
                            );
                        });
                    });

                    if sel.duration_ms > 0 {
                        ui.add_space(14.0);
                        let now = Instant::now();
                        if let Some((ref sid, _, until)) = self.seek_override
                            && (sid != &sel.id || now >= until)
                        {
                            self.seek_override = None;
                        }
                        let mut frac = self
                            .seek_override
                            .as_ref()
                            .map(|(_, f, _)| *f)
                            .unwrap_or_else(|| {
                                (sel.position_ms as f32 / sel.duration_ms.max(1) as f32)
                                    .clamp(0.0, 1.0)
                            });
                        ui.horizontal(|ui| {
                            let shown_ms = (frac * sel.duration_ms as f32) as u64;
                            ui.label(
                                RichText::new(format_ms(shown_ms))
                                    .size(11.5)
                                    .color(p.text_secondary)
                                    .monospace(),
                            );
                            let slider_w = (ui.available_width() - 58.0).max(120.0);
                            let slider_resp =
                                glass_slider(ui, "media-seek-bar", &mut frac, slider_w, false, p);
                            if slider_resp.dragged() || slider_resp.changed() {
                                self.seek_override =
                                    Some((sel.id.clone(), frac, Instant::now() + Duration::from_millis(850)));
                            }
                            if sel.can_seek && (slider_resp.drag_stopped() || slider_resp.clicked()) {
                                let target_ms = (frac * sel.duration_ms as f32) as i64;
                                self.seek_override =
                                    Some((sel.id.clone(), frac, Instant::now() + Duration::from_millis(850)));
                                self.bridge.send(WorkerAction::MediaSeek {
                                    position_ms: target_ms,
                                    target_id: Some(sel.id.clone()),
                                });
                            }
                            ui.label(
                                RichText::new(format_ms(sel.duration_ms))
                                    .size(11.5)
                                    .color(p.text_tertiary)
                                    .monospace(),
                            );
                        });
                    }

                    ui.add_space(14.0);
                    let tid = Some(sel.id.clone());
                    ui.horizontal(|ui| {
                        if subtle_pill_button(ui, "−10s", p).clicked() && sel.can_seek {
                            let next = (sel.position_ms as i64 - 10_000).max(0);
                            self.bridge.send(WorkerAction::MediaSeek {
                                position_ms: next,
                                target_id: tid.clone(),
                            });
                        }
                        if subtle_pill_button(ui, "Prev", p).clicked() {
                            self.bridge.send(WorkerAction::MediaTransport {
                                cmd: "prev".into(),
                                target_id: tid.clone(),
                            });
                        }
                        let play_lbl = if sel.playing { "Pause" } else { "Play" };
                        if primary_pill_button(ui, play_lbl, p).clicked() {
                            self.bridge.send(WorkerAction::MediaTransport {
                                cmd: "play_pause".into(),
                                target_id: tid.clone(),
                            });
                        }
                        if subtle_pill_button(ui, "Next", p).clicked() {
                            self.bridge.send(WorkerAction::MediaTransport {
                                cmd: "next".into(),
                                target_id: tid.clone(),
                            });
                        }
                        if subtle_pill_button(ui, "+10s", p).clicked() && sel.can_seek {
                            let next = ((sel.position_ms as i64) + 10_000)
                                .min(sel.duration_ms.max(1) as i64);
                            self.bridge.send(WorkerAction::MediaSeek {
                                position_ms: next,
                                target_id: tid,
                            });
                        }
                    });
                }
            }
        });

        ui.add_space(20.0);
        section_caption(
            ui,
            "Audio Mixer",
            Some(&format!("{} channel(s)", snap.audio_sessions.len())),
            p,
        );
        ui.add_space(10.0);

        draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
            if snap.audio_sessions.is_empty() {
                Frame::NONE.inner_margin(Margin::same(20)).show(ui, |ui| {
                    ui.label(
                        RichText::new("No active audio channels.")
                            .size(13.0)
                            .color(p.text_secondary),
                    );
                });
                return;
            }

            let now = Instant::now();
            self.audio_override.retain(|_, (_, until)| *until > now);

            for (idx, sess) in snap.audio_sessions.iter().enumerate() {
                if idx > 0 {
                    hairline_divider(ui, 20.0, p);
                }
                let mut vol = self
                    .audio_override
                    .get(&sess.pid)
                    .map(|(v, _)| *v)
                    .unwrap_or(sess.volume);

                Frame::NONE
                    .inner_margin(Margin::symmetric(20, 12))
                    .show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.horizontal(|ui| {
                            ui.allocate_ui_with_layout(
                                Vec2::new(190.0, 32.0),
                                Layout::top_down(Align::Min),
                                |ui| {
                                    ui.label(
                                        RichText::new(if sess.is_master {
                                            "Master Output"
                                        } else {
                                            &sess.name
                                        })
                                        .font(semibold_font(13.5))
                                        .color(if sess.is_master {
                                            p.accent
                                        } else {
                                            p.text_primary
                                        }),
                                    );
                                    ui.label(
                                        RichText::new(&sess.exe)
                                            .size(11.0)
                                            .color(p.text_tertiary),
                                    );
                                },
                            );

                            let slider_w = (ui.available_width() - 118.0).max(160.0);
                            let resp = glass_slider(
                                ui,
                                &format!("mix-{}", sess.pid),
                                &mut vol,
                                slider_w,
                                sess.muted,
                                p,
                            );
                            if resp.changed() {
                                self.audio_override.insert(
                                    sess.pid,
                                    (vol, Instant::now() + Duration::from_millis(650)),
                                );
                                self.bridge.send(WorkerAction::SetAudioVolume {
                                    pid: sess.pid,
                                    volume: vol,
                                });
                            }

                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                let (mute_rect, mute_resp) =
                                    ui.allocate_exact_size(Vec2::splat(30.0), Sense::click());
                                let mute_resp =
                                    mute_resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                                let mute_bg = if sess.muted {
                                    with_alpha(p.danger, 28)
                                } else if mute_resp.hovered() {
                                    p.control_hover
                                } else {
                                    p.control_fill
                                };
                                let mute_stroke = if sess.muted {
                                    with_alpha(p.danger, 88)
                                } else {
                                    p.rim_subtle
                                };
                                ui.painter().rect(
                                    mute_rect,
                                    CornerRadius::same(10),
                                    mute_bg,
                                    Stroke::new(1.0, mute_stroke),
                                    StrokeKind::Inside,
                                );
                                paint_speaker_icon(
                                    ui.painter(),
                                    mute_rect,
                                    sess.muted,
                                    if sess.muted { p.danger } else { p.text_primary },
                                );
                                if mute_resp.clicked() {
                                    self.bridge.send(WorkerAction::SetAudioMute {
                                        pid: sess.pid,
                                        muted: !sess.muted,
                                    });
                                }

                                ui.add_space(10.0);
                                ui.label(
                                    RichText::new(format!("{:>3}%", (vol * 100.0).round() as i32))
                                        .size(12.0)
                                        .color(if sess.muted {
                                            p.text_tertiary
                                        } else {
                                            p.text_secondary
                                        })
                                        .monospace(),
                                );
                            });
                        });
                    });
            }
        });
    }

    fn render_displays_apps(&mut self, ui: &mut egui::Ui, p: Palette, snap: &LiveState) {
        let edge_wrap = snap.daemon.as_ref().is_some_and(|d| d.edge_wrap);
        section_caption(
            ui,
            "Displays",
            Some(&format!("{} display(s)", snap.monitors.len())),
            p,
        );
        ui.add_space(10.0);

        draw_glass_panel(ui, 18, false, p, None, |ui| {
            ui.horizontal(|ui| {
                ui.label(
                    RichText::new("Click any monitor to center the cursor there.")
                        .size(12.0)
                        .color(p.text_secondary),
                );
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if animated_pill_switch(ui, "disp-edge-wrap", edge_wrap, p).clicked() {
                        self.bridge
                            .send(WorkerAction::DaemonCmd(DaemonCommand::SetEdgeWrap {
                                enabled: !edge_wrap,
                            }));
                    }
                    ui.add_space(8.0);
                    ui.label(
                        RichText::new("Edge Wrap")
                            .font(semibold_font(12.0))
                            .color(p.text_primary),
                    );
                });
            });

            ui.add_space(14.0);

            let (canvas, _) =
                ui.allocate_exact_size(Vec2::new(ui.available_width(), 192.0), Sense::hover());
            let map_bg = if p.is_light {
                p.control_fill
            } else {
                with_alpha(p.ground, 200)
            };
            ui.painter()
                .rect_filled(canvas, CornerRadius::same(14), map_bg);

            if !snap.monitors.is_empty() {
                let min_x = snap.monitors.iter().map(|m| m.x).min().unwrap_or(0) as f32;
                let min_y = snap.monitors.iter().map(|m| m.y).min().unwrap_or(0) as f32;
                let max_x = snap.monitors.iter().map(|m| m.right()).max().unwrap_or(1920) as f32;
                let max_y = snap.monitors.iter().map(|m| m.bottom()).max().unwrap_or(1080) as f32;

                let span_w = (max_x - min_x).max(1.0);
                let span_h = (max_y - min_y).max(1.0);
                let inner = canvas.shrink(20.0);
                let scale = (inner.width() / span_w).min(inner.height() / span_h);
                let total_w = span_w * scale;
                let total_h = span_h * scale;
                let origin = Pos2::new(
                    inner.center().x - total_w * 0.5,
                    inner.center().y - total_h * 0.5,
                );

                for (i, m) in snap.monitors.iter().enumerate() {
                    let r = Rect::from_min_size(
                        Pos2::new(
                            origin.x + ((m.x as f32 - min_x) * scale),
                            origin.y + ((m.y as f32 - min_y) * scale),
                        ),
                        Vec2::new(
                            ((m.width as f32 * scale) - 6.0).max(24.0),
                            ((m.height as f32 * scale) - 6.0).max(24.0),
                        ),
                    );
                    let click = ui
                        .interact(
                            r,
                            ui.make_persistent_id(format!("mon-{i}")),
                            Sense::click(),
                        )
                        .on_hover_cursor(egui::CursorIcon::PointingHand);
                    let hov = click.hovered();
                    let stroke_col = if hov {
                        p.accent
                    } else if m.primary {
                        with_alpha(p.accent, 165)
                    } else {
                        p.rim_subtle
                    };
                    let fill_col = if m.primary {
                        with_alpha(p.accent, if hov { 34 } else if p.is_light { 22 } else { 26 })
                    } else if hov {
                        p.control_hover
                    } else {
                        p.glass_fill
                    };
                    ui.painter().rect(
                        r,
                        CornerRadius::same(10),
                        fill_col,
                        Stroke::new(if hov || m.primary { 1.3 } else { 1.0 }, stroke_col),
                        StrokeKind::Inside,
                    );
                    let tb = Rect::from_min_max(
                        Pos2::new(r.left() + 10.0, r.bottom() - 8.0),
                        Pos2::new(r.right() - 10.0, r.bottom() - 5.0),
                    );
                    ui.painter().rect_filled(
                        tb,
                        CornerRadius::same(2),
                        with_alpha(if m.primary || hov { p.accent } else { p.text_tertiary }, 110),
                    );

                    ui.painter().text(
                        Pos2::new(r.center().x, r.center().y - 9.0),
                        egui::Align2::CENTER_CENTER,
                        if m.primary {
                            format!("Display {}  ·  Primary", i + 1)
                        } else {
                            format!("Display {}", i + 1)
                        },
                        semibold_font(12.5),
                        if m.primary || hov { p.accent } else { p.text_primary },
                    );
                    ui.painter().text(
                        Pos2::new(r.center().x, r.center().y + 9.0),
                        egui::Align2::CENTER_CENTER,
                        format!("{}×{}", m.width, m.height),
                        FontId::monospace(11.0),
                        p.text_secondary,
                    );

                    if click.clicked() {
                        let cx = m.x + m.width / 2;
                        let cy = m.y + m.height / 2;
                        anox_platform::input::set_cursor_position(cx, cy);
                        self.set_notice(format!("Cursor centered on Display {}", i + 1), false);
                    }
                }
            }
        });

        ui.add_space(20.0);
        section_caption(ui, "Windows & Launcher", None, p);
        ui.add_space(10.0);

        draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
            Frame::NONE.inner_margin(Margin::symmetric(20, 12)).show(ui, |ui| {
                ui.horizontal(|ui| {
                    let running_count = snap.apps.iter().filter(|a| a.running).count();
                    let launcher_count = snap.apps.iter().filter(|a| !a.running).count();
                    if (!self.show_launcher_apps
                        && accent_pill_button(ui, &format!("Running ({running_count})"), p).clicked())
                        || (self.show_launcher_apps
                            && subtle_pill_button(ui, &format!("Running ({running_count})"), p)
                                .clicked())
                    {
                        self.show_launcher_apps = false;
                    }
                    if (self.show_launcher_apps
                        && accent_pill_button(ui, &format!("Launcher ({launcher_count})"), p)
                            .clicked())
                        || (!self.show_launcher_apps
                            && subtle_pill_button(ui, &format!("Launcher ({launcher_count})"), p)
                                .clicked())
                    {
                        self.show_launcher_apps = true;
                    }

                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        Frame::NONE
                            .fill(p.control_fill)
                            .stroke(Stroke::new(1.0, p.rim_subtle))
                            .corner_radius(CornerRadius::same(10))
                            .inner_margin(Margin::symmetric(10, 4))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    if !self.app_search.is_empty()
                                        && ui
                                            .add(
                                                egui::Button::new(
                                                    RichText::new("×")
                                                        .size(13.0)
                                                        .color(p.text_secondary),
                                                )
                                                .frame(false),
                                            )
                                            .on_hover_cursor(egui::CursorIcon::PointingHand)
                                            .clicked()
                                    {
                                        self.app_search.clear();
                                    }
                                    ui.add_sized(
                                        Vec2::new(
                                            if self.app_search.is_empty() { 200.0 } else { 180.0 },
                                            20.0,
                                        ),
                                        egui::TextEdit::singleline(&mut self.app_search)
                                            .frame(Frame::NONE)
                                            .hint_text("Search apps…"),
                                    );
                                });
                            });
                    });
                });
            });

            let needle = self.app_search.trim().to_lowercase();
            let mut filtered: Vec<_> = snap
                .apps
                .iter()
                .filter(|a| a.running != self.show_launcher_apps)
                .filter(|a| {
                    needle.is_empty()
                        || a.name.to_lowercase().contains(&needle)
                        || a.exe.to_lowercase().contains(&needle)
                        || a.title
                            .as_deref()
                            .is_some_and(|t| t.to_lowercase().contains(&needle))
                })
                .take(40)
                .collect();

            if filtered.is_empty() {
                hairline_divider(ui, 0.0, p);
                Frame::NONE.inner_margin(Margin::same(20)).show(ui, |ui| {
                    let msg = if !needle.is_empty() {
                        "No applications match your filter."
                    } else if self.show_launcher_apps {
                        "No Start Menu shortcuts found."
                    } else {
                        "No open desktop windows detected."
                    };
                    ui.label(
                        RichText::new(msg)
                            .size(12.5)
                            .color(p.text_secondary),
                    );
                });
            } else {
                for app in filtered.drain(..) {
                    hairline_divider(ui, 20.0, p);
                    Frame::NONE
                        .inner_margin(Margin::symmetric(20, 11))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                app_monogram_badge(ui, &app.name, app.focused, p);
                                ui.add_space(10.0);
                                ui.vertical(|ui| {
                                    ui.horizontal(|ui| {
                                        ui.label(
                                            RichText::new(&app.name)
                                                .font(semibold_font(13.0))
                                                .color(if app.focused {
                                                    p.accent
                                                } else {
                                                    p.text_primary
                                                }),
                                        );
                                        if app.focused {
                                            status_chip(ui, "FOCUSED", p.accent);
                                        }
                                    });
                                    let sub = app.title.as_deref().unwrap_or(&app.exe);
                                    ui.label(
                                        RichText::new(truncate(sub, 66))
                                            .size(11.0)
                                            .color(p.text_secondary),
                                    );
                                });

                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if app.running {
                                        if let Some(pid) = app.pid {
                                            if danger_pill_button(ui, "Close", p).clicked() {
                                                self.bridge.send(WorkerAction::AppClose(pid));
                                            }
                                            if subtle_pill_button(ui, "Max", p).clicked() {
                                                self.bridge.send(WorkerAction::AppMaximize(pid));
                                            }
                                            if accent_pill_button(ui, "Focus", p).clicked() {
                                                self.bridge.send(WorkerAction::AppFocus(pid));
                                            }
                                        }
                                    } else if accent_pill_button(ui, "Launch", p).clicked() {
                                        self.bridge.send(WorkerAction::AppLaunch(app.path.clone()));
                                    }
                                });
                            });
                        });
                }
            }
        });
    }

    fn render_devices_inbox(&mut self, ui: &mut egui::Ui, p: Palette, snap: &LiveState) {
        let Some(d) = snap.daemon.as_ref() else {
            self.render_offline_banner(ui, p);
            return;
        };

        ui.columns(2, |cols| {
            cols[0].vertical(|ui| {
                section_caption(
                    ui,
                    "Trusted Phones",
                    Some(&format!("{} saved", d.trusted_ids.len())),
                    p,
                );
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                    if let Some(ref peer_ip) = d.connected_peer {
                        Frame::NONE.inner_margin(Margin::symmetric(20, 12)).show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                device_icon_badge(ui, true, p);
                                ui.add_space(10.0);
                                ui.vertical(|ui| {
                                    ui.label(
                                        RichText::new(format!("Active Session · {peer_ip}"))
                                            .font(semibold_font(12.5))
                                            .color(p.success),
                                    );
                                    ui.label(
                                        RichText::new("Live remote control session")
                                            .size(11.0)
                                            .color(p.text_secondary),
                                    );
                                });
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if danger_pill_button(ui, "Disconnect", p).clicked() {
                                        self.bridge.send(WorkerAction::DaemonCmd(
                                            DaemonCommand::DisconnectPeer,
                                        ));
                                        self.set_notice(format!("Disconnecting {peer_ip}"), false);
                                    }
                                });
                            });
                        });
                        hairline_divider(ui, 20.0, p);
                    }
                    if d.trusted_ids.is_empty() {
                        Frame::NONE.inner_margin(Margin::same(20)).show(ui, |ui| {
                            ui.label(
                                RichText::new("No remembered devices yet.")
                                    .font(semibold_font(13.0))
                                    .color(p.text_primary),
                            );
                            ui.label(
                                RichText::new("Phones paired with Remember appear here.")
                                    .size(11.5)
                                    .color(p.text_secondary),
                            );
                        });
                    } else {
                        for (idx, id) in d.trusted_ids.iter().enumerate() {
                            if idx > 0 {
                                hairline_divider(ui, 20.0, p);
                            }
                            Frame::NONE.inner_margin(Margin::symmetric(20, 12)).show(ui, |ui| {
                                ui.set_min_width(ui.available_width());
                                ui.horizontal(|ui| {
                                    device_icon_badge(ui, false, p);
                                    ui.add_space(10.0);
                                    ui.vertical(|ui| {
                                        ui.label(
                                            RichText::new(truncate(id, 28))
                                                .size(12.5)
                                                .color(p.text_primary)
                                                .monospace()
                                                .strong(),
                                        );
                                        ui.label(
                                            RichText::new("Auto-reconnect enabled")
                                                .size(11.0)
                                                .color(p.text_secondary),
                                        );
                                    });
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if danger_pill_button(ui, "Revoke", p).clicked() {
                                            self.bridge.send(WorkerAction::DaemonCmd(
                                                DaemonCommand::RevokeDevice {
                                                    device_id: id.clone(),
                                                },
                                            ));
                                        }
                                    });
                                });
                            });
                        }
                    }
                });

                if !d.trusted_ids.is_empty() {
                    ui.add_space(10.0);
                    ui.with_layout(Layout::right_to_left(Align::Min), |ui| {
                        if danger_pill_button(ui, "Revoke All", p).clicked() {
                            self.bridge
                                .send(WorkerAction::DaemonCmd(DaemonCommand::RevokeAllDevices));
                        }
                    });
                }

                ui.add_space(20.0);
                section_caption(
                    ui,
                    "File Inbox",
                    Some(&format!("{} file(s)", snap.inbox_files.len())),
                    p,
                );
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                    if let Some(ref dir) = d.downloads_dir {
                        Frame::NONE.inner_margin(Margin::symmetric(20, 11)).show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                ui.label(
                                    RichText::new(truncate(dir, 38))
                                        .size(11.0)
                                        .color(p.text_secondary)
                                        .monospace(),
                                );
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    if subtle_pill_button(ui, "Open Folder", p).clicked() {
                                        open_path_in_shell(dir);
                                    }
                                });
                            });
                        });
                    }
                    if snap.inbox_files.is_empty() {
                        if d.downloads_dir.is_some() {
                            hairline_divider(ui, 0.0, p);
                        }
                        Frame::NONE.inner_margin(Margin::same(20)).show(ui, |ui| {
                            ui.label(
                                RichText::new("No transferred files yet.")
                                    .size(12.0)
                                    .color(p.text_secondary),
                            );
                        });
                    } else {
                        for (idx, entry) in snap.inbox_files.iter().enumerate() {
                            if d.downloads_dir.is_some() || idx > 0 {
                                hairline_divider(ui, 20.0, p);
                            }
                            Frame::NONE.inner_margin(Margin::symmetric(20, 11)).show(ui, |ui| {
                                ui.set_min_width(ui.available_width());
                                ui.horizontal(|ui| {
                                    file_ext_badge(ui, &entry.name, p);
                                    ui.add_space(10.0);
                                    ui.vertical(|ui| {
                                        ui.label(
                                            RichText::new(truncate(&entry.name, 30))
                                                .font(semibold_font(12.5))
                                                .color(p.text_primary),
                                        );
                                        ui.label(
                                            RichText::new(format_bytes(entry.size_bytes))
                                                .size(11.0)
                                                .color(p.text_tertiary),
                                        );
                                    });
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if subtle_pill_button(ui, "Open", p).clicked() {
                                            open_path_in_shell(&entry.path.display().to_string());
                                        }
                                    });
                                });
                            });
                        }
                    }
                });
            });

            cols[1].vertical(|ui| {
                section_caption(
                    ui,
                    "Activity",
                    Some(&format!("{} event(s)", d.events.len())),
                    p,
                );
                ui.add_space(10.0);

                draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                    if d.events.is_empty() {
                        Frame::NONE.inner_margin(Margin::same(20)).show(ui, |ui| {
                            ui.label(
                                RichText::new("No host activity logged yet.")
                                    .size(12.5)
                                    .color(p.text_secondary),
                            );
                        });
                    } else {
                        for (idx, ev) in d.events.iter().rev().take(24).enumerate() {
                            if idx > 0 {
                                hairline_divider(ui, 20.0, p);
                            }
                            let dot_col = match ev.level.as_str() {
                                "warn" => p.danger,
                                "action" => p.accent,
                                _ => p.success,
                            };
                            Frame::NONE.inner_margin(Margin::symmetric(20, 11)).show(ui, |ui| {
                                ui.set_min_width(ui.available_width());
                                ui.horizontal(|ui| {
                                    let (r, _) =
                                        ui.allocate_exact_size(Vec2::splat(10.0), Sense::hover());
                                    ui.painter().circle_filled(r.center(), 3.2, dot_col);
                                    ui.add_space(8.0);
                                    ui.label(
                                        RichText::new(&ev.message)
                                            .size(12.5)
                                            .color(p.text_primary),
                                    );
                                });
                            });
                        }
                    }
                });
            });
        });
    }

    fn render_settings(
        &mut self,
        ui: &mut egui::Ui,
        ctx: &egui::Context,
        p: Palette,
        snap: &LiveState,
    ) {
        section_caption(ui, "Windows & Daemon", None, p);
        ui.add_space(10.0);

        draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
            let edge = snap.daemon.as_ref().is_some_and(|d| d.edge_wrap);
            if group_toggle_row(
                ui,
                "set-edge-wrap",
                "Cursor Edge Wrap",
                "Wrap pointer seamlessly at outer edges across all displays",
                edge,
                p,
            ) {
                self.bridge
                    .send(WorkerAction::DaemonCmd(DaemonCommand::SetEdgeWrap {
                        enabled: !edge,
                    }));
            }
            hairline_divider(ui, 20.0, p);

            let clip = snap.daemon.as_ref().is_some_and(|d| d.clipboard_enabled);
            if group_toggle_row(
                ui,
                "set-clip",
                "Bidirectional Clipboard Sync",
                "Sync PC clipboard changes and allow phone clipboard pushes",
                clip,
                p,
            ) {
                self.bridge
                    .send(WorkerAction::DaemonCmd(DaemonCommand::SetClipboardEnabled {
                        enabled: !clip,
                    }));
            }
            hairline_divider(ui, 20.0, p);

            if group_toggle_row(
                ui,
                "set-autostart",
                "Start Anox Daemon on Login",
                "Launches the tray host silently when you sign into Windows",
                snap.autostart_enabled,
                p,
            ) {
                self.bridge
                    .send(WorkerAction::SetAutostart(!snap.autostart_enabled));
            }
            hairline_divider(ui, 20.0, p);

            let allow_shell = snap.daemon.as_ref().is_some_and(|d| d.allow_shell);
            group_info_row(
                ui,
                "Remote Shell Actions",
                "Disabled unless host is started with --allow-shell",
                if allow_shell { "Enabled" } else { "Protected" },
                p,
            );
            hairline_divider(ui, 20.0, p);

            let ctrl_port = snap.daemon.as_ref().map(|d| d.control_port).unwrap_or(47632);
            group_action_row(
                ui,
                "Windows Firewall Rules",
                &format!("Allow inbound TCP :{ctrl_port} and UDP :{}", ctrl_port + 1),
                "Allow Access",
                p,
                || match install_firewall_uac(ctrl_port) {
                    Ok(()) => self.set_notice("Elevation prompt opened for firewall rules", false),
                    Err(err) => self.set_notice(err, true),
                },
            );
            hairline_divider(ui, 20.0, p);
            group_action_row(
                ui,
                "Welcome Setup",
                "Replay the initial guided setup and phone pairing screen",
                "Open Setup",
                p,
                || {
                    self.welcome_step = WelcomeStep::Meet;
                    self.show_welcome = true;
                },
            );
        });

        ui.add_space(20.0);
        section_caption(ui, "Controller & Streaming", None, p);
        ui.add_space(10.0);
        draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
            let vigem_ok = snap.daemon.as_ref().is_some_and(|d| d.vigem_available);
            group_info_row(
                ui,
                "Game Controller Engine",
                if vigem_ok {
                    "ViGEmBus detected — virtual Xbox 360 (XInput) + WASD/Arrows"
                } else {
                    "WASD + Mouse Look & Arrows active (install ViGEmBus for Xbox 360 XInput)"
                },
                if vigem_ok { "Xbox 360 + Keys" } else { "Keys & Mouse" },
                p,
            );
            hairline_divider(ui, 20.0, p);
            group_info_row(
                ui,
                "Live Screen Viewer",
                "Low-latency monitor preview with cursor overlay and direct touch control",
                "Ready",
                p,
            );
        });

        ui.add_space(20.0);
        section_caption(ui, "Appearance", Some(self.theme.label()), p);
        ui.add_space(10.0);
        self.render_theme_cards(ui, ctx, p);

        if let Some(d) = snap.daemon.as_ref()
            && (d.downloads_dir.is_some() || d.data_dir.is_some())
        {
            ui.add_space(20.0);
            section_caption(ui, "Storage", None, p);
            ui.add_space(10.0);
            draw_glass_panel(ui, 18, false, p, Some(Margin::ZERO), |ui| {
                if let Some(ref dl) = d.downloads_dir {
                    group_action_row(ui, "Downloads Inbox", &truncate(dl, 58), "Open", p, || {
                        open_path_in_shell(dl);
                    });
                }
                if let Some(ref data) = d.data_dir {
                    if d.downloads_dir.is_some() {
                        hairline_divider(ui, 20.0, p);
                    }
                    group_action_row(
                        ui,
                        "Host Identity & Trusted Store",
                        &truncate(data, 58),
                        "Open",
                        p,
                        || {
                            open_path_in_shell(data);
                        },
                    );
                }
            });
        }
    }

    fn render_theme_cards(&mut self, ui: &mut egui::Ui, ctx: &egui::Context, p: Palette) {
        ui.columns(4, |cols| {
            for (i, theme_opt) in DesktopTheme::ALL.into_iter().enumerate() {
                let selected = self.theme == theme_opt;
                let tp = theme_opt.palette();
                cols[i].vertical(|ui| {
                    let card_id = ui.make_persistent_id(format!("theme-card-{i}"));
                    let prev_hov = ui.ctx().data(|d| d.get_temp::<bool>(card_id).unwrap_or(false));
                    let resp = Frame::NONE
                        .fill(if selected {
                            with_alpha(tp.accent, if p.is_light { 16 } else { 22 })
                        } else if prev_hov {
                            p.control_fill
                        } else {
                            p.glass_fill
                        })
                        .stroke(Stroke::new(
                            if selected { 1.4 } else { 1.0 },
                            if selected {
                                p.accent
                            } else if prev_hov {
                                with_alpha(p.accent, 110)
                            } else {
                                p.rim_subtle
                            },
                        ))
                        .corner_radius(CornerRadius::same(16))
                        .inner_margin(Margin::same(12))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());

                            let (mini, _) = ui.allocate_exact_size(
                                Vec2::new(ui.available_width(), 52.0),
                                Sense::hover(),
                            );
                            ui.painter().rect_filled(mini, CornerRadius::same(10), tp.ground);
                            let rail = Rect::from_min_size(mini.min, Vec2::new(mini.width() * 0.28, mini.height()));
                            ui.painter().rect_filled(
                                rail,
                                CornerRadius { nw: 10, sw: 10, ne: 0, se: 0 },
                                tp.rail_bg,
                            );
                            ui.painter().circle_filled(
                                Pos2::new(rail.left() + 10.0, rail.top() + 10.0),
                                3.0,
                                tp.accent,
                            );
                            let mini_card = Rect::from_min_max(
                                Pos2::new(rail.right() + 7.0, mini.top() + 8.0),
                                Pos2::new(mini.right() - 7.0, mini.bottom() - 8.0),
                            );
                            ui.painter().rect_filled(mini_card, CornerRadius::same(6), tp.glass_fill);
                            ui.painter().rect_filled(
                                Rect::from_min_size(
                                    Pos2::new(mini_card.left() + 7.0, mini_card.top() + 8.0),
                                    Vec2::new(mini_card.width() * 0.45, 4.5),
                                ),
                                CornerRadius::same(2),
                                tp.accent,
                            );
                            ui.painter().rect_filled(
                                Rect::from_min_size(
                                    Pos2::new(mini_card.left() + 7.0, mini_card.top() + 17.0),
                                    Vec2::new(mini_card.width() * 0.65, 3.5),
                                ),
                                CornerRadius::same(2),
                                with_alpha(tp.text_secondary, 110),
                            );

                            ui.add_space(10.0);
                            ui.horizontal(|ui| {
                                ui.vertical(|ui| {
                                    ui.label(
                                        RichText::new(theme_opt.label())
                                            .font(semibold_font(13.0))
                                            .color(if selected { p.accent } else { p.text_primary }),
                                    );
                                    ui.label(
                                        RichText::new(theme_opt.subtitle())
                                            .size(10.5)
                                            .color(p.text_secondary),
                                    );
                                });
                                if selected {
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        let (cr, _) = ui.allocate_exact_size(Vec2::splat(16.0), Sense::hover());
                                        paint_check_icon(ui.painter(), cr, p.accent);
                                    });
                                }
                            });
                        });
                    let hit = ui
                        .interact(resp.response.rect, card_id, Sense::click())
                        .on_hover_cursor(egui::CursorIcon::PointingHand);
                    ui.ctx().data_mut(|d| d.insert_temp(card_id, hit.hovered()));
                    if hit.clicked() {
                        self.select_theme(ctx, theme_opt);
                    }
                });
            }
        });
    }

    fn render_offline_banner(&self, ui: &mut egui::Ui, p: Palette) {
        draw_glass_panel(ui, 18, false, p, None, |ui| {
            ui.label(
                RichText::new("Background Host Offline")
                    .font(semibold_font(15.5))
                    .color(p.danger),
            );
            ui.add_space(4.0);
            ui.label(
                RichText::new("Start the Anox tray host to accept phone connections and manage Windows controls.")
                    .size(12.5)
                    .color(p.text_secondary),
            );
            ui.add_space(14.0);
            if primary_pill_button(ui, "Start Host", p).clicked() {
                self.bridge.send(WorkerAction::StartOrEnsureDaemon);
            }
        });
    }

    fn render_qr_card(
        &self,
        ui: &mut egui::Ui,
        qr_modules: &Option<(usize, Vec<bool>)>,
        qr_px: f32,
        p: Palette,
    ) {
        let card_r = if qr_px < 185.0 { 18 } else { 22 };
        if let Some((dim, cells)) = qr_modules {
            let dim = *dim;
            let pad = if qr_px < 185.0 { 13.0 } else { 16.0 };
            let (rect, _) = ui.allocate_exact_size(Vec2::splat(qr_px), Sense::hover());

            if !p.is_light {
                paint_soft_glow(
                    ui.painter(),
                    rect.center(),
                    qr_px * 0.78,
                    p.accent,
                    24,
                );
            }

            ui.painter().rect_filled(
                rect.expand(7.0).translate(Vec2::new(0.0, 7.0)),
                CornerRadius::same(card_r + 6),
                Color32::from_rgba_unmultiplied(0, 0, 0, if p.is_light { 12 } else { 38 }),
            );
            ui.painter().rect_filled(
                rect.expand(2.0).translate(Vec2::new(0.0, 2.5)),
                CornerRadius::same(card_r + 2),
                Color32::from_rgba_unmultiplied(0, 0, 0, if p.is_light { 14 } else { 42 }),
            );

            let accent_luma = (0.2126 * (p.accent.r() as f32)
                + 0.7152 * (p.accent.g() as f32)
                + 0.0722 * (p.accent.b() as f32))
                / 255.0;
            let qr_accent = if accent_luma > 0.65 { p.partner } else { p.accent };

            let card_bg = if p.is_light {
                Color32::from_rgb(0xFF, 0xFF, 0xFF)
            } else {
                blend_color(Color32::from_rgb(0xF1, 0xF4, 0xF7), qr_accent, 0.06)
            };
            let ink = if p.is_light {
                Color32::from_rgb(0x0D, 0x11, 0x17)
            } else {
                blend_color(Color32::from_rgb(0x0A, 0x0E, 0x13), qr_accent, 0.07)
            };
            let pupil_col = if p.is_light {
                ink
            } else {
                blend_color(ink, qr_accent, 0.18)
            };

            ui.painter()
                .rect_filled(rect, CornerRadius::same(card_r), card_bg);

            // Subtle optical viewfinder corner ticks inside the frosted pearl card
            let tick_len = if qr_px < 185.0 { 7.0 } else { 9.0 };
            let tick_in = 5.5_f32;
            let tick_s = Stroke::new(
                1.35,
                with_alpha(qr_accent, if p.is_light { 120 } else { 165 }),
            );
            let tl = rect.left_top() + Vec2::splat(tick_in);
            let tr = rect.right_top() + Vec2::new(-tick_in, tick_in);
            let bl = rect.left_bottom() + Vec2::new(tick_in, -tick_in);
            let br = rect.right_bottom() - Vec2::splat(tick_in);
            for (corner, sx, sy) in [
                (tl, 1.0_f32, 1.0_f32),
                (tr, -1.0_f32, 1.0_f32),
                (bl, 1.0_f32, -1.0_f32),
                (br, -1.0_f32, -1.0_f32),
            ] {
                ui.painter()
                    .line_segment([corner, corner + Vec2::new(tick_len * sx, 0.0)], tick_s);
                ui.painter()
                    .line_segment([corner, corner + Vec2::new(0.0, tick_len * sy)], tick_s);
            }

            let inner = rect.shrink(pad);
            let cell = inner.width() / (dim as f32);
            let center_mod = (dim as f32) * 0.5;
            let cut_half = (dim as f32 * 0.128).max(3.2);

            let is_data_dark = |r: usize, c: usize| -> bool {
                if r >= dim || c >= dim || is_finder_module(r, c, dim) {
                    return false;
                }
                let cx = (c as f32) + 0.5;
                let cy = (r as f32) + 0.5;
                if (cx - center_mod).abs() < cut_half && (cy - center_mod).abs() < cut_half {
                    return false;
                }
                cells.get(r * dim + c).copied().unwrap_or(false)
            };

            // Stylized rounded finder eyes (7x7 outer ring + theme-tinted 3x3 rounded pupil)
            for (fc, fr) in [
                (0.0_f32, 0.0_f32),
                ((dim.saturating_sub(7)) as f32, 0.0_f32),
                (0.0_f32, (dim.saturating_sub(7)) as f32),
            ] {
                let eye = Rect::from_min_size(
                    Pos2::new(inner.left() + fc * cell, inner.top() + fr * cell),
                    Vec2::splat(7.0 * cell),
                )
                .shrink(cell * 0.5);
                ui.painter().rect_stroke(
                    eye,
                    CornerRadius::same((cell * 1.55).round().max(3.0) as u8),
                    Stroke::new(cell * 0.96, ink),
                    StrokeKind::Middle,
                );
                let pupil = Rect::from_center_size(eye.center(), Vec2::splat(3.0 * cell));
                ui.painter().rect_filled(
                    pupil,
                    CornerRadius::same((cell * 0.95).round().max(2.0) as u8),
                    pupil_col,
                );
            }

            // Crisp uniform circular dot-matrix modules for clean modern contrast
            let dot_r = (cell * 0.435).max(0.85);
            for r in 0..dim {
                let cy = inner.top() + (r as f32 + 0.5) * cell;
                for c in 0..dim {
                    if !is_data_dark(r, c) {
                        continue;
                    }
                    let cx = inner.left() + (c as f32 + 0.5) * cell;
                    ui.painter().circle_filled(Pos2::new(cx, cy), dot_r, ink);
                }
            }

            // Centered Anox emblem inside a soft tinted squircle island
            let badge_sz = (inner.width() * 0.215).round().clamp(24.0, 44.0);
            let badge_rect = Rect::from_center_size(inner.center(), Vec2::splat(badge_sz));
            let badge_cr = (badge_sz * 0.28).round() as u8;
            ui.painter().rect(
                badge_rect,
                CornerRadius::same(badge_cr),
                card_bg,
                Stroke::new(
                    1.15,
                    with_alpha(qr_accent, if p.is_light { 90 } else { 125 }),
                ),
                StrokeKind::Inside,
            );
            paint_anox_logo(ui.painter(), badge_rect.shrink(badge_sz * 0.14), p);

            ui.painter().rect_stroke(
                rect,
                CornerRadius::same(card_r),
                Stroke::new(
                    1.0,
                    with_alpha(qr_accent, if p.is_light { 60 } else { 95 }),
                ),
                StrokeKind::Inside,
            );
        } else {
            let (rect, _) = ui.allocate_exact_size(Vec2::splat(qr_px), Sense::hover());
            ui.painter()
                .rect_filled(rect, CornerRadius::same(card_r), p.control_fill);
            ui.painter().text(
                rect.center(),
                egui::Align2::CENTER_CENTER,
                "Generating QR…",
                FontId::proportional(12.0),
                p.text_tertiary,
            );
        }
    }
}

#[inline]
fn is_finder_module(r: usize, c: usize, dim: usize) -> bool {
    (r < 7 && c < 7) || (r < 7 && c + 7 >= dim) || (r + 7 >= dim && c < 7)
}

fn friendly_app_label(raw: &str) -> &str {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return "Player";
    }
    let tail = trimmed.rsplit(['\\', '/']).next().unwrap_or(trimmed);
    let no_bang = tail.split('!').next().unwrap_or(tail);
    let no_exe = no_bang
        .strip_suffix(".exe")
        .or_else(|| no_bang.strip_suffix(".EXE"))
        .unwrap_or(no_bang);
    if let Some((head, rest)) = no_exe.split_once('.')
        && !head.is_empty()
        && rest.len() > 8
    {
        return head;
    }
    no_exe
}

fn format_duration(secs: u64) -> String {
    let h = secs / 3600;
    let m = (secs % 3600) / 60;
    let s = secs % 60;
    if h > 0 {
        format!("{h}h {m}m")
    } else if m > 0 {
        format!("{m}m {s}s")
    } else {
        format!("{s}s")
    }
}

fn format_ms(ms: u64) -> String {
    let total_secs = ms / 1000;
    let m = total_secs / 60;
    let s = total_secs % 60;
    format!("{m:02}:{s:02}")
}

fn format_bytes(bytes: u64) -> String {
    if bytes >= 1024 * 1024 {
        format!("{:.1} MB", (bytes as f64) / (1024.0 * 1024.0))
    } else if bytes >= 1024 {
        format!("{} KB", (bytes / 1024).max(1))
    } else {
        format!("{bytes} B")
    }
}

fn truncate(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        s.to_string()
    } else {
        let head: String = s.chars().take(max_chars.saturating_sub(1)).collect();
        format!("{head}…")
    }
}

fn open_path_in_shell(path: &str) {
    let _ = Command::new("explorer.exe")
        .arg(path)
        .creation_flags(CREATE_NO_WINDOW)
        .spawn();
}

fn install_firewall_uac(control_port: u16) -> Result<(), String> {
    let mut candidates: Vec<PathBuf> = Vec::new();
    if let Ok(cur) = std::env::current_exe()
        && let Some(dir) = cur.parent()
    {
        candidates.push(dir.join("anox-host.exe"));
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        let local = PathBuf::from(local);
        candidates.push(local.join("Anox").join("anox-host.exe"));
        candidates.push(local.join("AnoxRemote").join("bin").join("anox-host.exe"));
    }
    if let Some(host_exe) = candidates.into_iter().find(|p| p.is_file()) {
        let host_str = host_exe.display().to_string().replace('\'', "''");
        let ps = format!(
            "Start-Process -FilePath '{host_str}' -ArgumentList '--install-firewall','--port','{control_port}' -Verb RunAs"
        );
        return Command::new("powershell")
            .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &ps])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map(|_| ())
            .map_err(|e| format!("Could not trigger UAC firewall prompt: {e}"));
    }
    Err("Could not locate anox-host.exe for elevated firewall install".into())
}
