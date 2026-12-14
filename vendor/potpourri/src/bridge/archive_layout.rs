use super::{DESCRIPTOR, MAX_PLUGIN_ARCHIVE, MAX_PLUGIN_LIBRARY, copy_bounded, is_library};
use anyhow::{Context, Result, ensure};
use std::{
    collections::HashSet,
    fs,
    io::{self, Read, Seek},
    path::{Path, PathBuf},
};
use zip::{ZipArchive, read::ZipFile};

const MAX_PATHS: usize = 20_000;

struct Entry {
    path: PathBuf,
    size: u64,
    directory: bool,
    library: bool,
}

impl Entry {
    fn read(file: &ZipFile<'_>) -> Result<Self> {
        let name = file.name();
        let directory = name.ends_with('/');
        let path = name.strip_suffix('/').unwrap_or(name);
        ensure!(path.len() <= 1024, "Plugin ZIP path is too long");
        ensure!(
            path.split('/').count() <= 32 && path.split('/').all(valid_component),
            "Invalid plugin ZIP path: {name:?}"
        );
        let file_type = file.unix_mode().unwrap_or_default() & 0o170000;
        ensure!(
            file_type == 0 || file_type == if directory { 0o040000 } else { 0o100000 },
            "Unsupported plugin ZIP entry type: {name:?}"
        );
        let size = file.size();
        ensure!(
            !directory || size == 0,
            "Plugin ZIP directory contains data: {name:?}"
        );
        ensure!(
            size <= MAX_PLUGIN_LIBRARY,
            "Plugin ZIP entry exceeds 128 MiB: {name:?}"
        );
        Ok(Self {
            path: path.into(),
            size,
            directory,
            library: !directory && is_library(name),
        })
    }
}

fn valid_component(component: &str) -> bool {
    if component.is_empty()
        || component.len() > 255
        || component.ends_with(['.', ' '])
        || component
            .chars()
            .any(|c| c.is_control() || matches!(c, '\\' | ':' | '<' | '>' | '"' | '|' | '?' | '*'))
    {
        return false;
    }
    // Windows also treats device names with extensions as reserved.
    let stem = component.split('.').next().unwrap_or_default();
    let stem = stem.trim_end().to_ascii_uppercase();
    !matches!(
        stem.as_str(),
        "CON" | "CONIN$" | "CONOUT$" | "NUL" | "AUX" | "PRN"
    ) && !stem
        .strip_prefix("COM")
        .or_else(|| stem.strip_prefix("LPT"))
        .is_some_and(|suffix| {
            matches!(
                suffix,
                "0" | "1" | "2" | "3" | "4" | "5" | "6" | "7" | "8" | "9" | "¹" | "²" | "³"
            )
        })
}

fn create_directory(base: &Path, path: &Path, created: &mut HashSet<PathBuf>) -> Result<()> {
    if path.as_os_str().is_empty() || created.contains(path) {
        return Ok(());
    }
    create_directory(base, path.parent().expect("Relative ZIP path"), created)?;
    ensure!(created.len() < MAX_PATHS, "Too many plugin ZIP directories");
    // create_dir fails on filesystem aliases, including case-folded names.
    fs::create_dir(base.join(path))?;
    created.insert(path.to_owned());
    Ok(())
}

/// Validate entry metadata without expanding unrelated members.
pub(crate) fn find_metadata_libraries<R: Read + Seek>(
    archive: &mut ZipArchive<R>,
    names: [&str; 2],
) -> Result<[usize; 2]> {
    ensure!(archive.len() <= MAX_PATHS, "Too many archive entries");
    let mut indices = [None; 2];
    let mut paths = HashSet::new();
    for index in 0..archive.len() {
        let file = archive.by_index_raw(index)?;
        let entry = Entry::read(&file)?;
        ensure!(paths.insert(entry.path), "Duplicate plugin ZIP path");
        for (slot, wanted) in names.iter().enumerate() {
            if file.name().eq_ignore_ascii_case(wanted) {
                ensure!(
                    entry.library && file.name() == *wanted && indices[slot].is_none(),
                    "Ambiguous selected JAR path"
                );
                indices[slot] = Some(index);
            }
        }
    }
    let [root, module] = indices;
    Ok([
        root.context("Missing selected root JAR")?,
        module.context("Missing selected module JAR")?,
    ])
}

pub(crate) fn copy_metadata_library<R: Read + Seek>(
    archive: &mut ZipArchive<R>,
    index: usize,
    budget: &mut u64,
) -> Result<(fs::File, u64)> {
    let input = archive.by_index(index)?;
    let size = input.size();
    ensure!(size <= MAX_PLUGIN_LIBRARY && size <= *budget, "Selected JAR exceeds the size limit");
    let mut library = tempfile::tempfile()?;
    ensure!(
        copy_bounded(input, &mut library, size)? == size,
        "Selected JAR size mismatch"
    );
    *budget -= size;
    library.rewind()?;
    Ok((library, size))
}

