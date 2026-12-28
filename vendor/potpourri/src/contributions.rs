//! Static IntelliJ action system contributions. Does not load classes or instantiate factories.
mod diagnostics;
mod editor;
mod frontend;
mod launch_capabilities;
mod selected;

pub use diagnostics::DiagnosticDeclaration;
pub use frontend::{FrontendGraph, FrontendModule, FrontendProvider};
pub use selected::{SelectedModuleInventory, inspect_selected_module};

pub use launch_capabilities::{
    LaunchCapability, LaunchCapabilityKind, LaunchCapabilityStatus, inspect_launch_capabilities,
};

use anyhow::{Context, Result, ensure};
use roxmltree::{Document, Node};
use std::{
    collections::{BTreeMap, BTreeSet, HashMap, HashSet},
    io::{Read, Seek},
    path::Path,
};
use zip::ZipArchive;

const MB: u64 = 1024 * 1024;
pub const MAX_ARCHIVE_BYTES: u64 = crate::bridge::MAX_PLUGIN_ARCHIVE;
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct WindowSpec {
    pub id: String,
    pub factory: String,
    pub anchor: String,
    pub services: Vec<String>,
    pub servers: Vec<String>,
    pub extensions: Vec<(String, String)>,
}
#[derive(Debug, Default)]
pub struct Contributions {
    /// Number of staged plugin libraries used to plan optional dependencies.
    pub library_count: usize,
    pub distribution_bytes: u64,
    pub provides: HashSet<String>,
    pub requires: HashSet<String>,
    pub optional_dependencies: BTreeSet<OptionalDependency>,
    pub optional_modules: BTreeSet<String>,
    /// Required modules and plugins declared by each optional content descriptor.
    pub optional_module_requirements: BTreeMap<String, BTreeSet<String>>,
    pub menus: BTreeMap<String, Vec<Item>>,
    pub windows: Vec<WindowSpec>,
    pub actions: usize,
    /// Descriptors omitted from the active contribution graph, for static inventory only.
    pub inactive_content_modules: Vec<InactiveContentModule>,
    /// Separate descriptor projection, available only in the static inventory.
    pub frontend_graph: Option<FrontendGraph>,
    pub frontend_scan_error: Option<String>,
    /// Run extension metadata collected only by the static inventory.
    pub run_declarations: Vec<RunDeclaration>,
    /// Inspection and annotator metadata, present only in the static inventory.
    pub diagnostic_declarations: Vec<DiagnosticDeclaration>,
}

#[derive(Debug, PartialEq, Eq, PartialOrd, Ord)]
pub struct RunDeclaration {
    pub extension_point: &'static str,
    pub implementation: String,
    /// Main descriptor path, a content module ID, or a legacy fragment path.
    pub descriptor: String,
    pub language: Option<String>,
    /// Selected by the same descriptor graph as the inventory, without loading the class.
    pub descriptor_selected: bool,
    /// A matching class entry exists in the inspected archive, without JVM validation.
    pub class_in_archive: bool,
}

#[derive(Debug)]
pub struct InactiveContentModule {
    pub name: String,
    pub required_if_available: Option<String>,
    pub missing_requirements: BTreeSet<String>,
    pub excluded_frontend: bool,
    /// Declared action ID and class. Class presence and execution are unchecked.
    pub declared_actions: BTreeSet<(String, String)>,
    pub declared_bindings: Vec<(String, String)>,
    pub scan_error: Option<String>,
}
/// A dependency declaration whose absence must not disable the parent descriptor.
#[derive(Clone, Debug, Eq, Ord, PartialEq, PartialOrd)]
pub struct OptionalDependency {
    pub requirement: String,
    /// Relative descriptor fragment for legacy plugin dependencies, when declared.
    pub config_file: Option<String>,
}

#[derive(Debug)]
pub enum Item {
    Separator,
    Group(String, Vec<Item>),
    Action {
        label: String,
        class: String,
        id: String,
    },
}
#[derive(Default)]
struct Def {
    label: String,
    class: String,
    children: Vec<String>,
    group: bool,
    popup: bool,
}
#[derive(Default)]
pub(crate) struct Registry {
    defs: HashMap<String, Def>,
    texts: HashMap<String, String>,
    windows: Vec<WindowSpec>,
    services: Vec<String>,
    servers: Vec<String>,
    bindings: BTreeMap<String, String>,
    editor: editor::EditorBindings,
    points: HashSet<String>,
    implementations: Vec<(String, String, i8)>,
    placements: Vec<(String, String, String, String)>,
    seq: usize,
}
fn read<R: Read + Seek>(
    zip: &mut ZipArchive<R>,
    name: &str,
    budget: &mut u64,
    max: u64,
) -> Result<Vec<u8>> {
    let mut bytes = Vec::new();
    let limit = max.min(*budget);
    let entry = zip.by_name(name)?;
    ensure!(entry.size() <= limit, "Plugin metadata exceeds limit");
    entry.take(limit + 1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() as u64 <= limit, "Plugin metadata exceeds limit");
    *budget -= bytes.len() as u64;
    Ok(bytes)
}
fn unescape(value: &str) -> String {
    let mut out = String::new();
    let mut chars = value.chars();
    while let Some(c) = chars.next() {
        if c == '\\' {
            match chars.next() {
                Some('u') => {
                    let digits = chars.by_ref().take(4).collect::<String>();
                    if let Some(ch) = u32::from_str_radix(&digits, 16)
                        .ok()
                        .and_then(char::from_u32)
                    {
                        out.push(ch)
                    }
                }
                Some(next) => out.push(next),
                None => break,
            }
        } else {
            out.push(c)
        }
    }
    out
}
fn attr<'a>(n: Node<'a, '_>, key: &str) -> &'a str {
    n.attribute(key).unwrap_or("")
}
impl Registry {
    fn take_extensions(&mut self) -> Result<Vec<(String, String)>> {
        std::mem::take(&mut self.editor).emit(&mut self.bindings)?;
        self.implementations.retain(|(key, _, _)| {
            if matches!(
                key.as_str(),
                "com.intellij.runConfigurationProducer" | "com.intellij.runLineMarkerContributor"
            ) {
                return false;
            }
            self.points.contains(key)
                || matches!(
                    key.as_str(),
                    "com.intellij.platform.rpc.backend.remoteApiProvider"
                        | "com.intellij.fileEditorProvider"
                        | "com.intellij.fileBasedIndex"
                        | "com.intellij.referencesSearch"
                        | "com.intellij.editorNotificationProvider"
                        | "com.intellij.statistics.notificationIdsHolder"
                        | "com.intellij.consoleFilterProvider"
                        | "com.intellij.langCodeStyleSettingsProvider"
                        | "com.intellij.codeStyleSettingsProvider"
                        | "com.intellij.fileIndentOptionsProvider"
                        | "com.intellij.scratch.rootType"
                        | "com.intellij.configurationType"
                        | "com.intellij.programRunner"
                        | "com.intellij.remoteServer.deploymentSource.type"
                        | "com.intellij.remoteServer.deploymentConfiguration.stateProvider"
                        | "com.intellij.spellchecker.builtInDictionariesProvider"
                        | "com.intellij.spellchecker.dictionaryLayersProvider"
                        | "com.intellij.spellchecker.dictionary.customDictionaryProvider"
                )
        });
        self.implementations.sort_by_key(|(_, _, rank)| *rank);
        let extensions = std::mem::take(&mut self.implementations)
            .into_iter()
            .map(|(key, class, _)| (key, class))
            .collect::<Vec<_>>();
        ensure!(
            extensions.len() <= 512
                && extensions
                    .iter()
                    .all(|(k, c)| k.len() <= 512 && c.len() <= 512),
            "Too many named service extensions"
        );
        Ok(extensions)
    }

    pub(crate) fn enable_content_module(&mut self, name: &str) {
        self.bindings
            .insert(format!("@activeContentModule:{name}"), "true".to_owned());
    }

    pub(crate) fn enable_legacy_fragment(&mut self, name: &str) {
        self.bindings
            .insert(format!("@activeLegacyFragment:{name}"), "true".to_owned());
    }

    pub(crate) fn action_bindings(mut self) -> Result<Vec<(String, String)>> {
        let mut extensions = self.take_extensions()?;
        // The window host registers server types itself. Standalone actions resolve them lazily.
        for implementation in self.servers {
            let pair = ("com.intellij.remoteServer.type".to_owned(), implementation);
            if !extensions.contains(&pair) {
                extensions.push(pair);
            }
        }
        ensure!(
            extensions.len() + self.bindings.len() <= 512,
            "Too many action bindings"
        );
        extensions.extend(self.bindings);
        Ok(extensions)
    }

