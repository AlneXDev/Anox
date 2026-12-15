//! Minimalist Obsidian / Alabaster / Glass desktop design tokens, native Windows typography,
//! custom geometric vector icons, diffused ambient shadows, and whisper-quiet controls.

use std::collections::BTreeMap;
use std::fs;
use std::sync::Arc;

use eframe::egui::{
    self, Align, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, Frame, Layout,
    Margin, Mesh, Pos2, Rect, RichText, Sense, Shape, Stroke, StrokeKind, Vec2,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DesktopTheme {
    Flux,
    Anox,
    Paper,
    Forest,
    Ocean,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransportIcon {
    Prev,
    Play,
    Pause,
    Next,
}

impl DesktopTheme {
    pub const ALL: [Self; 5] = [
        Self::Flux,
        Self::Anox,
        Self::Paper,
        Self::Forest,
        Self::Ocean,
    ];

    pub fn id(self) -> &'static str {
        match self {
            Self::Flux => "flux",
            Self::Anox => "anox",
            Self::Paper => "paper",
            Self::Forest => "forest",
            Self::Ocean => "ocean",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Flux => "Flux",
            Self::Anox => "Obsidian",
            Self::Paper => "Alabaster",
            Self::Forest => "Forest",
            Self::Ocean => "Cobalt",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            Self::Flux => "Liquid cyan & lime",
            Self::Anox => "Pure monochrome silk",
            Self::Paper => "Warm daylight ink",
            Self::Forest => "Deep sage canopy",
            Self::Ocean => "Midnight abyss ice",
        }
    }

    pub fn from_id(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "anox" | "obsidian" => Self::Anox,
            "paper" | "alabaster" | "light" => Self::Paper,
            "forest" => Self::Forest,
            "ocean" | "cobalt" => Self::Ocean,
            _ => Self::Flux,
        }
    }

    pub fn next(self) -> Self {
        match self {
            Self::Flux => Self::Anox,
            Self::Anox => Self::Paper,
            Self::Paper => Self::Forest,
            Self::Forest => Self::Ocean,
            Self::Ocean => Self::Flux,
        }
    }

    pub fn palette(self) -> Palette {
        match self {
            Self::Flux => Palette {
                is_light: false,
                ground: Color32::from_rgb(0x07, 0x11, 0x15),
                rail_bg: Color32::from_rgba_unmultiplied(0x0A, 0x16, 0x1C, 248),
                glass_fill: Color32::from_rgba_unmultiplied(0x0E, 0x1C, 0x23, 232),
                glass_chrome: Color32::from_rgba_unmultiplied(0x13, 0x24, 0x2C, 244),
                control_fill: Color32::from_rgba_unmultiplied(0x19, 0x2E, 0x37, 224),
                control_hover: Color32::from_rgba_unmultiplied(0x22, 0x3D, 0x48, 242),
                hairline: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 13),
                rim_subtle: Color32::from_rgba_unmultiplied(0x5C, 0xEE, 0xE0, 34),
                accent: Color32::from_rgb(0x5C, 0xEE, 0xE0),
                on_accent: Color32::from_rgb(0x04, 0x16, 0x14),
                partner: Color32::from_rgb(0xA4, 0xFA, 0x68),
                success: Color32::from_rgb(0x4C, 0xE8, 0x92),
                danger: Color32::from_rgb(0xF5, 0x72, 0x72),
                text_primary: Color32::from_rgb(0xF0, 0xF9, 0xF8),
                text_secondary: Color32::from_rgb(0x90, 0xAE, 0xB2),
                text_tertiary: Color32::from_rgb(0x65, 0x85, 0x8B),
            },
            Self::Anox => Palette {
                is_light: false,
                ground: Color32::from_rgb(0x07, 0x08, 0x0B),
                rail_bg: Color32::from_rgba_unmultiplied(0x0B, 0x0C, 0x10, 248),
                glass_fill: Color32::from_rgba_unmultiplied(0x11, 0x13, 0x18, 234),
                glass_chrome: Color32::from_rgba_unmultiplied(0x15, 0x18, 0x1F, 244),
                control_fill: Color32::from_rgba_unmultiplied(0x1C, 0x20, 0x29, 224),
                control_hover: Color32::from_rgba_unmultiplied(0x27, 0x2C, 0x38, 242),
                hairline: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 13),
                rim_subtle: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 20),
                accent: Color32::from_rgb(0xE8, 0xED, 0xF5),
                on_accent: Color32::from_rgb(0x09, 0x0A, 0x0D),
                partner: Color32::from_rgb(0x7E, 0x94, 0xB8),
                success: Color32::from_rgb(0x36, 0xD7, 0x9B),
                danger: Color32::from_rgb(0xF5, 0x72, 0x72),
                text_primary: Color32::from_rgb(0xF3, 0xF5, 0xF8),
                text_secondary: Color32::from_rgb(0x98, 0xA0, 0xAE),
                text_tertiary: Color32::from_rgb(0x6D, 0x76, 0x85),
            },
            Self::Paper => Palette {
                is_light: true,
                ground: Color32::from_rgb(0xF3, 0xF5, 0xF8),
                rail_bg: Color32::from_rgba_unmultiplied(0xEC, 0xEF, 0xF3, 248),
                glass_fill: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 246),
                glass_chrome: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 252),
                control_fill: Color32::from_rgba_unmultiplied(0xE9, 0xEC, 0xF1, 228),
                control_hover: Color32::from_rgba_unmultiplied(0xDE, 0xE3, 0xEB, 244),
                hairline: Color32::from_rgba_unmultiplied(0x0B, 0x0E, 0x14, 16),
                rim_subtle: Color32::from_rgba_unmultiplied(0x0B, 0x0E, 0x14, 24),
                accent: Color32::from_rgb(0x13, 0x16, 0x1C),
                on_accent: Color32::from_rgb(0xF9, 0xFA, 0xFC),
                partner: Color32::from_rgb(0x5E, 0x6A, 0x7E),
                success: Color32::from_rgb(0x0A, 0x7B, 0x54),
                danger: Color32::from_rgb(0xD9, 0x3D, 0x4C),
                text_primary: Color32::from_rgb(0x10, 0x13, 0x18),
                text_secondary: Color32::from_rgb(0x56, 0x5F, 0x6C),
                text_tertiary: Color32::from_rgb(0x7B, 0x84, 0x92),
            },
            Self::Forest => Palette {
                is_light: false,
                ground: Color32::from_rgb(0x07, 0x0B, 0x09),
                rail_bg: Color32::from_rgba_unmultiplied(0x0A, 0x10, 0x0D, 246),
                glass_fill: Color32::from_rgba_unmultiplied(0x0F, 0x16, 0x13, 232),
                glass_chrome: Color32::from_rgba_unmultiplied(0x13, 0x1C, 0x17, 244),
                control_fill: Color32::from_rgba_unmultiplied(0x19, 0x24, 0x1E, 224),
                control_hover: Color32::from_rgba_unmultiplied(0x22, 0x32, 0x29, 242),
                hairline: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 13),
                rim_subtle: Color32::from_rgba_unmultiplied(0x3C, 0xE0, 0x94, 26),
                accent: Color32::from_rgb(0x3C, 0xE0, 0x94),
                on_accent: Color32::from_rgb(0x05, 0x14, 0x0C),
                partner: Color32::from_rgb(0x23, 0xA8, 0x73),
                success: Color32::from_rgb(0x3C, 0xE0, 0x94),
                danger: Color32::from_rgb(0xF5, 0x72, 0x72),
                text_primary: Color32::from_rgb(0xF2, 0xF6, 0xF4),
                text_secondary: Color32::from_rgb(0x94, 0xA6, 0x9D),
                text_tertiary: Color32::from_rgb(0x69, 0x7D, 0x73),
            },
            Self::Ocean => Palette {
                is_light: false,
                ground: Color32::from_rgb(0x07, 0x0A, 0x10),
                rail_bg: Color32::from_rgba_unmultiplied(0x0A, 0x0F, 0x17, 246),
                glass_fill: Color32::from_rgba_unmultiplied(0x0F, 0x16, 0x21, 232),
                glass_chrome: Color32::from_rgba_unmultiplied(0x13, 0x1C, 0x2A, 244),
                control_fill: Color32::from_rgba_unmultiplied(0x1A, 0x24, 0x35, 224),
                control_hover: Color32::from_rgba_unmultiplied(0x23, 0x31, 0x47, 242),
                hairline: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 13),
                rim_subtle: Color32::from_rgba_unmultiplied(0x5B, 0xBF, 0xFF, 28),
                accent: Color32::from_rgb(0x5B, 0xBF, 0xFF),
                on_accent: Color32::from_rgb(0x06, 0x12, 0x1F),
                partner: Color32::from_rgb(0x35, 0xD6, 0xC8),
                success: Color32::from_rgb(0x36, 0xD7, 0x9B),
                danger: Color32::from_rgb(0xF5, 0x72, 0x72),
                text_primary: Color32::from_rgb(0xF0, 0xF5, 0xFA),
                text_secondary: Color32::from_rgb(0x92, 0xA4, 0xBA),
                text_tertiary: Color32::from_rgb(0x68, 0x7C, 0x93),
            },
        }
    }
}

