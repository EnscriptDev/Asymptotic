//! Inspect directory entries only. Index the selected save on a separate worker.
use asymptotic::instances;
use std::{
    env, fs,
    path::{Path, PathBuf},
    time::SystemTime,
};

pub struct Save {
    pub name: String,
    pub owner: String,
    pub path: PathBuf,
    modified: SystemTime,
}

pub fn discover() -> Vec<Save> {
    let mut saves = vec![];
    let Ok(root) = instances::root() else {
        return saves;
    };
    for instance in instances::list(&root).unwrap_or_default() {
        add(&mut saves, &instance.path, &instance.profile.name);
    }
    let base = root.parent().unwrap_or(&root);
    if cfg!(target_os = "macos") {
        add(&mut saves, &base.join("minecraft"), "Minecraft");
    } else if cfg!(windows) {
        add(&mut saves, &base.join(".minecraft"), "Minecraft");
    } else if let Some(home) = env::var_os("HOME") {
        add(
            &mut saves,
            &PathBuf::from(home).join(".minecraft"),
            "Minecraft",
        );
    }
    for folder in ["PrismLauncher", "MultiMC"] {
        for i in dirs(&base.join(folder).join("instances")) {
            let name = i.file_name().unwrap().to_string_lossy();
            for dir in [".minecraft", "minecraft"] {
                add(&mut saves, &i.join(dir), &name);
            }
        }
    }
    saves.sort_by_key(|s| std::cmp::Reverse(s.modified));
    saves
}
fn dirs(path: &Path) -> impl Iterator<Item = PathBuf> {
    fs::read_dir(path)
        .into_iter()
        .flatten()
        .flatten()
        .map(|f| f.path())
        .filter(|p| p.is_dir())
}
fn add(out: &mut Vec<Save>, base: &Path, owner: &str) {
    for path in dirs(&base.join("saves")) {
        if !path.join("region").is_dir()
            && !path.join("dimensions/minecraft/overworld/region").is_dir()
        {
            continue;
        }
        let modified = fs::metadata(path.join("level.dat"))
            .and_then(|m| m.modified())
            .unwrap_or(SystemTime::UNIX_EPOCH);
        out.push(Save {
            name: path.file_name().unwrap().to_string_lossy().into_owned(),
            owner: owner.to_owned(),
            path,
            modified,
        });
    }
}

pub fn dimensions(region: &Path) -> Vec<(&'static str, PathBuf)> {
    for (pattern, layout) in [
        (
            "dimensions/minecraft/overworld/region",
            ["overworld", "the_nether", "the_end"],
        ),
        (
            "dimensions/minecraft/the_nether/region",
            ["overworld", "the_nether", "the_end"],
        ),
        (
            "dimensions/minecraft/the_end/region",
            ["overworld", "the_nether", "the_end"],
        ),
        ("DIM-1/region", ["", "DIM-1", "DIM1"]),
        ("DIM1/region", ["", "DIM-1", "DIM1"]),
        ("region", ["", "DIM-1", "DIM1"]),
    ] {
        if !region.ends_with(pattern) {
            continue;
        }
        let root = if pattern.starts_with("dimensions/") {
            region.ancestors().nth(2)
        } else {
            region.ancestors().nth(pattern.split('/').count())
        };
        if let Some(root) = root {
            return ["World", "Nether", "End"]
                .into_iter()
                .zip(layout)
                .map(|(name, dir)| (name, root.join(dir).join("region")))
                .filter(|(_, p)| p.is_dir())
                .collect();
        }
    }
    vec![]
}

#[test]
fn switch_dimensions_without_reinterpreting_nested_saves() {
    for (world, nether) in [
        ("region", "DIM-1/region"),
        (
            "dimensions/minecraft/overworld/region",
            "dimensions/minecraft/the_nether/region",
        ),
    ] {
        let tmp = tempfile::tempdir().unwrap();
        let game = tmp.path().join("saves/Lab");
        for sub in [world, nether] {
            fs::create_dir_all(game.join(sub)).unwrap();
        }
        let mut found = vec![];
        add(&mut found, tmp.path(), "test");
        assert_eq!(found.len(), 1);
        assert_eq!(dimensions(&game.join(world))[1].1, game.join(nether));
        assert_eq!(dimensions(&game.join(nether))[0].1, game.join(world));
    }
}
