use crate::{
    NewFile, Open, OpenMode, PathList, RecentWorkspace, SerializedWorkspaceLocation, Workspace,
    WorkspaceSettings,
    item::{Item, ItemEvent},
    notifications::NotifyTaskExt,
    open_recent_local_checkout,
    persistence::WorkspaceDb,
};
use anyhow::Context as _;
use git::Clone as GitClone;
use gpui::{
    Action, App, Context, ElementId, Entity, EventEmitter, FocusHandle, Focusable,
    InteractiveElement, ParentElement, Render, Role, ScrollHandle, Styled, Task, WeakEntity,
    Window, actions,
};
use menu::{SelectNext, SelectPrevious};
use project::DirectoryLister;

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use settings::{DefaultOpenBehavior, Settings};
use std::cell::Cell;
use ui::{ButtonLike, Divider, KeyBinding, islands::tokens, prelude::*};
use util::ResultExt;
use zed_actions::{
    Extensions, OpenKeymap, OpenOnboarding, OpenRecent, OpenSettings, command_palette,
};

#[derive(PartialEq, Clone, Debug, Deserialize, Serialize, JsonSchema, Action)]
#[action(namespace = welcome)]
#[serde(transparent)]
pub struct OpenRecentProject {
    pub index: usize,
}

actions!(
    zed,
    [
        /// Show the Jzedi welcome screen
        ShowWelcome
    ]
);

actions!(
    welcome,
    [
        /// Creates a local project folder and opens it in Jzedi.
        NewProject
    ]
);

#[derive(IntoElement)]
struct SectionHeader {
    title: SharedString,
}

impl SectionHeader {
    fn new(title: impl Into<SharedString>) -> Self {
        Self {
            title: title.into(),
        }
    }
}

impl RenderOnce for SectionHeader {
    fn render(self, _window: &mut Window, _cx: &mut App) -> impl IntoElement {
        h_flex()
            .id(self.title.clone())
            .role(Role::Heading)
            .aria_level(2)
            .aria_label(self.title.clone())
            .px_1()
            .mb_1()
            .child(
                Label::new(self.title)
                    .size(LabelSize::Small)
                    .weight(gpui::FontWeight::SEMIBOLD),
            )
    }
}

#[derive(IntoElement)]
struct SectionButton {
    id: ElementId,
    label: SharedString,
    icon: IconName,
    action: Box<dyn Action>,
    tab_index: usize,
    focus_handle: FocusHandle,
    scroll: Option<ScrollHandle>,
}

impl SectionButton {
    fn new(
        label: impl Into<SharedString>,
        icon: IconName,
        action: &dyn Action,
        tab_index: usize,
        focus_handle: FocusHandle,
    ) -> Self {
        Self {
            id: action.name().into(),
            label: label.into(),
            icon,
            action: action.boxed_clone(),
            tab_index,
            focus_handle,
            scroll: None,
        }
    }

    fn in_scroll_view(mut self, scroll: &ScrollHandle) -> Self {
        self.scroll = Some(scroll.clone());
        self
    }
}

fn reveal_welcome_button(
    button: impl ButtonCommon + IntoElement,
    tab_index: usize,
    scroll: &ScrollHandle,
    window: &mut Window,
    cx: &mut App,
) -> Div {
    let row_id = button.id().clone();
    let state = window.with_element_namespace("welcome-reveal", |window| {
        window.use_keyed_state(button.id().clone(), cx, |_, cx| {
            (
                cx.focus_handle(),
                Cell::new(false),
                Cell::new(None::<(gpui::Size<Pixels>, Pixels, Pixels)>),
            )
        })
    });
    let (focus, was_focused, _) = state.read(cx);
    // GPUI takes tab metadata from an explicitly tracked handle, not the
    // button's interactivity. The number of recent projects can change.
    let focus = focus.clone().tab_index(tab_index as isize).tab_stop(true);
    let is_focused = focus.is_focused(window);
    let keyboard = window.last_input_was_keyboard();
    let entered = !was_focused.replace(is_focused) && is_focused;
    let rem_size = window.rem_size();

    div()
        .debug_selector(|| format!("welcome-button-{row_id}"))
        .w_full()
        .flex_none()
        .child(button.track_focus(&focus))
        .when(is_focused, |row| {
            let scroll = scroll.clone();
            let focus = focus.clone();
            row.on_children_prepainted(move |children, window, cx| {
                let Some(bounds) = children.first() else {
                    return;
                };
                let viewport = scroll.bounds();
                // Keep layout moves distinct from scrolling the same layout.
                let content_top =
                    bounds.top() - viewport.top() - window.pixel_snap_point(scroll.offset()).y;
                let layout = (viewport.size, rem_size, content_top);
                let (_, _, previous_layout) = state.read(cx);
                let layout_changed = previous_layout
                    .replace(Some(layout))
                    .is_some_and(|previous| previous != layout);
                if !keyboard || (!entered && !layout_changed) {
                    return;
                }
                let delta =
                    if bounds.top() < viewport.top() || bounds.size.height > viewport.size.height {
                        viewport.top() - bounds.top()
                    } else {
                        (viewport.bottom() - bounds.bottom()).min(px(0.))
                    };
                if delta != px(0.) {
                    let scroll = scroll.clone();
                    let focus = focus.clone();
                    window.defer(cx, move |window, _| {
                        if focus.is_focused(window) {
                            let mut offset = scroll.offset();
                            offset.y += delta;
                            scroll.set_offset(offset);
                            window.refresh();
                        }
                    });
                }
            })
        })
}

