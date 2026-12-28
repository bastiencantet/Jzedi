mod catalog;

use catalog::{CORE, Command, MODULES, Module, WorkspaceModules};
use db::kvp::KeyValueStore;
use gpui::{Action, DismissEvent, Entity, EventEmitter, FocusHandle, Focusable};
use ui::prelude::*;
use util::ResultExt as _;
use util::rel_path::RelPath;
use workspace::{ModalView, Workspace, notifications::NotifyTaskExt};

gpui::actions!(jzedi, [OpenModules]);

#[derive(Default)]
struct Session {
    scope: Option<String>,
    modules: WorkspaceModules,
}

impl Session {
    fn open(&mut self, scope: Option<String>, cx: &App) {
        if self.scope == scope {
            return;
        }
        self.scope = scope;
        self.modules = WorkspaceModules::default();
        if let Some(scope) = &self.scope {
            let store = KeyValueStore::global(cx);
            for module in MODULES
                .iter()
                .copied()
                .filter(|module| module.id != CORE.id && !module.commands.is_empty())
            {
                let setting = store
                    .scoped(scope)
                    .read(module.id)
                    .log_err()
                    .flatten()
                    .and_then(|value| value.parse::<bool>().log_err());
                self.modules.configure(module, setting);
            }
        }
    }

    fn configure(&mut self, module: Module, setting: Option<bool>, cx: &mut Context<Self>) {
        self.modules.configure(module, setting);
        if let Some(scope) = self.scope.clone() {
            let store = KeyValueStore::global(cx);
            cx.spawn(async move |_, _| {
                let preferences = store.scoped(&scope);
                match setting {
                    Some(enabled) => {
                        preferences
                            .write(module.id.into(), enabled.to_string())
                            .await
                    }
                    None => preferences.delete(module.id.into()).await,
                }
            })
            .detach_and_log_err(cx);
        }
    }
}

fn refresh(modules: &mut WorkspaceModules, trees: &[Entity<project::Worktree>], cx: &App) {
    modules.refresh(|marker| {
        RelPath::from_unix_str(marker).is_ok_and(|path| {
            trees.iter().any(|tree| {
                tree.read(cx)
                    .entry_for_path(path)
                    .is_some_and(|entry| entry.is_file() && !entry.is_external && !entry.is_ignored)
            })
        })
    });
    // Traverse the existing index only. Bound the work on the UI thread, even
    // when an ignored dependency directory has already been expanded.
    for tree in trees {
        let tree = tree.read(cx);
        let mut queue = std::collections::VecDeque::from([RelPath::empty()]);
        let mut remaining = 4096usize;
        while let Some(directory) = queue.pop_front() {
            if remaining == 0 {
                break;
            }
            for entry in tree.child_entries(directory).take(remaining) {
                remaining -= 1;
                if entry.is_ignored || entry.is_external || entry.is_hidden {
                    continue;
                }
                if entry.is_file() {
                    modules.consider_nested(entry.path.as_unix_str());
                } else if entry.is_dir()
                    && queue.len() < 128
                    && (directory.is_empty()
                        || matches!(
                            directory.as_unix_str(),
                            "apps" | "packages" | "services" | "modules" | "projects"
                        ))
                    && !matches!(
                        entry.path.file_name(),
                        Some("node_modules" | "target" | "dist" | "build" | "vendor")
                    )
                {
                    queue.push_back(entry.path.as_ref());
                }
            }
        }
    }
}

pub(super) fn register(workspace: &mut Workspace, cx: &mut Context<Workspace>) {
    let state = cx.new(|_| Session::default());
    workspace.register_action(move |workspace, _: &OpenModules, window, cx| {
        let state = state.clone();
        let owner = cx.weak_entity();
        let mut trees = workspace.visible_worktrees(cx).collect::<Vec<_>>();
        if let Some(active) = workspace
            .active_item(cx)
            .and_then(|item| item.project_path(cx))
        {
            trees.sort_by_key(|tree| tree.read(cx).id() != active.worktree_id);
        }
        let selection = state.update(cx, |session, cx| {
            let scope = if workspace.project().read(cx).is_local() && !trees.is_empty() {
                catalog::local_scope(trees.iter().map(|tree| tree.read(cx).abs_path()))
            } else {
                workspace
                    .database_id()
                    .map(|id| format!("jzedi.modules.{}", i64::from(id)))
            };
            session.open(scope, cx);
            let modules = &mut session.modules;
            refresh(modules, &trees, cx);
            modules
                .active()
                .find(|module| module.id != CORE.id)
                .unwrap_or(CORE)
        });
        let previous = window.focused(cx);
        workspace.toggle_modal(window, cx, move |_, cx| {
            let subscriptions = trees
                .iter()
                .map(|tree| {
                    cx.observe(tree, |panel: &mut ModulePanel, _, cx| {
                        panel.state.update(cx, |session, cx| {
                            refresh(&mut session.modules, &panel.trees, cx)
                        });
                        cx.notify();
                    })
                })
                .collect();
            ModulePanel {
                owner,
                trees,
                _subscriptions: subscriptions,
                focus: cx.focus_handle(),
                previous,
                state,
                selection,
            }
        });
    });
}

