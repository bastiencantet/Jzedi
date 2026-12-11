//! Verified runtime catalog shared with the macOS installer.
use anyhow::Result;
use std::path::{Path, PathBuf};

#[cfg(any(target_os = "macos", test))]
fn jna_enabled() -> bool {
    cfg!(target_os = "macos")
        && std::env::var_os("POTPOURRI_ENABLE_JNA").as_deref() == Some(std::ffi::OsStr::new("1"))
}

pub(super) fn configure_worker(command: &mut std::process::Command, root: &Path) -> Result<()> {
    let root = root.canonicalize()?;
    let home = root.join("plugin-home");
    std::fs::create_dir(&home)?;
    for (property, path) in [("-Duser.home=", &home), ("-Djava.io.tmpdir=", &root)] {
        let mut option = std::ffi::OsString::from(property);
        option.push(path);
        command.arg(option);
    }
    command.env("HOME", &home);
    #[cfg(target_os = "macos")]
    if jna_enabled() {
        configure_jna(command, &root)?;
    }
    Ok(())
}

#[cfg(test)]
#[test]
fn worker_profile_is_private_to_its_runtime_root() -> Result<()> {
    let root = tempfile::tempdir()?;
    let root = root.path().canonicalize()?;
    let mut command = std::process::Command::new("java");
    configure_worker(&mut command, &root)?;
    let home = root.join("plugin-home");
    assert!(home.is_dir());
    assert!(command.get_envs().any(|(name, value)| {
        name == std::ffi::OsStr::new("HOME") && value == Some(home.as_os_str())
    }));
    for (name, path) in [("-Duser.home=", home), ("-Djava.io.tmpdir=", root)] {
        let mut option = std::ffi::OsString::from(name);
        option.push(path);
        assert!(command.get_args().any(|arg| arg == option));
    }
    Ok(())
}

#[cfg(target_os = "macos")]
fn configure_jna(command: &mut std::process::Command, root: &Path) -> Result<()> {
    use std::os::unix::fs::DirBuilderExt;
    // The worker owns root for its entire lifetime, including all window refreshes.
    let directory = root.join("jna");
    std::fs::DirBuilder::new().mode(0o700).create(&directory)?;
    let mut option = std::ffi::OsString::from("-Djna.tmpdir=");
    option.push(directory.canonicalize()?);
    command
        .arg("-Djna.nosys=true")
        .arg(option)
        .arg("-Dpotpourri.pty.enabled=true");
    Ok(())
}

pub(super) fn base(directory: &Path) -> Result<Vec<PathBuf>> {
    installed(directory, None)
}

pub(super) fn fallbacks(directory: &Path, slots: usize) -> Result<Vec<PathBuf>> {
    installed(directory, Some(slots))
}

#[cfg(not(target_os = "macos"))]
fn installed(_: &Path, _: Option<usize>) -> Result<Vec<PathBuf>> {
    Ok(Vec::new())
}

#[cfg(target_os = "macos")]
fn installed(directory: &Path, slots: Option<usize>) -> Result<Vec<PathBuf>> {
    let Some(home) = std::env::var_os("HOME") else {
        return Ok(Vec::new());
    };
    let root = Path::new(&home).join("Library/Application Support/Jzedi/runtimes/kotlin");
    verified::stage(&root, directory, slots)
}

#[cfg(any(target_os = "macos", test))]
mod verified {
    use super::*;
    use anyhow::{Context, ensure};
    use std::{
        fs,
        io::{Read, Write},
    };

    const CATALOG: &str = include_str!("runtime.tsv");

