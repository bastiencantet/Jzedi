use potpourri::contributions;
mod market;
pub(crate) mod plugin_menus;
mod services;
mod services_cli;
use anyhow::{Result, ensure};
use futures::AsyncReadExt;
use gpui::*;
use market::{Installed, Listing, Page};
pub(crate) use market::archive_is_enabled;

use services_cli::Service;
use sha2::{Digest, Sha256};
use std::{io::Write, path::PathBuf};
use ui::{Divider, prelude::*};
use ui_input::InputField;
use util::ResultExt;
use workspace::{ModalView, Workspace};

pub(crate) fn window_dependency_candidates() -> Vec<PathBuf> {
    let mut paths: Vec<_> = Installed::list()
        .into_iter()
        .filter(|item| !item.theme && !item.disabled)
        .map(|item| item.path())
        .collect();
    let directory = paths::data_dir().join("potpourri/dependencies");
    if let Ok(files) = std::fs::read_dir(directory) {
        paths.extend(files.flatten().filter_map(|file| {
            let path = file.path();
            (file.file_type().ok()?.is_file()
                && matches!(path.extension()?.to_str()?, "jar" | "zip"))
                .then_some(path)
        }));
    }
    paths
}


pub(crate) async fn choose_optional_dependencies(
    optional: Vec<String>,
    cx: &mut AsyncWindowContext,
) -> Result<Option<Vec<String>>> {
    if optional.is_empty() {
        return Ok(Some(Vec::new()));
    }
    let displayed = optional.len().min(12);
    let mut detail = format!(
        "Installed optional providers can enable extra plugin features.\n\n{}",
        optional[..displayed].join("\n")
    );
    if optional.len() > displayed {
        detail.push_str(&format!("\n(+{} more)", optional.len() - displayed));
    }
    let choice = cx.prompt(PromptLevel::Info, "Include optional plugin dependencies?", Some(&detail),
        &["Use Required Dependencies", "Include Installed Optional Dependencies", "Cancel"]).await?;
    Ok(match choice {
        0 => Some(Vec::new()),
        1 => Some(optional),
        _ => None,
    })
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
    let owner = cx.weak_entity();
    workspace.toggle_modal(window, cx, move |window, cx: &mut Context<Store>| {
        let search = cx.new(|cx| {
            InputField::new(window, cx, "Search JetBrains Marketplace…")
                .start_icon(IconName::MagnifyingGlass)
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
        let mut store = Store {
            tab: Tab::Marketplace,
            page: 0,
            product: "",
            results: Page::default(),
            pending: None,
            search_error: None,
            scroll: ScrollHandle::new(),
            extra: Installed::list(),
            expanded: None,
            owner,
            search,
            _subscription: subscription,

            busy: None,
            error: None,
        };
        store.refresh(0, cx);
        store
    });
}

#[derive(PartialEq, Eq, Clone, Copy)]
enum Tab {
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
    search_error: Option<String>,
    scroll: ScrollHandle,
    extra: Vec<Installed>,
    expanded: Option<usize>,
    busy: Option<usize>,
    error: Option<String>,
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

    fn row(&self, entry: Entry, installed: bool, cx: &mut Context<Self>) -> impl IntoElement {
        let busy = self.busy == Some(entry.id);
        h_flex()
            .w_full()
            .gap_3()
            .px_4()
            .py_3()
            .child(
                div().flex_none().child(
                    Icon::new(if entry.native {
                        IconName::Code
                    } else {
                        IconName::Image
                    })
                    .size(IconSize::Medium)
                    .color(Color::Accent),
                ),
            )
            .child(
                v_flex()
                    .flex_1()
                    .min_w_0()
                    .gap_0p5()
                    .child(
                        h_flex()
                            .gap_2()
                            .child(Label::new(entry.name).weight(FontWeight::SEMIBOLD))
                            .child(
                                Label::new(entry.version)
                                    .size(LabelSize::Small)
                                    .color(Color::Muted),
                            ),
                    )
                    .child(
                        Label::new(entry.summary)
                            .truncate()
                            .size(LabelSize::Small)
                            .color(Color::Muted),
                    ),
            )
            .when(installed && !busy, |row| {
                row.child(
                    Button::new(
                        ("use", entry.id),
                        if Service::from_id(entry.id).is_some() {
                            "Open"
                        } else if entry.native {
                            "Run"
                        } else {
                            "Choose Theme"
                        },
                    )
                    .style(ButtonStyle::Filled)
                    .on_click(
                        cx.listener(move |this, _, window, cx| this.launch(entry, window, cx)),
                    ),
                )
            })
            .child(
                Button::new(
                    ("install", entry.id),
                    if busy {
                        "Working…"
                    } else if installed {
                        "Uninstall"
                    } else {
                        "Install"
                    },
                )
                .style(if installed {
                    ButtonStyle::Outlined
                } else {
                    ButtonStyle::Tinted(ui::TintColor::Accent)
                })
                .disabled(self.busy.is_some())
                .on_click(
                    cx.listener(move |this, _, window, cx| {
                        this.change(entry, installed, window, cx)
                    }),
                ),
            )
    }
}

impl Store {
    fn refresh(&mut self, page: usize, cx: &mut Context<Self>) {
        self.pending = None;
        self.page = page;
        self.expanded = None;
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
                        Err(err) => {
                            store.search_error = Some(format!("Marketplace unavailable. {err}"))
                        }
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
        self.busy = Some(match &operation {
            Operation::Install(i) | Operation::Update(i, _) => i.id,
            Operation::Remove(i) | Operation::SetEnabled(i, _) => i.id,
        });
        self.error = None;
        cx.notify();
        let registry = theme::ThemeRegistry::global(cx);
        let client = cx.http_client();
        let workspaces = self.owner.upgrade().map(|owner| owner.read(cx).app_state().workspace_store.clone());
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
                    store.extra = Installed::list();
                    store.error = result.err().map(|e| format!("{e:#}"));
                    cx.notify();
                });
            }
        })
        .detach();
    }

    fn installed_row(&self, item: &Installed, listing: Option<&Listing>, cx: &mut Context<Self>) -> AnyElement {
        let record = item.clone();
        let path = item.path();
        let is_theme = item.theme;
        let has_window = !item.disabled && plugin_menus::has_window(&path, cx);
        let classes = plugin_menus::available_classes(&path, cx);
        let unavailable = item.disabled || (!is_theme && classes == Some(0));
        let subtitle = if is_theme {
            format!("{} themes · {}", item.count, item.version)
        } else if item.disabled {
            format!("Disabled · {}", item.version)
        } else if unavailable {
            format!(
                "{} declared actions · No compatible action executor · {}",
                item.count, item.version
            )
        } else {
            format!(
                "{} declared actions · Java compatibility unverified · {}",
                item.count, item.version
            )
        };
        h_flex()
            .w_full()
            .gap_3()
            .px_4()
            .py_3()
            .child(
                v_flex()
                    .flex_1()
                    .min_w_0()
                    .child(
                        Label::new(item.name.clone())
                            .truncate()
                            .weight(FontWeight::SEMIBOLD),
                    )
                    .child(
                        Label::new(subtitle)
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .truncate(),
                    ),
            )
            .when(has_window, |row| {
                let archive = path.clone();
                row.child(
                    Button::new(("plugin-window", item.id), "Tool Window…")
                        .style(ButtonStyle::Filled)
                        .on_click(cx.listener(move |this, _, window, cx| {
                            let Some(owner) = this.owner.upgrade() else {
                                return;
                            };
                            let archive = archive.clone();
                            cx.emit(DismissEvent);
                            window.defer(cx, move |window, cx| {
                                owner.update(cx, |_, cx| {
                                    crate::tool_window::launch(Some(archive), None, window, cx);
                                })
                            });
                        })),
                )
            })
            .child(
                Button::new(
                    ("run-market", item.id),
                    if is_theme {
                        "Choose Theme"
                    } else if unavailable {
                        "Unavailable"
                    } else {
                        "Run…"
                    },
                )
                .disabled(unavailable)
                .style(ButtonStyle::Filled)
                .on_click(cx.listener(move |this, _, window, cx| {
                    let Some(owner) = this.owner.upgrade() else {
                        return;
                    };
                    let path = path.clone();
                    cx.emit(DismissEvent);
                    window.defer(cx, move |window, cx| {
                        if is_theme {
                            window.dispatch_action(
                                Box::new(zed_actions::theme_selector::Toggle::default()),
                                cx,
                            );
                        } else {
                            owner.update(cx, |workspace, cx| {
                                super::intellij_action::run(
                                    workspace,
                                    true,
                                    Some((path, false)),
                                    window,
                                    cx,
                                )
                            });
                        }
                    });
                })),
            )
            .when_some(listing.filter(|listing| !is_theme && listing.pricing.as_deref() == Some("FREE")), |row, listing| {
                let listing = listing.clone();
                let installed = item.clone();
                row.child(
                    Button::new(("update-market", item.id), "Update…")
                        .style(ButtonStyle::Outlined)
                        .disabled(self.busy.is_some())
                        .on_click(cx.listener(move |store, _, window, cx| {
                            store.manage(Operation::Update(listing.clone(), installed.clone()), window, cx)
                        })),
                )
            })
            .when(!item.theme, |row| {
                let item = item.clone();
                let enable = item.disabled;
                row.child(
                    Button::new(("activate-market", item.id), if enable { "Enable" } else { "Disable" })
                        .style(ButtonStyle::Outlined)
                        .disabled(self.busy.is_some())
                        .on_click(cx.listener(move |store, _, window, cx| {
                            store.manage(Operation::SetEnabled(item.clone(), enable), window, cx)
                        })),
                )
            })
            .child(
                Button::new(("remove-market", item.id), "Uninstall")
                    .style(ButtonStyle::Outlined)
                    .disabled(self.busy.is_some())
                    .on_click(cx.listener(move |this, _, window, cx| {
                        this.manage(Operation::Remove(record.clone()), window, cx)
                    })),
            )
            .into_any_element()
    }

    fn listing(&self, listing: &Listing, cx: &mut Context<Self>) -> AnyElement {
        let id = listing.id;
        if let Some(&known) = CATALOG
            .iter()
            .find(|e| e.id == id && Service::from_id(id).is_none())
        {
            return self
                .row(known, known.path().is_file(), cx)
                .into_any_element();
        }
        if let Some(item) = self.extra.iter().find(|e| e.id == id) {
            return self.installed_row(item, Some(listing), cx);
        }
        let vendor = listing
            .vendor
            .as_ref()
            .map(|v| v.name.as_str())
            .unwrap_or("Unknown vendor");
        let downloads = listing.downloads.unwrap_or_default();
        let rating = listing
            .rating
            .filter(|r| *r > 0.)
            .map(|r| format!("  ·  ★ {r:.1}"))
            .unwrap_or_default();
        let price = listing.pricing.as_deref().unwrap_or("Unknown");
        let free = price == "FREE";
        let expanded = self.expanded == Some(id);
        let item = listing.clone();
        let subtitle = format!("{vendor}  ·  {downloads} downloads{rating}  ·  {price}");
        let preview = listing.preview.clone().unwrap_or_default();
        let tags = listing.tags.join("  ·  ");
        v_flex()
            .w_full()
            .px_4()
            .py_2()
            .gap_1()
            .child(
                h_flex()
                    .gap_2()
                    .w_full()
                    .child(
                        v_flex()
                            .flex_1()
                            .min_w_0()
                            .child(Label::new(listing.name.clone()).weight(FontWeight::SEMIBOLD).truncate())
                            .child(Label::new(subtitle).size(LabelSize::Small).color(Color::Muted).truncate()),
                    )
                    .child(Button::new(("details", id), if expanded { "Less" } else { "Details" }).on_click(cx.listener(move |this, _, _, cx| {
                        this.expanded = (!expanded).then_some(id);
                        cx.notify();
                    })))
                    .when(free, |row| {
                        row.child(
                            Button::new(("add", id), if self.busy == Some(id) { "Checking…" } else { "Install" })
                                .style(ButtonStyle::Tinted(ui::TintColor::Accent))
                                .disabled(self.busy.is_some())
                                .on_click(cx.listener(move |this, _, window, cx| this.manage(Operation::Install(item.clone()), window, cx))),
                        )
                    })
                    .when(!free || expanded, |row| {
                        row.child(Button::new(("web", id), "JetBrains ↗").style(ButtonStyle::Outlined).on_click(move |_, _, cx| cx.open_url(&format!("https://plugins.jetbrains.com/plugin/{id}"))))
                    }),
            )
            .when(expanded, |row| {
                row.child(div().text_sm().child(preview)).child(Label::new(tags).size(LabelSize::Small).color(Color::Muted).truncate()).child(
                    Label::new(if free {
                        "Experimental · Only static themes and standalone actions can be installed."
                    } else {
                        "See JetBrains Marketplace for licensing and availability."
                    })
                    .size(LabelSize::Small)
                    .color(Color::Accent),
                )
            })
            .into_any_element()
    }
}