#[derive(Clone, Copy)]
pub struct Palette {
    pub is_light: bool,
    pub ground: Color32,
    pub rail_bg: Color32,
    pub glass_fill: Color32,
    pub glass_chrome: Color32,
    pub control_fill: Color32,
    pub control_hover: Color32,
    pub hairline: Color32,
    pub rim_subtle: Color32,
    pub accent: Color32,
    pub on_accent: Color32,
    pub partner: Color32,
    pub success: Color32,
    pub danger: Color32,
    pub text_primary: Color32,
    pub text_secondary: Color32,
    pub text_tertiary: Color32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NavIcon {
    Home,
    Overview,
    Media,
    Displays,
    Devices,
    Settings,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WindowControlKind {
    Minimize,
    Maximize,
    Restore,
    Close,
}

pub fn with_alpha(col: Color32, alpha: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(col.r(), col.g(), col.b(), alpha)
}

pub fn blend_color(a: Color32, b: Color32, t: f32) -> Color32 {
    let t = t.clamp(0.0, 1.0);
    let mix = |x: u8, y: u8| -> u8 { ((x as f32) + ((y as f32) - (x as f32)) * t).round() as u8 };
    Color32::from_rgba_unmultiplied(
        mix(a.r(), b.r()),
        mix(a.g(), b.g()),
        mix(a.b(), b.b()),
        mix(a.a(), b.a()),
    )
}

/// Loads native Windows Segoe UI Variable / Semibold & Consolas fonts into `egui`.
pub fn install_system_fonts(ctx: &egui::Context) {
    let mut defs = FontDefinitions::default();
    let fonts_dir = std::env::var_os("SystemRoot")
        .map(|r| std::path::PathBuf::from(r).join("Fonts"))
        .unwrap_or_else(|| std::path::PathBuf::from(r"C:\Windows\Fonts"));

    let prop_bytes = fs::read(fonts_dir.join("SegUIVar.ttf"))
        .or_else(|_| fs::read(fonts_dir.join("segoeui.ttf")))
        .ok();
    if let Some(bytes) = prop_bytes {
        defs.font_data.insert(
            "win_ui".to_owned(),
            Arc::new(FontData::from_owned(bytes)),
        );
        if let Some(list) = defs.families.get_mut(&FontFamily::Proportional) {
            list.insert(0, "win_ui".to_owned());
        }
    }

    let mut sb_list = Vec::new();
    if let Ok(sb) = fs::read(fonts_dir.join("seguisb.ttf")) {
        defs.font_data.insert(
            "win_ui_semibold".to_owned(),
            Arc::new(FontData::from_owned(sb)),
        );
        sb_list.push("win_ui_semibold".to_owned());
    }
    if let Some(prop) = defs.families.get(&FontFamily::Proportional) {
        for f in prop {
            if f != "win_ui_semibold" {
                sb_list.push(f.clone());
            }
        }
    }
    defs.families
        .insert(FontFamily::Name("semibold".into()), sb_list);

    if let Ok(mono) = fs::read(fonts_dir.join("consola.ttf")) {
        defs.font_data.insert(
            "win_mono".to_owned(),
            Arc::new(FontData::from_owned(mono)),
        );
        if let Some(list) = defs.families.get_mut(&FontFamily::Monospace) {
            list.insert(0, "win_mono".to_owned());
        }
    }

    ctx.set_fonts(defs);

    let mut style = (*ctx.style_of(egui::Theme::Dark)).clone();
    style.spacing.item_spacing = Vec2::new(8.0, 6.0);
    style.spacing.button_padding = Vec2::new(14.0, 6.0);
    style.spacing.scroll.floating = false;
    style.spacing.scroll.bar_width = 6.0;
    style.spacing.scroll.bar_inner_margin = 10.0;
    style.spacing.scroll.bar_outer_margin = 2.0;
    style.spacing.scroll.handle_min_length = 28.0;
    style.visuals.text_cursor.stroke = Stroke::new(1.5, Color32::WHITE);
    style.text_styles = BTreeMap::from([
        (egui::TextStyle::Small, egui::FontId::proportional(11.0)),
        (egui::TextStyle::Body, egui::FontId::proportional(13.0)),
        (egui::TextStyle::Button, egui::FontId::proportional(12.5)),
        (egui::TextStyle::Heading, egui::FontId::proportional(20.0)),
        (egui::TextStyle::Monospace, egui::FontId::monospace(12.5)),
    ]);
    ctx.set_style_of(egui::Theme::Dark, style.clone());
    ctx.set_style_of(egui::Theme::Light, style);
}

pub fn semibold_font(size: f32) -> egui::FontId {
    egui::FontId::new(size, FontFamily::Name("semibold".into()))
}

pub fn apply_dark_theme(ctx: &egui::Context, p: Palette) {
    let mut visuals = if p.is_light {
        egui::Visuals::light()
    } else {
        egui::Visuals::dark()
    };
    visuals.panel_fill = p.ground;
    visuals.window_fill = p.glass_fill;
    visuals.extreme_bg_color = p.ground;
    visuals.faint_bg_color = p.control_fill;
    visuals.text_cursor.stroke = Stroke::new(1.5, p.text_primary);
    visuals.widgets.noninteractive.bg_fill = Color32::TRANSPARENT;
    visuals.widgets.noninteractive.fg_stroke = Stroke::new(1.0, p.text_secondary);
    visuals.widgets.inactive.bg_fill = p.control_fill;
    visuals.widgets.inactive.weak_bg_fill = p.control_fill;
    visuals.widgets.inactive.bg_stroke = Stroke::NONE;
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0, p.text_primary);
    visuals.widgets.hovered.bg_fill = p.control_hover;
    visuals.widgets.hovered.weak_bg_fill = p.control_hover;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0, p.rim_subtle);
    visuals.widgets.hovered.fg_stroke = Stroke::new(1.0, p.text_primary);
    visuals.widgets.active.bg_fill = with_alpha(p.accent, 36);
    visuals.widgets.active.weak_bg_fill = with_alpha(p.accent, 36);
    visuals.widgets.active.fg_stroke = Stroke::new(1.0, p.text_primary);
    visuals.selection.bg_fill = with_alpha(p.accent, 48);
    visuals.selection.stroke = Stroke::new(1.0, p.accent);

    ctx.all_styles_mut(|style| {
        style.spacing.item_spacing = Vec2::new(8.0, 6.0);
        style.spacing.button_padding = Vec2::new(14.0, 6.0);
        style.visuals = visuals.clone();
    });
}

pub fn draw_ambient_backdrop(painter: &egui::Painter, rect: Rect, p: Palette) {
    let glow_a = with_alpha(p.accent, if p.is_light { 16 } else { 20 });
    let glow_b = with_alpha(p.partner, if p.is_light { 12 } else { 15 });
    let zero = Color32::TRANSPARENT;

    // Top-right soft radial accent wash built as a lightweight triangle fan (0 texture cost).
    let tr_center = Pos2::new(rect.right() - rect.width() * 0.14, rect.top() + rect.height() * 0.08);
    let tr_radius = rect.width().max(rect.height()) * 0.62;
    push_radial_fan(painter, tr_center, tr_radius, glow_a, zero);

    // Bottom-left soft secondary partner wash.
    let bl_center = Pos2::new(rect.left() + rect.width() * 0.20, rect.bottom() - rect.height() * 0.04);
    let bl_radius = rect.width().max(rect.height()) * 0.48;
    push_radial_fan(painter, bl_center, bl_radius, glow_b, zero);
}

