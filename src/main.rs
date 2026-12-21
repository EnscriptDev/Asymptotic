mod atlas;
mod jobs;
mod scope;
mod theme;
use asymptotic::world::World;
use eframe::egui::*;
use std::{path::PathBuf, sync::mpsc::Receiver};
use theme::*;

struct App {
    atlas: Option<atlas::Atlas>,
    scope: scope::Scope,
    live: bool,
    opening: Option<Receiver<anyhow::Result<World>>>,
    error: Option<String>,
}

impl App {
    fn new(ctx: &Context) -> Self {
        style(ctx);
        let mut app = Self {
            atlas: None,
            scope: scope::Scope::new(),
            live: false,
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
        self.scope.poll(ctx, self.live);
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
                    self.live = false;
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
                    if ui.selectable_label(!self.live, "Map").clicked() {
                        self.live = false;
                    }
                    if ui.selectable_label(self.live, "Live").clicked() {
                        self.live = true;
                    }
                    if self.scope.connected() {
                        let (r, _) = ui.allocate_exact_size(Vec2::splat(6.), Sense::hover());
                        ui.painter().rect_filled(r, 0, MINT);
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if self.opening.is_some() {
                            ui.spinner();
                        } else if (self.atlas.is_some() || self.live)
                            && ui.button("Open save").clicked()
                        {
                            self.pick(ctx);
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
        if self.live {
            self.scope.show(ctx);
        } else if let Some(atlas) = &mut self.atlas {
            atlas.show(ctx);
        } else {
            CentralPanel::default()
                .frame(Frame::new().fill(BG))
                .show(ctx, |ui| {
                    let r = ui.max_rect();
                    dots(ui.painter(), r);
                    island(ui, r.center() - vec2(0., 65.));
                    ui.add_space(r.height() * 0.5 + 65.);
                    ui.vertical_centered(|ui| {
                        if self.opening.is_some() {
                            ui.heading("Indexing terrain…");
                        } else {
                            if primary(ui, "  Open save  ").clicked() {
                                self.pick(ctx);
                            }
                            ui.add_space(2.);
                            caption(ui, "or drop a world folder");
                        }
                    });
                });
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
