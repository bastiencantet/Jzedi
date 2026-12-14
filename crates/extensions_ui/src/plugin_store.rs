use potpourri::contributions;
mod launch_details;
mod market;
pub(crate) mod plugin_menus;
#[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
mod qa;
mod services;
mod services_cli;
mod view;
use anyhow::{Result, ensure};
use futures::AsyncReadExt;
use gpui::*;
pub(crate) use market::archive_is_enabled;
use market::{Installed, Listing, Page};
#[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
pub use qa::MarketplaceInstallPreview;

use services_cli::Service;
use sha2::{Digest, Sha256};
use std::{io::Write, path::PathBuf};
use ui::prelude::*;
use ui_input::InputField;
use util::ResultExt;
use workspace::{ModalView, Workspace};

pub(crate) fn window_dependency_candidates() -> Vec<PathBuf> {
    let mut paths: Vec<_> = Installed::list()
        .into_iter()
        .filter(|item| !item.theme && !item.disabled)
        .map(|item| item.path())
        .collect();
    paths.extend(local_dependency_archives());
    paths
}

fn local_dependency_archives() -> impl Iterator<Item = PathBuf> {
    std::fs::read_dir(paths::data_dir().join("potpourri/dependencies"))
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|file| {
            let path = file.path();
            (file.file_type().ok()?.is_file()
                && matches!(path.extension()?.to_str()?, "jar" | "zip"))
            .then_some(path)
        })
}

#[derive(Default)]
pub(crate) struct OptionalDependencies {
    installed: Vec<String>,
    downloadable: Vec<String>,
    pub(crate) unavailable: Vec<String>,
}

impl OptionalDependencies {
    pub(crate) fn for_plugin(
        manifest: &contributions::Contributions,
        candidates: &[PathBuf],
    ) -> Self {
        use potpourri::bridge::windows::WindowDependencies;
        let installed = WindowDependencies::available_optional_requirements(manifest, candidates);
        let downloadable = if cfg!(all(target_os = "macos", target_arch = "aarch64")) {
            WindowDependencies::optional_platform_modules(manifest)
                .into_iter()
                .filter(|module| !installed.contains(module))
                .collect()
        } else {
            Vec::new()
        };
        let unavailable = Self::unavailable_providers(manifest, &installed, &downloadable);
        Self {
            installed,
            downloadable,
            unavailable,
        }
    }

    fn unavailable_providers(
        manifest: &contributions::Contributions,
        installed: &[String],
        downloadable: &[String],
    ) -> Vec<String> {
        manifest
            .optional_dependencies
            .iter()
            .map(|dependency| &dependency.requirement)
            .chain(manifest.optional_module_requirements.values().flatten())
            .filter(|key| {
                !manifest.provides.contains(*key)
                    && !manifest.requires.contains(*key)
                    && !installed.contains(key)
                    && !downloadable.contains(key)
            })
            .cloned()
            .collect::<std::collections::BTreeSet<_>>()
            .into_iter()
            .collect()
    }

    fn choices(&self) -> Vec<&'static str> {
        let mut choices = vec!["Use Required Dependencies"];
        if !self.installed.is_empty() {
            choices.push("Include Installed Optional Dependencies");
        }
        if !self.downloadable.is_empty() {
            choices.push("Include All and Review Downloads");
        }
        choices.push("Cancel");
        choices
    }

    fn selected(mut self, index: usize) -> Option<Vec<String>> {
        if index == 0 {
            return Some(Vec::new());
        }
        if !self.installed.is_empty() && index == 1 {
            return Some(self.installed);
        }
        if !self.downloadable.is_empty() && index == 1 + usize::from(!self.installed.is_empty()) {
            self.installed.append(&mut self.downloadable);
            return Some(self.installed);
        }
        None
    }
}

pub(crate) async fn choose_optional_dependencies(
    optional: OptionalDependencies,
    cx: &mut AsyncWindowContext,
) -> Result<Option<Vec<String>>> {
    if optional.installed.is_empty() && optional.downloadable.is_empty() {
        return Ok(Some(Vec::new()));
    }
    let mut detail = String::new();
    for (heading, providers) in [
        ("Installed optional providers", &optional.installed),
        (
            "Available from the verified catalog",
            &optional.downloadable,
        ),
    ] {
        if providers.is_empty() {
            continue;
        }
        let displayed = providers.len().min(12);
        detail.push_str(&format!("{heading}\n{}", providers[..displayed].join("\n")));
        if providers.len() > displayed {
            detail.push_str(&format!("\n(+{} more)", providers.len() - displayed));
        }
        detail.push_str("\n\n");
    }
    if !optional.downloadable.is_empty() {
        detail.push_str("You will be asked before any download.");
    }
    let choices = optional.choices();
    let choice = cx
        .prompt(
            PromptLevel::Info,
            "Include optional plugin dependencies?",
            Some(detail.trim_end()),
            &choices,
        )
        .await?;
    Ok(optional.selected(choice))
}

