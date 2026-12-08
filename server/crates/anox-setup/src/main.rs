//! Anox Windows Installer & Uninstaller (`anox-setup.exe`).
//!
//! Self-contained, minimalist Obsidian Setup wizard that extracts `anox-host.exe` &
//! `anox-app.exe`, creates Start Menu & Desktop shortcuts with the custom Anox icon,
//! registers Anox in Windows Installed Apps (`Add/Remove Programs`), optionally sets
//! login auto-start + Windows Firewall rules, and provides a full `--uninstall` mode.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver};
use std::thread;

use anyhow::Result;
use eframe::egui::{
    self, Align, CornerRadius, Frame, Layout, Margin, Pos2, Rect, RichText, Sense, Stroke,
    StrokeKind, Vec2, ViewportCommand,
};

mod install;
mod ui;

use install::{InstallOptions, ProgressUpdate, default_install_dir, has_embedded_payloads};
use ui::{
    chrome_close_min, danger_button, draw_card, hairline, install_fonts_and_visuals, obsidian,
    paint_anox_badge, paint_check, paint_glow_backdrop, primary_button, semibold, subtle_button,
    toggle_row, with_alpha,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Screen {
    InstallReady,
    Installing,
    InstallDone,
    UninstallConfirm,
    Uninstalling,
    UninstallDone,
}

fn main() -> Result<()> {
    let uninstall_mode = std::env::args().any(|a| a == "--uninstall");
    let icon_rgba = anox_platform::build_anox_icon_rgba(32);
    let app_icon = egui::IconData {
        rgba: icon_rgba,
        width: 32,
        height: 32,
    };

    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_title(if uninstall_mode {
                "Uninstall Anox"
            } else {
                "Anox Setup"
            })
            .with_inner_size([660.0, 490.0])
            .with_min_inner_size([600.0, 460.0])
            .with_decorations(false)
            .with_resizable(false)
            .with_icon(app_icon),
        ..Default::default()
    };

    eframe::run_native(
        "anox-setup",
        options,
        Box::new(move |cc| Ok(Box::new(SetupApp::new(cc, uninstall_mode)))),
    )
    .map_err(|err| anyhow::anyhow!("anox-setup exited with error: {err}"))
}

struct SetupApp {
    screen: Screen,
    install_dir_text: String,
    create_shortcuts: bool,
    autostart: bool,
    install_firewall: bool,
    wipe_user_data: bool,
    rounded_applied: bool,
    progress: f32,
    status_line: String,
    error_msg: Option<String>,
    warning_msg: Option<String>,
    rx: Option<Receiver<ProgressUpdate>>,
    self_delete_armed: bool,
}

impl SetupApp {
    fn new(cc: &eframe::CreationContext<'_>, uninstall_mode: bool) -> Self {
        install_fonts_and_visuals(&cc.egui_ctx);

        let default_dir = if uninstall_mode {
            std::env::current_exe()
                .ok()
                .and_then(|p| p.parent().map(|d| d.to_path_buf()))
                .unwrap_or_else(default_install_dir)
        } else {
            default_install_dir()
        };

        Self {
            screen: if uninstall_mode {
                Screen::UninstallConfirm
            } else {
                Screen::InstallReady
            },
            install_dir_text: default_dir.display().to_string(),
            create_shortcuts: true,
            autostart: true,
            install_firewall: true,
            wipe_user_data: false,
            rounded_applied: false,
            progress: 0.0,
            status_line: "Preparing…".into(),
            error_msg: None,
            warning_msg: None,
            rx: None,
            self_delete_armed: false,
        }
    }

    fn begin_install(&mut self, ctx: &egui::Context) {
        let dir = PathBuf::from(self.install_dir_text.trim());
        let opts = InstallOptions {
            install_dir: if dir.as_os_str().is_empty() {
                default_install_dir()
            } else {
                dir
            },
            create_shortcuts: self.create_shortcuts,
            autostart: self.autostart,
            install_firewall: self.install_firewall,
            reset_welcome: true,
        };
        let (tx, rx) = mpsc::channel();
        self.rx = Some(rx);
        self.progress = 0.05;
        self.status_line = "Starting installation…".into();
        self.error_msg = None;
        self.warning_msg = None;
        self.screen = Screen::Installing;
        let ctx_bg = ctx.clone();
        thread::spawn(move || {
            install::run_install(opts, &tx);
            ctx_bg.request_repaint();
        });
    }