fn push_radial_fan(
    painter: &egui::Painter,
    center: Pos2,
    radius: f32,
    inner: Color32,
    outer: Color32,
) {
    const SEGMENTS: usize = 24;
    let mut mesh = Mesh::default();
    mesh.vertices.push(egui::epaint::Vertex {
        pos: center,
        uv: Pos2::ZERO,
        color: inner,
    });
    for i in 0..=SEGMENTS {
        let ang = (i as f32 / SEGMENTS as f32) * std::f32::consts::TAU;
        let (s, c) = ang.sin_cos();
        mesh.vertices.push(egui::epaint::Vertex {
            pos: Pos2::new(center.x + c * radius, center.y + s * radius),
            uv: Pos2::ZERO,
            color: outer,
        });
    }
    for i in 1..=SEGMENTS as u32 {
        mesh.add_triangle(0, i, i + 1);
    }
    painter.add(Shape::mesh(mesh));
}

pub fn draw_glass_panel(
    ui: &mut egui::Ui,
    chrome: bool,
    p: Palette,
    custom_margin: Option<Margin>,
    content: impl FnOnce(&mut egui::Ui),
) {
    let resp = Frame::NONE
        .fill(if chrome { p.glass_chrome } else { p.glass_fill })
        .stroke(Stroke::new(1.0, p.rim_subtle))
        .corner_radius(CornerRadius::same(12))
        .inner_margin(custom_margin.unwrap_or_else(|| Margin::same(20)))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            content(ui);
        });
    // Crisp top-edge specular rim for layered glass depth.
    let r = resp.response.rect;
    if r.width() > 32.0 {
        let top_col = Color32::from_rgba_unmultiplied(
            255,
            255,
            255,
            if p.is_light { 130 } else { 15 },
        );
        ui.painter().line_segment(
            [Pos2::new(r.left() + 14.0, r.top() + 0.5), Pos2::new(r.right() - 14.0, r.top() + 0.5)],
            Stroke::new(1.0, top_col),
        );
    }
}

pub fn draw_hero_surface(
    ui: &mut egui::Ui,
    p: Palette,
    custom_margin: Option<Margin>,
    content: impl FnOnce(&mut egui::Ui),
) -> egui::Response {
    let resp = Frame::NONE
        .fill(p.glass_chrome)
        .stroke(Stroke::new(
            1.0,
            if p.is_light {
                p.rim_subtle
            } else {
                with_alpha(p.accent, 32)
            },
        ))
        .corner_radius(CornerRadius::same(16))
        .inner_margin(custom_margin.unwrap_or_else(|| Margin::same(28)))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            content(ui);
        })
        .response;
    let r = resp.rect;
    if r.width() > 40.0 {
        // Subtle ambient top rim highlight across hero.
        ui.painter().line_segment(
            [Pos2::new(r.left() + 20.0, r.top() + 0.5), Pos2::new(r.right() - 20.0, r.top() + 0.5)],
            Stroke::new(
                1.0,
                with_alpha(p.accent, if p.is_light { 45 } else { 42 }),
            ),
        );
    }
    resp
}

/// Rounded squircle monogram badge for running windows and launcher items.
pub fn app_monogram_badge(ui: &mut egui::Ui, name: &str, focused: bool, p: Palette) {
    let (rect, _) = ui.allocate_exact_size(Vec2::splat(30.0), Sense::hover());
    let letter = name
        .chars()
        .find(|c| c.is_alphanumeric())
        .map(|c| c.to_ascii_uppercase())
        .unwrap_or('A');
    let bg = if focused {
        with_alpha(p.accent, if p.is_light { 24 } else { 32 })
    } else {
        p.control_fill
    };
    let border = if focused {
        with_alpha(p.accent, 140)
    } else {
        p.rim_subtle
    };
    ui.painter().rect(
        rect,
        CornerRadius::same(9),
        bg,
        Stroke::new(1.0, border),
        StrokeKind::Inside,
    );
    ui.painter().text(
        rect.center(),
        egui::Align2::CENTER_CENTER,
        letter,
        semibold_font(13.0),
        if focused { p.accent } else { p.text_primary },
    );
}

/// Rounded squircle phone icon badge for trusted and active mobile devices.
pub fn device_icon_badge(ui: &mut egui::Ui, active: bool, p: Palette) {
    let (rect, _) = ui.allocate_exact_size(Vec2::splat(30.0), Sense::hover());
    let bg = if active {
        with_alpha(p.success, if p.is_light { 24 } else { 30 })
    } else {
        p.control_fill
    };
    let border = if active {
        with_alpha(p.success, 130)
    } else {
        p.rim_subtle
    };
    ui.painter().rect(
        rect,
        CornerRadius::same(9),
        bg,
        Stroke::new(1.0, border),
        StrokeKind::Inside,
    );
    let icon_rect = Rect::from_center_size(rect.center(), Vec2::splat(15.0));
    paint_nav_icon(
        ui.painter(),
        icon_rect,
        NavIcon::Devices,
        if active { p.success } else { p.text_secondary },
    );
}

/// Compact squircle file-extension badge for File Inbox entries.
pub fn file_ext_badge(ui: &mut egui::Ui, filename: &str, p: Palette) {
    let (rect, _) = ui.allocate_exact_size(Vec2::splat(30.0), Sense::hover());
    let ext = filename
        .rsplit_once('.')
        .map(|(_, e)| e.trim())
        .filter(|e| !e.is_empty() && e.len() <= 4)
        .map(|e| e.to_ascii_uppercase())
        .unwrap_or_else(|| "FILE".to_string());
    ui.painter().rect(
        rect,
        CornerRadius::same(9),
        p.control_fill,
        Stroke::new(1.0, p.rim_subtle),
        StrokeKind::Inside,
    );
    ui.painter().text(
        rect.center(),
        egui::Align2::CENTER_CENTER,
        ext,
        semibold_font(8.5),
        p.text_secondary,
    );
}

/// Subtle tinted status chip used across Home, Media, and Displays.
pub fn status_chip(ui: &mut egui::Ui, label: &str, color: Color32) {
    Frame::NONE
        .fill(with_alpha(color, 21))
        .corner_radius(CornerRadius::same(5))
        .inner_margin(Margin::symmetric(8, 3))
        .show(ui, |ui| {
            ui.label(
                RichText::new(label)
                    .font(semibold_font(10.5))
                    .color(color),
            );
        });
}

