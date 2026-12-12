//! Map IntelliJ host group IDs to GPUI. Plugin names and contents come from descriptors.
use super::{
    contributions::{self, Item},
    *,
};
use std::collections::HashSet;

#[derive(Clone, Debug, PartialEq, Action)]
#[action(namespace=zed,no_json,no_register)]
pub(crate) struct Invoke {
    archive: PathBuf,
    native_only: bool,
    class: String,
}
#[derive(Clone, Debug, PartialEq, Action)]
#[action(namespace=zed,no_json,no_register)]
struct Unavailable;

pub(super) fn has_window(path: &std::path::Path, cx: &App) -> bool {
    cx.try_global::<Registry>().is_some_and(|registry| {
        registry.packages.iter().any(|package| {
            package.archive == path
                && package
                    .manifest
                    .windows
                    .iter()
                    .any(|spec| !spec.factory.is_empty())
        })
    })
}

pub(crate) fn service_windows(cx: &App) -> impl Iterator<Item = crate::tool_window::Open> + '_ {
    cx.try_global::<Registry>()
        .into_iter()
        .flat_map(|registry| &registry.packages)
        .filter(|package| !package.native_only)
        .flat_map(|package| {
            package
                .manifest
                .windows
                .iter()
                .filter(|spec| spec.factory == "potpourri.ServicesWindow")
                .map(move |spec| crate::tool_window::Open {
                    path: package.archive.clone(),
                    spec: spec.clone(),
                })
        })
}

pub(super) fn available_classes(path: &std::path::Path, cx: &App) -> Option<usize> {
    cx.try_global::<Registry>()?
        .packages
        .iter()
        .find(|p| p.archive == path)
        .map(|p| p.supported.len())
}
struct Package {
    archive: PathBuf,
    native_only: bool,
    supported: HashSet<String>,
    manifest: contributions::Contributions,
}
struct Registry {
    packages: Vec<Package>,
    rebuild: fn(&mut App) -> Vec<Menu>,
    generation: u64,
}
impl Global for Registry {}

impl Registry {
    fn begin_refresh(&mut self, available: impl Fn(&Package) -> bool) -> (u64, bool) {
        self.generation += 1;
        let count = self.packages.len();
        self.packages.retain(available);
        (self.generation, self.packages.len() != count)
    }

    fn complete_refresh(
        &mut self,
        generation: u64,
        mut packages: Vec<Package>,
        available: impl Fn(&Package) -> bool,
    ) -> bool {
        if self.generation != generation {
            return false;
        }
        // A Marketplace operation can commit after scan() read its receipts,
        // before the operation's completion reaches the UI to refresh again.
        packages.retain(available);
        self.packages = packages;
        true
    }
}

fn scan() -> Vec<Package> {
    let archives = Installed::list()
        .into_iter()
        .filter(|e| !e.theme && !e.disabled)
        .map(|e| (e.path(), false))
        .chain(
            CATALOG
                .iter()
                .filter(|e| e.native && !e.file.is_empty() && e.path().is_file())
                .map(|e| (e.path(), true)),
        );
    archives
        .filter_map(|(archive, native_only)| Package::inspect(archive, native_only))
        .collect()
}

fn rebuild_menus(cx: &mut App) {
    let rebuild = cx.global::<Registry>().rebuild;
    let menus = rebuild(cx);
    cx.set_menus(menus);
    cx.refresh_windows();
}

pub(super) fn refresh(cx: &mut App) {
    if !cx.has_global::<Registry>() {
        return;
    }
    let (generation, removed) = cx
        .global_mut::<Registry>()
        .begin_refresh(Package::available);
    if removed {
        rebuild_menus(cx);
    }
    cx.spawn(async move |cx| {
        let packages = cx.background_spawn(async { scan() }).await;
        cx.update(|cx| {
            if cx.global_mut::<Registry>().complete_refresh(
                generation,
                packages,
                Package::available,
            ) {
                rebuild_menus(cx);
            }
        })
    })
    .detach();
}

pub(crate) fn execute(
    workspace: &mut Workspace,
    action: &Invoke,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    if !super::archive_is_enabled(&action.archive)
        || !cx.global::<Registry>().packages.iter().any(|p| {
            p.archive == action.archive
                && p.native_only == action.native_only
                && p.supported.contains(&action.class)
        })
    {
        return;
    }
    crate::intellij_action::run_selected(
        workspace,
        true,
        Some((action.archive.clone(), action.native_only)),
        Some(action.class.clone()),
        window,
        cx,
    );
}