pub(super) fn stage(
    input: impl Read + Seek,
    destination: &Path,
    budget: &mut u64,
    slots: usize,
) -> Result<(PathBuf, Vec<PathBuf>)> {
    let mut archive = ZipArchive::new(input).context("Choose a plugin JAR or ZIP")?;
    ensure!(archive.len() <= MAX_PATHS, "Too many archive entries");

    let private = tempfile::Builder::new()
        .prefix("potpourri-archive-")
        .tempdir_in(destination)?;
    if archive.file_names().any(|name| name == DESCRIPTOR) {
        ensure!(slots > 0, "Too many plugin libraries");
        let root = private.path().join("plugin-root");
        let lib = root.join("lib");
        fs::create_dir_all(&lib)?;
        let jar = lib.join("plugin-0.jar");
        let mut input = archive.into_inner();
        input.rewind()?;
        *budget -= copy_bounded(
            input,
            &mut fs::File::create_new(&jar)?,
            MAX_PLUGIN_ARCHIVE.min(*budget),
        )
        .context("Staging plugin JAR")?;
        let _ = private.keep();
        return Ok((root, vec![jar]));
    }

    let mut entries = Vec::with_capacity(archive.len());
    let mut paths = HashSet::new();
    let mut remaining = *budget;
    let mut libraries = 0;
    for index in 0..archive.len() {
        let entry = Entry::read(&archive.by_index(index)?)?;
        ensure!(
            paths.insert(entry.path.clone()),
            "Duplicate plugin ZIP path: {}",
            entry.path.display()
        );
        libraries += usize::from(entry.library);
        ensure!(libraries <= slots, "Too many plugin libraries");
        ensure!(
            entry.size <= remaining,
            "Staged plugin files exceed the shared size limit"
        );
        remaining -= entry.size;
        entries.push(entry);
    }
    ensure!(libraries > 0, "No plugin libraries");

    // A single wrapper with lib/ may sit beside distribution files such as a
    // README. If there is no immediate lib/, only unwrap a single top-level tree.
    let mut jar_paths = entries
        .iter()
        .filter(|entry| entry.library)
        .map(|entry| &entry.path);
    let first = jar_paths
        .next()
        .expect("At least one library")
        .iter()
        .next()
        .expect("Validated ZIP path");
    let wrapped = first != "lib"
        && jar_paths.all(|path| path.starts_with(first))
        && (entries.iter().any(|entry| {
            entry.library && entry.path.iter().nth(1).is_some_and(|part| part == "lib")
        }) || entries.iter().all(|entry| entry.path.starts_with(first)));
    let (base, root) = if wrapped {
        (private.path().to_owned(), private.path().join(first))
    } else {
        let root = private.path().join("plugin-root");
        fs::create_dir(&root)?;
        (root.clone(), root)
    };

    let mut jars = Vec::with_capacity(libraries);
    let mut directories = HashSet::new();
    // Read entries in central directory order so adding resources never reorders JARs.
    for (index, entry) in entries.into_iter().enumerate() {
        let path = base.join(&entry.path);
        let mut stage_entry = || -> Result<()> {
            let input = archive.by_index(index)?;
            if entry.directory {
                create_directory(&base, &entry.path, &mut directories)?;
                copy_bounded(input, &mut io::sink(), 0)?;
            } else {
                create_directory(
                    &base,
                    entry.path.parent().expect("Relative ZIP path"),
                    &mut directories,
                )?;
                let written = copy_bounded(input, &mut fs::File::create_new(&path)?, entry.size)?;
                ensure!(written == entry.size, "Plugin ZIP entry size mismatch");
            }
            Ok(())
        };
        stage_entry().with_context(|| format!("Staging ZIP entry: {}", entry.path.display()))?;
        if entry.library {
            jars.push(path);
        }
    }
    *budget = remaining;
    let _ = private.keep();
    Ok((root, jars))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Cursor, Write};
    use zip::{CompressionMethod, ZipWriter, write::FileOptions};

    fn package(files: &[(&str, &[u8])]) -> Result<Vec<u8>> {
        let mut writer = ZipWriter::new(Cursor::new(Vec::new()));
        let options = FileOptions::default().compression_method(CompressionMethod::Stored);
        for (name, data) in files {
            if name.ends_with('/') {
                writer.add_directory(*name, options)?;
            } else {
                writer.start_file(*name, options)?;
                writer.write_all(data)?;
            }
        }
        Ok(writer.finish()?.into_inner())
    }

    #[test]
    fn keeps_wrapped_layout_and_classpath_order() -> Result<()> {
        let files = [
            ("dist/lib/z.jar", &b"first"[..]),
            ("dist/module/classes/Example.class", &b"class"[..]),
            ("dist/module/lib/z.jar", &b"second"[..]),
            ("dist/lib/a.jar", &b"third"[..]),
            ("dist/module/classes/META-INF/part.xml", &b"resource"[..]),
            ("dist/module/empty/", &b""[..]),
            ("dist/search/extra.jar", &b"file outside lib"[..]),
            // Allow an explicit directory entry after an implicit parent.
            ("dist/", &b""[..]),
            ("README.txt", &b"distribution docs"[..]),
        ];
        let bytes = package(&files)?;
        let destination = tempfile::tempdir()?;
        let size = files.iter().map(|(_, data)| data.len() as u64).sum();
        let mut budget = size;
        let (root, jars) = stage(Cursor::new(&bytes), destination.path(), &mut budget, 3)?;
        assert_eq!(root.file_name().unwrap(), "dist");
        assert!(
            root.parent()
                .unwrap()
                .file_name()
                .unwrap()
                .to_str()
                .unwrap()
                .starts_with("potpourri-archive-")
        );
        assert_eq!(
            jars,
            ["lib/z.jar", "module/lib/z.jar", "lib/a.jar"].map(|name| root.join(name))
        );
        assert_eq!(budget, 0);
        for (name, data) in files {
            let path = root.parent().unwrap().join(name);
            if name.ends_with('/') {
                assert!(path.is_dir(), "{name}");
            } else {
                assert_eq!(fs::read(path)?, data, "{name}");
            }
        }

        assert!(stage(Cursor::new(&bytes), destination.path(), &mut budget, 3).is_err());
        assert_eq!(destination.path().read_dir()?.count(), 1);

        // A second archive with the same layout gets its own private root.
        let mut budget = size;
        let (other, _) = stage(Cursor::new(&bytes), destination.path(), &mut budget, 3)?;
        assert_ne!(root, other);
        assert!(root.is_dir() && other.is_dir());
        Ok(())
    }

    #[test]
    fn stages_rootless_zip_and_standalone_jar() -> Result<()> {
        let destination = tempfile::tempdir()?;
        let archive = package(&[("lib/z.jar", b"jar"), ("module/classes/z.class", b"class")])?;
        let mut budget = 1024;
        let (root, jars) = stage(Cursor::new(archive), destination.path(), &mut budget, 1)?;
        assert_eq!(jars, [root.join("lib/z.jar")]);
        assert_eq!(fs::read(root.join("module/classes/z.class"))?, b"class");

        let archive = package(&[(DESCRIPTOR, b"<idea-plugin/>")])?;
        let (root, jars) = stage(Cursor::new(&archive), destination.path(), &mut budget, 1)?;
        assert_eq!(jars, [root.join("lib/plugin-0.jar")]);
        assert_eq!(fs::read(&jars[0])?, archive);
        Ok(())
    }

    #[test]
    fn failures_leave_no_archive_and_do_not_spend_budget() -> Result<()> {
        let destination = tempfile::tempdir()?;
        let good = ("dist/lib/x.jar", &b"jar"[..]);
        let archive = package(&[good, ("dist/module/file", b"resource")])?;
        for (mut budget, slots) in [(10, 1), (1024, 0)] {
            let before = budget;
            assert!(
                stage(
                    Cursor::new(&archive),
                    destination.path(),
                    &mut budget,
                    slots
                )
                .is_err()
            );
            assert_eq!(budget, before);
            assert_eq!(destination.path().read_dir()?.count(), 0);
        }

        let mut budget = 1024;
        for names in [
            vec!["../outside"],
            vec!["dist/../outside"],
            vec!["/absolute"],
            vec!["dist\\outside"],
            vec!["dist/C:/outside"],
            vec!["dist//alias"],
            vec!["dist/NUL.txt"],
            vec![good.0],
            vec!["dist/module", "dist/module/file"],
            vec!["dist/module/file", "dist/module"],
            vec!["dist/module/", "dist/module"],
        ] {
            let files = std::iter::once(good)
                .chain(names.iter().map(|&name| (name, &b""[..])))
                .collect::<Vec<_>>();
            let bytes = package(&files)?;
            assert!(
                stage(Cursor::new(bytes), destination.path(), &mut budget, 2).is_err(),
                "{names:?}"
            );
            assert_eq!(budget, 1024);
            assert_eq!(destination.path().read_dir()?.count(), 0);
        }

        let mut writer = ZipWriter::new(Cursor::new(Vec::new()));
        writer.start_file(good.0, FileOptions::default())?;
        writer.write_all(good.1)?;
        writer.add_symlink("dist/link", "../../outside", FileOptions::default())?;
        let bytes = writer.finish()?.into_inner();
        assert!(stage(Cursor::new(bytes), destination.path(), &mut budget, 1).is_err());

        let mut corrupt = archive;
        let offset = corrupt
            .windows(8)
            .position(|bytes| bytes == b"resource")
            .unwrap();
        corrupt[offset] ^= 1;
        assert!(stage(Cursor::new(corrupt), destination.path(), &mut budget, 1).is_err());
        assert_eq!(budget, 1024);
        assert_eq!(destination.path().read_dir()?.count(), 0);
        Ok(())
    }
}
