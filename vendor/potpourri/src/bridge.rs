//! Single-use JVM worker for a transactional subset of the IntelliJ action API.
pub(crate) mod archive_layout;
mod dialogs;
use super::{DESCRIPTOR, MIB, resource};
use anyhow::{Context, Result, bail, ensure};
use roxmltree::Document;
use std::{
    collections::{HashMap, HashSet},
    fs,
    io::{self, Cursor, Read, Seek, Write},
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::{
        OnceLock,
        atomic::{AtomicBool, Ordering},
    },
};
use zip::ZipArchive;

mod runtime;

#[derive(Clone)]
pub enum ActionPrompt {
    Confirm(String),
    Files(FilePrompt),
    Choice(ChoicePrompt),
}

pub enum ActionAnswer {
    Confirm(bool),
    Files(Option<FileSelection>),
    Choice { ticket: u32, index: Option<usize> },
}

#[derive(Clone)]
pub struct ChoicePrompt {
    pub ticket: u32,
    pub title: String,
    pub options: Vec<String>,
}

#[derive(Clone)]
pub struct FilePrompt {
    pub title: String,
    pub files: bool,
    pub directories: bool,
    pub multiple: bool,
    pub options: Vec<FilePromptOption>,
}

#[derive(Clone)]
pub struct FilePromptOption {
    pub label: String,
    pub checked: bool,
}

pub struct FileSelection {
    pub paths: Vec<PathBuf>,
    pub options: Vec<bool>,
    pub roots: Vec<PathBuf>,
}

const HOST: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/java.jar"));
const DEMO: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/demo.jar"));
static BUSY: AtomicBool = AtomicBool::new(false);
pub const MAX_TEXT: usize = 1024 * 1024;
/// Host identity and the baseline against which its bridge was qualified.
#[derive(Clone, Copy, PartialEq, Eq)]
pub struct HostMetadata {
    pub name: &'static str,
    pub product_code: &'static str,
    pub version: &'static str,
    pub compatibility_build: &'static str,
}

static HOST_METADATA: OnceLock<HostMetadata> = OnceLock::new();

/// Set metadata before starting any bridge workers.
pub fn configure_host_metadata(metadata: HostMetadata) -> Result<()> {
    ensure!(
        HOST_METADATA.get_or_init(|| metadata) == &metadata,
        "Bridge host metadata was already configured"
    );
    Ok(())
}

fn apply_host_metadata(command: &mut Command) {
    if let Some(info) = HOST_METADATA.get() {
        command.args([
            format!("-Dpotpourri.host.name={}", info.name),
            format!("-Dpotpourri.host.product={}", info.product_code),
            format!("-Dpotpourri.host.version={}", info.version),
            format!(
                "-Dpotpourri.host.compatibility-build={}",
                info.compatibility_build
            ),
        ]);
    } else {
        command.arg(concat!(
            "-Dpotpourri.host.version=",
            env!("CARGO_PKG_VERSION")
        ));
    }
}

// Prefer the native Java 25 runtime for plugin bytecode without changing other projects.
fn worker_command() -> Command {
    #[cfg(target_os = "macos")]
    let mut command = {
        use std::{path::PathBuf, sync::OnceLock};
        static HOME: OnceLock<Option<PathBuf>> = OnceLock::new();
        let home = HOME.get_or_init(|| {
            let result = Command::new("/usr/libexec/java_home")
                .args([
                    "-F",
                    "-v",
                    "25",
                    "-a",
                    if cfg!(target_arch = "aarch64") {
                        "arm64"
                    } else {
                        "x86_64"
                    },
                ])
                .output()
                .ok()?;
            if !result.status.success() {
                return None;
            }
            let path = PathBuf::from(std::str::from_utf8(&result.stdout).ok()?.trim());
            (path.is_absolute() && path.join("bin/java").is_file()).then_some(path)
        });
        if let Some(home) = home {
            let mut java = Command::new(home.join("bin/java"));
            java.env("JAVA_HOME", home);
            java
        } else {
            Command::new("/usr/bin/java")
        }
    };
    #[cfg(not(target_os = "macos"))]
    let mut command = Command::new("java");
    command
        .args(OPTIONS)
        .env_remove("JAVA_TOOL_OPTIONS")
        .env_remove("_JAVA_OPTIONS")
        .env_remove("JDK_JAVA_OPTIONS");
    apply_host_metadata(&mut command);
    command
}

