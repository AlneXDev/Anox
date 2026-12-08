//! Monochrome Obsidian design primitives for `anox-setup`.

use std::fs;
use std::sync::Arc;

use eframe::egui::{
    self, Align, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, Frame, Layout,
    Margin, Mesh, Pos2, Rect, RichText, Sense, Shape, Stroke, StrokeKind, Vec2,
};

#[derive(Clone, Copy)]
pub struct SetupPalette {
    pub ground: Color32,
    pub card_fill: Color32,
    pub control_fill: Color32,
    pub control_hover: Color32,
    pub hairline: Color32,
    pub rim_subtle: Color32,
    pub accent: Color32,
    pub on_accent: Color32,
    pub success: Color32,
    pub danger: Color32,
    pub text_primary: Color32,
    pub text_secondary: Color32,
    pub text_tertiary: Color32,
}

pub fn obsidian() -> SetupPalette {
    SetupPalette {
        ground: Color32::from_rgb(0x08, 0x09, 0x0C),
        card_fill: Color32::from_rgba_unmultiplied(0x11, 0x13, 0x18, 232),
        control_fill: Color32::from_rgba_unmultiplied(0x1B, 0x1E, 0x26, 220),
        control_hover: Color32::from_rgba_unmultiplied(0x26, 0x2A, 0x34, 240),
        hairline: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 14),
        rim_subtle: Color32::from_rgba_unmultiplied(0xFF, 0xFF, 0xFF, 22),
        accent: Color32::from_rgb(0xF3, 0xF5, 0xF7),
        on_accent: Color32::from_rgb(0x0A, 0x0B, 0x0E),
        success: Color32::from_rgb(0x34, 0xD3, 0x99),
        danger: Color32::from_rgb(0xF8, 0x71, 0x71),
        text_primary: Color32::from_rgb(0xF5, 0xF6, 0xF8),
        text_secondary: Color32::from_rgb(0x98, 0x9F, 0xAB),
        text_tertiary: Color32::from_rgb(0x5E, 0x65, 0x72),
    }
}

pub fn with_alpha(c: Color32, a: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(c.r(), c.g(), c.b(), a)
}

pub fn semibold(size: f32) -> egui::FontId {
    egui::FontId::new(size, FontFamily::Name("semibold".into()))
}

pub fn install_fonts_and_visuals(ctx: &egui::Context) {
    let mut defs = FontDefinitions::default();
    let fonts_dir = std::env::var_os("SystemRoot")
        .map(|r| std::path::PathBuf::from(r).join("Fonts"))
        .unwrap_or_else(|| std::path::PathBuf::from(r"C:\Windows\Fonts"));

    if let Ok(bytes) =
        fs::read(fonts_dir.join("SegUIVar.ttf")).or_else(|_| fs::read(fonts_dir.join("segoeui.ttf")))
    {
        defs.font_data
            .insert("win_ui".to_owned(), Arc::new(FontData::from_owned(bytes)));
        if let Some(list) = defs.families.get_mut(&FontFamily::Proportional) {
            list.insert(0, "win_ui".to_owned());
        }
    }

    let mut sb = Vec::new();
    if let Ok(bytes) = fs::read(fonts_dir.join("seguisb.ttf")) {
        defs.font_data.insert(
            "win_ui_semibold".to_owned(),
            Arc::new(FontData::from_owned(bytes)),
        );
        sb.push("win_ui_semibold".to_owned());
    }
    if let Some(prop) = defs.families.get(&FontFamily::Proportional) {
        for f in prop {
            if f != "win_ui_semibold" {
                sb.push(f.clone());
            }
        }
    }
    defs.families.insert(FontFamily::Name("semibold".into()), sb);

    if let Ok(bytes) = fs::read(fonts_dir.join("consola.ttf")) {
        defs.font_data
            .insert("win_mono".to_owned(), Arc::new(FontData::from_owned(bytes)));
        if let Some(list) = defs.families.get_mut(&FontFamily::Monospace) {
            list.insert(0, "win_mono".to_owned());
        }
    }

    ctx.set_fonts(defs);

    let p = obsidian();
    let mut visuals = egui::Visuals::dark();
    visuals.panel_fill = p.ground;
    visuals.window_fill = p.card_fill;
    visuals.extreme_bg_color = p.ground;
    visuals.faint_bg_color = p.control_fill;
    visuals.widgets.inactive.bg_fill = p.control_fill;
    visuals.widgets.inactive.fg_stroke = Stroke::new(1.0, p.text_primary);
    visuals.widgets.hovered.bg_fill = p.control_hover;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0, p.rim_subtle);
    ctx.set_visuals(visuals);
}