struct ModulePanel {
    owner: gpui::WeakEntity<Workspace>,
    trees: Vec<Entity<project::Worktree>>,
    _subscriptions: Vec<gpui::Subscription>,
    focus: FocusHandle,
    previous: Option<FocusHandle>,
    state: Entity<Session>,
    selection: Module,
}

impl ModalView for ModulePanel {}
impl EventEmitter<DismissEvent> for ModulePanel {}
impl Focusable for ModulePanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}

fn section_title(title: &'static str) -> Label {
    Label::new(title)
        .weight(gpui::FontWeight::SEMIBOLD)
        .size(LabelSize::Small)
        .color(Color::Muted)
}

impl Module {
    fn icon(self) -> Icon {
        match self.id {
            "core" => Icon::new(IconName::Box),
            "web" => Icon::new(IconName::Code),
            "native" => Icon::from_path("icons/file_icons/cpp.svg"),
            "mobile" => Icon::from_path("icons/file_icons/swift.svg"),
            "jvm" => Icon::from_path("icons/file_icons/java.svg"),
            "data" => Icon::new(IconName::DatabaseZap),
            "cloud" => Icon::new(IconName::Server),
            "dotnet" => Icon::new(IconName::FileCode),
            id => Icon::from_path(format!("icons/file_icons/{id}.svg")),
        }
        .color(if self.commands.is_empty() {
            Color::Muted
        } else {
            Color::Accent
        })
    }
}

impl Command {
    fn presentation(self) -> (&'static str, IconName) {
        match self {
            Self::Search => ("Workspace", IconName::MagnifyingGlass),
            Self::Changes => ("Workspace", IconName::GitBranch),
            Self::Terminal => ("Workspace", IconName::Terminal),
            Self::Extensions => ("Workspace", IconName::Box),
            Self::Problems => ("Code", IconName::Warning),
            Self::Rename => ("Code", IconName::Pencil),
            Self::Format => ("Code", IconName::IslandsReformat),
            Self::Imports => ("Code", IconName::ListTree),
            Self::Tasks => ("Run and Debug", IconName::PlayOutlined),
            Self::Debug => ("Run and Debug", IconName::Debug),
            Self::ConfigureTasks => ("Run and Debug", IconName::Settings),
            Self::ConfigureDebug => ("Run and Debug", IconName::FileCode),
        }
    }

    fn action(self) -> Box<dyn Action> {
        match self {
            Self::Search => Box::new(project_symbols::search_everywhere::Toggle),
            Self::Changes => Box::new(git_ui::git_panel::ActivateChangesTab),
            Self::Terminal => Box::new(terminal_view::terminal_panel::Toggle),
            Self::Extensions => Box::new(zed_actions::Extensions::default()),
            Self::Problems => Box::new(diagnostics::Deploy),
            Self::Format => Box::new(editor::actions::Format),
            Self::Imports => Box::new(editor::actions::OrganizeImports),
            Self::Rename => Box::new(editor::actions::Rename),
            Self::Tasks => Box::new(zed_actions::Spawn::ViaModal {
                reveal_target: None,
            }),
            Self::Debug => Box::new(debugger_ui::Start),
            Self::ConfigureTasks => Box::new(zed_actions::OpenProjectTasks),
            Self::ConfigureDebug => Box::new(zed_actions::OpenProjectDebugTasks),
        }
    }
}

impl ModulePanel {
    fn manifest(&self, cx: &App) -> Option<project::ProjectPath> {
        let marker = self.state.read(cx).modules.marker(self.selection)?;
        let path = RelPath::from_unix_str(marker).ok()?;
        self.trees.iter().find_map(|tree| {
            let tree = tree.read(cx);
            let entry = tree.entry_for_path(path)?;
            (entry.is_file() && !entry.is_external && !entry.is_ignored).then(|| {
                project::ProjectPath {
                    worktree_id: tree.id(),
                    path: entry.path.clone(),
                }
            })
        })
    }

