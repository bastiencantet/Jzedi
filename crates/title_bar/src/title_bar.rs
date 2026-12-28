mod application_menu;
pub mod collab;
mod onboarding_banner;
mod plan_chip;
mod title_bar_settings;
mod update_version;

use crate::application_menu::{ApplicationMenu, show_menus};
use crate::plan_chip::PlanChip;
use agent_settings::{AgentSettings, WindowLayout};
use arrayvec::ArrayVec;
use git_ui_core::worktree_picker::WorktreePicker;
use platform_title_bar::ProjectTitleBarTint;
pub use platform_title_bar::{
    self, DraggedWindowTab, MergeAllWindows, MoveTabToNewWindow, PlatformTitleBar,
    ShowNextWindowTab, ShowPreviousWindowTab,
};
use project::{linked_worktree_short_name, repo_identity_path, repo_identity_path_if_local};

#[cfg(not(target_os = "macos"))]
use crate::application_menu::{
    ActivateDirection, ActivateMenuLeft, ActivateMenuRight, OpenApplicationMenu,
};

use auto_update::AutoUpdateStatus;
use call::ActiveCall;
use client::{Client, UserStore, zed_urls};
use command_palette_hooks::CommandPaletteFilter;

use gpui::{
    Action, Anchor, Animation, AnimationExt, AnyElement, AnyView, App, ClickEvent, Context,
    Element, Entity, EntityId, FocusHandle, Focusable, InteractiveElement, IntoElement,
    KeyboardButton, MouseButton, ParentElement, Render, StatefulInteractiveElement, Styled,
    Subscription, TaskExt, WeakEntity, Window, actions, div, pulsating_between,
};
use onboarding_banner::OnboardingBanner;
use project::{
    Project, git_store::GitStoreEvent, project_settings::ProjectSettings,
    trusted_worktrees::TrustedWorktrees,
};
use remote::RemoteConnectionOptions;
use settings::{Settings as _, SettingsStore};

use std::any::TypeId;
use std::cell::RefCell;
use std::path::Path;
use std::rc::Rc;
use std::sync::Arc;
use std::time::Duration;
use theme::ActiveTheme;
use title_bar_settings::TitleBarSettings;
use ui::{
    Avatar, ButtonLike, ContextMenu, ContextMenuEntry, IconWithIndicator, Indicator, PopoverMenu,
    PopoverMenuHandle, TintColor, Tooltip,
    islands::{dropdown, tokens, toolbar},
    prelude::*,
    utils::platform_title_bar_height,
};
use update_version::UpdateVersion;
use util::{ResultExt, paths::PathStyle};
use workspace::{
    AccessibleMode, MultiWorkspace, ToggleWorktreeSecurity, Workspace,
    notifications::{NotifyResultExt, NotifyTaskExt as _},
};

use zed_actions::{OpenProjectDebugTasks, OpenProjectTasks, OpenRemote, Rerun, Spawn};

pub use onboarding_banner::restore_banner;

const SELECTOR_MAX_LABEL_WIDTH: Rems = tokens::scaled(200.);
const TITLE_BAR_ACTION_RESERVE: Rems = tokens::scaled(330.);
const MIN_SELECTOR_LABEL_WIDTH: Rems = tokens::scaled(28.);
const MAX_SHORT_SHA_LENGTH: usize = 8;
const SEARCH_EVERYWHERE_ACTION: &str = "search_everywhere::Toggle";
const SEARCH_EVERYWHERE_LABEL: &str = "Search Everywhere";

const PROJECT_SELECTOR_ICON_GAP: gpui::Rems = tokens::scaled(6.);
const PROJECT_SELECTOR_DISCLOSURE_GAP: Pixels = px(2.);

fn selector_label_width(viewport: Pixels, rem_size: Pixels) -> Pixels {
    let reserve = TITLE_BAR_ACTION_RESERVE.to_pixels(rem_size);
    let maximum = SELECTOR_MAX_LABEL_WIDTH.to_pixels(rem_size);
    ((viewport - reserve).max(px(0.)) / 4.).min(maximum)
}

fn is_double_shift(keystrokes: &[gpui::KeybindingKeystroke]) -> bool {
    keystrokes.len() == 2
        && keystrokes.iter().all(|keystroke| {
            keystroke.key() == "shift" && *keystroke.modifiers() == gpui::Modifiers::none()
        })
}

fn repository_root_priority(
    style: PathStyle,
    repository: &Path,
    root: &Path,
) -> Option<(bool, usize)> {
    // When multiple opened directories belong to a checkout, prefer the
    // checkout root, then its nearest opened subdirectory.
    style
        .strip_prefix(root, repository)
        .map(|path| (false, path.components().count()))
        .or_else(|| {
            style
                .strip_prefix(repository, root)
                .map(|path| (true, path.components().count()))
        })
}

fn linked_worktree_name_anchor<'a>(
    main_worktree_path: Option<&'a Path>,
    repository_identity_path: Option<&'a Path>,
    is_linked_worktree: bool,
) -> Option<&'a Path> {
    main_worktree_path.or_else(|| {
        is_linked_worktree
            .then_some(repository_identity_path)
            .flatten()
    })
}

actions!(
    collab,
    [
        /// Toggles the user menu dropdown.
        ToggleUserMenu,
        /// Toggles the project menu dropdown.
        ToggleProjectMenu,
        /// Switches to a different git branch.
        SwitchBranch,
        /// A debug action to simulate an update being available to test the update banner UI.
        SimulateUpdateAvailable
    ]
);

actions!(
    workspace,
    [
        /// Switches to the classic, editor-focused panel layout.
        UseClassicLayout,
        /// Switches to the agentic panel layout.
        UseAgenticLayout,
    ]
);

pub fn init(cx: &mut App) {
    platform_title_bar::PlatformTitleBar::init(cx);

    update_layout_action_filter(cx);

    cx.observe_global::<SettingsStore>(update_layout_action_filter)
        .detach();

    cx.observe_new(|workspace: &mut Workspace, window, cx| {
        let Some(window) = window else {
            return;
        };
        let multi_workspace = workspace.multi_workspace().cloned();
        let item = cx.new(|cx| TitleBar::new("title-bar", workspace, multi_workspace, window, cx));
        workspace.set_titlebar_item(item.into(), window, cx);

        workspace.register_action(|_workspace, _: &UseClassicLayout, _window, cx| {
            set_window_layout(WindowLayout::Editor(None), cx);
        });

        workspace.register_action(|_workspace, _: &UseAgenticLayout, _window, cx| {
            set_window_layout(WindowLayout::Agent(None), cx);
        });

        workspace.register_action(|workspace, _: &SimulateUpdateAvailable, _window, cx| {
            if let Some(titlebar) = workspace
                .titlebar_item()
                .and_then(|item| item.downcast::<TitleBar>().ok())
            {
                titlebar.update(cx, |titlebar, cx| {
                    titlebar.toggle_update_simulation(cx);
                });
            }
        });

        #[cfg(not(target_os = "macos"))]
        workspace.register_action(|workspace, action: &OpenApplicationMenu, window, cx| {
            if let Some(titlebar) = workspace
                .titlebar_item()
                .and_then(|item| item.downcast::<TitleBar>().ok())
            {
                titlebar.update(cx, |titlebar, cx| {
                    if let Some(ref menu) = titlebar.application_menu {
                        menu.update(cx, |menu, cx| menu.open_menu(action, window, cx));
                    }
                });
            }
        });

        #[cfg(not(target_os = "macos"))]
        workspace.register_action(|workspace, _: &ActivateMenuRight, window, cx| {
            if let Some(titlebar) = workspace
                .titlebar_item()
                .and_then(|item| item.downcast::<TitleBar>().ok())
            {
                titlebar.update(cx, |titlebar, cx| {
                    if let Some(ref menu) = titlebar.application_menu {
                        menu.update(cx, |menu, cx| {
                            menu.navigate_menus_in_direction(ActivateDirection::Right, window, cx)
                        });
                    }
                });
            }
        });

        #[cfg(not(target_os = "macos"))]
        workspace.register_action(|workspace, _: &ActivateMenuLeft, window, cx| {
            if let Some(titlebar) = workspace
                .titlebar_item()
                .and_then(|item| item.downcast::<TitleBar>().ok())
            {
                titlebar.update(cx, |titlebar, cx| {
                    if let Some(ref menu) = titlebar.application_menu {
                        menu.update(cx, |menu, cx| {
                            menu.navigate_menus_in_direction(ActivateDirection::Left, window, cx)
                        });
                    }
                });
            }
        });
    })
    .detach();
}

/// Hides or shows the panel layout actions in the command palette based on
/// whether AI is currently disabled.
fn update_layout_action_filter(cx: &mut App) {
    let disable_ai = project::DisableAiSettings::get_global(cx).disable_ai;
    let layout_actions = [
        TypeId::of::<UseClassicLayout>(),
        TypeId::of::<UseAgenticLayout>(),
    ];
    CommandPaletteFilter::update_global(cx, |filter, _| {
        if disable_ai {
            filter.hide_action_types(&layout_actions);
        } else {
            filter.show_action_types(layout_actions.iter());
        }
    });
}

