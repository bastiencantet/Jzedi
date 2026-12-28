//! Verified runtime catalog shared with the macOS installer.
use anyhow::Result;
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};

#[cfg(any(target_os = "macos", test))]
mod automatic;

const CATALOG: &str = include_str!("runtime.tsv");
const ON_DEMAND: &str = "on-demand:";
/// Pinned when the bridge is built. Empty if the bridge has no resolved platform library.
#[cfg(target_os = "macos")]
const PLATFORM_DIGEST: &str = include_str!(concat!(env!("OUT_DIR"), "/platform.sha256"));
pub(super) const MAX_PLATFORM_MODULES: usize = 8;

// Runtime edges from the 262.12573.28 execution-service-view and kernel-backend
// POMs and the 263.8311.30 project-model and workspace-jps POMs.
// Keep the parent requirements unresolved until a provider implements
// their APIs. Installing a transitive library does not supply the parent.
#[cfg(target_os = "macos")]
pub(super) const PLATFORM_RUNTIME_EDGES: &[(&str, &str)] = &[
    (
        "module:intellij.platform.execution.serviceView",
        "module:intellij.platform.util.coroutines",
    ),
    (
        "module:intellij.platform.kernel.backend",
        "module:intellij.platform.util.coroutines",
    ),
    (
        "module:intellij.platform.projectModel",
        "module:intellij.platform.jps.model",
    ),
    (
        "module:intellij.platform.workspace.jps",
        "module:intellij.platform.jps.model",
    ),
];

// A pinned artifact can belong to the dependency closure of multiple modules.
fn provides_module(family: &str, name: &str) -> bool {
    family
        .strip_prefix(ON_DEMAND)
        .is_some_and(|group| group.split(',').any(|module| module == name))
}

// A module and its transitive dependencies often name the same artifacts.
// Keep every descriptor capability, but charge only maximal catalog groups.
// The independent byte, file and classpath limits still apply during staging.
pub(super) fn host_module_budget_fits(keys: &BTreeSet<String>) -> bool {
    module_budget_fits(keys, CATALOG, false)
}

fn module_budget_fits(keys: &BTreeSet<String>, catalog: &str, include_parent: bool) -> bool {
    if keys.len() <= MAX_PLATFORM_MODULES {
        return true;
    }
    if keys.len() > 64 {
        return false;
    }
    let mut groups = BTreeSet::new();
    for key in keys {
        let Some(name) = module_name(key) else {
            return false;
        };
        let artifacts: BTreeSet<_> = catalog
            .lines()
            .enumerate()
            .filter_map(|(index, line)| {
                provides_module(line.split('\t').nth(4)?, name).then_some(index)
            })
            .collect();
        if artifacts.is_empty() {
            return false;
        }
        groups.insert(artifacts);
    }
    if group_count(&groups) <= MAX_PLATFORM_MODULES {
        return true;
    }
    // A verified parent platform is a single installed closure. Only group
    // artifacts it actually supplies. All copies still pay byte and slot costs.
    if !include_parent {
        return false;
    }
    #[cfg(target_os = "macos")]
    if catalog == CATALOG
        && let Some(parent) = verified::parent_group()
    {
        groups.insert(parent.clone());
        return group_count(&groups) <= MAX_PLATFORM_MODULES;
    }
    false
}

fn group_count(groups: &BTreeSet<BTreeSet<usize>>) -> usize {
    groups
        .iter()
        .filter(|group| {
            !groups
                .iter()
                .any(|other| other.len() > group.len() && group.is_subset(other))
        })
        .count()
}

pub(super) fn fits_distribution(keys: &BTreeSet<String>, mut slots: usize, mut bytes: u64) -> bool {
    for line in CATALOG.lines() {
        let Some(family) = line.split('\t').nth(4) else {
            return false;
        };
        if !keys
            .iter()
            .any(|key| module_name(key).is_some_and(|name| provides_module(family, name)))
        {
            continue;
        }
        slots = slots.saturating_add(1);
        #[cfg(target_os = "macos")]
        if let Some(root) = runtime_root()
            && let Some(size) = verified::artifact_size(&root, line)
        {
            bytes = bytes.saturating_add(size);
        }
    }
    slots <= 128 && bytes <= super::MAX_PLUGIN_LIBRARIES_TOTAL
}

pub(super) fn registered_budget_fits(keys: &BTreeSet<String>) -> bool {
    module_budget_fits(keys, CATALOG, true)
}

fn module_name(requirement: &str) -> Option<&str> {
    requirement
        .strip_prefix("module:")
        .filter(|name| !name.is_empty())
}

#[cfg(target_os = "macos")]
pub(super) fn inferred_libraries(jars: &[PathBuf]) -> Result<Vec<String>> {
    let groups = automatic::detect(jars)
        .ok_or_else(|| anyhow::anyhow!("Could not inspect plugin library references"))?;
    Ok(groups
        .into_iter()
        .map(|name| format!("module:{name}"))
        .filter(|key| registered_platform_module(key))
        .take(MAX_PLATFORM_MODULES)
        .collect())
}

pub(super) fn registered_platform_module(requirement: &str) -> bool {
    let Some(name) = module_name(requirement) else {
        return false;
    };
    CATALOG.lines().any(|line| {
        line.split('\t')
            .nth(4)
            .is_some_and(|family| provides_module(family, name))
    })
}

pub(super) fn platform_module_cached(requirement: &str) -> bool {
    #[cfg(target_os = "macos")]
    if let Some(root) = runtime_root() {
        return verified::module_cached(&root, requirement, CATALOG).unwrap_or(false);
    }
    let _ = requirement;
    false
}