enum Operation {
    Install(Listing),
    Update(Listing, Installed),
    Remove(Installed),
    SetEnabled(Installed, bool),
}

impl Render for Store {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let query = self.search.read(cx).text(cx).trim().to_lowercase();
        let count = self.extra.len() + CATALOG.iter().filter(|e| e.path().is_file()).count();
        let mut rows = Vec::new();
        let online = self.tab == Tab::Marketplace;
        if online {
            for item in &self.results.plugins {
                rows.push(self.listing(item, cx));
                rows.push(Divider::horizontal().into_any_element());
            }
        } else {
            for &entry in CATALOG {
                let installed = entry.path().is_file();
                if self.tab == Tab::Installed && !installed {
                    continue;
                }
                let key = format!("{} {}", entry.name, entry.summary).to_lowercase();
                if !query.split_whitespace().all(|word| key.contains(word)) {
                    continue;
                }
                rows.push(self.row(entry, installed, cx).into_any_element());
                rows.push(Divider::horizontal().into_any_element());
            }
            if self.tab == Tab::Installed {
                for item in &self.extra {
                    if item.name.to_lowercase().contains(&query) {
                        rows.push(self.installed_row(item, None, cx));
                        rows.push(Divider::horizontal().into_any_element());
                    }
                }
            }
        }
        let empty = rows.is_empty();
        let empty_text = if self.pending.is_some() {
            "Searching JetBrains Marketplace…"
        } else if self.search_error.is_some() {
            "The Tested and Installed tabs are available offline."
        } else if self.tab == Tab::Installed && count == 0 {
            "No plugins installed yet."
        } else {
            "No matching plugins."
        };
        let page = self.page;
        let first = page * market::SIZE;
        let last = first + self.results.plugins.len();
        let total = self.results.total;
        let status = if total >= 10000 {
            "10,000+".to_string()
        } else {
            total.to_string()
        };
        let error = self.error.clone().or_else(|| self.search_error.clone());
        let tabs = [
            (Tab::Marketplace, "Marketplace".to_string()),
            (Tab::Tested, "Tested".to_string()),
            (Tab::Installed, format!("Installed ({count})")),
        ];
        v_flex()
            .w((window.viewport_size().width - px(32.)).min(px(850.)))
            .elevation_3(cx)
            .rounded_lg()
            .overflow_hidden()
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .on_mouse_down_out(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))
            .child(
                h_flex()
                    .px_4()
                    .py_3()
                    .justify_between()
                    .child(Headline::new("Plugins").size(HeadlineSize::Small))
                    .child(IconButton::new("close-store", IconName::Close).on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))),
            )
            .child(
                h_flex()
                    .px_4()
                    .pb_3()
                    .gap_2()
                    .children(tabs.into_iter().enumerate().map(|(i, (tab, title))| {
                        Button::new(("tab", i), title).toggle_state(self.tab == tab).on_click(cx.listener(move |this, _, _, cx| {
                            this.tab = tab;
                            this.refresh(0, cx);
                        }))
                    }))
                    .child(div().flex_1().child(self.search.clone())),
            )
            .when(online, |view| {
                view.child(
                    h_flex()
                        .px_4()
                        .pb_2()
                        .gap_2()
                        .children([("", "All IDEs"), ("WebStorm", "WebStorm"), ("idea", "IntelliJ IDEA")].into_iter().enumerate().map(|(i, (product, title))| {
                            Button::new(("product", i), title).toggle_state(self.product == product).on_click(cx.listener(move |this, _, _, cx| {
                                this.product = product;
                                this.refresh(0, cx);
                            }))
                        }))
                        .child(div().flex_1())
                        .when(!empty, |line| line.child(Label::new(format!("{}–{last} of {status}", first + 1)).size(LabelSize::Small).color(Color::Muted)))
                        .child(Button::new("previous", "Previous").disabled(page == 0).on_click(cx.listener(move |this, _, _, cx| this.refresh(page.saturating_sub(1), cx))))
                        .child(Button::new("next", "Next").disabled(last >= total || empty).on_click(cx.listener(move |this, _, _, cx| this.refresh(page + 1, cx)))),
                )
            })
            .child(Divider::horizontal())
            .child(
                v_flex()
                    .id("store-list")
                    .track_scroll(&self.scroll)
                    .overflow_y_scroll()
                    .max_h(window.viewport_size().height * 0.49)
                    .children(rows)
                    .when(empty, |list| list.child(div().p_4().child(Label::new(empty_text).color(Color::Muted)))),
            )
            .child(
                h_flex()
                    .px_4()
                    .py_2()
                    .gap_2()
                    .child(div().flex_1().text_sm().text_color(if error.is_some() { Color::Error.color(cx) } else { Color::Muted.color(cx) }).child(error.unwrap_or_else(|| {
                        if online {
                            "Install checks free packages up to 32 MiB. Java actions are experimental and require confirmation.".into()
                        } else {
                            "PotPourri  ·  Local library".into()
                        }
                    })))
                    .when(self.search_error.is_some(), |line| line.child(Button::new("retry", "Retry").on_click(cx.listener(move |this, _, _, cx| this.refresh(page, cx))))),
            )
    }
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