fn set_window_layout(layout: WindowLayout, cx: &App) {
    let fs = <dyn fs::Fs>::global(cx);
    drop(AgentSettings::set_layout(layout, fs, cx));
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum RunStopTarget {
    Debug(EntityId),
    Terminal(EntityId),
}

impl RunStopTarget {
    fn current(workspace: &Workspace, configuration: Option<&str>, cx: &App) -> Option<Self> {
        if let Some(session) = workspace
            .debugger_provider()
            .and_then(|provider| provider.stoppable_session(cx))
        {
            return Some(Self::Debug(session));
        }

        workspace
            .terminal_provider()?
            .stoppable_execution(configuration?, cx)
            .map(Self::Terminal)
    }
}

/// Bind an execution control to the target displayed when the gesture started.
struct ExecutionButtonPress<T> {
    mouse: RefCell<Option<T>>,
    keyboard: RefCell<Option<(KeyboardButton, T)>>,
}

impl<T> Default for ExecutionButtonPress<T> {
    fn default() -> Self {
        Self {
            mouse: RefCell::default(),
            keyboard: RefCell::default(),
        }
    }
}

impl<T: Clone + PartialEq + 'static> ExecutionButtonPress<T> {
    fn control(
        self: &Rc<Self>,
        focus: &FocusHandle,
        target: Option<T>,
        button: ButtonLike,
        activate: impl Fn(&ClickEvent, T, &mut Window, &mut App) + 'static,
    ) -> impl IntoElement {
        let mouse = self.clone();
        let mouse_target = target.clone();
        let keyboard = self.clone();
        let keyboard_target = target.clone();
        let pressed_focus = focus.clone();
        let release = self.clone();

        div()
            .capture_any_mouse_down(move |event, _, _| {
                if event.button == MouseButton::Left {
                    *mouse.mouse.borrow_mut() = mouse_target.clone();
                }
            })
            .capture_key_down(move |event, window, _| {
                if event.is_held || !pressed_focus.is_focused(window) {
                    return;
                }
                let key = if event.keystroke.modifiers.modified() {
                    None
                } else {
                    match event.keystroke.key.as_str() {
                        "enter" => Some(KeyboardButton::Enter),
                        "space" => Some(KeyboardButton::Space),
                        _ => None,
                    }
                };
                *keyboard.keyboard.borrow_mut() = key.zip(keyboard_target.clone());
            })
            .child(button.on_click(move |event, window, cx| {
                let pressed = match event {
                    ClickEvent::Mouse(_) => release.mouse.borrow_mut().take(),
                    ClickEvent::Keyboard(event) => release
                        .keyboard
                        .borrow_mut()
                        .take()
                        .filter(|(key, _)| *key == event.button)
                        .map(|(_, target)| target),
                    ClickEvent::Touch(_) => target.clone(),
                };
                if let Some(pressed) = pressed.filter(|pressed| target.as_ref() == Some(pressed)) {
                    activate(event, pressed, window, cx);
                }
            }))
    }
}

fn last_run_configuration(project: &Project, cx: &App) -> Option<(String, String)> {
    let inventory = project.task_store().read(cx).task_inventory()?;
    let (_, task) = inventory.read(cx).last_scheduled_task(None)?;
    Some((task.id.0, task.resolved_label))
}

pub struct TitleBar {
    platform_titlebar: Entity<PlatformTitleBar>,
    project: Entity<Project>,
    user_store: Entity<UserStore>,
    client: Arc<Client>,
    workspace: WeakEntity<Workspace>,
    multi_workspace: Option<WeakEntity<MultiWorkspace>>,
    application_menu: Option<Entity<ApplicationMenu>>,
    _subscriptions: Vec<Subscription>,
    banner: Option<Entity<OnboardingBanner>>,
    update_version: Entity<UpdateVersion>,
    screen_share_popover_handle: PopoverMenuHandle<ContextMenu>,
    #[cfg(all(target_os = "macos", debug_assertions))]
    git_branch_popup_qa: PopoverMenuHandle<git_ui_core::GitPickerPopover>,
    _diagnostics_subscription: Option<gpui::Subscription>,
    run_press: Rc<ExecutionButtonPress<Option<String>>>,
    stop_press: Rc<ExecutionButtonPress<RunStopTarget>>,
    run_focus: FocusHandle,
    stop_focus: FocusHandle,
}

impl Render for TitleBar {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if self.multi_workspace.is_none() {
            if let Some(mw) = self
                .workspace
                .upgrade()
                .and_then(|ws| ws.read(cx).multi_workspace().cloned())
            {
                self.multi_workspace = Some(mw.clone());
                self.platform_titlebar.update(cx, |titlebar, _cx| {
                    titlebar.set_multi_workspace(mw);
                });
            }
        }

        let title_bar_settings = *TitleBarSettings::get_global(cx);
        let rem_size = window.rem_size();
        let label_width = selector_label_width(window.viewport_size().width, rem_size);
        let compact_selectors = label_width < MIN_SELECTOR_LABEL_WIDTH.to_pixels(rem_size);
        let row_height = platform_title_bar_height(window);
        let button_layout = title_bar_settings.button_layout;
        let is_git_enabled = ProjectSettings::get_global(cx).git.enabled.status;

        let show_menus = show_menus(cx);

        let mut children = <ArrayVec<_, 5>>::new();

        let mut project_name = None;
        let project = self.project.read(cx);
        let worktree = self.effective_active_worktree(cx);
        let repository = project.active_repository(cx).or_else(|| {
            worktree
                .as_ref()
                .and_then(|worktree| self.get_repository_for_worktree(worktree, cx))
        });
        let mut linked_worktree_name = None;
        if let Some(worktree) = worktree {
            let worktree_abs_path = worktree.read(cx).abs_path();
            project_name = worktree
                .read(cx)
                .root_name()
                .file_name()
                .map(|name| SharedString::from(name.to_string()));
            if let Some(repo) = &repository {
                let repo = repo.read(cx);
                let identity = repo_identity_path(&repo.common_dir_abs_path, repo.path_style);
                let identity_fallback =
                    repo_identity_path_if_local(&repo.common_dir_abs_path, repo.path_style);
                linked_worktree_name = linked_worktree_name_anchor(
                    repo.main_worktree_abs_path(),
                    identity_fallback,
                    repo.is_linked_worktree(),
                )
                .and_then(|name_anchor_path| {
                    linked_worktree_short_name(
                        name_anchor_path,
                        repo.work_directory_abs_path.as_ref(),
                    )
                })
                .or_else(|| {
                    repo.is_linked_worktree()
                        .then_some(project_name.clone())
                        .flatten()
                });

                let display_name = if identity.extension() == Some(std::ffi::OsStr::new("git")) {
                    identity.file_stem().and_then(|n| n.to_str())
                } else {
                    repo.path_style.file_name(identity)
                };

                if let Some(repo_name) = display_name
                    && !repo.is_linked_worktree()
                {
                    let visible_worktrees_in_repo = self.visible_worktrees_in_repository(repo, cx);
                    let name = if visible_worktrees_in_repo == 1 {
                        if let Ok(relative) =
                            worktree_abs_path.strip_prefix(&*repo.work_directory_abs_path)
                        {
                            if relative.as_os_str().is_empty() {
                                repo_name.to_string()
                            } else {
                                format!("{}/{}", repo_name, relative.display())
                            }
                        } else {
                            repo_name.to_string()
                        }
                    } else {
                        repo_name.to_string()
                    };
                    project_name = Some(SharedString::from(name));
                }
            }
        }

        let project_colors = project_name
            .as_deref()
            .map(|name| Self::project_colors(name, cx.theme().appearance()));
        let project_tint = project_colors.map(|(_, tint)| ProjectTitleBarTint::new(tint));
        children.push(
            h_flex()
                .min_h(row_height)
                .flex_none()
                .gap(tokens::scaled(tokens::SPACING_SM))
                .map(|title_bar| {
                    let mut render_project_items = title_bar_settings.show_branch_name
                        || title_bar_settings.show_worktree_name
                        || title_bar_settings.show_project_items;
                    title_bar
                        .when_some(
                            self.application_menu.clone().filter(|_| !show_menus),
                            |title_bar, menu| {
                                // Hide the project/branch items to make room when the
                                // menu bar is expanded -- except in accessible mode,
                                // where the menu bar is always expanded but those
                                // controls must still remain reachable.
                                render_project_items &= !menu
                                    .update(cx, |menu, cx| menu.all_menus_shown(cx))
                                    || cx.accessible_mode();
                                title_bar.child(menu)
                            },
                        )
                        .children(self.render_restricted_mode(cx))
                        .when(render_project_items, |title_bar| {
                            title_bar.child(
                                h_flex()
                                    .gap(toolbar::button_gap())
                                    .when(title_bar_settings.show_project_items, |group| {
                                        group.children(self.render_project_host(cx)).child(
                                            self.render_project_name(
                                                project_name,
                                                project_colors.map(|(tile, _)| tile),
                                                project_tint.as_ref(),
                                                label_width,
                                                compact_selectors,
                                                cx,
                                            ),
                                        )
                                    })
                                    .when_some(
                                        repository.filter(|_| is_git_enabled),
                                        |group, repository| {
                                            group.children(self.render_worktree_and_branch(
                                                repository,
                                                linked_worktree_name,
                                                label_width,
                                                compact_selectors,
                                                rem_size,
                                                cx,
                                            ))
                                        },
                                    ),
                            )
                        })
                })
                .on_mouse_down(MouseButton::Left, |_, _, cx| cx.stop_propagation())
                .into_any_element(),
        );

