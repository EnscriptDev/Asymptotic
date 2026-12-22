use crate::theme::*;
use asymptotic::live::{ADDRESS, Feed};
use eframe::egui::*;
use std::{net::UdpSocket, time::Duration};

pub struct Scope {
    feed: Feed,
    socket: std::io::Result<UdpSocket>,
    query: String,
    tracked: String,
    radius: f32,
    selected: Option<[i32; 3]>,
    scanning: bool,
}

impl Scope {
    pub fn new() -> Self {
        Self {
            feed: Feed::default(),
            socket: UdpSocket::bind(ADDRESS).and_then(|s| {
                s.set_nonblocking(true)?;
                Ok(s)
            }),
            query: String::new(),
            tracked: String::new(),
            radius: 128.,
            selected: None,
            scanning: false,
        }
    }
    pub fn poll(&mut self, ctx: &Context, visible: bool) {
        if let Ok(s) = &self.socket {
            self.feed.poll(s);
            ctx.request_repaint_after(Duration::from_millis(if visible { 50 } else { 250 }));
        }
    }
    pub fn connected(&self) -> bool {
        self.feed.frame.is_some()
    }
    pub fn show(&mut self, ctx: &Context) {
        let Some(f) = &self.feed.frame else {
            self.selected = None;
            self.tracked.clear();
            self.scanning = false;
            CentralPanel::default()
                .frame(Frame::new().fill(BG))
                .show(ctx, |ui| {
                    let r = ui.max_rect();
                    dots(ui.painter(), r);
                    let c = r.center();
                    for i in 0..3 {
                        let t = (ui.input(|i| i.time) as f32 * 0.36 + i as f32 / 3.).fract();
                        ui.painter().circle_stroke(
                            c - vec2(0., 70.),
                            t * 84.,
                            Stroke::new(1.5_f32, MINT.gamma_multiply(1. - t)),
                        );
                    }
                    ui.painter().rect_filled(
                        Rect::from_center_size(c - vec2(0., 70.), Vec2::splat(7.)),
                        0,
                        MINT,
                    );
                    ui.add_space(r.height() / 2. + 22.);
                    ui.vertical_centered(|ui| {
                        if let Err(e) = &self.socket {
                            ui.heading("Local link unavailable");
                            ui.label(e.to_string());
                            if ui.button("Retry").clicked() {
                                *self = Self::new();
                            }
                        } else {
                            ui.heading("Waiting for Minecraft");
                            caption(ui, "F8   Tools     Alt I   Inspector     Alt R   Radar");
                        }
                    });
                });
            return;
        };
        if !f.players.iter().any(|p| p.name == self.tracked) {
            self.tracked.clear();
        }
        if !f
            .hits
            .iter()
            .any(|h| self.selected == Some([h.x, h.y, h.z]))
        {
            self.selected = None;
        }
        if self.scanning != f.scan.is_some() {
            self.scanning = f.scan.is_some();
            self.radius = if self.scanning { 24. } else { 128. };
        }
        SidePanel::right("telemetry")
            .resizable(false)
            .exact_width(300.)
            .frame(Frame::new().fill(PANEL).inner_margin(18))
            .show(ctx, |ui| {
                ScrollArea::vertical().show(ui, |ui| {
                    if !f.game.is_empty() {
                        caption(ui, &format!("JAVA   {}", f.game));
                    }
                    ui.heading(
                        f.dimension
                            .strip_prefix("minecraft:")
                            .unwrap_or(&f.dimension),
                    );
                    ui.monospace(format!("{:.1}   {:.1}   {:.1}", f.me.x, f.me.y, f.me.z));
                    if let Some(group) = &f.scan {
                        ui.separator();
                        ui.horizontal(|ui| {
                            caption(ui, "SCAN");
                            ui.label(group.trim_start_matches("minecraft:"));
                            caption(ui, &format!("{}/32", f.hits.len()));
                        });
                        if f.hits.is_empty() {
                            ui.label(if f.scan_ready {
                                "No matches"
                            } else {
                                "Scanning…"
                            });
                        } else {
                            ScrollArea::vertical()
                                .id_salt("hits")
                                .max_height(132.)
                                .show(ui, |ui| {
                                    for h in &f.hits {
                                        let xyz = [h.x, h.y, h.z];
                                        let label = format!(
                                            "{}   {:.1} m",
                                            h.id.trim_start_matches("minecraft:"),
                                            h.distance(&f.me)
                                        );
                                        if ui
                                            .selectable_label(self.selected == Some(xyz), label)
                                            .clicked()
                                        {
                                            self.selected = if self.selected == Some(xyz) {
                                                None
                                            } else {
                                                Some(xyz)
                                            };
                                        }
                                    }
                                });
                            if let Some([x, y, z]) = self
                                .selected
                                .or_else(|| f.hits.first().map(|h| [h.x, h.y, h.z]))
                            {
                                ui.horizontal(|ui| {
                                    let coords = format!("{x} {y} {z}");
                                    ui.monospace(&coords);
                                    if ui.button("Copy").clicked() {
                                        ui.ctx().copy_text(coords);
                                    }
                                });
                            }
                        }
                    }
                    if f.probe.is_some() || f.pinned || f.scan.is_none() && !f.radar {
                        ui.separator();
                        caption(ui, if f.pinned { "PINNED" } else { "INSPECTOR" });
                        if let Some(b) = &f.probe {
                            ui.colored_label(
                                MINT,
                                b.id.strip_prefix("minecraft:").unwrap_or(&b.id),
                            );
                            ui.monospace(format!("{}  {}  {}", b.x, b.y, b.z));
                            for (k, v) in &b.state {
                                ui.label(format!("{k}   {v}"));
                            }
                            ui.label(format!(
                                "Light {}    Sky {}    Input {}",
                                b.light, b.sky, b.input
                            ));
                            ui.horizontal(|ui| {
                                ui.monospace(format!("Signal {:2}", b.signal));
                                if ui.button("Copy CSV").clicked() {
                                    let mut csv = String::from("tick,signal\n");
                                    for (t, s) in &self.feed.history {
                                        csv += &format!("{t},{s}\n");
                                    }
                                    ui.ctx().copy_text(csv);
                                }
                            });
                            let (r, _) = ui.allocate_exact_size(
                                vec2(ui.available_width(), 75.),
                                Sense::hover(),
                            );
                            let p = ui.painter();
                            p.rect_filled(r, 0, BG);
                            let mut prev: Option<(u64, Pos2)> = None;
                            for &(tick, s) in &self.feed.history {
                                let point = pos2(
                                    r.right() - (f.tick - tick) as f32 * r.width() / 199.,
                                    r.bottom() - 4. - (r.height() - 8.) * s as f32 / 15.,
                                );
                                if let Some((t, a)) = prev
                                    && t + 1 == tick
                                {
                                    let step = pos2(point.x, a.y);
                                    p.line_segment([a, step], Stroke::new(1.5_f32, MINT));
                                    p.line_segment([step, point], Stroke::new(1.5_f32, MINT));
                                }
                                p.circle_filled(point, 1., MINT);
                                prev = Some((tick, point));
                            }
                            let timing = self.feed.timing();
                            if let Some(high) = timing.high {
                                ui.horizontal(|ui| {
                                    ui.monospace(format!("High {high}t"));
                                    if let Some(t) = timing.period {
                                        ui.monospace(format!("Period {t}t"));
                                    }
                                });
                            }
                        } else {
                            ui.label(if f.pinned {
                                "Pin outside loaded chunks"
                            } else {
                                "Alt I   Inspect a block"
                            });
                        }
                    }
                    if !f.radar && f.players.is_empty() {
                        return;
                    }
                    ui.separator();
                    caption(ui, &format!("PLAYERS   {}", f.players.len()));
                    ui.add(
                        TextEdit::singleline(&mut self.query)
                            .hint_text("Find player")
                            .desired_width(245.),
                    );
                    let filter = self.query.to_lowercase();
                    for p in f
                        .players
                        .iter()
                        .filter(|p| p.name.to_lowercase().contains(&filter))
                    {
                        let active = p.name == self.tracked;
                        if ui
                            .selectable_label(
                                active,
                                format!("{}     {:.0} m", p.name, f.me.distance(p)),
                            )
                            .clicked()
                        {
                            self.tracked = if active {
                                String::new()
                            } else {
                                p.name.clone()
                            };
                        }
                        if active {
                            ui.monospace(format!("{:.1}  {:.1}  {:.1}", p.x, p.y, p.z));
                            let ping = if p.ping < 0 {
                                String::new()
                            } else {
                                format!("    {} ms", p.ping)
                            };
                            ui.label(format!("ΔY {:+.1}{ping}", p.y - f.me.y));
                            if let Some(speed) = self.feed.speed(&p.name) {
                                ui.monospace(format!("{speed:.1} blocks/s"));
                            }
                            if ui.button("Copy coordinates").clicked() {
                                ui.ctx()
                                    .copy_text(format!("{:.1} {:.1} {:.1}", p.x, p.y, p.z));
                            }
                        }
                    }
                });
            });
        CentralPanel::default()
            .frame(Frame::new().fill(BG))
            .show(ctx, |ui| {
                let r = ui.max_rect();
                let c = r.center();
                let painter = ui.painter_at(r);
                let p = &painter;
                dots(p, r);
                let size = r.width().min(r.height()) * 0.41;
                if ui.rect_contains_pointer(r) {
                    self.radius = (self.radius
                        * ui.input(|i| (-i.smooth_scroll_delta.y * 0.004).exp()))
                    .clamp(16., 1024.);
                }
                for i in 1..=4 {
                    p.circle_stroke(c, size * i as f32 / 4., Stroke::new(1.0_f32, LINE));
                }
                p.hline(c.x - size..=c.x + size, c.y, Stroke::new(1.0_f32, LINE));
                p.vline(c.x, c.y - size..=c.y + size, Stroke::new(1.0_f32, LINE));
                for (d, label) in [
                    (Vec2::UP, "N"),
                    (Vec2::RIGHT, "E"),
                    (Vec2::DOWN, "S"),
                    (Vec2::LEFT, "W"),
                ] {
                    p.text(
                        c + d * (size + 18.),
                        Align2::CENTER_CENTER,
                        label,
                        FontId::monospace(15.),
                        MUTE,
                    );
                }
                ui.scope_builder(
                    UiBuilder::new()
                        .max_rect(Rect::from_min_size(r.min + vec2(14., 12.), vec2(265., 32.))),
                    |ui| {
                        ui.horizontal(|ui| {
                            for zoom in [24., 64., 128., 256.] {
                                if ui
                                    .selectable_label(self.radius == zoom, format!("{zoom:.0}m"))
                                    .clicked()
                                {
                                    self.radius = zoom;
                                }
                            }
                        });
                    },
                );
                draw_hits(ui, p, f, size, self.radius, &mut self.selected);
                let a = f.yaw.to_radians();
                let dir = vec2(-a.sin(), a.cos());
                p.add(Shape::convex_polygon(
                    vec![
                        c + dir * 11.,
                        c - dir * 6. + dir.rot90() * 6.,
                        c - dir * 6. - dir.rot90() * 6.,
                    ],
                    MINT,
                    Stroke::NONE,
                ));
                let filter = self.query.to_lowercase();
                for player in f.players.iter().rev() {
                    if !player.name.to_lowercase().contains(&filter) {
                        continue;
                    }
                    let d = vec2((player.x - f.me.x) as f32, (player.z - f.me.z) as f32);
                    let point = c + d * (size / self.radius.max(d.length()));
                    let active = player.name == self.tracked;
                    let hit = ui.interact(
                        Rect::from_center_size(point, Vec2::splat(15.)),
                        Id::new(("player", &player.name)),
                        Sense::click(),
                    );
                    if hit.clicked() {
                        self.tracked = player.name.clone();
                    }
                    if active {
                        let mut last: Option<(u64, Pos2)> = None;
                        if let Some(trail) = self.feed.trails.get(&player.name) {
                            for &(t, x, z) in trail {
                                let offset = vec2((x - f.me.x) as f32, (z - f.me.z) as f32);
                                if offset.length() > self.radius {
                                    last = None;
                                    continue;
                                }
                                let next = c + offset * (size / self.radius);
                                if let Some((prev, a)) = last
                                    && prev + 1 == t
                                {
                                    p.line_segment(
                                        [a, next],
                                        Stroke::new(
                                            2.0_f32,
                                            GOLD.gamma_multiply(1. - (f.tick - t) as f32 / 105.),
                                        ),
                                    );
                                }
                                last = Some((t, next));
                            }
                        }
                        p.line_segment([c, point], Stroke::new(1.0_f32, GOLD));
                    }
                    p.rect_filled(
                        Rect::from_center_size(point, Vec2::splat(if active { 11. } else { 7. })),
                        0,
                        if active { INK } else { GOLD },
                    );
                    if active || hit.hovered() || f.players.len() <= 6 {
                        p.text(
                            point - vec2(0., 11.),
                            Align2::CENTER_BOTTOM,
                            &player.name,
                            FontId::monospace(14.),
                            INK,
                        );
                    }
                }
                p.text(
                    r.left_bottom() + vec2(18., -16.),
                    Align2::LEFT_BOTTOM,
                    format!("{:.0} m", self.radius),
                    FontId::monospace(14.),
                    MUTE,
                );
            });
    }
}

