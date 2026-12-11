use anyhow::{Context as _, Result, bail, ensure};
use std::{fs, path::Path, process::Command};

const JAVA_INSTALLER: &str = include_str!("../../../../script/install-java-mac");
const LIBRARY_INSTALLER: &str =
    include_str!("../../../../vendor/potpourri/script/install-kotlin-mac");
const LIBRARY_CATALOG: &str =
    include_str!("../../../../vendor/potpourri/src/bridge/runtime.tsv");

pub(super) struct Requirements {
    java: bool,
    libraries: bool,
}

impl Requirements {
    pub(super) fn check(services: bool) -> Result<Self> {
        let minimum = if services { 25 } else { 17 };
        Ok(Self {
            java: !potpourri::bridge::windows::window_java_available(minimum),
            libraries: services && !libraries_installed()?,
        })
    }

    pub(super) fn missing(&self) -> Option<&'static str> {
        match (self.java, self.libraries) {
            (true, true) => Some("Java 25 and the Services libraries"),
            (true, false) => Some("Java 25"),
            (false, true) => Some("the Services libraries"),
            (false, false) => None,
        }
    }

    pub(super) fn install(self, services: bool) -> Result<()> {
        let home = std::env::var_os("HOME").context("Could not locate your home folder")?;
        let runtime_dir = Path::new(&home).join("Library/Application Support/Jzedi/runtimes");
        fs::create_dir_all(&runtime_dir)?;
        let lock = fs::OpenOptions::new()
            .create(true)
            .truncate(false)
            .write(true)
            .open(runtime_dir.join(".setup.lock"))?;
        lock.lock()?;

        // Another window or Jzedi instance may have finished setup while we waited.
        let requirements = Self::check(services)?;
        if self.java && requirements.java {
            let stage = tempfile::tempdir()?;
            let installer = stage.path().join("install-java-mac");
            fs::write(&installer, JAVA_INSTALLER)?;
            run_installer(&installer, "Java 25")?;
        }
        if self.libraries && requirements.libraries {
            let stage = setup_library_installer()?;
            let installer = stage.path().join("script/install-kotlin-mac");
            run_installer(&installer, "Services libraries")?;
        }
        ensure!(Self::check(services)?.missing().is_none(), "The tool window setup is incomplete. Reopen Services to try again.");
        Ok(())
    }
}

fn setup_library_installer() -> Result<tempfile::TempDir> {
    let stage = tempfile::tempdir()?;
    fs::create_dir(stage.path().join("script"))?;
    fs::create_dir_all(stage.path().join("src/bridge"))?;
    fs::write(stage.path().join("script/install-kotlin-mac"), LIBRARY_INSTALLER)?;
    fs::write(stage.path().join("src/bridge/runtime.tsv"), LIBRARY_CATALOG)?;
    Ok(stage)
}

fn libraries_installed() -> Result<bool> {
    let stage = setup_library_installer()?;
    let output = Command::new("/bin/bash")
        .arg(stage.path().join("script/install-kotlin-mac"))
        .arg("--check")
        .env_remove("BASH_ENV")
        .env("PATH", "/usr/bin:/bin:/usr/sbin:/sbin")
        .output()
        .context("Check installed Services libraries")?;
    match output.status.code() {
        Some(0) => Ok(true),
        Some(3) => Ok(false),
        _ => bail!("Could not check installed Services libraries"),
    }
}

fn run_installer(installer: &Path, component: &str) -> Result<()> {
    let output = Command::new("/bin/bash")
        .arg(installer)
        .env_remove("BASH_ENV")
        .env("PATH", "/usr/bin:/bin:/usr/sbin:/sbin")
        .output()
        .with_context(|| format!("Start the {component} installer"))?;
    if !output.status.success() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        let stdout = String::from_utf8_lossy(&output.stdout);
        let detail = stderr.trim().lines().last().or_else(|| stdout.trim().lines().last());
        bail!("Could not install {component}. {}", detail.unwrap_or("Try opening the window again."));
    }
    Ok(())
}