    fn begin_uninstall(&mut self, ctx: &egui::Context) {
        let dir = PathBuf::from(self.install_dir_text.trim());
        let wipe = self.wipe_user_data;
        let (tx, rx) = mpsc::channel();
        self.rx = Some(rx);
        self.progress = 0.05;
        self.status_line = "Starting uninstall…".into();
        self.error_msg = None;
        self.screen = Screen::Uninstalling;
        let ctx_bg = ctx.clone();
        thread::spawn(move || {
            install::run_uninstall(&dir, wipe, &tx);
            ctx_bg.request_repaint();
        });
    }
}

impl eframe::App for SetupApp {
    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        if !self.rounded_applied {
            anox_platform::apps::round_own_windows();
            self.rounded_applied = true;
        }

        if let Some(rx) = &self.rx {
            let mut finished = false;
            while let Ok(upd) = rx.try_recv() {
                self.progress = upd.fraction;
                self.status_line = upd.status;
                if let Some(e) = upd.error {
                    self.error_msg = Some(e);
                }
                if let Some(w) = upd.warning {
                    self.warning_msg = Some(w);
                }
                if upd.done {
                    finished = true;
                }
            }
            if finished {
                self.rx = None;
                match self.screen {
                    Screen::Installing => self.screen = Screen::InstallDone,
                    Screen::Uninstalling => {
                        self.screen = Screen::UninstallDone;
                        self.self_delete_armed = true;
                    }
                    _ => {}
                }
            }
        }

        if matches!(self.screen, Screen::Installing | Screen::Uninstalling) {
            ctx.request_repaint_after(std::time::Duration::from_millis(32));
        }

        let p = obsidian();
        egui::CentralPanel::default()
            .frame(Frame::new().fill(p.ground).inner_margin(Margin::ZERO))
            .show(ui, |ui| {
                let win_rect = ui.max_rect();
                paint_glow_backdrop(ui.painter(), win_rect);

                Frame::NONE
                    .inner_margin(Margin::symmetric(28, 22))
                    .show(ui, |ui| {
                        ui.set_min_size(win_rect.size() - Vec2::new(56.0, 44.0));

                        // Top Drag Header
                        let top = ui.horizontal(|ui| {
                            let (badge_rect, _) =
                                ui.allocate_exact_size(Vec2::splat(26.0), Sense::hover());
                            paint_anox_badge(ui.painter(), badge_rect, 7);
                            ui.add_space(6.0);
                            ui.label(
                                RichText::new("Anox Setup")
                                    .font(semibold(14.5))
                                    .color(p.text_primary),
                            );
                            ui.label(
                                RichText::new("v0.1.0")
                                    .size(11.0)
                                    .color(p.text_tertiary),
                            );

                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                let busy = matches!(self.screen, Screen::Installing | Screen::Uninstalling);
                                if !busy && chrome_close_min(ui, true).clicked() {
                                    if self.self_delete_armed {
                                        install::schedule_self_delete(&PathBuf::from(
                                            self.install_dir_text.trim(),
                                        ));
                                    }
                                    ctx.send_viewport_cmd(ViewportCommand::Close);
                                }
                                if chrome_close_min(ui, false).clicked() {
                                    ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
                                }
                            });
                        });
                        let drag_rect = Rect::from_min_max(
                            top.response.rect.min,
                            Pos2::new(top.response.rect.right() - 72.0, top.response.rect.bottom()),
                        );
                        if ui
                            .interact(drag_rect, ui.make_persistent_id("setup-drag"), Sense::drag())
                            .drag_started()
                        {
                            ctx.send_viewport_cmd(ViewportCommand::StartDrag);
                        }

                        ui.add_space(18.0);

                        match self.screen {
                            Screen::InstallReady => self.render_install_ready(ui, &ctx),
                            Screen::Installing => self.render_progress(ui, false),
                            Screen::InstallDone => self.render_install_done(ui, &ctx),
                            Screen::UninstallConfirm => self.render_uninstall_confirm(ui, &ctx),
                            Screen::Uninstalling => self.render_progress(ui, true),
                            Screen::UninstallDone => self.render_uninstall_done(ui, &ctx),
                        }
                    });

                ui.painter().rect_stroke(
                    win_rect.shrink(0.5),
                    CornerRadius::ZERO,
                    Stroke::new(1.0, p.rim_subtle),
                    StrokeKind::Inside,
                );
            });
    }
}

