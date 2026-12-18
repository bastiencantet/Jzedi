//! Diagnostic extension inventory. This never instantiates plugin classes or enables modules.
use super::{Contributions, attr};
use anyhow::{Result, ensure};
use roxmltree::Node;

#[derive(Debug, PartialEq, Eq)]
pub struct DiagnosticDeclaration {
    pub extension_point: &'static str,
    pub implementation: String,
    pub descriptor: String,
    pub language: Option<String>,
    pub short_name: Option<String>,
    pub level: Option<String>,
    pub apply_to_dialects: bool,
    pub enabled_by_default: bool,
    pub descriptor_selected: bool,
    /// Only the presence of the class entry was checked, not the JVM linkage.
    pub class_in_archive: bool,
}

impl Contributions {
    /// Select diagnostic candidates using the inventory's module graph and the SDK defaults.
    /// The caller supplies the actual base language IDs from the active language, if any.
    pub fn default_diagnostics_for<'a>(
        &'a self,
        language: &'a str,
        base_languages: &'a [&str],
    ) -> impl Iterator<Item = &'a DiagnosticDeclaration> {
        self.diagnostic_declarations.iter().filter(move |entry| {
            entry.descriptor_selected
                && entry.class_in_archive
                && entry.enabled_by_default
                && entry.language.as_deref().is_none_or(|id| {
                    id == language || (entry.apply_to_dialects && base_languages.contains(&id))
                })
        })
    }
}

