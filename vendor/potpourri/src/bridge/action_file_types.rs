use super::{DESCRIPTOR, MIB, read_module_descriptors, resource};
use anyhow::{Context, Result, ensure};
use roxmltree::Document;
use std::collections::{BTreeSet, HashSet};
use std::{fs::File, ops::Range, path::PathBuf};
use zip::ZipArchive;

#[derive(Default)]
pub(super) struct ActionFileTypes {
    bindings: BTreeSet<(String, String)>,
}

/// Read only associations owned by providers in the approved classpath. Neither
/// their actions nor their services are installed into the primary descriptor.
pub(super) fn collect_providers(
    jars: &[PathBuf],
    providers: &[Range<usize>],
    available: &HashSet<String>,
    bindings: &mut Vec<(String, String)>,
) -> Result<()> {
    let Some(first) = providers.first() else {
        return Ok(());
    };
    let mut types = ActionFileTypes::default();
    let mut seen: HashSet<String> = HashSet::new();
    let mut entries = 0usize;
    let mut fragment_budget = 8 * MIB;
    for (index, group) in std::iter::once(0..first.start)
        .chain(providers.iter().cloned())
        .enumerate()
    {
        let jars = &jars[group];
        let mut classes = HashSet::new();
        let mut xml = None;
        for jar in jars {
            let mut archive = ZipArchive::new(File::open(jar)?)?;
            entries = entries.saturating_add(archive.len());
            ensure!(entries <= 100_000, "Too many entries in action classpath");
            classes.extend(
                archive
                    .file_names()
                    .filter(|name| {
                        name.ends_with(".class") && name.len() <= 518 && !seen.contains(*name)
                    })
                    .map(str::to_owned),
            );
            if index != 0 && archive.file_names().any(|name| name == DESCRIPTOR) {
                ensure!(
                    xml.is_none(),
                    "Multiple provider descriptors in one archive"
                );
                xml = Some(resource(
                    &mut archive,
                    DESCRIPTOR,
                    MIB,
                    &mut fragment_budget,
                )?);
            }
        }
        if index != 0 {
            let xml = xml.context("Missing provider descriptor")?;
            let document = Document::parse(std::str::from_utf8(&xml)?)?;
            let root = document.root_element();
            ensure!(
                root.has_tag_name("idea-plugin"),
                "Invalid provider descriptor"
            );
            let id = root
                .children()
                .find(|node| node.has_tag_name("id"))
                .and_then(|node| node.text())
                .unwrap_or_default()
                .trim();
            types.collect(&document, &classes)?;
            let names = crate::contributions::content_declarations(&document)
                .map(|(_, name)| format!("{name}.xml"))
                .collect();
            let descriptors = read_module_descriptors(jars, names)?;
            let (modules, provided) = crate::contributions::local_content_modules(
                &document,
                &descriptors,
                id,
                available,
            )?;
            for module in modules {
                if provided.contains(&format!("module:{}", module.name))
                    && let Some(descriptor) = module.descriptor.as_ref()
                {
                    types.collect(descriptor, &classes)?;
                }
            }
            let active = provided.union(available).cloned().collect();
            crate::contributions::for_each_legacy_fragment(
                &document,
                jars.iter().map(|path| Ok(File::open(path)?)),
                &active,
                &mut fragment_budget,
                |_, descriptor| types.collect(descriptor, &classes),
            )?;
        }
        seen.extend(classes);
    }
    types.extend(bindings)
}

fn symbol(name: &str) -> bool {
    !name.is_empty()
        && name
            .chars()
            .all(|character| character.is_alphanumeric() || character == '_' || character == '$')
}

fn basename(name: &str) -> bool {
    !name.is_empty()
        && name.len() <= 255
        && !matches!(name, "." | "..")
        && !name
            .chars()
            .any(|c| c.is_control() || matches!(c, '/' | '\\' | '*' | '?' | '[' | ']' | ':'))
}

impl ActionFileTypes {
    pub(super) fn collect(
        &mut self,
        document: &Document<'_>,
        classes: &HashSet<String>,
    ) -> Result<()> {
        for extension_group in document
            .root_element()
            .children()
            .filter(|node| node.has_tag_name("extensions"))
        {
            for node in extension_group.children().filter(|node| {
                node.has_tag_name("com.intellij.fileType")
                    || (node.has_tag_name("fileType")
                        && extension_group.attribute("defaultExtensionNs") == Some("com.intellij"))
            }) {
                let (Some(class), Some(field)) = (
                    node.attribute("implementationClass"),
                    node.attribute("fieldName"),
                ) else {
                    continue;
                };
                if class.len() > 400
                    || field.len() > 100
                    || !class.split('.').all(symbol)
                    || !symbol(field)
                    || !classes.contains(&format!("{}.class", class.replace('.', "/")))
                {
                    continue;
                }
                let implementation = format!("{class}#{field}");
                for (attribute, kind) in [
                    ("extensions", "suffix"),
                    ("fileNames", "name"),
                    ("patterns", "pattern"),
                ] {
                    for selector in node
                        .attribute(attribute)
                        .unwrap_or_default()
                        .split(';')
                        .map(str::trim)
                    {
                        let (kind, selector) = if kind == "pattern" {
                            if let Some(suffix) = selector.strip_prefix("*.") {
                                ("suffix", suffix)
                            } else {
                                ("name", selector)
                            }
                        } else {
                            (kind, selector)
                        };
                        if !basename(selector) || kind == "suffix" && selector.starts_with('.') {
                            continue;
                        }
                        self.bindings.insert((
                            format!("@actionFileType:{kind}:{selector}"),
                            implementation.clone(),
                        ));
                        ensure!(
                            self.bindings.len() <= 128,
                            "Too many action file type bindings"
                        );
                    }
                }
            }
        }
        Ok(())
    }

    pub(super) fn extend(self, bindings: &mut Vec<(String, String)>) -> Result<()> {
        ensure!(
            bindings.len() + self.bindings.len() <= 512,
            "Too many action bindings"
        );
        bindings.extend(self.bindings);
        Ok(())
    }
}