pub(super) fn stage_platform_modules(
    directory: &Path,
    slots: usize,
    budget: &mut u64,
    requirements: &BTreeSet<String>,
) -> Result<Vec<PathBuf>> {
    if requirements.is_empty() {
        return Ok(Vec::new());
    }
    #[cfg(target_os = "macos")]
    {
        let root =
            runtime_root().ok_or_else(|| anyhow::anyhow!("No local platform runtime directory"))?;
        verified::stage_requested(&root, directory, slots, budget, requirements, CATALOG)
    }
    #[cfg(not(target_os = "macos"))]
    {
        let _ = (directory, slots, budget);
        anyhow::bail!("Requested platform runtimes are unavailable on this host")
    }
}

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
    installed(directory, None, &[])
}

/// Original Swing helpers use this access in an IDE. Plugin code can already use the whole account.
pub(super) const SWING_ACCESS: &str = "--add-opens=java.desktop/javax.swing=ALL-UNNAMED";

/// Add the original platform classes that extend this exact bridge and the pinned libraries they use.
/// The archive must precede the bridge. Its libraries only fill gaps.
pub(super) fn add_platform(directory: &Path, classpath: &mut Vec<PathBuf>) {
    let mut platform = platform(directory).into_iter();
    if let Some(archive) = platform.next() {
        classpath.insert(0, archive);
        classpath.extend(platform);
    }
}

#[cfg(target_os = "macos")]
fn platform(directory: &Path) -> Vec<PathBuf> {
    runtime_root().map_or_else(Vec::new, |root| {
        verified::stage_platform(&root, directory, PLATFORM_DIGEST, CATALOG)
    })
}

#[cfg(not(target_os = "macos"))]
fn platform(_: &Path) -> Vec<PathBuf> {
    Vec::new()
}

pub(super) fn fallbacks(directory: &Path, jars: &[PathBuf]) -> Result<Vec<PathBuf>> {
    installed(directory, Some(128usize.saturating_sub(jars.len())), jars)
}

#[cfg(not(target_os = "macos"))]
fn installed(_: &Path, _: Option<usize>, _: &[PathBuf]) -> Result<Vec<PathBuf>> {
    Ok(Vec::new())
}

#[cfg(target_os = "macos")]
fn runtime_root() -> Option<PathBuf> {
    let home = std::env::var_os("HOME")?;
    Some(Path::new(&home).join("Library/Application Support/Jzedi/runtimes/kotlin"))
}

#[cfg(target_os = "macos")]
fn checked_runtime_root() -> Result<Option<PathBuf>> {
    use anyhow::ensure;
    use std::{fs, io::ErrorKind};

    let Some(home) = std::env::var_os("HOME") else {
        return Ok(None);
    };
    let mut root = PathBuf::from(home).canonicalize()?;
    for component in [
        "Library",
        "Application Support",
        "Jzedi",
        "runtimes",
        "kotlin",
    ] {
        root.push(component);
        match fs::symlink_metadata(&root) {
            Ok(metadata) => ensure!(
                metadata.is_dir(),
                "Expected an unlinked runtime directory: {}",
                root.display()
            ),
            Err(error) if error.kind() == ErrorKind::NotFound => return Ok(None),
            Err(error) => return Err(error.into()),
        }
    }
    Ok(Some(root))
}

#[cfg(target_os = "macos")]
pub(super) fn check_tool_window_libraries(services: bool) -> Result<bool> {
    let root = checked_runtime_root()?;
    verified::tool_window_libraries(root.as_deref(), services, CATALOG)
}

#[cfg(target_os = "macos")]
pub(super) fn check_platform_module(requirement: &str) -> Result<bool> {
    let root = checked_runtime_root()?;
    verified::check_module(root.as_deref(), requirement, CATALOG)
}

#[cfg(target_os = "macos")]
fn installed(directory: &Path, slots: Option<usize>, jars: &[PathBuf]) -> Result<Vec<PathBuf>> {
    let Some(root) = runtime_root() else {
        return Ok(Vec::new());
    };
    verified::stage(&root, directory, slots, jars)
}

#[cfg(any(target_os = "macos", test))]
mod verified {
    use super::*;
    use anyhow::{Context, ensure};
    use std::{
        fs,
        io::{Read, Write},
    };