        children.push(self.render_collaborator_list(window, cx).into_any_element());

        if title_bar_settings.show_onboarding_banner {
            if let Some(banner) = &self.banner {
                children.push(banner.clone().into_any_element())
            }
        }

        let status = self.client.status();
        let status = &*status.borrow();
        let user = self.user_store.read(cx).current_user();
        let is_signing_in = user.is_none()
            && matches!(
                status,
                client::Status::Authenticating
                    | client::Status::Authenticated
                    | client::Status::Connecting
            );
        let is_signed_out_or_auth_error = user.is_none()
            && matches!(
                status,
                client::Status::SignedOut | client::Status::AuthenticationError
            );

        children.push(
            h_flex()
                .min_w_0()
                .max_w_full()
                .min_h(row_height)
                .flex_wrap()
                .pr(tokens::scaled(tokens::SPACING_MD))
                .gap(toolbar::button_gap())
                .on_mouse_down(MouseButton::Left, |_, _, cx| cx.stop_propagation())
                .child(self.render_run_controls(label_width, compact_selectors, cx))
                .child(toolbar::style(cx).group_separator())
                .child(self.render_search_control(cx))
                .child(Self::command_button(
                    "workspace-settings",
                    "Settings",
                    "settings",
                    "zed::OpenSettings",
                    cx,
                ))
                .child(self.render_call_controls(window, cx))
                .children(self.render_connection_status(status, cx))
                .child(self.update_version.clone())
                .when(
                    user.is_none()
                        && is_signed_out_or_auth_error
                        && TitleBarSettings::get_global(cx).show_sign_in,
                    |this| this.child(self.render_sign_in_button(cx)),
                )
                .when(is_signing_in, |this| {
                    this.child(
                        Label::new("Signing in…")
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .with_animation(
                                "signing-in",
                                Animation::new(Duration::from_secs(2))
                                    .repeat()
                                    .with_easing(pulsating_between(0.4, 0.8)),
                                |label, delta| label.alpha(delta),
                            ),
                    )
                })
                .when(TitleBarSettings::get_global(cx).show_user_menu, |this| {
                    this.child(self.render_user_menu_button(cx))
                })
                .into_any_element(),
        );

        if show_menus {
            self.platform_titlebar.update(cx, |this, _| {
                this.set_button_layout(button_layout);
                this.set_wrap_content(false);
                this.set_project_tint(None);
                this.set_children(
                    self.application_menu
                        .clone()
                        .map(|menu| menu.into_any_element()),
                );
            });

            let height = platform_title_bar_height(window);
            let title_bar_color = self.platform_titlebar.update(cx, |platform_titlebar, cx| {
                platform_titlebar.title_bar_color(window, cx)
            });

            v_flex()
                .w_full()
                .child(self.platform_titlebar.clone().into_any_element())
                .child(
                    h_flex()
                        .relative()
                        .bg(title_bar_color)
                        .children(project_tint.map(|tint| tint.background_element(title_bar_color)))
                        .min_h(height)
                        .pl_2()
                        .justify_between()
                        .flex_wrap()
                        .w_full()
                        .children(children),
                )
                .into_any_element()
        } else {
            self.platform_titlebar.update(cx, |this, _| {
                this.set_button_layout(button_layout);
                this.set_wrap_content(true);
                this.set_project_tint(project_tint);
                this.set_children(children);
            });
            self.platform_titlebar.clone().into_any_element()
        }
    }
}

impl TitleBar {
    pub fn new(
        id: impl Into<ElementId>,
        workspace: &Workspace,
        multi_workspace: Option<WeakEntity<MultiWorkspace>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let project = workspace.project().clone();
        let git_store = project.read(cx).git_store().clone();
        let user_store = workspace.app_state().user_store.clone();
        let client = workspace.app_state().client.clone();
        let active_call = ActiveCall::global(cx);

        let platform_style = PlatformStyle::platform();
        let application_menu = match platform_style {
            PlatformStyle::Mac => {
                if option_env!("ZED_USE_CROSS_PLATFORM_MENU").is_some() {
                    Some(cx.new(|cx| ApplicationMenu::new(window, cx)))
                } else {
                    None
                }
            }
            PlatformStyle::Linux | PlatformStyle::Windows => {
                Some(cx.new(|cx| ApplicationMenu::new(window, cx)))
            }
        };

        let mut subscriptions = Vec::new();
        subscriptions.push(
            cx.observe(&workspace.weak_handle().upgrade().unwrap(), |_, _, cx| {
                cx.notify()
            }),
        );

        let task_inventory = project
            .read(cx)
            .task_store()
            .read(cx)
            .task_inventory()
            .cloned();
        if let Some(task_inventory) = task_inventory {
            subscriptions.push(cx.observe(&task_inventory, |_, _, cx| cx.notify()));
        }
        subscriptions.push(cx.observe(&active_call, |this, _, cx| this.active_call_changed(cx)));
        subscriptions.push(
            cx.subscribe(&git_store, move |_, _, event, cx| match event {
                GitStoreEvent::ActiveRepositoryChanged(_)
                | GitStoreEvent::RepositoryUpdated(_, _, true)
                | GitStoreEvent::RepositoryAdded
                | GitStoreEvent::RepositoryRemoved(_) => {
                    cx.notify();
                }
                _ => {}
            }),
        );
        subscriptions.push(cx.observe(&user_store, |_a, _, cx| cx.notify()));
        if let Some(workspace_entity) = workspace.weak_handle().upgrade() {
            subscriptions.push(cx.subscribe(
                &workspace_entity,
                |_, _, event: &workspace::Event, cx| {
                    if matches!(
                        event,
                        workspace::Event::WorktreeCreationChanged
                            | workspace::Event::ActiveItemChanged
                    ) {
                        cx.notify();
                    }
                },
            ));
        }
        subscriptions.push(cx.observe_button_layout_changed(window, |_, _, cx| cx.notify()));
        if let Some(trusted_worktrees) = TrustedWorktrees::try_get_global(cx) {
            subscriptions.push(cx.subscribe(&trusted_worktrees, |_, _, _, cx| {
                cx.notify();
            }));
        }

        let update_version = cx.new(|cx| UpdateVersion::new(cx));
        let platform_titlebar = cx.new(|cx| {
            let mut titlebar = PlatformTitleBar::new(id, cx);
            if let Some(mw) = multi_workspace.clone() {
                titlebar = titlebar.with_multi_workspace(mw);
            }
            titlebar
        });

        let banner = None;
        let run_focus = cx.focus_handle();
        subscriptions.push(cx.on_focus_out(&run_focus, window, |title_bar, _, _, _| {
            *title_bar.run_press.keyboard.borrow_mut() = None;
        }));
        let stop_focus = cx.focus_handle();
        subscriptions.push(cx.on_focus_out(&stop_focus, window, |title_bar, _, _, _| {
            *title_bar.stop_press.keyboard.borrow_mut() = None;
        }));

        let mut this = Self {
            platform_titlebar,
            application_menu,
            workspace: workspace.weak_handle(),
            multi_workspace,
            project,
            user_store,
            client,
            _subscriptions: subscriptions,
            banner,
            update_version,
            screen_share_popover_handle: PopoverMenuHandle::default(),
            #[cfg(all(target_os = "macos", debug_assertions))]
            git_branch_popup_qa: PopoverMenuHandle::default(),
            _diagnostics_subscription: None,
            run_press: Rc::default(),
            stop_press: Rc::default(),
            run_focus,
            stop_focus,
        };

        this.observe_diagnostics(cx);

        this
    }

    #[cfg(all(target_os = "macos", debug_assertions))]
    pub fn git_branch_popup_handle_for_qa(
        &self,
    ) -> PopoverMenuHandle<git_ui_core::GitPickerPopover> {
        self.git_branch_popup_qa.clone()
    }

    #[cfg(any(test, feature = "test-support"))]
    pub fn execution_focus_handles_for_test(&self) -> (FocusHandle, FocusHandle) {
        (self.run_focus.clone(), self.stop_focus.clone())
    }

