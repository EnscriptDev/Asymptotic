use crate::{
    jobs::{self, Key, Loader, Progress},
    theme::*,
};
use asymptotic::{
    map::{self, Tile, tile_key},
    query::{Query, groups},
    world::{Pair, TILE, World},
};
use eframe::egui::*;
use std::{
    collections::{HashMap, HashSet},
    fs::OpenOptions,
    sync::{Arc, mpsc::Receiver},
};

struct Cached {
    tile: Tile,
    texture: TextureHandle,
    used: u64,
}
pub struct Atlas {
    dimensions: Vec<(&'static str, std::path::PathBuf)>,
    switch: Option<std::path::PathBuf>,
    world: Arc<World>,
    loader: Loader,
    cache: HashMap<Key, Cached>,
    pending: HashSet<Key>,
    clock: u64,
    center: [f64; 2],
    zoom: f32,
    selection: Option<Pair>,
    layer: Option<i32>,
    height: i32,
    grid: bool,
    coords: String,
    query: String,
    task: Option<Receiver<Progress>>,
    report: Option<Progress>,
    export: Option<Receiver<anyhow::Result<()>>>,
    message: String,
    visible: Rect,
}

impl Atlas {
    pub fn new(world: World, ctx: &Context) -> Self {
        let (x, z) = world.center();
        let world = Arc::new(world);
        Self {
            dimensions: crate::saves::dimensions(&world.path),
            switch: None,
            loader: Loader::new(ctx, world.clone()),
            world,
            cache: HashMap::new(),
            pending: HashSet::new(),
            clock: 0,
            center: [x as f64, z as f64],
            zoom: 2.,
            selection: None,
            layer: None,
            height: 64,
            grid: false,
            coords: String::new(),
            query: String::new(),
            task: None,
            report: None,
            export: None,
            message: String::new(),
            visible: Rect::NOTHING,
        }
    }

    pub fn name(&self) -> String {
        let path = &self.world.path;
        let folder = if path.ends_with("dimensions/minecraft/overworld/region") {
            path.ancestors().nth(4).unwrap_or(path)
        } else if path.ends_with("region") {
            path.parent().unwrap_or(path)
        } else {
            path
        };
        folder
            .file_name()
            .unwrap_or_default()
            .to_string_lossy()
            .chars()
            .take(32)
            .collect()
    }
    fn poll(&mut self, ctx: &Context) {
        self.clock += 1;
        while let Ok((key, tile)) = self.loader.ready.try_recv() {
            self.pending.remove(&key);
            let image = ColorImage::from_rgba_unmultiplied([TILE as usize; 2], &tile.rgba);
            let texture = ctx.load_texture("terrain", image, TextureOptions::NEAREST);
            self.cache.insert(
                key,
                Cached {
                    tile,
                    texture,
                    used: self.clock,
                },
            );
        }
        while self.cache.len() > 320 {
            let oldest = *self.cache.iter().min_by_key(|(_, v)| v.used).unwrap().0;
            self.cache.remove(&oldest);
        }
        if let Some(task) = &self.task
            && let Ok(p) = task.try_recv()
        {
            if p.done == self.world.count {
                self.task = None;
            }
            self.report = Some(p);
        }
        if let Some(task) = &self.export
            && let Ok(result) = task.try_recv()
        {
            self.message = match result {
                Ok(()) => "PNG saved".into(),
                Err(e) => e.to_string(),
            };
            self.export = None;
        }
    }

    fn at(&self, p: Pos2) -> [f64; 2] {
        let d = (p - self.visible.center()) / self.zoom;
        [self.center[0] + d.x as f64, self.center[1] + d.y as f64]
    }
    fn screen(&self, x: i32, z: i32) -> Pos2 {
        self.visible.center()
            + vec2(
                (x as f64 - self.center[0]) as f32,
                (z as f64 - self.center[1]) as f32,
            ) * self.zoom
    }
    fn jump(&mut self, (x, z): Pair) {
        self.center = [x as f64 + 0.5, z as f64 + 0.5];
        self.selection = Some((x, z));
        self.zoom = self.zoom.max(5.);
    }
    fn save(&mut self, ctx: &Context) {
        let a = self.at(self.visible.min);
        let b = self.at(self.visible.max);
        let min = (a[0].floor() as i32, a[1].floor() as i32);
        let size = (
            (b[0].ceil() as i32 - min.0) as u32,
            (b[1].ceil() as i32 - min.1) as u32,
        );
        let Some(path) = rfd::FileDialog::new()
            .add_filter("PNG", &["png"])
            .set_file_name("map.png")
            .save_file()
        else {
            return;
        };
        let layer = self.layer;
        let world = self.world.clone();
        self.message.clear();
        self.export = Some(jobs::spawn(ctx, move || {
            let mut bytes = Vec::new();
            map::export(&world, layer, min, size, &mut bytes)?;
            let mut file = OpenOptions::new().write(true).create_new(true).open(path)?;
            std::io::Write::write_all(&mut file, &bytes)?;
            Ok(())
        }));
    }