pub fn paint_glow_backdrop(painter: &egui::Painter, rect: Rect) {
    let center = Pos2::new(rect.left() + rect.width() * 0.25, rect.top() + rect.height() * 0.08);
    let r = rect.width().max(rect.height()) * 0.56;
    const SEGS: usize = 36;
    let mut mesh = Mesh::default();
    mesh.colored_vertex(center, Color32::from_rgba_unmultiplied(0xE8, 0xEE, 0xF8, 16));
    for (rf, af) in [(0.32f32, 0.45f32), (0.68, 0.14), (1.0, 0.0)] {
        let col = Color32::from_rgba_unmultiplied(0xE8, 0xEE, 0xF8, (16.0 * af) as u8);
        for i in 0..SEGS {
            let a = (i as f32) * std::f32::consts::TAU / (SEGS as f32);
            mesh.colored_vertex(center + Vec2::new(a.cos() * r * rf, a.sin() * r * rf), col);
        }
    }
    for i in 0..SEGS {
        mesh.add_triangle(0, 1 + i as u32, 1 + ((i + 1) % SEGS) as u32);
    }
    for ring in 0..2usize {
        let ba = 1 + ring * SEGS;
        let bb = 1 + (ring + 1) * SEGS;
        for i in 0..SEGS {
            let n = (i + 1) % SEGS;
            mesh.add_triangle((ba + i) as u32, (bb + i) as u32, (bb + n) as u32);
            mesh.add_triangle((ba + i) as u32, (bb + n) as u32, (ba + n) as u32);
        }
    }
    painter.add(Shape::mesh(mesh));
}

pub fn draw_card(ui: &mut egui::Ui, radius: u8, margin: Margin, content: impl FnOnce(&mut egui::Ui)) {
    let idx = ui.painter().add(Shape::Noop);
    let resp = Frame::NONE.inner_margin(margin).show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        content(ui);
    });
    let rect = resp.response.rect;
    let cr = CornerRadius::same(radius);
    let p = obsidian();
    let mut shapes = Vec::with_capacity(4);
    shapes.push(Shape::rect_filled(
        rect.expand(4.0).translate(Vec2::new(0.0, 5.0)),
        CornerRadius::same(radius.saturating_add(4)),
        Color32::from_rgba_unmultiplied(0, 0, 0, 26),
    ));
    shapes.push(Shape::rect_filled(rect, cr, p.card_fill));
    shapes.push(Shape::rect_stroke(
        rect,
        cr,
        Stroke::new(1.0, p.rim_subtle),
        StrokeKind::Inside,
    ));
    ui.painter().set(idx, Shape::Vec(shapes));
}

pub fn hairline(ui: &mut egui::Ui, inset: f32) {
    let w = ui.available_width();
    let (rect, _) = ui.allocate_exact_size(Vec2::new(w, 1.0), Sense::hover());
    ui.painter().line_segment(
        [
            Pos2::new(rect.left() + inset, rect.center().y),
            Pos2::new(rect.right(), rect.center().y),
        ],
        Stroke::new(1.0, obsidian().hairline),
    );
}