fn draw_hits(
    ui: &Ui,
    p: &Painter,
    f: &asymptotic::live::Frame,
    size: f32,
    radius: f32,
    selected: &mut Option<[i32; 3]>,
) {
    let r = p.clip_rect();
    let c = r.center();
    let target = selected.or_else(|| f.hits.first().map(|h| [h.x, h.y, h.z]));
    let mut highlighted = None;
    let mut near = None;
    for h in f.hits.iter().rev() {
        let d = vec2(
            (h.x as f64 + 0.5 - f.me.x) as f32,
            (h.z as f64 + 0.5 - f.me.z) as f32,
        );
        let point = c + d * (size / radius.max(d.length()));
        let coords = [h.x, h.y, h.z];
        if let Some(cursor) = ui.input(|i| i.pointer.hover_pos()) {
            let dist = cursor.distance(point);
            if dist <= 9. && near.as_ref().is_none_or(|(prev, _)| dist <= *prev) {
                near = Some((dist, coords));
            }
        }
        let active = target == Some(coords);
        let marker = Rect::from_center_size(point, Vec2::splat(if active { 12. } else { 8. }));
        p.rect_filled(marker.expand(1.), 0, BG);
        p.rect_filled(marker, 0, if active { INK } else { BLUE });
        p.rect_filled(marker.shrink(2.), 0, BG);
        if active {
            highlighted = Some((point, h));
        }
    }
    if let Some((_, coords)) = near {
        if ui.input(|i| i.pointer.primary_clicked()) {
            *selected = Some(coords);
        }
        if let Some(h) = f.hits.iter().find(|h| [h.x, h.y, h.z] == coords) {
            let d = vec2(
                (h.x as f64 + 0.5 - f.me.x) as f32,
                (h.z as f64 + 0.5 - f.me.z) as f32,
            );
            highlighted = Some((c + d * (size / radius.max(d.length())), h));
        }
    }
    if let Some((point, h)) = highlighted {
        p.line_segment([c, point], Stroke::new(1.5_f32, BLUE));
        let label = format!(
            "{}   ΔY {:+}",
            h.id.trim_start_matches("minecraft:"),
            h.y - f.me.y.floor() as i32
        );
        let galley = p.layout_no_wrap(label, FontId::monospace(14.), INK);
        let left = (point.x - galley.size().x / 2.).clamp(
            r.left() + 6.,
            (r.right() - galley.size().x - 6.).max(r.left() + 6.),
        );
        let at = pos2(
            left,
            if point.y < r.top() + 75. {
                point.y + 14.
            } else {
                point.y - 30.
            },
        );
        p.rect_filled(Rect::from_min_size(at, galley.size()).expand(3.), 0, PANEL);
        p.galley(at, galley, INK);
    }
}
