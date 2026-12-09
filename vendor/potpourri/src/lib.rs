//! Import declarative IntelliJ theme resources without running plugin classes.
use anyhow::{Context, Result, bail, ensure};
use roxmltree::Document;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::{
    io::{Cursor, Read, Seek},
    path::Path,
};
use zip::ZipArchive;

const MIB: u64 = 1024 * 1024;
const DESCRIPTOR: &str = "META-INF/plugin.xml";

pub struct ThemeImport {
    pub filename: String,
    pub names: Vec<String>,
    pub json: String,
}

pub fn import(path: &Path) -> Result<ThemeImport> {
    let file = std::fs::File::open(path)?;
    ensure!(
        file.metadata()?.len() <= 128 * MIB,
        "Plugin archive exceeds 128 MiB"
    );
    read_archive(file)
}

fn read_archive(file: impl Read + Seek) -> Result<ThemeImport> {
    let mut archive = ZipArchive::new(file).context("Choose an IntelliJ plugin JAR or ZIP")?;
    ensure!(archive.len() <= 20_000, "Too many plugin entries");
    let mut budget = 96 * MIB;
    if archive.file_names().any(|name| name == DESCRIPTOR) {
        return themes(&mut archive, &mut budget);
    }
    let jars = archive
        .file_names()
        .filter(|name| {
            name.ends_with(".jar") && (name.starts_with("lib/") || name.contains("/lib/"))
        })
        .map(str::to_owned)
        .collect::<Vec<_>>();
    ensure!(jars.len() <= 128, "Too many nested archives");
    for name in jars {
        let bytes = resource(&mut archive, &name, 64 * MIB, &mut budget)?;
        let mut jar = ZipArchive::new(Cursor::new(bytes))?;
        ensure!(jar.len() <= 20_000, "Too many JAR entries");
        if jar.file_names().any(|name| name == DESCRIPTOR) {
            return themes(&mut jar, &mut budget);
        }
    }
    bail!("No IntelliJ plugin descriptor found in this JAR or ZIP")
}

fn resource<R: Read + Seek>(
    archive: &mut ZipArchive<R>,
    path: &str,
    limit: u64,
    budget: &mut u64,
) -> Result<Vec<u8>> {
    let path = path.trim_start_matches('/');
    let file = archive
        .by_name(path)
        .with_context(|| format!("Missing plugin resource: {path}"))?;
    let limit = limit.min(*budget);
    ensure!(file.size() <= limit, "Plugin resource is too large");
    let mut bytes = Vec::new();
    file.take(limit + 1).read_to_end(&mut bytes)?;
    ensure!(
        bytes.len() as u64 <= limit,
        "Plugin resource exceeds the import limit"
    );
    *budget -= bytes.len() as u64;
    Ok(bytes)
}