pub fn toggle_row(
    ui: &mut egui::Ui,
    id_salt: &str,
    title: &str,
    subtitle: &str,
    checked: &mut bool,
) {
    let p = obsidian();
    Frame::NONE
        .inner_margin(Margin::symmetric(18, 11))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.vertical(|ui| {
                    ui.label(
                        RichText::new(title)
                            .font(semibold(13.0))
                            .color(p.text_primary),
                    );
                    ui.label(
                        RichText::new(subtitle)
                            .size(11.0)
                            .color(p.text_secondary),
                    );
                });
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    let (rect, resp) = ui.allocate_exact_size(Vec2::new(40.0, 22.0), Sense::click());
                    let anim = ui
                        .ctx()
                        .animate_bool_with_time(ui.make_persistent_id(id_salt), *checked, 0.15);
                    let bg = Color32::from_rgba_unmultiplied(
                        ((1.0 - anim) * 27.0 + anim * 243.0 * 0.25) as u8,
                        ((1.0 - anim) * 30.0 + anim * 245.0 * 0.25) as u8,
                        ((1.0 - anim) * 38.0 + anim * 247.0 * 0.25) as u8,
                        238,
                    );
                    ui.painter().rect(
                        rect,
                        CornerRadius::same(11),
                        bg,
                        Stroke::new(
                            1.0,
                            if *checked {
                                with_alpha(p.accent, 140)
                            } else {
                                p.rim_subtle
                            },
                        ),
                        StrokeKind::Inside,
                    );
                    let cx = egui::lerp((rect.left() + 11.0)..=(rect.right() - 11.0), anim);
                    ui.painter().circle_filled(
                        Pos2::new(cx, rect.center().y),
                        7.8,
                        if *checked { p.accent } else { p.text_secondary },
                    );
                    if resp.clicked() {
                        *checked = !*checked;
                    }
                });
            });
        });
}

pub fn primary_button(ui: &mut egui::Ui, label: &str) -> egui::Response {
    let p = obsidian();
    ui.add(
        egui::Button::new(
            RichText::new(label)
                .font(semibold(12.5))
                .color(p.on_accent),
        )
        .fill(p.accent)
        .stroke(Stroke::NONE)
        .corner_radius(CornerRadius::same(16))
        .min_size(Vec2::new(112.0, 34.0)),
    )
}

pub fn danger_button(ui: &mut egui::Ui, label: &str) -> egui::Response {
    let p = obsidian();
    ui.add(
        egui::Button::new(
            RichText::new(label)
                .font(semibold(12.5))
                .color(p.danger),
        )
        .fill(with_alpha(p.danger, 28))
        .stroke(Stroke::new(1.0, with_alpha(p.danger, 100)))
        .corner_radius(CornerRadius::same(16))
        .min_size(Vec2::new(112.0, 34.0)),
    )
}

pub fn subtle_button(ui: &mut egui::Ui, label: &str) -> egui::Response {
    let p = obsidian();
    ui.add(
        egui::Button::new(
            RichText::new(label)
                .size(12.0)
                .color(p.text_primary),
        )
        .fill(p.control_fill)
        .stroke(Stroke::NONE)
        .corner_radius(CornerRadius::same(15))
        .min_size(Vec2::new(0.0, 32.0)),
    )
}

pub fn chrome_close_min(ui: &mut egui::Ui, close: bool) -> egui::Response {
    let p = obsidian();
    let (rect, resp) = ui.allocate_exact_size(Vec2::splat(28.0), Sense::click());
    let hov = resp.hovered();
    if hov {
        let fill = if close {
            with_alpha(p.danger, 36)
        } else {
            p.control_hover
        };
        ui.painter().rect_filled(rect, CornerRadius::same(14), fill);
    }
    let fg = if hov && close {
        p.danger
    } else if hov {
        p.text_primary
    } else {
        p.text_secondary
    };
    let c = rect.center();
    let s = Stroke::new(1.35, fg);
    if close {
        ui.painter()
            .line_segment([Pos2::new(c.x - 4.0, c.y - 4.0), Pos2::new(c.x + 4.0, c.y + 4.0)], s);
        ui.painter()
            .line_segment([Pos2::new(c.x + 4.0, c.y - 4.0), Pos2::new(c.x - 4.0, c.y + 4.0)], s);
    } else {
        ui.painter()
            .line_segment([Pos2::new(c.x - 4.5, c.y), Pos2::new(c.x + 4.5, c.y)], s);
    }
    resp
}

