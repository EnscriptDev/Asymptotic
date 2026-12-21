//! An instance owns options, mods, saves and logs. Only the runtime cache is shared.
use anyhow::{Context, Result, ensure};
use serde::{Deserialize, Serialize};
use std::{
    env, fs,
    io::Write,
    path::{Path, PathBuf},
};

pub const DEFAULT: &str = "1.21.1";

pub fn targets() -> Vec<String> {
    let matrix: serde_json::Value =
        serde_json::from_str(include_str!("../bridge/targets.json")).unwrap();
    let mut versions: Vec<_> = matrix.as_object().unwrap().keys().cloned().collect();
    versions.sort_by_cached_key(|s| {
        std::cmp::Reverse(
            s.split('.')
                .map(|part| part.parse::<u16>().unwrap())
                .collect::<Vec<_>>(),
        )
    });
    versions
}
pub fn root() -> Result<PathBuf> {
    if let Some(dir) = env::var_os("ASYMPTOTIC_HOME") {
        return Ok(PathBuf::from(dir));
    }
    let data = if cfg!(windows) {
        PathBuf::from(env::var_os("APPDATA").context("Missing application data directory")?)
    } else {
        let home = PathBuf::from(env::var_os("HOME").context("Missing home directory")?);
        if cfg!(target_os = "macos") {
            home.join("Library/Application Support")
        } else {
            env::var_os("XDG_DATA_HOME")
                .map(PathBuf::from)
                .unwrap_or_else(|| home.join(".local/share"))
        }
    };
    Ok(data.join("Asymptotic"))
}

pub fn private_dir(path: &Path) -> Result<()> {
    let mut dir = fs::DirBuilder::new();
    dir.recursive(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::DirBuilderExt;
        dir.mode(0o700);
    }
    dir.create(path)?;
    Ok(())
}

pub fn store(path: &Path, bytes: &[u8]) -> Result<()> {
    let mut tmp = tempfile::NamedTempFile::new_in(path.parent().context("Missing parent")?)?;
    tmp.write_all(bytes)?;
    tmp.as_file().sync_all()?;
    tmp.persist(path)?;
    Ok(())
}

#[derive(Clone, Serialize, Deserialize, Debug, PartialEq)]
pub struct Profile {
    pub name: String,
    pub game: String,
    pub memory: u32,
    pub server: String,
}

impl Profile {
    pub fn new(game: &str) -> Self {
        Self {
            name: game.to_owned(),
            game: game.to_owned(),
            memory: 4,
            server: String::new(),
        }
    }

    pub fn validate(&self) -> Result<()> {
        ensure!(targets().contains(&self.game), "Unsupported game version");
        ensure!((1..=32).contains(&self.memory), "Choose 1 to 32 GiB");
        ensure!(
            !self.name.trim().is_empty()
                && self.name.chars().count() <= 48
                && !self.name.contains(char::is_control),
            "Use a name up to 48 characters"
        );
        if !self.server.is_empty() {
            server(&self.server)?;
        }
        Ok(())
    }
}