    fn parse(&mut self, n: Node<'_, '_>, depth: usize) -> Result<String> {
        ensure!(
            depth < 32 && self.seq < 8192,
            "Too many or deeply nested contributions"
        );
        self.seq += 1;
        let group = n.has_tag_name("group");
        let mut id = attr(n, "id").to_string();
        if n.has_tag_name("separator") {
            return Ok(String::new());
        }
        if n.has_tag_name("reference") {
            id = attr(n, "ref").to_string();
            if id.is_empty() {
                return Ok(id);
            }
        } else if group || n.has_tag_name("action") {
            if id.is_empty() {
                id = format!("#{}", self.seq)
            }
            let mut d = Def {
                label: attr(n, "text").into(),
                class: attr(n, "class").into(),
                group,
                popup: attr(n, "popup") == "true",
                children: vec![],
            };
            for child in n.children().filter(|c| {
                matches!(
                    c.tag_name().name(),
                    "action" | "group" | "reference" | "separator"
                )
            }) {
                d.children.push(self.parse(child, depth + 1)?);
            }
            self.defs.insert(id.clone(), d);
        } else {
            return Ok(String::new());
        }
        for a in n.children().filter(|a| a.has_tag_name("add-to-group")) {
            ensure!(self.placements.len() < 8192, "Too many placements");
            self.placements.push((
                attr(a, "group-id").into(),
                id.clone(),
                attr(a, "anchor").into(),
                attr(a, "relative-to-action").into(),
            ));
        }
        Ok(id)
    }
    pub(crate) fn xml(&mut self, doc: &Document<'_>) -> Result<()> {
        let plugin_id = doc
            .root_element()
            .children()
            .find(|node| node.has_tag_name("id"))
            .and_then(|node| node.text())
            .map(str::trim)
            .filter(|id| !id.is_empty());
        for node in doc.descendants() {
            if node.has_tag_name("listener")
                && node
                    .parent()
                    .is_some_and(|parent| parent.has_tag_name("projectListeners"))
            {
                let topic = attr(node, "topic");
                let implementation = attr(node, "class");
                if !topic.is_empty() && !implementation.is_empty() {
                    let key = format!("@projectListener:{topic}:{implementation}");
                    ensure!(
                        key.len() <= 1024
                            && [topic, implementation].iter().all(|name| name
                                .chars()
                                .all(|c| c.is_alphanumeric() || matches!(c, '.' | '$' | '_'))),
                        "Invalid project listener"
                    );
                    self.bindings
                        .entry(key)
                        .or_insert_with(|| implementation.to_owned());
                    ensure!(self.bindings.len() <= 512, "Too many project listeners");
                }
            }
            if node.has_tag_name("extensionPoint") {
                let qualified = attr(node, "qualifiedName");
                let name = attr(node, "name");
                let point = if !qualified.is_empty() {
                    Some(qualified.to_owned())
                } else {
                    plugin_id
                        .filter(|_| !name.is_empty())
                        .map(|id| format!("{id}.{name}"))
                };
                if let Some(point) = point {
                    let contract = attr(node, "interface");
                    if attr(node, "area") == "IDEA_PROJECT" && !contract.is_empty() {
                        ensure!(
                            point.len() <= 512
                                && contract.len() <= 512
                                && point.chars().all(|c| c.is_alphanumeric() || matches!(c, '.' | '$' | '_' | '-'))
                                && contract.chars().all(|c| c.is_alphanumeric() || matches!(c, '.' | '$' | '_')),
                            "Invalid project extension point"
                        );
                        let key = format!("@projectExtensionPoint:{point}");
                        if let Some(current) = self.bindings.get(&key) {
                            ensure!(current == contract, "Conflicting project extension point {point}");
                        } else {
                            self.bindings.insert(key, contract.to_owned());
                        }
                    }
                    self.points.insert(point);
                }
            }
            if let Some(parent) = node.parent().filter(|p| p.has_tag_name("extensions"))
                && !attr(node, "implementation").is_empty()
            {
                let prefix = attr(parent, "defaultExtensionNs");
                let local = node.tag_name().name();
                let key = if prefix.is_empty() {
                    local.to_owned()
                } else {
                    format!("{prefix}.{local}")
                };
                let rank = match attr(node, "order") {
                    "first" => -1,
                    "last" => 1,
                    _ => 0,
                };
                ensure!(self.implementations.len() < 8192, "Too many extensions");
                self.implementations
                    .push((key, attr(node, "implementation").to_owned(), rank));
            }
            if node.parent().is_some_and(|p| {
                p.has_tag_name("extensions")
                    && matches!(attr(p, "defaultExtensionNs"), "" | "com.intellij")
            }) {
                let tag = node.tag_name().name().trim_start_matches("com.intellij.");
                let platform_point = node.tag_name().name().starts_with("com.intellij.")
                    || node
                        .parent()
                        .and_then(|p| p.attribute("defaultExtensionNs"))
                        == Some("com.intellij");
                if platform_point {
                    self.editor.collect(node, tag)?;
                }
                if platform_point
                    && matches!(
                        tag,
                        "lang.parserDefinition"
                            | "lang.ast.factory"
                            | "syntax.elementTypeConverter"
                            | "completion.contributor"
                            | "psi.referenceContributor"
                            | "referenceProviderType"
                    )
                {
                    // PSI contributors use implementation, unlike the language extension bean.
                    // A provider type is addressed by its key and can be shared across languages.
                    let (key_attribute, class_attribute) = match tag {
                        "psi.referenceContributor" => ("language", "implementation"),
                        "referenceProviderType" => ("key", "implementationClass"),
                        _ => ("language", "implementationClass"),
                    };
                    let language = if tag == "psi.referenceContributor" && !node.has_attribute("language") {
                        "any"
                    } else {
                        attr(node, key_attribute)
                    };
                    let implementation = attr(node, class_attribute);
                    ensure!(
                        !language.trim().is_empty()
                            && language.len() <= 128
                            && !language.chars().any(|c| c.is_control() || c == ':')
                            && implementation.len() <= 360
                            && implementation.split('.').all(|segment| {
                                !segment.is_empty()
                                    && segment
                                        .chars()
                                        .all(|c| c.is_alphanumeric() || matches!(c, '$' | '_'))
                            }),
                        "Invalid language extension binding"
                    );
                    let key = if tag == "lang.parserDefinition" {
                        format!("@parserDefinition:{language}:{implementation}")
                    } else if tag == "lang.ast.factory" {
                        format!("@lang.ast.factory:{language}:{implementation}")
                    } else {
                        // The registry iterates in key order. Preserve factory order within
                        // a language, including declarations from subsequent content modules.
                        let rank = match attr(node, "order") {
                            "first" => 0,
                            "last" => 2,
                            _ => 1,
                        };
                        let index = self.bindings.len();
                        let prefix = if tag == "psi.referenceContributor" {
                            "@"
                        } else {
                            "@com.intellij."
                        };
                        format!("{prefix}{tag}:{language}:{rank}{index:04}")
                    };
                    self.bindings.insert(key, implementation.to_owned());
                    ensure!(
                        self.bindings.len() <= 512,
                        "Too many language extension bindings"
                    );
                }
                let setting = match tag {
                    "advancedSetting" => Some(("id", "default")),
                    "registryKey" => Some(("key", "defaultValue")),
                    _ => None,
                };
                if let Some((id, default)) = setting
                    && let Some(value) = node.attribute(default)
                    && !attr(node, id).is_empty()
                {
                    let key = format!("@{tag}:{}", attr(node, id));
                    if key.len() <= 512 && value.len() <= 512 {
                        self.bindings.entry(key).or_insert_with(|| value.to_owned());
                        ensure!(self.bindings.len() <= 512, "Too many window bindings");
                    }
                }
                if matches!(tag, "applicationConfigurable" | "projectConfigurable")
                    && let Some(implementation) = node.attribute("instance")
                    && !attr(node, "id").is_empty()
                {
                    let key = format!("@{tag}:{}", attr(node, "id"));
                    ensure!(
                        key.len() <= 512
                            && implementation.len() <= 512
                            && !implementation.is_empty()
                            && implementation
                                .chars()
                                .all(|c| c.is_alphanumeric() || matches!(c, '.' | '$' | '_')),
                        "Invalid settings page binding"
                    );
                    self.bindings
                        .entry(key)
                        .or_insert_with(|| implementation.to_owned());
                    ensure!(
                        self.bindings.len() <= 512,
                        "Too many settings page bindings"
                    );
                }
                if matches!(
                    tag,
                    "applicationService" | "projectService" | "moduleService"
                ) {
                    let implementation = attr(node, "serviceImplementation");
                    let interface = attr(node, "serviceInterface");
                    let self_binding = interface.is_empty() || interface == implementation;
                    let supported_self_binding = platform_point
                        && attr(node, "overrides") != "true"
                        && ["client", "os", "testServiceImplementation", "headlessImplementation"]
                            .iter()
                            .all(|attribute| node.attribute(*attribute).is_none());
                    if !implementation.is_empty() && (!self_binding || supported_self_binding) {
                        if self_binding {
                            ensure!(
                                implementation.split('.').all(|segment| {
                                    !segment.is_empty()
                                        && segment.chars().all(|c| {
                                            c.is_alphanumeric() || matches!(c, '$' | '_')
                                        })
                                }),
                                "Invalid concrete service class"
                            );
                        }
                        let contract = if self_binding { implementation } else { interface };
                        let key = format!("@{tag}:{contract}");
                        ensure!(
                            key.len() <= 512 && implementation.len() <= 512,
                            "Oversized service binding"
                        );
                        if let Some(binding) = self.bindings.get_mut(&key) {
                            // Preserve the existing explicit mapping if it was declared before
                            // or after the identity registration.
                            if !self_binding && binding.as_str() == contract {
                                *binding = implementation.to_owned();
                            }
                        } else {
                            self.bindings.insert(key, implementation.to_owned());
                        }
                        ensure!(self.bindings.len() <= 512, "Too many service bindings");
                    }
                }
                let entries = match tag {
                    "serviceViewContributor" => Some(&mut self.services),
                    "remoteServer.type" => Some(&mut self.servers),
                    _ => None,
                };
                if let Some(entries) = entries {
                    let implementation = attr(node, "implementation");
                    if !implementation.is_empty() && !entries.iter().any(|e| e == implementation) {
                        ensure!(
                            implementation.len() <= 512
                                && entries.len() < 64
                                && implementation
                                    .chars()
                                    .all(|c| c.is_alphanumeric() || matches!(c, '.' | '$' | '_')),
                            "Invalid service provider"
                        );
                        entries.push(implementation.to_owned());
                    }
                }
            }
            if node.has_tag_name("toolWindow") && !attr(node, "id").is_empty() {
                let id = attr(node, "id");
                let factory = attr(node, "factoryClass");
                ensure!(
                    id.len() <= 256
                        && !id.chars().any(char::is_control)
                        && factory.len() <= 512
                        && self.windows.len() < 128,
                    "Invalid tool window"
                );
                self.windows.push(WindowSpec {
                    id: id.into(),
                    factory: factory.into(),
                    anchor: attr(node, "anchor").into(),
                    services: vec![],
                    servers: vec![],
                    extensions: vec![],
                })
            }
            if node.has_tag_name("actions") {
                for c in node.children().filter(Node::is_element) {
                    self.parse(c, 0)?;
                }
            }
        }
        Ok(())
    }
    fn expand(&self, id: &str, stack: &mut HashSet<String>, left: &mut usize, out: &mut Vec<Item>) {
        if *left == 0 || stack.len() >= 24 {
            return;
        }
        *left -= 1;
        if id.is_empty() {
            if !out.is_empty() && !matches!(out.last(), Some(Item::Separator)) {
                out.push(Item::Separator)
            }
            return;
        }
        let Some(d) = self.defs.get(id) else { return };
        if !stack.insert(id.into()) {
            return;
        }
        let kind = if d.group { "group" } else { "action" };
        let raw = if !d.label.is_empty() {
            d.label.as_str()
        } else {
            self.texts
                .get(&format!("{kind}.{id}.text"))
                .map(String::as_str)
                .unwrap_or_else(|| id.rsplit('.').next().unwrap_or(id))
        };
        let label = raw
            .trim()
            .trim_start_matches('_')
            .chars()
            .filter(|c| !c.is_control())
            .take(120)
            .collect::<String>();
        if d.group {
            let mut children = vec![];
            for child in &d.children {
                if *left == 0 {
                    break;
                }
                self.expand(child, stack, left, &mut children)
            }
            if matches!(children.last(), Some(Item::Separator)) {
                children.pop();
            }
            if d.popup && !label.is_empty() {
                out.push(Item::Group(label, children))
            } else {
                out.extend(children)
            }
        } else if !label.is_empty() {
            out.push(Item::Action {
                label,
                class: d.class.clone(),
                id: id.to_owned(),
            })
        }
        stack.remove(id);
    }
    fn finish(&mut self) -> Contributions {
        let mut roots = BTreeMap::<String, Vec<String>>::new();
        for (parent, id, anchor, relative) in std::mem::take(&mut self.placements) {
            let children = match self.defs.get_mut(&parent) {
                Some(d) => &mut d.children,
                None => roots.entry(parent).or_default(),
            };
            if children.contains(&id) {
                continue;
            }
            let at = match anchor.as_str() {
                "first" => 0,
                "before" | "after" => children
                    .iter()
                    .position(|v| v == &relative)
                    .map(|p| p + usize::from(anchor == "after"))
                    .unwrap_or(children.len()),
                _ => children.len(),
            };
            children.insert(at, id);
        }
        let mut result = Contributions {
            actions: self.defs.values().filter(|d| !d.group).count(),
            windows: std::mem::take(&mut self.windows),
            ..Default::default()
        };
        let mut left = 4096;
        for (root, ids) in roots {
            let mut items = vec![];
            for id in ids {
                self.expand(&id, &mut HashSet::new(), &mut left, &mut items)
            }
            if !items.is_empty() {
                result.menus.insert(root, items);
            }
        }
        result
    }
}

