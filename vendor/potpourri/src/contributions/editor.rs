//! Editor extensions are bound on demand. A descriptor never causes a keystroke or a class load.
use super::{BTreeMap, BTreeSet, Node, Result, attr};
use anyhow::ensure;

#[derive(Default)]
pub(super) struct EditorBindings {
    groups: BTreeMap<String, Vec<Declaration>>,
    count: usize,
}

struct Declaration {
    implementation: String,
    id: String,
    order: String,
}

impl EditorBindings {
    pub(super) fn collect(&mut self, node: Node<'_, '_>, point: &str) -> Result<()> {
        let (prefix, class) = match point {
            "lang.syntaxHighlighterFactory"
            | "lang.syntaxHighlighter"
            | "lang.psiStructureViewFactory"
            | "lang.braceMatcher"
            | "lang.formatter"
            | "lang.elementManipulator"
            | "lang.foldingBuilder" => {
                let language = attr(
                    node,
                    if point == "lang.elementManipulator" {
                        "forClass"
                    } else {
                        "language"
                    },
                );
                ensure!(
                    !language.trim().is_empty()
                        && language.len() <= 128
                        && !language.chars().any(|c| c.is_control() || c == ':'),
                    "Invalid editor extension language"
                );
                (
                    format!("@com.intellij.{point}:{language}:"),
                    "implementationClass",
                )
            }
            "typedHandler" | "multiHostInjector" => {
                (format!("@com.intellij.{point}:"), "implementation")
            }
            _ => return Ok(()),
        };
        let implementation = attr(node, class);
        let id = attr(node, "id");
        let order = attr(node, "order");
        ensure!(
            implementation.len() <= 360
                && implementation.split('.').all(|segment| {
                    !segment.is_empty()
                        && segment
                            .chars()
                            .all(|c| c.is_alphanumeric() || matches!(c, '$' | '_'))
                })
                && id.len() <= 256
                && order.len() <= 512
                && !id.chars().chain(order.chars()).any(char::is_control),
            "Invalid editor extension binding"
        );
        let group = self.groups.entry(prefix).or_default();
        if group
            .iter()
            .any(|entry| entry.implementation == implementation)
        {
            // Some archives repeat content-module declarations in the main descriptor.
            return Ok(());
        }
        ensure!(self.count < 512, "Too many editor extensions");
        self.count += 1;
        group.push(Declaration {
            implementation: implementation.to_owned(),
            id: id.to_owned(),
            order: order.to_owned(),
        });
        Ok(())
    }

    pub(super) fn emit(self, bindings: &mut BTreeMap<String, String>) -> Result<()> {
        ensure!(
            bindings.len() + self.count <= 512,
            "Too many extension bindings"
        );
        for (prefix, entries) in self.groups {
            let sorted = order(&entries)?;
            for (position, index) in sorted.into_iter().enumerate() {
                bindings.insert(
                    format!("{prefix}{position:04}"),
                    entries[index].implementation.clone(),
                );
            }
        }
        Ok(())
    }
}

