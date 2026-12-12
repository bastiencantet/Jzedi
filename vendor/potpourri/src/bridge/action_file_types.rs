use anyhow::{Result, ensure};
use roxmltree::Document;
use std::collections::{BTreeSet, HashSet};

#[derive(Default)]
pub(super) struct ActionFileTypes {
    bindings: BTreeSet<(String, String)>,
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
