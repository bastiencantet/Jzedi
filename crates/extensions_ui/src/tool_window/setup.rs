use anyhow::{Context as _, Result, bail, ensure};
use std::{fs, path::Path, process::Command};

const JAVA_INSTALLER: &str = include_str!("../../../../script/install-java-mac");
const LIBRARY_INSTALLER: &str =
    include_str!("../../../../vendor/potpourri/script/install-kotlin-mac");
const DESKTOP_LIBRARIES: &str = "--desktop";
const LIBRARY_CATALOG: &str = include_str!("../../../../vendor/potpourri/src/bridge/runtime.tsv");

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

    pub(super) fn install(self, authorize: &dyn Fn() -> Result<()>) -> Result<()> {
        let services = self.services;
        let home = std::env::var_os("HOME").context("Could not locate your home folder")?;
        let _lock = setup_lock(Path::new(&home))?;

        // Another window or Jzedi instance may have finished setup while we waited.
        let requirements = Self::check(services)?;
        if self.java && requirements.java {
            let stage = tempfile::tempdir()?;
            let installer = stage.path().join("install-java-mac");
            fs::write(&installer, JAVA_INSTALLER)?;
            run_installer(&installer, "Java 25", None, authorize)?;
        }
        if self.libraries && requirements.libraries {
            let stage = setup_library_installer()?;
            let installer = stage.path().join("script/install-kotlin-mac");
            let label = if services {
                "Services libraries"
            } else {
                "desktop plugin libraries"
            };
            run_installer(&installer, label, Self::library_group(services), authorize)?;
        }
        ensure!(
            Self::check(services)?.missing().is_none(),
            "The tool window setup is incomplete. Reopen the tool window to try again."
        );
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
    fs::write(
        stage.path().join("script/install-kotlin-mac"),
        LIBRARY_INSTALLER,
    )?;
    fs::write(stage.path().join("src/bridge/runtime.tsv"), LIBRARY_CATALOG)?;
    Ok(stage)
}

fn platform_option(module: &str) -> Result<String> {
    let name = module
        .strip_prefix("module:")
        .context("Expected a platform module")?;
    // Only allow entries compiled into Jzedi. Never construct a download URL from XML.
    ensure!(
        potpourri::bridge::windows::WindowDependencies::registered_platform_module(module),
        "Unregistered plugin platform module"
    );
    Ok(format!("--module={name}"))
}

// Reject the entire plan before checking or installing its first module.
fn platform_plan(requested: &[String]) -> Result<Vec<(&str, String)>> {
    requested
        .iter()
        .map(|requirement| Ok((requirement.as_str(), platform_option(requirement)?)))
        .collect()
}

fn pending_modules(
    plan: &[(&str, String)],
    mut installed: impl FnMut(&str) -> Result<bool>,
) -> Result<Vec<String>> {
    let mut missing = Vec::new();
    for (requirement, option) in plan {
        if !installed(option)? {
            missing.push((*requirement).to_owned());
        }
    }
    Ok(missing)
}

pub(super) fn missing_platform_modules(requested: &[String]) -> Result<Vec<String>> {
    let plan = platform_plan(requested)?;
    let stage = setup_library_installer()?;
    let installer = stage.path().join("script/install-kotlin-mac");
    pending_modules(&plan, |option| installed_at(&installer, Some(option)))
}

pub(super) fn install_platform_modules(
    requested: &[String],
    authorize: &dyn Fn() -> Result<()>,
) -> Result<()> {
    let plan = platform_plan(requested)?;
    let home = std::env::var_os("HOME").context("Could not locate your home folder")?;
    let _lock = setup_lock(Path::new(&home))?;
    let stage = setup_library_installer()?;
    let installer = stage.path().join("script/install-kotlin-mac");
    // Another launch may have installed the same module. Dependencies can also be shared.
    for (_, option) in &plan {
        if !installed_at(&installer, Some(option))? {
            run_installer(
                &installer,
                "plugin platform libraries",
                Some(option),
                authorize,
            )?;
        }
    }
    ensure!(
        pending_modules(&plan, |option| installed_at(&installer, Some(option)))?.is_empty(),
        "Plugin platform setup is incomplete. Reopen the plugin to try again."
    );
    Ok(())
}

