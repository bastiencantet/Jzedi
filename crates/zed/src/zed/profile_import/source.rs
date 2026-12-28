use quick_xml::{Reader, events::Event};
use serde_json::Value;
use settings::{
    BaseKeymapContent, FontFamilyName, FontSize, SettingsContent, SoftWrap, ThemeName,
    ThemeSelection,
};
use std::{io::Read, num::NonZeroU32, path::Path};

pub(super) struct Profile {
    pub name: String,
    pub preferences: Vec<Preference>,
}

#[derive(Clone, Debug)]
pub(super) enum Preference {
    Keymap(BaseKeymapContent),
    Theme(&'static str),
    Font(String),
    Size(f32),
    TabSize(NonZeroU32),
    HardTabs(bool),
    Wrap(bool),
    FinalNewline(bool),
    Trim(bool),
}

impl Preference {
    pub fn preview(&self) -> (&'static str, String) {
        match self {
            Self::Keymap(value) => ("Keymap preset", format!("{value:?}")),
            Self::Theme(value) => ("Theme equivalent", value.to_string()),
            Self::Font(value) => ("Editor font", value.clone()),
            Self::Size(value) => ("Font size", format!("{value} px")),
            Self::TabSize(value) => ("Tab width", value.to_string()),
            Self::HardTabs(value) => ("Indentation", if *value { "Tabs" } else { "Spaces" }.into()),
            Self::Wrap(value) => ("Wrap at editor width", value.to_string()),
            Self::FinalNewline(value) => ("Final newline on save", value.to_string()),
            Self::Trim(value) => ("Trim trailing spaces on save", value.to_string()),
        }
    }