    fn render_run_controls(
        &self,
        label_width: Pixels,
        compact: bool,
        cx: &App,
    ) -> impl IntoElement {
        let last_task = last_run_configuration(self.project.read(cx), cx);
        let configuration: SharedString = last_task
            .as_ref()
            .map_or("Choose Task", |(_, label)| label)
            .to_owned()
            .into();
        let run_label = last_task
            .as_ref()
            .map_or_else(|| "Run Task".into(), |(_, label)| format!("Rerun {label}"));
        let task_id = last_task.map(|(id, _)| id);
        let run_workspace = self.workspace.clone();
        let workspace = self.workspace.clone();
        let stop_target = workspace.upgrade().and_then(|workspace| {
            RunStopTarget::current(workspace.read(cx), task_id.as_deref(), cx)
        });
        let (stop_id, stop_label) = match stop_target {
            Some(RunStopTarget::Terminal(_)) => ("stop-workspace-task", "Stop Task"),
            _ => ("stop-debugging", "Stop Debugging"),
        };
        let released_stop_focus = self.stop_focus.clone();
        h_flex()
            .flex_none()
            .gap(tokens::scaled(tokens::SPACING_XS))
            .child(self.render_run_selector(configuration, label_width, compact, cx))
            .child(
                self.run_press.control(
                    &self.run_focus,
                    Some(task_id),
                    Self::toolbar_icon_button("run-workspace-task", run_label.clone(), "run", cx)
                        .track_focus(&self.run_focus)
                        .debug_selector(|| "run-workspace-task".into())
                        .tooltip(Tooltip::for_action_title(run_label, &Rerun::default())),
                    move |_, expected, window, cx| {
                        let Some(workspace) = run_workspace.upgrade() else {
                            return;
                        };
                        let workspace = workspace.read(cx);
                        if !window.is_window_active()
                            || !workspace.is_active_in_window()
                            || last_run_configuration(workspace.project().read(cx), cx)
                                .map(|(id, _)| id)
                                != expected
                        {
                            return;
                        }
                        window.dispatch_action(
                            Rerun {
                                task_id: expected,
                                ..Default::default()
                            }
                            .boxed_clone(),
                            cx,
                        );
                    },
                ),
            )
            .child(Self::command_button(
                "debug-workspace-task",
                "Start Debugging",
                "debug",
                "debugger::Start",
                cx,
            ))
            .child(
                self.stop_press.control(
                    &self.stop_focus,
                    stop_target,
                    toolbar::main_icon_button(stop_id, cx)
                        .debug_selector(move || stop_id.into())
                        .aria_label(stop_label)
                        .disabled(stop_target.is_none())
                        .when(stop_target.is_some(), |button| {
                            button.track_focus(&self.stop_focus).tab_index(0isize)
                        })
                        .child(if stop_target.is_some() {
                            Self::toolbar_icon("stop", cx).into_any_element()
                        } else {
                            Icon::new(IconName::Stop)
                                .size(IconSize::Custom(toolbar::icon_size()))
                                .color(if toolbar::compact_islands(cx) {
                                    Color::Disabled
                                } else {
                                    Color::Muted
                                })
                                .into_any_element()
                        })
                        .tooltip(move |window, cx| {
                            if stop_id == "stop-debugging" {
                                Self::command_tooltip(stop_label, "debugger::Stop", cx)
                            } else {
                                Tooltip::text(stop_label)(window, cx)
                            }
                        }),
                    move |event, expected, window, cx| {
                        let Some(workspace_entity) = workspace.upgrade() else {
                            return;
                        };
                        let workspace = workspace_entity.read(cx);
                        if !window.is_window_active() || !workspace.is_active_in_window() {
                            return;
                        }
                        let configuration =
                            last_run_configuration(workspace.project().read(cx), cx)
                                .map(|(id, _)| id);
                        if RunStopTarget::current(workspace, configuration.as_deref(), cx)
                            != Some(expected)
                        {
                            return;
                        }
                        match expected {
                            RunStopTarget::Debug(session) => {
                                if let Some(provider) = workspace.debugger_provider() {
                                    provider.stop_session_if_current(session, cx);
                                }
                            }
                            RunStopTarget::Terminal(execution) => {
                                if let Some((provider, configuration)) =
                                    workspace.terminal_provider().zip(configuration.as_deref())
                                {
                                    provider.stop_execution_if_current(
                                        configuration,
                                        execution,
                                        cx,
                                    );
                                }
                            }
                        }
                        if matches!(event, ClickEvent::Keyboard(_))
                            && released_stop_focus.is_focused(window)
                        {
                            let workspace = workspace_entity.read(cx);
                            if RunStopTarget::current(workspace, configuration.as_deref(), cx)
                                .is_none()
                            {
                                let focus = workspace
                                    .active_item(cx)
                                    .map(|item| item.item_focus_handle(cx))
                                    .unwrap_or_else(|| workspace.focus_handle(cx));
                                focus.focus(window, cx);
                            }
                        }
                    },
                ),
            )
    }

    fn render_run_selector(
        &self,
        configuration: SharedString,
        label_width: Pixels,
        compact: bool,
        cx: &App,
    ) -> AnyElement {
        let trigger = ButtonLike::new("choose-run-configuration")
            .debug_selector(|| "choose-run-configuration".into())
            .height(toolbar::main_button_size(cx).into())
            .aria_label("Choose a workspace task")
            .aria_value(configuration.clone())
            .tab_index(0isize)
            .when_else(
                compact,
                |button| {
                    button.width(toolbar::main_button_size(cx)).child(
                        Icon::new(IconName::ListTree).size(IconSize::Custom(toolbar::icon_size())),
                    )
                },
                |button| {
                    button
                        .child(Self::selector_label(
                            configuration.clone(),
                            label_width,
                            Color::Default,
                        ))
                        .child(Self::selector_indicator())
                },
            );

        let tooltip = move |_: &mut Window, cx: &mut App| {
            Tooltip::with_meta(
                "Choose a workspace task",
                Some(&Spawn::modal()),
                configuration.clone(),
                cx,
            )
        };

        if !matches!(cx.theme().name.as_ref(), "Islands Dark" | "Islands Light") {
            return trigger
                .tooltip(tooltip)
                .on_click(|_, window, cx| {
                    window.dispatch_action(Spawn::modal().boxed_clone(), cx);
                })
                .into_any_element();
        }

        let workspace = self.workspace.clone();
        PopoverMenu::new("run-configuration-menu")
            .menu(move |window, cx| {
                let workspace = workspace.upgrade()?.read(cx);
                let focus = workspace.focus_handle(cx);
                let has_folder = workspace
                    .project()
                    .read(cx)
                    .visible_worktrees(cx)
                    .any(|tree| {
                        tree.read(cx)
                            .root_entry()
                            .is_some_and(|entry| entry.is_dir())
                    });
                Some(ContextMenu::build(window, cx, move |menu, _, _| {
                    menu.context(focus.clone())
                        .action("Choose Task…", Spawn::modal().boxed_clone())
                        .separator()
                        .submenu("Edit Configurations…", move |menu, _, _| {
                            menu.context(focus.clone())
                                .action_disabled_when(
                                    !has_folder,
                                    "Edit tasks.json…",
                                    OpenProjectTasks.boxed_clone(),
                                )
                                .action_disabled_when(
                                    !has_folder,
                                    "Edit debug.json…",
                                    OpenProjectDebugTasks.boxed_clone(),
                                )
                        })
                }))
            })
            .trigger_with_tooltip(trigger, tooltip)
            .anchor(Anchor::TopRight)
            .attach(Anchor::BottomRight)
            .into_any_element()
    }

    fn selector_label(label: impl Into<SharedString>, max_width: Pixels, color: Color) -> Div {
        div()
            .min_w_0()
            .max_w(max_width)
            .overflow_hidden()
            .child(Label::new(label).color(color).single_line().truncate())
    }

    fn selector_indicator() -> Icon {
        dropdown::indicator(dropdown::DEFAULT_INDICATOR, ButtonSize::Default, false)
    }

    fn toolbar_icon(name: &str, cx: &App) -> impl IntoElement {
        toolbar::icon(name, "jetbrains_toolbar", cx)
    }

    fn toolbar_icon_button(
        id: &'static str,
        label: impl Into<SharedString>,
        icon: &str,
        cx: &App,
    ) -> ButtonLike {
        toolbar::main_icon_button(id, cx)
            .aria_label(label)
            .tab_index(0isize)
            .child(Self::toolbar_icon(icon, cx))
    }

    fn command_button(
        id: &'static str,
        label: &'static str,
        icon: &'static str,
        action_name: &'static str,
        cx: &App,
    ) -> ButtonLike {
        Self::toolbar_icon_button(id, label, icon, cx)
            .tooltip(move |_, cx| Self::command_tooltip(label, action_name, cx))
            .on_click(move |_, window, cx| Self::dispatch_command(action_name, window, cx))
    }

    fn command_tooltip(label: &'static str, action_name: &'static str, cx: &mut App) -> AnyView {
        if let Some(action) = cx.build_action(action_name, None).log_err() {
            Tooltip::for_action(label, action.as_ref(), cx)
        } else {
            Tooltip::simple(label, cx)
        }
    }

    fn dispatch_command(action_name: &str, window: &mut Window, cx: &mut App) {
        if let Some(action) = cx.build_action(action_name, None).log_err() {
            window.dispatch_action(action, cx);
        }
    }