fn libraries_installed(family: Option<&str>) -> Result<bool> {
    let stage = setup_library_installer()?;
    installed_at(&stage.path().join("script/install-kotlin-mac"), family)
}

fn installed_at(installer: &Path, family: Option<&str>) -> Result<bool> {
    let output = Command::new("/bin/bash")
        .arg(installer)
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

fn run_installer(
    installer: &Path,
    component: &str,
    family: Option<&str>,
    authorize: &dyn Fn() -> Result<()>,
) -> Result<()> {
    // The setup lock can be held by a different window or process. Ask the
    // foreground owner again immediately before every new download process.
    authorize()?;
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
        let detail = stderr
            .trim()
            .lines()
            .last()
            .or_else(|| stdout.trim().lines().last());
        bail!(
            "Could not install {component}. {}",
            detail.unwrap_or("Try opening the window again.")
        );
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::{DESKTOP_LIBRARIES, Requirements, pending_modules, platform_option, platform_plan};

    #[test]
    fn setup_checks_authorization_after_waiting_and_before_each_process() -> anyhow::Result<()> {
        let stage = tempfile::tempdir()?;
        let script = stage.path().join("installer");
        let marker = stage.path().join("ran");
        std::fs::write(&script, "printf x >> \"$1\"\n")?;
        let allowed = std::cell::Cell::new(true);
        let run = || {
            super::run_installer(&script, "fixture", marker.to_str(), &|| {
                anyhow::ensure!(allowed.get(), "Project trust changed");
                Ok(())
            })
        };
        allowed.set(false);
        assert!(run().is_err());
        assert!(!marker.exists());
        allowed.set(true);
        run()?;
        allowed.set(false);
        assert!(run().is_err());
        assert_eq!(std::fs::read(&marker)?, b"x");
        Ok(())
    }

    #[test]
    fn setup_checks_only_the_selected_registered_platform_modules() {
        let required = [
            "module:intellij.platform.syntax".to_owned(),
            "module:intellij.platform.syntax.psi".to_owned(),
            "module:intellij.platform.util.coroutines".to_owned(),
        ];
        let plan = platform_plan(&required).unwrap();
        let mut options = Vec::new();
        let missing = pending_modules(&plan, |option| {
            options.push(option.to_owned());
            Ok(option != "--module=intellij.platform.syntax.psi")
        })
        .unwrap();
        assert_eq!(
            options,
            [
                "--module=intellij.platform.syntax",
                "--module=intellij.platform.syntax.psi",
                "--module=intellij.platform.util.coroutines",
            ]
        );
        assert_eq!(missing, [required[1].clone()]);
        assert!(
            pending_modules(&[], |_| panic!("empty plan"))
                .unwrap()
                .is_empty()
        );
        assert!(pending_modules(&plan, |_| anyhow::bail!("setup unavailable")).is_err());
        for invalid in [
            "module:intellij.platform.syntax@latest",
            "module:intellij.platform.syntax,module:intellij.platform.syntax.util",
            "module:intellij.platform.syntax.unknown",
            "module:intellij.platform.syntax.psi.extra",
            "module:--desktop",
            "plugin:intellij.platform.syntax",
            "module:",
        ] {
            assert!(platform_option(invalid).is_err(), "{invalid}");
            let combined = [required[0].clone(), invalid.to_owned(), required[2].clone()];
            assert!(platform_plan(&combined).is_err(), "{invalid}");
        }
    }

    #[test]
    fn desktop_setup_preserves_a_java_only_launch() {
        assert_eq!(Requirements::library_group(false), Some(DESKTOP_LIBRARIES));
        assert_eq!(Requirements::library_group(true), None);
        for services in [true, false] {
            for java in [true, false] {
                for libraries in [true, false] {
                    let requirements = Requirements {
                        services,
                        java,
                        libraries,
                    };
                    assert_eq!(requirements.missing().is_some(), java || libraries);
                    assert_eq!(
                        requirements.can_skip_libraries(),
                        !services && !java && libraries
                    );
                    if let Some(message) = requirements.missing() {
                        assert_eq!(message.contains("Services"), services && libraries);
                        assert_eq!(message.contains("desktop"), !services && libraries);
                    }
                }
            }
        }
    }
}
