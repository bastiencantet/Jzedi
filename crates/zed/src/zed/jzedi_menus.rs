use gpui::{App, Menu, MenuItem};
use project_symbols::search_everywhere;
use release_channel::ReleaseChannel;
use terminal_view::terminal_panel;

pub fn app_menus(cx: &mut App) -> Vec<Menu> {
    let mut menus = super::app_menus::app_menus(cx);
    if let Some(app) = menus.iter_mut().find(|menu| menu.name == "Zed") {
        app.name = ReleaseChannel::global(cx).display_name().into();
        for item in &mut app.items {
            if let MenuItem::Action { name, .. } = item {
                match name.as_ref() {
                    "About Zed" => *name = "About Jzedi".into(),
                    "Hide Zed" => *name = "Hide Jzedi".into(),
                    "Quit Zed" => *name = "Quit Jzedi".into(),
                    _ => {}
                }
            }
        }
    }
    if let Some(go) = menus.iter_mut().find(|menu| menu.name == "Go") {
        go.name = "Navigate".into();
        let palette = go
            .items
            .iter()
            .position(|item| matches!(item,MenuItem::Action{name,..} if name=="Command Palette..."))
            .unwrap_or(go.items.len());
        go.items.insert(
            palette,
            MenuItem::action("Search Everywhere", search_everywhere::Toggle),
        );
        let files = go
            .items
            .iter()
            .position(|item| matches!(item,MenuItem::Action{name,..} if name=="Go to File..."))
            .map_or(go.items.len(), |i| i + 1);
        go.items.splice(
            files..files,
            [
                MenuItem::action("Search Project Symbols...", search_everywhere::FindSymbols),
                MenuItem::action("Search Project Files...", search_everywhere::FindFiles),
                MenuItem::action("Find Action...", search_everywhere::FindActions),
            ],
        );
    }
    insert_before(
        &mut menus,
        "Run",
        [
            Menu::new("Code").items([
                MenuItem::action("Reformat Code", editor::actions::Format),
                MenuItem::action("Organize Imports", editor::actions::OrganizeImports),
                MenuItem::action("Inspect Problems", diagnostics::Deploy),
            ]),
            Menu::new("Refactor").items([
                MenuItem::action("Refactor This…", editor::actions::RefactorThis),
                MenuItem::action("Rename Symbol", editor::actions::Rename),
                MenuItem::action(
                    "Available Code Actions",
                    editor::actions::ToggleCodeActions::default(),
                ),
            ]),
        ],
    );
    insert_before(
        &mut menus,
        "Window",
        [
            Menu::new("Tools").items([
                MenuItem::action("IDE Modules…", super::jzedi_modules::OpenModules),
                MenuItem::action("Import IDE Profile…", super::profile_import::ImportIdeProfile),
                MenuItem::separator(),
                MenuItem::action("Terminal", terminal_panel::Toggle),
                MenuItem::action("Extensions", zed_actions::Extensions::default()),
                MenuItem::action("Plugin Marketplace", extensions_ui::OpenPluginStore),
                MenuItem::action("Import IntelliJ Theme…", extensions_ui::ImportIntelliJTheme),
                MenuItem::action(
                    "Preview IntelliJ File Outline",
                    extensions_ui::PreviewIntelliJBridge,
                ),
                MenuItem::action(
                    "Open IntelliJ Tool Window…",
                    extensions_ui::OpenIntelliJToolWindow,
                ),
                MenuItem::action("Run IntelliJ Action…", extensions_ui::RunIntelliJAction),
                MenuItem::action("Settings", zed_actions::OpenSettings),
            ]),
            Menu::new("Git").items([
                MenuItem::action("Show Changes", git_ui::git_panel::ActivateChangesTab),
                MenuItem::action("Commit...", git_ui::git_panel::ShowCommit),
                MenuItem::action("Show Git Log", git_ui::git_graph::TogglePanel),
                MenuItem::action("Open Git Log in Editor", git_ui::git_graph::Open),
                MenuItem::action("Worktrees", zed_actions::git::Worktree),
                MenuItem::separator(),
                MenuItem::action("Stage All", git::StageAll),
                MenuItem::action("Unstage All", git::UnstageAll),
            ]),
        ],
    );
    extensions_ui::append_plugin_menus(&mut menus, app_menus, cx);
    menus
}

fn insert_before(menus: &mut Vec<Menu>, anchor: &str, additions: impl IntoIterator<Item = Menu>) {
    let index = menus
        .iter()
        .position(|menu| menu.name == anchor)
        .unwrap_or(menus.len());
    menus.splice(index..index, additions);
}
