#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]
mod atlas;
mod jobs;
mod play;
mod saves;
mod scope;
mod theme;
use asymptotic::world::World;
use eframe::egui::*;
use std::{path::PathBuf, sync::mpsc::Receiver};
use theme::*;

#[derive(Clone, Copy, PartialEq)]
enum Tab {
    Play,
    Map,
    Live,
}

struct App {
    play: anyhow::Result<play::Play>,
    tab: Tab,
    saves: Vec<saves::Save>,
    scanning: Option<Receiver<Vec<saves::Save>>>,
    atlas: Option<atlas::Atlas>,
    scope: scope::Scope,

    opening: Option<Receiver<anyhow::Result<World>>>,
    error: Option<String>,
}

impl App {
    fn new(ctx: &Context) -> Self {
        style(ctx);
        let mut app = Self {
            atlas: None,
            scope: scope::Scope::new(),
            play: play::Play::new(),
            tab: Tab::Play,
            saves: vec![],
            scanning: None,
            opening: None,
            error: None,
        };
        if let Some(path) = std::env::args_os().nth(1) {
            app.open(ctx, path.into());
        }
        app
    }

    fn open(&mut self, ctx: &Context, path: PathBuf) {
        self.error = None;
        self.opening = Some(jobs::spawn(ctx, move || World::open(&path)));
    }
    fn pick(&mut self, ctx: &Context) {
        if let Some(path) = rfd::FileDialog::new()
            .set_title("Open a Java save or region folder")
            .pick_folder()
        {
            self.open(ctx, path);
        }
    }
}

impl eframe::App for App {
    fn update(&mut self, ctx: &Context, _: &mut eframe::Frame) {
        self.scope.poll(ctx, self.tab == Tab::Live);
        if let Ok(play) = &mut self.play {
            play.poll(ctx);
        }
        if let Some(rx) = &self.scanning
            && let Ok(saves) = rx.try_recv()
        {
            self.saves = saves;
            self.scanning = None;
        }
        if let Some(path) = ctx.input(|i| i.raw.dropped_files.first().and_then(|f| f.path.clone()))
        {
            self.open(ctx, path);
        }
        if ctx.input_mut(|i| i.consume_key(Modifiers::COMMAND, Key::O)) {
            self.pick(ctx);
        }
        if let Some(rx) = &self.opening
            && let Ok(result) = rx.try_recv()
        {
            self.opening = None;
            match result {
                Ok(world) => {
                    self.atlas = Some(atlas::Atlas::new(world, ctx));
                    self.tab = Tab::Map;
                }
                Err(err) => self.error = Some(format!("{err:#}")),
            }
        }
        TopBottomPanel::top("header")
            .frame(
                Frame::new()
                    .fill(PANEL)
                    .inner_margin(Margin::symmetric(19, 12)),
            )
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    icon(ui);
                    ui.label(RichText::new("Asymptotic").color(INK).size(19.).strong());
                    ui.add_space(25.);
                    for (tab, name, glyph) in [
                        (Tab::Play, "Play", Glyph::Grass),
                        (Tab::Map, "Map", Glyph::Chart),
                        (Tab::Live, "Live", Glyph::Probe),
                    ] {
                        if nav(ui, name, glyph, self.tab == tab).clicked() {
                            self.tab = tab;
                            if tab == Tab::Map && self.atlas.is_none() {
                                self.scanning = Some(jobs::spawn(ctx, saves::discover));
                            }
                        }
                    }
                    if self.scope.connected() {
                        let (r, _) = ui.allocate_exact_size(Vec2::splat(6.), Sense::hover());
                        ui.painter().rect_filled(r, 0, MINT);
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if self.opening.is_some() {
                            ui.spinner();
                        } else if self.tab == Tab::Map {
                            if ui.button("Open folder").clicked() {
                                self.pick(ctx);
                            }
                            if self.atlas.is_some() && ui.button("Worlds").clicked() {
                                self.atlas = None;
                                self.scanning = Some(jobs::spawn(ctx, saves::discover));
                            }
                        } else if self.tab == Tab::Play
                            && let Ok(play) = &mut self.play
                        {
                            play.account_button(ui);
                        }
                    });
                });
            });
        if let Some(msg) = self.error.clone() {
            TopBottomPanel::top("error").show(ctx, |ui| {
                ui.horizontal(|ui| {
                    if ui.button("Dismiss").clicked() {
                        self.error = None;
                    }
                    ui.colored_label(GOLD, msg);
                });
            });
        }
        match self.tab {
            Tab::Play => match &mut self.play {
                Ok(play) => play.show(ctx),
                Err(e) => {
                    CentralPanel::default().show(ctx, |ui| {
                        ui.label(format!("{e:#}"));
                    });
                }
            },
            Tab::Live => self.scope.show(ctx),
            Tab::Map => {
                if let Some(atlas) = &mut self.atlas {
                    if let Some(path) = atlas.show(ctx) {
                        self.open(ctx, path);
                    }
                } else {
                    CentralPanel::default()
                        .frame(Frame::new().fill(BG).inner_margin(24))
                        .show(ctx, |ui| {
                            if self.saves.is_empty() {
                                let r = ui.max_rect();
                                dots(ui.painter(), r);
                                island(ui, r.center() - vec2(0., 65.));
                                ui.add_space(r.height() * 0.5 + 56.);
                                ui.vertical_centered(|ui| {
                                    if self.opening.is_some() || self.scanning.is_some() {
                                        ui.spinner();
                                    } else {
                                        if primary(ui, "Open save").clicked() {
                                            self.pick(ctx);
                                        }
                                        caption(ui, "or drop a world folder");
                                    }
                                });
                            } else {
                                ui.horizontal(|ui| {
                                    ui.heading("Worlds");
                                    if ui.button("Refresh").clicked() {
                                        self.scanning = Some(jobs::spawn(ctx, saves::discover));
                                    }
                                });
                                ui.add_space(8.);
                                let mut open = None;
                                ScrollArea::vertical().show(ui, |ui| {
                                    for save in &self.saves {
                                        let (row, response) = ui.allocate_exact_size(
                                            vec2(ui.available_width(), 46.),
                                            Sense::click(),
                                        );
                                        if response.hovered() {
                                            ui.painter().rect_filled(row, 3, PANEL);
                                        }
                                        ui.painter().text(
                                            row.left_center() + vec2(12., 0.),
                                            Align2::LEFT_CENTER,
                                            save.name.chars().take(42).collect::<String>(),
                                            FontId::proportional(17.),
                                            INK,
                                        );
                                        ui.painter().text(
                                            row.right_center() - vec2(12., 0.),
                                            Align2::RIGHT_CENTER,
                                            save.owner.chars().take(28).collect::<String>(),
                                            FontId::monospace(14.),
                                            MUTE,
                                        );
                                        if response.clicked() {
                                            open = Some(save.path.clone());
                                        }
                                    }
                                });
                                if let Some(path) = open {
                                    self.open(ctx, path);
                                }
                            }
                        });
                }
            }
        }
    }
}

fn main() -> eframe::Result {
    let options = eframe::NativeOptions {
        viewport: ViewportBuilder::default()
            .with_icon(IconData {
                rgba: asymptotic::icon::pixels(128),
                width: 128,
                height: 128,
            })
            .with_inner_size([1120., 740.])
            .with_min_inner_size([800., 540.]),
        ..Default::default()
    };
    eframe::run_native(
        "Asymptotic",
        options,
        Box::new(|cc| Ok(Box::new(App::new(&cc.egui_ctx)))),
    )
}
