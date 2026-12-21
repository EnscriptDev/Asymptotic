use crate::theme::*;
use anyhow::{Context as _, Result, ensure};
use asymptotic::{
    engine::{self, Account, Event, Job, Operation, Status},
    instances::{self, DEFAULT, Instance, Profile},
};
use eframe::egui::*;
use std::{
    fs,
    path::{Path, PathBuf},
    time::Duration,
};

#[derive(PartialEq)]
enum View {
    Home,
    New,
    Edit,
    Mods,
    Accounts,
}
pub struct Play {
    root: PathBuf,
    list: Vec<Instance>,
    index: usize,
    view: View,
    draft: Profile,
    mods: Vec<PathBuf>,
    users: Vec<Account>,
    selected: Option<String>,
    job: Option<Job>,
    status: Status,
    login: bool,
    install: bool,
    cancelling: bool,
    message: String,
}
impl Play {
    pub fn new() -> Result<Self> {
        let root = instances::root()?;
        instances::private_dir(&root)?;
        let mut list = instances::list(&root)?;
        if list.is_empty() {
            list.push(Instance::create(&root, Profile::new(DEFAULT))?);
        }
        let last = fs::read_to_string(root.join("last")).unwrap_or_default();
        let index = list
            .iter()
            .position(|i| i.path.ends_with(&last) && !last.is_empty())
            .unwrap_or(0);
        let selected = fs::read_to_string(root.join("player")).ok();
        let mut play = Self {
            root,
            list,
            index,
            view: View::Home,
            draft: Profile::new(DEFAULT),
            mods: vec![],
            users: vec![],
            selected,
            job: None,
            status: Status::Checking,
            login: false,
            install: false,
            cancelling: false,
            message: String::new(),
        };
        if play.root.join("accounts.json").is_file() {
            play.begin(Operation::Accounts);
        }
        Ok(play)
    }
    fn select(&mut self, index: usize) -> Result<()> {
        self.index = index;
        self.view = View::Home;
        self.message.clear();
        let id = self.list[index].path.file_name().unwrap().to_string_lossy();
        instances::store(&self.root.join("last"), id.as_bytes())
    }
    fn begin(&mut self, op: Operation) {
        self.login = matches!(op, Operation::Login);
        self.install = matches!(
            op,
            Operation::Start {
                install_only: true,
                ..
            }
        );
        self.status = Status::Checking;
        self.message.clear();
        self.cancelling = false;
        self.job = Some(engine::start(self.root.clone(), op));
        self.view = View::Home;
    }
    pub fn poll(&mut self, ctx: &Context) {
        let Some(job) = &self.job else {
            return;
        };
        ctx.request_repaint_after(Duration::from_millis(75));
        while let Ok(event) = job.events.try_recv() {
            match event {
                Event::Progress(status) => self.status = status,
                Event::Finished(result) => {
                    self.job = None;
                    match result {
                        Err(e) => self.message = format!("{e:#}"),
                        Ok(accounts) => {
                            if self.install && !self.cancelling {
                                self.message = "Installed".into();
                            }
                            let fresh = accounts
                                .iter()
                                .find(|u| !self.users.iter().any(|old| old.uuid == u.uuid));
                            if self.login
                                && let Some(u) = fresh
                            {
                                self.selected = Some(u.uuid.clone());
                            }
                            if !accounts
                                .iter()
                                .any(|a| Some(&a.uuid) == self.selected.as_ref())
                            {
                                self.selected = accounts.first().map(|u| u.uuid.clone());
                            }
                            self.users = accounts;
                            if let Some(id) = &self.selected
                                && let Err(e) =
                                    instances::store(&self.root.join("player"), id.as_bytes())
                            {
                                self.message = e.to_string();
                            }
                        }
                    }
                    self.login = false;
                    self.install = false;
                    return;
                }
            }
        }
    }
    fn account(&self) -> Option<&Account> {
        self.users
            .iter()
            .find(|u| self.selected.as_ref() == Some(&u.uuid))
    }
    pub fn account_button(&mut self, ui: &mut Ui) {
        if self.users.is_empty() {
            return;
        }
        let busy = self.job.is_some();
        let title = self.account().map_or("Sign in", |u| u.name.as_str());
        if ui.add_enabled(!busy, Button::new(title)).clicked() {
            self.view = View::Accounts;
            self.message.clear();
        }
    }
    pub fn show(&mut self, ctx: &Context) {
        let busy = self.job.is_some();
        SidePanel::left("instances")
            .exact_width(220.)
            .resizable(false)
            .frame(Frame::new().fill(PANEL).inner_margin(16))
            .show(ctx, |ui| {
                ui.add_space(5.);
                caption(ui, "INSTANCES");
                ui.add_enabled_ui(!busy, |ui| {
                    ScrollArea::vertical()
                        .max_height(ui.available_height() - 65.)
                        .show(ui, |ui| {
                            for i in 0..self.list.len() {
                                let item = &self.list[i].profile;
                                let (row, response) = ui.allocate_exact_size(
                                    vec2(ui.available_width(), 36.),
                                    Sense::click(),
                                );
                                let selected = self.index == i && self.view != View::New;
                                let paint = ui.painter_at(row);
                                if selected || response.hovered() {
                                    paint.rect_filled(
                                        row,
                                        2,
                                        if selected {
                                            ui.visuals().selection.bg_fill
                                        } else {
                                            LINE
                                        },
                                    );
                                }
                                let a = row.left_center() + vec2(19., -8.);
                                let l = a + vec2(-8., 4.);
                                let r = a + vec2(8., 4.);
                                let f = a + vec2(0., 8.);
                                let h = vec2(0., 8.);
                                let tint = match item.game.as_str() {
                                    "1.16.5" => GOLD,
                                    "1.18.2" | "1.19.2" => Color32::from_rgb(137, 186, 217),
                                    "1.20.1" | "1.21.1" => MINT,
                                    _ => Color32::from_rgb(185, 205, 138),
                                };
                                for (pts, shade) in [
                                    ([a, r, f, l], 1.),
                                    ([l, f, f + h, l + h], 0.75),
                                    ([f, r, r + h, f + h], 0.5),
                                ] {
                                    paint.add(Shape::convex_polygon(
                                        pts.to_vec(),
                                        tint.gamma_multiply(shade),
                                        Stroke::NONE,
                                    ));
                                }
                                paint.text(
                                    row.left_center() + vec2(39., 0.),
                                    Align2::LEFT_CENTER,
                                    &item.name,
                                    FontId::proportional(15.),
                                    INK,
                                );
                                if response.on_hover_text(&item.name).clicked()
                                    && let Err(e) = self.select(i)
                                {
                                    self.message = e.to_string();
                                }
                            }
                        });
                    if ui
                        .add_sized([ui.available_width(), 32.], Button::new("+   New instance"))
                        .clicked()
                    {
                        let version = instances::targets()
                            .into_iter()
                            .find(|v| !self.list.iter().any(|i| i.profile.game == *v))
                            .unwrap_or_else(|| DEFAULT.to_string());
                        self.draft = Profile::new(&version);
                        self.view = View::New;
                        self.message.clear();
                    }
                });
            });
        CentralPanel::default()
            .frame(Frame::new().fill(BG).inner_margin(20))
            .show(ctx, |ui| {
                if self.view == View::Home {
                    dots(ui.painter(), ui.max_rect());
                }
                let r = match self.view {
                    View::Home => self.home(ui),
                    _ => self.details(ui),
                };
                if let Err(e) = r {
                    self.message = format!("{e:#}");
                }
                if !self.message.is_empty() {
                    ui.vertical_centered(|ui| {
                        ui.colored_label(GOLD, &self.message);
                    });
                }
            });
    }

