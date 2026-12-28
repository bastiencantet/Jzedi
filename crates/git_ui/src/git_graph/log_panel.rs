use super::{GitGraph, GitStore, GitStoreEvent, LogSource, Open, TogglePanel};
use gpui::{Action, Entity, EventEmitter, FocusHandle, Focusable, WeakEntity};
use ui::{Tooltip, prelude::*};
use workspace::{
    Workspace,
    dock::{DockPosition, Panel, PanelEvent},
};

pub fn add_log_panel(workspace: &mut Workspace, window: &mut Window, cx: &mut Context<Workspace>) {
    let store = workspace.project().read(cx).git_store().clone();
    let owner = cx.weak_entity();
    let panel = cx.new(|cx| {
        cx.subscribe_in(
            &store,
            window,
            |panel: &mut GitLogPanel, _, event, window, cx| {
                if matches!(
                    event,
                    GitStoreEvent::ActiveRepositoryChanged(_)
                        | GitStoreEvent::RepositoryAdded
                        | GitStoreEvent::RepositoryRemoved(_)
                ) {
                    panel.sync_repository(window, cx);
                }
            },
        )
        .detach();
        GitLogPanel {
            owner,
            store,
            graph: None,
            active: false,
            focus: cx.focus_handle(),
        }
    });
    workspace.add_panel(panel, window, cx);
    workspace.register_action(|workspace, _: &TogglePanel, window, cx| {
        if workspace
            .panel::<GitLogPanel>(cx)
            .is_some_and(|panel| panel.focus_handle(cx).contains_focused(window, cx))
        {
            workspace.close_panel::<GitLogPanel>(window, cx);
        } else {
            workspace.focus_panel::<GitLogPanel>(window, cx);
        }
    });
}

struct GitLogPanel {
    owner: WeakEntity<Workspace>,
    store: Entity<GitStore>,
    graph: Option<Entity<GitGraph>>,
    active: bool,
    focus: FocusHandle,
}

impl GitLogPanel {
    fn sync_repository(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let repository = self.store.read(cx).active_repository();
        let id = repository.as_ref().map(|repo| repo.read(cx).id);
        if self.graph.as_ref().map(|graph| graph.read(cx).repo_id) == id {
            return;
        }

        // A graph owns asynchronous queries and a commit selection for one checkout.
        // Never carry those into another checkout or start loading a hidden log.
        let focused = self.focus.contains_focused(window, cx);
        self.graph = id.filter(|_| self.active).map(|id| {
            cx.new(|cx| {
                let mut graph = GitGraph::new(
                    id,
                    self.store.clone(),
                    self.owner.clone(),
                    Some(LogSource::All),
                    window,
                    cx,
                );
                graph.enable_log_view(window, cx);
                graph
            })
        });
        if focused {
            self.activation_focus_handle(cx).focus(window, cx);
        }
        cx.notify();
    }
}

impl EventEmitter<PanelEvent> for GitLogPanel {}
impl Focusable for GitLogPanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}

impl Panel for GitLogPanel {
    fn persistent_name() -> &'static str {
        "GitLogPanel"
    }
    fn panel_key() -> &'static str {
        "GitLogPanel"
    }
    fn position(&self, _: &Window, _: &App) -> DockPosition {
        DockPosition::Bottom
    }
    fn position_is_valid(&self, position: DockPosition) -> bool {
        position == DockPosition::Bottom
    }
    fn set_position(&mut self, _: DockPosition, _: &mut Window, _: &mut Context<Self>) {}
    fn default_size(&self, _: &Window, _: &App) -> Pixels {
        px(340.)
    }
    fn icon(&self, _: &Window, _: &App) -> Option<IconName> {
        Some(IconName::IslandsVcs)
    }
    fn icon_tooltip(&self, _: &Window, _: &App) -> Option<&'static str> {
        Some("Git Log")
    }
    fn toggle_action(&self) -> Box<dyn Action> {
        Box::new(TogglePanel)
    }
    fn activation_priority(&self) -> u32 {
        10
    }
    fn activation_focus_handle(&self, cx: &App) -> FocusHandle {
        self.graph
            .as_ref()
            .map_or_else(|| self.focus.clone(), |graph| graph.focus_handle(cx))
    }
    fn set_active(&mut self, active: bool, window: &mut Window, cx: &mut Context<Self>) {
        self.active = active;
        if active {
            self.sync_repository(window, cx);
        }
    }
}

impl Render for GitLogPanel {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let name = self
            .graph
            .as_ref()
            .and_then(|graph| graph.read(cx).get_repository(cx))
            .and_then(|repo| {
                repo.read(cx)
                    .work_directory_abs_path
                    .file_name()
                    .map(|name| name.to_string_lossy().into_owned())
            });
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .key_context("GitLogPanel")
            .child(
                h_flex()
                    .flex_none()
                    .h(ui::islands::toolbar::footer_min_height())
                    .px_2()
                    .gap_2()
                    .child(Label::new("Git").weight(gpui::FontWeight::SEMIBOLD))
                    .child(
                        h_flex()
                            .h_full()
                            .px_2()
                            .border_b_2()
                            .border_color(cx.theme().colors().text_accent)
                            .child(Label::new("Log")),
                    )
                    .child(div().min_w_0().flex_1().when_some(name, |row, name| {
                        row.child(Label::new(name).color(Color::Muted).truncate())
                    }))
                    .when(self.graph.is_some(), |row| {
                        row.child(
                            IconButton::new("open-git-log-in-editor", IconName::Plus)
                                .tooltip(|_, cx| {
                                    Tooltip::for_action("Open Git Log in Editor", &Open, cx)
                                })
                                .on_click(|_, window, cx| {
                                    window.dispatch_action(Box::new(Open), cx)
                                }),
                        )
                    })
                    .child(
                        IconButton::new("hide-git-log", IconName::Dash)
                            .tooltip(|_, cx| Tooltip::for_action("Hide Git Log", &TogglePanel, cx))
                            .on_click(cx.listener(|_, _, _, cx| cx.emit(PanelEvent::Close))),
                    ),
            )
            .child(
                div()
                    .min_h_0()
                    .flex_1()
                    .overflow_hidden()
                    .when_some(self.graph.clone(), |area, graph| area.child(graph))
                    .when(self.graph.is_none(), |area| {
                        area.child(
                            h_flex().size_full().justify_center().child(
                                Label::new("Open a Git repository to see its history.")
                                    .color(Color::Muted),
                            ),
                        )
                    }),
            )
    }
}