impl RenderOnce for SectionButton {
    fn render(self, window: &mut Window, cx: &mut App) -> impl IntoElement {
        let action_ref: &dyn Action = &*self.action;

        let button = ButtonLike::new(self.id)
            .aria_label(self.label.clone())
            .tab_index(self.tab_index as isize)
            .full_width()
            .size(ButtonSize::Medium)
            .child(
                h_flex()
                    .debug_selector(|| "welcome-action-row".into())
                    .w_full()
                    .min_w_0()
                    .gap(tokens::scaled(tokens::SPACING_MD))
                    .justify_between()
                    .child(
                        h_flex()
                            .min_w_0()
                            .gap(tokens::scaled(tokens::SPACING_MD))
                            .child(
                                div().flex_none().child(
                                    Icon::new(self.icon)
                                        .color(Color::Muted)
                                        .size(IconSize::Small),
                                ),
                            )
                            .child(
                                div()
                                    .min_w_0()
                                    .overflow_hidden()
                                    .child(Label::new(self.label).single_line().truncate()),
                            ),
                    )
                    .child(
                        div().flex_none().child(
                            KeyBinding::for_action_in(action_ref, &self.focus_handle, cx)
                                .size(rems_from_px(12_f32)),
                        ),
                    ),
            )
            .on_click(move |_, window, cx| {
                self.focus_handle.dispatch_action(&*self.action, window, cx)
            });
        if let Some(scroll) = self.scroll {
            reveal_welcome_button(button, self.tab_index, &scroll, window, cx).into_any_element()
        } else {
            button.into_any_element()
        }
    }
}

enum SectionVisibility {
    Always,
}

impl SectionVisibility {
    fn is_visible(&self) -> bool {
        match self {
            SectionVisibility::Always => true,
        }
    }
}

struct SectionEntry {
    icon: IconName,
    title: &'static str,
    action: &'static dyn Action,
    visibility_guard: SectionVisibility,
}

impl SectionEntry {
    fn render(
        &self,
        button_index: usize,
        focus: &FocusHandle,
        scroll: &ScrollHandle,
    ) -> Option<impl IntoElement> {
        self.visibility_guard.is_visible().then(|| {
            SectionButton::new(
                self.title,
                self.icon,
                self.action,
                button_index,
                focus.clone(),
            )
            .in_scroll_view(scroll)
        })
    }
}

const CONTENT: (Section<5>, Section<3>) = (
    Section {
        title: "Get Started",
        entries: [
            SectionEntry {
                icon: IconName::Plus,
                title: "New Project Folder",
                action: &NewProject,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::FolderOpen,
                title: "Open Project",
                action: &Open::DEFAULT,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::CloudDownload,
                title: "Clone Repository",
                action: &GitClone,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::Plus,
                title: "New File",
                action: &NewFile,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::ListCollapse,
                title: "Open Command Palette",
                action: &command_palette::Toggle,
                visibility_guard: SectionVisibility::Always,
            },
        ],
    },
    Section {
        title: "Configure",
        entries: [
            SectionEntry {
                icon: IconName::Settings,
                title: "Open Settings",
                action: &OpenSettings,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::Keyboard,
                title: "Customize Keymaps",
                action: &OpenKeymap,
                visibility_guard: SectionVisibility::Always,
            },
            SectionEntry {
                icon: IconName::Blocks,
                title: "Explore Extensions",
                action: &Extensions {
                    category_filter: None,
                    id: None,
                },
                visibility_guard: SectionVisibility::Always,
            },
        ],
    },
);

struct Section<const COLS: usize> {
    title: &'static str,
    entries: [SectionEntry; COLS],
}

impl<const COLS: usize> Section<COLS> {
    fn render(
        self,
        index_offset: usize,
        focus: &FocusHandle,
        scroll: &ScrollHandle,
    ) -> impl IntoElement {
        v_flex()
            .min_w_full()
            .child(SectionHeader::new(self.title))
            .children(
                self.entries
                    .iter()
                    .enumerate()
                    .filter_map(|(index, entry)| entry.render(index_offset + index, focus, scroll)),
            )
    }
}

pub struct WelcomePage {
    workspace: WeakEntity<Workspace>,
    focus_handle: FocusHandle,
    fallback_to_recent_projects: bool,
    recent_workspaces: Option<Vec<RecentWorkspace>>,
    scroll: ScrollHandle,
}