/// Minimalist Phone ↔ Desktop link illustration for the Home landing stage.
pub fn paint_live_link_visual(
    painter: &egui::Painter,
    rect: Rect,
    connected: bool,
    pulse: f32,
    p: Palette,
) {
    let c = rect.center();
    let accent = if connected { p.success } else { p.text_tertiary };
    let line_col = if connected { p.text_primary } else { p.text_secondary };

    // Desktop monitor silhouette (right)
    let mon = Rect::from_center_size(c + Vec2::new(34.0, -4.0), Vec2::new(56.0, 38.0));
    painter.rect(
        mon,
        CornerRadius::same(6),
        p.glass_chrome,
        Stroke::new(1.4, line_col),
        StrokeKind::Inside,
    );
    painter.line_segment(
        [
            Pos2::new(mon.center().x, mon.bottom()),
            Pos2::new(mon.center().x, mon.bottom() + 7.0),
        ],
        Stroke::new(1.4, line_col),
    );
    painter.line_segment(
        [
            Pos2::new(mon.center().x - 11.0, mon.bottom() + 7.0),
            Pos2::new(mon.center().x + 11.0, mon.bottom() + 7.0),
        ],
        Stroke::new(1.4, line_col),
    );

    // Phone silhouette (left)
    let phone = Rect::from_center_size(c + Vec2::new(-38.0, 2.0), Vec2::new(26.0, 44.0));
    painter.rect(
        phone,
        CornerRadius::same(6),
        p.glass_chrome,
        Stroke::new(1.4, if connected { p.accent } else { line_col }),
        StrokeKind::Inside,
    );
    painter.circle_filled(
        Pos2::new(phone.center().x, phone.bottom() - 5.5),
        1.5,
        if connected { p.accent } else { p.text_tertiary },
    );

    // Link beam + animated pulse waves between phone and PC
    let x0 = phone.right() + 5.0;
    let x1 = mon.left() - 5.0;
    let y = c.y - 2.0;
    painter.line_segment(
        [Pos2::new(x0, y), Pos2::new(x1, y)],
        Stroke::new(1.4, with_alpha(accent, if connected { 145 } else { 70 })),
    );
    if connected {
        let wave_r = 22.0 + pulse * 18.0;
        let wave_a = ((1.0 - pulse) * 70.0) as u8;
        painter.circle_stroke(
            Pos2::new((x0 + x1) * 0.5, y),
            wave_r,
            Stroke::new(1.1, with_alpha(accent, wave_a)),
        );
        let dot_x = egui::lerp(x0..=x1, pulse.clamp(0.0, 1.0));
        painter.circle_filled(Pos2::new(dot_x, y), 4.8, with_alpha(accent, 55));
        painter.circle_filled(Pos2::new(dot_x, y), 2.6, accent);
    }
}

pub fn paint_shield_icon(painter: &egui::Painter, rect: Rect, locked: bool, color: Color32) {
    let c = rect.center();
    let w = rect.width() * 0.38;
    let h = rect.height() * 0.44;
    let top_l = Pos2::new(c.x - w, c.y - h * 0.65);
    let top_c = Pos2::new(c.x, c.y - h);
    let top_r = Pos2::new(c.x + w, c.y - h * 0.65);
    let mid_l = Pos2::new(c.x - w, c.y + h * 0.15);
    let mid_r = Pos2::new(c.x + w, c.y + h * 0.15);
    let bot = Pos2::new(c.x, c.y + h);
    let s = Stroke::new(1.45, color);
    for seg in [
        [top_c, top_r],
        [top_r, mid_r],
        [mid_r, bot],
        [bot, mid_l],
        [mid_l, top_l],
        [top_l, top_c],
    ] {
        painter.line_segment(seg, s);
    }
    if locked {
        painter.circle_filled(c, 2.2, color);
    } else {
        painter.line_segment([Pos2::new(c.x - 2.6, c.y + 0.4), Pos2::new(c.x - 0.6, c.y + 2.4)], s);
        painter.line_segment([Pos2::new(c.x - 0.6, c.y + 2.4), Pos2::new(c.x + 3.0, c.y - 2.0)], s);
    }
}

pub fn hairline_divider(ui: &mut egui::Ui, inset_left: f32, p: Palette) {
    let width = ui.available_width();
    let (rect, _) = ui.allocate_exact_size(Vec2::new(width, 1.0), Sense::hover());
    ui.painter().line_segment(
        [
            Pos2::new(rect.left() + inset_left, rect.center().y),
            Pos2::new(rect.right(), rect.center().y),
        ],
        Stroke::new(1.0, p.hairline),
    );
}

pub fn section_caption(ui: &mut egui::Ui, title: &str, right_hint: Option<&str>, p: Palette) {
    ui.horizontal(|ui| {
        ui.label(
            RichText::new(title)
                .font(semibold_font(12.5))
                .color(p.text_secondary),
        );
        if let Some(hint) = right_hint {
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.label(
                    RichText::new(hint)
                        .font(semibold_font(11.5))
                        .color(p.text_tertiary),
                );
            });
        }
    });
}

pub fn group_info_row(ui: &mut egui::Ui, title: &str, subtitle: &str, badge: &str, p: Palette) {
    Frame::NONE
        .inner_margin(Margin::symmetric(20, 12))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new(title)
                            .font(semibold_font(13.5))
                            .color(p.text_primary),
                    );
                    if !subtitle.is_empty() {
                        ui.label(RichText::new(subtitle).size(11.5).color(p.text_secondary));
                    }
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.label(
                        RichText::new(badge)
                            .size(12.0)
                            .color(p.text_secondary)
                            .monospace(),
                    );
                });
            });
        });
}

pub fn group_action_row(
    ui: &mut egui::Ui,
    title: &str,
    subtitle: &str,
    action_label: &str,
    p: Palette,
    on_click: impl FnOnce(),
) {
    Frame::NONE
        .inner_margin(Margin::symmetric(20, 12))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new(title)
                            .font(semibold_font(13.5))
                            .color(p.text_primary),
                    );
                    if !subtitle.is_empty() {
                        ui.label(RichText::new(subtitle).size(11.5).color(p.text_secondary));
                    }
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if subtle_pill_button(ui, action_label, p).clicked() {
                        on_click();
                    }
                });
            });
        });
}

pub fn group_toggle_row(
    ui: &mut egui::Ui,
    id_salt: &str,
    title: &str,
    subtitle: &str,
    checked: bool,
    p: Palette,
) -> bool {
    let mut toggled = false;
    Frame::NONE
        .inner_margin(Margin::symmetric(20, 12))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new(title)
                            .font(semibold_font(13.5))
                            .color(p.text_primary),
                    );
                    if !subtitle.is_empty() {
                        ui.label(RichText::new(subtitle).size(11.5).color(p.text_secondary));
                    }
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if animated_pill_switch(ui, id_salt, checked, p).clicked() {
                        toggled = true;
                    }
                });
            });
        });
    toggled
}

pub fn animated_pill_switch(
    ui: &mut egui::Ui,
    id_salt: &str,
    checked: bool,
    p: Palette,
) -> egui::Response {
    let desired = Vec2::new(42.0, 24.0);
    let (rect, resp) = ui.allocate_exact_size(desired, Sense::click());
    let anim = ui
        .ctx()
        .animate_bool_with_time(ui.make_persistent_id(id_salt), checked, 0.16);

    let on_track = if p.is_light {
        p.accent
    } else {
        Color32::from_rgba_unmultiplied(p.accent.r(), p.accent.g(), p.accent.b(), 54)
    };
    let track_fill = Color32::from_rgba_unmultiplied(
        ((1.0 - anim) * (p.control_fill.r() as f32) + anim * (on_track.r() as f32)) as u8,
        ((1.0 - anim) * (p.control_fill.g() as f32) + anim * (on_track.g() as f32)) as u8,
        ((1.0 - anim) * (p.control_fill.b() as f32) + anim * (on_track.b() as f32)) as u8,
        238,
    );
    let track_stroke = if checked {
        with_alpha(p.accent, 145)
    } else {
        p.rim_subtle
    };
    ui.painter().rect(
        rect,
        CornerRadius::same(12),
        track_fill,
        Stroke::new(1.0, track_stroke),
        StrokeKind::Inside,
    );

    let thumb_r = if resp.hovered() { 8.8 } else { 8.2 };
    let cx = egui::lerp((rect.left() + 12.0)..=(rect.right() - 12.0), anim);
    let thumb_col = if checked {
        if p.is_light { p.on_accent } else { p.accent }
    } else {
        p.text_secondary
    };
    ui.painter()
        .circle_filled(Pos2::new(cx, rect.center().y), thumb_r, thumb_col);
    resp
}