impl SetupApp {
    fn render_install_ready(&mut self, ui: &mut egui::Ui, ctx: &egui::Context) {
        let p = obsidian();
        ui.horizontal(|ui| {
            let (hero_rect, _) = ui.allocate_exact_size(Vec2::splat(48.0), Sense::hover());
            paint_anox_badge(ui.painter(), hero_rect, 12);
            ui.add_space(12.0);
            ui.vertical(|ui| {
                ui.label(
                    RichText::new("Install Anox for Windows")
                        .font(semibold(21.0))
                        .color(p.text_primary),
                );
                ui.label(
                    RichText::new("Lightweight background tray host + minimalist Desktop Control Center.")
                        .size(12.5)
                        .color(p.text_secondary),
                );
            });
        });

        ui.add_space(18.0);

        draw_card(ui, 16, Margin::ZERO, |ui| {
            Frame::NONE
                .inner_margin(Margin::symmetric(18, 12))
                .show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.horizontal(|ui| {
                        ui.label(
                            RichText::new("Install location")
                                .font(semibold(12.5))
                                .color(p.text_primary),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if subtle_button(ui, "Reset",).clicked() {
                                self.install_dir_text = default_install_dir().display().to_string();
                            }
                            ui.add_sized(
                                Vec2::new(340.0, 26.0),
                                egui::TextEdit::singleline(&mut self.install_dir_text),
                            );
                        });
                    });
                });
            hairline(ui, 18.0);
            toggle_row(
                ui,
                "opt-shortcuts",
                "Create Start Menu & Desktop shortcuts",
                "Adds Anox launch shortcuts with custom icon and Installed Apps uninstaller",
                &mut self.create_shortcuts,
            );
            hairline(ui, 18.0);
            toggle_row(
                ui,
                "opt-autostart",
                "Start Anox daemon automatically at login",
                "Keeps your phone ready to pair in ~6 MB of memory",
                &mut self.autostart,
            );
            hairline(ui, 18.0);
            toggle_row(
                ui,
                "opt-firewall",
                "Add Windows Firewall inbound rules",
                "Allows phone connections on TCP 47632 & UDP 47633 (asks for UAC once)",
                &mut self.install_firewall,
            );
        });

        let space = (ui.available_height() - 44.0).max(16.0);
        ui.add_space(space);

        ui.horizontal(|ui| {
            let mode_note = if has_embedded_payloads() {
                "Self-contained package · Offline ready"
            } else {
                "Side-by-side binary mode"
            };
            ui.label(
                RichText::new(mode_note)
                    .size(11.0)
                    .color(p.text_tertiary),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if primary_button(ui, "Install Anox").clicked() {
                    self.begin_install(ctx);
                }
            });
        });
    }

    fn render_progress(&self, ui: &mut egui::Ui, uninstalling: bool) {
        let p = obsidian();
        ui.add_space(36.0);
        draw_card(ui, 18, Margin::same(28), |ui| {
            ui.vertical_centered(|ui| {
                let (badge_rect, _) = ui.allocate_exact_size(Vec2::splat(52.0), Sense::hover());
                paint_anox_badge(ui.painter(), badge_rect, 13);
                ui.add_space(18.0);
                ui.label(
                    RichText::new(if uninstalling {
                        "Removing Anox…"
                    } else {
                        "Installing Anox…"
                    })
                    .font(semibold(20.0))
                    .color(p.text_primary),
                );
                ui.add_space(6.0);
                ui.label(
                    RichText::new(&self.status_line)
                        .size(12.5)
                        .color(p.text_secondary),
                );
                ui.add_space(22.0);

                let bar_w = 420.0f32.min(ui.available_width());
                let (bar_rect, _) = ui.allocate_exact_size(Vec2::new(bar_w, 6.0), Sense::hover());
                ui.painter().rect_filled(
                    bar_rect,
                    CornerRadius::same(3),
                    p.control_fill,
                );
                let fill_w = (bar_w * self.progress.clamp(0.04, 1.0)).max(12.0);
                let fill_rect = Rect::from_min_size(bar_rect.min, Vec2::new(fill_w, 6.0));
                ui.painter()
                    .rect_filled(fill_rect, CornerRadius::same(3), p.accent);
                ui.add_space(10.0);
                ui.label(
                    RichText::new(format!("{:.0}%", (self.progress * 100.0).clamp(0.0, 100.0)))
                        .size(11.0)
                        .color(p.text_tertiary)
                        .monospace(),
                );
            });
        });
    }

    fn render_install_done(&self, ui: &mut egui::Ui, ctx: &egui::Context) {
        let p = obsidian();
        ui.add_space(26.0);
        draw_card(ui, 18, Margin::same(28), |ui| {
            ui.vertical_centered(|ui| {
                if let Some(ref err) = self.error_msg {
                    ui.label(
                        RichText::new("Installation Failed")
                            .font(semibold(20.0))
                            .color(p.danger),
                    );
                    ui.add_space(8.0);
                    ui.label(RichText::new(err).size(12.5).color(p.text_secondary));
                } else {
                    let (check_rect, _) = ui.allocate_exact_size(Vec2::splat(48.0), Sense::hover());
                    ui.painter().circle_filled(
                        check_rect.center(),
                        24.0,
                        with_alpha(p.success, 32),
                    );
                    paint_check(ui.painter(), check_rect.shrink(10.0), p.success);
                    ui.add_space(16.0);
                    ui.label(
                        RichText::new("Anox is ready")
                            .font(semibold(22.0))
                            .color(p.text_primary),
                    );
                    ui.add_space(6.0);
                    ui.label(
                        RichText::new(format!("Installed cleanly to {}", self.install_dir_text))
                            .size(12.0)
                            .color(p.text_secondary),
                    );
                    if let Some(ref warn) = self.warning_msg {
                        ui.add_space(8.0);
                        ui.label(
                            RichText::new(warn)
                                .size(11.5)
                                .color(p.text_tertiary),
                        );
                    }
                    ui.add_space(24.0);
                    ui.horizontal(|ui| {
                        let pad = ((ui.available_width() - 250.0) * 0.5).max(0.0);
                        ui.add_space(pad);
                        if primary_button(ui, "Launch Welcome Setup").clicked() {
                            install::launch_installed_anox(&PathBuf::from(self.install_dir_text.trim()));
                            ctx.send_viewport_cmd(ViewportCommand::Close);
                        }
                        if subtle_button(ui, "Close").clicked() {
                            ctx.send_viewport_cmd(ViewportCommand::Close);
                        }
                    });
                }
            });
        });
    }

    fn render_uninstall_confirm(&mut self, ui: &mut egui::Ui, ctx: &egui::Context) {
        let p = obsidian();
        ui.horizontal(|ui| {
            let (hero_rect, _) = ui.allocate_exact_size(Vec2::splat(48.0), Sense::hover());
            paint_anox_badge(ui.painter(), hero_rect, 12);
            ui.add_space(12.0);
            ui.vertical(|ui| {
                ui.label(
                    RichText::new("Uninstall Anox")
                        .font(semibold(21.0))
                        .color(p.text_primary),
                );
                ui.label(
                    RichText::new(format!("Removes Anox Host & Control Center from {}", self.install_dir_text))
                        .size(12.5)
                        .color(p.text_secondary),
                );
            });
        });

        ui.add_space(22.0);
        draw_card(ui, 16, Margin::ZERO, |ui| {
            toggle_row(
                ui,
                "un-wipe",
                "Remove paired phones & saved settings",
                "Deletes trusted devices and theme preferences in AppData\\Local\\AnoxRemote",
                &mut self.wipe_user_data,
            );
        });

        let space = (ui.available_height() - 44.0).max(16.0);
        ui.add_space(space);
        ui.horizontal(|ui| {
            if subtle_button(ui, "Cancel").clicked() {
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if danger_button(ui, "Uninstall Anox").clicked() {
                    self.begin_uninstall(ctx);
                }
            });
        });
    }

    fn render_uninstall_done(&self, ui: &mut egui::Ui, ctx: &egui::Context) {
        let p = obsidian();
        ui.add_space(36.0);
        draw_card(ui, 18, Margin::same(28), |ui| {
            ui.vertical_centered(|ui| {
                ui.label(
                    RichText::new("Anox has been uninstalled")
                        .font(semibold(20.0))
                        .color(p.text_primary),
                );
                ui.add_space(8.0);
                ui.label(
                    RichText::new("All shortcuts, startup entries, and application binaries have been removed.")
                        .size(12.5)
                        .color(p.text_secondary),
                );
                ui.add_space(22.0);
                if primary_button(ui, "Done").clicked() {
                    if self.self_delete_armed {
                        install::schedule_self_delete(&PathBuf::from(self.install_dir_text.trim()));
                    }
                    ctx.send_viewport_cmd(ViewportCommand::Close);
                }
            });
        });
    }
}