impl WelcomePage {
    pub fn new(
        workspace: WeakEntity<Workspace>,
        fallback_to_recent_projects: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let focus_handle = cx.focus_handle();
        cx.on_focus(&focus_handle, window, |_, _, cx| cx.notify())
            .detach();

        if fallback_to_recent_projects {
            let owner = workspace.clone();
            let db = WorkspaceDb::global(cx);
            cx.spawn_in(window, async move |this: WeakEntity<Self>, cx| {
                // A pane can construct this page while its workspace is mutably borrowed.
                let Ok(fs) = owner.read_with(cx, |workspace, _| workspace.app_state().fs.clone())
                else {
                    return;
                };
                let workspaces = db
                    .recent_checkout_workspaces(fs.as_ref())
                    .await
                    .log_err()
                    .unwrap_or_default();

                this.update(cx, |this, cx| {
                    this.recent_workspaces = Some(workspaces);
                    cx.notify();
                })
                .ok();
            })
            .detach();
        }

        WelcomePage {
            workspace,
            focus_handle,
            fallback_to_recent_projects,
            recent_workspaces: None,
            scroll: ScrollHandle::new(),
        }
    }

    fn select_next(&mut self, _: &SelectNext, window: &mut Window, cx: &mut Context<Self>) {
        window.focus_next(cx);
        cx.notify();
    }

    fn select_previous(&mut self, _: &SelectPrevious, window: &mut Window, cx: &mut Context<Self>) {
        window.focus_prev(cx);
        cx.notify();
    }

    fn open_recent_project(
        &mut self,
        action: &OpenRecentProject,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(recent_workspaces) = &self.recent_workspaces {
            if let Some(workspace) = recent_workspaces.get(action.index) {
                let is_local = matches!(workspace.location, SerializedWorkspaceLocation::Local);

                if is_local {
                    let Some(source) = self.workspace.upgrade() else {
                        return;
                    };
                    let open_new_window = project_open_mode(cx) == OpenMode::NewWindow;
                    open_recent_local_checkout(
                        &source,
                        &workspace.paths,
                        open_new_window,
                        window,
                        cx,
                    )
                    .detach_and_notify_err(self.workspace.clone(), window, cx);
                } else {
                    window.dispatch_action(OpenRecent::default().boxed_clone(), cx);
                }
            }
        }
    }

    fn new_project(&mut self, _: &NewProject, window: &mut Window, cx: &mut Context<Self>) {
        let Some((fs, paths)) = self
            .workspace
            .update(cx, |workspace, cx| {
                let fs = workspace.app_state().fs.clone();
                let lister = DirectoryLister::Local(workspace.project().clone(), fs.clone());
                let paths = workspace.prompt_for_new_path(
                    lister,
                    Some("Untitled Project".to_string()),
                    window,
                    cx,
                );
                (fs, paths)
            })
            .log_err()
        else {
            return;
        };

        let workspace = self.workspace.clone();
        cx.spawn_in(window, async move |_, cx| {
            let Some(paths) = paths.await? else {
                return Ok(());
            };
            let Some(path) = paths.into_iter().next() else {
                return Ok(());
            };

            fs.create_dir(&path)
                .await
                .with_context(|| format!("Couldn't create project folder '{}'", path.display()))?;
            workspace
                .update_in(cx, |workspace, window, cx| {
                    let open_mode = project_open_mode(cx);
                    workspace.open_workspace_for_paths(open_mode, vec![path], window, cx)
                })?
                .await?;
            anyhow::Ok(())
        })
        .detach_and_notify_err(self.workspace.clone(), window, cx);
    }

    fn render_recent_project_section(
        &self,
        recent_projects: Vec<impl IntoElement>,
        first_tab_index: usize,
    ) -> impl IntoElement {
        let empty = recent_projects.is_empty();
        let browse_index = first_tab_index + recent_projects.len();
        v_flex()
            .w_full()
            .child(SectionHeader::new("Recent Projects"))
            .children(recent_projects)
            .when(empty && self.recent_workspaces.is_some(), |section| {
                section.child(
                    div().p_1().child(
                        Label::new("No recent projects")
                            .color(Color::Muted)
                            .size(LabelSize::Small),
                    ),
                )
            })
            .child(
                SectionButton::new(
                    "Browse Recent Projects",
                    IconName::Clock,
                    &OpenRecent::default(),
                    browse_index,
                    self.focus_handle.clone(),
                )
                .in_scroll_view(&self.scroll),
            )
    }

    fn render_recent_project(
        &self,
        project_index: usize,
        tab_index: usize,
        recent: &RecentWorkspace,
    ) -> impl IntoElement {
        let name = project_name(&recent.identity_paths);
        let icon = match &recent.location {
            SerializedWorkspaceLocation::Local => IconName::Folder,
            SerializedWorkspaceLocation::Remote(_) => IconName::Server,
        };

        let mut button = SectionButton::new(
            name,
            icon,
            &OpenRecentProject {
                index: project_index,
            },
            tab_index,
            self.focus_handle.clone(),
        );
        // A recent checkout keeps its focus handle when its tab position changes.
        button.id = ("recent-project", i64::from(recent.workspace_id) as u64).into();
        button.in_scroll_view(&self.scroll)
    }
}