    fn search_shortcut(window: &Window, cx: &App) -> Option<SharedString> {
        let action = cx.build_action(SEARCH_EVERYWHERE_ACTION, None).log_err()?;
        let binding = window
            .focused(cx)
            .and_then(|focus| {
                window.highest_precedence_binding_for_action_in(action.as_ref(), &focus)
            })
            .or_else(|| window.highest_precedence_binding_for_action(action.as_ref()))?;

        if is_double_shift(binding.keystrokes()) {
            Some("Double Shift".into())
        } else {
            ui::KeyBinding::for_action(action.as_ref(), cx).keyboard_shortcut_text(window, cx)
        }
    }

    fn render_search_control(&self, cx: &App) -> AnyElement {
        let tooltip = |window: &mut Window, cx: &mut App| {
            if let Some(shortcut) = Self::search_shortcut(window, cx) {
                Tooltip::with_meta(SEARCH_EVERYWHERE_LABEL, None, shortcut, cx)
            } else {
                Tooltip::simple(SEARCH_EVERYWHERE_LABEL, cx)
            }
        };
        let open_search = |_: &gpui::ClickEvent, window: &mut Window, cx: &mut App| {
            Self::dispatch_command(SEARCH_EVERYWHERE_ACTION, window, cx);
        };

        Self::toolbar_icon_button("search-everywhere", SEARCH_EVERYWHERE_LABEL, "search", cx)
            .tooltip(tooltip)
            .on_click(open_search)
            .into_any_element()
    }

    fn toggle_update_simulation(&mut self, cx: &mut Context<Self>) {
        self.update_version
            .update(cx, |banner, cx| banner.update_simulation(cx));
        cx.notify();
    }

    /// Returns the worktree to display in the title bar.
    /// - Prefer the worktree owning the project's active repository
    /// - Fall back to the first visible worktree
    pub fn effective_active_worktree(&self, cx: &App) -> Option<Entity<project::Worktree>> {
        let project = self.project.read(cx);

        if let Some(repo) = project.active_repository(cx) {
            let repo = repo.read(cx);
            if let Some((_, worktree)) = project
                .visible_worktrees(cx)
                .filter_map(|worktree| {
                    let root = worktree.read(cx).abs_path();
                    let priority = repository_root_priority(
                        repo.path_style,
                        &repo.work_directory_abs_path,
                        &root,
                    )?;
                    Some((priority, worktree))
                })
                .min_by_key(|(priority, _)| *priority)
            {
                return Some(worktree);
            }
        }

        project.visible_worktrees(cx).next()
    }

    fn get_repository_for_worktree(
        &self,
        worktree: &Entity<project::Worktree>,
        cx: &App,
    ) -> Option<Entity<project::git_store::Repository>> {
        let project = self.project.read(cx);
        let git_store = project.git_store().read(cx);
        let worktree_path = worktree.read(cx).abs_path();

        git_store
            .repositories()
            .values()
            .filter(|repo| {
                let repo_path = &repo.read(cx).work_directory_abs_path;
                worktree_path == *repo_path || worktree_path.starts_with(repo_path.as_ref())
            })
            .max_by_key(|repo| repo.read(cx).work_directory_abs_path.as_os_str().len())
            .cloned()
    }

    fn visible_worktrees_in_repository(
        &self,
        repository: &project::git_store::Repository,
        cx: &App,
    ) -> usize {
        let repo_path = &repository.work_directory_abs_path;
        self.project
            .read(cx)
            .visible_worktrees(cx)
            .filter(|worktree| {
                let worktree_path = worktree.read(cx).abs_path();
                worktree_path == *repo_path || worktree_path.starts_with(repo_path.as_ref())
            })
            .count()
    }

    fn render_remote_project_connection(&self, cx: &mut Context<Self>) -> Option<AnyElement> {
        let workspace = self.workspace.clone();

        let options = self.project.read(cx).remote_connection_options(cx)?;
        let host: SharedString = options.display_name().into();

        let (nickname, tooltip_title, icon) = match options {
            RemoteConnectionOptions::Ssh(options) => (
                options.nickname.map(|nick| nick.into()),
                "Remote Project",
                IconName::Server,
            ),
            RemoteConnectionOptions::Wsl(_) => (None, "Remote Project", IconName::Linux),
            RemoteConnectionOptions::Docker(_dev_container_connection) => {
                (None, "Dev Container", IconName::Box)
            }
            #[cfg(any(test, feature = "test-support"))]
            RemoteConnectionOptions::Mock(_) => (None, "Mock Remote Project", IconName::Server),
        };

        let nickname = nickname.unwrap_or_else(|| host.clone());

        let (indicator_color, meta) = match self.project.read(cx).remote_connection_state(cx)? {
            remote::ConnectionState::Connecting => (Color::Info, format!("Connecting to: {host}")),
            remote::ConnectionState::Connected => (Color::Success, format!("Connected to: {host}")),
            remote::ConnectionState::HeartbeatMissed => (
                Color::Warning,
                format!("Connection attempt to {host} missed. Retrying..."),
            ),
            remote::ConnectionState::Reconnecting => (
                Color::Warning,
                format!("Lost connection to {host}. Reconnecting..."),
            ),
            remote::ConnectionState::Disconnected => {
                (Color::Error, format!("Disconnected from {host}"))
            }
        };

        let icon_color = match self.project.read(cx).remote_connection_state(cx)? {
            remote::ConnectionState::Connecting => Color::Info,
            remote::ConnectionState::Connected => Color::Default,
            remote::ConnectionState::HeartbeatMissed => Color::Warning,
            remote::ConnectionState::Reconnecting => Color::Warning,
            remote::ConnectionState::Disconnected => Color::Error,
        };

        let meta = SharedString::from(meta);

        Some(
            PopoverMenu::new("remote-project-menu")
                .menu(move |window, cx| {
                    let workspace_entity = workspace.upgrade()?;
                    let fs = workspace_entity.read(cx).project().read(cx).fs().clone();
                    Some(recent_projects::RemoteServerProjects::popover(
                        fs,
                        workspace.clone(),
                        None,
                        window,
                        cx,
                    ))
                })
                .trigger_with_tooltip(
                    ButtonLike::new("remote_project")
                        .selected_style(ButtonStyle::Tinted(TintColor::Accent))
                        .child(
                            h_flex()
                                .gap_2()
                                .max_w_32()
                                .child(
                                    IconWithIndicator::new(
                                        Icon::new(icon).size(IconSize::Small).color(icon_color),
                                        Some(Indicator::dot().color(indicator_color)),
                                    )
                                    .indicator_border_color(Some(
                                        cx.theme().colors().title_bar_background,
                                    ))
                                    .into_any_element(),
                                )
                                .child(Label::new(nickname).size(LabelSize::Small).truncate()),
                        ),
                    move |_window, cx| {
                        Tooltip::with_meta(
                            tooltip_title,
                            Some(&OpenRemote::default()),
                            meta.clone(),
                            cx,
                        )
                    },
                )
                .anchor(gpui::Anchor::TopLeft)
                .into_any_element(),
        )
    }

    pub fn render_restricted_mode(&self, cx: &mut Context<Self>) -> Option<AnyElement> {
        let has_restricted_worktrees =
            TrustedWorktrees::has_restricted_worktrees(&self.project.read(cx).worktree_store(), cx);
        if !has_restricted_worktrees {
            return None;
        }

        let button = Button::new("restricted_mode_trigger", "Restricted Mode")
            .style(ButtonStyle::OutlinedCustom(
                cx.theme().status().warning_border,
            ))
            .label_size(LabelSize::Small)
            .start_icon(Icon::new(IconName::Warning).size(IconSize::Small))
            .tooltip(|_, cx| {
                Tooltip::with_meta(
                    "You're in Restricted Mode",
                    Some(&ToggleWorktreeSecurity),
                    "Mark this project as trusted and unlock all features",
                    cx,
                )
            })
            .on_click({
                cx.listener(move |this, _, window, cx| {
                    this.workspace
                        .update(cx, |workspace, cx| {
                            workspace.show_worktree_trust_security_modal(true, window, cx)
                        })
                        .log_err();
                })
            });

        if ui::utils::MACOS_SDK_26_OR_LATER {
            // Make up for Tahoe's traffic light buttons having less spacing around them
            Some(div().child(button).ml_0p5().into_any_element())
        } else {
            Some(button.into_any_element())
        }
    }

    pub fn render_project_host(&self, cx: &mut Context<Self>) -> Option<AnyElement> {
        if self.project.read(cx).is_via_remote_server() {
            return self.render_remote_project_connection(cx);
        }

        if self.project.read(cx).is_disconnected(cx) {
            return Some(
                Button::new("disconnected", "Disconnected")
                    .disabled(true)
                    .color(Color::Disabled)
                    .label_size(LabelSize::Small)
                    .into_any_element(),
            );
        }

        let host = self.project.read(cx).host()?;
        let host_user = self.user_store.read(cx).get_cached_user(host.user_id)?;
        let participant_index = self
            .user_store
            .read(cx)
            .participant_indices()
            .get(&host_user.legacy_id)?;

        Some(
            Button::new("project_owner_trigger", host_user.username.clone())
                .color(Color::Player(participant_index.0))
                .label_size(LabelSize::Small)
                .tab_index(0isize)
                .tooltip(move |_, cx| {
                    let tooltip_title = format!(
                        "{} is sharing this project. Click to follow.",
                        host_user.username
                    );

                    Tooltip::with_meta(tooltip_title, None, "Click to Follow", cx)
                })
                .on_click({
                    let host_peer_id = host.peer_id;
                    cx.listener(move |this, _, window, cx| {
                        this.workspace
                            .update(cx, |workspace, cx| {
                                workspace.follow(host_peer_id, window, cx);
                            })
                            .log_err();
                    })
                })
                .into_any_element(),
        )
    }

