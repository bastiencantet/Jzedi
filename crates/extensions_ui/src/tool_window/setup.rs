use anyhow::{Context as _, Result, bail, ensure};
use std::{fs, path::Path, process::Command};

const JAVA_INSTALLER: &str = include_str!("../../../../script/install-java-mac");
const LIBRARY_INSTALLER: &str =
    include_str!("../../../../vendor/potpourri/script/install-kotlin-mac");
const DESKTOP_LIBRARIES: &str = "--desktop";
const CLOUD_LIBRARIES: &str = "--platform-clouds";
const LIBRARY_CATALOG: &str =
    include_str!("../../../../vendor/potpourri/src/bridge/runtime.tsv");

pub(super) struct Requirements {
    java: bool,
    libraries: bool,
    services: bool,
}

impl Requirements {
    pub(super) fn check(services: bool) -> Result<Self> {
        let minimum = if services { 25 } else { 17 };
        Ok(Self {
            java: !potpourri::bridge::windows::window_java_available(minimum),
            libraries: !libraries_installed(Self::library_group(services))?,
            services,
        })
    }

    fn library_group(services: bool) -> Option<&'static str> {
        (!services).then_some(DESKTOP_LIBRARIES)
    }

    pub(super) fn can_skip_libraries(&self) -> bool {
        !self.java && self.libraries && !self.services
    }

    pub(super) fn missing(&self) -> Option<&'static str> {
        match (self.java, self.libraries, self.services) {
            (true, true, true) => Some("Java 25 and the Services libraries"),
            (true, true, false) => Some("Java 25 and the desktop plugin libraries"),
            (true, false, _) => Some("Java 25"),
            (false, true, true) => Some("the Services libraries"),
            (false, true, false) => Some("the desktop plugin libraries"),
            (false, false, _) => None,
        }
    }

    pub(super) fn install(self) -> Result<()> {
        let services = self.services;
        let home = std::env::var_os("HOME").context("Could not locate your home folder")?;
        let _lock = setup_lock(Path::new(&home))?;

        // Another window or Jzedi instance may have finished setup while we waited.
        let requirements = Self::check(services)?;
        if self.java && requirements.java {
            let stage = tempfile::tempdir()?;
            let installer = stage.path().join("install-java-mac");
            fs::write(&installer, JAVA_INSTALLER)?;
            run_installer(&installer, "Java 25", None)?;
        }
        if self.libraries && requirements.libraries {
            let stage = setup_library_installer()?;
            let installer = stage.path().join("script/install-kotlin-mac");
            let label = if services { "Services libraries" } else { "desktop plugin libraries" };
            run_installer(&installer, label, Self::library_group(services))?;
        }
        ensure!(Self::check(services)?.missing().is_none(), "The tool window setup is incomplete. Reopen the tool window to try again.");
        Ok(())
    }
}

fn setup_lock(home: &Path) -> Result<fs::File> {
    let runtime_dir = home.join("Library/Application Support/Jzedi/runtimes");
    fs::create_dir_all(&runtime_dir)?;
    let lock = fs::OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(runtime_dir.join(".setup.lock"))?;
    lock.lock()?;
    Ok(lock)
}

fn setup_library_installer() -> Result<tempfile::TempDir> {
    let stage = tempfile::tempdir()?;
    fs::create_dir(stage.path().join("script"))?;
    fs::create_dir_all(stage.path().join("src/bridge"))?;
    fs::write(stage.path().join("script/install-kotlin-mac"), LIBRARY_INSTALLER)?;
    fs::write(stage.path().join("src/bridge/runtime.tsv"), LIBRARY_CATALOG)?;
    Ok(stage)
}

pub(super) fn cloud_libraries_installed() -> Result<bool> {
    libraries_installed(Some(CLOUD_LIBRARIES))
}

pub(super) fn install_cloud_libraries() -> Result<()> {
    let home = std::env::var_os("HOME").context("Could not locate your home folder")?;
    let _lock = setup_lock(Path::new(&home))?;
    if !cloud_libraries_installed()? {
        let stage = setup_library_installer()?;
        let installer = stage.path().join("script/install-kotlin-mac");
        run_installer(&installer, "JetBrains cloud libraries", Some(CLOUD_LIBRARIES))?;
    }
    ensure!(cloud_libraries_installed()?, "The JetBrains cloud libraries are incomplete.");
    Ok(())
}

fn libraries_installed(family: Option<&str>) -> Result<bool> {
    let stage = setup_library_installer()?;
    let output = Command::new("/bin/bash")
        .arg(stage.path().join("script/install-kotlin-mac"))
        .arg("--check")
        .args(family)
        .env_remove("BASH_ENV")
        .env("PATH", "/usr/bin:/bin:/usr/sbin:/sbin")
        .output()
        .context("Check installed plugin libraries")?;
    match output.status.code() {
        Some(0) => Ok(true),
        Some(3) => Ok(false),
        _ => bail!("Could not check installed plugin libraries"),
    }
}

fn run_installer(installer: &Path, component: &str, family: Option<&str>) -> Result<()> {
    let output = Command::new("/bin/bash")
        .arg(installer)
        .args(family)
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

#[cfg(test)]
mod tests {
    use super::{DESKTOP_LIBRARIES, Requirements};

    #[test]
    fn desktop_setup_preserves_a_java_only_launch() {
        assert_eq!(Requirements::library_group(false), Some(DESKTOP_LIBRARIES));
        assert_eq!(Requirements::library_group(true), None);
        for services in [true, false] {
            for java in [true, false] {
                for libraries in [true, false] {
                    let requirements = Requirements { services, java, libraries };
                    assert_eq!(requirements.missing().is_some(), java || libraries);
                    assert_eq!(requirements.can_skip_libraries(), !services && !java && libraries);
                    if let Some(message) = requirements.missing() {
                        assert_eq!(message.contains("Services"), services && libraries);
                        assert_eq!(message.contains("desktop"), !services && libraries);
                    }
                }
            }
        }
    }
}