fn welcome_columns(primary: impl IntoElement, secondary: impl IntoElement) -> Div {
    let column_width = tokens::scaled(300.);
    h_flex()
        .w_full()
        .items_start()
        .flex_wrap()
        .gap(tokens::scaled(16.))
        .child(
            v_flex()
                .flex_1()
                .flex_basis(column_width)
                .min_w_0()
                .child(primary),
        )
        .child(
            v_flex()
                .flex_1()
                .flex_basis(column_width)
                .min_w_0()
                .child(secondary),
        )
}

fn welcome_configure_column(configure: impl IntoElement) -> Div {
    welcome_columns(
        div()
            .w_full()
            .debug_selector(|| "welcome-configure-column".into())
            .child(configure),
        div(),
    )
    .gap_y(px(0.))
}

impl Render for WelcomePage {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let (first_section, second_section) = CONTENT;
        let first_section_entries = first_section.entries.len();
        let recent_projects = self
            .recent_workspaces
            .as_ref()
            .into_iter()
            .flatten()
            .take(5)
            .enumerate()
            .map(|(index, workspace)| {
                self.render_recent_project(index, first_section_entries + index, workspace)
            })
            .collect::<Vec<_>>();

        let configure_offset = first_section_entries
            + recent_projects.len()
            + usize::from(self.fallback_to_recent_projects);
        let exit_index = configure_offset + second_section.entries.len();
        let configure = second_section
            .render(configure_offset, &self.focus_handle, &self.scroll)
            .into_any_element();
        let (secondary, configure_below) = if self.fallback_to_recent_projects {
            (
                self.render_recent_project_section(recent_projects, first_section_entries)
                    .into_any_element(),
                Some(configure),
            )
        } else {
            (configure, None)
        };

        h_flex()
            .key_context("Welcome")
            .track_focus(&self.focus_handle(cx))
            .on_action(cx.listener(Self::select_previous))
            .on_action(cx.listener(Self::select_next))
            .on_action(cx.listener(Self::open_recent_project))
            .on_action(cx.listener(Self::new_project))
            .size_full()
            .bg(cx.theme().colors().editor_background)
            .justify_center()
            .child(
                v_flex()
                    .id("welcome-content")
                    .debug_selector(|| "welcome-viewport".into())
                    .px(tokens::scaled(tokens::SPACING_LG))
                    .py_8()
                    .max_w(tokens::scaled(776.))
                    .size_full()
                    .gap_6()
                    .overflow_y_scroll()
                    .track_scroll(&self.scroll)
                    .child(
                        v_flex()
                            .id("welcome-heading")
                            .role(Role::Heading)
                            .aria_level(1)
                            .aria_label("Welcome to Jzedi")
                            .w_full()
                            .child(Headline::new("Welcome to Jzedi")),
                    )
                    .child(welcome_columns(
                        first_section.render(0, &self.focus_handle, &self.scroll),
                        secondary,
                    ))
                    .children(configure_below.map(welcome_configure_column))
                    .when(!self.fallback_to_recent_projects, |this| {
                        this.child(
                            v_flex().gap_4().child(Divider::horizontal()).child(
                                reveal_welcome_button(
                                    Button::new("welcome-exit", "Return to Onboarding")
                                        .tab_index(exit_index as isize)
                                        .full_width()
                                        .label_size(LabelSize::XSmall)
                                        .on_click(|_, window, cx| {
                                            window
                                                .dispatch_action(OpenOnboarding.boxed_clone(), cx);
                                        }),
                                    exit_index,
                                    &self.scroll,
                                    window,
                                    cx,
                                ),
                            ),
                        )
                    }),
            )
    }
}

impl EventEmitter<ItemEvent> for WelcomePage {}

impl Focusable for WelcomePage {
    fn focus_handle(&self, _: &App) -> gpui::FocusHandle {
        self.focus_handle.clone()
    }
}

impl Item for WelcomePage {
    type Event = ItemEvent;

    fn tab_content_text(&self, _detail: usize, _cx: &App) -> SharedString {
        "Welcome".into()
    }

    fn telemetry_event_text(&self) -> Option<&'static str> {
        Some("New Welcome Page Opened")
    }

    fn show_toolbar(&self) -> bool {
        false
    }

    fn to_item_events(event: &Self::Event, f: &mut dyn FnMut(crate::item::ItemEvent)) {
        f(*event)
    }
}

impl crate::SerializableItem for WelcomePage {
    fn serialized_item_kind() -> &'static str {
        "WelcomePage"
    }

    fn cleanup(
        workspace_id: crate::WorkspaceId,
        alive_items: Vec<crate::ItemId>,
        _window: &mut Window,
        cx: &mut App,
    ) -> Task<gpui::Result<()>> {
        crate::delete_unloaded_items(
            alive_items,
            workspace_id,
            "welcome_pages",
            &persistence::WelcomePagesDb::global(cx),
            cx,
        )
    }

    fn deserialize(
        _project: Entity<project::Project>,
        workspace: gpui::WeakEntity<Workspace>,
        workspace_id: crate::WorkspaceId,
        item_id: crate::ItemId,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<gpui::Result<Entity<Self>>> {
        if persistence::WelcomePagesDb::global(cx)
            .get_welcome_page(item_id, workspace_id)
            .ok()
            .is_some_and(|is_open| is_open)
        {
            Task::ready(Ok(
                cx.new(|cx| WelcomePage::new(workspace, false, window, cx))
            ))
        } else {
            Task::ready(Err(anyhow::anyhow!("No welcome page to deserialize")))
        }
    }

    fn serialize(
        &mut self,
        workspace: &mut Workspace,
        item_id: crate::ItemId,
        _closing: bool,
        cx: &mut Context<Self>,
    ) -> Option<Task<gpui::Result<()>>> {
        let workspace_id = workspace.database_id()?;
        let db = persistence::WelcomePagesDb::global(cx);
        Some(cx.background_spawn(
            async move { db.save_welcome_page(item_id, workspace_id, true).await },
        ))
    }

    fn should_serialize(&self, event: &Self::Event) -> bool {
        event == &ItemEvent::UpdateTab
    }
}