fn themes<R: Read + Seek>(archive: &mut ZipArchive<R>, budget: &mut u64) -> Result<ThemeImport> {
    let descriptor = resource(archive, DESCRIPTOR, MIB, budget)?;
    let document = Document::parse(std::str::from_utf8(&descriptor)?)?;
    let plugin = document.root_element();
    ensure!(
        plugin.has_tag_name("idea-plugin"),
        "Invalid IntelliJ plugin descriptor"
    );
    let text = |tag: &str| {
        plugin
            .children()
            .find(|node| node.has_tag_name(tag))
            .and_then(|node| node.text())
            .map(str::trim)
            .filter(|s| !s.is_empty())
    };
    let name = text("name")
        .or_else(|| text("id"))
        .context("Missing plugin name")?;
    let id = text("id").unwrap_or(name);
    let mut variants = Vec::new();
    let mut names = Vec::new();
    for provider in plugin.descendants().filter(|node| {
        node.has_tag_name("themeProvider") || node.has_tag_name("com.intellij.themeProvider")
    }) {
        ensure!(variants.len() < 64, "Too many theme variants");
        let path = provider
            .attribute("path")
            .context("Missing theme provider path")?;
        let source = resource(archive, path, 4 * MIB, budget)?;
        let data: Value =
            serde_json_lenient::from_slice(&source).context("Invalid IntelliJ theme JSON")?;
        let label = data["name"].as_str().unwrap_or(name).trim();
        ensure!(
            !label.is_empty() && label.len() <= 160 && !label.chars().any(char::is_control),
            "Invalid theme name"
        );
        let label = format!("{label} (IntelliJ)");
        ensure!(!names.contains(&label), "Duplicate theme name");
        let mut style = ui_style(&data);
        if let Some(scheme) = data["editorScheme"]
            .as_str()
            .filter(|path| !path.is_empty())
        {
            let xml = resource(archive, scheme, 6 * MIB, budget)?;
            editor_style(&mut style, std::str::from_utf8(&xml)?)?;
        }
        // Some providers are placeholders populated by plugin code at runtime.
        if !style.as_object().is_some_and(|s| !s.is_empty()) {
            continue;
        }
        let appearance = if data["dark"].as_bool().unwrap_or(false) {
            "dark"
        } else {
            "light"
        };
        variants.push(json!({"name":label,"appearance":appearance,"style":style}));
        names.push(label);
    }
    ensure!(
        !variants.is_empty(),
        "{name} has no supported static themes."
    );
    let family = json!({"name":name, "author":text("vendor").unwrap_or("IntelliJ theme import"), "themes":variants});
    Ok(ThemeImport {
        filename: format!("intellij-{:x}.json", Sha256::digest(id.as_bytes())),
        names,
        json: serde_json::to_string_pretty(&family)?,
    })
}

fn color(value: &str) -> Option<String> {
    let hex = value.trim().trim_start_matches('#');
    if !hex.bytes().all(|c| c.is_ascii_hexdigit()) {
        return None;
    }
    match hex.len() {
        6 | 8 => Some(format!("#{hex}")),
        3 => Some(format!(
            "#{}",
            hex.chars().flat_map(|c| [c, c]).collect::<String>()
        )),
        _ => None,
    }
}

fn lookup<'a>(root: &'a Value, path: &str) -> Option<&'a str> {
    if let Some(value) = root.get(path).and_then(Value::as_str) {
        return Some(value);
    }
    let (head, tail) = path.split_once('.')?;
    lookup(root.get(head)?, tail)
}

fn ui_style(data: &Value) -> Value {
    let mut style = json!({});
    let resolve = |key: &str| {
        let mut value = lookup(&data["ui"], key)?;
        for _ in 0..12 {
            if let Some(hex) = color(value) {
                return Some(hex);
            }
            let name = value.trim_start_matches('$');
            value = lookup(&data["colors"], name).or_else(|| lookup(&data["ui"], name))?;
        }
        None
    };
    for (target, keys) in [
        ("background", "Panel.background|*.background"),
        ("surface.background", "Panel.background|*.background"),
        (
            "elevated_surface.background",
            "PopupMenu.background|Menu.background|*.background",
        ),
        (
            "panel.background",
            "ToolWindow.background|Tree.background|*.background",
        ),
        (
            "title_bar.background",
            "MainToolbar.background|Panel.background|*.background",
        ),
        ("status_bar.background", "StatusBar.background|*.background"),
        ("tab_bar.background", "EditorTabs.background|*.background"),
        (
            "tab.active_background",
            "EditorTabs.selectedBackground|Editor.background",
        ),
        ("text", "Label.foreground|*.foreground"),
        ("text.muted", "Label.infoForeground|*.infoForeground"),
        ("icon", "Label.foreground|*.foreground"),
        ("text.accent", "Link.activeForeground|Link.foreground"),
        ("border", "Component.borderColor|*.borderColor"),
        (
            "border.focused",
            "Component.focusedBorderColor|*.focusColor",
        ),
        (
            "element.selected",
            "List.selectionBackground|*.selectionBackground",
        ),
        (
            "ghost_element.selected",
            "Tree.selectionBackground|*.selectionBackground",
        ),
        (
            "ghost_element.hover",
            "List.hoverBackground|*.hoverBackground",
        ),
        (
            "editor.background",
            "Editor.background|TextArea.background|*.background",
        ),
        (
            "editor.foreground",
            "Editor.foreground|TextArea.foreground|*.foreground",
        ),
    ] {
        if let Some(value) = keys.split('|').find_map(resolve) {
            style[target] = Value::String(value);
        }
    }
    style
}