pub(super) fn collect(
    node: Node<'_, '_>,
    point: &str,
    descriptor: &str,
    descriptor_selected: bool,
    declarations: &mut Vec<DiagnosticDeclaration>,
) -> Result<()> {
    let extension_point = match point {
        "localInspection" => "com.intellij.localInspection",
        "annotator" => "com.intellij.annotator",
        "externalAnnotator" => "com.intellij.externalAnnotator",
        _ => return Ok(()),
    };
    let implementation = attr(node, "implementationClass");
    let language = attr(node, "language");
    let short_name = attr(node, "shortName");
    let level = attr(node, "level");
    if implementation.len() > 512
        || !implementation.split('.').all(|segment| {
            !segment.is_empty()
                && segment
                    .chars()
                    .all(|c| c.is_alphanumeric() || matches!(c, '$' | '_'))
        })
        || [language, short_name, level]
            .iter()
            .any(|value| value.len() > 128 || value.chars().any(char::is_control))
        || (!language.is_empty() && language.trim().is_empty())
        || (point != "localInspection" && language.is_empty())
    {
        return Ok(());
    }
    ensure!(
        declarations.len() < 8192,
        "Too many diagnostic declarations in inventory"
    );
    let inspection = point == "localInspection";
    declarations.push(DiagnosticDeclaration {
        extension_point,
        implementation: implementation.to_owned(),
        descriptor: descriptor.to_owned(),
        language: (!language.is_empty()).then(|| language.to_owned()),
        short_name: (!short_name.is_empty()).then(|| short_name.to_owned()),
        level: (!level.is_empty()).then(|| level.to_owned()),
        apply_to_dialects: !inspection
            || node
                .attribute("applyToDialects")
                .is_none_or(|v| v == "true"),
        enabled_by_default: !inspection || attr(node, "enabledByDefault") == "true",
        descriptor_selected,
        class_in_archive: false,
    });
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::contributions::{
        collect_inventory_declarations, inspect_inventory, inspect_inventory_with_available,
        mark_extension_classes, metadata_ab,
    };
    use roxmltree::Document;
    use std::{io::Write, path::Path};
    use zip::{ZipWriter, write::FileOptions};

    #[test]
    fn diagnostic_inventory_separates_registration_selection_and_class_presence() -> Result<()> {
        let doc = Document::parse(
            r#"<idea-plugin>
          <extensions defaultExtensionNs="com.intellij">
            <localInspection language="JSON" enabledByDefault="true" implementationClass="demo.One"/>
            <localInspection language="JSON" enabledByDefault="true" applyToDialects="false"
                shortName="Exact" level="WEAK WARNING" implementationClass="demo.Exact"/>
            <localInspection enabledByDefault="true" implementationClass="demo.All"/>
            <localInspection language="JSON" implementationClass="demo.Off"/>
            <annotator language="JSON" implementationClass="demo.Annotator"/>
            <externalAnnotator language="JSON" implementationClass="demo.Missing"/>
            <localInspection language="JSON" enabledByDefault="true" implementationClass="../NotAClass"/>
            <runLineMarkerContributor language="JSON" implementationClass="demo.One"/>
          </extensions>
          <extensions defaultExtensionNs="other">
            <annotator language="JSON" implementationClass="demo.Foreign"/>
          </extensions>
          <extensions>
            <com.intellij.annotator language="XML" implementationClass="demo.Exact"/>
          </extensions>
        </idea-plugin>"#,
        )?;
        let inactive = Document::parse(
            r#"<idea-plugin><extensions>
            <com.intellij.annotator language="JSON" implementationClass="demo.Inactive"/>
        </extensions></idea-plugin>"#,
        )?;
        let mut inventory = Contributions::default();
        for (doc, selected) in [(&doc, true), (&inactive, false)] {
            collect_inventory_declarations(
                doc,
                if selected { "main" } else { "module:extra" },
                selected,
                &mut inventory.run_declarations,
                &mut inventory.diagnostic_declarations,
            )?;
        }
        let folder = tempfile::tempdir()?;
        let library = folder.path().join("providers.jar");
        let mut jar = ZipWriter::new(std::fs::File::create(&library)?);
        for name in ["One", "Exact", "Off", "All", "Annotator", "Inactive"] {
            jar.start_file(format!("demo/{name}.class"), FileOptions::default())?;
            jar.write_all(b"inventory entry only")?;
        }
        jar.finish()?;
        mark_extension_classes(
            &mut inventory.run_declarations,
            &mut inventory.diagnostic_declarations,
            &[library],
        )?;
        assert_eq!(inventory.diagnostic_declarations.len(), 8);
        assert!(inventory.run_declarations[0].class_in_archive);
        let exact = &inventory.diagnostic_declarations[1];
        assert_eq!(exact.short_name.as_deref(), Some("Exact"));
        assert_eq!(exact.level.as_deref(), Some("WEAK WARNING"));
        let selected = inventory
            .default_diagnostics_for("JSON", &[])
            .map(|entry| entry.implementation.as_str())
            .collect::<Vec<_>>();
        assert_eq!(
            selected,
            ["demo.One", "demo.Exact", "demo.All", "demo.Annotator"]
        );
        let dialect = inventory
            .default_diagnostics_for("JSON5", &["JSON"])
            .map(|entry| entry.implementation.as_str())
            .collect::<Vec<_>>();
        assert_eq!(dialect, ["demo.One", "demo.All", "demo.Annotator"]);
        assert!(!inventory.diagnostic_declarations[5].class_in_archive);
        assert!(!inventory.diagnostic_declarations[7].descriptor_selected);
        Ok(())
    }

    #[test]
    #[ignore = "requires the pinned local inspection archive"]
    fn pinned_inspection_tracks_optional_module_selection() -> Result<()> {
        let pins: serde_json::Value =
            serde_json::from_str(include_str!("../../tests/fixtures/local-inspection.json"))?;
        let archive = std::env::var("POTPOURRI_INSPECTION_ARCHIVE")?;
        let snapshot = metadata_ab::pinned_copy(
            Path::new(&archive),
            pins["archive_sha256"].as_str().unwrap(),
        )?;
        let initial = inspect_inventory(&snapshot)?;
        let registered = initial
            .diagnostic_declarations
            .iter()
            .find(|entry| entry.implementation == pins["implementation"])
            .expect("registered inspection");
        assert!(registered.class_in_archive && registered.enabled_by_default);
        assert_eq!(
            registered.short_name.as_deref(),
            pins["short_name"].as_str()
        );
        assert_eq!(registered.language.as_deref(), pins["language"].as_str());
        assert!(!registered.descriptor_selected);
        let module = registered.descriptor.strip_prefix("module:").unwrap();
        let needs = &initial.optional_module_requirements[module];
        // Supply a hypothetical graph for the metadata pass only. This does not install dependencies.
        let available = needs.iter().cloned().collect();
        let selected = inspect_inventory_with_available(&snapshot, &available)?;
        assert!(
            selected
                .default_diagnostics_for("JSON", &[])
                .any(|entry| entry.implementation == registered.implementation)
        );
        assert!(
            !selected
                .default_diagnostics_for("XML", &[])
                .any(|entry| entry.implementation == registered.implementation)
        );
        Ok(())
    }
}