    fn open_manifest(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(path) = self.manifest(cx) else {
            return;
        };
        let owner = self.owner.clone();
        cx.emit(DismissEvent);
        window.defer(cx, move |window, cx| {
            if let Some(workspace) = owner.upgrade() {
                workspace.update(cx, |workspace, cx| {
                    workspace
                        .open_path(path, None, true, window, cx)
                        .detach_and_notify_err(owner, window, cx);
                });
            }
        });
    }
}

impl Render for ModulePanel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let selected = self.selection;
        let session = self.state.read(cx);
        let modules = &session.modules;
        let preference = modules.preference(selected);
        let enabled = modules.enabled(selected);
        let colors = cx.theme().colors();
        let height = (window.viewport_size().height * 0.66).min(px(440.));
        let width = px(690.).min(window.viewport_size().width * 0.94);
        let mut list = v_flex()
            .id("module-list")
            .overflow_y_scroll()
            .h(height)
            .w((width * 0.35).min(px(204.)))
            .flex_none()
            .bg(colors.editor_background)
            .border_r_1()
            .border_color(colors.border)
            .px_2()
            .py_2();
        for (planned, title) in [(false, "Available"), (true, "Planned")] {
            list = list
                .child(
                    h_flex()
                        .flex_none()
                        .h(px(29.))
                        .px_2()
                        .child(section_title(title)),
                )
                .children(
                    MODULES
                        .iter()
                        .copied()
                        .filter(|module| module.commands.is_empty() == planned)
                        .map(|module| {
                            let current = module.id == selected.id;
                            h_flex()
                                .id(module.id)
                                .cursor_pointer()
                                .flex_none()
                                .h(px(28.))
                                .gap_2()
                                .px_2()
                                .rounded_md()
                                .when(current, |row| row.bg(colors.element_selected))
                                .when(!current, |row| {
                                    row.hover(|style| style.bg(colors.element_hover))
                                })
                                .child(module.icon())
                                .child(div().flex_1().min_w_0().child(
                                    Label::new(module.name).truncate().color(
                                        if planned && !current {
                                            Color::Muted
                                        } else {
                                            Color::Default
                                        },
                                    ),
                                ))
                                .when(modules.enabled(module), |row| {
                                    row.child(
                                        Icon::new(IconName::Check)
                                            .size(IconSize::Small)
                                            .color(Color::Accent),
                                    )
                                })
                                .on_click(cx.listener(move |panel, _, _, cx| {
                                    panel.selection = module;
                                    cx.notify();
                                }))
                        }),
                );
        }
        let mut panel = v_flex()
            .flex_1()
            .min_w_0()
            .h(height)
            .px_5()
            .py_4()
            .id("module-details")
            .overflow_y_scroll()
            .child(
                h_flex()
                    .flex_none()
                    .justify_between()
                    .gap_2()
                    .child(
                        h_flex()
                            .gap_2()
                            .child(selected.icon().size(IconSize::Custom(rems_from_px(21_f32))))
                            .child(
                                Label::new(selected.name)
                                    .size(LabelSize::Large)
                                    .weight(gpui::FontWeight::SEMIBOLD),
                            ),
                    )
                    .when(
                        !selected.commands.is_empty() && selected.id != CORE.id,
                        |header| {
                            header.child(
                                h_flex()
                                    .bg(colors.editor_background)
                                    .border_1()
                                    .border_color(colors.border)
                                    .p(px(2.))
                                    .rounded_md()
                                    .gap(px(2.))
                                    .children(
                                        [("Auto", None), ("On", Some(true)), ("Off", Some(false))]
                                            .into_iter()
                                            .map(|(label, setting)| {
                                                Button::new(label, label)
                                                    .width(px(46.))
                                                    .toggle_state(preference == setting)
                                                    .on_click(cx.listener(
                                                        move |panel, _, _, cx| {
                                                            panel.state.update(
                                                                cx,
                                                                |session, cx| {
                                                                    session.configure(
                                                                        selected, setting, cx,
                                                                    )
                                                                },
                                                            );
                                                            cx.notify();
                                                        },
                                                    ))
                                            }),
                                    ),
                            )
                        },
                    ),
            )
            .child(
                div()
                    .mt_1()
                    .child(Label::new(selected.description).color(Color::Muted)),
            );
        if let Some(marker) = modules
            .marker(selected)
            .filter(|_| self.manifest(cx).is_some())
        {
            panel = panel.child(
                h_flex()
                    .id("open-marker")
                    .flex_none()
                    .mt_2()
                    .gap_2()
                    .h(px(28.))
                    .cursor_pointer()
                    .rounded_md()
                    .hover(|style| style.bg(colors.element_hover))
                    .child(Icon::new(IconName::File).color(Color::Muted))
                    .child(
                        div().min_w_0().flex_shrink(1.).child(
                            Label::new(marker.to_owned())
                                .truncate_start()
                                .color(Color::Accent),
                        ),
                    )
                    .child(
                        Icon::new(IconName::ArrowUpRight)
                            .size(IconSize::Small)
                            .color(Color::Accent),
                    )
                    .on_click(cx.listener(|panel, _, window, cx| panel.open_manifest(window, cx))),
            );
        }
        if enabled {
            let mut last_group = None;
            for &(label, command) in selected.commands {
                let (group, icon) = command.presentation();
                if last_group != Some(group) {
                    panel = panel.child(
                        h_flex()
                            .h(px(33.))
                            .flex_none()
                            .gap_3()
                            .child(section_title(group))
                            .child(div().flex_1().h(px(1.)).bg(colors.border)),
                    );
                    last_group = Some(group);
                }
                let action = command.action();
                let shortcut = if let Some(previous) = &self.previous {
                    ui::KeyBinding::for_action_in(action.as_ref(), previous, cx)
                } else {
                    ui::KeyBinding::for_action(action.as_ref(), cx)
                };
                panel = panel.child(
                    h_flex()
                        .id(label)
                        .flex_none()
                        .h(px(29.))
                        .px_2()
                        .gap_2()
                        .rounded_md()
                        .cursor_pointer()
                        .hover(|style| style.bg(colors.element_hover))
                        .child(Icon::new(icon).color(match command {
                            Command::Tasks | Command::Debug => Color::Success,
                            Command::Problems => Color::Warning,
                            _ => Color::Muted,
                        }))
                        .child(div().min_w_0().flex_1().child(Label::new(label).truncate()))
                        .when(width > px(550.), |row| row.child(shortcut))
                        .on_click(cx.listener(move |panel, _, window, cx| {
                            let previous = panel.previous.clone();
                            cx.emit(DismissEvent);
                            window.defer(cx, move |window, cx| {
                                if let Some(previous) = previous {
                                    previous.focus(window, cx);
                                }
                                window.dispatch_action(command.action(), cx);
                            });
                        })),
                );
            }
        } else {
            panel = panel.child(
                div()
                    .mt_4()
                    .pt_3()
                    .border_t_1()
                    .border_color(colors.border)
                    .child(
                        Label::new(if selected.commands.is_empty() {
                            "This module is planned. Commands are not available yet."
                        } else if preference == Some(false) {
                            "Choose Auto or On to show project commands."
                        } else {
                            "No matching project found. Choose On to show commands."
                        })
                        .color(Color::Muted),
                    ),
            );
        }
        v_flex()
            .track_focus(&self.focus)
            .key_context("JzediModules")
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .elevation_3(cx)
            .w(width)
            .overflow_hidden()
            .child(
                h_flex()
                    .h(px(43.))
                    .px_4()
                    .border_b_1()
                    .border_color(colors.border)
                    .justify_between()
                    .child(Label::new("IDE Modules").weight(gpui::FontWeight::SEMIBOLD))
                    .child(
                        IconButton::new("close-modules", IconName::Close)
                            .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                    ),
            )
            .child(h_flex().items_start().child(list).child(panel))
            .child(
                h_flex()
                    .h(px(48.))
                    .px_4()
                    .gap_2()
                    .border_t_1()
                    .border_color(colors.border)
                    .child(
                        div().flex_1().min_w_0().child(
                            Label::new(if session.scope.is_some() {
                                "Shortcut preferences are saved for this workspace."
                            } else {
                                "Shortcut preferences apply to this session only."
                            })
                            .truncate()
                            .size(LabelSize::Small)
                            .color(Color::Muted),
                        ),
                    )
                    .child(
                        Button::new("done", "Done")
                            .width(px(76.))
                            .style(ButtonStyle::Tinted(ui::TintColor::Accent))
                            .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                    ),
            )
    }
}

#[cfg(all(target_os = "macos", debug_assertions, feature = "modules-qa"))]
mod preview;
#[cfg(all(target_os = "macos", debug_assertions, feature = "modules-qa"))]
pub(crate) use preview::preview_modules;