#[cfg(test)]
mod optional_dependency_tests {
    use super::OptionalDependencies;

    #[test]
    fn identifies_optional_providers_missing_from_both_local_and_catalog_choices() {
        use super::contributions::{Contributions, OptionalDependency};
        let mut manifest = Contributions::default();
        for requirement in [
            "plugin:local",
            "module:catalog",
            "plugin:missing",
            "module:own",
            "module:required",
        ] {
            manifest.optional_dependencies.insert(OptionalDependency {
                requirement: requirement.into(),
                config_file: None,
            });
        }
        manifest
            .optional_module_requirements
            .entry("optional.feature".into())
            .or_default()
            .extend(["plugin:missing".into(), "plugin:missing-transitive".into()]);
        manifest.provides.insert("module:own".into());
        manifest.requires.insert("module:required".into());
        assert_eq!(
            OptionalDependencies::unavailable_providers(
                &manifest,
                &["plugin:local".into()],
                &["module:catalog".into()]
            ),
            ["plugin:missing", "plugin:missing-transitive"]
        );
    }

    #[test]
    fn installed_and_catalog_choices_are_distinct_and_cancel_never_selects_anything() {
        for installed in [true, false] {
            for downloadable in [true, false] {
                let plan = || OptionalDependencies {
                    installed: if installed {
                        vec!["local".into()]
                    } else {
                        Vec::new()
                    },
                    downloadable: if downloadable {
                        vec!["catalog".into()]
                    } else {
                        Vec::new()
                    },
                    unavailable: Vec::new(),
                };
                let choices = plan().choices();
                assert_eq!(plan().selected(0), Some(Vec::new()));
                assert_eq!(plan().selected(choices.len() - 1), None);
                assert_eq!(plan().selected(usize::MAX), None);
                if installed {
                    assert_eq!(plan().selected(1), Some(vec!["local".into()]));
                }
                if downloadable {
                    let mut expected = plan().installed;
                    expected.push("catalog".into());
                    assert_eq!(plan().selected(choices.len() - 2), Some(expected));
                }
            }
        }
    }
}

#[derive(Clone, Copy)]
struct Entry {
    id: usize,
    name: &'static str,
    summary: &'static str,
    version: &'static str,
    file: &'static str,
    sha: &'static str,
    native: bool,
}

const CATALOG: &[Entry] = &[
    Entry {
        id: 7724,
        name: "Docker (native)",
        summary: "Jzedi native · Start, stop, shell, logs, images, volumes, networks and Compose",
        version: "Native",
        file: "",
        sha: "",
        native: true,
    },
    Entry {
        id: 10485,
        name: "Kubernetes (native)",
        summary: "Jzedi native · Contexts, namespaces, workloads, logs, shell and port forwarding",
        version: "Native",
        file: "",
        sha: "",
        native: true,
    },
    Entry {
        id: 2162,
        name: "String Manipulation",
        summary: "9 native actions · Case conversion, reverse and deduplicate lines",
        version: "9.16.0",
        file: "2162/820000/StringManipulation-9.16.0.zip",
        sha: "c99721c6fd006168a2f696d4d9f884f89a7b71cc47cf120c4b803556a0c57950",
        native: true,
    },
    Entry {
        id: 11938,
        name: "One Dark",
        summary: "4 themes · Classic, Vivid and Islands variants",
        version: "6.2.5",
        file: "11938/1091393/one-dark-theme-6.2.5.zip",
        sha: "46d9548d0844e3e27a9056ae54d055835e0ba2bcd88380b7f422ce915a399afb",
        native: false,
    },
    Entry {
        id: 8006,
        name: "Material Theme UI",
        summary: "32 themes · Static colors only",
        version: "14.3.1",
        file: "8006/1229476/Material_Theme_UI-14.3.1.zip",
        sha: "c9383668bb2e58e57f8e24c7b8d68ce806c57f9e54a0cedeb9d82c1d15579165",
        native: false,
    },
    Entry {
        id: 12310,
        name: "Gruvbox",
        summary: "6 themes · Warm light and dark palettes",
        version: "0.5.5",
        file: "12310/194775/Gruvbox_Theme-0.5.5.zip",
        sha: "771dca8bdde5e4ab0f43247791db431a738e17fa39de816d653e67e0a870fa83",
        native: false,
    },
    Entry {
        id: 12100,
        name: "Dark Purple",
        summary: "1 theme · Dark surfaces and violet accents",
        version: "1.3",
        file: "12100/159154/DarkPurpleTheme.jar",
        sha: "0f8e384bda8725b303bb7080776eaa648da5e04b0f83885f163d7051b6cc8548",
        native: false,
    },
];