pub fn server(input: &str) -> Result<(&str, u16)> {
    let (host, port) = input
        .trim()
        .split_once(':')
        .unwrap_or((input.trim(), "25565"));
    ensure!(
        !host.is_empty()
            && host.len() <= 253
            && host.split('.').all(|part| !part.is_empty()
                && part.len() <= 63
                && !part.starts_with('-')
                && !part.ends_with('-')
                && part.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-')),
        "Enter a server name or IPv4 address"
    );
    let port = port.parse::<u16>().context("Invalid server port")?;
    ensure!(port != 0, "Invalid server port");
    Ok((host, port))
}

#[derive(Clone, Debug)]
pub struct Instance {
    pub path: PathBuf,
    pub profile: Profile,
}

impl Instance {
    pub fn create(root: &Path, profile: Profile) -> Result<Self> {
        profile.validate()?;
        let dir = root.join("instances");
        private_dir(&dir)?;
        let path = tempfile::Builder::new().prefix("mc-").tempdir_in(dir)?;
        fs::create_dir(path.path().join("mods"))?;
        store(
            &path.path().join("profile.json"),
            &serde_json::to_vec_pretty(&profile)?,
        )?;
        Ok(Self {
            path: path.keep(),
            profile,
        })
    }

    pub fn save(&self) -> Result<()> {
        self.profile.validate()?;
        store(
            &self.path.join("profile.json"),
            &serde_json::to_vec_pretty(&self.profile)?,
        )
    }

    pub fn prepare(&self, bundle: &Path) -> Result<()> {
        self.profile.validate()?;
        let mods = self.path.join("mods");
        ensure!(!mods.is_symlink(), "Mods folder must be local");
        fs::create_dir_all(&mods)?;
        let source = bundle
            .join("bridges")
            .join(format!("{}.jar", self.profile.game));
        let data = fs::read(source).context("Missing Fabric jar. Use a packaged release.")?;
        let path = mods.join("asymptotic.jar");
        if fs::read(&path).ok().as_ref() != Some(&data) {
            store(&path, &data)?;
        }
        Ok(())
    }

    pub fn mods(&self) -> Result<Vec<PathBuf>> {
        let mut files = vec![];
        for f in fs::read_dir(self.path.join("mods"))? {
            let f = f?;
            if !f.file_type()?.is_file() {
                continue;
            }
            let name = f.file_name();
            let s = name.to_string_lossy();
            if s != "asymptotic.jar" && (s.ends_with(".jar") || s.ends_with(".jar.disabled")) {
                files.push(f.path());
            }
        }
        files.sort();
        Ok(files)
    }
}

pub fn toggle(path: &Path) -> Result<()> {
    let target = if path.extension().is_some_and(|ext| ext == "disabled") {
        path.with_extension("")
    } else {
        path.with_extension("jar.disabled")
    };
    ensure!(
        !target.try_exists()?,
        "Both enabled and disabled copies exist"
    );
    fs::rename(path, target)?;
    Ok(())
}

pub fn list(root: &Path) -> Result<Vec<Instance>> {
    let mut result = vec![];
    let dir = root.join("instances");
    if !dir.try_exists()? {
        return Ok(result);
    }
    for entry in fs::read_dir(dir)? {
        let entry = entry?;
        if !entry.file_type()?.is_dir() {
            continue;
        }
        let path = entry.path();
        let file = path.join("profile.json");
        if !file.is_file() {
            continue;
        }
        let profile: Profile =
            serde_json::from_slice(&fs::read(file)?).context("Unreadable instance settings")?;
        profile.validate()?;
        result.push(Instance { path, profile });
    }
    result.sort_by_key(|i| i.profile.name.to_lowercase());
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn isolated_profiles_and_reversible_mod_switch() {
        let root = tempfile::tempdir().unwrap();
        let root = root.path();
        let mut profile = Profile::new("1.16.5");
        profile.name = "../../shared".into();
        let first = Instance::create(root, profile.clone()).unwrap();
        let second = Instance::create(root, profile).unwrap();
        assert_ne!(first.path, second.path);
        assert_eq!(first.path.parent().unwrap(), root.join("instances"));
        assert_eq!(list(root).unwrap().len(), 2);
        let path = first.path.join("mods/rail.jar");
        fs::write(&path, b"mod").unwrap();
        toggle(&path).unwrap();
        let disabled = first.mods().unwrap().pop().unwrap();
        assert!(disabled.ends_with("rail.jar.disabled"));
        fs::write(&path, b"other").unwrap();
        assert!(toggle(&disabled).is_err());
        assert_eq!(fs::read(&path).unwrap(), b"other");
        assert!(second.mods().unwrap().is_empty());
    }
    #[test]
    fn addresses_and_versions() {
        assert_eq!(
            server("play.example.org:12345").unwrap(),
            ("play.example.org", 12345)
        );
        for invalid in ["-x", "a:0", "localhost:65536", "https://example.org"] {
            assert!(server(invalid).is_err());
        }
        for v in targets() {
            Profile::new(&v).validate().unwrap();
        }
        assert!(Profile::new("../unknown").validate().is_err());
    }
}