    fn render_project_name(
        &self,
        name: Option<SharedString>,
        project_color: Option<gpui::Hsla>,
        project_tint: Option<&ProjectTitleBarTint>,
        label_width: Pixels,
        compact: bool,
        cx: &mut Context<Self>,
    ) -> impl IntoElement {
        let workspace = self.workspace.clone();
        let project_tile = name
            .as_deref()
            .zip(project_color)
            .and_then(|(name, color)| Self::render_project_tile(name, color))
            .unwrap_or_else(|| {
                Icon::new(IconName::FolderOpen)
                    .size(IconSize::Small)
                    .color(Color::Muted)
                    .into_any_element()
            });
        let display_name = name.clone().unwrap_or_else(|| "Open Project".into());

        let in_threads_sidebar = PlatformTitleBar::is_multi_workspace_enabled(cx)
            && self
                .multi_workspace
                .as_ref()
                .and_then(|workspace| workspace.upgrade())
                .is_some_and(|workspace| {
                    let workspace = workspace.read(cx);
                    workspace.sidebar_open() && workspace.is_threads_list_view_active(cx)
                });
        let menu_id = if in_threads_sidebar {
            "sidebar-title-recent-projects-menu"
        } else {
            "recent-projects-menu"
        };

        let focus_handle = workspace
            .upgrade()
            .map(|w| w.read(cx).focus_handle(cx))
            .unwrap_or_else(|| cx.focus_handle());

        let window_project_groups: Vec<_> = self
            .multi_workspace
            .as_ref()
            .and_then(|mw| mw.upgrade())
            .map(|mw| mw.read(cx).project_group_keys())
            .unwrap_or_default();

        PopoverMenu::new(menu_id)
            .menu(move |window, cx| {
                Some(recent_projects::RecentProjects::popover(
                    workspace.clone(),
                    window_project_groups.clone(),
                    None,
                    focus_handle.clone(),
                    window,
                    cx,
                ))
            })
            .trigger_with_tooltip(
                ButtonLike::new("project_name_trigger")
                    .debug_selector(|| "project-name-trigger".into())
                    .when(compact, |button| {
                        button
                            .width(toolbar::main_button_size(cx))
                            .height(toolbar::main_button_size(cx).into())
                    })
                    .aria_label(display_name.clone())
                    .aria_description("Open or switch projects")
                    .tab_index(0isize)
                    .child(
                        h_flex()
                            .min_w_0()
                            .child(
                                h_flex()
                                    .when(!compact, |tile| tile.mr(PROJECT_SELECTOR_ICON_GAP))
                                    .relative()
                                    .flex_none()
                                    .children(project_tint.map(ProjectTitleBarTint::anchor_element))
                                    .child(project_tile),
                            )
                            .when(!compact, |row| {
                                row.child(Self::selector_label(
                                    display_name,
                                    label_width,
                                    if name.is_some() {
                                        Color::Default
                                    } else {
                                        Color::Muted
                                    },
                                ))
                                // ToolbarComboButtonUI paints two logical points before the chevron.
                                .child(
                                    div()
                                        .ml(PROJECT_SELECTOR_DISCLOSURE_GAP)
                                        .flex_none()
                                        .child(Self::selector_indicator()),
                                )
                            }),
                    ),
                move |_window, cx| {
                    let action = zed_actions::OpenRecent::default();
                    if let Some(name) = name.clone() {
                        Tooltip::with_meta("Open or Switch Project", Some(&action), name, cx)
                    } else {
                        Tooltip::for_action("Open Project", &action, cx)
                    }
                },
            )
            .anchor(gpui::Anchor::TopLeft)
    }

    fn project_colors(name: &str, appearance: theme::Appearance) -> (gpui::Hsla, gpui::Hsla) {
        const PROJECT_COLORS: [u32; 7] = [
            0x3f628e, 0x75538b, 0x2b7067, 0x954953, 0x755920, 0x405e96, 0x8c4f30,
        ];

        // The Islands themes override the vivid toolbar palette with muted project colors.
        const ISLANDS_TOOLBAR_COLORS: [(u32, u32); 7] = [
            (0xcbe4f7, 0x335661),
            (0xecd3f5, 0x613861),
            (0xcef0e9, 0x325959),
            (0xf7d7cb, 0x664832),
            (0xf5e6b8, 0x5e4724),
            (0xd4d2fc, 0x394773),
            (0xf7d7cb, 0x664832),
        ];

        let name_hash = name.bytes().fold(0_u32, |hash, byte| {
            hash.wrapping_mul(31).wrapping_add(u32::from(byte))
        });
        let index = name_hash as usize % PROJECT_COLORS.len();
        let (light, dark) = ISLANDS_TOOLBAR_COLORS[index];
        let tint = match appearance {
            theme::Appearance::Light => light,
            theme::Appearance::Dark => dark,
        };
        (
            gpui::rgb(PROJECT_COLORS[index]).into(),
            gpui::rgb(tint).into(),
        )
    }

    fn render_project_tile(name: &str, color: gpui::Hsla) -> Option<AnyElement> {
        let initials = name
            .split(|character: char| !character.is_alphanumeric())
            .filter_map(|word| word.chars().next())
            .take(2)
            .flat_map(char::to_uppercase)
            .take(2)
            .collect::<String>();
        if initials.is_empty() {
            return None;
        }

        Some(
            h_flex()
                .size(toolbar::icon_size())
                .justify_center()
                .flex_none()
                .overflow_hidden()
                .rounded(tokens::scaled(tokens::RADIUS_SMALL))
                .bg(color)
                .child(
                    Label::new(initials)
                        .size(LabelSize::XSmall)
                        .weight(gpui::FontWeight::SEMIBOLD)
                        .color(Color::Custom(gpui::rgb(0xffffff).into())),
                )
                .into_any_element(),
        )
    }