/// Custom sleek rounded glass slider with luminous accent progress fill & animated thumb.
pub fn glass_slider(
    ui: &mut egui::Ui,
    id_salt: &str,
    value: &mut f32,
    width: f32,
    muted: bool,
    p: Palette,
) -> egui::Response {
    ui.push_id(id_salt, |ui| {
        let initial = *value;
        let height = 22.0;
        let (rect, mut resp) =
            ui.allocate_exact_size(Vec2::new(width.max(60.0), height), Sense::click_and_drag());
        let track_pad = 7.0;
        let x0 = rect.left() + track_pad;
        let x1 = (rect.right() - track_pad).max(x0 + 1.0);

        if (resp.dragged() || resp.clicked() || resp.drag_stopped())
            && let Some(pos) = resp.interact_pointer_pos()
        {
            let next = ((pos.x - x0) / (x1 - x0)).clamp(0.0, 1.0);
            if (next - initial).abs() > 1e-4 {
                *value = next;
                resp.mark_changed();
            }
        }

        let frac = value.clamp(0.0, 1.0);
        let cy = rect.center().y;
        let track_rect = Rect::from_min_max(Pos2::new(x0, cy - 2.5), Pos2::new(x1, cy + 2.5));
        ui.painter()
            .rect_filled(track_rect, CornerRadius::same(3), p.control_fill);

        let thumb_x = egui::lerp(x0..=x1, frac);
        let active_col = if muted { p.text_tertiary } else { p.accent };
        if thumb_x > x0 + 2.0 {
            let fill_rect =
                Rect::from_min_max(Pos2::new(x0, cy - 2.5), Pos2::new(thumb_x, cy + 2.5));
            ui.painter().rect_filled(
                fill_rect,
                CornerRadius::same(3),
                with_alpha(active_col, if muted { 120 } else { 225 }),
            );
        }

        let active_t = ui.ctx().animate_bool_with_time(
            ui.make_persistent_id("hov"),
            resp.hovered() || resp.dragged(),
            0.12,
        );
        if active_t > 0.02 {
            ui.painter().circle_filled(
                Pos2::new(thumb_x, cy),
                6.5 + active_t * 5.0,
                with_alpha(active_col, (active_t * 42.0) as u8),
            );
        }
        let thumb_r = 5.6 + active_t * 1.4;
        let thumb_fill = if p.is_light {
            Color32::WHITE
        } else {
            Color32::from_rgb(0xF6, 0xF8, 0xFA)
        };
        ui.painter()
            .circle_filled(Pos2::new(thumb_x, cy), thumb_r, thumb_fill);
        ui.painter().circle_stroke(
            Pos2::new(thumb_x, cy),
            thumb_r,
            Stroke::new(1.2, with_alpha(active_col, 200)),
        );

        resp
    })
    .inner
}

fn desktop_button(
    ui: &mut egui::Ui,
    label: &str,
    text_col: Color32,
    fill: Color32,
    stroke: Stroke,
    semibold: bool,
) -> egui::Response {
    let text = if semibold {
        RichText::new(label).font(semibold_font(12.0)).color(text_col)
    } else {
        RichText::new(label).size(12.0).color(text_col)
    };
    ui.add(
        egui::Button::new(text)
            .fill(fill)
            .stroke(stroke)
            .corner_radius(CornerRadius::same(8))
            .min_size(Vec2::new(0.0, 34.0)),
    )
}

/// Crisp geometric transport icon button (`|<`, `▶`, `⏸`, `>|`) painted via `Painter`.
pub fn transport_icon_button(
    ui: &mut egui::Ui,
    kind: TransportIcon,
    primary: bool,
    p: Palette,
) -> egui::Response {
    let size = if primary { Vec2::new(40.0, 32.0) } else { Vec2::new(34.0, 32.0) };
    let (rect, resp) = ui.allocate_exact_size(size, Sense::click());
    let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
    let hov = resp.hovered();
    let fill = if primary {
        if hov { blend_color(p.accent, Color32::WHITE, if p.is_light { 0.08 } else { 0.10 }) } else { p.accent }
    } else if hov {
        p.control_hover
    } else {
        p.control_fill
    };
    let fg = if primary { p.on_accent } else { p.text_primary };
    ui.painter().rect(
        rect,
        CornerRadius::same(8),
        fill,
        if primary { Stroke::NONE } else { Stroke::new(1.0, p.rim_subtle) },
        StrokeKind::Inside,
    );
    let c = rect.center();
    let tri = |pts: [Pos2; 3]| {
        ui.painter()
            .add(Shape::convex_polygon(pts.to_vec(), fg, Stroke::NONE));
    };
    match kind {
        TransportIcon::Play => {
            tri([
                Pos2::new(c.x - 4.0, c.y - 5.5),
                Pos2::new(c.x + 5.5, c.y),
                Pos2::new(c.x - 4.0, c.y + 5.5),
            ]);
        }
        TransportIcon::Pause => {
            for dx in [-3.4, 1.4] {
                ui.painter().rect_filled(
                    Rect::from_min_size(Pos2::new(c.x + dx, c.y - 5.0), Vec2::new(2.4, 10.0)),
                    CornerRadius::same(1),
                    fg,
                );
            }
        }
        TransportIcon::Prev => {
            ui.painter().rect_filled(
                Rect::from_min_size(Pos2::new(c.x - 5.2, c.y - 4.5), Vec2::new(1.8, 9.0)),
                CornerRadius::same(1),
                fg,
            );
            tri([
                Pos2::new(c.x + 4.8, c.y - 4.5),
                Pos2::new(c.x - 2.0, c.y),
                Pos2::new(c.x + 4.8, c.y + 4.5),
            ]);
        }
        TransportIcon::Next => {
            tri([
                Pos2::new(c.x - 4.8, c.y - 4.5),
                Pos2::new(c.x + 2.0, c.y),
                Pos2::new(c.x - 4.8, c.y + 4.5),
            ]);
            ui.painter().rect_filled(
                Rect::from_min_size(Pos2::new(c.x + 3.4, c.y - 4.5), Vec2::new(1.8, 9.0)),
                CornerRadius::same(1),
                fg,
            );
        }
    }
    resp
}

/// High-contrast solid primary CTA squircle button.
pub fn primary_pill_button(ui: &mut egui::Ui, label: &str, p: Palette) -> egui::Response {
    desktop_button(ui, label, p.on_accent, p.accent, Stroke::NONE, true)
}

pub fn accent_pill_button(ui: &mut egui::Ui, label: &str, p: Palette) -> egui::Response {
    desktop_button(
        ui,
        label,
        p.accent,
        with_alpha(p.accent, if p.is_light { 18 } else { 26 }),
        Stroke::new(1.0, with_alpha(p.accent, 110)),
        true,
    )
}

pub fn subtle_pill_button(ui: &mut egui::Ui, label: &str, p: Palette) -> egui::Response {
    desktop_button(
        ui,
        label,
        p.text_primary,
        p.control_fill,
        Stroke::new(1.0, p.rim_subtle),
        false,
    )
}

pub fn danger_pill_button(ui: &mut egui::Ui, label: &str, p: Palette) -> egui::Response {
    desktop_button(
        ui,
        label,
        p.danger,
        with_alpha(p.danger, 22),
        Stroke::new(1.0, with_alpha(p.danger, 78)),
        true,
    )
}

pub fn chrome_window_button(
    ui: &mut egui::Ui,
    kind: WindowControlKind,
    p: Palette,
) -> egui::Response {
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(34.0, 28.0), Sense::click());
    let hov = resp.hovered();
    let bg = if hov {
        if kind == WindowControlKind::Close {
            with_alpha(p.danger, 38)
        } else {
            p.control_hover
        }
    } else {
        Color32::TRANSPARENT
    };
    if bg != Color32::TRANSPARENT {
        ui.painter().rect_filled(rect, CornerRadius::same(8), bg);
    }
    let fg = if hov && kind == WindowControlKind::Close {
        p.danger
    } else if hov {
        p.text_primary
    } else {
        p.text_secondary
    };
    let s = Stroke::new(1.35, fg);
    let c = rect.center();
    match kind {
        WindowControlKind::Minimize => {
            ui.painter()
                .line_segment([Pos2::new(c.x - 4.5, c.y), Pos2::new(c.x + 4.5, c.y)], s);
        }
        WindowControlKind::Maximize => {
            ui.painter().rect_stroke(
                Rect::from_center_size(c, Vec2::splat(8.5)),
                CornerRadius::same(1),
                s,
                StrokeKind::Middle,
            );
        }
        WindowControlKind::Restore => {
            let front = Rect::from_center_size(c + Vec2::new(-1.2, 1.2), Vec2::splat(7.0));
            ui.painter()
                .rect_stroke(front, CornerRadius::same(1), s, StrokeKind::Middle);
            ui.painter().line_segment(
                [Pos2::new(front.left() + 2.0, front.top() - 2.2), Pos2::new(front.right() + 2.2, front.top() - 2.2)],
                s,
            );
            ui.painter().line_segment(
                [Pos2::new(front.right() + 2.2, front.top() - 2.2), Pos2::new(front.right() + 2.2, front.bottom() - 2.0)],
                s,
            );
        }
        WindowControlKind::Close => {
            ui.painter().line_segment(
                [Pos2::new(c.x - 4.0, c.y - 4.0), Pos2::new(c.x + 4.0, c.y + 4.0)],
                s,
            );
            ui.painter().line_segment(
                [Pos2::new(c.x + 4.0, c.y - 4.0), Pos2::new(c.x - 4.0, c.y + 4.0)],
                s,
            );
        }
    }
    resp
}