#[cfg(all(test, target_os = "macos"))]
#[test]
#[ignore = "Requires an installed Java 25 runtime"]
fn prefers_java_25() {
    let output = worker_command().arg("-version").output().unwrap();
    let version = String::from_utf8_lossy(&output.stderr);
    assert!(
        output.status.success() && version.contains("version \"25."),
        "{version}"
    );
}

const OPTIONS: &[&str] = &[
    "-Xms4m",
    "-Xmx48m",
    "-Xss512k",
    "-XX:+UseSerialGC",
    "-XX:ActiveProcessorCount=2",
    "-XX:TieredStopAtLevel=1",
    "-XX:ReservedCodeCacheSize=16m",
    "-XX:MaxMetaspaceSize=48m",
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum NativeAction {
    Upper,
    Lower,
    Invert,
    Snake,
    Kebab,
    Pascal,
    Camel,
    ReverseLines,
    UniqueLines,
}

impl NativeAction {
    fn resolve(plugin: &str, id: &str) -> Option<(Self, &'static str)> {
        if plugin != "String Manipulation" {
            return None;
        }
        Some(match id {
            "osmedile.intellij.stringmanip.ToUpperCaseAction" => (Self::Upper, "To UPPER CASE"),
            "osmedile.intellij.stringmanip.ToLowerCaseAction" => (Self::Lower, "To lower case"),
            "osmedile.intellij.stringmanip.SwapCaseAction" => (Self::Invert, "Invert case"),
            "StringManipulation.ToSnakeCase" => (Self::Snake, "To snake_case"),
            "StringManipulation.ToKebabCase" => (Self::Kebab, "To kebab-case"),
            "StringManipulation.ToPascalCase" => (Self::Pascal, "To PascalCase"),
            "StringManipulation.ToCamelCase" => (Self::Camel, "To camelCase"),
            "StringManipulation.ReverseAction" => (Self::ReverseLines, "Reverse lines"),
            "StringManipulation.RemoveDuplicateLines" => {
                (Self::UniqueLines, "Remove duplicate lines")
            }
            _ => return None,
        })
    }
}

pub struct Plugin {
    directory: tempfile::TempDir,
    jars: Vec<PathBuf>,
    primary_libraries: usize,
    plugin_id: String,
    bindings: Vec<(String, String)>,
    ids: Vec<String>,
    pub labels: Vec<String>,
    pub native: Vec<Option<NativeAction>>,
    pub actions: Vec<String>,
}

/// Read-only action discovery. Dependency archives and platform libraries are
/// staged only when the host commits to running a Java action.
pub struct ActionPlan {
    plugin: Plugin,
    dependencies: windows::WindowDependencies,
    budget: u64,
}

impl ActionPlan {
    pub fn plugin(&self) -> &Plugin {
        &self.plugin
    }

    pub fn dependencies(&self) -> &windows::WindowDependencies {
        &self.dependencies
    }

    pub fn stage(self) -> Result<Plugin> {
        self.plugin
            .stage_dependencies(&self.dependencies, self.budget)
    }
}

pub struct Snapshot {
    data: Vec<u8>,
    count_position: usize,
    count: u32,
}

fn string(data: &mut Vec<u8>, value: &str) {
    data.extend((value.len() as u32).to_be_bytes());
    data.extend(value.as_bytes());
}

impl Snapshot {
    pub fn new(project: &str, file: &str, text: &str, caret_utf16: usize) -> Result<Self> {
        Self::with_editor(project, file, None, text, &[(caret_utf16, caret_utf16)], 0)
    }

    /// Selection pairs contain the anchor and active end in UTF-16 code units.
    /// No path means the editor has no local file (e.g. a new unsaved buffer).
    pub fn with_editor(
        project: &str,
        file: &str,
        local_path: Option<&Path>,
        text: &str,
        selections: &[(usize, usize)],
        primary: usize,
    ) -> Result<Self> {
        ensure!(
            text.len() <= MAX_TEXT && project.len() <= 4096 && file.len() <= 4096,
            "File exceeds the 1 MiB bridge limit"
        );
        let path = if let Some(path) = local_path {
            ensure!(
                path.is_absolute() && path.file_name().is_some(),
                "Expected an absolute local file path"
            );
            let path = path.to_str().context("File path is not UTF-8")?;
            ensure!(
                path.len() <= 16384 && !path.contains('\0'),
                "Invalid file path"
            );
            path
        } else {
            ""
        };
        ensure!(
            selections.len() <= 4096 && primary < selections.len(),
            "Invalid primary caret or selection count"
        );
        let mut endpoints: Vec<_> = selections.iter().flat_map(|&(a, b)| [a, b]).collect();
        endpoints.sort_unstable();
        let mut units = 0;
        let mut chars = text.chars();
        for endpoint in endpoints {
            while units < endpoint {
                units += chars.next().context("Caret outside document")?.len_utf16();
            }
            ensure!(units == endpoint, "Caret splits a surrogate pair");
        }
        let mut data = b"JZ\x00\x02".to_vec();
        string(&mut data, project);
        string(&mut data, path);
        data.extend((selections.len() as u32).to_be_bytes());
        data.extend((primary as u32).to_be_bytes());
        for &(anchor, head) in selections {
            data.extend((anchor as u32).to_be_bytes());
            data.extend((head as u32).to_be_bytes());
        }
        string(&mut data, file);
        string(&mut data, text);
        let count_position = data.len();
        data.extend(0u32.to_be_bytes());
        Ok(Self {
            data,
            count_position,
            count: 0,
        })
    }

    pub fn push(&mut self, parent: u32, start: usize, end: usize, kind: &str) -> Result<u32> {
        ensure!(
            parent <= self.count && start <= end && end <= MAX_TEXT,
            "Invalid syntax node"
        );
        ensure!(
            self.count < 50_000 && self.data.len() < 4 * 1024 * 1024 && kind.len() < 1024,
            "Syntax tree exceeds the bridge limit"
        );
        self.data.extend(parent.to_be_bytes());
        self.data.extend((start as u32).to_be_bytes());
        self.data.extend((end as u32).to_be_bytes());
        string(&mut self.data, kind);
        self.count += 1;
        Ok(self.count)
    }

    fn finish(mut self) -> Vec<u8> {
        self.data[self.count_position..self.count_position + 4]
            .copy_from_slice(&self.count.to_be_bytes());
        self.data
    }
}

pub struct Panel {
    pub title: String,
    pub rows: Vec<Row>,
}

pub enum Row {
    Label(String),
    Item(String),
    Separator,
}

pub struct ActionResult {
    pub panel: Option<Panel>,
    pub edit: Option<DocumentEdit>,
}

pub struct DocumentEdit {
    pub text: String,
    /// Anchor and head as UTF-8 byte offsets in the new text.
    pub selections: Vec<(usize, usize)>,
    pub primary: usize,
}

fn number(input: &mut Cursor<&[u8]>) -> Result<usize> {
    let mut bytes = [0; 4];
    input.read_exact(&mut bytes)?;
    Ok(u32::from_be_bytes(bytes) as usize)
}

fn read_edit(input: &mut Cursor<&[u8]>, text: String) -> Result<DocumentEdit> {
    let count = number(input)?;
    let primary = number(input)?;
    ensure!(
        (1..=4096).contains(&count) && primary < count && !text.contains('\r'),
        "Invalid edited document"
    );
    let mut endpoints = (0..count * 2)
        .map(|slot| Ok((number(input)?, slot)))
        .collect::<Result<Vec<_>>>()?;
    endpoints.sort_unstable();
    let mut offsets = vec![0; count * 2];
    let mut utf16 = 0;
    let mut chars = text.char_indices();
    let mut byte = 0;
    for (target, slot) in endpoints {
        while utf16 < target {
            let (start, ch) = chars.next().context("Caret outside edited document")?;
            utf16 += ch.len_utf16();
            byte = start + ch.len_utf8();
        }
        ensure!(utf16 == target, "Caret splits a surrogate pair");
        offsets[slot] = byte;
    }
    let selections = offsets
        .chunks_exact(2)
        .map(|pair| (pair[0], pair[1]))
        .collect();
    Ok(DocumentEdit {
        text,
        selections,
        primary,
    })
}

fn decode(bytes: &[u8], writable: bool) -> Result<ActionResult> {
    let mut edit = None;
    let mut input = Cursor::new(bytes);
    let mut title = None;
    let mut rows = Vec::new();
    loop {
        let mut kind = [0];
        input
            .read_exact(&mut kind)
            .context("Java stopped without completing the panel")?;
        if kind[0] == 255 {
            break;
        }
        ensure!(edit.is_none(), "Unexpected data after document edit");
        let size = number(&mut input)?;
        if kind[0] == 5 {
            ensure!(
                writable && size <= MAX_TEXT,
                "Unexpected or oversized document edit"
            );
        } else {
            ensure!(size <= 262144 && rows.len() < 512, "Invalid panel size");
        }
        let mut value = vec![0; size];
        input.read_exact(&mut value)?;
        let value = String::from_utf8(value)?;
        match kind[0] {
            0 if title.is_none() => title = Some(value),
            1 => rows.push(Row::Label(value)),
            2 => rows.push(Row::Item(value)),
            3 => rows.push(Row::Separator),
            5 => edit = Some(read_edit(&mut input, value)?),
            4 => bail!("Unsupported plugin action: {value}"),
            _ => bail!("Invalid Swing response"),
        }
    }
    ensure!(
        input.position() as usize == bytes.len(),
        "Trailing action data"
    );
    ensure!(
        title.is_some() || (writable && rows.is_empty()),
        "Missing dialog title"
    );
    Ok(ActionResult {
        panel: title.map(|title| Panel { title, rows }),
        edit,
    })
}

struct Reservation;
impl Drop for Reservation {
    fn drop(&mut self) {
        BUSY.store(false, Ordering::Release);
    }
}

mod action_file_types;
pub mod windows;

pub(crate) const MAX_PLUGIN_ARCHIVE: u64 = 128 * MIB;
const MAX_PLUGIN_LIBRARY: u64 = 128 * MIB;
pub(crate) const MAX_PLUGIN_LIBRARIES_TOTAL: u64 = 256 * MIB;

fn is_library(name: &str) -> bool {
    name.ends_with(".jar") && (name.starts_with("lib/") || name.contains("/lib/"))
}

fn library_names<R: Read + Seek>(archive: &ZipArchive<R>) -> Result<Vec<String>> {
    let names = archive
        .file_names()
        .filter(|name| is_library(name))
        .map(str::to_owned)
        .collect::<Vec<_>>();
    ensure!(names.len() <= 128, "Too many plugin libraries");
    Ok(names)
}

fn copy_bounded(mut input: impl Read, output: &mut impl Write, limit: u64) -> Result<u64> {
    let size = io::copy(&mut input.by_ref().take(limit), output)?;
    // Read through EOF for ZIP CRC validation, without writing past the limit.
    ensure!(
        input.read(&mut [0])? == 0,
        "Archive data exceeds size limit"
    );
    Ok(size)
}

pub(crate) fn stage_libraries(
    input: impl Read + Seek,
    directory: &Path,
    budget: &mut u64,
    slots: usize,
) -> Result<Vec<PathBuf>> {
    let mut outer = ZipArchive::new(input).context("Choose a plugin JAR or ZIP")?;
    ensure!(outer.len() <= 20000, "Too many archive entries");
    if outer.file_names().any(|name| name == DESCRIPTOR) {
        ensure!(slots > 0, "Too many plugin libraries");
        let mut input = outer.into_inner();
        input.rewind()?;
        let path = directory.join("plugin-0.jar");
        *budget -= copy_bounded(
            input,
            &mut fs::File::create_new(&path)?,
            MAX_PLUGIN_ARCHIVE.min(*budget),
        )
        .context("Staging plugin JAR")?;
        return Ok(vec![path]);
    }

    let names = library_names(&outer)?;
    ensure!(names.len() <= slots, "Too many plugin libraries");
    let mut remaining = *budget;
    for name in &names {
        let size = outer.by_name(name)?.size();
        ensure!(
            size <= MAX_PLUGIN_LIBRARY,
            "Plugin library exceeds 128 MiB: {name}"
        );
        ensure!(
            size <= remaining,
            "Plugin libraries exceed 256 MiB in total"
        );
        remaining -= size;
    }
    let mut jars = Vec::with_capacity(names.len());
    for (index, name) in names.iter().enumerate() {
        let entry = outer.by_name(name)?;
        let size = entry.size();
        let path = directory.join(format!("plugin-{index}.jar"));
        let written = copy_bounded(entry, &mut fs::File::create_new(&path)?, size)
            .with_context(|| format!("Staging plugin library: {name}"))?;
        ensure!(written == size, "Plugin library size mismatch: {name}");
        *budget -= written;
        jars.push(path);
    }
    Ok(jars)
}

fn read_module_descriptors(
    jars: &[PathBuf],
    mut names: HashSet<String>,
) -> Result<HashMap<String, Vec<u8>>> {
    let mut budget = 8 * MIB;
    let mut descriptors = HashMap::new();
    for path in jars {
        if names.is_empty() {
            break;
        }
        let mut archive = ZipArchive::new(fs::File::open(path)?)?;
        let found = archive
            .file_names()
            .filter_map(|name| names.take(name))
            .collect::<Vec<_>>();
        for name in found {
            let data = resource(&mut archive, &name, MIB, &mut budget)
                .with_context(|| format!("Reading module descriptor: {name}"))?;
            descriptors.insert(name, data);
        }
    }
    Ok(descriptors)
}

impl Plugin {
    pub fn load(path: Option<&Path>) -> Result<Self> {
        Self::load_with_dependencies(path, &windows::WindowDependencies::default())
    }

    pub fn load_with_dependencies(
        path: Option<&Path>,
        dependencies: &windows::WindowDependencies,
    ) -> Result<Self> {
        let (plugin, budget) = Self::read_archive(path, dependencies, true)?;
        plugin.stage_dependencies(dependencies, budget)
    }

    /// Keep a single immutable selection between the picker and consent.
    pub fn plan_actions(
        path: Option<&Path>,
        dependencies: windows::WindowDependencies,
    ) -> Result<ActionPlan> {
        let (plugin, budget) = Self::read_archive(path, &dependencies, true)?;
        Ok(ActionPlan {
            plugin,
            dependencies,
            budget,
        })
    }

    fn stage_dependencies(
        mut self,
        dependencies: &windows::WindowDependencies,
        mut budget: u64,
    ) -> Result<Self> {
        let providers = dependencies.stage_libraries(
            self.directory.path(),
            &mut budget,
            &mut self.jars,
            stage_libraries,
        )?;
        action_file_types::collect_providers(
            &self.jars,
            &providers,
            dependencies.available(),
            &mut self.bindings,
        )?;
        Ok(self)
    }

    /// Inspect bindings and actions without requiring a supported action entry point.
    pub fn inspect_archive(path: &Path) -> Result<Self> {
        Self::read_archive(Some(path), &windows::WindowDependencies::default(), false)
            .map(|(plugin, _)| plugin)
    }

    fn read_archive(
        path: Option<&Path>,
        dependencies: &windows::WindowDependencies,
        require_actions: bool,
    ) -> Result<(Self, u64)> {
        let directory = tempfile::Builder::new()
            .prefix("potpourri-action-")
            .tempdir()?;
        let mut library_budget = MAX_PLUGIN_LIBRARIES_TOTAL;
        let mut jars = if let Some(path) = path {
            let file = fs::File::open(path)?;
            let metadata = file.metadata()?;
            ensure!(metadata.is_file(), "Select a plugin ZIP or JAR");
            ensure!(
                metadata.len() <= MAX_PLUGIN_ARCHIVE,
                "Plugin archive exceeds 128 MiB"
            );
            stage_libraries(file, directory.path(), &mut library_budget, 128)?
        } else {
            stage_libraries(
                Cursor::new(DEMO),
                directory.path(),
                &mut library_budget,
                128,
            )?
        };
        let primary_libraries = jars.len();
        let mut descriptor = None;
        let mut entry_count = 0;
        let mut classes = HashSet::new();
        for (index, path) in jars.iter().enumerate() {
            let mut archive = ZipArchive::new(fs::File::open(path)?)?;
            entry_count += archive.len();
            ensure!(entry_count <= 100000, "Too many plugin entries");
            classes.extend(
                archive
                    .file_names()
                    .filter(|n| n.ends_with(".class") && n.len() <= 518)
                    .map(str::to_owned),
            );
            if archive.file_names().any(|n| n == DESCRIPTOR) {
                ensure!(
                    descriptor.is_none(),
                    "Multiple plugin descriptors in this package"
                );
                let mut budget = MIB;
                descriptor = Some((index, resource(&mut archive, DESCRIPTOR, MIB, &mut budget)?));
            }
        }
        let (main, xml) = descriptor.context("No plugin descriptor in archive")?;
        jars.swap(0, main);
        let document = Document::parse(std::str::from_utf8(&xml)?)?;
        ensure!(
            document.root_element().has_tag_name("idea-plugin"),
            "Expected an IntelliJ plugin"
        );
        let plugin = document
            .root_element()
            .children()
            .find(|n| n.has_tag_name("id"))
            .and_then(|n| n.text())
            .unwrap_or_default()
            .trim();
        ensure!(
            plugin.len() <= 512 && !plugin.chars().any(char::is_control),
            "Invalid plugin ID"
        );
        let plugin_id = plugin.to_owned();
        let mut entries = Vec::new();
        let mut ids = HashSet::new();
        let mut registry = crate::contributions::Registry::default();
        let mut file_types = action_file_types::ActionFileTypes::default();
        let mut add_actions = |document: &Document<'_>| -> Result<()> {
            registry.xml(document)?;
            file_types.collect(document, &classes)?;
            for action in document.descendants().filter(|n| {
                n.has_tag_name("action") && n.ancestors().any(|a| a.has_tag_name("actions"))
            }) {
                let Some(class) = action.attribute("class") else {
                    continue;
                };
                if class.len() > 512
                    || !class.split('.').all(|part| {
                        !part.is_empty()
                            && part
                                .chars()
                                .all(|c| c.is_alphanumeric() || c == '_' || c == '$')
                    })
                {
                    continue;
                }
                let file = format!("{}.class", class.replace('.', "/"));
                if !classes.contains(&file) {
                    continue;
                }
                let id = action.attribute("id").unwrap_or(class);
                let native = NativeAction::resolve(plugin, id);
                let label = native
                    .map(|(_, label)| label)
                    .or_else(|| action.attribute("text"))
                    .unwrap_or(id);
                if id.len() > 512
                    || id.chars().any(char::is_control)
                    || label.len() > 512
                    || label.chars().any(char::is_control)
                {
                    continue;
                }
                if !ids.insert(id.to_owned()) {
                    continue;
                }
                entries.push((
                    native.map(|(kind, _)| kind),
                    label.to_owned(),
                    class.to_owned(),
                    id.to_owned(),
                ));
                ensure!(entries.len() <= 1024, "Too many actions in one plugin");
            }
            Ok(())
        };
        add_actions(&document)?;

        let names = crate::contributions::content_declarations(&document)
            .map(|(_, name)| format!("{name}.xml"))
            .collect();
        let descriptors = read_module_descriptors(&jars, names)?;
        let (modules, provided) = crate::contributions::local_content_modules(
            &document,
            &descriptors,
            plugin,
            dependencies.available(),
        )?;
        let mut enabled_modules = Vec::new();
        for module in modules {
            if provided.contains(&format!("module:{}", module.name))
                && let Some(descriptor) = module.descriptor.as_ref()
            {
                add_actions(descriptor)?;
                if module.needs_activation_marker() {
                    enabled_modules.push(module.name);
                }
            }
        }
        let available = provided.union(dependencies.available()).cloned().collect();
        let mut enabled_fragments = Vec::new();
        let mut fragment_budget = 8 * MIB;
        crate::contributions::for_each_legacy_fragment(
            &document,
            jars.iter().map(|path| Ok(fs::File::open(path)?)),
            &available,
            &mut fragment_budget,
            |name, descriptor| {
                add_actions(descriptor)?;
                enabled_fragments.push(name.to_owned());
                Ok(())
            },
        )?;
        for name in enabled_modules {
            registry.enable_content_module(name);
        }
        for name in enabled_fragments {
            registry.enable_legacy_fragment(&name);
        }
        ensure!(
            !require_actions || !entries.is_empty(),
            "No supported action declarations in this plugin"
        );
        entries.sort_by_key(|(kind, label, _, _)| (kind.is_none(), label.to_lowercase()));
        let mut bindings = registry.action_bindings()?;
        file_types.extend(&mut bindings)?;
        let mut result = Self {
            directory,
            jars,
            primary_libraries,
            actions: vec![],
            labels: vec![],
            plugin_id,
            bindings,
            ids: vec![],
            native: vec![],
        };
        for (kind, label, class, id) in entries {
            result.ids.push(id);
            result.actions.push(class);
            result.native.push(kind);
            result.labels.push(label);
        }
        Ok((result, library_budget))
    }

    /// Metadata installed before an action class is initialized.
    pub fn action_bindings(&self) -> &[(String, String)] {
        &self.bindings
    }

    /// Return the action ID and owning plugin ID used by the Java bridge.
    pub fn action_metadata(&self, index: usize) -> Option<(&str, &str)> {
        Some((self.ids.get(index)?.as_str(), self.plugin_id.as_str()))
    }

    pub fn run(self, index: usize, snapshot: Snapshot) -> Result<Panel> {
        self.execute(index, snapshot, false)?
            .panel
            .context("Missing dialog")
    }

    /// Enable writes only after the user has approved editing this snapshot.
    pub fn execute(self, index: usize, snapshot: Snapshot, writable: bool) -> Result<ActionResult> {
        self.execute_with_dialogs(index, snapshot, writable, |_| {
            bail!("This action needs an interactive dialog")
        })
    }

    /// The caller must wait for an explicit choice and bound its own interaction time.
    pub fn execute_with_dialogs(
        self,
        index: usize,
        snapshot: Snapshot,
        writable: bool,
        mut confirm: impl FnMut(&str) -> Result<bool>,
    ) -> Result<ActionResult> {
        self.execute_action(index, snapshot, writable, false, |prompt| match prompt {
            ActionPrompt::Confirm(preview) => confirm(preview).map(ActionAnswer::Confirm),
            ActionPrompt::Files(_) => bail!("This action needs an interactive file chooser"),
            ActionPrompt::Choice(_) => bail!("This action needs an interactive selection"),
        })
    }

    pub fn execute_with_prompts(
        self,
        index: usize,
        snapshot: Snapshot,
        writable: bool,
        answer: impl FnMut(&ActionPrompt) -> Result<ActionAnswer>,
    ) -> Result<ActionResult> {
        self.execute_action(index, snapshot, writable, true, answer)
    }

    fn execute_action(
        self,
        index: usize,
        mut snapshot: Snapshot,
        writable: bool,
        choice_prompts: bool,
        answer: impl FnMut(&ActionPrompt) -> Result<ActionAnswer>,
    ) -> Result<ActionResult> {
        if choice_prompts {
            snapshot.data[2] = 1;
        }
        if writable {
            snapshot.data[3] = 3;
        }
        ensure!(
            !BUSY.swap(true, Ordering::AcqRel),
            "A Java action is already running"
        );
        let _reservation = Reservation;
        ensure!(
            !HOST.is_empty(),
            "Rebuild PotPourri with JDK 17+ to enable Java actions"
        );
        let class = self.actions.get(index).context("No action selected")?;
        let root = self.directory.path();
        fs::write(root.join("host.jar"), HOST)?;
        let mut paths = vec![root.join("host.jar")];
        paths.extend(runtime::base(root)?);
        runtime::add_platform(root, &mut paths);
        let mut libraries = self.jars;
        libraries.extend(runtime::fallbacks(root, &libraries)?);
        let mut input = fs::File::create_new(root.join("snapshot"))?;
        if !self.bindings.is_empty() {
            let mut prefix = b"JZEX".to_vec();
            prefix.extend((self.bindings.len() as u32).to_be_bytes());
            for (name, value) in &self.bindings {
                string(&mut prefix, name);
                string(&mut prefix, value);
            }
            input.write_all(&prefix)?;
        }
        input.write_all(&snapshot.finish())?;
        drop(input);
        let classpath = std::env::join_paths(paths)?;
        let mut command = worker_command();
        runtime::configure_worker(&mut command, root)?;
        command
            .current_dir(root)
            .args([runtime::SWING_ACCESS, "-Djava.awt.headless=true", "-cp"])
            .arg(classpath)
            .arg("potpourri.Bridge")
            .arg(class)
            .arg(&self.ids[index])
            .arg(&self.labels[index])
            .arg(&self.plugin_id)
            .args(["--snapshot-file", "--file-prompts", "--plugin-jars"])
            .arg(self.primary_libraries.to_string())
            .args(libraries)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null());
        let child = command.spawn().context("Install Java 17 or newer")?;
        dialogs::exchange(child, writable, answer)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stages_large_plugin_jar_for_action_discovery() -> Result<()> {
        use zip::{CompressionMethod, ZipWriter, write::FileOptions};

        let package = tempfile::NamedTempFile::new()?;
        let mut outer = ZipWriter::new(package.reopen()?);
        outer.start_file(
            "Example/lib/large.jar",
            FileOptions::default().compression_method(CompressionMethod::Deflated),
        )?;
        let mut nested = ZipWriter::new(tempfile::tempfile()?);
        let stored = FileOptions::default().compression_method(CompressionMethod::Stored);
        nested.start_file(DESCRIPTOR, stored)?;
        nested.write_all(
            br#"<idea-plugin><actions><action class="demo.Action"/></actions></idea-plugin>"#,
        )?;
        nested.start_file("demo/Action.class", stored)?;
        nested.start_file("padding", stored)?;
        let padding = [0; 65536];
        for _ in 0..1364 {
            nested.write_all(&padding)?;
        }
        let mut nested = nested.finish()?;
        let size = nested.metadata()?.len();
        nested.rewind()?;
        io::copy(&mut nested, &mut outer)?;
        outer.finish()?;

        assert!(package.as_file().metadata()?.len() < MIB);
        let plugin = Plugin::load(Some(package.path()))?;
        package.close()?;
        let staged = plugin.jars[0].clone();
        assert_eq!(plugin.actions, ["demo.Action"]);
        assert_eq!(staged.metadata()?.len(), size);
        assert!(size > 85 * MIB);
        drop(plugin);
        assert!(!staged.exists());
        Ok(())
    }

    #[test]
    fn inventory_keeps_concrete_service_without_inventing_an_action() -> Result<()> {
        use zip::{ZipWriter, write::FileOptions};

        let archive = tempfile::NamedTempFile::new()?;
        let mut zip = ZipWriter::new(archive.reopen()?);
        zip.start_file(DESCRIPTOR, FileOptions::default())?;
        zip.write_all(
            br#"<idea-plugin><id>sample</id>
                <extensions defaultExtensionNs="com.intellij">
                  <applicationService serviceImplementation="sample.LocalSettings"/>
                </extensions>
               </idea-plugin>"#,
        )?;
        zip.finish()?;

        let inventory = Plugin::inspect_archive(archive.path())?;
        assert!(inventory.actions.is_empty());
        assert_eq!(
            inventory.action_bindings(),
            &[(
                "@applicationService:sample.LocalSettings".to_owned(),
                "sample.LocalSettings".to_owned()
            )]
        );
        Ok(())
    }

    #[test]
    fn classpath_budgets_span_dependency_archives() -> Result<()> {
        let first = tempfile::tempdir()?;
        let second = tempfile::tempdir()?;
        let mut budget = DEMO.len() as u64;
        let jars = stage_libraries(Cursor::new(DEMO), first.path(), &mut budget, 1)?;
        assert_eq!(jars.len(), 1);
        assert_eq!(budget, 0);
        assert!(stage_libraries(Cursor::new(DEMO), second.path(), &mut budget, 1).is_err());
        let third = tempfile::tempdir()?;
        budget = MAX_PLUGIN_LIBRARIES_TOTAL;
        assert!(stage_libraries(Cursor::new(DEMO), third.path(), &mut budget, 0).is_err());
        assert_eq!(third.path().read_dir()?.count(), 0);
        Ok(())
    }

    #[test]
    fn bounded_copy_writes_at_most_the_limit() -> Result<()> {
        let mut output = Vec::new();
        assert_eq!(copy_bounded(&b"abc"[..], &mut output, 3)?, 3);
        assert_eq!(output, b"abc");
        output.clear();
        assert!(copy_bounded(&b"abcd"[..], &mut output, 3).is_err());
        assert_eq!(output, b"abc");
        Ok(())
    }

    #[test]
    fn rejects_broken_frames() {
        for data in [
            &[][..],
            &[255],
            &[0, 255, 255, 255, 255],
            &[1, 0, 0, 0, 1, 65],
        ] {
            assert!(decode(data, false).is_err());
        }
    }

    #[test]
    fn validates_complete_edit_before_returning_it() -> Result<()> {
        let frame = |value: &str, primary: u32, head: u32| {
            let mut bytes = vec![5];
            string(&mut bytes, value);
            for number in [1u32, primary, 0, head] {
                bytes.extend(number.to_be_bytes());
            }
            bytes.push(255);
            bytes
        };
        let valid = frame("😀", 0, 2);
        assert!(decode(&valid, false).is_err());
        assert_eq!(decode(&valid, true)?.edit.unwrap().selections, [(0, 4)]);
        assert!(
            decode(&frame("", 0, 0), true)?
                .edit
                .unwrap()
                .text
                .is_empty()
        );
        for len in 0..valid.len() {
            assert!(decode(&valid[..len], true).is_err());
        }
        for bad in [
            frame("😀", 0, 1),
            frame("x", 0, 2),
            frame("x", 1, 0),
            frame("\r\n", 0, 0),
            [valid.clone(), vec![255]].concat(),
            [valid[..valid.len() - 1].to_vec(), valid.clone()].concat(),
        ] {
            assert!(decode(&bad, true).is_err());
        }
        Ok(())
    }

    #[test]
    fn snapshot_limits() -> Result<()> {
        assert!(Snapshot::new("p", "f", "é", 2).is_err());
        assert!(Snapshot::new("p", "f", &"x".repeat(MAX_TEXT + 1), 0).is_err());
        let mut snapshot = Snapshot::new("p", "f", "é", 1)?;
        assert!(snapshot.push(1, 0, 1, "bad").is_err());
        Ok(())
    }

    #[test]
    #[ignore = "Requires a Java 17 runtime"]
    fn java_outline() -> Result<()> {
        let mut snapshot = Snapshot::new("test", "demo.ts", "😀\nconst x = 1;", 3)?;
        snapshot.push(0, 3, 15, "lexical_declaration")?;
        let panel = Plugin::load(None)?.run(0, snapshot)?;
        assert_eq!(panel.title, "File Outline");
        assert!(
            matches!(panel.rows.get(1),Some(Row::Item(value)) if value=="3   lexical_declaration   const x = 1;")
        );
        Ok(())
    }
}