impl Entry {
    fn path(self) -> PathBuf {
        if Service::from_id(self.id).is_some() {
            return paths::data_dir()
                .join("potpourri")
                .join(format!("service-{}.enabled", self.id));
        }
        if self.native {
            paths::data_dir()
                .join("potpourri")
                .join(format!("{}.zip", self.id))
        } else {
            paths::themes_dir().join(format!("potpourri-{}.json", self.id))
        }
    }

    fn install(self, bytes: Vec<u8>, registry: &theme::ThemeRegistry) -> Result<()> {
        ensure!(
            format!("{:x}", Sha256::digest(&bytes)) == self.sha,
            "The Marketplace archive has changed. Installation cancelled."
        );
        let path = self.path();
        let dir = path
            .parent()
            .ok_or_else(|| anyhow::anyhow!("Missing installation folder"))?;
        std::fs::create_dir_all(dir)?;
        let mut archive = tempfile::NamedTempFile::new_in(dir)?;
        archive.write_all(&bytes)?;
        if self.native {
            let plugin = potpourri::bridge::Plugin::load(Some(archive.path()))?;
            ensure!(
                plugin.native.iter().flatten().count() == 9,
                "Unexpected native action set"
            );
            archive.persist_noclobber(path)?;
        } else {
            let family = potpourri::import(archive.path())?;
            theme_settings::deserialize_user_theme(family.json.as_bytes())?;
            let mut theme = tempfile::NamedTempFile::new_in(dir)?;
            theme.write_all(family.json.as_bytes())?;
            theme.persist_noclobber(path)?;
            theme_settings::load_user_theme(registry, family.json.as_bytes())?;
        }
        Ok(())
    }

    fn uninstall(self, registry: &theme::ThemeRegistry) -> Result<()> {
        let path = self.path();
        let names = if self.native {
            Vec::new()
        } else {
            theme_settings::deserialize_user_theme(&std::fs::read(&path)?)?
                .themes
                .into_iter()
                .map(|t| SharedString::from(t.name))
                .collect()
        };
        std::fs::remove_file(path)?;
        if !names.is_empty() {
            registry.remove_user_themes(&names);
        }
        Ok(())
    }
}

pub(super) fn open(
    workspace: &mut Workspace,
    _: &super::OpenPluginStore,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    toggle_store(workspace, Tab::Marketplace, window, cx);
}

/// Navigate without toggling the store off or dismissing another modal.
pub fn show_tab(
    workspace: &mut Workspace,
    tab: Tab,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    if let Some(store) = workspace.active_modal::<Store>(cx) {
        store.update(cx, |store, cx| {
            if store.tab != tab && store.busy.is_none() {
                store.tab = tab;
                store.refresh(0, cx);
            }
            window.focus(&store.focus_handle(cx), cx);
        });
    } else if !workspace.has_active_modal(window, cx) {
        toggle_store(workspace, tab, window, cx);
    }
}

fn toggle_store(
    workspace: &mut Workspace,
    tab: Tab,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let owner = cx.weak_entity();
    workspace.toggle_modal(window, cx, move |window, cx| {
        let mut store = Store::new(owner, tab, window, cx);
        store.extra = Installed::list();
        store.refresh(0, cx);
        store
    });
}

