//! Verified runtime catalog shared with the macOS installer.
use anyhow::Result;
use std::path::{Path, PathBuf};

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
                let &[_, artifact, version, digest, family] = fields.as_slice() else {
                    anyhow::bail!("Invalid runtime catalog entry");
                };
                Ok(Library {
                    artifact,
                    file: format!("{artifact}-{version}.jar"),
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
        stage_catalog(root, directory, slots, CATALOG)
    }

    fn stage_catalog(
        root: &Path,
        directory: &Path,
        slots: Option<usize>,
        data: &str,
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
                if matches!(family, "base" | "plugin") || !seen.insert(family) {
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
                    selected.extend(group);
                }
            }
        } else {
            selected.extend(
                libraries
                    .iter()
                    .filter(|lib| lib.family == "base" && present(lib)),
            );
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
                assert!(matches!(lib.family, "base" | "plugin" | "jackson"));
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
                let staged = stage_catalog(root.path(), dir.path(), Some(slots), &data)?;
                assert_eq!(staged.len(), expected);
                assert!(!dir.path().join("host-1.jar").exists());
            }
            Ok(())
        }
    }
}