pub fn paint_check_icon(painter: &egui::Painter, rect: Rect, color: Color32) {
    let p = |u: f32, v: f32| Pos2::new(rect.left() + rect.width() * u, rect.top() + rect.height() * v);
    let s = Stroke::new(1.8, color);
    painter.line_segment([p(0.22, 0.54), p(0.43, 0.74)], s);
    painter.line_segment([p(0.43, 0.74), p(0.80, 0.30)], s);
}

/// Crisp 16x16 geometric vector icons drawn with `Painter`.
pub fn paint_nav_icon(painter: &egui::Painter, rect: Rect, icon: NavIcon, color: Color32) {
    let c = rect.center();
    let s = Stroke::new(1.45, color);
    match icon {
        NavIcon::Home => {
            let roof_left = Pos2::new(c.x - 6.0, c.y - 0.6);
            let roof_top = Pos2::new(c.x, c.y - 5.8);
            let roof_right = Pos2::new(c.x + 6.0, c.y - 0.6);
            painter.line_segment([roof_left, roof_top], s);
            painter.line_segment([roof_top, roof_right], s);
            let left_wall = Pos2::new(c.x - 4.4, c.y - 1.6);
            let right_wall = Pos2::new(c.x + 4.4, c.y - 1.6);
            let base_left = Pos2::new(c.x - 4.4, c.y + 5.2);
            let base_right = Pos2::new(c.x + 4.4, c.y + 5.2);
            painter.line_segment([left_wall, base_left], s);
            painter.line_segment([right_wall, base_right], s);
            painter.line_segment([base_left, base_right], s);
        }
        NavIcon::Overview => {
            let d = 4.4;
            let sz = Vec2::splat(3.6);
            for (dx, dy) in [(-d, -d), (d - 3.6, -d), (-d, d - 3.6), (d - 3.6, d - 3.6)] {
                painter.rect_stroke(
                    Rect::from_min_size(c + Vec2::new(dx, dy), sz),
                    CornerRadius::same(1),
                    s,
                    StrokeKind::Middle,
                );
            }
        }
        NavIcon::Media => {
            for (dx, half_h) in [(-4.2, 2.5), (-1.4, 5.2), (1.4, 3.6), (4.2, 4.6)] {
                painter.line_segment(
                    [Pos2::new(c.x + dx, c.y - half_h), Pos2::new(c.x + dx, c.y + half_h)],
                    Stroke::new(1.65, color),
                );
            }
        }
        NavIcon::Displays => {
            let mon = Rect::from_center_size(c + Vec2::new(0.0, -1.2), Vec2::new(12.0, 8.2));
            painter.rect_stroke(mon, CornerRadius::same(2), s, StrokeKind::Middle);
            painter.line_segment(
                [Pos2::new(c.x - 3.2, c.y + 5.2), Pos2::new(c.x + 3.2, c.y + 5.2)],
                s,
            );
            painter.line_segment(
                [Pos2::new(c.x, mon.bottom()), Pos2::new(c.x, c.y + 5.2)],
                s,
            );
        }
        NavIcon::Devices => {
            let phone = Rect::from_center_size(c, Vec2::new(8.2, 12.6));
            painter.rect_stroke(phone, CornerRadius::same(2), s, StrokeKind::Middle);
            painter.circle_filled(Pos2::new(c.x, phone.bottom() - 2.2), 0.9, color);
        }
        NavIcon::Settings => {
            for (dy, knob_x) in [(-3.4, -2.0), (0.2, 2.4), (3.8, -1.0)] {
                painter.line_segment(
                    [Pos2::new(c.x - 5.5, c.y + dy), Pos2::new(c.x + 5.5, c.y + dy)],
                    Stroke::new(1.3, with_alpha(color, 180)),
                );
                painter.circle_filled(Pos2::new(c.x + knob_x, c.y + dy), 1.9, color);
            }
        }
    }
}

pub fn paint_speaker_icon(painter: &egui::Painter, rect: Rect, muted: bool, color: Color32) {
    let c = rect.center();
    let s = Stroke::new(1.4, color);
    painter.line_segment([Pos2::new(c.x - 5.0, c.y - 2.0), Pos2::new(c.x - 2.5, c.y - 2.0)], s);
    painter.line_segment([Pos2::new(c.x - 2.5, c.y - 2.0), Pos2::new(c.x + 1.0, c.y - 4.8)], s);
    painter.line_segment([Pos2::new(c.x + 1.0, c.y - 4.8), Pos2::new(c.x + 1.0, c.y + 4.8)], s);
    painter.line_segment([Pos2::new(c.x + 1.0, c.y + 4.8), Pos2::new(c.x - 2.5, c.y + 2.0)], s);
    painter.line_segment([Pos2::new(c.x - 2.5, c.y + 2.0), Pos2::new(c.x - 5.0, c.y + 2.0)], s);
    painter.line_segment([Pos2::new(c.x - 5.0, c.y + 2.0), Pos2::new(c.x - 5.0, c.y - 2.0)], s);
    if muted {
        painter.line_segment([Pos2::new(c.x + 3.0, c.y - 2.5), Pos2::new(c.x + 6.5, c.y + 2.5)], s);
        painter.line_segment([Pos2::new(c.x + 6.5, c.y - 2.5), Pos2::new(c.x + 3.0, c.y + 2.5)], s);
    } else {
        painter.line_segment([Pos2::new(c.x + 3.4, c.y - 2.4), Pos2::new(c.x + 3.4, c.y + 2.4)], s);
        painter.line_segment([Pos2::new(c.x + 5.6, c.y - 4.0), Pos2::new(c.x + 5.6, c.y + 4.0)], s);
    }
}

pub fn render_floating_toast(
    ui: &mut egui::Ui,
    win_rect: Rect,
    p: Palette,
    message: &str,
    is_error: bool,
) {
    let accent = if is_error { p.danger } else { p.accent };
    let galley = ui
        .painter()
        .layout_no_wrap(message.to_owned(), semibold_font(12.0), p.text_primary);
    let est_w = (galley.size().x + 48.0).clamp(160.0, (win_rect.width() - 64.0).max(200.0));
    let toast_rect = Rect::from_center_size(
        Pos2::new(win_rect.center().x, win_rect.bottom() - 36.0),
        Vec2::new(est_w, 34.0),
    );
    ui.painter().rect_filled(
        toast_rect.expand(6.0).translate(Vec2::new(0.0, 6.0)),
        CornerRadius::same(18),
        Color32::from_rgba_unmultiplied(0, 0, 0, if p.is_light { 16 } else { 48 }),
    );
    ui.painter().rect_filled(
        toast_rect.expand(2.0).translate(Vec2::new(0.0, 2.0)),
        CornerRadius::same(14),
        Color32::from_rgba_unmultiplied(0, 0, 0, if p.is_light { 14 } else { 42 }),
    );
    ui.painter().rect(
        toast_rect,
        CornerRadius::same(12),
        p.glass_chrome,
        Stroke::new(1.0, p.rim_subtle),
        StrokeKind::Inside,
    );
    ui.painter().circle_filled(
        Pos2::new(toast_rect.left() + 17.0, toast_rect.center().y),
        3.2,
        accent,
    );
    ui.painter().galley(
        Pos2::new(toast_rect.left() + 28.0, toast_rect.center().y - galley.size().y * 0.5),
        galley,
        p.text_primary,
    );
}