    struct Library<'a> {
        group: &'a str,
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
                ensure!(
                    digest.len() == 64
                        && digest
                            .bytes()
                            .all(|byte| matches!(byte, b'0'..=b'9' | b'a'..=b'f')),
                    "Missing or invalid checksum for runtime artifact {artifact}"
                );
                let file = format!("{artifact}-{version}{classifier}.jar");
                ensure!(
                    file.bytes()
                        .all(|byte| byte.is_ascii_alphanumeric() || b"._+-".contains(&byte)),
                    "Invalid filename for runtime artifact {artifact}"
                );
                Ok(Library {
                    group: fields[0],
                    artifact,
                    file,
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
        jars: &[PathBuf],
    ) -> Result<Vec<PathBuf>> {
        stage_selected(root, directory, slots, CATALOG, jna_enabled(), jars)
    }

    pub(super) fn module_cached(root: &Path, requirement: &str, data: &str) -> Result<bool> {
        let Some(name) = module_name(requirement) else {
            return Ok(false);
        };
        let libraries = catalog(data)?;
        let mut group = libraries
            .iter()
            .filter(|lib| provides_module(lib.family, name))
            .peekable();
        Ok(group.peek().is_some() && group.all(|lib| cached_library(root, lib).unwrap_or(false)))
    }

    pub(super) fn check_module(root: Option<&Path>, requirement: &str, data: &str) -> Result<bool> {
        let name = module_name(requirement).context("Expected a platform module identity")?;
        let libraries = catalog(data)?;
        let selected: Vec<_> = libraries
            .iter()
            .filter(|lib| provides_module(lib.family, name))
            .collect();
        ensure!(
            !selected.is_empty(),
            "Unregistered platform module: {requirement}"
        );
        check_libraries(root, selected)
    }

    pub(super) fn tool_window_libraries(
        root: Option<&Path>,
        services: bool,
        data: &str,
    ) -> Result<bool> {
        // Match the installer defaults and --desktop, excluding on-demand and opt-in groups.
        let required = if services {
            &["base", "desktop", "jackson", "plugin"][..]
        } else {
            &["base", "desktop"][..]
        };
        let libraries = catalog(data)?;
        for family in required {
            ensure!(
                libraries.iter().any(|lib| &lib.family == family),
                "Missing {family} runtime pins"
            );
        }
        check_libraries(
            root,
            libraries
                .iter()
                .filter(|lib| required.contains(&lib.family)),
        )
    }

    fn check_libraries<'a, 'b>(
        root: Option<&Path>,
        libraries: impl IntoIterator<Item = &'a Library<'b>>,
    ) -> Result<bool>
    where
        'b: 'a,
    {
        let Some(root) = root else {
            return Ok(false);
        };
        let mut complete = true;
        for library in libraries {
            complete &= cached_library(root, library).with_context(|| {
                format!("Cannot verify cached runtime artifact {}", library.file)
            })?;
        }
        Ok(complete)
    }

    const LIBRARY_LIMIT: u64 = 8 * 1024 * 1024;
    const PLATFORM_LIMIT: u64 = 48 * 1024 * 1024;
    const PLATFORM_FILE: &str = "potpourri-platform.jar";

    /// The library is optional. A stale copy must not prevent the bridge from starting.
    #[cfg(target_os = "macos")]
    pub(super) fn artifact_size(root: &Path, line: &str) -> Option<u64> {
        let entry = catalog(line).ok()?.pop()?;
        let meta = fs::symlink_metadata(root.join(entry.file)).ok()?;
        meta.is_file().then_some(meta.len())
    }

    #[cfg(target_os = "macos")]
    pub(super) fn parent_group() -> Option<&'static BTreeSet<usize>> {
        // Cache only successful verification. The expected digest is embedded
        // in this build. No path or unverified file content enters the cache.
        static VERIFIED: std::sync::OnceLock<BTreeSet<usize>> = std::sync::OnceLock::new();
        if let Some(indices) = VERIFIED.get() {
            return Some(indices);
        }
        let root = checked_runtime_root().ok()??;
        let temp = tempfile::tempdir().ok()?;
        let staged = stage_platform(&root, temp.path(), PLATFORM_DIGEST, CATALOG);
        if staged.is_empty() {
            return None;
        }
        let indices = catalog(CATALOG)
            .ok()?
            .iter()
            .enumerate()
            .filter_map(|(i, lib)| staged.contains(&temp.path().join(&lib.file)).then_some(i))
            .collect();
        Some(VERIFIED.get_or_init(|| indices))
    }

    pub(super) fn stage_platform(
        root: &Path,
        directory: &Path,
        digest: &str,
        data: &str,
    ) -> Vec<PathBuf> {
        let source = root.join(PLATFORM_FILE);
        if digest.is_empty() || !regular_file(&source) {
            return Vec::new();
        }
        stage_complete_platform(&source, root, directory, digest, data).unwrap_or_else(|error| {
            eprintln!("Ignoring the platform library: {error:#}");
            Vec::new()
        })
    }

    fn stage_complete_platform(
        source: &Path,
        root: &Path,
        directory: &Path,
        digest: &str,
        data: &str,
    ) -> Result<Vec<PathBuf>> {
        let copy = directory.join(PLATFORM_FILE);
        stage_bounded_library(source, &copy, digest, PLATFORM_LIMIT, PLATFORM_LIMIT)?;
        // The verified archive names the libraries that its classes were linked against.
        let mut names = String::new();
        zip::ZipArchive::new(fs::File::open(&copy)?)?
            .by_name("META-INF/potpourri/libraries")?
            .take(4096)
            .read_to_string(&mut names)?;
        let libraries = catalog(data)?;
        let mut staged = vec![copy];
        for name in names.lines() {
            let library = libraries
                .iter()
                .find(|library| library.file == name)
                .with_context(|| format!("Unpinned platform dependency {name}"))?;
            let target = directory.join(name);
            stage_library(&root.join(name), &target, library.digest)
                .with_context(|| format!("Missing platform dependency {name}"))?;
            staged.push(target);
        }
        Ok(staged)
    }

    fn cached_library(root: &Path, library: &Library<'_>) -> Result<bool> {
        use sha2::{Digest, Sha256};
        let path = root.join(&library.file);
        let Some(input) = open_regular_library(&path)? else {
            return Ok(false);
        };
        let mut digest = Sha256::new();
        let mut bounded = input.take(LIBRARY_LIMIT + 1);
        let bytes = std::io::copy(&mut bounded, &mut digest)?;
        Ok(bytes <= LIBRARY_LIMIT && format!("{:x}", digest.finalize()) == library.digest)
    }

    fn open_regular_library(path: &Path) -> Result<Option<fs::File>> {
        let before = match fs::symlink_metadata(path) {
            Ok(metadata) => metadata,
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(None),
            Err(error) => return Err(error.into()),
        };
        ensure!(
            before.is_file(),
            "Expected a regular runtime library without symlinks"
        );
        let file = fs::File::open(path)?;
        let opened = file.metadata()?;
        ensure!(opened.is_file(), "Expected a regular runtime library");
        #[cfg(unix)]
        {
            use std::os::unix::fs::MetadataExt;
            let after = fs::symlink_metadata(path)?;
            ensure!(
                after.is_file()
                    && before.dev() == opened.dev()
                    && before.ino() == opened.ino()
                    && after.dev() == opened.dev()
                    && after.ino() == opened.ino(),
                "Runtime library was replaced while opening it"
            );
        }
        Ok(Some(file))
    }