fn collect_inventory_declarations(
    doc: &Document<'_>,
    descriptor: &str,
    descriptor_selected: bool,
    declarations: &mut Vec<RunDeclaration>,
    diagnostics: &mut Vec<DiagnosticDeclaration>,
) -> Result<()> {
    for group in doc
        .root_element()
        .children()
        .filter(|node| node.has_tag_name("extensions") && node.tag_name().namespace().is_none())
    {
        let namespace = attr(group, "defaultExtensionNs");
        for node in group.children().filter(Node::is_element) {
            if node.tag_name().namespace().is_some() {
                continue;
            }
            let name = node.tag_name().name();
            let point = match namespace {
                "" => name.strip_prefix("com.intellij."),
                "com.intellij" => Some(name),
                _ => None,
            };
            if let Some(point) = point {
                diagnostics::collect(node, point, descriptor, descriptor_selected, diagnostics)?;
            }
            let (extension_point, attribute) = match point {
                Some("configurationType") => ("com.intellij.configurationType", "implementation"),
                Some("runConfigurationProducer") => {
                    ("com.intellij.runConfigurationProducer", "implementation")
                }
                Some("runLineMarkerContributor") => {
                    ("com.intellij.runLineMarkerContributor", "implementationClass")
                }
                _ => continue,
            };
            let implementation = attr(node, attribute);
            if implementation.len() > 512
                || !implementation.split('.').all(|segment| {
                    !segment.is_empty()
                        && segment.chars().all(|c| c.is_alphanumeric() || matches!(c, '$' | '_'))
                })
            {
                continue;
            }
            let language = if extension_point == "com.intellij.runLineMarkerContributor" {
                node.attribute("language")
                    .filter(|value| {
                        !value.is_empty() && value.len() <= 128 && !value.chars().any(char::is_control)
                    })
                    .map(str::to_owned)
            } else {
                None
            };
            ensure!(declarations.len() < 512, "Too many run declarations in inventory");
            declarations.push(RunDeclaration {
                extension_point,
                implementation: implementation.to_owned(),
                descriptor: descriptor.to_owned(),
                language,
                descriptor_selected,
                class_in_archive: false,
            });
        }
    }
    Ok(())
}

fn mark_extension_classes(
    runs: &mut [RunDeclaration],
    diagnostics: &mut [DiagnosticDeclaration],
    libraries: &[std::path::PathBuf],
) -> Result<()> {
    // Open each library at most once for both inventories. Never decompress class bodies.
    let mut pending = runs.iter_mut()
        .map(|entry| (&entry.implementation, &mut entry.class_in_archive))
        .chain(diagnostics.iter_mut().map(|entry| (&entry.implementation, &mut entry.class_in_archive)))
        .map(|(class, found)| (format!("{}.class", class.replace('.', "/")), found))
        .collect::<Vec<_>>();
    for library in libraries {
        if pending.is_empty() {
            break;
        }
        let mut jar = ZipArchive::new(std::fs::File::open(library)?)?;
        pending.retain_mut(|(name, found)| {
            **found = jar.by_name(name).is_ok_and(|entry| !entry.is_dir());
            !**found
        });
    }
    Ok(())
}

fn collect_dependencies(
    doc: &Document<'_>,
    required: &mut HashSet<String>,
    optional: &mut BTreeSet<OptionalDependency>,
) {
    let mut collect = |node: Node<'_, '_>, kind: &str, id: &str| {
        let id = id.trim();
        if id.is_empty() || id.len() > 512 || id.chars().any(char::is_control) {
            return;
        }
        let requirement = format!("{kind}:{id}");
        if attr(node, "optional") == "true" {
            optional.insert(OptionalDependency {
                requirement,
                config_file: node
                    .attribute("config-file")
                    .filter(|file| {
                        file.len() <= 512 && !file.is_empty() && !file.chars().any(char::is_control)
                    })
                    .map(str::to_owned),
            });
        } else {
            required.insert(requirement);
        }
    };
    for node in doc.root_element().children() {
        if node.has_tag_name("depends")
            && let Some(id) = node.text()
        {
            collect(node, "plugin", id);
        }
        if !node.has_tag_name("dependencies") {
            continue;
        }
        for item in node.children() {
            if item.has_tag_name("module")
                && let Some(id) = item.attribute("name")
            {
                collect(item, "module", id);
            } else if item.has_tag_name("plugin")
                && let Some(id) = item.attribute("id")
            {
                collect(item, "plugin", id);
            }
        }
    }
}

pub(crate) struct ContentModule<'a> {
    pub name: &'a str,
    pub optional: bool,
    required_by_archive: bool,
    pub local: bool,
    required_if_available: Option<String>,
    pub descriptor: Option<Document<'a>>,
    pub required: HashSet<String>,
    optional_dependencies: BTreeSet<OptionalDependency>,
}

impl ContentModule<'_> {
    pub(crate) fn needs_activation_marker(&self) -> bool {
        self.optional || self.required_if_available.is_some()
    }
}

pub(crate) fn content_declarations<'a, 'input>(
    root: &'a Document<'input>,
) -> impl Iterator<Item = (Node<'a, 'input>, &'a str)> {
    root.root_element()
        .children()
        .filter(|node| node.has_tag_name("content"))
        .flat_map(|node| node.children())
        .filter(|node| node.has_tag_name("module"))
        .filter_map(|node| {
            let name = node.attribute("name")?;
            (!name.is_empty() && !name.contains(['/', '\\'])).then_some((node, name))
        })
}

const BACKEND_ROLE: &str = "module:intellij.platform.backend";

fn remote_role(key: &str) -> bool {
    matches!(
        key,
        "module:intellij.platform.frontend" | "module:intellij.platform.frontend.split"
    )
}

// Older split descriptors identify the local side by its kernel dependencies and RPC extension.
// An unrelated integration that merely depends on another plugin must stay optional.
fn local_rpc_provider(descriptor: &Document<'_>, required: &HashSet<String>) -> bool {
    required.contains(BACKEND_ROLE)
        && required.contains("module:intellij.platform.kernel.backend")
        && descriptor
            .root_element()
            .children()
            .filter(|n| n.has_tag_name("extensions"))
            .any(|group| {
                let namespace = attr(group, "defaultExtensionNs");
                group.children().filter(Node::is_element).any(|node| {
                    let tag = node.tag_name().name();
                    !attr(node, "implementation").trim().is_empty()
                        && match namespace {
                            "" => tag == "com.intellij.platform.rpc.backend.remoteApiProvider",
                            "com.intellij" => tag == "platform.rpc.backend.remoteApiProvider",
                            "com.intellij.platform.rpc.backend" => tag == "remoteApiProvider",
                            _ => false,
                        }
                })
            })
}