    fn home(&mut self, ui: &mut Ui) -> Result<()> {
        let space = ui.available_rect_before_wrap();
        let center = space.center();
        let i = self.list[self.index].clone();
        let p = &i.profile;
        let compact = space.height() < 480.;
        if !compact {
            island(ui, center - vec2(0., 117.));
        }
        ui.add_space(if compact {
            (space.height() * 0.5 - 130.).max(0.)
        } else {
            space.height() * 0.5 + 6.
        });
        ui.vertical_centered(|ui| -> Result<()> {
            let title = if p.name == p.game {
                format!("Minecraft {}", p.game)
            } else {
                p.name.clone()
            };
            ui.add(Label::new(RichText::new(title).size(30.).strong()).truncate());
            let detail = if self.account().is_some() && !p.server.is_empty() {
                format!("   /   {}", p.server)
            } else {
                String::new()
            };
            caption(
                ui,
                &format!(
                    "{}   /   {} GiB{detail}",
                    if p.name == p.game {
                        "Fabric".to_owned()
                    } else {
                        format!("Fabric {}", p.game)
                    },
                    p.memory
                ),
            );
            ui.add_space(7.);
            if let Some(job) = &self.job {
                match &self.status {
                    Status::Code(url, code) => {
                        ui.monospace(RichText::new(code).size(24.).color(MINT));
                        if primary(ui, "Copy code and sign in").clicked() {
                            ui.ctx().copy_text(code.clone());
                            ui.ctx().open_url(OpenUrl::new_tab(url));
                        }
                    }
                    Status::Running => {
                        ui.colored_label(MINT, "Running    /    F8 for tools");
                    }
                    Status::Downloading(done, total) if *total > 0 => {
                        let ratio = (*done as f32 / *total as f32).clamp(0., 1.);
                        ui.add(
                            ProgressBar::new(ratio)
                                .desired_width(260.)
                                .fill(MINT)
                                .text(format!("{} / {} MB", done / 1_000_000, total / 1_000_000)),
                        );
                    }
                    _ => {
                        ui.label(if self.login {
                            "Connecting to Microsoft…"
                        } else if self.status == Status::Starting {
                            "Starting Minecraft…"
                        } else if self.status == Status::Java {
                            "Preparing Java…"
                        } else {
                            "Preparing game files…"
                        });
                    }
                }
                if !matches!(self.status, Status::Running | Status::Starting)
                    && ui
                        .add_enabled(
                            !self.cancelling,
                            Button::new(if self.cancelling {
                                "Stopping…"
                            } else {
                                "Cancel"
                            }),
                        )
                        .clicked()
                {
                    job.cancel();
                    self.cancelling = true;
                }
                return Ok(());
            }
            if let Some(id) = self.account().map(|a| a.uuid.clone()) {
                if primary(
                    ui,
                    if p.server.is_empty() {
                        "Play"
                    } else {
                        "Join server"
                    },
                )
                .clicked()
                {
                    self.begin(Operation::Start {
                        instance: i.clone(),
                        user: Some(id),
                        install_only: false,
                    });
                }
            } else {
                if primary(ui, "Sign in with Microsoft").clicked() {
                    self.begin(Operation::Login);
                }
                if ui.add(Button::new("Play demo").frame(false)).clicked() {
                    self.begin(Operation::Start {
                        instance: i.clone(),
                        user: None,
                        install_only: false,
                    });
                }
            }
            ui.add_space(2.);
            ui.allocate_ui_with_layout(
                vec2(222., 32.),
                Layout::left_to_right(Align::Center),
                |ui| -> Result<()> {
                    if ui.button("Settings").clicked() {
                        self.view = View::Edit;
                        self.draft = p.clone();
                        self.message.clear();
                    }
                    if ui.button("Mods").clicked() {
                        self.mods = i.mods()?;
                        self.view = View::Mods;
                        self.message.clear();
                    }
                    if ui.button("Folder").clicked() {
                        open_folder(&i.path)?;
                    }
                    Ok(())
                },
            )
            .inner
        })
        .inner
    }

