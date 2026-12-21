//! PortableMC is an independent executable. Only parse allowlisted machine events.
//! In particular, never display, log or persist command lines and auth responses.
use crate::instances::{self, Instance};
use anyhow::{Context, Result, bail, ensure};
use std::{
    fs,
    io::{BufRead, BufReader},
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
        mpsc::{self, Receiver, Sender},
    },
    thread,
    time::Duration,
};

#[derive(Clone, Debug)]
pub struct Account {
    pub name: String,
    pub uuid: String,
}

#[derive(Debug)]
pub enum Operation {
    Accounts,
    Login,
    Forget(String),
    Start {
        instance: Instance,
        user: Option<String>,
        install_only: bool,
    },
}
#[derive(Debug, PartialEq)]
pub enum Status {
    Checking,
    Java,
    Downloading(u64, u64),
    Starting,
    Running,
    Code(String, String),
}
#[derive(Debug)]
pub enum Event {
    Progress(Status),
    Finished(Result<Vec<Account>>),
}

pub struct Job {
    pub events: Receiver<Event>,
    cancel: Arc<AtomicBool>,
}
impl Job {
    pub fn cancel(&self) {
        self.cancel.store(true, Ordering::Release);
    }
}
impl Drop for Job {
    fn drop(&mut self) {
        self.cancel();
    }
}

pub fn start(home: PathBuf, op: Operation) -> Job {
    let (tx, events) = mpsc::channel();
    let cancel = Arc::new(AtomicBool::new(false));
    let flag = cancel.clone();
    thread::spawn(move || {
        let result = run(&home, op, &tx, &flag);
        let _ = tx.send(Event::Finished(result));
    });
    Job { events, cancel }
}

fn command(bundle: &Path, home: &Path) -> Command {
    let mut cmd = Command::new(bundle.join(if cfg!(windows) {
        "portablemc.exe"
    } else {
        "portablemc"
    }));
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x08000000);
    }
    cmd.current_dir(home)
        .args(["--output", "machine", "--main-dir"])
        .arg(home)
        .arg("--msa-db-file")
        .arg(home.join("accounts.json"))
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    cmd
}

fn account(row: &str) -> Option<Account> {
    let mut fields = row.trim_end().split('\t');
    if fields.next()? != "row" {
        return None;
    }
    let name = fields.next()?;
    let uuid = fields.next()?;
    if uuid.replace('-', "").len() != 32
        || !uuid.bytes().all(|c| c.is_ascii_hexdigit() || c == b'-')
        || name.len() > 64
    {
        return None;
    }
    Some(Account {
        name: name.into(),
        uuid: uuid.into(),
    })
}

fn accounts(bundle: &Path, home: &Path) -> Result<Vec<Account>> {
    let data = command(bundle, home)
        .args(["auth", "list"])
        .output()
        .context("Launch engine unavailable. Install the complete Asymptotic bundle.")?;
    ensure!(data.status.success(), "Could not read local accounts");
    Ok(String::from_utf8_lossy(&data.stdout)
        .lines()
        .filter_map(account)
        .collect())
}

fn progress(line: &str) -> Option<Status> {
    let mut fields = line.trim_end().split('\t');
    match fields.next()? {
        "load_hierarchy" | "assets_loading" => Some(Status::Checking),
        "load_jvm" => Some(Status::Java),
        "download" => {
            let (done, total) = fields.nth(1)?.split_once('/')?;
            Some(Status::Downloading(done.parse().ok()?, total.parse().ok()?))
        }
        "launching" => Some(Status::Starting),
        "launched" => Some(Status::Running),
        "auth_device_code" => {
            let url = fields.next()?;
            let code = fields.next()?;
            if !matches!(
                url.strip_suffix('/').unwrap_or(url),
                "https://www.microsoft.com/link"
                    | "https://microsoft.com/devicelogin"
                    | "https://www.microsoft.com/devicelogin"
                    | "https://login.microsoftonline.com/common/oauth2/deviceauth"
            ) || !(4..=24).contains(&code.len())
                || !code.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-')
            {
                return None;
            }
            Some(Status::Code(url.into(), code.into()))
        }
        _ => None,
    }
}