    pub fn show(&mut self, ctx: &Context) -> Option<std::path::PathBuf> {
        self.poll(ctx);
        SidePanel::right("atlas-tools")
            .resizable(false)
            .exact_width(277.)
            .frame(Frame::new().fill(PANEL).inner_margin(17))
            .show(ctx, |ui| {
                ScrollArea::vertical().show(ui, |ui| self.controls(ui));
            });
        CentralPanel::default()
            .frame(Frame::new().fill(BG))
            .show(ctx, |ui| self.canvas(ui));
        self.switch.take()
    }

    fn controls(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.heading(self.name());
            if ui.button("Reload").clicked() {
                self.switch = Some(self.world.path.clone());
            }
        });
        if self.dimensions.len() > 1 {
            ui.horizontal(|ui| {
                for (label, path) in &self.dimensions {
                    if ui
                        .selectable_label(*path == self.world.path, *label)
                        .clicked()
                        && *path != self.world.path
                    {
                        self.switch = Some(path.clone());
                    }
                }
            });
        }
        caption(ui, &format!("{} chunks", self.world.count));
        if !self.world.warnings.is_empty() {
            ui.colored_label(GOLD, &self.world.warnings[0]);
        }
        ui.horizontal(|ui| {
            if ui
                .selectable_label(self.layer.is_none(), "Surface")
                .clicked()
            {
                self.layer = None;
            }
            if ui.selectable_label(self.layer.is_some(), "Slice").clicked() {
                self.layer = Some(self.height);
            }
            if ui
                .add(
                    DragValue::new(&mut self.height)
                        .prefix("Y ")
                        .range(-2048..=2047),
                )
                .changed()
            {
                self.layer = Some(self.height);
            }
        });
        ui.horizontal(|ui| {
            let field = ui.add(
                TextEdit::singleline(&mut self.coords)
                    .desired_width(145.)
                    .hint_text("X Z  or  X Y Z"),
            );
            if ui.button("Go").clicked()
                || field.lost_focus() && ui.input(|i| i.key_pressed(KeyCode::Enter))
            {
                if let Some((x, y, z)) = coordinates(&self.coords) {
                    if let Some(y) = y {
                        self.layer = Some(y);
                        self.height = y;
                    }
                    self.jump((x, z));
                    self.message.clear();
                } else {
                    self.message = "Enter X Z or X Y Z in bounds".into();
                }
            }
        });
        ui.horizontal(|ui| {
            ui.checkbox(&mut self.grid, "Chunks");
            if ui
                .add_enabled(
                    self.export.is_none() && self.visible.is_positive(),
                    Button::new(if self.export.is_some() {
                        "Saving…"
                    } else {
                        "Save PNG"
                    }),
                )
                .clicked()
            {
                self.save(ui.ctx());
            }
        });
        if !self.message.is_empty() {
            ui.colored_label(GOLD, &self.message);
        }
        ui.separator();
        caption(ui, "BLOCK");
        let mut start_search = false;
        if let Some((x, z)) = self.selection {
            let key = tile_key(x, z);
            let entry = self.cache.get_mut(&(key, self.layer));
            if let Some(t) = entry {
                t.used = self.clock;
                if let Some((y, b)) = t.tile.inspect(x, z) {
                    ui.colored_label(MINT, b.short());
                    ui.monospace(format!("{x}  {y}  {z}"));
                    for (k, v) in &b.properties {
                        ui.label(format!("{k}   {v}"));
                    }
                    ui.horizontal(|ui| {
                        if ui.button("Copy").clicked() {
                            let state = if b.properties.is_empty() {
                                String::new()
                            } else {
                                format!("[{}]", b.state())
                            };
                            ui.ctx().copy_text(format!("{x} {y} {z} {}{state}", b.name));
                        }
                        if ui.button("Find same").clicked() {
                            self.query = b.name.clone();
                            self.task = None;
                            start_search = true;
                            self.report = None;
                        }
                    });
                } else {
                    ui.label(format!("{x}, {z}   No block"));
                }
            } else if !self.world.tiles.contains_key(&key) {
                ui.label("Outside saved terrain");
            } else {
                ui.label("Loading…");
            }
        } else {
            ui.label("Select a block");
        }
        ui.separator();
        caption(ui, "FIND BLOCKS");
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = vec2(4., 4.);
            for group in groups() {
                let selector = format!("#{group}");
                if ui.selectable_label(self.query == selector, group).clicked() {
                    self.query = selector;
                    self.task = None;
                    start_search = true;
                }
            }
        });
        let edit = ui.add(
            TextEdit::singleline(&mut self.query)
                .desired_width(225.)
                .hint_text("Block ID or state"),
        );
        if edit.changed() {
            self.report = None;
            self.task = None;
            self.message.clear();
        }
        let enter = edit.lost_focus() && ui.input(|i| i.key_pressed(KeyCode::Enter));
        ui.horizontal(|ui| {
            if self.task.is_some() {
                if ui.button("Stop").clicked() {
                    self.task = None;
                    self.report = None;
                }
            } else if ui
                .add_enabled(!self.query.trim().is_empty(), Button::new("Search world"))
                .clicked()
            {
                start_search = true;
            }
            if self.report.is_some() && ui.button("Clear").clicked() {
                self.report = None;
                self.task = None;
                self.query.clear();
                start_search = false;
            }
        });
        if (start_search || enter) && !self.query.trim().is_empty() {
            self.report = None;
            self.task = None;
            self.message.clear();
            match Query::parse(&self.query) {
                Ok(query) => {
                    self.task = Some(jobs::search(
                        ui.ctx(),
                        self.world.clone(),
                        (self.center[0].floor() as i32, self.center[1].floor() as i32),
                        query,
                    ))
                }
                Err(e) => self.message = e.to_string(),
            }
        }
        let mut jump = None;
        if let Some(p) = &self.report {
            if p.done < self.world.count {
                ui.add(ProgressBar::new(p.done as f32 / self.world.count as f32));
            }
            ui.label(format!("{} found", p.count));
            if p.failed != 0 {
                ui.colored_label(GOLD, format!("{} unreadable chunks", p.failed));
            }
            for hit in &p.nearest {
                let [x, y, z] = hit.pos;
                let active = self.selection == Some((x, z)) && self.layer == Some(y);
                let text = if self.query.starts_with('#') {
                    format!("{}\n{x}  {y}  {z}", hit.id)
                } else {
                    format!("{x}  {y}  {z}")
                };
                if ui
                    .selectable_label(active, RichText::new(text).monospace())
                    .clicked()
                {
                    jump = Some(hit.pos);
                }
            }
        }
        if let Some([x, y, z]) = jump {
            self.jump((x, z));
            self.height = y;
            self.layer = Some(y);
        }
    }

    fn canvas(&mut self, ui: &mut Ui) {
        let (r, response) = ui.allocate_exact_size(ui.available_size(), Sense::click_and_drag());
        self.visible = r;
        let p = ui.painter_at(r);
        dots(&p, r);
        if response.dragged() {
            let d = response.drag_delta() / self.zoom;
            self.center[0] -= d.x as f64;
            self.center[1] -= d.y as f64;
        }
        if let Some(cursor) = response.hover_pos() {
            let before = self.at(cursor);
            let factor = ui.input(|i| (i.smooth_scroll_delta.y * 0.006).exp() * i.zoom_delta());
            // Bound the visible working set even on large displays.
            self.zoom = (self.zoom * factor).clamp(
                (r.width().max(r.height()) / (14. * TILE as f32)).clamp(0.35, 1.),
                32.,
            );
            let after = self.at(cursor);
            self.center[0] += before[0] - after[0];
            self.center[1] += before[1] - after[1];
            if response.clicked() {
                self.selection = Some((before[0].floor() as i32, before[1].floor() as i32));
            }
        }
        for c in &mut self.center {
            *c = c.clamp(-30_000_000., 30_000_000.);
        }
        let [x0, z0] = self.at(r.min).map(|v| v.floor() as i32);
        let [x1, z1] = self.at(r.max).map(|v| v.ceil() as i32);
        let mut need = vec![];
        let mut error = None;
        if let Some((x, z)) = self.selection {
            need.push((0., tile_key(x, z)));
        }
        for z in z0.div_euclid(TILE)..=z1.div_euclid(TILE) {
            for x in x0.div_euclid(TILE)..=x1.div_euclid(TILE) {
                let rect = Rect::from_min_max(
                    self.screen(x * TILE, z * TILE),
                    self.screen((x + 1) * TILE, (z + 1) * TILE),
                );
                if let Some(c) = self.cache.get_mut(&((x, z), self.layer)) {
                    c.used = self.clock;
                    p.image(
                        c.texture.id(),
                        rect,
                        Rect::from_min_max(Pos2::ZERO, pos2(1., 1.)),
                        Color32::WHITE,
                    );
                    if let Some(e) = c.tile.errors.first() {
                        error = Some(e.clone());
                    }
                } else {
                    need.push((rect.center().distance(r.center()), (x, z)));
                }
            }
        }
        need.sort_by(|a, b| a.0.total_cmp(&b.0));
        for (_, key) in need {
            let k = (key, self.layer);
            if !self.world.tiles.contains_key(&key)
                || self.cache.contains_key(&k)
                || self.pending.contains(&k)
            {
                continue;
            }
            if self.loader.jobs.try_send(k).is_err() {
                break;
            }
            self.pending.insert(k);
        }
        if self.grid {
            let line = Stroke::new(1.0_f32, Color32::from_white_alpha(55));
            for x in x0.div_euclid(16)..=x1.div_euclid(16) {
                p.vline(self.screen(x * 16, 0).x, r.y_range(), line);
            }
            for z in z0.div_euclid(16)..=z1.div_euclid(16) {
                p.hline(r.x_range(), self.screen(0, z * 16).y, line);
            }
        }
        // At a shared X/Z column prefer the first (lowest) result on the surface.
        // Slice views only draw matches on the current Y.
        let mut nearest = None;
        let mut seen = HashSet::new();
        if let Some(report) = &self.report {
            for hit in &report.nearest {
                let [x, y, z] = hit.pos;
                if self.layer.is_some_and(|height| height != y) || !seen.insert((x, z)) {
                    continue;
                }
                let point = self.screen(x, z) + Vec2::splat(self.zoom * 0.5);
                if !r.contains(point) {
                    continue;
                }
                let size = self.zoom.clamp(7., 14.);
                let marker = Rect::from_center_size(point, Vec2::splat(size));
                p.rect_filled(marker.expand(2.), 0, BG);
                p.rect_filled(marker, 0, GOLD);
                p.rect_filled(marker.shrink(size * 0.3), 0, INK);
                if let Some(cursor) = response.hover_pos() {
                    let d = point.distance(cursor);
                    if d <= size.max(9.) && nearest.as_ref().is_none_or(|(prev, _)| d < *prev) {
                        nearest = Some((d, hit));
                    }
                }
            }
        }
        if let Some((_, hit)) = nearest {
            let [x, y, z] = hit.pos;
            response
                .clone()
                .on_hover_text_at_pointer(format!("{}   {x} {y} {z}", hit.id));
            if response.clicked() {
                self.height = y;
                self.layer = Some(y);
                self.jump((x, z));
            }
        }
        if let Some((x, z)) = self.selection {
            let mark = Rect::from_min_size(self.screen(x, z), Vec2::splat(self.zoom));
            p.rect_stroke(
                mark.expand(2.),
                0,
                Stroke::new(3.0_f32, BG),
                StrokeKind::Middle,
            );
            p.rect_stroke(
                mark.expand(2.),
                0,
                Stroke::new(1.5_f32, GOLD),
                StrokeKind::Middle,
            );
        }
        let [x, z] = self
            .at(response.hover_pos().unwrap_or(r.center()))
            .map(|v| v.floor() as i32);
        let info = format!(
            "X {x}   Z {z}    /    Chunk {}  {}",
            x.div_euclid(16),
            z.div_euclid(16)
        );
        let a = r.left_bottom() + vec2(14., -14.);
        p.rect_filled(
            Rect::from_min_size(a - vec2(0., 30.), vec2(385., 30.)),
            3,
            BG,
        );
        p.text(
            a + vec2(9., -15.),
            Align2::LEFT_CENTER,
            info,
            FontId::monospace(13.),
            INK,
        );
        if let Some(err) = error {
            p.text(
                r.left_top() + vec2(16., 16.),
                Align2::LEFT_TOP,
                err,
                FontId::monospace(14.),
                GOLD,
            );
        }
    }
}
use eframe::egui::Key as KeyCode;

fn coordinates(s: &str) -> Option<(i32, Option<i32>, i32)> {
    let mut values = s
        .split(|c: char| c.is_whitespace() || c == ',')
        .filter(|part| !part.is_empty())
        .map(|part| part.parse::<f64>().ok().map(f64::floor));
    let (x, b) = (values.next()??, values.next()??);
    let (y, z) = match values.next() {
        Some(Some(z)) if (-2048.0..=2047.0).contains(&b) && values.next().is_none() => {
            (Some(b as i32), z)
        }
        None => (None, b),
        _ => return None,
    };
    (x.abs() <= 30_000_000. && z.abs() <= 30_000_000.).then_some((x as i32, y, z as i32))
}

#[test]
fn jump_accepts_copied_positions_and_floors_negative_coordinates() {
    assert_eq!(coordinates("-8.1 70.9 1.2"), Some((-9, Some(70), 1)));
    assert_eq!(coordinates("-5, 7"), Some((-5, None, 7)));
    for text in ["5 6 7 8", "0 NaN", "1 2048 1", "-30000001 0", "hello 8"] {
        assert_eq!(coordinates(text), None);
    }
}
