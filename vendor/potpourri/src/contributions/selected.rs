//! Pinned, descriptor-only inspection of a declared split plugin module.

use super::{
    MAX_ARCHIVE_BYTES, MB, OptionalDependency, collect_dependencies, content_declarations,
};
use crate::{
    DESCRIPTOR,
    bridge::{
        MAX_PLUGIN_LIBRARIES_TOTAL,
        archive_layout::{copy_metadata_library, find_metadata_libraries},
    },
};
use anyhow::{Context, Result, ensure};
use roxmltree::Document;
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeSet, HashSet},
    fs::File,
    io::{self, Read, Seek},
    path::Path,
};
use zip::ZipArchive;

/// Declarations from one root JAR and one explicitly selected content JAR.
#[derive(Debug)]
pub struct SelectedModuleInventory {
    pub root_sha256: String,
    pub module_sha256: String,
    pub module_member: String,
    pub loading: Option<String>,
    pub required_if_available: Option<String>,
    pub visibility: Option<String>,
    pub root_requires: BTreeSet<String>,
    pub module_requires: BTreeSet<String>,
    pub root_optional: BTreeSet<OptionalDependency>,
    pub module_optional: BTreeSet<OptionalDependency>,
}

/// Inspect an authenticated outer ZIP and its canonical split module JAR.
/// This does not resolve dependencies, scan other JARs, or admit the archive for execution.
pub fn inspect_selected_module(
    path: &Path,
    expected_sha256: &str,
    root_member: &str,
    module: &str,
    plugin_id: &str,
    plugin_version: &str,
) -> Result<SelectedModuleInventory> {
    ensure!(
        expected_sha256.len() == 64
            && expected_sha256
                .bytes()
                .all(|b| b.is_ascii_hexdigit() && !b.is_ascii_uppercase()),
        "Expected an independently pinned lowercase SHA-256"
    );
    ensure!(
        path.symlink_metadata()?.is_file(),
        "Expected a regular plugin ZIP"
    );
    ensure!(
        !module.is_empty()
            && module.len() <= 128
            && module.as_bytes()[0].is_ascii_alphanumeric()
            && module
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'.')),
        "Invalid split module name"
    );
    let (library, _) = root_member
        .rsplit_once('/')
        .filter(|(parent, leaf)| {
            (*parent == "lib" || parent.ends_with("/lib")) && leaf.ends_with(".jar")
        })
        .context("Expected an exact root JAR under lib/")?;
    let module_member = format!("{library}/modules/{module}.jar");
    let mut input = File::open(path)?;
    verify_archive(&mut input, expected_sha256)?;
    let mut outer = ZipArchive::new(input).context("Open pinned plugin ZIP")?;
    let [root_index, module_index] =
        find_metadata_libraries(&mut outer, [root_member, &module_member])?;
    let mut byte_budget = MAX_PLUGIN_LIBRARIES_TOTAL;
    let mut meta = 8 * MB;
    let (root_xml, root_sha256) = descriptor(
        &mut outer,
        root_index,
        DESCRIPTOR,
        &mut byte_budget,
        &mut meta,
    )
    .context("Reading selected plugin root descriptor")?;
    let root = Document::parse(std::str::from_utf8(&root_xml)?)
        .context("Parsing selected plugin root XML")?;
    ensure!(
        root.root_element().has_tag_name("idea-plugin")
            && text_is_unique(&root, "id", plugin_id)
            && text_is_unique(&root, "version", plugin_version),
        "Selected plugin identity or version differs from the pin"
    );
    let mut declaration = None;
    for (index, (node, name)) in content_declarations(&root).enumerate() {
        ensure!(index < 512, "Too many content modules");
        if name == module {
            ensure!(
                declaration.replace(node).is_none(),
                "Ambiguous module declaration"
            );
        }
    }
    let declaration = declaration.context("Selected module is not declared by the root")?;
    let mut inline = declaration.children().filter(significant);
    let embedded = inline.next();
    ensure!(
        embedded.is_none_or(|node| node.is_text()) && inline.next().is_none(),
        "Ambiguous inline module descriptor"
    );

    let descriptor_name = format!("{module}.xml");
    let (module_xml, module_sha256) = descriptor(
        &mut outer,
        module_index,
        &descriptor_name,
        &mut byte_budget,
        &mut meta,
    )
    .context("Reading selected content module descriptor")?;
    let content = Document::parse(std::str::from_utf8(&module_xml)?)
        .context("Parsing selected content module XML")?;
    ensure!(
        content.root_element().has_tag_name("idea-plugin")
            && !content
                .root_element()
                .children()
                .any(|node| node.has_tag_name("id") || node.has_tag_name("version")),
        "Expected a split module descriptor without another plugin identity"
    );
    if let Some(node) = embedded {
        let xml = node.text().context("Missing inline module XML")?.trim();
        ensure!(
            xml.len() as u64 <= MB,
            "Inline module metadata exceeds limit"
        );
        let mirror = Document::parse(xml).context("Parsing inline content module XML")?;
        ensure!(
            same_descriptor(&mirror, &content),
            "Inline and external module descriptors disagree"
        );
    }
    verify_archive(&mut outer.into_inner(), expected_sha256)?;
    let (root_requires, root_optional) = declared_requirements(&root);
    let (module_requires, module_optional) = declared_requirements(&content);
    Ok(SelectedModuleInventory {
        root_sha256,
        module_sha256,
        module_member,
        loading: declaration.attribute("loading").map(str::to_owned),
        required_if_available: declaration
            .attribute("required-if-available")
            .map(str::to_owned),
        visibility: content
            .root_element()
            .attribute("visibility")
            .map(str::to_owned),
        root_requires,
        module_requires,
        root_optional,
        module_optional,
    })
}