fn editor_style(style: &mut Value, xml: &str) -> Result<()> {
    let scheme = Document::parse(xml)?;
    let root = scheme.root_element();
    let option = |section: &str, key: &str| {
        root.children()
            .find(|n| n.has_tag_name(section))?
            .children()
            .find(|n| n.attribute("name") == Some(key))
    };
    let attribute = |key: &str, field: &str| {
        option("attributes", key)?
            .descendants()
            .find(|n| n.attribute("name") == Some(field))?
            .attribute("value")
    };
    let scheme_color = |s: &str| {
        if s.len() < 6 && !s.is_empty() {
            color(&format!("{s:0>6}"))
        } else {
            color(s)
        }
    };
    for (target, source) in [
        ("editor.background", "BACKGROUND"),
        ("editor.foreground", "FOREGROUND"),
    ] {
        if let Some(c) = attribute("TEXT", source).and_then(scheme_color) {
            style[target] = json!(c);
        }
    }
    for (target, source) in [
        ("editor.line_number", "LINE_NUMBERS_COLOR"),
        (
            "editor.active_line_number",
            "LINE_NUMBER_ON_CARET_ROW_COLOR",
        ),
        ("editor.active_line.background", "CARET_ROW_COLOR"),
        ("editor.gutter.background", "GUTTER_BACKGROUND"),
        ("editor.wrap_guide", "RIGHT_MARGIN_COLOR"),
        ("editor.indent_guide", "INDENT_GUIDE"),
        ("search.match_background", "TEXT_SEARCH_RESULT_BACKGROUND"),
    ] {
        if let Some(c) = option("colors", source)
            .and_then(|n| n.attribute("value"))
            .and_then(scheme_color)
        {
            style[target] = json!(c);
        }
    }
    for (target, source) in [
        ("keyword", "DEFAULT_KEYWORD"),
        ("string", "DEFAULT_STRING"),
        ("number", "DEFAULT_NUMBER"),
        ("comment", "DEFAULT_LINE_COMMENT"),
        ("comment.doc", "DEFAULT_DOC_COMMENT"),
        ("function", "DEFAULT_FUNCTION_DECLARATION"),
        ("type", "DEFAULT_CLASS_NAME"),
        ("variable", "DEFAULT_LOCAL_VARIABLE"),
        ("variable.special", "DEFAULT_CONSTANT"),
        ("property", "DEFAULT_INSTANCE_FIELD"),
        ("operator", "DEFAULT_OPERATION_SIGN"),
        ("string.escape", "DEFAULT_VALID_STRING_ESCAPE"),
        ("tag", "HTML_TAG_NAME"),
        ("attribute", "HTML_ATTRIBUTE_NAME"),
        ("boolean", "DEFAULT_KEYWORD"),
    ] {
        if let Some(c) = attribute(source, "FOREGROUND").and_then(scheme_color) {
            let mut token = json!({"color":c});
            match attribute(source, "FONT_TYPE") {
                Some("1") => token["font_weight"] = json!(700),
                Some("2") => token["font_style"] = json!("italic"),
                Some("3") => {
                    token["font_weight"] = json!(700);
                    token["font_style"] = json!("italic");
                }
                _ => {}
            }
            style["syntax"][target] = token;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::{ZipWriter, write::FileOptions};

    fn zip_data(entries: &[(&str, &[u8])]) -> Result<Vec<u8>> {
        let mut writer = ZipWriter::new(Cursor::new(Vec::new()));
        for (name, data) in entries {
            writer.start_file(*name, FileOptions::default())?;
            writer.write_all(data)?;
        }
        Ok(writer.finish()?.into_inner())
    }

    fn sample() -> Result<Vec<u8>> {
        zip_data(&[
            (DESCRIPTOR,br#"<idea-plugin><id>../test</id><name>Test</name><extensions defaultExtensionNs="com.intellij"><themeProvider path="/test.theme.json"/><themeProvider path="/light.theme.json"/></extensions></idea-plugin>"#),
            ("test.theme.json",br##"{"name":"Sample","dark":true,"colors":{"panel":"#123456"},"ui":{"Panel":{"background":"panel"},"Label.foreground":"#fff"},"editorScheme":"/scheme.xml"}"##),
            ("light.theme.json",br##"{"name":"Light","dark":false,"ui":{"*":{"background":"#ffffff"}}}"##),
            ("scheme.xml",br#"<scheme><attributes><option name="TEXT"><value><option name="BACKGROUND" value="f0"/></value></option><option name="DEFAULT_KEYWORD"><value><option name="FOREGROUND" value="aabcde"/><option name="FONT_TYPE" value="3"/></value></option></attributes></scheme>"#),
            ("ignored.class",b"not executable"),
        ])
    }

    #[test]
    fn imports_multiple_themes_and_scheme_without_extracting_classes() -> Result<()> {
        let mut archive = ZipArchive::new(Cursor::new(sample()?))?;
        let mut budget = 10 * MIB;
        let result = themes(&mut archive, &mut budget)?;
        assert_eq!(result.names, ["Sample (IntelliJ)", "Light (IntelliJ)"]);
        assert!(!result.filename.contains('/'));
        let data: Value = serde_json::from_str(&result.json)?;
        let style = &data["themes"][0]["style"];
        assert_eq!(style["background"], "#123456");
        assert_eq!(style["text"], "#ffffff");
        assert_eq!(style["editor.background"], "#0000f0");
        assert_eq!(style["syntax"]["keyword"]["font_weight"], 700);
        assert_eq!(style["syntax"]["keyword"]["font_style"], "italic");
        assert_eq!(data["themes"][1]["appearance"], "light");
        Ok(())
    }

    #[test]
    fn rejects_code_only_plugins_and_large_resources() -> Result<()> {
        let data = zip_data(&[(DESCRIPTOR, b"<idea-plugin><name>Java</name></idea-plugin>")])?;
        let mut archive = ZipArchive::new(Cursor::new(data))?;
        let mut budget = MIB;
        assert!(themes(&mut archive, &mut budget).is_err());
        assert!(resource(&mut archive, DESCRIPTOR, 2, &mut budget).is_err());
        Ok(())
    }

    #[test]
    fn ignores_cycles_and_invalid_colors() {
        let data = json!({"colors":{"one":"two","two":"one"},"ui":{"Panel.background":"one","Label.foreground":"not a color"}});
        assert_eq!(ui_style(&data), json!({}));
    }

    #[test]
    fn reads_nested_plugin_jar() -> Result<()> {
        let data = zip_data(&[("plugin/lib/plugin.jar", &sample()?)])?;
        let result = read_archive(Cursor::new(data))?;
        assert_eq!(result.names.len(), 2);
        Ok(())
    }

    #[test]
    #[ignore = "Set JZEDI_TEST_THEME to a local IntelliJ theme plugin"]
    fn local_plugin() -> Result<()> {
        let result = import(Path::new(&std::env::var("JZEDI_TEST_THEME")?))?;
        let data: Value = serde_json::from_str(&result.json)?;
        let style = &data["themes"][0]["style"];
        println!(
            "{:?} background={} keyword={}",
            result.names, style["editor.background"], style["syntax"]["keyword"]
        );
        assert!(style["editor.background"].is_string());
        assert!(style["syntax"]["keyword"]["color"].is_string());
        Ok(())
    }
}

pub mod bridge;
pub mod contributions;