fn game_args(
    cmd: &mut Command,
    i: &Instance,
    user: Option<&str>,
    install_only: bool,
) -> Result<()> {
    let p = &i.profile;
    p.validate()?;
    cmd.args(["start", "--mc-dir"])
        .arg(&i.path)
        .arg(format!("--jvm-arg=-Xmx{}G", p.memory));
    if install_only {
        cmd.arg("--dry");
    } else if let Some(id) = user {
        cmd.args(["--auth", "--uuid", id]);
        if !p.server.is_empty() {
            let (host, port) = instances::server(&p.server)?;
            cmd.args([
                "--join-server",
                host,
                "--join-server-port",
                &port.to_string(),
            ]);
        }
    } else {
        cmd.args(["--demo", "--disable-multiplayer"]);
    }
    cmd.arg(format!("fabric:{}:0.20.1", p.game));
    Ok(())
}

fn run(
    home: &Path,
    op: Operation,
    tx: &Sender<Event>,
    cancel: &AtomicBool,
) -> Result<Vec<Account>> {
    let bundle = std::env::current_exe()?
        .parent()
        .context("Invalid bundle")?
        .to_owned();
    instances::private_dir(home)?;
    let home = &fs::canonicalize(home)?;
    if matches!(op, Operation::Accounts) {
        return accounts(&bundle, home);
    }
    let lock = fs::OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(home.join("launcher.lock"))?;
    lock.try_lock()
        .context("Another Asymptotic window is busy")?;
    let mut cmd = command(&bundle, home);
    match &op {
        Operation::Accounts => unreachable!(),
        Operation::Login => {
            cmd.args(["auth", "login", "--no-browser"]);
        }
        Operation::Forget(id) => {
            cmd.args(["auth", "forget", id]);
        }
        Operation::Start {
            instance,
            user,
            install_only,
        } => {
            let resources = if cfg!(target_os = "macos") && bundle.ends_with("Contents/MacOS") {
                bundle.parent().unwrap().join("Resources")
            } else {
                bundle.clone()
            };
            instance.prepare(&resources)?;
            game_args(&mut cmd, instance, user.as_deref(), *install_only)?;
            #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
            if matches!(instance.profile.game.as_str(), "1.16.5" | "1.18.2") {
                let _ = tx.send(Event::Progress(Status::Java));
                let java = legacy_runtime(home, &instance.profile.game)?;
                cmd.arg("--jvm").arg(java).args(["--fix-lwjgl", "3.3.3"]);
            } else {
                cmd.args(["--jvm-policy", "mojang-then-system"]);
            }
            #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
            cmd.args(["--jvm-policy", "mojang-then-system"]);
        }
    }
    if cancel.load(Ordering::Acquire) {
        return accounts(&bundle, home);
    }
    let mut child = cmd.spawn().context("Could not start PortableMC")?;
    let stream = child.stdout.take().unwrap();
    let (line_tx, lines) = mpsc::sync_channel(128);
    thread::spawn(move || {
        for line in BufReader::new(stream).lines().map_while(Result::ok) {
            if line.starts_with("jvm_args") || line.starts_with("log_") {
                continue;
            }
            if line_tx.send(line).is_err() {
                break;
            }
        }
    });
    let mut error = None;
    let mut launched = false;
    let mut cancelled = false;
    let mut last = std::time::Instant::now();
    loop {
        if !launched && !cancelled && cancel.load(Ordering::Acquire) {
            let _ = child.kill();
            cancelled = true;
        }
        match lines.recv_timeout(Duration::from_millis(80)) {
            Ok(line) => {
                let code = line.split('\t').next().unwrap_or_default();
                if code.starts_with("error_") && error.is_none() {
                    error = Some(match code {
                        "error_jvm_not_found" => "No compatible Java runtime was found".to_string(),
                        c if c.contains("auth") || c.contains("msa") => {
                            "Sign-in failed. Try signing in again.".into()
                        }
                        _ => format!(
                            "PortableMC · {}",
                            code.trim_start_matches("error_").replace('_', " ")
                        ),
                    });
                }
                if code == "terminated" && line.trim_end() != "terminated\t0" {
                    error = Some("Minecraft exited unexpectedly. Check the instance log.".into());
                }
                if let Some(status) = progress(&line) {
                    if matches!(status, Status::Downloading(..))
                        && last.elapsed() < Duration::from_millis(100)
                    {
                        continue;
                    }
                    if status == Status::Running {
                        launched = true;
                    }
                    last = std::time::Instant::now();
                    let _ = tx.send(Event::Progress(status));
                }
            }
            Err(mpsc::RecvTimeoutError::Timeout) => continue,
            Err(mpsc::RecvTimeoutError::Disconnected) => break,
        }
    }
    let exit = child.wait()?;
    if !cancelled {
        if let Some(message) = error {
            bail!(message);
        }
        ensure!(exit.success(), "PortableMC exited with {exit}");
    }
    accounts(&bundle, home)
}