fn significant(node: &roxmltree::Node<'_, '_>) -> bool {
    !node.is_comment() && !(node.is_text() && node.text().is_none_or(|s| s.trim().is_empty()))
}

// Product builds can mirror a split descriptor as CDATA with generated comments removed.
// In preorder, child counts distinguish a changed parent even when the element sequence matches.
fn same_descriptor<'a, 'input: 'a>(
    left: &'a Document<'input>,
    right: &'a Document<'input>,
) -> bool {
    let shape = |node: roxmltree::Node<'a, 'input>| {
        let mut attributes = node
            .attributes()
            .map(|attribute| (attribute.namespace(), attribute.name(), attribute.value()))
            .collect::<Vec<_>>();
        attributes.sort_unstable();
        (
            node.node_type(),
            node.tag_name(),
            attributes,
            node.children().filter(significant).count(),
            node.is_text().then(|| node.text()),
            node.pi(),
        )
    };
    left.descendants()
        .filter(significant)
        .map(shape)
        .eq(right.descendants().filter(significant).map(shape))
}

fn text_is_unique(doc: &Document<'_>, tag: &str, expected: &str) -> bool {
    let mut matching = doc
        .root_element()
        .children()
        .filter(|node| node.has_tag_name(tag));
    !expected.is_empty()
        && matching.next().and_then(|node| node.text()).map(str::trim) == Some(expected)
        && matching.next().is_none()
}

fn declared_requirements(doc: &Document<'_>) -> (BTreeSet<String>, BTreeSet<OptionalDependency>) {
    let mut required = HashSet::new();
    let mut optional = BTreeSet::new();
    collect_dependencies(doc, &mut required, &mut optional);
    (required.into_iter().collect(), optional)
}

fn verify_archive(input: &mut File, expected_sha256: &str) -> Result<()> {
    let metadata = input.metadata()?;
    ensure!(
        metadata.is_file() && metadata.len() <= MAX_ARCHIVE_BYTES,
        "Expected a bounded plugin ZIP"
    );
    input.rewind()?;
    let mut digest = Sha256::new();
    let count = io::copy(&mut (&mut *input).take(MAX_ARCHIVE_BYTES + 1), &mut digest)?;
    ensure!(
        count == metadata.len() && format!("{:x}", digest.finalize()) == expected_sha256,
        "Pinned archive mismatch"
    );
    input.rewind()?;
    Ok(())
}