    fn details(&mut self, ui: &mut Ui) -> Result<()> {
        let instance = self.list[self.index].clone();
        let new = self.view == View::New;
        let title = match self.view {
            View::New => "New instance",
            View::Edit => "Settings",
            View::Mods => "Mods",
            _ => "Accounts",
        };
        ui.horizontal(|ui| {
            if ui.button("Back").clicked() {
                self.view = View::Home;
                self.message.clear();
            }
            ui.heading(title);
        });
        ui.add_space(14.);
        ScrollArea::vertical()
            .max_height(ui.available_height() - 40.)
            .show(ui, |ui| -> Result<()> {
                match self.view {
                    View::New | View::Edit => {
                        if new {
                            caption(ui, "JAVA EDITION");
                            ui.horizontal_wrapped(|ui| {
                                for version in instances::targets() {
                                    if ui
                                        .selectable_label(self.draft.game == version, &version)
                                        .clicked()
                                    {
                                        if self.draft.name == self.draft.game {
                                            self.draft.name = version.clone();
                                        }
                                        self.draft.game = version;
                                    }
                                }
                            });
                            ui.add_space(6.);
                        }
                        ui.label("Instance name");
                        ui.add(
                            TextEdit::singleline(&mut self.draft.name)
                                .desired_width(320.)
                                .char_limit(48),
                        );
                        ui.horizontal(|ui| {
                            ui.label("Memory");
                            ui.add(
                                DragValue::new(&mut self.draft.memory)
                                    .range(1..=32)
                                    .suffix(" GiB"),
                            );
                        });
                        ui.label("Quick join");
                        ui.add(
                            TextEdit::singleline(&mut self.draft.server)
                                .desired_width(320.)
                                .hint_text("Server address (optional)"),
                        );
                        ui.add_space(8.);
                        if primary(ui, if new { "Create instance" } else { "Save" }).clicked() {
                            self.draft.name = self.draft.name.trim().to_owned();
                            self.draft.server = self.draft.server.trim().to_owned();
                            ensure!(
                                !self
                                    .list
                                    .iter()
                                    .enumerate()
                                    .any(|(idx, i)| (new || idx != self.index)
                                        && i.profile.name.eq_ignore_ascii_case(&self.draft.name)),
                                "This name is already in use"
                            );
                            if new {
                                self.list
                                    .push(Instance::create(&self.root, self.draft.clone())?);
                                self.select(self.list.len() - 1)?;
                            } else {
                                let updated = Instance {
                                    profile: self.draft.clone(),
                                    path: instance.path,
                                };
                                updated.save()?;
                                self.list[self.index] = updated;
                                self.select(self.index)?;
                            }
                        } else if !new && ui.button("Check and install files").clicked() {
                            self.begin(Operation::Start {
                                instance,
                                user: None,
                                install_only: true,
                            });
                        }
                    }
                    View::Mods => {
                        let dir = instance.path.join("mods");
                        ui.horizontal(|ui| -> Result<()> {
                            if primary(ui, "Add mod").clicked()
                                && let Some(path) = rfd::FileDialog::new()
                                    .add_filter("Java archive", &["jar"])
                                    .pick_file()
                            {
                                let file = path.file_name().context("Choose a mod jar")?;
                                ensure!(
                                    path.extension().is_some_and(|e| e == "jar")
                                        && file != "asymptotic.jar",
                                    "Choose a different mod jar"
                                );
                                let dest = dir.join(file);
                                let mut tmp = tempfile::NamedTempFile::new_in(&dir)?;
                                std::io::copy(&mut fs::File::open(path)?, &mut tmp)?;
                                tmp.persist_noclobber(dest)
                                    .context("Mod already exists or cannot be copied")?;
                                self.mods = instance.mods()?;
                            }
                            if ui.button("Open folder").clicked() {
                                open_folder(&dir)?;
                            }
                            if ui.button("Refresh").clicked() {
                                self.mods = instance.mods()?;
                            }
                            Ok(())
                        })
                        .inner?;
                        ui.label(format!(
                            "Asymptotic    /    Fabric {}",
                            instance.profile.game
                        ));
                        for file in &self.mods {
                            let name = file.file_name().unwrap().to_string_lossy();
                            let mut enabled = name.ends_with(".jar");
                            if ui
                                .checkbox(
                                    &mut enabled,
                                    name.trim_end_matches(".disabled").trim_end_matches(".jar"),
                                )
                                .changed()
                            {
                                instances::toggle(file)?;
                                self.mods = instance.mods()?;
                                break;
                            }
                        }
                    }
                    View::Accounts => {
                        for user in self.users.clone() {
                            ui.horizontal(|ui| -> Result<()> {
                                if ui
                                    .selectable_label(
                                        self.selected.as_ref() == Some(&user.uuid),
                                        &user.name,
                                    )
                                    .clicked()
                                {
                                    instances::store(
                                        &self.root.join("player"),
                                        user.uuid.as_bytes(),
                                    )?;
                                    self.selected = Some(user.uuid.clone());
                                    self.view = View::Home;
                                }
                                if ui.button("Sign out").clicked() {
                                    self.begin(Operation::Forget(user.uuid));
                                }
                                Ok(())
                            })
                            .inner?;
                        }
                        if primary(ui, "Add account").clicked() {
                            self.begin(Operation::Login);
                        }
                    }
                    _ => {}
                }
                Ok(())
            })
            .inner
    }
}

fn open_folder(path: &Path) -> Result<()> {
    let app = if cfg!(windows) {
        "explorer.exe"
    } else if cfg!(target_os = "macos") {
        "/usr/bin/open"
    } else {
        "xdg-open"
    };
    let mut process = std::process::Command::new(app).arg(path).spawn()?;
    std::thread::spawn(move || {
        let _ = process.wait();
    });
    Ok(())
}