    fn regular_file(path: &Path) -> bool {
        fs::symlink_metadata(path).is_ok_and(|metadata| metadata.is_file())
    }

    pub(super) fn stage_requested(
        root: &Path,
        directory: &Path,
        slots: usize,
        budget: &mut u64,
        requirements: &BTreeSet<String>,
        data: &str,
    ) -> Result<Vec<PathBuf>> {
        if requirements.is_empty() {
            return Ok(Vec::new());
        }
        ensure!(
            module_budget_fits(requirements, data, true),
            "Too many requested platform modules"
        );
        let libraries = catalog(data)?;
        let mut modules = BTreeSet::new();
        for requirement in requirements {
            let name = module_name(requirement).context("Expected a platform module identity")?;
            ensure!(
                libraries
                    .iter()
                    .any(|lib| provides_module(lib.family, name)),
                "Unregistered platform module: {requirement}"
            );
            modules.insert(name);
        }
        // Walk the catalog once, preserving classpath order and charging shared JARs only once.
        let selected: Vec<_> = libraries
            .iter()
            .filter(|lib| modules.iter().any(|name| provides_module(lib.family, name)))
            .collect();
        ensure!(
            selected.len() <= slots,
            "Requested platform modules exceed the classpath limit"
        );
        for library in &selected {
            ensure!(
                regular_file(&root.join(&library.file)),
                "Missing local artifact {} for {}",
                library.file,
                library.family.trim_start_matches(ON_DEMAND)
            );
        }

        // Publish the directory only after every artifact has passed the shared digest and size checks.
        let staged = tempfile::Builder::new()
            .prefix("platform-runtime-")
            .tempdir_in(directory)?;
        let mut remaining = *budget;
        for library in &selected {
            let bytes = stage_bounded_library(
                &root.join(&library.file),
                &staged.path().join(&library.file),
                library.digest,
                LIBRARY_LIMIT,
                remaining,
            )
            .with_context(|| format!("Invalid requested platform runtime: {}", library.file))?;
            remaining -= bytes;
        }
        let staged = staged.keep();
        *budget = remaining;
        Ok(selected
            .into_iter()
            .map(|library| staged.join(&library.file))
            .collect())
    }