    fn render_worktree_and_branch(
        &self,
        repository: Entity<project::git_store::Repository>,
        linked_worktree_name: Option<SharedString>,
        label_width: Pixels,
        compact: bool,
        window_rem: Pixels,
        cx: &mut Context<Self>,
    ) -> Option<AnyElement> {
        let workspace = self.workspace.upgrade()?;

        let (branch_name, status_icon, is_detached_head, repository_name) = {
            let repo = repository.read(cx);

            let is_detached_head = repo.branch.is_none() && repo.head_commit.is_some();

            let branch_name = repo
                .branch
                .as_ref()
                .map(|branch| branch.name().to_owned())
                .or_else(|| {
                    repo.head_commit.as_ref().map(|commit| {
                        commit
                            .sha
                            .chars()
                            .take(MAX_SHORT_SHA_LENGTH)
                            .collect::<String>()
                    })
                });

            let status = repo.status_summary();
            let tracked = status.index + status.worktree;
            let status_icon = if status.conflict > 0 {
                Some((IconName::Warning, Color::VersionControlConflict))
            } else if tracked.modified > 0 {
                Some((IconName::SquareDot, Color::VersionControlModified))
            } else if tracked.added > 0 || status.untracked > 0 {
                Some((IconName::SquarePlus, Color::VersionControlAdded))
            } else if tracked.deleted > 0 {
                Some((IconName::SquareMinus, Color::VersionControlDeleted))
            } else {
                None
            };

            (
                branch_name,
                status_icon,
                is_detached_head,
                repo.display_name(),
            )
        };

        let settings = TitleBarSettings::get_global(cx);

        let worktree_label: SharedString =
            linked_worktree_name.unwrap_or_else(|| "Main Worktree".into());

        let (creation_in_progress, is_switch) = self
            .workspace
            .upgrade()
            .map(|ws| {
                let creation = ws.read(cx).active_worktree_creation();
                (creation.label.clone(), creation.is_switch)
            })
            .unwrap_or((None, false));
        let is_creating = creation_in_progress.is_some();

        let display_label: SharedString = if let Some(ref name) = creation_in_progress {
            if is_switch {
                format!("Loading {}…", name).into()
            } else {
                format!("Creating {}…", name).into()
            }
        } else {
            worktree_label.clone()
        };

        let worktree_button = settings.show_worktree_name.then(|| {
            let project = self.project.clone();
            let workspace_handle = workspace.downgrade();
            let repository = repository.clone();
            PopoverMenu::new("worktree-picker-menu")
                .menu(move |window, cx| {
                    WorktreePicker::open_for_repository(
                        project.clone(),
                        workspace_handle.clone(),
                        repository.clone(),
                        window,
                        cx,
                    )
                })
                .trigger_with_tooltip(
                    Button::new(
                        "worktree_picker_trigger",
                        if compact {
                            "".into()
                        } else {
                            display_label.clone()
                        },
                    )
                    .debug_selector(|| "worktree-picker-trigger".into())
                    .aria_label(display_label)
                    .when(compact, |button| {
                        button.width(toolbar::main_button_size(cx))
                    })
                    .max_width(label_width + toolbar::main_button_size(cx).to_pixels(window_rem))
                    .truncate(true)
                    .selected_style(ButtonStyle::Tinted(TintColor::Accent))
                    .label_size(LabelSize::Small)
                    .color(Color::Muted)
                    .tab_index(0isize)
                    .loading(is_creating)
                    .start_icon(
                        Icon::new(IconName::GitWorktree)
                            .size(IconSize::XSmall)
                            .color(Color::Muted),
                    ),
                    move |_window, cx| {
                        Tooltip::with_meta(
                            "Switch or Create a Git Worktree",
                            Some(&zed_actions::git::Worktree),
                            format!("Currently In Use: {}", worktree_label),
                            cx,
                        )
                    },
                )
                .anchor(gpui::Anchor::TopLeft)
        });

        let branch_picker = settings.show_branch_name.then(|| {
            let branch_name = branch_name.unwrap_or_else(|| "Git Branches".to_owned());
            let display_name = if is_detached_head {
                format!("Detached at {branch_name}")
            } else {
                branch_name.clone()
            };
            let trigger = ButtonLike::new("project_branch_trigger")
                .debug_selector(|| "git-branch-trigger".into())
                .aria_label(format!("{display_name}, {repository_name}"))
                .aria_description("Open Git branches, stashes, and worktrees")
                .tab_index(0isize)
                .when_else(
                    compact,
                    |button| {
                        button
                            .width(toolbar::main_button_size(cx))
                            .height(toolbar::main_button_size(cx).into())
                            .child(Self::toolbar_icon("vcs", cx))
                    },
                    |button| {
                        button.child(
                            h_flex()
                                .gap_1()
                                .child(Self::toolbar_icon("vcs", cx))
                                .child(Self::selector_label(
                                    display_name,
                                    label_width,
                                    Color::Default,
                                ))
                                .when_some(
                                    status_icon.filter(|_| settings.show_branch_status_icon),
                                    |row, (icon, color)| {
                                        row.child(div().flex_none().child(
                                            Icon::new(icon).size(IconSize::XSmall).color(color),
                                        ))
                                    },
                                )
                                .child(Self::selector_indicator()),
                        )
                    },
                );

            let menu = PopoverMenu::new("branch-menu")
                .menu(move |window, cx| {
                    git_ui_core::build_branch_picker(
                        workspace.downgrade(),
                        Some(repository.clone()),
                        window,
                        cx,
                    )
                })
                .trigger_with_tooltip(trigger, move |_window, cx| {
                    Tooltip::with_meta(
                        "Git",
                        Some(&zed_actions::git::Branch),
                        format!("{repository_name} · {branch_name}"),
                        cx,
                    )
                })
                .anchor(gpui::Anchor::TopLeft);
            #[cfg(all(target_os = "macos", debug_assertions))]
            let menu = menu.with_handle(self.git_branch_popup_qa.clone());
            menu
        });

        if worktree_button.is_none() && branch_picker.is_none() {
            return None;
        }

        let show_separator = !compact && worktree_button.is_some() && branch_picker.is_some();

        Some(
            h_flex()
                .gap(toolbar::button_gap())
                .children(worktree_button)
                .when(show_separator, |this| {
                    this.child(
                        Label::new("/")
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .alpha(0.25),
                    )
                })
                .children(branch_picker)
                .into_any_element(),
        )
    }

    fn active_call_changed(&mut self, cx: &mut Context<Self>) {
        self.observe_diagnostics(cx);
        cx.notify();
    }

    fn observe_diagnostics(&mut self, cx: &mut Context<Self>) {
        let diagnostics = ActiveCall::global(cx)
            .read(cx)
            .room()
            .and_then(|room| room.read(cx).diagnostics().cloned());

        if let Some(diagnostics) = diagnostics {
            self._diagnostics_subscription = Some(cx.observe(&diagnostics, |_, _, cx| cx.notify()));
        } else {
            self._diagnostics_subscription = None;
        }
    }

    fn share_project(&mut self, cx: &mut Context<Self>) {
        let active_call = ActiveCall::global(cx);
        let project = self.project.clone();
        active_call
            .update(cx, |call, cx| call.share_project(project, cx))
            .detach_and_log_err(cx);
    }

    fn unshare_project(&mut self, _: &mut Window, cx: &mut Context<Self>) {
        let active_call = ActiveCall::global(cx);
        let project = self.project.clone();
        active_call
            .update(cx, |call, cx| call.unshare_project(project, cx))
            .log_err();
    }

    fn render_connection_status(
        &self,
        status: &client::Status,
        cx: &mut Context<Self>,
    ) -> Option<AnyElement> {
        match status {
            client::Status::ConnectionError
            | client::Status::ConnectionLost
            | client::Status::Reauthenticating
            | client::Status::Reconnecting
            | client::Status::ReconnectionError { .. } => Some(
                div()
                    .id("disconnected")
                    .child(Icon::new(IconName::Disconnected).size(IconSize::Small))
                    .tooltip(Tooltip::text("Disconnected"))
                    .into_any_element(),
            ),
            client::Status::UpgradeRequired => {
                let auto_updater = auto_update::AutoUpdater::get(cx);
                let label = match auto_updater.map(|auto_update| auto_update.read(cx).status()) {
                    Some(AutoUpdateStatus::Updated { .. }) => "Please restart Zed to Collaborate",
                    Some(AutoUpdateStatus::Installing { .. })
                    | Some(AutoUpdateStatus::Downloading { .. })
                    | Some(AutoUpdateStatus::Checking) => "Updating...",
                    Some(AutoUpdateStatus::Idle)
                    | Some(AutoUpdateStatus::Errored { .. })
                    | None => "Please update Zed to Collaborate",
                };

                Some(
                    Button::new("connection-status", label)
                        .label_size(LabelSize::Small)
                        .on_click(|_, window, cx| {
                            if let Some(auto_updater) = auto_update::AutoUpdater::get(cx)
                                && auto_updater.read(cx).status().is_updated()
                            {
                                workspace::reload(cx);
                                return;
                            }
                            auto_update::check(&Default::default(), window, cx);
                        })
                        .into_any_element(),
                )
            }
            _ => None,
        }
    }

    pub fn render_sign_in_button(&mut self, _: &mut Context<Self>) -> Button {
        let client = self.client.clone();
        let workspace = self.workspace.clone();
        Button::new("sign_in", "Sign In")
            .label_size(LabelSize::Small)
            .tab_index(0isize)
            .on_click(move |_, window, cx| {
                let client = client.clone();
                let workspace = workspace.clone();
                window
                    .spawn(cx, async move |mut cx| {
                        client
                            .sign_in_with_optional_connect(true, cx)
                            .await
                            .notify_workspace_async_err(workspace, &mut cx);
                    })
                    .detach();
            })
    }