impl Store {
    fn new(
        owner: WeakEntity<Workspace>,
        tab: Tab,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let search = cx.new(|cx| {
            InputField::new(window, cx, "Search JetBrains Marketplace…")
                .start_icon(IconName::MagnifyingGlass)
                .minimum_height(view::SEARCH_HEIGHT)
                .label_min_width(px(0.))
        });
        let weak = cx.weak_entity();
        let subscription = search.read(cx).editor().clone().subscribe(
            Box::new(move |event, _, cx| {
                if !matches!(event, ui_input::ErasedEditorEvent::BufferEdited) {
                    return;
                }
                if let Some(view) = weak.upgrade() {
                    view.update(cx, |store, cx| store.refresh(0, cx));
                }
            }),
            window,
            cx,
        );
        Self {
            tab,
            page: 0,
            product: "",
            results: Page::default(),
            pending: None,
            search_error: None,
            scroll: ScrollHandle::new(),
            extra: Vec::new(),
            expanded: None,
            launch_details: None,
            owner,
            search,
            _subscription: subscription,

            busy: None,
            error: None,
            #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
            qa_install: None,
        }
    }

    fn catalog_reads_allowed(&self) -> bool {
        #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
        if self.qa_install.is_some() {
            return false;
        }
        true
    }
}

#[derive(Debug, PartialEq, Eq, Clone, Copy)]
pub enum Tab {
    Marketplace,
    Tested,
    Installed,
}

struct Store {
    owner: WeakEntity<Workspace>,
    search: Entity<InputField>,
    _subscription: Subscription,
    tab: Tab,
    page: usize,
    product: &'static str,
    results: Page,
    pending: Option<Task<()>>,
    search_error: Option<market::SearchError>,
    scroll: ScrollHandle,
    extra: Vec<Installed>,
    expanded: Option<usize>,
    launch_details: Option<(PathBuf, Entity<launch_details::LaunchDetails>)>,
    busy: Option<usize>,
    error: Option<String>,
    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
    qa_install: Option<qa::InstallCaptureState>,
}

impl ModalView for Store {}
impl EventEmitter<DismissEvent> for Store {}
impl Focusable for Store {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.search.read(cx).focus_handle(cx)
    }
}