// Old Mojang manifests have no native macOS ARM distribution. Fetch only the
// required runtime and verify the pinned distributor digest before extraction.
#[cfg(all(target_os = "macos", target_arch = "aarch64"))]
fn legacy_runtime(home: &Path, game: &str) -> Result<PathBuf> {
    let (name, hash) = if game == "1.16.5" {
        (
            "zulu8.98.0.201-ca-jre8.0.514-macosx_aarch64",
            "1731820c55382fdf2cc49e99b90817b98035e3936f8a785670263820e0ea3fa3",
        )
    } else {
        (
            "zulu17.70.201-ca-jre17.0.21.1-macosx_aarch64",
            "3a5799daa25156dda8b20bea9b9a81da37a11e17b489f8e930fb7664d6e44c36",
        )
    };
    let base = home.join("jvm");
    let java = base.join(name).join("Contents/Home/bin/java");
    if java.is_file() {
        return Ok(java);
    }
    fs::create_dir_all(&base)?;
    let tmp = tempfile::tempdir_in(&base)?;
    let file = tmp.path().join("java.tar.gz");
    let status = Command::new("/usr/bin/curl")
        .args([
            "--fail",
            "--silent",
            "--location",
            "--proto",
            "=https",
            "--max-time",
            "300",
            "--retry",
            "1",
            "--output",
        ])
        .arg(&file)
        .arg(format!("https://cdn.azul.com/zulu/bin/{name}.tar.gz"))
        .status()?;
    ensure!(status.success(), "Could not download Java");
    let sum = Command::new("/usr/bin/shasum")
        .args(["-a", "256"])
        .arg(&file)
        .output()?;
    ensure!(
        sum.status.success()
            && String::from_utf8_lossy(&sum.stdout)
                .split_whitespace()
                .next()
                == Some(hash),
        "Java download failed verification"
    );
    ensure!(
        Command::new("/usr/bin/tar")
            .arg("-xzf")
            .arg(&file)
            .arg("-C")
            .arg(tmp.path())
            .status()?
            .success(),
        "Could not extract Java"
    );
    fs::rename(tmp.path().join(name), base.join(name))?;
    ensure!(java.is_file(), "Java executable missing");
    Ok(java)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_recognized_events_reach_ui() {
        assert_eq!(
            progress("download\t2/6\t34/100\t0.3"),
            Some(Status::Downloading(34, 100))
        );
        assert!(progress("jvm_args\t--accessToken").is_none());
        assert!(progress("auth_device_code\thttps://invalid.example\tABCDEFGH").is_none());
        assert!(matches!(
            progress("auth_device_code\thttps://www.microsoft.com/link\tABCD1234"),
            Some(Status::Code(..))
        ));
        assert!(account("row\tusername\tuuid").is_none());
        assert!(account("row\tSteve\t0123456789abcdef0123456789abcdef").is_some());
    }
    #[test]
    fn launch_separates_demo_from_authenticated_quick_join() {
        let mut p = instances::Profile::new("1.20.1");
        p.server = "example.org:25566".into();
        let i = Instance {
            profile: p,
            path: "instance with spaces".into(),
        };
        let args = |id| {
            let mut c = Command::new("portablemc");
            game_args(&mut c, &i, id, false).unwrap();
            c.get_args()
                .map(|s| s.to_string_lossy().into_owned())
                .collect::<Vec<_>>()
        };
        let demo = args(None);
        assert!(demo.contains(&"--demo".into()) && !demo.contains(&"--join-server".into()));
        let real = args(Some("test-id"));
        assert!(
            real.contains(&"--auth".into())
                && real.contains(&"25566".into())
                && real.contains(&"instance with spaces".into())
        );
        assert!(real.contains(&"fabric:1.20.1:0.20.1".into()));
    }
}