pub fn paint_anox_badge(painter: &egui::Painter, rect: Rect, radius: u8) {
    painter.rect_filled(
        rect.expand(2.0).translate(Vec2::new(0.0, 2.0)),
        CornerRadius::same(radius.saturating_add(2)),
        Color32::from_rgba_unmultiplied(0, 0, 0, 30),
    );
    painter.rect_filled(
        rect,
        CornerRadius::same(radius),
        Color32::from_rgb(0xF5, 0xF7, 0xF6),
    );
    painter.rect_stroke(
        rect,
        CornerRadius::same(radius),
        Stroke::new(1.0, Color32::from_rgba_unmultiplied(0, 0, 0, 20)),
        StrokeKind::Inside,
    );
    let r = rect.shrink(rect.width() * 0.11);
    let p = |u: f32, v: f32| Pos2::new(r.left() + r.width() * u, r.top() + r.height() * v);

    let mut left_arm = Mesh::default();
    left_arm.colored_vertex(p(0.245, 0.750), Color32::from_rgb(0x24, 0x2A, 0x27));
    left_arm.colored_vertex(p(0.465, 0.220), Color32::from_rgb(0x0A, 0x0C, 0x0B));
    left_arm.colored_vertex(p(0.535, 0.220), Color32::from_rgb(0x0A, 0x0C, 0x0B));
    left_arm.colored_vertex(p(0.360, 0.750), Color32::from_rgb(0x1E, 0x24, 0x21));
    left_arm.add_triangle(0, 1, 2);
    left_arm.add_triangle(0, 2, 3);
    painter.add(Shape::mesh(left_arm));

    let mut top_fold = Mesh::default();
    top_fold.colored_vertex(p(0.465, 0.220), Color32::from_rgb(0x0A, 0x0C, 0x0B));
    top_fold.colored_vertex(p(0.535, 0.220), Color32::from_rgb(0x0A, 0x0C, 0x0B));
    top_fold.colored_vertex(p(0.635, 0.475), Color32::from_rgb(0x18, 0x1E, 0x1B));
    top_fold.colored_vertex(p(0.505, 0.410), Color32::from_rgb(0x1E, 0x24, 0x21));
    top_fold.add_triangle(0, 1, 2);
    top_fold.add_triangle(0, 2, 3);
    painter.add(Shape::mesh(top_fold));

    let mut shade_wing = Mesh::default();
    shade_wing.colored_vertex(p(0.575, 0.580), Color32::from_rgb(0x56, 0x5E, 0x5A));
    shade_wing.colored_vertex(p(0.665, 0.538), Color32::from_rgb(0x62, 0x6B, 0x66));
    shade_wing.colored_vertex(p(0.755, 0.750), Color32::from_rgb(0x8A, 0x94, 0x8F));
    shade_wing.colored_vertex(p(0.630, 0.750), Color32::from_rgb(0x78, 0x82, 0x7D));
    shade_wing.add_triangle(0, 1, 2);
    shade_wing.add_triangle(0, 2, 3);
    painter.add(Shape::mesh(shade_wing));
}

pub fn paint_check(painter: &egui::Painter, rect: Rect, color: Color32) {
    let p = |u: f32, v: f32| Pos2::new(rect.left() + rect.width() * u, rect.top() + rect.height() * v);
    let s = Stroke::new(2.0, color);
    painter.line_segment([p(0.22, 0.54), p(0.43, 0.74)], s);
    painter.line_segment([p(0.43, 0.74), p(0.80, 0.30)], s);
}