impl Store {
    fn change(&mut self, entry: Entry, remove: bool, window: &mut Window, cx: &mut Context<Self>) {
        if self.busy.is_some() {
            return;
        }
        self.busy = Some(entry.id);
        self.error = None;
        cx.notify();
        let registry = theme::ThemeRegistry::global(cx);
        let client = cx.http_client();
        cx.spawn_in(window, async move |this, cx| {
            let result: Result<()> = async {
                if remove {
                    let message = format!("Uninstall {}?", entry.name);
                    if cx
                        .prompt(
                            PromptLevel::Warning,
                            &message,
                            None,
                            &["Cancel", "Uninstall"],
                        )
                        .await?
                        != 1
                    {
                        return Ok(());
                    }
                }
                cx.background_spawn(async move {
                    if remove {
                        return entry.uninstall(&registry);
                    }
                    if Service::from_id(entry.id).is_some() {
                        let path = entry.path();
                        std::fs::create_dir_all(path.parent().unwrap())?;
                        std::fs::File::create_new(path)?;
                        return Ok(());
                    }
                    let url = format!("https://plugins.jetbrains.com/files/{}", entry.file);
                    let response = client.get(&url, Default::default(), true).await?;
                    ensure!(
                        response.status().is_success(),
                        "Marketplace returned {}",
                        response.status()
                    );
                    let mut data = Vec::new();
                    response
                        .into_body()
                        .take(32 * 1024 * 1024 + 1)
                        .read_to_end(&mut data)
                        .await?;
                    entry.install(data, &registry)
                })
                .await
            }
            .await;
            if result.is_ok() {
                let _ = cx.update(|_, cx| plugin_menus::refresh(cx));
            }
            if let Some(view) = this.upgrade() {
                view.update(cx, |store, cx| {
                    store.busy = None;
                    store.error = result.err().map(|e| format!("{e:#}"));
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn launch(&self, entry: Entry, window: &mut Window, cx: &mut Context<Self>) {
        let Some(owner) = self.owner.upgrade() else {
            return;
        };
        cx.emit(DismissEvent);
        window.defer(cx, move |window, cx| {
            if let Some(service) = Service::from_id(entry.id) {
                owner.update(cx, |workspace, cx| {
                    services::open(workspace, service, window, cx)
                });
            } else if entry.native {
                owner.update(cx, |workspace, cx| {
                    super::intellij_action::run(
                        workspace,
                        true,
                        Some((entry.path(), true)),
                        window,
                        cx,
                    )
                });
            } else {
                window
                    .dispatch_action(Box::new(zed_actions::theme_selector::Toggle::default()), cx);
            }
        });
    }
}

impl Store {
    fn refresh(&mut self, page: usize, cx: &mut Context<Self>) {
        if !self.catalog_reads_allowed() {
            return;
        }
        self.pending = None;
        self.page = page;
        self.expanded = None;
        self.launch_details = None;
        self.scroll.set_offset(Default::default());
        self.results = Page::default();
        self.error = None;
        self.search_error = None;
        cx.notify();
        if self.tab != Tab::Marketplace {
            return;
        }
        let product = self.product;
        let query = self.search.read(cx).text(cx).trim().to_string();
        let client = cx.http_client();
        let delay = cx
            .background_executor()
            .timer(std::time::Duration::from_millis(320));
        self.pending = Some(cx.spawn(async move |this, cx| {
            let response = cx
                .background_spawn(async move {
                    if !query.is_empty() {
                        delay.await;
                    }
                    market::search(client.as_ref(), &query, product, page).await
                })
                .await;
            if let Some(view) = this.upgrade() {
                view.update(cx, |store, cx| {
                    store.pending = None;
                    match response {
                        Ok(results) => store.results = results,
                        Err(error) => store.search_error = Some(error),
                    }
                    cx.notify();
                });
            }
        }));
    }

    fn manage(&mut self, operation: Operation, window: &mut Window, cx: &mut Context<Self>) {
        if self.busy.is_some() {
            return;
        }
        self.launch_details = None;
        let client = cx.http_client();
        #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
        let client = if let Some(preview) = self.qa_install.as_ref() {
            let Some(client) = preview.client_for(&operation) else {
                return;
            };
            client
        } else {
            client
        };
        self.busy = Some(match &operation {
            Operation::Install(i) | Operation::Update(i, _) => i.id,
            Operation::Remove(i) | Operation::SetEnabled(i, _) => i.id,
        });
        self.error = None;
        cx.notify();
        let registry = theme::ThemeRegistry::global(cx);
        let workspaces = self
            .owner
            .upgrade()
            .map(|owner| owner.read(cx).app_state().workspace_store.clone());
        cx.spawn_in(window, async move |this, cx| {
            let result: Result<Option<PathBuf>> = async {
                let confirmation = match &operation {
                    Operation::Remove(item) => Some((format!("Uninstall {}?", item.name), None, "Uninstall")),
                    Operation::Update(_, item) => Some((format!("Update {}?", item.name),
                        Some("If a new version is installed, Jzedi closes plugin windows using the previous version and requests consent for future Java runs."), "Update")),
                    _ => None,
                };
                if let Some((title, detail, action)) = confirmation
                    && cx.prompt(PromptLevel::Warning, &title, detail, &["Cancel", action]).await? != 1
                {
                    return Ok(None);
                }
                cx.background_spawn(async move {
                    match operation {
                        Operation::Install(item) => {
                            market::install(client.as_ref(), item, &registry).await?;
                            Ok(None)
                        }
                        Operation::Update(listing, installed) => {
                            market::update(client.as_ref(), listing, installed, &registry).await
                        }
                        Operation::Remove(item) => {
                            item.remove(&registry)?;
                            Ok((!item.theme).then(|| item.path()))
                        }
                        Operation::SetEnabled(item, enabled) => {
                            item.set_enabled(enabled)?;
                            Ok((!enabled).then(|| item.path()))
                        }
                    }
                })
                .await
            }
            .await;
            if let Ok(retired) = &result {
                cx.update(|_, cx| {
                    if let (Some(workspaces), Some(archive)) = (workspaces, retired) {
                        crate::tool_window::retire_archive(&workspaces, archive, cx);
                    }
                    plugin_menus::refresh(cx);
                }).log_err();
            }
            if let Some(view) = this.upgrade() {
                view.update(cx, |store, cx| {
                    store.busy = None;
                    if store.catalog_reads_allowed() {
                        store.extra = Installed::list();
                    }
                    store.error = result.err().map(|e| format!("{e:#}"));
                    cx.notify();
                });
            }
        })
        .detach();
    }
}

enum Operation {
    Install(Listing),
    Update(Listing, Installed),
    Remove(Installed),
    SetEnabled(Installed, bool),
}

pub(super) fn open_service(
    workspace: &mut Workspace,
    id: usize,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    if let Some(entry) = CATALOG.iter().find(|e| e.id == id && e.path().is_file()) {
        if let Some(service) = Service::from_id(entry.id) {
            services::open(workspace, service, window, cx);
            return;
        }
    }
    open(workspace, &super::OpenPluginStore, window, cx);
}