    pub fn apply(self, target: &mut SettingsContent) {
        let language = &mut target.project.all_languages.defaults;
        match self {
            Self::Keymap(value) => target.base_keymap = Some(value),
            Self::Theme(value) => {
                target.theme.theme = Some(ThemeSelection::Static(ThemeName(value.into())))
            }
            Self::Font(value) => {
                target.theme.buffer_font_family = Some(FontFamilyName(value.into()))
            }
            Self::Size(value) => target.theme.buffer_font_size = Some(FontSize(value)),
            Self::TabSize(value) => language.tab_size = Some(value),
            Self::HardTabs(value) => language.hard_tabs = Some(value),
            Self::Wrap(value) => {
                language.soft_wrap = Some(if value {
                    SoftWrap::EditorWidth
                } else {
                    SoftWrap::None
                })
            }
            Self::FinalNewline(value) => language.ensure_final_newline_on_save = Some(value),
            Self::Trim(value) => language.remove_trailing_whitespace_on_save = Some(value),
        }
    }
}

#[derive(Clone, Default)]
struct EditorOptions {
    theme: Option<String>,
    font: Option<String>,
    size: Option<f32>,
    width: Option<u32>,
    tabs: Option<bool>,
    wrap: Option<bool>,
    newline: Option<bool>,
    trim: Option<bool>,
}

impl EditorOptions {
    fn profile(self, name: String, keymap: BaseKeymapContent) -> Profile {
        let mut preferences = vec![Preference::Keymap(keymap)];
        if let Some(theme) = self.theme {
            let theme = theme.to_lowercase();
            if theme.contains("dark") || theme.contains("darcula") {
                preferences.push(Preference::Theme("Islands Dark"));
            } else if theme.contains("light") || theme == "intellij" || theme == "default" {
                preferences.push(Preference::Theme("Islands Light"));
            }
        }
        if let Some(font) = self.font {
            let font = font.trim().trim_matches(['"', '\'']);
            if !font.is_empty() && font.len() <= 120 && !font.chars().any(char::is_control) {
                preferences.push(Preference::Font(font.to_owned()));
            }
        }
        preferences.extend(
            self.size
                .filter(|size| (6.0..=96.0).contains(size))
                .map(Preference::Size),
        );
        preferences.extend(
            self.width
                .filter(|width| *width <= 16)
                .and_then(NonZeroU32::new)
                .map(Preference::TabSize),
        );
        preferences.extend(self.tabs.map(Preference::HardTabs));
        preferences.extend(self.wrap.map(Preference::Wrap));
        preferences.extend(self.newline.map(Preference::FinalNewline));
        preferences.extend(self.trim.map(Preference::Trim));
        Profile { name, preferences }
    }
}

fn read_file(path: &Path) -> Option<String> {
    const LIMIT: u64 = 2 * 1024 * 1024;
    let metadata = path.symlink_metadata().ok()?;
    if !metadata.is_file() || metadata.len() > LIMIT {
        return None;
    }
    let mut text = String::new();
    std::fs::File::open(path)
        .ok()?
        .take(LIMIT + 1)
        .read_to_string(&mut text)
        .ok()?;
    (text.len() <= LIMIT as usize).then_some(text)
}

fn json_options(text: &str, zed: bool) -> Option<EditorOptions> {
    let value: Value = settings::parse_json_with_comments(text).ok()?;
    let object = value.as_object()?;
    let field = |code: &str, native: &str| object.get(if zed { native } else { code });
    let font = field("editor.fontFamily", "buffer_font_family").and_then(Value::as_str);
    Some(EditorOptions {
        font: font
            .and_then(|font| font.split(',').next())
            .map(str::to_owned),
        theme: field("workbench.colorTheme", "theme")
            .and_then(Value::as_str)
            .map(str::to_owned),
        size: field("editor.fontSize", "buffer_font_size")
            .and_then(Value::as_f64)
            .map(|size| size as f32),
        width: field("editor.tabSize", "tab_size")
            .and_then(Value::as_u64)
            .and_then(|width| width.try_into().ok()),
        tabs: field("editor.insertSpaces", "hard_tabs")
            .and_then(Value::as_bool)
            .map(|value| if zed { value } else { !value }),
        wrap: match field("editor.wordWrap", "soft_wrap").and_then(Value::as_str) {
            Some("on" | "editor_width") => Some(true),
            Some("off" | "none") => Some(false),
            _ => None,
        },
        newline: field("files.insertFinalNewline", "ensure_final_newline_on_save")
            .and_then(Value::as_bool),
        trim: field(
            "files.trimTrailingWhitespace",
            "remove_trailing_whitespace_on_save",
        )
        .and_then(Value::as_bool),
    })
}

fn xml_options(text: &str, options: &mut EditorOptions) -> anyhow::Result<()> {
    let mut reader = Reader::from_str(text);
    let mut application = false;
    let mut depth = 0usize;
    loop {
        let event = reader.read_event()?;
        let opening = matches!(event, Event::Start(_));
        match event {
            Event::Start(tag) | Event::Empty(tag) => {
                if depth == 0 {
                    anyhow::ensure!(!application, "Multiple settings roots");
                    anyhow::ensure!(
                        tag.name().as_ref() == b"application",
                        "Invalid settings root"
                    );
                    application = true;
                }
                if opening {
                    depth += 1;
                }
                let mut name = None;
                let mut value = None;
                for attr in tag.attributes() {
                    let attr = attr?;
                    match attr.key.as_ref() {
                        b"name" => {
                            name = Some(
                                attr.decode_and_unescape_value(reader.decoder())?
                                    .into_owned(),
                            )
                        }
                        b"value" => {
                            value = Some(
                                attr.decode_and_unescape_value(reader.decoder())?
                                    .into_owned(),
                            )
                        }
                        _ => {}
                    }
                }
                if tag.name().as_ref() == b"global_color_scheme" {
                    options.theme = name;
                } else if tag.name().as_ref() == b"option"
                    && let Some(value) = value
                {
                    match name.as_deref() {
                        Some("FONT_FAMILY" | "EDITOR_FONT_NAME") => options.font = Some(value),
                        Some("FONT_SIZE" | "EDITOR_FONT_SIZE") => options.size = value.parse().ok(),
                        Some("TAB_SIZE") => options.width = value.parse().ok(),
                        Some("USE_TAB_CHARACTER") => options.tabs = value.parse().ok(),
                        Some("IS_ENSURE_NEWLINE_AT_EOF") => options.newline = value.parse().ok(),
                        Some("STRIP_TRAILING_SPACES") if value == "Whole" || value == "None" => {
                            options.trim = Some(value == "Whole")
                        }
                        _ => {}
                    }
                }
            }
            Event::End(_) => {
                depth = depth
                    .checked_sub(1)
                    .ok_or_else(|| anyhow::anyhow!("Unexpected closing tag"))?
            }
            Event::Eof => {
                anyhow::ensure!(application && depth == 0, "Incomplete settings document");
                return Ok(());
            }
            _ => {}
        }
    }
}

pub(super) fn discover(home: &Path) -> Vec<Profile> {
    let support = home.join("Library/Application Support");
    let config = home.join(".config");
    let root = if cfg!(target_os = "macos") {
        &support
    } else {
        &config
    };
    let mut profiles = Vec::new();
    let products = [
        "WebStorm",
        "IntelliJIdea",
        "IdeaIC",
        "RustRover",
        "PyCharm",
        "PyCharmCE",
        "PhpStorm",
        "GoLand",
        "CLion",
        "Rider",
        "RubyMine",
        "DataGrip",
        "DataSpell",
        "Aqua",
        "AndroidStudio",
    ];
    for vendor in ["JetBrains", "Google"] {
        let Ok(entries) = root.join(vendor).read_dir() else {
            continue;
        };
        for entry in entries.flatten() {
            let Some(name) = entry.file_name().to_str().map(str::to_owned) else {
                continue;
            };
            let Some((product, version)) = products.iter().find_map(|product| {
                let version = name.strip_prefix(product)?;
                version
                    .starts_with(|c: char| c.is_ascii_digit())
                    .then_some((product, version))
            }) else {
                continue;
            };
            let directory = entry.path().join("options");
            if !directory.is_dir() {
                continue;
            }
            let mut options = EditorOptions::default();
            let mut found = false;
            for file in [
                "editor-font.xml",
                "editor.xml",
                "colors.scheme.xml",
                "code.style.schemes.xml",
                "keymap.xml",
                "laf.xml",
            ] {
                if let Some(text) = read_file(&directory.join(file)) {
                    let mut candidate = options.clone();
                    if xml_options(&text, &mut candidate).is_ok() {
                        options = candidate;
                        found = true;
                    }
                }
            }
            if found {
                profiles.push(
                    options.profile(format!("{product} {version}"), BaseKeymapContent::JetBrains),
                );
            }
        }
    }
    profiles.sort_by(|left, right| right.name.cmp(&left.name));
    for (name, path, keymap) in [
        (
            "Visual Studio Code",
            root.join("Code/User/settings.json"),
            BaseKeymapContent::VSCode,
        ),
        (
            "Cursor",
            root.join("Cursor/User/settings.json"),
            BaseKeymapContent::Cursor,
        ),
        (
            "VSCodium",
            root.join("VSCodium/User/settings.json"),
            BaseKeymapContent::VSCode,
        ),
        (
            "Windsurf",
            root.join("Windsurf/User/settings.json"),
            BaseKeymapContent::VSCode,
        ),
        (
            "Zed",
            config.join("zed/settings.json"),
            BaseKeymapContent::Zed,
        ),
    ] {
        if let Some(text) = read_file(&path)
            && let Some(options) = json_options(&text, name == "Zed")
        {
            profiles.push(options.profile(name.to_owned(), keymap));
        }
    }
    profiles
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn jetbrains_maps_editor_options_without_loading_plugins() {
        let mut options = EditorOptions::default();
        xml_options(
            r#"<application><component name="DefaultFont">
            <option name="FONT_FAMILY" value="A &amp; B"/>
            <option name="FONT_SIZE" value="15.5"/>
            <option name="IS_ENSURE_NEWLINE_AT_EOF" value="true"/>
            <global_color_scheme name="_@user_Darcula"/>
            <option name="TOKEN" value="private"/>
        </component></application>"#,
            &mut options,
        )
        .unwrap();
        let profile = options.profile("IDE".into(), BaseKeymapContent::JetBrains);
        assert_eq!(profile.preferences.len(), 5);
        let mut content = SettingsContent::default();
        for preference in profile.preferences {
            preference.apply(&mut content);
        }
        assert_eq!(content.base_keymap, Some(BaseKeymapContent::JetBrains));
        assert_eq!(
            content.theme.buffer_font_family,
            Some(FontFamilyName("A & B".into()))
        );
        assert_eq!(content.theme.buffer_font_size, Some(FontSize(15.5)));
        assert_eq!(
            content
                .project
                .all_languages
                .defaults
                .ensure_final_newline_on_save,
            Some(true)
        );
        assert_eq!(
            content.theme.theme,
            Some(ThemeSelection::Static(ThemeName("Islands Dark".into())))
        );
    }

    #[test]
    fn code_jsonc_is_allowlisted_and_respects_spaces() {
        let options = json_options(
            r#"{
            // Preserve only editor preferences
            "editor.tabSize": 2, "editor.insertSpaces": true,
            "editor.fontSize": 999, "terminal.integrated.env.osx": {"TOKEN":"private"},
            "editor.wordWrap": "on",
        }"#,
            false,
        )
        .unwrap();
        let profile = options.profile("Code".into(), BaseKeymapContent::VSCode);
        assert!(matches!(profile.preferences.as_slice(), [
            Preference::Keymap(_),Preference::TabSize(width),Preference::HardTabs(false),Preference::Wrap(true)
        ] if width.get()==2));
    }

    #[test]
    fn invalid_documents_do_not_produce_settings() {
        for xml in [
            "",
            "<application>",
            "<wrong/>",
            "<application/><application/>",
        ] {
            assert!(xml_options(xml, &mut EditorOptions::default()).is_err());
        }
        assert!(json_options("[]", true).is_none());
        assert!(json_options("{", false).is_none());
    }

    #[test]
    fn zed_does_not_invert_tabs_or_copy_commands() {
        let options =
            json_options(r#"{"hard_tabs":true,"tab_size":0,"lsp":{"test":{}}}"#, true).unwrap();
        let profile = options.profile("Zed".into(), BaseKeymapContent::Zed);
        assert!(matches!(
            profile.preferences.as_slice(),
            [Preference::Keymap(_), Preference::HardTabs(true)]
        ));
    }
}