#[cfg(test)]
mod layout_tests {
    use super::*;
    use gpui::TestAppContext;

    struct WelcomeColumnsFixture {
        width: Pixels,
        rem_size: Pixels,
    }

    impl Render for WelcomeColumnsFixture {
        fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem_size).child(
                v_flex()
                    .w(self.width)
                    .child(welcome_columns(
                        div()
                            .w_full()
                            .h(px(50.))
                            .debug_selector(|| "welcome-primary-column".into()),
                        div()
                            .w_full()
                            .h(px(50.))
                            .debug_selector(|| "welcome-secondary-column".into()),
                    ))
                    .child(welcome_configure_column(div().h(px(30.))))
                    .child(
                        div()
                            .h(px(10.))
                            .debug_selector(|| "welcome-after-configure".into()),
                    ),
            )
        }
    }

    #[gpui::test]
    fn test_welcome_columns_wrap_at_the_available_width(cx: &mut TestAppContext) {
        let (fixture, cx) = cx.add_window_view(|_, _| WelcomeColumnsFixture {
            width: px(760.),
            rem_size: px(13.),
        });
        cx.simulate_resize(gpui::size(px(1120.), px(700.)));

        for (width, rem_size, stacked) in [
            (760., 13., false),
            (390., 13., true),
            (760., 19.5, true),
            (1050., 19.5, false),
        ] {
            fixture.update(cx, |fixture, cx| {
                fixture.width = px(width);
                fixture.rem_size = px(rem_size);
                cx.notify();
            });
            cx.run_until_parked();
            let primary = cx
                .debug_bounds("welcome-primary-column")
                .expect("primary column");
            let secondary = cx
                .debug_bounds("welcome-secondary-column")
                .expect("secondary column");
            let configure = cx
                .debug_bounds("welcome-configure-column")
                .expect("configure column");
            let after_configure = cx
                .debug_bounds("welcome-after-configure")
                .expect("end of configure row");
            if stacked {
                assert!(secondary.top() >= primary.bottom());
            } else {
                assert_eq!(secondary.top(), primary.top());
                assert!(secondary.left() >= primary.right());
            }
            assert_eq!(configure.left(), primary.left());
            assert_eq!(configure.right(), primary.right());
            assert!(configure.top() >= secondary.bottom());
            assert_eq!(after_configure.top(), configure.bottom());
        }
    }

    #[gpui::test]
    async fn test_welcome_keyboard_reopens_the_linked_checkout_and_rejects_a_pruned_path(
        cx: &mut TestAppContext,
    ) {
        use crate::{AppState, MultiWorkspace, WorkspaceId};
        use fs::Fs as _;
        use serde_json::json;
        use std::{path::Path, sync::Arc};
        use util::path;

        crate::tests::init_test(cx);
        let app_state = cx.update(|cx| {
            cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                store
                    .set_user_settings(r#"{"default_open_behavior":"existing_window"}"#, cx)
                    .unwrap();
            });
            AppState::test(cx)
        });
        let fs = app_state.fs.as_fake();
        let base = Path::new(path!("/projects/repo"));
        let linked = base.join("linked").join("repo");
        let alias = base.join("saved");
        fs.insert_tree(
            base,
            json!({"linked": {"repo": {".git": "gitdir: /registered/worktrees/topic"}}}),
        )
        .await;
        fs.create_symlink(&alias, linked.clone()).await.unwrap();
        fs.remove_dir(
            &linked,
            fs::RemoveOptions {
                recursive: true,
                ..Default::default()
            },
        )
        .await
        .unwrap();
        let origin = cx
            .update(|cx| {
                crate::open_paths(&[base.into()], app_state.clone(), Default::default(), cx)
            })
            .await
            .unwrap();
        let window = origin.window;
        let workspace = origin.workspace;
        let welcome = window
            .update(cx, |_, window, cx| {
                workspace.update(cx, |workspace, cx| {
                    let welcome =
                        cx.new(|cx| WelcomePage::new(workspace.weak_handle(), true, window, cx));
                    workspace.add_item_to_active_pane(
                        Box::new(welcome.clone()),
                        None,
                        true,
                        window,
                        cx,
                    );
                    welcome
                })
            })
            .unwrap();
        cx.run_until_parked();

        let mut visual = gpui::VisualTestContext::from_window(window.into(), cx);
        welcome.update_in(&mut visual, |welcome, window, cx| {
            cx.bind_keys([gpui::KeyBinding::new(
                "ctrl-alt-6",
                OpenRecentProject { index: 0 },
                None,
            )]);
            let paths = PathList::new(&[alias.clone()]);
            welcome.recent_workspaces = Some(vec![RecentWorkspace {
                workspace_id: WorkspaceId(1),
                location: SerializedWorkspaceLocation::Local,
                identity_paths: paths.clone(),
                paths,
                timestamp: chrono::Utc::now(),
            }]);
            window.focus(&welcome.focus_handle, cx);
            cx.notify();
        });
        visual.simulate_keystrokes("ctrl-alt-6");
        visual.run_until_parked();
        let current = |cx: &gpui::VisualTestContext| {
            window
                .read_with(cx, |multi: &MultiWorkspace, _| multi.workspace().clone())
                .unwrap()
        };
        assert_eq!(current(&visual), workspace);
        assert_eq!(visual.read(|cx| cx.windows().len()), 1);

        fs.insert_tree(
            &linked,
            json!({".git": "gitdir: /registered/worktrees/topic"}),
        )
        .await;
        welcome.update_in(&mut visual, |welcome, window, cx| {
            window.focus(&welcome.focus_handle, cx);
        });
        visual.simulate_keystrokes("ctrl-alt-6");
        visual.run_until_parked();
        let reopened = current(&visual);
        assert_ne!(reopened, workspace);
        assert_eq!(
            reopened.read_with(&visual, |workspace, cx| workspace.root_paths(cx)),
            [Arc::<Path>::from(linked)]
        );
    }

    struct WelcomeReflowFixture {
        page: Entity<WelcomePage>,
        rem: Pixels,
    }

    impl Render for WelcomeReflowFixture {
        fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem).child(self.page.clone())
        }
    }

    #[gpui::test]
    fn test_welcome_keeps_the_same_recent_checkout_focused_through_reflow(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        let recent = |id, path: &str| {
            let paths = PathList::new(&[std::path::PathBuf::from(path)]);
            RecentWorkspace {
                workspace_id: crate::WorkspaceId::from_i64(id),
                location: SerializedWorkspaceLocation::Local,
                identity_paths: paths.clone(),
                paths,
                timestamp: chrono::Utc::now(),
            }
        };
        let first = recent(1, "/projects/main/repo");
        let target = recent(2, "/projects/linked/repo");
        let inserted = recent(3, "/projects/another/repo");
        let (fixture, cx) = cx.add_window_view(|window, cx| {
            cx.bind_keys([
                gpui::KeyBinding::new("tab", SelectNext, Some("Welcome")),
                gpui::KeyBinding::new("shift-tab", SelectPrevious, Some("Welcome")),
            ]);
            WelcomeReflowFixture {
                page: cx.new(|cx| WelcomePage::new(WeakEntity::new_invalid(), true, window, cx)),
                rem: px(13.),
            }
        });
        cx.run_until_parked();
        let page = fixture.read_with(cx, |fixture, _| fixture.page.clone());

        for rem in [13., 19.5] {
            cx.simulate_resize(gpui::size(px(1280.), px(800.)));
            fixture.update(cx, |fixture, cx| {
                fixture.rem = px(rem);
                cx.notify();
            });
            page.update_in(cx, |page, window, cx| {
                page.recent_workspaces = Some(vec![first.clone(), target.clone()]);
                page.scroll.set_offset(gpui::point(px(0.), px(0.)));
                window.focus(&page.focus_handle, cx);
                cx.notify();
            });
            cx.run_until_parked();
            for _ in 0..=CONTENT.0.entries.len() {
                cx.simulate_keystrokes("tab");
                cx.run_until_parked();
            }
            let first_focus = cx.update(|window, cx| window.focused(cx).expect("first recent"));
            cx.simulate_keystrokes("tab");
            cx.run_until_parked();
            let target_focus = cx.update(|window, cx| window.focused(cx).expect("second recent"));
            assert_ne!(target_focus, first_focus);
            let wide = cx
                .debug_bounds("welcome-button-recent-project-2")
                .expect("linked checkout in the right column");
            let wide_first_action = cx
                .debug_bounds("welcome-button-welcome::NewProject")
                .expect("first action in the left column");
            assert!(wide.left() >= wide_first_action.right());

            cx.simulate_resize(gpui::size(px(560.), px(500.)));
            cx.run_until_parked();
            let narrow = cx
                .debug_bounds("welcome-button-recent-project-2")
                .expect("linked checkout in the stacked column");
            let narrow_first_action = cx
                .debug_bounds("welcome-button-welcome::NewProject")
                .expect("first action in the stacked column");
            let viewport = cx
                .debug_bounds("welcome-viewport")
                .expect("welcome viewport");
            assert_eq!(narrow.left(), narrow_first_action.left());
            assert!(narrow.top() >= narrow_first_action.bottom());
            assert!(narrow.top() >= viewport.top() - px(1.));
            assert!(narrow.bottom() <= viewport.bottom() + px(1.));

            page.update_in(cx, |page, _, cx| {
                page.recent_workspaces =
                    Some(vec![first.clone(), inserted.clone(), target.clone()]);
                cx.notify();
            });
            cx.run_until_parked();
            cx.update(|window, _| assert!(target_focus.is_focused(window)));
            let moved = cx
                .debug_bounds("welcome-button-recent-project-2")
                .expect("target after another project is listed");
            assert!(moved.top() >= viewport.top() - px(1.));
            assert!(moved.bottom() <= viewport.bottom() + px(1.));

            cx.simulate_resize(gpui::size(px(1280.), px(800.)));
            cx.run_until_parked();
            cx.update(|window, _| assert!(target_focus.is_focused(window)));
            cx.simulate_keystrokes("shift-tab");
            cx.run_until_parked();
            cx.update(|window, _| {
                assert!(!target_focus.is_focused(window));
                assert!(
                    !first_focus.is_focused(window),
                    "new checkout precedes the target"
                );
            });
            cx.simulate_keystrokes("tab");
            cx.run_until_parked();
            cx.update(|window, _| assert!(target_focus.is_focused(window)));
        }
    }

    struct WelcomeScrollFixture {
        scroll: ScrollHandle,
        rem_size: Pixels,
        viewport_height: Pixels,
    }

    impl Render for WelcomeScrollFixture {
        fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let first = reveal_welcome_button(
                Button::new("first", "First").tab_index(0isize).full_width(),
                0,
                &self.scroll,
                window,
                cx,
            );
            let last = reveal_welcome_button(
                Button::new("last", "Last").tab_index(1isize).full_width(),
                1,
                &self.scroll,
                window,
                cx,
            );
            ui::utils::WithRemSize::new(self.rem_size).child(
                v_flex()
                    .id("welcome-scroll-fixture")
                    .key_context("WelcomeScrollFixture")
                    .on_action(|_: &SelectNext, window, cx| window.focus_next(cx))
                    .on_action(|_: &SelectPrevious, window, cx| window.focus_prev(cx))
                    .debug_selector(|| "welcome-scroll-viewport".into())
                    .w(px(260.))
                    .h(self.viewport_height)
                    .overflow_y_scroll()
                    .track_scroll(&self.scroll)
                    .child(
                        div()
                            .flex_none()
                            .debug_selector(|| "welcome-scroll-first".into())
                            .child(first),
                    )
                    .child(div().flex_none().h(tokens::scaled(150.)))
                    .child(
                        div()
                            .flex_none()
                            .debug_selector(|| "welcome-scroll-last".into())
                            .child(last),
                    ),
            )
        }
    }

    #[gpui::test]
    fn test_welcome_reveals_keyboard_focus_in_both_scroll_directions(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            cx.bind_keys([
                gpui::KeyBinding::new("tab", SelectNext, Some("WelcomeScrollFixture")),
                gpui::KeyBinding::new("shift-tab", SelectPrevious, Some("WelcomeScrollFixture")),
            ]);
        });
        let (view, cx) = cx.add_window_view(|_, _| WelcomeScrollFixture {
            scroll: ScrollHandle::new(),
            rem_size: px(13.),
            viewport_height: px(135.),
        });
        for rem_size in [13., 19.5] {
            view.update_in(cx, |view, window, cx| {
                view.rem_size = px(rem_size);
                view.viewport_height = px(135.);
                view.scroll.set_offset(gpui::Point::default());
                window.blur(cx);
                cx.notify();
            });
            cx.run_until_parked();

            let viewport = cx.debug_bounds("welcome-scroll-viewport").unwrap();
            assert!(cx.debug_bounds("welcome-scroll-last").unwrap().top() >= viewport.bottom());

            let first_focus = view.update_in(cx, |_, window, cx| {
                window.focus_next(cx);
                window.focused(cx).expect("First action must be a tab stop")
            });
            cx.simulate_keystrokes("tab");
            cx.run_until_parked();
            view.update_in(cx, |_, window, cx| {
                assert!(window.focused(cx).is_some());
                assert!(!first_focus.is_focused(window));
            });
            let last = cx.debug_bounds("welcome-scroll-last").unwrap();
            assert!(last.top() >= viewport.top() - px(1.));
            assert!(last.bottom() <= viewport.bottom() + px(1.));

            let last_focus = view.update_in(cx, |view, window, cx| {
                view.viewport_height = px(95.);
                cx.notify();
                window.focused(cx).expect("Last action remains focused")
            });
            assert!(last.bottom() > viewport.top() + px(95.));
            cx.run_until_parked();
            let viewport = cx.debug_bounds("welcome-scroll-viewport").unwrap();
            let last = cx.debug_bounds("welcome-scroll-last").unwrap();
            assert!(last.top() >= viewport.top() - px(1.));
            assert!(last.bottom() <= viewport.bottom() + px(1.));
            view.update_in(cx, |_, window, _| assert!(last_focus.is_focused(window)));

            cx.simulate_keystrokes("shift-tab");
            cx.run_until_parked();
            view.update_in(cx, |_, window, _| assert!(first_focus.is_focused(window)));
            let first = cx.debug_bounds("welcome-scroll-first").unwrap();
            assert!(first.top() >= viewport.top() - px(1.));
            assert!(first.bottom() <= viewport.bottom() + px(1.));
        }
    }

    struct WelcomeActionFixture {
        focus_handle: FocusHandle,
        rem_size: Pixels,
        activated: bool,
    }

    impl Render for WelcomeActionFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            ui::utils::WithRemSize::new(self.rem_size).child(
                v_flex()
                    .w(px(180.))
                    .track_focus(&self.focus_handle)
                    .on_action(cx.listener(|fixture, _: &ShowWelcome, _, _| {
                        fixture.activated = true;
                    }))
                    .child(SectionButton::new(
                        "A very long name for a recent project",
                        IconName::Folder,
                        &ShowWelcome,
                        0,
                        self.focus_handle.clone(),
                    )),
            )
        }
    }

    #[gpui::test]
    fn test_welcome_action_keeps_shortcut_visible_and_activates_from_keyboard(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            cx.bind_keys([gpui::KeyBinding::new("ctrl-alt-5", ShowWelcome, None)]);
        });
        let (view, cx) = cx.add_window_view(|_, cx| WelcomeActionFixture {
            focus_handle: cx.focus_handle(),
            rem_size: px(13.),
            activated: false,
        });
        for rem_size in [13., 19.5] {
            view.update_in(cx, |view, window, cx| {
                view.rem_size = px(rem_size);
                view.activated = false;
                window.focus(&view.focus_handle, cx);
                window.focus_next(cx);
                cx.notify();
            });
            cx.run_until_parked();

            let row = cx
                .debug_bounds("welcome-action-row")
                .expect("welcome row bounds");
            let shortcut = cx.debug_bounds("KEY_BINDING-5").expect("shortcut bounds");
            assert!(shortcut.left() >= row.left());
            assert!(shortcut.right() <= row.right() + px(1.));

            cx.simulate_keystrokes("enter");
            cx.simulate_event(gpui::KeyUpEvent {
                keystroke: gpui::Keystroke::parse("enter").unwrap(),
            });
            assert!(view.read_with(cx, |view, _| view.activated));
        }
    }
}