impl Package {
    fn inspect(archive: PathBuf, native_only: bool) -> Option<Self> {
        let mut manifest = contributions::inspect(&archive).ok()?;
        // The launcher matches this identity in the inspected manifest on click.
        // Keep the first declaration, while preserving homonymous windows in other archives.
        let mut windows = HashSet::new();
        manifest.windows.retain(|spec| {
            windows.insert((spec.id.clone(), spec.factory.clone(), spec.anchor.clone()))
        });
        let mut supported = HashSet::new();
        if let Ok(plugin) = potpourri::bridge::Plugin::load(Some(&archive)) {
            for (class, kind) in plugin.actions.into_iter().zip(plugin.native) {
                if !native_only || kind.is_some() {
                    supported.insert(class);
                }
            }
        }
        Some(Self {
            archive,
            native_only,
            supported,
            manifest,
        })
    }

    fn available(&self) -> bool {
        self.archive.is_file() && (self.native_only || super::archive_is_enabled(&self.archive))
    }

    fn window_menu_items(&self) -> impl Iterator<Item = MenuItem> + '_ {
        self.manifest.windows.iter().map(|spec| {
            MenuItem::action(
                spec.id.clone(),
                crate::tool_window::Open {
                    path: self.archive.clone(),
                    spec: spec.clone(),
                },
            )
            .disabled(spec.factory.is_empty())
        })
    }

    fn render(&self, item: &Item) -> MenuItem {
        match item {
            Item::Separator => MenuItem::separator(),
            Item::Group(label, children) => MenuItem::submenu(
                Menu::new(label.clone()).items(children.iter().map(|child| self.render(child))),
            )
            .disabled(children.is_empty()),
            Item::Action { label, class, id } => {
                if id.is_empty() || !self.supported.contains(class) {
                    return MenuItem::action(label.clone(), Unavailable).disabled(true);
                }
                MenuItem::action(
                    label.clone(),
                    Invoke {
                        archive: self.archive.clone(),
                        native_only: self.native_only,
                        class: class.clone(),
                    },
                )
            }
        }
    }
}

pub fn append_plugin_menus(
    menus: &mut Vec<Menu>,
    rebuild: fn(&mut App) -> Vec<Menu>,
    cx: &mut App,
) {
    if !cx.has_global::<Registry>() {
        cx.set_global(Registry {
            packages: vec![],
            rebuild,
            generation: 0,
        });
        refresh(cx);
    }
    let mut windows = vec![];
    for package in &cx.global::<Registry>().packages {
        windows.extend(package.window_menu_items());
        for (root, items) in &package.manifest.menus {
            let mut rendered = items.iter().map(|item| package.render(item));
            if root == "MainMenu" {
                for item in rendered {
                    if let MenuItem::Submenu(menu) = item {
                        menus.push(menu)
                    }
                }
                continue;
            }
            let (host, sub) = match root.as_str() {
                "ToolsMenu.Services" => ("Tools", Some("Services")),
                "NewGroup" => ("File", Some("New")),
                "GenerateGroup" => ("Code", Some("Generate")),
                "VcsGroups" => ("Git", None),
                "RunContextGroup" => ("Run", Some("Context")),
                "GoToMenu" => ("Navigate", None),
                s if s.ends_with("Menu") => (s.trim_end_matches("Menu"), None),
                _ => continue,
            };
            let Some(menu) = menus.iter_mut().find(|m| m.name == host) else {
                continue;
            };
            let target = if let Some(name) = sub {
                let idx = menu
                    .items
                    .iter()
                    .position(|v| matches!(v,MenuItem::Submenu(m) if m.name==name))
                    .unwrap_or_else(|| {
                        menu.items.push(MenuItem::submenu(Menu::new(name)));
                        menu.items.len() - 1
                    });
                let MenuItem::Submenu(m) = &mut menu.items[idx] else {
                    continue;
                };
                m
            } else {
                menu
            };
            if !target.items.is_empty() {
                target.items.push(MenuItem::separator());
            }
            target.items.extend(&mut rendered);
        }
    }

    if let Some(view) = menus.iter_mut().find(|menu| menu.name == "View") {
        view.items
            .push(MenuItem::action("Services", crate::ToggleServices));
        if !windows.is_empty() {
            view.items
                .push(MenuItem::submenu(Menu::new("Tool Windows").items(windows)));
        }
    }
}

#[cfg(test)]
mod tests;