pub(crate) fn local_content_modules<'a>(
    root: &'a Document<'_>,
    descriptors: &'a HashMap<String, Vec<u8>>,
    plugin: &str,
    external: &HashSet<String>,
) -> Result<(Vec<ContentModule<'a>>, HashSet<String>)> {
    let mut seen = HashSet::new();
    let mut modules = Vec::new();
    for (node, name) in content_declarations(root) {
        if !seen.insert(name) {
            continue;
        }
        ensure!(seen.len() <= 512, "Too many content modules");
        let external = descriptors
            .get(&format!("{name}.xml"))
            .map(|data| std::str::from_utf8(data))
            .transpose()?;
        let embedded = node
            .text()
            .map(str::trim)
            .filter(|text| text.starts_with("<idea-plugin"));
        let descriptor = external
            .or(embedded)
            .map(Document::parse)
            .transpose()
            .with_context(|| format!("Parsing module descriptor: {name}"))?
            .filter(|doc| doc.root_element().has_tag_name("idea-plugin"));
        let mut required = HashSet::new();
        let mut optional_dependencies = BTreeSet::new();
        if let Some(descriptor) = &descriptor {
            collect_dependencies(descriptor, &mut required, &mut optional_dependencies);
        }
        let required_if_available = node
            .attribute("required-if-available")
            .map(|name| -> Result<_> {
                let name = name.trim();
                ensure!(
                    !name.is_empty()
                        && name.len() <= 512
                        && !name.contains(['/', '\\', ':'])
                        && !name.chars().any(|c| c.is_control() || c.is_whitespace()),
                    "Invalid required-if-available module: {}",
                    name
                );
                Ok(format!("module:{name}"))
            })
            .transpose()?;
        let optional = match node.attribute("loading") {
            Some("optional") => true,
            // On the default loading rule, the platform condition decides whether the module is required.
            None => required_if_available.is_none(),
            _ => false,
        };
        let local = !remote_role(&format!("module:{name}"))
            && !required.iter().any(|key| remote_role(key))
            && !required_if_available.as_deref().is_some_and(remote_role);
        let local_entry = node.attribute("loading").is_none()
            && required_if_available.is_none()
            && descriptor
                .as_ref()
                .is_some_and(|doc| local_rpc_provider(doc, &required));
        modules.push(ContentModule {
            name,
            optional,
            required_by_archive: local
                && (!optional || local_entry)
                && required_if_available.is_none(),
            local,
            required_if_available,
            descriptor,
            required,
            optional_dependencies,
        });
    }

    // A sibling that needs a frontend descriptor belongs to the same side.
    // External metadata cannot route that edge back into the local graph.
    let mut dependents = HashMap::<String, Vec<usize>>::new();
    let mut pending = Vec::new();
    for (index, module) in modules.iter().enumerate() {
        if !module.local {
            pending.push(index);
        }
        for dependency in module
            .required
            .iter()
            .chain(module.required_if_available.iter())
        {
            dependents
                .entry(dependency.clone())
                .or_default()
                .push(index);
        }
    }
    while let Some(index) = pending.pop() {
        let identity = format!("module:{}", modules[index].name);
        for &dependent in dependents.get(&identity).into_iter().flatten() {
            if modules[dependent].local {
                modules[dependent].local = false;
                modules[dependent].required_by_archive = false;
                pending.push(dependent);
            }
        }
    }

    let mut provided = HashSet::new();
    if !plugin.is_empty() {
        provided.insert(format!("plugin:{plugin}"));
    }
    // Legacy module IDs are aliases used by <depends>, not content descriptors.
    for node in root
        .root_element()
        .children()
        .filter(|n| n.has_tag_name("module"))
    {
        if let Some(alias) = node.attribute("value").map(str::trim)
            && !alias.is_empty()
            && alias.len() <= 512
            && !alias.chars().any(|c| c.is_control() || c.is_whitespace())
            && !alias.contains(['/', ':', '\\'])
        {
            provided.insert(format!("alias:{alias}"));
        }
    }
    let mut required_locally = HashSet::new();
    collect_dependencies(root, &mut required_locally, &mut BTreeSet::new());
    for module in &modules {
        if module.required_by_archive {
            provided.insert(format!("module:{}", module.name));
            required_locally.extend(module.required.iter().cloned());
        }
    }
    let described: HashSet<_> = modules
        .iter()
        .filter(|module| module.descriptor.is_some())
        .map(|module| format!("module:{}", module.name))
        .collect();
    loop {
        let mut changed = false;
        for module in &mut modules {
            if !module.local || module.descriptor.is_none() || !module.needs_activation_marker() {
                continue;
            }
            if module.required_if_available.as_ref().is_some_and(|key| {
                // This host runs the local side. Role selection does not supply a library:
                // its declared requirements still go through dependency and consent checks.
                key != BACKEND_ROLE
                    && !external.contains(key)
                    && !(described.contains(key) && provided.contains(key))
            }) {
                continue;
            }
            let identity = format!("module:{}", module.name);
            if !module.required_by_archive
                && (!module.optional || required_locally.contains(&identity))
            {
                // A mandatory descriptor can require a local optional sibling.
                // Keep following its dependencies even if its identity was already provided.
                module.required_by_archive = true;
                required_locally.extend(module.required.iter().cloned());
                changed = true;
            }
            if module.required_by_archive
                || module
                    .required
                    .iter()
                    .all(|key| provided.contains(key) || external.contains(key))
            {
                changed |= provided.insert(identity);
            }
        }
        if !changed {
            break;
        }
    }
    Ok((modules, provided))
}

fn legacy_fragment_paths(doc: &Document<'_>, available: &HashSet<String>) -> BTreeSet<String> {
    doc.root_element()
        .children()
        .filter(|node| node.has_tag_name("depends") && attr(*node, "optional") == "true")
        .filter_map(|node| {
            let provider = format!("plugin:{}", node.text()?.trim());
            let file = node.attribute("config-file")?;
            if !available.contains(&provider)
                || !file.ends_with(".xml")
                || file.len() > 400
                || file.contains('\\')
                || file.split('/').any(|part| {
                    part.is_empty()
                        || part == "."
                        || part == ".."
                        || part.chars().any(char::is_control)
                })
            {
                return None;
            }
            Some(format!("META-INF/{file}"))
        })
        .collect()
}