    pub fn render_user_menu_button(&mut self, cx: &mut Context<Self>) -> impl Element {
        let show_update_button = self.update_version.read(cx).show_update_in_menu_bar();

        let user_store = self.user_store.clone();
        let workspace = self.workspace.clone();
        let user = user_store.read(cx).current_user();

        let user_avatar = user.as_ref().map(|u| u.avatar_uri.clone());
        let username = user.as_ref().map(|u| u.username.clone());

        let is_signed_in = user.is_some();

        let current_organization = user_store.read(cx).current_organization();
        let business_organization = current_organization
            .as_ref()
            .filter(|organization| !organization.is_personal);
        let organizations: Vec<_> = user_store
            .read(cx)
            .organizations()
            .iter()
            .map(|organization| {
                let plan = user_store.read(cx).plan_for_organization(&organization.id);
                (organization.clone(), plan)
            })
            .collect();

        let show_user_picture = TitleBarSettings::get_global(cx).show_user_picture;

        let update_badge = || {
            div()
                .absolute()
                .bottom_0()
                .right_0()
                .child(Indicator::dot().color(Color::Accent))
        };
        let trigger = ButtonLike::new("user-menu")
            .aria_label("User menu")
            .when(show_update_button, |button| {
                button.aria_description("Restart to update Jzedi")
            })
            .tab_index(0isize);
        let trigger = if is_signed_in && show_user_picture {
            let avatar = user_avatar.map(|avatar| {
                Avatar::new(avatar).when(show_update_button, |avatar| {
                    avatar.indicator(update_badge())
                })
            });

            trigger.child(
                h_flex()
                    .when_some(business_organization, |this, organization| {
                        this.gap_2()
                            .child(Label::new(&organization.name).size(LabelSize::Small))
                    })
                    .children(avatar),
            )
        } else {
            trigger.child(
                div()
                    .relative()
                    .child(Icon::new(IconName::ChevronDown).size(IconSize::Small))
                    .when(show_update_button, |icon| icon.child(update_badge())),
            )
        };

        PopoverMenu::new("user-menu")
            .trigger(trigger)
            .menu(move |window, cx| {
                let username = username.clone();
                let current_organization = current_organization.clone();
                let organizations = organizations.clone();
                let user_store = user_store.clone();
                let workspace = workspace.clone();

                let ai_enabled = !project::DisableAiSettings::get_global(cx).disable_ai;
                let current_layout = AgentSettings::get_layout(cx);
                let is_editor = matches!(current_layout, WindowLayout::Editor(_));
                let is_agent = matches!(current_layout, WindowLayout::Agent(_));
                let is_custom = matches!(current_layout, WindowLayout::Custom(_));

                ContextMenu::build(window, cx, |menu, _, _cx| {
                    menu.when(is_signed_in, |this| {
                        let username = username.clone();
                        this.custom_entry(
                            move |_window, _cx| {
                                let username = username.clone().unwrap_or_default();

                                h_flex()
                                    .w_full()
                                    .justify_between()
                                    .child(Label::new(username))
                                    .into_any_element()
                            },
                            move |_, cx| {
                                cx.open_url(&zed_urls::account_url(cx));
                            },
                        )
                        .separator()
                    })
                    .when(show_update_button, |this| {
                        this.custom_entry(
                            move |_window, _cx| {
                                h_flex()
                                    .w_full()
                                    .gap_1()
                                    .justify_between()
                                    .child(
                                        Label::new("Restart to update Jzedi").color(Color::Accent),
                                    )
                                    .child(
                                        Icon::new(IconName::Download)
                                            .size(IconSize::Small)
                                            .color(Color::Accent),
                                    )
                                    .into_any_element()
                            },
                            move |_, cx| {
                                workspace::reload(cx);
                            },
                        )
                        .separator()
                    })
                    .map(|this| {
                        let mut this = this.header("Organization");

                        for (organization, plan) in &organizations {
                            let organization = organization.clone();
                            let plan = *plan;

                            let is_current =
                                current_organization
                                    .as_ref()
                                    .is_some_and(|current_organization| {
                                        current_organization.id == organization.id
                                    });

                            this = this.custom_entry(
                                {
                                    let organization = organization.clone();
                                    move |_window, _cx| {
                                        h_flex()
                                            .w_full()
                                            .gap_4()
                                            .justify_between()
                                            .child(
                                                h_flex()
                                                    .gap_1()
                                                    .child(Label::new(&organization.name))
                                                    .when(is_current, |this| {
                                                        this.child(
                                                            Icon::new(IconName::Check)
                                                                .color(Color::Accent),
                                                        )
                                                    }),
                                            )
                                            .children(plan.map(|plan| PlanChip::new(plan)))
                                            .into_any_element()
                                    }
                                },
                                {
                                    let user_store = user_store.clone();
                                    let organization = organization.clone();
                                    let workspace = workspace.clone();
                                    move |window, cx| {
                                        let task = user_store.update(cx, |user_store, cx| {
                                            user_store
                                                .set_current_organization(organization.clone(), cx)
                                        });
                                        task.detach_and_notify_err(workspace.clone(), window, cx);
                                    }
                                },
                            );
                        }

                        this.separator()
                    })
                    .action("Settings", zed_actions::OpenSettings.boxed_clone())
                    .action("Keymap", Box::new(zed_actions::OpenKeymap))
                    .action(
                        "Themes…",
                        zed_actions::theme_selector::Toggle::default().boxed_clone(),
                    )
                    .action(
                        "Icon Themes…",
                        zed_actions::icon_theme_selector::Toggle::default().boxed_clone(),
                    )
                    .action(
                        "Extensions",
                        zed_actions::Extensions::default().boxed_clone(),
                    )
                    .when(ai_enabled, |menu| {
                        menu.separator()
                            .submenu("Panel Layout", move |menu, _window, _cx| {
                                menu.toggleable_entry(
                                    "Classic",
                                    is_editor,
                                    IconPosition::Start,
                                    Some(UseClassicLayout.boxed_clone()),
                                    move |window, cx| {
                                        window.dispatch_action(UseClassicLayout.boxed_clone(), cx);
                                    },
                                )
                                .toggleable_entry(
                                    "Agentic",
                                    is_agent,
                                    IconPosition::Start,
                                    Some(UseAgenticLayout.boxed_clone()),
                                    move |window, cx| {
                                        window.dispatch_action(UseAgenticLayout.boxed_clone(), cx);
                                    },
                                )
                                .when(is_custom, |menu| {
                                    menu.item(
                                        ContextMenuEntry::new("Custom")
                                            .toggleable(IconPosition::Start, true)
                                            .disabled(true),
                                    )
                                })
                            })
                    })
                    .when(is_signed_in, |this| {
                        this.separator()
                            .action("Sign Out", client::SignOut.boxed_clone())
                    })
                })
                .into()
            })
            .anchor(Anchor::TopRight)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn title_bar_selector_width_shrinks_with_viewport_and_scales_at_full_size() {
        let default_rem = px(tokens::BASE_FONT_SIZE);
        assert_eq!(selector_label_width(px(320.), default_rem), px(0.));
        assert_eq!(selector_label_width(px(390.), default_rem), px(15.));
        assert!((selector_label_width(px(1600.), default_rem) - px(200.)).abs() < px(0.01));
        assert!((selector_label_width(px(2000.), px(19.5)) - px(300.)).abs() < px(0.01));
        assert_eq!(selector_label_width(px(390.), px(19.5)), px(0.));
    }

    #[test]
    fn project_selector_gaps_keep_the_disclosure_compact_at_high_zoom() {
        for (rem, leading_gap) in [(13., 6.), (19.5, 9.)] {
            assert!(
                (PROJECT_SELECTOR_ICON_GAP.to_pixels(px(rem)) - px(leading_gap)).abs() < px(0.001)
            );
            assert_eq!(PROJECT_SELECTOR_DISCLOSURE_GAP, px(2.));
        }
    }

    #[test]
    fn search_shortcut_recognizes_only_unmodified_double_shift() {
        let double_shift = gpui::KeyBinding::new("shift shift", workspace::NewWindow, None);
        let single_shift = gpui::KeyBinding::new("shift", workspace::NewWindow, None);
        let another_chord = gpui::KeyBinding::new("shift ctrl-k", workspace::NewWindow, None);

        assert!(is_double_shift(double_shift.keystrokes()));
        assert!(!is_double_shift(single_shift.keystrokes()));
        assert!(!is_double_shift(another_chord.keystrokes()));
    }

    #[test]
    fn active_repository_prefers_its_exact_worktree_over_a_root_opened_inside_it() {
        let repo = Path::new("/projects/second/repo");
        let roots = [
            Path::new("/projects/second/repo/src"),
            Path::new("/projects/first/repo"),
            repo,
            Path::new("/projects/second"),
        ];
        let matching_root = |roots: &[&'static Path]| {
            roots
                .iter()
                .copied()
                .filter_map(|root| {
                    repository_root_priority(PathStyle::Unix, repo, root)
                        .map(|priority| (priority, root))
                })
                .min_by_key(|(priority, _)| *priority)
                .map(|(_, root)| root)
        };
        assert_eq!(matching_root(&roots), Some(repo));
        assert_eq!(matching_root(&roots[..2]), Some(roots[0]));
        assert_eq!(matching_root(&[roots[1], roots[3]]), Some(roots[3]));
        assert_eq!(matching_root(&[roots[1]]), None);
    }

    #[test]
    fn test_foreign_path_style_does_not_use_repository_identity_as_name_anchor() {
        let (common_dir, foreign_path_style) = match PathStyle::local() {
            PathStyle::Unix => (Path::new(r"C:\repos\zed"), PathStyle::Windows),
            PathStyle::Windows => (Path::new("/repos/zed"), PathStyle::Unix),
        };
        let repository_identity_path = repo_identity_path_if_local(common_dir, foreign_path_style);

        assert_eq!(
            linked_worktree_name_anchor(None, repository_identity_path, true),
            None
        );
    }

    #[test]
    fn test_local_path_style_uses_bare_repository_worktree_name() {
        let (repository_identity_path, work_directory_path) = match PathStyle::local() {
            PathStyle::Unix => (
                Path::new("/repos/zed"),
                Path::new("/worktrees/zed/plum-warbler/zed"),
            ),
            PathStyle::Windows => (
                Path::new(r"C:\repos\zed"),
                Path::new(r"C:\worktrees\zed\plum-warbler\zed"),
            ),
        };

        let repository_identity_path =
            repo_identity_path_if_local(repository_identity_path, PathStyle::local());
        let name_anchor_path = linked_worktree_name_anchor(None, repository_identity_path, true);

        assert_eq!(
            name_anchor_path.and_then(|name_anchor_path| {
                linked_worktree_short_name(name_anchor_path, work_directory_path)
            }),
            Some("plum-warbler".into())
        );
    }
}