    // Exclude the whole private fallback when a distribution already supplies
    // the same Maven artifact. Class-by-class fallback can mix incompatible
    // releases. Ignore ambiguous shaded archives and never unpack metadata.
    fn provided_artifacts(jars: &[PathBuf], libraries: &[Library<'_>]) -> BTreeSet<String> {
        let markers: Vec<_> = libraries
            .iter()
            .filter(|lib| lib.family == "plugin")
            .map(|lib| {
                (
                    format!(
                        "META-INF/maven/{}/{}/pom.properties",
                        lib.group.replace('/', "."),
                        lib.artifact
                    ),
                    lib.artifact,
                )
            })
            .collect();
        let mut provided = BTreeSet::new();
        for path in jars {
            let Ok(file) = fs::File::open(path) else {
                continue;
            };
            let Ok(archive) = zip::ZipArchive::new(file) else {
                continue;
            };
            let mut names = archive.file_names().filter(|name| {
                name.starts_with("META-INF/maven/") && name.ends_with("/pom.properties")
            });
            let Some(name) = names.next() else { continue };
            if names.next().is_some() {
                continue;
            }
            if let Some((_, artifact)) = markers.iter().find(|(marker, _)| marker == name)
                && archive.file_names().any(|entry| {
                    entry.ends_with(".class")
                        && !entry.starts_with("META-INF/")
                        && entry != "module-info.class"
                })
            {
                provided.insert((*artifact).to_owned());
            }
        }
        provided
    }

    #[cfg(test)]
    fn stage_catalog(
        root: &Path,
        directory: &Path,
        slots: Option<usize>,
        data: &str,
        allow_jna: bool,
    ) -> Result<Vec<PathBuf>> {
        stage_selected(root, directory, slots, data, allow_jna, &[])
    }

    fn stage_selected(
        root: &Path,
        directory: &Path,
        slots: Option<usize>,
        data: &str,
        allow_jna: bool,
        jars: &[PathBuf],
    ) -> Result<Vec<PathBuf>> {
        let libraries = catalog(data)?;
        let present = |library: &Library| root.join(&library.file).is_file();
        let mut selected = Vec::new();
        if let Some(slots) = slots {
            let provided = provided_artifacts(jars, &libraries);
            // Private fallbacks must follow plugin archives. Never truncate a related set of JARs.
            selected.extend(
                libraries
                    .iter()
                    .filter(|lib| {
                        lib.family == "plugin" && !provided.contains(lib.artifact) && present(lib)
                    })
                    .take(slots),
            );
            let mut seen = std::collections::HashSet::new();
            for library in &libraries {
                let family = library.family;
                if matches!(family, "base" | "desktop" | "plugin" | "reflect")
                    || family.starts_with(ON_DEMAND)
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
                    && !provided.contains("snakeyaml")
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
            // Only fill remaining private slots with complete, already cached library groups.
            // These fallbacks do not advertise platform capabilities to plugin descriptors.
            if selected.len() < slots
                && !jars.is_empty()
                && libraries.iter().any(|lib| {
                    lib.family.starts_with("on-demand:intellij.libraries.") && present(lib)
                })
                && let Some(groups) = automatic::detect(jars)
            {
                for name in groups {
                    let group: Vec<_> = libraries
                        .iter()
                        .filter(|lib| provides_module(lib.family, name))
                        .filter(|lib| !selected.iter().any(|old| old.file == lib.file))
                        .collect();
                    if group.len() <= slots - selected.len() && group.iter().all(|lib| present(lib))
                    {
                        selected.extend(group);
                    }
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

    fn stage_library(source: &Path, destination: &Path, expected: &str) -> Result<u64> {
        stage_bounded_library(source, destination, expected, LIBRARY_LIMIT, u64::MAX)
    }

    fn stage_bounded_library(
        source: &Path,
        destination: &Path,
        expected: &str,
        maximum: u64,
        budget: u64,
    ) -> Result<u64> {
        use sha2::{Digest, Sha256};
        let input = open_regular_library(source)?.context("Missing runtime library")?;
        let meta = input.metadata()?;
        ensure!(meta.is_file(), "Expected a regular runtime library");
        ensure!(
            meta.len() <= maximum,
            "Runtime library exceeds {} MiB",
            maximum / 1024 / 1024
        );
        ensure!(
            meta.len() <= budget,
            "Platform modules exceed the plugin library budget"
        );
        let limit = maximum.min(budget);
        let mut input = input.take(limit + 1);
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
            ensure!(
                input.limit() > 0,
                "Runtime library grew beyond the staging budget"
            );
            digest.update(&buffer[..count]);
            staged.write_all(&buffer[..count])?;
        }
        ensure!(
            format!("{:x}", digest.finalize()) == expected,
            "Runtime library checksum mismatch"
        );
        let bytes = limit + 1 - input.limit();
        staged.persist_noclobber(destination)?;
        Ok(bytes)
    }

    #[cfg(test)]
    mod tests {
        use super::*;
        #[test]
        fn platform_library_requires_the_pinned_digest() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            // The archive may be larger than any other library.
            let mut payload = vec![7u8; LIBRARY_LIMIT as usize + 1];
            let mut archive = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
            archive.start_file(
                "META-INF/potpourri/libraries",
                zip::write::FileOptions::default(),
            )?;
            archive.write_all(b"fixture-1.jar\n")?;
            payload.extend(archive.finish()?.into_inner());
            let pin = format!("{:x}", Sha256::digest(&payload));
            let data = format!(
                "test\tfixture\t1\t{:x}\ton-demand:test.library",
                Sha256::digest(b"library")
            );
            let stage = |digest: &str| {
                let directory = tempfile::tempdir().unwrap();
                stage_platform(root.path(), directory.path(), digest, &data)
                    .into_iter()
                    .map(|copy| fs::read(copy).unwrap())
                    .collect::<Vec<_>>()
            };
            assert!(stage(&pin).is_empty(), "A missing library is not an error");
            fs::write(root.path().join(PLATFORM_FILE), &payload)?;
            assert!(stage("").is_empty(), "An unpinned bridge cannot load it");
            assert!(stage(&pin).is_empty(), "Its dependency is missing");
            fs::write(root.path().join("fixture-1.jar"), b"other")?;
            assert!(
                stage(&pin).is_empty(),
                "Its dependency is not the pinned one"
            );
            fs::write(root.path().join("fixture-1.jar"), b"library")?;
            assert_eq!(stage(&pin), [payload.clone(), b"library".to_vec()]);
            fs::write(root.path().join(PLATFORM_FILE), b"stale")?;
            assert!(stage(&pin).is_empty());
            Ok(())
        }

        #[test]
        fn automatic_library_routes_respect_ownership_slots_and_integrity() -> Result<()> {
            use sha2::{Digest, Sha256};
            use zip::{ZipWriter, write::FileOptions};
            let root = tempfile::tempdir()?;
            let payload = b"catalog";
            let pin = format!("{:x}", Sha256::digest(payload));
            let data = format!("fixture\tstream\t1\t{pin}\ton-demand:intellij.libraries.stream");
            let cached = root.path().join("stream-1.jar");
            fs::write(&cached, payload)?;
            for (reference, bundled, slots, expected) in [
                (true, false, 1, true),
                (false, false, 1, false),
                (true, true, 1, false),
                (true, false, 0, false),
            ] {
                let destination = tempfile::tempdir()?;
                let jar = destination.path().join("plugin.jar");
                let mut out = ZipWriter::new(fs::File::create(&jar)?);
                out.start_file("plugin/Consumer.class", FileOptions::default())?;
                let name = b"one/util/streamex/StreamEx";
                out.write_all(&[
                    0xca,
                    0xfe,
                    0xba,
                    0xbe,
                    0,
                    0,
                    0,
                    61,
                    0,
                    3,
                    if reference { 7 } else { 8 },
                    0,
                    2,
                    1,
                    0,
                    name.len() as u8,
                ])?;
                out.write_all(name)?;
                out.write_all(&[0; 14])?;
                if bundled {
                    out.start_file("one/util/streamex/Other.class", FileOptions::default())?;
                }
                out.finish()?;
                let select = || {
                    stage_selected(
                        root.path(),
                        destination.path(),
                        Some(slots),
                        &data,
                        false,
                        std::slice::from_ref(&jar),
                    )
                };
                let selected = select()?;
                assert_eq!(selected.len(), usize::from(expected));
                if expected {
                    assert_eq!(fs::read(&selected[0])?, payload);
                    fs::remove_file(&selected[0])?;
                    fs::write(&cached, b"wrong")?;
                    assert!(select().is_err());
                    assert!(!selected[0].exists());
                    fs::write(&cached, payload)?;
                }
            }
            Ok(())
        }

        #[test]
        #[ignore = "Requires local plugin archives and verified catalog cache"]
        fn replay_automatic_libraries() -> Result<()> {
            let inputs = fs::read_to_string(std::env::var("POTPOURRI_AUTO_ARCHIVES")?)?;
            let root = PathBuf::from(std::env::var("POTPOURRI_AUTO_CACHE")?);
            let mut hits = 0;
            for archive in inputs.lines() {
                let destination = tempfile::tempdir()?;
                let mut budget = crate::bridge::MAX_PLUGIN_LIBRARIES_TOTAL;
                let jars = crate::bridge::stage_libraries(
                    fs::File::open(archive)?,
                    destination.path(),
                    &mut budget,
                    128,
                )?;
                let start = std::time::Instant::now();
                let selected = stage_selected(
                    &root,
                    destination.path(),
                    Some(128 - jars.len()),
                    CATALOG,
                    false,
                    &jars,
                )?;
                if !selected.is_empty() {
                    hits += 1;
                }
                println!(
                    "ROUTE\t{archive}\t{}\t{:?}",
                    start.elapsed().as_millis(),
                    selected
                        .iter()
                        .map(|p| p.file_name().unwrap())
                        .collect::<Vec<_>>()
                );
            }
            assert!(hits > 0);
            Ok(())
        }

        #[test]
        fn private_fallbacks_respect_bundled_artifacts_before_slot_selection() -> Result<()> {
            use sha2::{Digest, Sha256};
            use zip::{ZipWriter, write::FileOptions};
            let root = tempfile::tempdir()?;
            let payload = b"catalog";
            let pin = format!("{:x}", Sha256::digest(payload));
            let data = format!(
                "org/example\tcore\t2\t{pin}\tplugin\norg/example\tother\t1\t{pin}\tplugin"
            );
            for file in ["core-2.jar", "other-1.jar"] {
                fs::write(root.path().join(file), payload)?;
            }
            for (group, shaded, expected) in [
                ("org.example", false, "other-1.jar"),
                ("another", false, "core-2.jar"),
                ("org.example", true, "core-2.jar"),
            ] {
                let destination = tempfile::tempdir()?;
                let jar = destination.path().join("plugin-0.jar");
                let mut out = ZipWriter::new(fs::File::create(&jar)?);
                out.start_file(
                    format!("META-INF/maven/{group}/core/pom.properties"),
                    FileOptions::default(),
                )?;
                out.start_file("example/Type.class", FileOptions::default())?;
                if shaded {
                    out.start_file("META-INF/maven/a/b/pom.properties", FileOptions::default())?;
                }
                out.finish()?;
                let selected = stage_selected(
                    root.path(),
                    destination.path(),
                    Some(1),
                    &data,
                    false,
                    &[jar],
                )?;
                assert_eq!(selected, [destination.path().join(expected)]);
            }
            Ok(())
        }

        #[test]
        fn native_preflight_checks_full_groups_without_staging_artifacts() -> Result<()> {
            use sha2::{Digest, Sha256};

            let root = tempfile::tempdir()?;
            let payload = b"pinned fixture";
            let pin = format!("{:x}", Sha256::digest(payload));
            let families = [
                "base",
                "desktop",
                "jackson",
                "plugin",
                "jna",
                "on-demand:fixture.api,fixture.peer",
            ];
            let data = families
                .iter()
                .enumerate()
                .map(|(index, family)| format!("test\tartifact-{index}\t1\t{pin}\t{family}"))
                .collect::<Vec<_>>()
                .join("\n");
            let file = |index| root.path().join(format!("artifact-{index}-1.jar"));
            let verify = |services| tool_window_libraries(Some(root.path()), services, &data);
            assert!(!verify(false)?);
            for index in 0..4 {
                fs::write(file(index), payload)?;
            }
            assert!(verify(false)? && verify(true)?);
            fs::write(file(2), b"wrong bytes")?;
            assert!(verify(false)? && !verify(true)?);
            fs::write(file(2), payload)?;
            assert!(!check_module(
                Some(root.path()),
                "module:fixture.api",
                &data
            )?);
            fs::write(file(5), payload)?;
            assert!(check_module(
                Some(root.path()),
                "module:fixture.api",
                &data
            )?);
            assert!(check_module(Some(root.path()), "module:unknown", &data).is_err());
            assert!(verify(true)?);
            assert!(
                tool_window_libraries(Some(root.path()), true, &data.replace(&pin, "")).is_err()
            );
            assert!(!tool_window_libraries(None, true, &data)?);

            #[cfg(unix)]
            {
                fs::remove_file(file(2))?;
                std::os::unix::fs::symlink(file(1), file(2))?;
                assert!(verify(true).is_err());
                fs::remove_file(file(5))?;
                std::os::unix::fs::symlink(file(1), file(5))?;
                assert!(check_module(Some(root.path()), "module:fixture.api", &data).is_err());
            }
            assert_eq!(fs::read_dir(root.path())?.count(), 5);
            Ok(())
        }

        #[test]
        fn requested_platform_modules_are_private_pinned_and_all_or_nothing() -> Result<()> {
            use sha2::{Digest, Sha256};
            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let group = "test.platform.cache";
            let data = [
                ("fixture-api", b"api".as_slice()),
                ("fixture-support", b"support".as_slice()),
            ]
            .iter()
            .map(|(artifact, bytes)| {
                format!(
                    "test\t{artifact}\t1.2\t{:x}\ton-demand:{group}",
                    Sha256::digest(bytes)
                )
            })
            .collect::<Vec<_>>()
            .join("\n");
            let module = format!("module:{group}");
            let requested = BTreeSet::from([module.clone()]);
            let stage = |slots, budget: &mut u64, modules: &BTreeSet<String>| {
                stage_requested(
                    root.path(),
                    destination.path(),
                    slots,
                    budget,
                    modules,
                    &data,
                )
            };
            let cached = || module_cached(root.path(), &module, &data);
            let api = root.path().join("fixture-api-1.2.jar");
            let support = root.path().join("fixture-support-1.2.jar");
            fs::write(&api, b"api")?;
            fs::write(root.path().join("fixture-support-2.0.jar"), b"support")?;
            assert!(!cached()?);
            let mut budget = 10;
            assert!(
                stage(8, &mut budget, &requested)
                    .unwrap_err()
                    .to_string()
                    .contains("Missing local artifact fixture-support-1.2.jar")
            );
            assert!(stage(8, &mut budget, &BTreeSet::from([format!("{module}@2.0")])).is_err());

            fs::write(&support, b"changed")?;
            assert!(!cached()?);
            assert!(stage_catalog(root.path(), destination.path(), None, &data, false)?.is_empty());
            assert!(
                stage_catalog(root.path(), destination.path(), Some(8), &data, false)?.is_empty()
            );
            assert!(stage(8, &mut budget, &BTreeSet::new())?.is_empty());
            assert!(
                format!("{:#}", stage(8, &mut budget, &requested).unwrap_err())
                    .contains("checksum mismatch")
            );
            assert_eq!(fs::read_dir(destination.path())?.count(), 0);
            assert_eq!(budget, 10);

            fs::write(&support, b"support")?;
            assert!(
                stage(1, &mut budget, &requested)
                    .unwrap_err()
                    .to_string()
                    .contains("classpath limit")
            );
            let mut tight = 9;
            assert!(
                format!("{:#}", stage(8, &mut tight, &requested).unwrap_err())
                    .contains("plugin library budget")
            );
            assert_eq!(tight, 9);
            assert_eq!(fs::read_dir(destination.path())?.count(), 0);
            let paths = stage(2, &mut budget, &requested)?;
            assert_eq!(budget, 0);
            assert_eq!(paths.len(), 2);
            assert!(
                paths
                    .iter()
                    .all(|path| path.starts_with(destination.path()))
            );
            assert_eq!(fs::read(&paths[0])?, b"api");
            assert_eq!(fs::read(&paths[1])?, b"support");
            Ok(())
        }

        #[test]
        fn shared_platform_libraries_use_one_slot_and_one_copy() -> Result<()> {
            use sha2::{Digest, Sha256};

            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let data = [
                ("both", "api,editor"),
                ("helper", "editor"),
                ("unused", "editor.extras"),
            ]
            .into_iter()
            .map(|(artifact, names)| {
                format!(
                    "test\t{artifact}\t1\t{:x}\ton-demand:{names}",
                    Sha256::digest(artifact.as_bytes())
                )
            })
            .collect::<Vec<_>>()
            .join("\n");
            let requirements = BTreeSet::from(["module:api".into(), "module:editor".into()]);
            let mut budget = 10;
            fs::write(root.path().join("both-1.jar"), b"both")?;
            assert!(module_cached(root.path(), "module:api", &data)?);
            assert!(!module_cached(root.path(), "module:editor", &data)?);
            assert!(!module_cached(root.path(), "module:api,editor", &data)?);
            fs::write(root.path().join("helper-1.jar"), b"helper")?;
            let stage = |slots, budget: &mut u64| {
                stage_requested(
                    root.path(),
                    destination.path(),
                    slots,
                    budget,
                    &requirements,
                    &data,
                )
            };
            assert!(stage(1, &mut budget).is_err());
            assert_eq!(budget, 10);
            let files = stage(2, &mut budget)?;
            assert_eq!(budget, 0);
            assert_eq!(files.len(), 2);
            assert_eq!(fs::read(&files[0])?, b"both");
            assert_eq!(fs::read(&files[1])?, b"helper");
            assert!(
                stage_catalog(root.path(), destination.path(), Some(8), &data, false)?.is_empty()
            );
            Ok(())
        }

        #[test]
        fn html_parser_shares_only_the_nullness_annotations_with_caffeine() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            let modules = |name| {
                libraries
                    .iter()
                    .filter(|lib| provides_module(lib.family, name))
                    .map(|lib| lib.artifact)
                    .collect::<BTreeSet<_>>()
            };
            let html = modules("intellij.libraries.jsoup");
            let cache = modules("intellij.libraries.caffeine");
            assert_eq!(html, BTreeSet::from(["jsoup", "jspecify"]));
            assert_eq!(
                html.intersection(&cache).copied().collect::<Vec<_>>(),
                ["jspecify"]
            );
            Ok(())
        }

        #[test]
        fn sdk_utility_modules_use_separate_pinned_artifacts() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            for (module, file) in [
                (
                    "intellij.libraries.fastutil",
                    "intellij-deps-fastutil-8.5.18-jb1.jar",
                ),
                ("intellij.platform.jps.model", "jps-model-263.8311.30.jar"),
                ("intellij.libraries.stream", "streamex-0.8.4.jar"),
                ("intellij.libraries.xz", "xz-1.10.jar"),
                (
                    "intellij.libraries.kotlinx.serialization.json",
                    "kotlinx-serialization-json-jvm-1.9.0.jar",
                ),
                (
                    "intellij.libraries.kotlinx.datetime",
                    "kotlinx-datetime-jvm-0.6.2.jar",
                ),
            ] {
                let selected = libraries
                    .iter()
                    .filter(|lib| provides_module(lib.family, module))
                    .map(|lib| lib.file.as_str())
                    .collect::<Vec<_>>();
                assert_eq!(selected, [file]);
                assert!(registered_platform_module(&format!("module:{module}")));
                assert!(!registered_platform_module(&format!(
                    "module:{module}.impl"
                )));
            }
            Ok(())
        }

        #[test]
        fn markdown_library_is_requested_by_module_only() -> Result<()> {
            let module = "intellij.libraries.markdown";
            let jars = catalog(CATALOG)?
                .into_iter()
                .filter(|lib| provides_module(lib.family, module))
                .collect::<Vec<_>>();
            assert_eq!(jars.len(), 1);
            assert_eq!(jars[0].file, "markdown-jvm-0.7.16.jar");
            assert!(registered_platform_module(
                "module:intellij.libraries.markdown"
            ));
            assert!(!registered_platform_module("module:intellij.markdown"));
            assert!(!registered_platform_module(
                "module:intellij.libraries.markdown.extra"
            ));
            Ok(())
        }

        #[test]
        fn syntax_modules_resolve_their_pinned_dependencies() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            for (name, count) in [
                ("intellij.platform.syntax", 2),
                ("intellij.platform.syntax.i18n", 1),
                ("intellij.platform.syntax.extensions", 3),
                ("intellij.platform.syntax.util", 6),
                ("intellij.platform.syntax.psi", 7),
            ] {
                assert!(registered_platform_module(&format!("module:{name}")));
                assert_eq!(
                    libraries
                        .iter()
                        .filter(|lib| provides_module(lib.family, name))
                        .count(),
                    count
                );
            }
            let syntax = libraries
                .iter()
                .filter(|lib| provides_module(lib.family, "intellij.platform.syntax.psi"));
            for library in syntax {
                assert!(library.file.ends_with("-263.8311.30.jar"));
            }
            assert!(!registered_platform_module(
                "module:intellij.platform.syntax.unknown"
            ));
            Ok(())
        }

        #[cfg(unix)]
        #[test]
        fn requested_platform_cache_rejects_symbolic_artifacts() -> Result<()> {
            use sha2::{Digest, Sha256};

            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let payload = b"api";
            let data = format!(
                "test\tfixture\t1\t{:x}\ton-demand:test.platform.cache",
                Sha256::digest(payload)
            );
            let actual = root.path().join("original.jar");
            let cached = root.path().join("fixture-1.jar");
            fs::write(&cached, payload)?;
            assert!(module_cached(
                root.path(),
                "module:test.platform.cache",
                &data
            )?);
            assert!(
                module_cached(
                    root.path(),
                    "module:test.platform.cache",
                    "test\tfixture\t1\tdeadbeef\ton-demand:test.platform.cache"
                )
                .is_err()
            );
            fs::rename(&cached, &actual)?;
            std::os::unix::fs::symlink(&actual, &cached)?;
            assert!(!module_cached(
                root.path(),
                "module:test.platform.cache",
                &data
            )?);
            let mut budget = 100;
            let modules = BTreeSet::from(["module:test.platform.cache".to_owned()]);
            assert!(
                stage_requested(
                    root.path(),
                    destination.path(),
                    8,
                    &mut budget,
                    &modules,
                    &data
                )
                .is_err()
            );
            assert_eq!(fs::read_dir(destination.path())?.count(), 0);
            Ok(())
        }

        #[test]
        fn optional_guava_requires_verified_support() -> Result<()> {
            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            let stage = || stage(root.path(), destination.path(), None, &[]);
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
                assert!(
                    lib.family.strip_prefix(ON_DEMAND).is_some_and(|names| {
                        let mut seen = std::collections::HashSet::new();
                        names.split(',').all(|module| {
                            seen.insert(module)
                                && module.split('.').all(|segment| {
                                    !segment.is_empty()
                                        && segment.bytes().all(|byte| {
                                            byte.is_ascii_alphanumeric()
                                                || matches!(byte, b'-' | b'_')
                                        })
                                })
                        })
                    }) || matches!(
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
                            | "sqlite-jdbc"
                    )
                );
            }
            Ok(())
        }

        #[test]
        fn optional_runtime_groups_remain_private_and_require_every_library() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            for group in ["ktor", "sqlite-jdbc"] {
                let root = tempfile::tempdir()?;
                let destination = tempfile::tempdir()?;
                let library = libraries.iter().find(|lib| lib.family == group).unwrap();
                assert!(stage(root.path(), destination.path(), Some(128), &[])?.is_empty());
                fs::write(root.path().join(&library.file), b"incomplete")?;
                assert!(stage(root.path(), destination.path(), None, &[])?.is_empty());
                let failure = stage(root.path(), destination.path(), Some(128), &[]).unwrap_err();
                assert!(
                    failure
                        .to_string()
                        .contains(&format!("Incomplete {group} runtime"))
                );
            }
            Ok(())
        }

        #[test]
        fn cloud_libraries_are_selected_only_by_registered_modules() -> Result<()> {
            let libraries = catalog(CATALOG)?;
            let root = tempfile::tempdir()?;
            let destination = tempfile::tempdir()?;
            for (name, count) in [
                ("intellij.platform.util.coroutines", 2),
                ("intellij.platform.remoteServers", 5),
                ("intellij.platform.clouds", 7),
            ] {
                let selected: Vec<_> = libraries
                    .iter()
                    .filter(|lib| provides_module(lib.family, name))
                    .collect();
                assert_eq!(selected.len(), count);
                for lib in selected {
                    fs::write(root.path().join(&lib.file), b"unrequested")?;
                }
                assert!(stage(root.path(), destination.path(), None, &[])?.is_empty());
                assert!(stage(root.path(), destination.path(), Some(128), &[])?.is_empty());
                assert!(!module_cached(
                    root.path(),
                    &format!("module:{name}"),
                    CATALOG
                )?);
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
                assert!(stage(root.path(), destination.path(), None, &[])?.is_empty());
                let result = stage(root.path(), destination.path(), Some(128), &[]);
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