/// Renders the bare liquid Anox emblem without any enclosing card background (1st Windows icon).
pub fn paint_anox_badge(painter: &egui::Painter, rect: Rect, _corner_radius: u8, p: Palette) {
    paint_anox_logo(painter, rect.expand(rect.width() * 0.08), p);
}

/// Cached 4×4-supersampled masks and theme-matched marbled emblem textures for `anox-app`.
#[derive(Clone)]
struct AnoxMarkTextures {
    arm: egui::TextureHandle,
    wing: egui::TextureHandle,
    themed: BTreeMap<(u32, u32, bool), egui::TextureHandle>,
}

fn palette_emblem_stops(p: Palette) -> [(u8, u8, u8); 4] {
    if p.accent == Color32::from_rgb(0x5C, 0xEE, 0xE0) {
        return anox_platform::FLUX_EMBLEM_STOPS;
    }
    if p.is_light {
        return anox_platform::theme_emblem_stops("paper");
    }
    if p.accent == Color32::from_rgb(0xE8, 0xED, 0xF5) {
        return anox_platform::theme_emblem_stops("anox");
    }
    let s0 = blend_color(p.accent, p.ground, 0.22);
    let s1 = p.accent;
    let s2 = p.partner;
    let s3 = blend_color(p.partner, Color32::WHITE, 0.38);
    [
        (s0.r(), s0.g(), s0.b()),
        (s1.r(), s1.g(), s1.b()),
        (s2.r(), s2.g(), s2.b()),
        (s3.r(), s3.g(), s3.b()),
    ]
}

fn ensure_mark_textures(ctx: &egui::Context, p: Palette) -> (egui::TextureHandle, egui::TextureHandle, egui::TextureHandle) {
    let id = egui::Id::unique("anox_mark_ssaa_textures_v3");
    const MASK_SIZE: usize = 256;
    let mut bundle = ctx.data(|d| d.get_temp::<AnoxMarkTextures>(id)).unwrap_or_else(|| {
        let (arm_rgba, wing_rgba) = anox_platform::build_anox_mark_masks_rgba(MASK_SIZE as u32);
        let arm_img = egui::ColorImage::from_rgba_unmultiplied([MASK_SIZE, MASK_SIZE], &arm_rgba);
        let wing_img = egui::ColorImage::from_rgba_unmultiplied([MASK_SIZE, MASK_SIZE], &wing_rgba);
        let arm = ctx.load_texture("anox-mark-arm", arm_img, egui::TextureOptions::LINEAR);
        let wing = ctx.load_texture("anox-mark-wing", wing_img, egui::TextureOptions::LINEAR);
        AnoxMarkTextures {
            arm,
            wing,
            themed: BTreeMap::new(),
        }
    });
    let key = (
        u32::from_le_bytes(p.accent.to_array()),
        u32::from_le_bytes(p.partner.to_array()),
        p.is_light,
    );
    let emblem = if let Some(existing) = bundle.themed.get(&key) {
        existing.clone()
    } else {
        let rgba = anox_platform::build_anox_themed_emblem_rgba(MASK_SIZE as u32, palette_emblem_stops(p));
        let img = egui::ColorImage::from_rgba_unmultiplied([MASK_SIZE, MASK_SIZE], &rgba);
        let tex = ctx.load_texture(
            format!("anox-mark-{:02x}{:02x}{:02x}", p.accent.r(), p.accent.g(), p.accent.b()),
            img,
            egui::TextureOptions::LINEAR,
        );
        bundle.themed.insert(key, tex.clone());
        ctx.data_mut(|d| d.insert_temp(id, bundle.clone()));
        tex
    };
    ctx.data_mut(|d| d.insert_temp(id, bundle.clone()));
    (emblem, bundle.arm, bundle.wing)
}

fn push_textured_gradient_quad(
    painter: &egui::Painter,
    tex_id: egui::TextureId,
    rect: Rect,
    tl: Color32,
    tr: Color32,
    br: Color32,
    bl: Color32,
) {
    let mut mesh = Mesh::with_texture(tex_id);
    mesh.vertices.push(egui::epaint::Vertex {
        pos: rect.left_top(),
        uv: Pos2::new(0.0, 0.0),
        color: tl,
    });
    mesh.vertices.push(egui::epaint::Vertex {
        pos: rect.right_top(),
        uv: Pos2::new(1.0, 0.0),
        color: tr,
    });
    mesh.vertices.push(egui::epaint::Vertex {
        pos: rect.right_bottom(),
        uv: Pos2::new(1.0, 1.0),
        color: br,
    });
    mesh.vertices.push(egui::epaint::Vertex {
        pos: rect.left_bottom(),
        uv: Pos2::new(0.0, 1.0),
        color: bl,
    });
    mesh.add_triangle(0, 1, 2);
    mesh.add_triangle(0, 2, 3);
    painter.add(Shape::mesh(mesh));
}

/// Draws the theme-matched marbled Anox emblem inside `rect` with no background box.
pub fn paint_anox_logo(painter: &egui::Painter, rect: Rect, p: Palette) {
    let (emblem, _, _) = ensure_mark_textures(painter.ctx(), p);
    painter.image(
        emblem.id(),
        rect,
        Rect::from_min_max(Pos2::ZERO, Pos2::new(1.0, 1.0)),
        Color32::WHITE,
    );
}

/// Animated, box-free floating Anox emblem for the startup frosted-glass splash overlay.
pub fn paint_anox_splash_mark(
    painter: &egui::Painter,
    rect: Rect,
    ribbon_t: f32,
    wing_t: f32,
    glint_x: f32,
    alpha_mul: f32,
    p: Palette,
) {
    let (_, arm_tex, wing_tex) = ensure_mark_textures(painter.ctx(), p);
    let mul_alpha = |col: Color32, extra: f32| -> Color32 {
        let a = ((col.a() as f32) * alpha_mul * extra).clamp(0.0, 255.0) as u8;
        Color32::from_rgba_unmultiplied(col.r(), col.g(), col.b(), a)
    };

    if ribbon_t > 0.01 {
        let clip_top = rect.top() + rect.height() * (0.80 * (1.0 - ribbon_t));
        let clip = Rect::from_min_max(Pos2::new(rect.left(), clip_top), rect.max);
        let shift_y = (1.0 - ribbon_t) * 8.0;
        let r_rect = rect.translate(Vec2::new(0.0, shift_y));

        let top_c = mul_alpha(p.text_primary, ribbon_t);
        let bot_c = mul_alpha(p.text_secondary, ribbon_t);
        let mid_c = mul_alpha(
            Color32::from_rgb(
                ((p.text_primary.r() as u16 + p.text_secondary.r() as u16) / 2) as u8,
                ((p.text_primary.g() as u16 + p.text_secondary.g() as u16) / 2) as u8,
                ((p.text_primary.b() as u16 + p.text_secondary.b() as u16) / 2) as u8,
            ),
            ribbon_t,
        );

        let clipped = painter.with_clip_rect(clip);
        push_textured_gradient_quad(
            &clipped,
            arm_tex.id(),
            r_rect,
            top_c,
            top_c,
            mid_c,
            bot_c,
        );

        // Feathered specular sheen swept strictly inside the antialiased primary arm mask
        if (-0.35..=1.35).contains(&glint_x) {
            let gleam_half_u = 0.14_f32;
            let u0 = (glint_x - gleam_half_u).clamp(0.0, 1.0);
            let u1 = glint_x.clamp(0.0, 1.0);
            let u2 = (glint_x + gleam_half_u).clamp(0.0, 1.0);
            if u2 > u0 + 0.005 {
                let gleam_c = Color32::from_rgba_unmultiplied(
                    255,
                    255,
                    255,
                    (alpha_mul * 135.0).clamp(0.0, 255.0) as u8,
                );
                let x = |u: f32| r_rect.left() + r_rect.width() * u;
                let mut gleam_mesh = Mesh::with_texture(arm_tex.id());
                for (idx, (u, col)) in [
                    (u0, Color32::TRANSPARENT),
                    (u1, gleam_c),
                    (u2, Color32::TRANSPARENT),
                ]
                .into_iter()
                .enumerate()
                {
                    let px = x(u);
                    gleam_mesh.vertices.push(egui::epaint::Vertex {
                        pos: Pos2::new(px, r_rect.top()),
                        uv: Pos2::new(u, 0.0),
                        color: col,
                    });
                    gleam_mesh.vertices.push(egui::epaint::Vertex {
                        pos: Pos2::new(px, r_rect.bottom()),
                        uv: Pos2::new(u, 1.0),
                        color: col,
                    });
                    if idx < 2 {
                        let base = (idx * 2) as u32;
                        gleam_mesh.add_triangle(base, base + 2, base + 3);
                        gleam_mesh.add_triangle(base, base + 3, base + 1);
                    }
                }
                clipped.add(Shape::mesh(gleam_mesh));
            }
        }
    }

    if wing_t > 0.01 {
        let shift = (1.0 - wing_t) * 6.0;
        let w_rect = rect.translate(Vec2::new(-shift, -shift));
        let w0 = mul_alpha(p.text_secondary, wing_t * 0.92);
        let w1 = mul_alpha(p.accent, wing_t * 0.72);
        push_textured_gradient_quad(painter, wing_tex.id(), w_rect, w0, w1, w0, w0);
    }
}