mod persistence {
    use crate::WorkspaceDb;
    use db::{
        query,
        sqlez::{domain::Domain, thread_safe_connection::ThreadSafeConnection},
        sqlez_macros::sql,
    };

    pub struct WelcomePagesDb(ThreadSafeConnection);

    impl Domain for WelcomePagesDb {
        const NAME: &str = stringify!(WelcomePagesDb);

        const MIGRATIONS: &[&str] = (&[sql!(
                    CREATE TABLE welcome_pages (
                        workspace_id INTEGER,
                        item_id INTEGER UNIQUE,
                        is_open INTEGER DEFAULT FALSE,

                        PRIMARY KEY(workspace_id, item_id),
                        FOREIGN KEY(workspace_id) REFERENCES workspaces(workspace_id)
                        ON DELETE CASCADE
                    ) STRICT;
        )]);
    }

    db::static_connection!(WelcomePagesDb, [WorkspaceDb]);

    impl WelcomePagesDb {
        query! {
            pub async fn save_welcome_page(
                item_id: crate::ItemId,
                workspace_id: crate::WorkspaceId,
                is_open: bool
            ) -> Result<()> {
                INSERT OR REPLACE INTO welcome_pages(item_id, workspace_id, is_open)
                VALUES (?, ?, ?)
            }
        }