/// A stable topological order keeps descriptor order for independent registrations.
/// Missing anchors can belong to a disabled module and impose no ordering constraint.
fn order(entries: &[Declaration]) -> Result<Vec<usize>> {
    let count = entries.len();
    let mut ids = BTreeMap::new();
    for (index, item) in entries.iter().enumerate() {
        if !item.id.is_empty() {
            ids.entry(item.id.as_str()).or_insert(index);
        }
    }
    let mut edges = vec![BTreeSet::new(); count];
    let mut indegree = vec![0usize; count];
    let mut rank = vec![1; count];
    for (index, item) in entries.iter().enumerate() {
        for rule in item.order.split(',').map(str::trim) {
            let (source, target) = match rule {
                "first" => {
                    rank[index] = 0;
                    continue;
                }
                "last" => {
                    rank[index] = 2;
                    continue;
                }
                _ => match rule.split_once(' ') {
                    Some(("before", id)) if ids.contains_key(id.trim()) => (index, ids[id.trim()]),
                    Some(("after", id)) if ids.contains_key(id.trim()) => (ids[id.trim()], index),
                    _ => continue,
                },
            };
            if edges[source].insert(target) {
                indegree[target] += 1;
            }
        }
    }
    let mut available = (0..count)
        .filter(|&i| indegree[i] == 0)
        .map(|i| (rank[i], i))
        .collect::<BTreeSet<_>>();
    let mut result = Vec::with_capacity(count);
    while let Some((_, index)) = available.pop_first() {
        result.push(index);
        for &next in &edges[index] {
            indegree[next] -= 1;
            if indegree[next] == 0 {
                available.insert((rank[next], next));
            }
        }
    }
    ensure!(result.len() == count, "Cyclic editor extension ordering");
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contributions::{Document, Registry, metadata_ab};
    use std::path::Path;

    #[test]
    fn typed_handlers_follow_anchors_across_descriptors() -> Result<()> {
        let root = r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">
            <typedHandler implementation="sample.Last" order="last"/>
            <typedHandler implementation="sample.Right" order="after center"/>
            <typedHandler implementation="sample.Center" id="center"/>
            <typedHandler implementation="sample.Orphan" order="after missing"/>
        </extensions><extensions defaultExtensionNs="foreign">
            <typedHandler implementation="foreign.Handler"/>
        </extensions></idea-plugin>"#;
        let module = r#"<idea-plugin><extensions>
            <com.intellij.lang.elementManipulator forClass="sample.Element" implementationClass="sample.Manipulator"/>
            <com.intellij.lang.formatter language="L" implementationClass="sample.Formatter"/>
            <com.intellij.multiHostInjector implementation="sample.Injection"/>
            <com.intellij.lang.foldingBuilder language="L" implementationClass="sample.Folding"/>
            <com.intellij.typedHandler implementation="sample.First" order="first"/>
            <com.intellij.typedHandler implementation="sample.Left" order="before center, after missing"/>
            <com.intellij.typedHandler implementation="sample.Center" id="center"/>
            <com.intellij.lang.psiStructureViewFactory language="L" implementationClass="sample.Structure"/>
            <com.intellij.lang.syntaxHighlighter language="L" implementationClass="sample.Syntax"/>
            <com.intellij.lang.syntaxHighlighterFactory language="L" implementationClass="sample.Factory"/>
            <lang.syntaxHighlighterFactory language="L" implementationClass="unqualified.Factory"/>
        </extensions></idea-plugin>"#;
        let mut registry = Registry::default();
        for xml in [root, module] {
            registry.xml(&Document::parse(xml)?)?;
        }
        let bindings = registry.action_bindings()?;
        let values = |prefix: &str| {
            bindings
                .iter()
                .filter(|(k, _)| k.starts_with(prefix))
                .map(|(_, v)| v.as_str())
                .collect::<Vec<_>>()
        };
        assert_eq!(
            values("@com.intellij.typedHandler:"),
            [
                "sample.First",
                "sample.Orphan",
                "sample.Left",
                "sample.Center",
                "sample.Right",
                "sample.Last"
            ]
        );
        assert_eq!(
            values("@com.intellij.lang.syntaxHighlighter:L:"),
            ["sample.Syntax"]
        );
        assert_eq!(
            values("@com.intellij.lang.syntaxHighlighterFactory:L:"),
            ["sample.Factory"]
        );
        assert_eq!(
            values("@com.intellij.lang.psiStructureViewFactory:L:"),
            ["sample.Structure"]
        );
        assert_eq!(
            values("@com.intellij.multiHostInjector:"),
            ["sample.Injection"]
        );
        assert_eq!(
            values("@com.intellij.lang.foldingBuilder:L:"),
            ["sample.Folding"]
        );
        assert_eq!(
            values("@com.intellij.lang.elementManipulator:sample.Element:"),
            ["sample.Manipulator"]
        );
        assert_eq!(
            values("@com.intellij.lang.formatter:L:"),
            ["sample.Formatter"]
        );
        assert_eq!(bindings.len(), 13);
        Ok(())
    }

    #[test]
    fn invalid_or_cyclic_editor_bindings_are_rejected() {
        for declarations in [
            r#"<typedHandler implementation="not..valid"/>"#,
            r#"<lang.syntaxHighlighter language="bad:key" implementationClass="sample.Syntax"/>"#,
            r#"<lang.syntaxHighlighterFactory language="L" implementationClass="sample:invalid"/>"#,
            r#"<typedHandler implementation="sample.One" id="a" order="after b"/>
               <typedHandler implementation="sample.Two" id="b" order="after a"/>"#,
        ] {
            let xml = format!(
                r#"<idea-plugin><extensions defaultExtensionNs="com.intellij">{declarations}</extensions></idea-plugin>"#
            );
            let mut registry = Registry::default();
            let result = registry
                .xml(&Document::parse(&xml).unwrap())
                .and_then(|_| registry.action_bindings());
            assert!(result.is_err());
        }
    }

    #[test]
    #[ignore = "requires pinned local syntax highlighter archives"]
    fn pinned_syntax_bindings() -> Result<()> {
        let mut cases: Vec<serde_json::Value> = serde_json::from_str(include_str!(
            "../../tests/fixtures/syntax-highlighters.json"
        ))?;
        cases.push(serde_json::from_str(include_str!(
            "../../tests/fixtures/docker-braces.json"
        ))?);
        cases.push(serde_json::from_str(include_str!(
            "../../tests/fixtures/docker-structure.json"
        ))?);
        cases.push(serde_json::from_str(include_str!(
            "../../tests/fixtures/dotenv-folding.json"
        ))?);
        let archives = std::env::var("POTPOURRI_SYNTAX_ARCHIVES")?;
        for case in cases {
            let source = Path::new(&archives).join(case["archive"].as_str().unwrap());
            let snapshot =
                metadata_ab::pinned_copy(&source, case["archive_sha256"].as_str().unwrap())?;
            let plugin = crate::bridge::Plugin::inspect_archive(&snapshot)?;
            let prefix = format!(
                "@{}:{}:",
                case["extension"].as_str().unwrap(),
                case["language"].as_str().unwrap()
            );
            let implementation = case["implementation"].as_str().unwrap();
            let found = |(key, class): &(String, String)| {
                key.starts_with(&prefix) && class == implementation
            };
            let active = plugin
                .action_bindings()
                .iter()
                .filter(|pair| found(pair))
                .count();
            let inventory = crate::contributions::inspect_inventory(&snapshot)?;
            let declared = inventory
                .inactive_content_modules
                .iter()
                .filter(|m| m.declared_bindings.iter().any(found))
                .count();
            eprintln!("{implementation}: {active} active, {declared} inactive declarations");
            assert!(active <= 1 && active + declared > 0);
        }
        Ok(())
    }
}