    struct Library<'a> {
        artifact: &'a str,
        file: String,
        digest: &'a str,
        family: &'a str,
    }

    fn catalog(data: &str) -> Result<Vec<Library<'_>>> {
        data.lines()
            .map(|line| {
                let fields: Vec<_> = line.split('\t').collect();
                let (artifact, version, digest, family, classifier) = match fields.as_slice() {
                    &[_, artifact, version, digest, family] => {
                        (artifact, version, digest, family, "".into())
                    }
                    &[_, artifact, version, digest, family, classifier]
                        if !classifier.is_empty() =>
                    {
                        (artifact, version, digest, family, format!("-{classifier}"))
                    }
                    _ => anyhow::bail!("Invalid runtime catalog entry"),
                };
                Ok(Library {
                    artifact,
                    file: format!("{artifact}-{version}{classifier}.jar"),
                    digest,
                    family,
                })
            })
            .collect()
    }

    pub(super) fn stage(
        root: &Path,
        directory: &Path,
        slots: Option<usize>,
    ) -> Result<Vec<PathBuf>> {
        stage_catalog(root, directory, slots, CATALOG, jna_enabled())
    }

    fn stage_catalog(
        root: &Path,
        directory: &Path,
        slots: Option<usize>,
        data: &str,
        allow_jna: bool,
    ) -> Result<Vec<PathBuf>> {
        let libraries = catalog(data)?;
        let present = |library: &Library| root.join(&library.file).is_file();
        let mut selected = Vec::new();
        if let Some(slots) = slots {
            // Private fallbacks must follow plugin archives. Never truncate a related set of JARs.
            selected.extend(
                libraries
                    .iter()
                    .filter(|lib| lib.family == "plugin" && present(lib))
                    .take(slots),
            );
            let mut seen = std::collections::HashSet::new();
            for library in &libraries {
                let family = library.family;
                if matches!(family, "base" | "desktop" | "plugin" | "reflect")
                    || !seen.insert(family)
                {
                    continue;
                }
                // Native access is optional even when the installer has cached both JARs.
                if family == "jna" && !allow_jna {
                    continue;
                }
                if family == "pty" && !selected.iter().any(|lib| lib.family == "jna") {
                    continue;
                }
                if matches!(family, "jackson-kotlin" | "jackson-yaml")
                    && !selected.iter().any(|lib| lib.family == "jackson")
                {
                    continue;
                }
                if family == "jackson-yaml"
                    && !selected
                        .iter()
                        .any(|lib| lib.file.starts_with("snakeyaml-") && lib.family == "plugin")
                {
                    continue;
                }
                let group: Vec<_> = libraries
                    .iter()
                    .filter(|lib| lib.family == family)
                    .collect();
                if !group.iter().any(|lib| present(lib)) {
                    continue;
                }
                for lib in &group {
                    ensure!(
                        present(lib),
                        "Incomplete {family} runtime: missing {}",
                        lib.file
                    );
                }
                if group.len() <= slots - selected.len() {
                    if family == "jackson-kotlin" {
                        ensure!(
                            libraries
                                .iter()
                                .any(|lib| lib.family == "reflect" && present(lib)),
                            "Jackson Kotlin requires Kotlin Reflect in the shared runtime"
                        );
                    }
                    selected.extend(group);
                }
            }
        } else {
            selected.extend(libraries.iter().filter(|lib| {
                matches!(lib.family, "base" | "desktop" | "reflect") && present(lib)
            }));
            if selected
                .iter()
                .any(|lib| lib.artifact == "kotlinx-coroutines-swing")
            {
                ensure!(
                    selected
                        .iter()
                        .any(|lib| lib.artifact == "kotlinx-coroutines-core-jvm"),
                    "Swing coroutines require the Kotlin coroutines core runtime"
                );
            }
            if selected.iter().any(|lib| lib.artifact == "guava") {
                ensure!(
                    selected.iter().any(|lib| lib.artifact == "failureaccess"),
                    "Guava requires failureaccess"
                );
            }
        }
        selected
            .into_iter()
            .map(|lib| {
                let file = &lib.file;
                let copy = directory.join(file);
                stage_library(&root.join(file), &copy, lib.digest)
                    .with_context(|| format!("Invalid plugin runtime library: {file}"))?;
                Ok(copy)
            })
            .collect()
    }

    fn stage_library(source: &Path, destination: &Path, expected: &str) -> Result<()> {
        use sha2::{Digest, Sha256};
        const LIMIT: u64 = 8 * 1024 * 1024;
        let input = fs::File::open(source)?;
        ensure!(
            input.metadata()?.len() <= LIMIT,
            "Runtime library exceeds 8 MiB"
        );
        let mut input = input.take(LIMIT + 1);
        let mut staged = tempfile::NamedTempFile::new_in(
            destination.parent().context("Missing runtime directory")?,
        )?;
        let mut digest = Sha256::new();
        let mut buffer = [0u8; 65536];
        loop {
            let count = input.read(&mut buffer)?;
            if count == 0 {
                break;
            }
            ensure!(input.limit() > 0, "Runtime library grew beyond 8 MiB");
            digest.update(&buffer[..count]);
            staged.write_all(&buffer[..count])?;
        }
        ensure!(
            format!("{:x}", digest.finalize()) == expected,
            "Runtime library checksum mismatch"
        );
        staged.persist_noclobber(destination)?;
        Ok(())
    }

    #[cfg(test)]
    mod tests {
        use super::*;
        #[test]
        fn optional_guava_requires_verified_support() -> Result<()> {
            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let stage = || stage(root.path(), destination.path(), None);
            assert!(stage()?.is_empty());
            fs::write(root.path().join("guava-33.8.0-jre.jar"), b"invalid")?;
            assert!(stage().unwrap_err().to_string().contains("failureaccess"));
            fs::write(root.path().join("failureaccess-1.0.3.jar"), b"invalid")?;
            assert!(
                stage()
                    .unwrap_err()
                    .to_string()
                    .contains("Invalid plugin runtime")
            );
            assert_eq!(fs::read_dir(destination.path())?.count(), 0);
            Ok(())
        }

        #[test]
        fn streams_large_runtime_jars_and_rejects_mismatches() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let source = root.path().join("source");
            let target = root.path().join("library.jar");
            let file = fs::File::create(&source)?;
            let mut hash = Sha256::new();
            for _ in 0..80 {
                hash.update([0; 65536]);
            }
            file.set_len(5 * 1024 * 1024)?;
            let expected = format!("{:x}", hash.finalize());
            assert!(stage_library(&source, &target, "incorrect").is_err());
            assert!(!target.exists());
            stage_library(&source, &target, &expected)?;
            assert_eq!(fs::metadata(&target)?.len(), file.metadata()?.len());
            assert!(stage_library(&source, &target, &expected).is_err());
            file.set_len(8 * 1024 * 1024 + 1)?;
            let error =
                stage_library(&source, &root.path().join("large.jar"), &expected).unwrap_err();
            assert!(error.to_string().contains("exceeds 8 MiB"));
            Ok(())
        }

        #[test]
        fn catalog_has_unique_coordinates_and_valid_digests() -> Result<()> {
            let mut files = std::collections::HashSet::new();
            for lib in catalog(CATALOG)? {
                assert!(files.insert(lib.file));
                assert_eq!(lib.digest.len(), 64);
                assert!(lib.digest.bytes().all(|byte| byte.is_ascii_hexdigit()));
                assert!(matches!(
                    lib.family,
                    "base"
                        | "desktop"
                        | "plugin"
                        | "jackson"
                        | "jackson-kotlin"
                        | "jackson-yaml"
                        | "reflect"
                        | "miglayout"
                        | "jna"
                        | "pty"
                        | "ktor"
                        | "platform-coroutines"
                        | "platform-clouds"
                        | "sqlite-jdbc"
                ));
            }
            Ok(())
        }

        #[test]
        fn optional_runtime_groups_remain_private_and_require_every_library() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            for group in [
                "ktor",
                "platform-coroutines",
                "platform-clouds",
                "sqlite-jdbc",
            ] {
                let root = tempfile::tempdir()?;
                let destination = tempfile::tempdir()?;
                let library = libraries.iter().find(|lib| lib.family == group).unwrap();
                assert!(stage(root.path(), destination.path(), Some(128))?.is_empty());
                fs::write(root.path().join(&library.file), b"incomplete")?;
                assert!(stage(root.path(), destination.path(), None)?.is_empty());
                let failure = stage(root.path(), destination.path(), Some(128)).unwrap_err();
                assert!(
                    failure
                        .to_string()
                        .contains(&format!("Incomplete {group} runtime"))
                );
            }
            Ok(())
        }

        #[test]
        fn jackson_is_private_optional_and_requires_the_whole_family() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            let jackson: Vec<_> = libraries
                .iter()
                .filter(|lib| lib.family == "jackson")
                .collect();
            assert_eq!(jackson.len(), 3);
            for mask in 0..8 {
                let root = tempfile::tempdir()?;
                let destination = tempfile::tempdir()?;
                for (index, lib) in jackson.iter().enumerate() {
                    if mask & (1 << index) != 0 {
                        fs::write(root.path().join(&lib.file), b"invalid")?;
                    }
                }
                assert!(stage(root.path(), destination.path(), None)?.is_empty());
                let result = stage(root.path(), destination.path(), Some(128));
                match mask {
                    0 => assert!(result?.is_empty()),
                    7 => assert!(
                        result
                            .unwrap_err()
                            .to_string()
                            .contains("Invalid plugin runtime")
                    ),
                    _ => assert!(
                        result
                            .unwrap_err()
                            .to_string()
                            .contains("Incomplete jackson")
                    ),
                }
                assert_eq!(fs::read_dir(destination.path())?.count(), 0);
            }
            Ok(())
        }

        #[test]
        fn jackson_yaml_shares_the_private_loader_with_jackson_and_snakeyaml() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let catalog = [
                ("snakeyaml", "plugin"),
                ("databind", "jackson"),
                ("dataformat", "jackson-yaml"),
            ]
            .iter()
            .map(|(name, family)| {
                let digest = format!("{:x}", Sha256::digest(name));
                format!("group\t{name}\t1\t{digest}\t{family}\n")
            })
            .collect::<String>();
            let stage = |slots| {
                let destination = tempfile::tempdir()?;
                stage_catalog(root.path(), destination.path(), slots, &catalog, false).map(
                    |paths| {
                        paths
                            .into_iter()
                            .map(|path| path.file_name().unwrap().to_owned())
                            .collect::<Vec<_>>()
                    },
                )
            };
            fs::write(root.path().join("dataformat-1.jar"), "dataformat")?;
            assert!(stage(Some(3))?.is_empty());
            fs::write(root.path().join("databind-1.jar"), "databind")?;
            assert_eq!(stage(Some(3))?, ["databind-1.jar"]);
            fs::write(root.path().join("snakeyaml-1.jar"), "snakeyaml")?;
            assert_eq!(
                stage(Some(3))?,
                ["snakeyaml-1.jar", "databind-1.jar", "dataformat-1.jar"]
            );
            assert!(stage(None)?.is_empty());
            Ok(())
        }

        #[test]
        fn jackson_kotlin_requires_its_shared_and_private_dependencies() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let names = [
                ("databind", "jackson"),
                ("module", "jackson-kotlin"),
                ("reflect", "reflect"),
            ];
            let data = names
                .iter()
                .map(|(name, family)| {
                    let digest = format!("{:x}", Sha256::digest(name));
                    format!("group\t{name}\t1\t{digest}\t{family}\n")
                })
                .collect::<String>();
            let stage = |slots| {
                let destination = tempfile::tempdir()?;
                stage_catalog(root.path(), destination.path(), slots, &data, false).map(|paths| {
                    paths
                        .into_iter()
                        .map(|path| path.file_name().unwrap().to_owned())
                        .collect::<Vec<_>>()
                })
            };
            fs::write(root.path().join("module-1.jar"), "module")?;
            assert!(stage(Some(2))?.is_empty());
            fs::write(root.path().join("databind-1.jar"), "databind")?;
            assert_eq!(stage(Some(1))?, ["databind-1.jar"]);
            let error = stage(Some(2)).unwrap_err();
            assert!(error.to_string().contains("Kotlin Reflect"));
            fs::write(root.path().join("reflect-1.jar"), "reflect")?;
            assert_eq!(stage(Some(2))?, ["databind-1.jar", "module-1.jar"]);
            assert_eq!(stage(None)?, ["reflect-1.jar"]);
            Ok(())
        }

        #[cfg(target_os = "macos")]
        #[test]
        fn native_extraction_is_private_and_bound_to_the_worker() -> Result<()> {
            use std::os::unix::fs::PermissionsExt;
            let root = tempfile::tempdir()?;
            let mut command = std::process::Command::new("java");
            configure_jna(&mut command, root.path())?;
            let directory = root.path().join("jna").canonicalize()?;
            assert_eq!(directory.metadata()?.permissions().mode() & 0o777, 0o700);
            let mut args = command.get_args();
            assert_eq!(args.next(), Some(std::ffi::OsStr::new("-Djna.nosys=true")));
            let option = format!("-Djna.tmpdir={}", directory.display());
            assert_eq!(args.next(), Some(std::ffi::OsStr::new(&option)));
            assert_eq!(
                args.next(),
                Some(std::ffi::OsStr::new("-Dpotpourri.pty.enabled=true"))
            );
            assert!(configure_jna(&mut command, root.path()).is_err());
            root.close()?;
            assert!(!directory.exists());
            Ok(())
        }

        #[test]
        fn jna_requires_explicit_activation_and_two_verified_private_jars() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let data = [("jna", "jna"), ("jna-platform", "jna"), ("pty4j", "pty")]
                .iter()
                .map(|(name, family)| {
                    let digest = format!("{:x}", Sha256::digest(name.as_bytes()));
                    format!("example\t{name}\t1\t{digest}\t{family}\n")
                })
                .collect::<String>();
            let try_stage = |slots, enabled| -> Result<usize> {
                let destination = tempfile::tempdir()?;
                Ok(stage_catalog(root.path(), destination.path(), slots, &data, enabled)?.len())
            };
            fs::write(root.path().join("pty4j-1.jar"), b"pty4j")?;
            assert_eq!(try_stage(Some(128), false)?, 0);
            assert_eq!(try_stage(Some(128), true)?, 0);
            fs::write(root.path().join("jna-1.jar"), b"jna")?;
            assert_eq!(try_stage(Some(128), false)?, 0);
            assert!(
                try_stage(Some(128), true)
                    .unwrap_err()
                    .to_string()
                    .contains("Incomplete jna")
            );
            let platform = root.path().join("jna-platform-1.jar");
            fs::write(&platform, b"jna-platform")?;
            assert_eq!(try_stage(None, true)?, 0);
            assert_eq!(try_stage(Some(128), false)?, 0);
            assert_eq!(try_stage(Some(1), true)?, 0);
            assert_eq!(try_stage(Some(2), true)?, 2);
            assert_eq!(try_stage(Some(3), true)?, 3);
            fs::write(&platform, b"changed")?;
            assert!(try_stage(Some(2), true).is_err());
            assert_eq!(try_stage(Some(2), false)?, 0);
            Ok(())
        }

        #[test]
        fn private_fallbacks_respect_the_classpath_budget() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let mut data = String::new();
            for (artifact, family) in [
                ("host", "base"),
                ("first", "plugin"),
                ("second", "plugin"),
                ("part-a", "bundle"),
                ("part-b", "bundle"),
                ("part-c", "bundle"),
            ] {
                fs::write(root.path().join(format!("{artifact}-1.jar")), artifact)?;
                let digest = format!("{:x}", Sha256::digest(artifact.as_bytes()));
                data.push_str(&format!("example\t{artifact}\t1\t{digest}\t{family}\n"));
            }
            for (slots, expected) in [(0, 0), (1, 1), (2, 2), (3, 2), (4, 2), (5, 5)] {
                let dir = tempfile::tempdir_in(destination.path())?;
                let staged = stage_catalog(root.path(), dir.path(), Some(slots), &data, false)?;
                assert_eq!(staged.len(), expected);
                assert!(!dir.path().join("host-1.jar").exists());
            }
            Ok(())
        }
    }
}