/// Builds a 32×32 bare transparent RGBA window/taskbar icon colored for `theme`.
pub fn build_theme_icon_data(theme: DesktopTheme) -> egui::IconData {
    let rgba = anox_platform::build_anox_themed_icon_rgba(
        32,
        anox_platform::theme_emblem_stops(theme.id()),
    );
    egui::IconData {
        rgba,
        width: 32,
        height: 32,
    }
}

#[derive(Clone)]
struct CachedQrTexture {
    key: (String, Color32, bool),
    tex: egui::TextureHandle,
}

#[inline]
fn is_qr_finder(r: usize, c: usize, dim: usize) -> bool {
    (r < 7 && c < 7) || (r < 7 && c + 7 >= dim) || (r + 7 >= dim && c < 7)
}

/// Rasterizes the stylised Anox QR matrix into a crisp GPU texture cached per URI + theme,
/// eliminating 1,300+ per-frame vector primitives on desktop redraws.
pub fn get_or_build_qr_texture(
    ctx: &egui::Context,
    uri: &str,
    dim: usize,
    cells: &[bool],
    p: Palette,
) -> egui::TextureHandle {
    let key = (uri.to_string(), p.accent, p.is_light);
    let cache_id = egui::Id::unique("anox_qr_tex_cache_v1");
    if let Some(cached) = ctx.data(|d| d.get_temp::<CachedQrTexture>(cache_id))
        && cached.key == key
    {
        return cached.tex;
    }

    const TEX_PX: usize = 360;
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
        blend_color(ink, qr_accent, 0.20)
    };

    let mut rgba = vec![0u8; TEX_PX * TEX_PX * 4];
    for chunk in rgba.chunks_exact_mut(4) {
        chunk[0] = card_bg.r();
        chunk[1] = card_bg.g();
        chunk[2] = card_bg.b();
        chunk[3] = 255;
    }

    let pad = (TEX_PX as f32) * 4.0 / (dim as f32 + 8.0);
    let inner = (TEX_PX as f32) - pad * 2.0;
    let cell = inner / (dim as f32);
    let center_mod = (dim as f32) * 0.5;
    let cut_half = (dim as f32 * 0.128).max(3.2);

    let blend_px = |buf: &mut [u8], px: usize, py: usize, fg: Color32, cov: f32| {
        if px >= TEX_PX || py >= TEX_PX || cov <= 0.004 {
            return;
        }
        let cov = cov.clamp(0.0, 1.0);
        let idx = (py * TEX_PX + px) * 4;
        for ch in 0..3 {
            let bg_v = buf[idx + ch] as f32;
            let fg_v = [fg.r(), fg.g(), fg.b()][ch] as f32;
            buf[idx + ch] = (bg_v + (fg_v - bg_v) * cov).round() as u8;
        }
    };

    let draw_disk = |buf: &mut [u8], cx: f32, cy: f32, r: f32, col: Color32| {
        let min_x = ((cx - r - 1.5).floor().max(0.0)) as usize;
        let max_x = ((cx + r + 1.5).ceil().min((TEX_PX - 1) as f32)) as usize;
        let min_y = ((cy - r - 1.5).floor().max(0.0)) as usize;
        let max_y = ((cy + r + 1.5).ceil().min((TEX_PX - 1) as f32)) as usize;
        for py in min_y..=max_y {
            for px in min_x..=max_x {
                let d = ((px as f32 + 0.5 - cx).hypot(py as f32 + 0.5 - cy)) - r;
                let cov = (0.5 - d).clamp(0.0, 1.0);
                blend_px(buf, px, py, col, cov);
            }
        }
    };

    let draw_round_box = |buf: &mut [u8], x0: f32, y0: f32, x1: f32, y1: f32, cr: f32, col: Color32| {
        let cx = (x0 + x1) * 0.5;
        let cy = (y0 + y1) * 0.5;
        let hx = ((x1 - x0) * 0.5 - cr).max(0.0);
        let hy = ((y1 - y0) * 0.5 - cr).max(0.0);
        let min_x = ((x0 - 1.5).floor().max(0.0)) as usize;
        let max_x = ((x1 + 1.5).ceil().min((TEX_PX - 1) as f32)) as usize;
        let min_y = ((y0 - 1.5).floor().max(0.0)) as usize;
        let max_y = ((y1 + 1.5).ceil().min((TEX_PX - 1) as f32)) as usize;
        for py in min_y..=max_y {
            for px in min_x..=max_x {
                let qx = (px as f32 + 0.5 - cx).abs() - hx;
                let qy = (py as f32 + 0.5 - cy).abs() - hy;
                let d = qx.max(0.0).hypot(qy.max(0.0)) + qx.max(qy).min(0.0) - cr;
                let cov = (0.5 - d).clamp(0.0, 1.0);
                blend_px(buf, px, py, col, cov);
            }
        }
    };

    // Finder rings (outer rounded ring + cutout + center pupil)
    for (fc, fr) in [
        (0.0_f32, 0.0_f32),
        ((dim.saturating_sub(7)) as f32, 0.0_f32),
        (0.0_f32, (dim.saturating_sub(7)) as f32),
    ] {
        let fx0 = pad + fc * cell;
        let fy0 = pad + fr * cell;
        let fw = 7.0 * cell;
        draw_round_box(&mut rgba, fx0, fy0, fx0 + fw, fy0 + fw, cell * 1.9, ink);
        draw_round_box(
            &mut rgba,
            fx0 + cell,
            fy0 + cell,
            fx0 + 6.0 * cell,
            fy0 + 6.0 * cell,
            cell * 1.1,
            card_bg,
        );
        draw_round_box(
            &mut rgba,
            fx0 + 2.0 * cell,
            fy0 + 2.0 * cell,
            fx0 + 5.0 * cell,
            fy0 + 5.0 * cell,
            cell * 0.9,
            pupil_col,
        );
    }

    // Data dots
    let dot_r = (cell * 0.44).max(1.2);
    for r in 0..dim {
        let cy = pad + (r as f32 + 0.5) * cell;
        for c in 0..dim {
            if is_qr_finder(r, c, dim) {
                continue;
            }
            let cx_mod = c as f32 + 0.5;
            let cy_mod = r as f32 + 0.5;
            if (cx_mod - center_mod).abs() < cut_half && (cy_mod - center_mod).abs() < cut_half {
                continue;
            }
            if !cells.get(r * dim + c).copied().unwrap_or(false) {
                continue;
            }
            let cx = pad + cx_mod * cell;
            draw_disk(&mut rgba, cx, cy, dot_r, ink);
        }
    }

    let img = egui::ColorImage::from_rgba_unmultiplied([TEX_PX, TEX_PX], &rgba);
    let tex = ctx.load_texture("anox-qr-cached", img, egui::TextureOptions::LINEAR);
    ctx.data_mut(|d| {
        d.insert_temp(
            cache_id,
            CachedQrTexture {
                key,
                tex: tex.clone(),
            },
        );
    });
    tex
}