        query! {
            pub fn get_welcome_page(
                item_id: crate::ItemId,
                workspace_id: crate::WorkspaceId
            ) -> Result<bool> {
                SELECT is_open
                FROM welcome_pages
                WHERE item_id = ? AND workspace_id = ?
            }
        }
    }
}

fn project_open_mode(cx: &App) -> OpenMode {
    match WorkspaceSettings::get_global(cx).default_open_behavior {
        DefaultOpenBehavior::ExistingWindow => OpenMode::Activate,
        DefaultOpenBehavior::NewWindow => OpenMode::NewWindow,
    }
}

fn project_name(paths: &PathList) -> String {
    let joined = paths
        .paths()
        .iter()
        .filter_map(|p| p.file_name().map(|n| n.to_string_lossy().to_string()))
        .collect::<Vec<_>>()
        .join(", ");
    if joined.is_empty() {
        "Untitled".to_string()
    } else {
        joined
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_project_name_empty() {
        let paths = PathList::new::<&str>(&[]);
        assert_eq!(project_name(&paths), "Untitled");
    }

    #[test]
    fn test_project_name_single() {
        let paths = PathList::new(&["/home/user/my-project"]);
        assert_eq!(project_name(&paths), "my-project");
    }

    #[test]
    fn test_project_name_multiple() {
        // PathList sorts lexicographically, so filenames appear in alpha order
        let paths = PathList::new(&["/home/user/zed", "/home/user/api"]);
        assert_eq!(project_name(&paths), "api, zed");
    }

    #[test]
    fn test_project_name_root_path_filtered() {
        // A bare root "/" has no file_name(), falls back to "Untitled"
        let paths = PathList::new(&["/"]);
        assert_eq!(project_name(&paths), "Untitled");
    }
}
