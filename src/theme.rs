use eframe::egui::*;
pub const BG: Color32 = Color32::from_rgb(19, 24, 29);
pub const PANEL: Color32 = Color32::from_rgb(27, 33, 39);
pub const LINE: Color32 = Color32::from_rgb(47, 55, 63);
pub const INK: Color32 = Color32::from_rgb(231, 235, 234);
pub const MUTE: Color32 = Color32::from_rgb(155, 170, 179);
pub const MINT: Color32 = Color32::from_rgb(132, 230, 187);
pub const GOLD: Color32 = Color32::from_rgb(254, 180, 107);

pub fn style(ctx: &Context) {
    let mut v = Visuals::dark();
    v.panel_fill = PANEL;
    v.window_fill = PANEL;
    v.extreme_bg_color = BG;
    v.override_text_color = Some(INK);
    v.selection.bg_fill = Color32::from_rgb(46, 82, 72);
    v.selection.stroke = Stroke::new(1.0_f32, MINT);
    v.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, LINE);
    v.widgets.inactive.weak_bg_fill = LINE;
    v.widgets.hovered.weak_bg_fill = Color32::from_rgb(60, 74, 80);
    for w in [
        &mut v.widgets.inactive,
        &mut v.widgets.hovered,
        &mut v.widgets.active,
        &mut v.widgets.open,
    ] {
        w.corner_radius = CornerRadius::same(3);
        w.bg_stroke = Stroke::NONE;
        w.expansion = 0.;
    }
    ctx.set_theme(Theme::Dark);
    ctx.all_styles_mut(|s| {
        s.visuals = v.clone();
        s.spacing.item_spacing = vec2(10., 9.);
        s.spacing.button_padding = vec2(10., 6.);
        s.spacing.interact_size.y = 28.;
        for (style, font) in [
            (TextStyle::Body, FontId::proportional(15.)),
            (TextStyle::Button, FontId::proportional(15.)),
            (TextStyle::Monospace, FontId::monospace(14.)),
            (TextStyle::Heading, FontId::proportional(22.)),
        ] {
            s.text_styles.insert(style, font);
        }
    });
}

pub fn caption(ui: &mut Ui, text: &str) {
    ui.label(RichText::new(text).monospace().color(MUTE));
}

pub fn primary(ui: &mut Ui, label: &str) -> Response {
    ui.add(
        Button::new(RichText::new(label).color(BG).strong())
            .fill(MINT)
            .min_size(vec2(148., 38.)),
    )
}

pub fn icon(ui: &mut Ui) {
    let (r, _) = ui.allocate_exact_size(vec2(27., 26.), Sense::hover());
    for (i, w) in [1, 2, 3].into_iter().enumerate() {
        let size = vec2(w as f32 * 8., 6.);
        ui.painter().rect_filled(
            Rect::from_center_size(r.center() + vec2(0., i as f32 * 8. - 8.), size),
            0,
            MINT,
        );
    }
}

pub fn dots(p: &Painter, r: Rect) {
    for i in 0..=(r.width() / 24.) as i32 {
        for j in 0..=(r.height() / 24.) as i32 {
            p.rect_filled(
                Rect::from_min_size(
                    r.min + vec2(24. * i as f32, 24. * j as f32),
                    Vec2::splat(1.5),
                ),
                0,
                LINE,
            );
        }
    }
}

// A floating cutaway. Draw diagonals from rear to front to keep faces occluded.
pub fn island(ui: &Ui, c: Pos2) {
    let t = ui.input(|i| i.time) as f32;
    let p = ui.painter();
    for sum in 0..=12 {
        for x in 0..=6 {
            let z = sum - x;
            if !(0..=6).contains(&z) || ((x - 3) * (x - 3) + (z - 3) * (z - 3) > 14) {
                continue;
            }
            let stream = x == 3 + ((z / 2) % 2);
            let h = if stream {
                0
            } else if x < 3 && z < 4 {
                3 + (x + z) % 2
            } else {
                1 + (x * 3 + z) % 2
            };
            let depth = if (x - 3) * (x - 3) + (z - 3) * (z - 3) < 8 {
                4
            } else {
                2
            };
            for y in -depth..=h {
                let color = if y == h && stream {
                    [86, 159, 207]
                } else if y == h {
                    [122 + (x * 7 + z * 9) % 41, 208, 154]
                } else if y >= h - 2 {
                    [149, 107, 81]
                } else if x + z == 9 && y == -2 {
                    [237, 160, 76]
                } else {
                    [101, 113, 129]
                };
                let a = c + vec2(
                    (x - z) as f32 * 13.,
                    (sum - 6) as f32 * 6.5 - y as f32 * 13. + 3. * (t * 1.3).sin(),
                );
                let b = a + vec2(13., 6.5);
                let d = a + vec2(-13., 6.5);
                let e = a + vec2(0., 13.);
                let v = vec2(0., 13.);
                for (face, f) in [
                    ([a, b, e, d], 1.),
                    ([d, e, e + v, d + v], 0.8),
                    ([e, b, b + v, e + v], 0.59),
                ] {
                    let [r, g, b] = color.map(|v| (v as f32 * f) as u8);
                    let fill = Color32::from_rgb(r, g, b);
                    p.add(Shape::convex_polygon(
                        face.to_vec(),
                        fill,
                        Stroke::new(0.6_f32, fill),
                    ));
                }
            }
        }
    }
    ui.ctx()
        .request_repaint_after(std::time::Duration::from_millis(40));
}