fn descriptor(
    outer: &mut ZipArchive<File>,
    index: usize,
    name: &str,
    byte_budget: &mut u64,
    meta: &mut u64,
) -> Result<(Vec<u8>, String)> {
    let (mut library, size) = copy_metadata_library(outer, index, byte_budget)?;
    let mut digest = Sha256::new();
    ensure!(
        io::copy(&mut library, &mut digest)? == size,
        "Incomplete selected JAR"
    );
    library.rewind()?;
    let mut jar = ZipArchive::new(library).context("Invalid selected nested JAR")?;
    ensure!(jar.len() <= 50_000, "Too many JAR entries");
    let mut selected = None;
    for index in 0..jar.len() {
        let entry = jar.by_index_raw(index)?;
        if entry.name().eq_ignore_ascii_case(name) {
            ensure!(
                entry.name() == name && selected.is_none(),
                "Ambiguous selected XML descriptor"
            );
            ensure!(
                matches!(
                    entry.unix_mode().unwrap_or_default() & 0o170000,
                    0 | 0o100000
                ),
                "Selected XML descriptor is not a regular file"
            );
            selected = Some(entry.size());
        }
    }
    let size = selected.context("Missing selected XML descriptor")?;
    let bytes = super::read(&mut jar, name, meta, MB)?;
    ensure!(
        bytes.len() as u64 == size,
        "Incomplete selected XML descriptor"
    );
    Ok((bytes, format!("{:x}", digest.finalize())))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Cursor, Write};
    use zip::{ZipWriter, write::FileOptions};

    const ROOT: &str = "Fixture/lib/root.jar";
    const MODULE: &str = "fixture.extra";
    const MODULE_JAR: &str = "Fixture/lib/modules/fixture.extra.jar";
    const ROOT_XML: &[u8] = br#"<idea-plugin><id>fixture</id><version>1</version>
        <depends>base.plugin</depends>
        <content><module name="fixture.extra" required-if-available="fixture.backend"/></content>
        </idea-plugin>"#;
    const MODULE_XML: &[u8] = br#"<idea-plugin visibility="internal">
        <dependencies><module name="fixture.backend"/></dependencies>
        <depends optional="true" config-file="optional.xml">other.plugin</depends>
        </idea-plugin>"#;

    fn zip_data(entries: &[(&str, &[u8])]) -> Result<Vec<u8>> {
        let mut zip = ZipWriter::new(Cursor::new(Vec::new()));
        for (name, value) in entries {
            zip.start_file(*name, FileOptions::default())?;
            zip.write_all(value)?;
        }
        Ok(zip.finish()?.into_inner())
    }

    fn fixture(entries: &[(&str, &[u8])]) -> Result<(tempfile::NamedTempFile, String)> {
        let bytes = zip_data(entries)?;
        let pin = format!("{:x}", Sha256::digest(&bytes));
        let mut archive = tempfile::NamedTempFile::new()?;
        archive.write_all(&bytes)?;
        archive.flush()?;
        Ok((archive, pin))
    }

    fn inventory(
        archive: &tempfile::NamedTempFile,
        sha: &str,
        plugin: &str,
    ) -> Result<SelectedModuleInventory> {
        inspect_selected_module(archive.path(), sha, ROOT, MODULE, plugin, "1")
    }

    #[test]
    fn selected_module_reads_only_pinned_descriptor_members() -> Result<()> {
        let root = zip_data(&[(DESCRIPTOR, ROOT_XML)])?;
        let module = zip_data(&[("fixture.extra.xml", MODULE_XML)])?;
        let mut entries = vec![(ROOT, root.as_slice()), (MODULE_JAR, module.as_slice())];
        let unrelated = (0..129)
            .map(|index| format!("Fixture/lib/ignored-{index}.jar"))
            .collect::<Vec<_>>();
        entries.extend(
            unrelated
                .iter()
                .map(|name| (name.as_str(), b"not a nested JAR".as_slice())),
        );
        let (archive, pin) = fixture(&entries)?;
        assert!(
            format!("{:#}", super::super::inspect(archive.path()).unwrap_err())
                .contains("Too many plugin libraries")
        );
        let selected = inventory(&archive, &pin, "fixture")?;
        assert_eq!(selected.root_sha256, format!("{:x}", Sha256::digest(&root)));
        assert_eq!(
            selected.module_sha256,
            format!("{:x}", Sha256::digest(&module))
        );
        assert_eq!(selected.module_member, MODULE_JAR);
        assert_eq!(selected.visibility.as_deref(), Some("internal"));
        assert_eq!(
            selected.required_if_available.as_deref(),
            Some("fixture.backend")
        );
        assert_eq!(
            selected.root_requires,
            BTreeSet::from(["plugin:base.plugin".into()])
        );
        assert_eq!(
            selected.module_requires,
            BTreeSet::from(["module:fixture.backend".into()])
        );
        assert!(selected.module_optional.contains(&OptionalDependency {
            requirement: "plugin:other.plugin".into(),
            config_file: Some("optional.xml".into()),
        }));
        Ok(())
    }

    #[test]
    fn selected_module_requires_matching_inline_and_external_declarations() -> Result<()> {
        let root = |xml: &str| {
            let outer = format!(
                r#"<idea-plugin><id>fixture</id><version>1</version><content>
                   <module name="fixture.extra"><![CDATA[{xml}]]></module>
                   </content></idea-plugin>"#
            );
            zip_data(&[(DESCRIPTOR, outer.as_bytes())])
        };
        let module = zip_data(&[("fixture.extra.xml", MODULE_XML)])?;
        let original = std::str::from_utf8(MODULE_XML)?;
        let mirror = original
            .replace("<dependencies>", "<!-- mirrored --><dependencies>")
            .replace(
                "optional=\"true\" config-file=\"optional.xml\"",
                "config-file=\"optional.xml\" optional=\"true\"",
            );
        let matching = root(&mirror)?;
        let (archive, pin) = fixture(&[(ROOT, &matching), (MODULE_JAR, &module)])?;
        assert_eq!(
            inventory(&archive, &pin, "fixture")?.module_requires,
            BTreeSet::from(["module:fixture.backend".into()])
        );
        for different in [
            mirror.replace("fixture.backend", "fixture.other"),
            mirror.replace("other.plugin", "another.plugin"),
            mirror.replace("internal", "public"),
            mirror
                .replace("<dependencies>", "<dependencies/>")
                .replace("</dependencies>", ""),
            mirror.replace("</idea-plugin>", "<extensions/></idea-plugin>"),
        ] {
            let conflict = root(&different)?;
            let (archive, pin) = fixture(&[(ROOT, &conflict), (MODULE_JAR, &module)])?;
            assert!(
                format!("{:#}", inventory(&archive, &pin, "fixture").unwrap_err())
                    .contains("descriptors disagree")
            );
        }
        let truncated = root("<idea-plugin>")?;
        let (archive, pin) = fixture(&[(ROOT, &truncated), (MODULE_JAR, &module)])?;
        assert!(
            format!("{:#}", inventory(&archive, &pin, "fixture").unwrap_err())
                .contains("Parsing inline content module XML")
        );
        Ok(())
    }

    #[test]
    fn selected_module_rejects_bad_pin_wrong_product_and_unbound_module() -> Result<()> {
        let root = zip_data(&[(DESCRIPTOR, ROOT_XML)])?;
        let module = zip_data(&[("fixture.extra.xml", MODULE_XML)])?;
        let (archive, pin) = fixture(&[(ROOT, &root), (MODULE_JAR, &module)])?;
        assert!(
            format!(
                "{:#}",
                inventory(&archive, &"0".repeat(64), "fixture").unwrap_err()
            )
            .contains("Pinned archive mismatch")
        );
        assert!(
            format!("{:#}", inventory(&archive, &pin, "other").unwrap_err())
                .contains("identity or version differs")
        );
        let root = zip_data(&[(
            DESCRIPTOR,
            b"<idea-plugin><id>fixture</id><version>1</version></idea-plugin>",
        )])?;
        let (archive, pin) = fixture(&[(ROOT, &root), (MODULE_JAR, &module)])?;
        assert!(
            format!("{:#}", inventory(&archive, &pin, "fixture").unwrap_err())
                .contains("not declared by the root")
        );
        Ok(())
    }

    #[test]
    fn selected_module_rejects_ambiguous_names_and_broken_nested_descriptors() -> Result<()> {
        let root = zip_data(&[(DESCRIPTOR, ROOT_XML)])?;
        let module = zip_data(&[("fixture.extra.xml", MODULE_XML)])?;
        let alias = "Fixture/lib/modules/Fixture.extra.jar";
        let (archive, pin) = fixture(&[(ROOT, &root), (MODULE_JAR, &module), (alias, &module)])?;
        assert!(
            format!("{:#}", inventory(&archive, &pin, "fixture").unwrap_err())
                .contains("Ambiguous selected JAR path")
        );

        let duplicate = zip_data(&[
            ("fixture.extra.xml", MODULE_XML),
            ("fixture.extra.xml", MODULE_XML),
        ])?;
        let truncated = zip_data(&[("fixture.extra.xml", b"<idea-plugin><dependencies>")])?;
        let oversized = zip_data(&[("fixture.extra.xml", &vec![b' '; (MB + 1) as usize])])?;
        for (nested, expected) in [
            (duplicate.as_slice(), "Ambiguous selected XML descriptor"),
            (truncated.as_slice(), "Parsing selected content module XML"),
            (oversized.as_slice(), "Plugin metadata exceeds limit"),
            (b"not a ZIP".as_slice(), "Invalid selected nested JAR"),
        ] {
            let (archive, pin) = fixture(&[(ROOT, &root), (MODULE_JAR, nested)])?;
            assert!(
                format!("{:#}", inventory(&archive, &pin, "fixture").unwrap_err())
                    .contains(expected)
            );
        }
        Ok(())
    }
}
