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

// Each cell is a complete stack. Back-to-front order keeps the tops occluded.
pub fn island(ui: &Ui, c: Pos2) {
    let t = ui.input(|i| i.time) as f32;
    let p = ui.painter();
    let c = c + vec2(0., 3. * (t * 1.3).sin() + 8.);
    for sum in 0i32..=18 {
        for x in 0i32..=9 {
            let z = sum - x;
            if !(0..=9).contains(&z) {
                continue;
            }
            let r = (x * 2 - 9) * (x * 2 - 9) + (z * 2 - 9) * (z * 2 - 9);
            if r > 144 {
                continue;
            }
            let river = x == 4 + (z / 3) % 2 || x == 5;
            let top = if river {
                0
            } else if x <= 3 && z <= 5 {
                3 - i32::from(x == 3 || z == 5)
            } else if x >= 7 && z <= 5 {
                2
            } else {
                1
            };
            let bottom = if r < 35 {
                -6
            } else if r < 90 {
                -5
            } else {
                -3
            };
            let cube = |y: i32, rgb: [u8; 3]| {
                let top = c + vec2(
                    (x - z) as f32 * 11.,
                    (sum - 9) as f32 * 5.5 - y as f32 * 10.,
                );
                let right = top + vec2(11., 5.5);
                let left = top + vec2(-11., 5.5);
                let front = top + vec2(0., 11.);
                let down = vec2(0., 10.);
                for (face, f) in [
                    ([top, right, front, left], 1.),
                    ([left, front, front + down, left + down], 0.79),
                    ([front, right, right + down, front + down], 0.57),
                ] {
                    let [r, g, b] = rgb.map(|v| (v as f32 * f) as u8);
                    let fill = Color32::from_rgb(r, g, b);
                    p.add(Shape::convex_polygon(
                        face.to_vec(),
                        fill,
                        Stroke::new(0.6_f32, fill),
                    ));
                }
            };
            for y in bottom..=top {
                let n = (x * 19 + z * 7 - y * 11).rem_euclid(23) as u8;
                let color = if y == top && river {
                    [76, 165 + n, 207]
                } else if y == top {
                    [129 + n, 197 + n / 2, 121]
                } else if y >= top - 2 {
                    [158 + n, 112, 83]
                } else if n == 12 {
                    [110, 232, 200]
                } else {
                    [102 + n, 116 + n, 137 + n]
                };
                cube(y, color);
            }
            for (a, b, base, h) in [(1, 2, 3, 5), (7, 3, 2, 4), (2, 7, 1, 3)] {
                let d = (x - a).abs() + (z - b).abs();
                if d == 0 {
                    cube(base + 1, [137, 86, 51]);
                }
                for k in 2..=h {
                    if d == 0 || k < h && d <= 1 {
                        cube(
                            base + k,
                            [54 + 6 * k as u8, 128 + 8 * k as u8, 101 + 5 * k as u8],
                        );
                    }
                }
            }
            if z == 7 && (3..=7).contains(&x) {
                cube(2, [217, 157, 94]);
                if x == 3 || x == 7 {
                    cube(3, [255, 189 + (t * 4.).sin().mul_add(12., 12.) as u8, 95]);
                }
            }
        }
    }
    ui.ctx()
        .request_repaint_after(std::time::Duration::from_millis(48));
}
pub const BLUE: Color32 = Color32::from_rgb(111, 198, 248);

// Original eight-pixel sprites, snapped to the panel grid.
pub enum Glyph {
    Grass,
    Chart,
    Probe,
}
pub fn sprite(p: &Painter, center: Pos2, glyph: Glyph, unit: f32) {
    let rows = match glyph {
        Glyph::Grass => [
            "ggglgglg", "flggfgfg", "bffbffbf", "sbfbsbbb", "bbsbbdsb", "sdbbbsbb", "bsbsbbds",
            "dsddsdss",
        ],
        Glyph::Chart => [
            "wwp..wwp", "wpwwppwp", "wpggwpbp", "wggfwbwp", "wfgubwwp", "wpbuwppp", "wwpwwwpp",
            "ppp..ppp",
        ],
        Glyph::Probe => [
            "...yy...", "..ywwy..", "..rwyr..", ".rruurr.", "...ss...", "...bb...", "...sb...",
            "...ds...",
        ],
    };
    let start = center - Vec2::splat(4. * unit);
    for (y, row) in rows.iter().enumerate() {
        for (x, c) in row.bytes().enumerate() {
            let rgb = match c {
                b'g' => [109, 189, 102],
                b'l' => [168, 218, 120],
                b'f' => [73, 139, 76],
                b'b' => [176, 123, 82],
                b's' => [129, 83, 55],
                b'd' => [90, 64, 54],
                b'w' => [253, 236, 185],
                b'p' => [218, 187, 128],
                b'u' => [88, 161, 206],
                b'r' => [223, 70, 45],
                b'y' => [255, 167, 75],
                _ => continue,
            };
            let origin = start + vec2(x as f32, y as f32) * unit;
            p.rect_filled(
                Rect::from_min_size(origin, Vec2::splat(unit)),
                0,
                Color32::from_rgb(rgb[0], rgb[1], rgb[2]),
            );
        }
    }
}

pub fn nav(ui: &mut Ui, label: &str, glyph: Glyph, active: bool) -> Response {
    let (r, response) = ui.allocate_exact_size(vec2(75., 32.), Sense::click());
    response.widget_info(|| WidgetInfo::selected(WidgetType::SelectableLabel, true, active, label));
    let p = ui.painter_at(r);
    if response.hovered() || active || response.has_focus() {
        p.rect_filled(
            r,
            2,
            if active {
                ui.visuals().selection.bg_fill
            } else {
                LINE
            },
        );
    }
    if active || response.has_focus() {
        p.rect_filled(
            Rect::from_min_size(r.left_bottom() - vec2(0., 2.), vec2(r.width(), 2.)),
            0,
            MINT,
        );
    }
    sprite(&p, r.left_center() + vec2(17., 0.), glyph, 2.);
    p.text(
        r.left_center() + vec2(33., 0.),
        Align2::LEFT_CENTER,
        label,
        FontId::proportional(15.),
        INK,
    );
    response
}