pub(crate) fn for_each_legacy_fragment<R: Read + Seek>(
    root: &Document<'_>,
    libraries: impl IntoIterator<Item = Result<R>>,
    available: &HashSet<String>,
    budget: &mut u64,
    mut process: impl FnMut(&str, &Document<'_>) -> Result<()>,
) -> Result<()> {
    let mut remaining = legacy_fragment_paths(root, available);
    ensure!(
        remaining.len() <= 512,
        "Too many optional configuration fragments"
    );
    for library in libraries {
        if remaining.is_empty() {
            break;
        }
        let mut jar = ZipArchive::new(library?)?;
        let found = jar
            .file_names()
            .filter_map(|file| remaining.take(file))
            .collect::<Vec<_>>();
        for resource in found {
            let data = read(&mut jar, &resource, budget, MB)?;
            let doc = Document::parse(std::str::from_utf8(&data)?)
                .with_context(|| format!("Parsing optional configuration fragment: {resource}"))?;
            ensure!(
                doc.root_element().has_tag_name("idea-plugin"),
                "Invalid optional configuration fragment"
            );
            let mut required = HashSet::new();
            collect_dependencies(&doc, &mut required, &mut BTreeSet::new());
            if !required.is_subset(available) {
                continue;
            }
            let file = resource
                .strip_prefix("META-INF/")
                .expect("Fragment was validated");
            process(file, &doc)?;
        }
    }
    Ok(())
}

pub fn inspect(path: &Path) -> Result<Contributions> {
    inspect_with_available(path, &HashSet::new())
}

/// Include inactive descriptors in a separate static report.
pub fn inspect_inventory(path: &Path) -> Result<Contributions> {
    inspect_inventory_with_available(path, &HashSet::new())
}

pub(crate) fn inspect_inventory_with_available(
    path: &Path,
    external: &HashSet<String>,
) -> Result<Contributions> {
    inspect_impl(path, external, true)
}

pub(crate) fn inspect_with_available(
    path: &Path,
    external: &HashSet<String>,
) -> Result<Contributions> {
    inspect_impl(path, external, false)
}

fn inspect_impl(
    path: &Path,
    external: &HashSet<String>,
    include_inactive: bool,
) -> Result<Contributions> {
    inspect_file(std::fs::File::open(path)?, external, include_inactive).map(|(data, _)| data)
}

/// XML and localized labels from one private archive. This is consumed on
/// the first provider selection and is never shared between plugin launches.
pub(crate) struct WindowDescriptors {
    descriptors: HashMap<String, Vec<u8>>,
    texts: HashMap<String, String>,
    remaining: u64,
}

impl WindowDescriptors {
    pub(crate) fn resolve(self, external: &HashSet<String>) -> Result<Contributions> {
        let mut registry = Registry {
            texts: self.texts,
            ..Registry::default()
        };
        collect_declarations(
            &self.descriptors,
            &mut registry,
            &[],
            self.remaining,
            external,
            false,
        )
        .map(|(result, _)| result)
    }
}

pub(crate) fn inspect_file(
    mut file: std::fs::File,
    external: &HashSet<String>,
    include_inactive: bool,
) -> Result<(Contributions, Option<WindowDescriptors>)> {
    #[cfg(test)]
    metadata_ab::update(|counts| counts.source_opens += 1);
    ensure!(
        file.metadata()?.len() <= MAX_ARCHIVE_BYTES,
        "Plugin archive too large"
    );
    // Estimate the full window distribution, including resources outside lib/.
    // Extraction still enforces the actual byte budget on immutable snapshots.
    let distribution_bytes = {
        let mut archive = zip::ZipArchive::new(&mut file)?;
        ensure!(archive.len() <= 20000, "Too many archive entries");
        if archive.file_names().any(|name| name == "META-INF/plugin.xml") {
            archive.into_inner().metadata()?.len()
        } else {
            let mut size = 0u64;
            for index in 0..archive.len() {
                size = size.saturating_add(archive.by_index_raw(index)?.size());
            }
            size
        }
    };
    file.rewind()?;
    let staging = tempfile::Builder::new()
        .prefix("potpourri-metadata-")
        .tempdir()?;
    let mut budget = crate::bridge::MAX_PLUGIN_LIBRARIES_TOTAL;
    let libraries = crate::bridge::stage_libraries(file, staging.path(), &mut budget, 128)?;
    #[cfg(test)]
    metadata_ab::update(|counts| {
        counts.temporary_jar_creates += libraries.len();
        counts.temporary_jar_bytes += crate::bridge::MAX_PLUGIN_LIBRARIES_TOTAL - budget;
    });
    let mut descriptors = HashMap::new();
    let mut registry = Registry::default();
    let mut meta = 8 * MB;
    for library in &libraries {
        let file = std::fs::File::open(library)?;
        #[cfg(test)]
        metadata_ab::update(|counts| counts.temporary_jar_reads += 1);
        let mut jar = ZipArchive::new(file)?;
        ensure!(jar.len() <= 50000, "Too many JAR entries");
        let files = jar
            .file_names()
            .filter(|s| {
                *s == "META-INF/plugin.xml"
                    || (!s.contains('/') && s.ends_with(".xml"))
                    || (s.starts_with("messages/") && s.ends_with("Bundle.properties"))
            })
            .map(str::to_owned)
            .collect::<Vec<_>>();
        for name in files {
            let data = read(&mut jar, &name, &mut meta, MB)?;
            if name.ends_with(".properties") {
                for line in String::from_utf8_lossy(&data).lines() {
                    if let Some((key, value)) = line.split_once('=')
                        && key.ends_with(".text")
                        && (key.starts_with("action.") || key.starts_with("group."))
                    {
                        registry.texts.insert(key.to_string(), unescape(value));
                    }
                }
            } else {
                let previous = descriptors.insert(name.clone(), data);
                ensure!(
                    name != "META-INF/plugin.xml" || previous.is_none(),
                    "Ambiguous descriptor"
                );
            }
        }
    }
    let (mut result, can_resolve) = collect_declarations(
        &descriptors,
        &mut registry,
        &libraries,
        meta,
        external,
        include_inactive,
    )?;
    result.distribution_bytes = distribution_bytes;
    let snapshot = can_resolve.then_some(WindowDescriptors {
        descriptors,
        texts: registry.texts,
        remaining: meta,
    });
    Ok((result, snapshot))
}

fn collect_declarations(
    descriptors: &HashMap<String, Vec<u8>>,
    registry: &mut Registry,
    libraries: &[std::path::PathBuf],
    mut meta: u64,
    external: &HashSet<String>,
    include_inactive: bool,
) -> Result<(Contributions, bool)> {
    let main = descriptors
        .get("META-INF/plugin.xml")
        .context("Missing plugin descriptor")?;
    let doc = Document::parse(std::str::from_utf8(main)?)?;
    ensure!(
        doc.root_element().has_tag_name("idea-plugin"),
        "Invalid descriptor"
    );
    let mut requires = HashSet::new();
    let mut optional_dependencies = BTreeSet::new();
    let mut optional_modules = BTreeSet::new();
    let mut optional_module_requirements = BTreeMap::new();
    let plugin = doc
        .root_element()
        .children()
        .find(|child| child.has_tag_name("id"))
        .and_then(|child| child.text())
        .unwrap_or_default()
        .trim();
    collect_dependencies(&doc, &mut requires, &mut optional_dependencies);
    registry.xml(&doc)?;
    let (modules, provides) = local_content_modules(&doc, descriptors, plugin, external)?;
    let (frontend_graph, frontend_scan_error) = if include_inactive {
        match frontend::project(&modules, &provides, external) {
            Ok(graph) => (graph, None),
            Err(error) => (None, Some(error.to_string())),
        }
    } else {
        (None, None)
    };
    let mut inactive_descriptors = Vec::new();
    let mut run_declarations = Vec::new();
    let mut diagnostic_declarations = Vec::new();
    if include_inactive {
        collect_inventory_declarations(
            &doc, "META-INF/plugin.xml", true, &mut run_declarations, &mut diagnostic_declarations,
        )?;
    }
    for mut module in modules {
        let descriptor_id = format!("module:{}", module.name);
        let enabled = provides.contains(&descriptor_id);
        if include_inactive && let Some(descriptor) = module.descriptor.as_ref() {
            collect_inventory_declarations(
                descriptor, &descriptor_id, enabled, &mut run_declarations, &mut diagnostic_declarations,
            )?;
        }
        if include_inactive
            && !enabled
            && let Some(descriptor) = module.descriptor.take()
        {
            let missing_requirements = module
                .required
                .iter()
                .filter(|key| !provides.contains(*key) && !external.contains(*key))
                .cloned()
                .collect();
            let entry = InactiveContentModule {
                name: module.name.to_owned(),
                required_if_available: module.required_if_available.clone(),
                missing_requirements,
                excluded_frontend: !module.local,
                declared_actions: BTreeSet::new(),
                declared_bindings: Vec::new(),
                scan_error: None,
            };
            inactive_descriptors.push((entry, descriptor));
        }
        if !module.local || (module.required_if_available.is_some() && !enabled) {
            continue;
        }
        if module.optional {
            optional_modules.insert(module.name.to_owned());
            optional_module_requirements.insert(
                module.name.to_owned(),
                module.required.iter().cloned().collect(),
            );
        }
        if enabled && let Some(descriptor) = module.descriptor.as_ref() {
            if module.needs_activation_marker() {
                registry.enable_content_module(module.name);
            }
            registry.xml(descriptor)?;
        }
        optional_dependencies.extend(module.optional_dependencies);
        if module.required_by_archive {
            requires.extend(module.required);
        }
    }
    // A legacy provider may activate a fragment under META-INF which was not
    // read in the initial pass. Always rescan the approved handle in that case.
    let legacy = doc
        .root_element()
        .children()
        .any(|node| node.has_tag_name("depends") && node.attribute("config-file").is_some());
    ensure!(
        !libraries.is_empty() || (!legacy && !include_inactive),
        "Library files are required for legacy fragments or inventory"
    );
    if !optional_dependencies.is_empty() {
        let available = provides.union(external).cloned().collect();
        for_each_legacy_fragment(
            &doc,
            libraries
                .iter()
                .map(|library| Ok(std::fs::File::open(library)?)),
            &available,
            &mut meta,
            |file, descriptor| {
                if include_inactive {
                    collect_inventory_declarations(
                        descriptor, &format!("META-INF/{file}"), true, &mut run_declarations,
                        &mut diagnostic_declarations,
                    )?;
                }
                registry.xml(descriptor)?;
                registry.enable_legacy_fragment(file);
                Ok(())
            },
        )?;
    }
    if !registry.services.is_empty() || !registry.servers.is_empty() {
        let name = doc
            .root_element()
            .children()
            .find(|n| n.has_tag_name("name"))
            .and_then(|n| n.text())
            .unwrap_or("Plugin");
        let name: String = name.chars().filter(|c| !c.is_control()).take(100).collect();
        registry.windows.push(WindowSpec {
            extensions: vec![],
            id: format!("Services · {name}"),
            factory: "potpourri.ServicesWindow".into(),
            anchor: "bottom".into(),
            services: std::mem::take(&mut registry.services),
            servers: std::mem::take(&mut registry.servers),
        });
    }
    if !registry.windows.is_empty() {
        let mut extensions = registry.take_extensions()?;
        ensure!(
            extensions.len() + registry.bindings.len() <= 512,
            "Too many window bindings"
        );
        extensions.extend(registry.bindings.clone());
        for window in &mut registry.windows {
            window.extensions.clone_from(&extensions);
        }
    }
    let inactive_content_modules = inactive_descriptors
        .into_iter()
        .map(|(mut entry, descriptor)| {
            let scan = || -> Result<_> {
                let mut declarations = Registry {
                    points: registry.points.clone(),
                    ..Registry::default()
                };
                declarations.xml(&descriptor)?;
                let actions = descriptor
                    .descendants()
                    .filter(|node| {
                        node.has_tag_name("action")
                            && node
                                .ancestors()
                                .any(|parent| parent.has_tag_name("actions"))
                    })
                    .filter_map(|node| {
                        let class = node.attribute("class")?;
                        let id = node.attribute("id").unwrap_or(class);
                        (!class.is_empty() && class.len() <= 512 && id.len() <= 512)
                            .then(|| (id.to_owned(), class.to_owned()))
                    })
                    .collect();
                Ok((actions, declarations.action_bindings()?))
            };
            match scan() {
                Ok((actions, bindings)) => {
                    entry.declared_actions = actions;
                    entry.declared_bindings = bindings;
                }
                Err(error) => entry.scan_error = Some(error.to_string()),
            }
            entry
        })
        .collect();
    let mut result = registry.finish();
    result.library_count = libraries.len();
    result.inactive_content_modules = inactive_content_modules;
    result.frontend_graph = frontend_graph;
    result.frontend_scan_error = frontend_scan_error;
    if include_inactive {
        run_declarations.sort_unstable();
        run_declarations.dedup();
        mark_extension_classes(&mut run_declarations, &mut diagnostic_declarations, libraries)?;
        result.diagnostic_declarations = diagnostic_declarations;
        result.run_declarations = run_declarations;
    }
    requires.retain(|key| !provides.contains(key));
    result.provides = provides;
    result.requires = requires;
    result.optional_dependencies = optional_dependencies;
    result.optional_modules = optional_modules;
    result.optional_module_requirements = optional_module_requirements;
    Ok((result, external.is_empty() && !legacy && !include_inactive))
}

#[cfg(test)]
mod metadata_ab;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hyphenated_plugin_id_and_unqualified_reference_contributor() -> Result<()> {
        let xml = r#"<idea-plugin><id>demo-tools</id>
            <extensionPoints>
              <extensionPoint name="project" area="IDEA_PROJECT" interface="demo.Contract"/>
            </extensionPoints>
            <extensions defaultExtensionNs="com.intellij">
              <psi.referenceContributor implementation="demo.AllLanguages"/>
            </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        let bindings = registry.action_bindings()?;
        assert!(bindings.iter().any(|(key, value)| {
            key == "@projectExtensionPoint:demo-tools.project" && value == "demo.Contract"
        }));
        assert!(bindings.iter().any(|(key, value)| {
            key.starts_with("@psi.referenceContributor:any:") && value == "demo.AllLanguages"
        }));
        let invalid = xml.replace("demo.Contract", "demo.Bad-Contract");
        assert!(Registry::default().xml(&Document::parse(&invalid)?).is_err());
        Ok(())
    }

    #[test]
    fn project_extension_point_keeps_contract_and_order() -> Result<()> {
        let xml = r#"<idea-plugin><id>demo</id>
            <extensionPoints>
              <extensionPoint name="project" area="IDEA_PROJECT" interface="demo.Contract"/>
              <extensionPoint name="application" interface="demo.Global"/>
            </extensionPoints>
            <extensions defaultExtensionNs="demo">
              <project implementation="demo.Later" order="last"/>
              <project implementation="demo.Earlier" order="first"/>
            </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        let bindings = registry.action_bindings()?;
        assert_eq!(
            bindings,
            vec![
                ("demo.project".to_owned(), "demo.Earlier".to_owned()),
                ("demo.project".to_owned(), "demo.Later".to_owned()),
                ("@projectExtensionPoint:demo.project".to_owned(), "demo.Contract".to_owned()),
            ],
        );
        let conflict = xml
            .replace("demo.Global", "demo.Other")
            .replace("name=\"application\"", "name=\"project\" area=\"IDEA_PROJECT\"");
        assert!(Registry::default().xml(&Document::parse(&conflict)?).is_err());
        Ok(())
    }
    #[test]
    fn conditional_content_modules_use_only_available_service_providers() {
        let root = Document::parse(
            r#"<idea-plugin>
                <content>
                  <module name="sample.front" required-if-available="platform.split"/>
                  <module name="sample.back" required-if-available="platform.backend"/>
                  <module name="sample.absent" required-if-available="platform.backend"/>
                  <module name="platform.declared.only"/>
                  <module name="sample.phantom" required-if-available="platform.declared.only"/>
                </content>
               </idea-plugin>"#,
        )
        .unwrap();
        let descriptor = |implementation| {
            format!(
                r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">
                    <applicationService serviceInterface="sample.Service"
                      serviceImplementation="{implementation}"/>
                  </extensions></idea-plugin>"#
            )
            .into_bytes()
        };
        let descriptors = HashMap::from([
            ("sample.front.xml".to_owned(), descriptor("sample.Front")),
            ("sample.back.xml".to_owned(), descriptor("sample.Back")),
            (
                "sample.phantom.xml".to_owned(),
                descriptor("sample.Phantom"),
            ),
        ]);
        for (capability, expected) in [
            (None, None),
            (Some("module:platform.split"), Some("sample.Front")),
            (Some("module:platform.backend"), Some("sample.Back")),
        ] {
            let external = capability.into_iter().map(str::to_owned).collect();
            let (modules, provided) =
                local_content_modules(&root, &descriptors, "sample", &external).unwrap();
            assert!(!provided.contains("module:sample.absent"));
            assert!(!provided.contains("module:sample.phantom"));
            let mut registry = Registry::default();
            for module in modules {
                if provided.contains(&format!("module:{}", module.name))
                    && let Some(descriptor) = module.descriptor
                {
                    registry.xml(&descriptor).unwrap();
                }
            }
            let bindings: BTreeMap<_, _> =
                registry.action_bindings().unwrap().into_iter().collect();
            assert_eq!(
                bindings
                    .get("@applicationService:sample.Service")
                    .map(String::as_str),
                expected
            );
        }
    }

    #[test]
    fn promotion_preserves_platform_conditions_and_follows_local_requirements() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin>
                <dependencies><module name="sample.guarded"/></dependencies>
                <content>
                  <module name="sample.guarded" loading="optional" required-if-available="platform.backend"/>
                  <module name="sample.sibling"/>
                  <module name="sample.unrelated"/>
                </content>
               </idea-plugin>"#,
        )?;
        let descriptors = HashMap::from([
            (
                "sample.guarded.xml".into(),
                br#"<idea-plugin><dependencies>
                <module name="sample.sibling"/>
            </dependencies></idea-plugin>"#
                    .to_vec(),
            ),
            (
                "sample.sibling.xml".into(),
                br#"<idea-plugin><depends>sample.external</depends></idea-plugin>"#.to_vec(),
            ),
            (
                "sample.unrelated.xml".into(),
                br#"<idea-plugin><depends>sample.external</depends></idea-plugin>"#.to_vec(),
            ),
        ]);
        let (modules, provided) = local_content_modules(
            &root,
            &descriptors,
            "sample",
            &HashSet::from(["plugin:sample.external".into()]),
        )?;
        assert!(!provided.contains("module:sample.guarded"));
        assert!(provided.contains("module:sample.sibling"));
        assert!(modules.iter().all(|module| !module.required_by_archive));

        let (modules, provided) = local_content_modules(
            &root,
            &descriptors,
            "sample",
            &HashSet::from(["module:platform.backend".into()]),
        )?;
        assert!(provided.contains("module:sample.guarded"));
        assert!(provided.contains("module:sample.sibling"));
        assert!(!provided.contains("module:sample.unrelated"));
        let required = modules
            .iter()
            .filter(|module| module.required_by_archive)
            .map(|module| module.name)
            .collect::<Vec<_>>();
        assert_eq!(required, ["sample.guarded", "sample.sibling"]);
        Ok(())
    }

    #[test]
    fn concrete_service_bindings_keep_scope_and_explicit_mappings() -> Result<()> {
        let descriptor = Document::parse(
            r#"<idea-plugin>
                <extensions defaultExtensionNs="com.intellij">
                  <applicationService serviceImplementation="sample.Local"/>
                  <projectService serviceInterface="sample.Local" serviceImplementation="sample.Local"/>
                  <moduleService serviceImplementation="sample.Local"/>
                  <applicationService serviceImplementation="sample.Contract"/>
                  <applicationService serviceInterface="sample.Contract" serviceImplementation="sample.Impl"/>
                  <applicationService serviceImplementation="sample.Contract"/>
                  <applicationService serviceImplementation="sample.Remote" client="frontend"/>
                  <applicationService serviceImplementation="sample.Override" overrides="true"/>
                  <applicationService serviceImplementation="sample.Headless"
                                      headlessImplementation="sample.Other"/>
                  <applicationService serviceInterface="sample.NoImplementation"/>
                </extensions>
                <extensions>
                  <com.intellij.applicationService serviceImplementation="sample.Qualified"/>
                  <applicationService serviceImplementation="sample.Unqualified"/>
                </extensions>
                <extensions defaultExtensionNs="foreign">
                  <applicationService serviceImplementation="sample.Foreign"/>
                </extensions>
               </idea-plugin>"#,
        )?;
        let mut registry = Registry::default();
        registry.xml(&descriptor)?;
        assert_eq!(
            registry.action_bindings()?.into_iter().collect::<BTreeMap<_, _>>(),
            BTreeMap::from([
                ("@applicationService:sample.Contract".into(), "sample.Impl".into()),
                ("@applicationService:sample.Local".into(), "sample.Local".into()),
                ("@applicationService:sample.Qualified".into(), "sample.Qualified".into()),
                ("@moduleService:sample.Local".into(), "sample.Local".into()),
                ("@projectService:sample.Local".into(), "sample.Local".into()),
            ])
        );
        Ok(())
    }

    #[test]
    fn optional_concrete_services_require_the_complete_local_module() -> Result<()> {
        let root = Document::parse(
            r#"<idea-plugin><id>sample</id><content>
                <module name="sample.local"/>
                <module name="sample.absent"/>
                <module name="sample.frontend"/>
               </content></idea-plugin>"#,
        )?;
        let descriptors = HashMap::from([
            (
                "sample.local.xml".into(),
                br#"<idea-plugin><dependencies>
                  <module name="sample.runtime"/>
                  <plugin id="sample.provider"/>
                </dependencies><extensions defaultExtensionNs="com.intellij">
                  <applicationService serviceImplementation="sample.Service"/>
                </extensions></idea-plugin>"#
                    .to_vec(),
            ),
            (
                "sample.frontend.xml".into(),
                br#"<idea-plugin><dependencies>
                  <module name="intellij.platform.frontend"/>
                  <module name="sample.runtime"/>
                </dependencies><extensions defaultExtensionNs="com.intellij">
                  <applicationService serviceImplementation="sample.FrontendService"/>
                </extensions></idea-plugin>"#
                    .to_vec(),
            ),
        ]);
        for (providers, enabled) in [
            (vec![], false),
            (vec!["plugin:sample.provider"], false),
            (vec!["module:sample.runtime"], false),
            (
                vec!["plugin:sample.provider", "module:sample.runtime", "module:intellij.platform.frontend"],
                true,
            ),
        ] {
            let external = providers.into_iter().map(str::to_owned).collect();
            let (modules, provided) = local_content_modules(&root, &descriptors, "sample", &external)?;
            assert!(!provided.contains("module:sample.absent"));
            assert!(!provided.contains("module:sample.frontend"));
            let mut registry = Registry::default();
            for module in modules {
                if provided.contains(&format!("module:{}", module.name))
                    && let Some(descriptor) = module.descriptor
                {
                    registry.enable_content_module(module.name);
                    registry.xml(&descriptor)?;
                }
            }
            let bindings: BTreeMap<_, _> = registry.action_bindings()?.into_iter().collect();
            assert_eq!(bindings.contains_key("@activeContentModule:sample.local"), enabled);
            assert_eq!(bindings.contains_key("@applicationService:sample.Service"), enabled);
            assert!(!bindings.contains_key("@applicationService:sample.FrontendService"));
        }
        Ok(())
    }

    #[test]
    fn spellchecker_settings_extensions_use_platform_points() -> Result<()> {
        let xml = r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">
          <spellchecker.builtInDictionariesProvider implementation="sample.BuiltIn"/>
          <spellchecker.dictionaryLayersProvider implementation="sample.Layer" order="first"/>
          <spellchecker.dictionary.customDictionaryProvider implementation="sample.Custom"/>
          <spellchecker.dictionary.unrelatedProvider implementation="sample.Foreign"/>
        </extensions><extensions defaultExtensionNs="foreign">
          <spellchecker.dictionaryLayersProvider implementation="sample.Foreign"/>
        </extensions></idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        assert_eq!(
            registry.take_extensions()?,
            [
                (
                    "com.intellij.spellchecker.dictionaryLayersProvider".to_owned(),
                    "sample.Layer".to_owned(),
                ),
                (
                    "com.intellij.spellchecker.builtInDictionariesProvider".to_owned(),
                    "sample.BuiltIn".to_owned(),
                ),
                (
                    "com.intellij.spellchecker.dictionary.customDictionaryProvider".to_owned(),
                    "sample.Custom".to_owned(),
                ),
            ],
        );
        Ok(())
    }

    #[test]
    fn ast_factories_follow_language_and_namespace_boundaries() {
        let xml = r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <lang.ast.factory language="data" implementationClass="demo.Factory"/>
            <lang.ast.factory language="data" implementationClass="demo.Conflict"/>
          </extensions>
          <extensions>
            <com.intellij.lang.ast.factory language="other" implementationClass="demo.Other"/>
            <lang.ast.factory language="ignored" implementationClass="demo.MissingNamespace"/>
          </extensions>
          <extensions defaultExtensionNs="foreign">
            <lang.ast.factory language="ignored" implementationClass="demo.Foreign"/>
          </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml).unwrap()).unwrap();
        let bindings: BTreeMap<_, _> = registry.action_bindings().unwrap().into_iter().collect();
        assert_eq!(bindings.len(), 3);
        assert_eq!(
            bindings["@lang.ast.factory:data:demo.Factory"],
            "demo.Factory"
        );
        assert_eq!(
            bindings["@lang.ast.factory:data:demo.Conflict"],
            "demo.Conflict"
        );
        assert_eq!(bindings["@lang.ast.factory:other:demo.Other"], "demo.Other");
        let bad = r#"<idea-plugin><extensions><com.intellij.lang.ast.factory
          language="invalid:key" implementationClass="demo.Other"/></extensions></idea-plugin>"#;
        assert!(
            Registry::default()
                .xml(&Document::parse(bad).unwrap())
                .is_err()
        );
    }

    #[test]
    fn parser_definitions_preserve_conflicts_and_language_keys() {
        let xml = r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <lang.parserDefinition language="data" implementationClass="demo.Parser"/>
            <lang.parserDefinition language="dialect" implementationClass="demo.Parser"/>
            <lang.parserDefinition language="data" implementationClass="demo.OtherParser"/>
          </extensions>
          <extensions><com.intellij.lang.parserDefinition
             language="other" implementationClass="demo.OtherParser"/></extensions>
          <extensions defaultExtensionNs="unrelated">
            <lang.parserDefinition language="ignored" implementationClass="demo.WrongNamespace"/>
          </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml).unwrap()).unwrap();
        let bindings: BTreeMap<_, _> = registry.action_bindings().unwrap().into_iter().collect();
        assert_eq!(bindings.len(), 4);
        assert_eq!(
            bindings["@parserDefinition:data:demo.Parser"],
            "demo.Parser"
        );
        assert_eq!(
            bindings["@parserDefinition:data:demo.OtherParser"],
            "demo.OtherParser"
        );
        assert_eq!(
            bindings["@parserDefinition:dialect:demo.Parser"],
            "demo.Parser"
        );
        assert_eq!(
            bindings["@parserDefinition:other:demo.OtherParser"],
            "demo.OtherParser"
        );
    }

    #[test]
    fn code_style_providers_keep_their_application_scope_and_registration_order() -> Result<()> {
        let xml = r#"<idea-plugin><id>demo</id>
            <extensions defaultExtensionNs="com.intellij">
              <codeStyleSettingsProvider implementation="demo.Settings"/>
              <fileIndentOptionsProvider implementation="demo.Indent" order="last"/>
              <langCodeStyleSettingsProvider implementation="demo.Language"/>
              <langCodeStyleSettingsProvider implementation="demo.First" order="first"/>
            </extensions>
            <extensions>
              <com.intellij.fileIndentOptionsProvider implementation="demo.Earlier"/>
              <codeStyleSettingsProvider implementation="demo.Unqualified"/>
            </extensions>
            <extensions defaultExtensionNs="foreign">
              <fileIndentOptionsProvider implementation="demo.Foreign"/>
            </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        let bindings = registry.action_bindings()?;
        let names = bindings
            .iter()
            .map(|(key, value)| (key.as_str(), value.as_str()))
            .collect::<Vec<_>>();
        assert_eq!(
            names,
            [
                ("com.intellij.langCodeStyleSettingsProvider", "demo.First"),
                ("com.intellij.codeStyleSettingsProvider", "demo.Settings"),
                ("com.intellij.langCodeStyleSettingsProvider", "demo.Language"),
                ("com.intellij.fileIndentOptionsProvider", "demo.Earlier"),
                ("com.intellij.fileIndentOptionsProvider", "demo.Indent"),
            ]
        );
        Ok(())
    }

    #[test]
    fn completion_contributors_keep_platform_language_order_across_descriptors() -> Result<()> {
        let root = r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <completion.contributor language="Shell Script" implementationClass="demo.Zed"/>
            <completion.contributor language="Shell Script" implementationClass="demo.End" order="last"/>
            <completion.contributor language="any" implementationClass="demo.Global"/>
            <syntax.elementTypeConverter language="Shell Script" implementationClass="demo.Converter"/>
          </extensions>
          <extensions defaultExtensionNs="other">
            <completion.contributor language="any" implementationClass="demo.Foreign"/>
          </extensions>
        </idea-plugin>"#;
        let module = r#"<idea-plugin><extensions>
            <com.intellij.completion.contributor language="Shell Script" implementationClass="demo.Alpha"/>
            <com.intellij.completion.contributor language="Shell Script" implementationClass="demo.Start" order="first"/>
            <completion.contributor language="any" implementationClass="demo.NoNamespace"/>
        </extensions></idea-plugin>"#;
        let mut registry = Registry::default();
        for xml in [root, module] {
            registry.xml(&Document::parse(xml)?)?;
        }
        let bindings = registry.action_bindings()?;
        let contributors = |language: &str| {
            let prefix = format!("@com.intellij.completion.contributor:{language}:");
            bindings
                .iter()
                .filter(|(key, _)| key.starts_with(&prefix))
                .map(|(_, value)| value.as_str())
                .collect::<Vec<_>>()
        };
        assert_eq!(
            contributors("Shell Script"),
            ["demo.Start", "demo.Zed", "demo.Alpha", "demo.End"]
        );
        assert_eq!(contributors("any"), ["demo.Global"]);
        assert!(bindings.iter().any(|(key, value)| {
            key.starts_with("@com.intellij.syntax.elementTypeConverter:Shell Script:")
                && value == "demo.Converter"
        }));
        assert_eq!(bindings.len(), 6);
        Ok(())
    }

    #[test]
    fn psi_references_keep_language_and_keyed_providers_separate() -> Result<()> {
        let root = r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <psi.referenceContributor language="Shell Script" implementation="demo.Late" order="last"/>
            <psi.referenceContributor language="any" implementation="demo.Any"/>
            <referenceProviderType key="Path References Provider" implementationClass="demo.Path"/>
          </extensions>
          <extensions defaultExtensionNs="foreign">
            <psi.referenceContributor language="Shell Script" implementation="demo.Unrelated"/>
            <referenceProviderType key="Path References Provider" implementationClass="demo.Unrelated"/>
          </extensions>
        </idea-plugin>"#;
        let module = r#"<idea-plugin><extensions>
            <com.intellij.psi.referenceContributor language="Shell Script" implementation="demo.Ordinary"/>
            <com.intellij.psi.referenceContributor language="Shell Script" implementation="demo.Early" order="first"/>
            <com.intellij.referenceProviderType key="Path References Provider" implementationClass="demo.First" order="first"/>
        </extensions></idea-plugin>"#;
        let mut registry = Registry::default();
        for xml in [root, module] {
            registry.xml(&Document::parse(xml)?)?;
        }
        let bindings = registry.action_bindings()?;
        let values = |prefix: &str| {
            bindings
                .iter()
                .filter(|(key, _)| key.starts_with(prefix))
                .map(|(_, value)| value.as_str())
                .collect::<Vec<_>>()
        };
        assert_eq!(
            values("@psi.referenceContributor:Shell Script:"),
            ["demo.Early", "demo.Ordinary", "demo.Late"]
        );
        assert_eq!(values("@psi.referenceContributor:any:"), ["demo.Any"]);
        assert_eq!(
            values("@com.intellij.referenceProviderType:Path References Provider:"),
            ["demo.First", "demo.Path"]
        );
        assert_eq!(bindings.len(), 6);
        for invalid in [
            r#"<psi.referenceContributor language="x:y" implementation="demo.Reference"/>"#,
            r#"<psi.referenceContributor language="any" implementation="bad..name"/>"#,
            r#"<referenceProviderType key=" " implementationClass="demo.Path"/>"#,
            r#"<referenceProviderType key="x:y" implementationClass="demo.Path"/>"#,
        ] {
            let xml = format!(
                r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">{invalid}</extensions></idea-plugin>"#
            );
            assert!(
                Registry::default()
                    .xml(&Document::parse(&xml).unwrap())
                    .is_err()
            );
        }
        Ok(())
    }

    #[test]
    fn search_extensions_respect_namespace_and_order() -> Result<()> {
        let xml = r#"<idea-plugin>
            <extensions defaultExtensionNs="com.intellij">
                <fileBasedIndex implementation="demo.Index"/>
                <referencesSearch implementation="demo.Last" order="last"/>
                <referencesSearch implementation="demo.First" order="first"/>
            </extensions>
            <extensions defaultExtensionNs="foreign">
                <fileBasedIndex implementation="demo.Foreign"/>
            </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        let rows = registry.action_bindings()?;
        assert_eq!(rows.len(), 3);
        assert!(rows.contains(&("com.intellij.fileBasedIndex".to_owned(), "demo.Index".to_owned())));
        let names = rows.iter()
            .filter(|(point, _)| point == "com.intellij.referencesSearch")
            .map(|(_, name)| name.as_str())
            .collect::<Vec<_>>();
        assert_eq!(names, ["demo.First", "demo.Last"]);
        Ok(())
    }

    #[test]
    #[ignore = "requires the pinned Velocity archive"]
    fn pinned_velocity_index() -> Result<()> {
        let pins: serde_json::Value =
            serde_json::from_str(include_str!("../tests/fixtures/velocity-index.json"))?;
        let root = std::env::var("POTPOURRI_INDEX_ARCHIVES")?;
        let path = Path::new(&root).join(pins["archive"].as_str().unwrap());
        let snapshot = metadata_ab::pinned_copy(&path, pins["archive_sha256"].as_str().unwrap())?;
        let plugin = crate::bridge::Plugin::inspect_archive(&snapshot)?;
        let implementation = pins["implementation"].as_str().unwrap();
        let count = plugin.action_bindings().iter()
            .filter(|(point, name)| point == "com.intellij.fileBasedIndex" && name == implementation)
            .count();
        assert_eq!(count, 1);
        Ok(())
    }

    #[test]
    fn notification_ids_require_the_platform_namespace() -> Result<()> {
        let xml = r#"<idea-plugin>
            <extensions defaultExtensionNs="com.intellij">
                <statistics.notificationIdsHolder implementation="demo.First"/>
            </extensions>
            <extensions defaultExtensionNs="com.intellij.statistics">
                <notificationIdsHolder implementation="demo.Second"/>
            </extensions>
            <extensions defaultExtensionNs="foreign.statistics">
                <notificationIdsHolder implementation="demo.Foreign"/>
            </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml)?)?;
        let key = "com.intellij.statistics.notificationIdsHolder";
        assert_eq!(
            registry.action_bindings()?,
            vec![
                (key.to_owned(), "demo.First".to_owned()),
                (key.to_owned(), "demo.Second".to_owned()),
            ],
        );
        Ok(())
    }

    #[test]
    #[ignore = "requires the pinned notification provider archives"]
    fn pinned_notification_ids_respect_module_selection() -> Result<()> {
        let cases: Vec<serde_json::Value> =
            serde_json::from_str(include_str!("../tests/fixtures/notification-ids.json"))?;
        let root = std::env::var("POTPOURRI_NOTIFICATION_ARCHIVES")?;
        for case in cases {
            let path = Path::new(&root).join(case["archive"].as_str().unwrap());
            let snapshot = metadata_ab::pinned_copy(&path, case["archive_sha256"].as_str().unwrap())?;
            let plugin = crate::bridge::Plugin::inspect_archive(&snapshot)?;
            let name = case["implementation"].as_str().unwrap();
            let matches = |(point, class): &(String, String)| {
                point == "com.intellij.statistics.notificationIdsHolder" && class == name
            };
            let active = plugin
                .action_bindings()
                .iter()
                .filter(|pair| matches(pair))
                .count();
            let inventory = inspect_inventory(&snapshot)?;
            let inactive = inventory
                .inactive_content_modules
                .iter()
                .filter(|module| module.declared_bindings.iter().any(matches))
                .count();
            eprintln!("{name}: {active} active, {inactive} inactive");
            assert_eq!(active + inactive, 1, "{name}");
        }
        Ok(())
    }

    #[test]
    #[ignore = "requires the pinned Shell Script archive"]
    fn pinned_reference_respects_module_selection() -> Result<()> {
        let pins: serde_json::Value =
            serde_json::from_str(include_str!("../tests/fixtures/shell-reference.json"))?;
        let source = std::env::var("POTPOURRI_REFERENCE_ARCHIVE")?;
        let snapshot =
            metadata_ab::pinned_copy(Path::new(&source), pins["archive_sha256"].as_str().unwrap())?;
        let inventory = inspect_inventory(&snapshot)?;
        let action = crate::bridge::Plugin::inspect_archive(&snapshot)?;
        let key = format!(
            "@psi.referenceContributor:{}:",
            pins["language"].as_str().unwrap()
        );
        let name = pins["implementation"].as_str().unwrap();
        let matches =
            |(binding, class): &(String, String)| binding.starts_with(&key) && class == name;
        let active = action.action_bindings().iter().any(matches);
        let inactive = inventory
            .inactive_content_modules
            .iter()
            .filter(|module| module.declared_bindings.iter().any(matches))
            .collect::<Vec<_>>();
        assert_eq!(usize::from(active) + inactive.len(), 1);
        if let Some(module) = inactive.first() {
            assert_eq!(module.name, "intellij.sh.backend");
            assert!(module.scan_error.is_none());
            assert!(!module.missing_requirements.is_empty() || module.excluded_frontend);
        }
        eprintln!("Shell Script contributor selected by default: {active}");
        Ok(())
    }

    #[test]
    fn completion_bindings_reject_malformed_keys_and_class_names() {
        for (language, implementation) in [
            ("bad:key", "demo.Provider"),
            (" ", "demo.Provider"),
            ("any", "demo..Provider"),
            ("any", "demo.Provider:extra"),
        ] {
            let xml = format!(
                r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">
                  <completion.contributor language="{language}" implementationClass="{implementation}"/>
                </extensions></idea-plugin>"#
            );
            assert!(
                Registry::default()
                    .xml(&Document::parse(&xml).unwrap())
                    .is_err()
            );
        }
    }

    #[test]
    fn declared_converters_keep_descriptor_rank_and_order_per_language() {
        let xml = r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <syntax.elementTypeConverter language="data" implementationClass="demo.Zed"/>
            <syntax.elementTypeConverter language="data" implementationClass="demo.Alpha"/>
            <syntax.elementTypeConverter language="data" implementationClass="demo.Before" order="first"/>
            <syntax.elementTypeConverter language="data" implementationClass="demo.After" order="last"/>
            <syntax.elementTypeConverter language="dialect" implementationClass="demo.Dialect"/>
          </extensions>
          <extensions>
            <com.intellij.syntax.elementTypeConverter language="data" implementationClass="demo.More"/>
            <syntax.elementTypeConverter language="data" implementationClass="demo.NoNamespace"/>
          </extensions>
          <extensions defaultExtensionNs="other">
            <syntax.elementTypeConverter language="data" implementationClass="demo.WrongNamespace"/>
          </extensions>
        </idea-plugin>"#;
        let mut registry = Registry::default();
        registry.xml(&Document::parse(xml).unwrap()).unwrap();
        let bindings = registry.action_bindings().unwrap();
        let implementations = |id: &str| {
            let prefix = format!("@com.intellij.syntax.elementTypeConverter:{id}:");
            bindings
                .iter()
                .filter(|(key, _)| key.starts_with(&prefix))
                .map(|(_, value)| value.as_str())
                .collect::<Vec<_>>()
        };
        assert_eq!(
            implementations("data"),
            [
                "demo.Before",
                "demo.Zed",
                "demo.Alpha",
                "demo.More",
                "demo.After"
            ]
        );
        assert_eq!(implementations("dialect"), ["demo.Dialect"]);
        assert_eq!(bindings.len(), 6);
        for invalid in [
            xml.replace("language=\"data\"", "language=\"data:other\""),
            xml.replace("demo.Zed", "demo..Zed"),
        ] {
            assert!(
                Registry::default()
                    .xml(&Document::parse(&invalid).unwrap())
                    .is_err()
            );
        }
    }

    #[test]
    fn nested_and_anchored() {
        let mut r = Registry::default();
        r.xml(&Document::parse(r#"<idea-plugin><actions>
        <group id="top" popup="true" text="Demo"><add-to-group group-id="ToolsMenu"/><reference ref="later"/><separator/><group id="loop"><reference ref="top"/></group></group>
        <action id="later" text="Last" class="demo.Last"/>
        <action id="first" text="First" class="demo.First"><add-to-group group-id="top" anchor="before" relative-to-action="later"/></action>
        </actions><extensions><toolWindow id="Demo"/></extensions></idea-plugin>"#).unwrap()).unwrap();
        let c = r.finish();
        let Item::Group(name, children) = &c.menus["ToolsMenu"][0] else {
            panic!()
        };
        assert_eq!(name, "Demo");
        assert_eq!(children.len(), 2);
        assert!(matches!(&children[0],Item::Action{id,..} if id=="first"));
        assert_eq!(c.windows[0].id, "Demo");
    }
}
