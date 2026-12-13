use std::fmt::Display;

use git_ui_core::{notifications::show_error_toast, worktree_picker::WorktreePicker};
use gpui::{
    App, Context, DismissEvent, Entity, EventEmitter, FocusHandle, Focusable, InteractiveElement,
    KeyContext, ModifiersChangedEvent, MouseButton, ParentElement, Rems, Render, Styled,
    Subscription, WeakEntity, Window, actions, rems,
};
use project::git_store::Repository;
use ui::{
    FluentBuilder, ToggleButtonGroup, ToggleButtonGroupStyle, ToggleButtonSimple, Tooltip,
    prelude::*,
};
use workspace::{ModalView, MultiWorkspace, Workspace, pane};

use crate::branch_picker::{
    self, BranchList, CycleBranchFilter, DeleteBranch, ForceDeleteBranch, ShowAllBranches,
    ShowLocalBranches, ShowRemoteBranches,
};
use crate::repository_selector;
use crate::stash_picker::{self, DropStashItem, ShowStashItem, StashList};

actions!(git_picker, [ActivateBranchesTab, ActivateStashTab,]);

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GitPickerTab {
    Branches,
    Stashes,
}

impl Display for GitPickerTab {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let label = match self {
            GitPickerTab::Branches => "Branches",
            GitPickerTab::Stashes => "Stashes",
        };
        write!(f, "{}", label)
    }
}

pub struct GitPicker {
    tab: GitPickerTab,
    workspace: WeakEntity<Workspace>,
    repository: Option<Entity<Repository>>,
    width: Rems,
    branch_list: Option<Entity<BranchList>>,
    stash_list: Option<Entity<StashList>>,
    _subscriptions: Vec<Subscription>,
    popover_style: bool,
}

impl GitPicker {
    pub fn new(
        workspace: WeakEntity<Workspace>,
        repository: Option<Entity<Repository>>,
        initial_tab: GitPickerTab,
        width: Rems,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        Self::new_internal(workspace, repository, initial_tab, width, false, window, cx)
    }

    fn new_internal(
        workspace: WeakEntity<Workspace>,
        repository: Option<Entity<Repository>>,
        initial_tab: GitPickerTab,
        width: Rems,
        popover_style: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let mut this = Self {
            tab: initial_tab,
            workspace,
            repository,
            width,
            branch_list: None,
            stash_list: None,
            _subscriptions: Vec::new(),
            popover_style,
        };

        this.ensure_active_picker(window, cx);
        this
    }

    fn ensure_active_picker(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        match self.tab {
            GitPickerTab::Branches => {
                self.ensure_branch_list(window, cx);
            }
            GitPickerTab::Stashes => {
                self.ensure_stash_list(window, cx);
            }
        }
    }

    fn ensure_branch_list(
        &mut self,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Entity<BranchList> {
        if self.branch_list.is_none() {
            let show_footer = !self.popover_style;
            let branch_list = cx.new(|cx| {
                branch_picker::create_embedded(
                    self.workspace.clone(),
                    self.repository.clone(),
                    self.width,
                    show_footer,
                    window,
                    cx,
                )
            });

            let subscription = cx.subscribe(&branch_list, |this, _, _: &DismissEvent, cx| {
                if this.tab == GitPickerTab::Branches {
                    cx.emit(DismissEvent);
                }
            });

            self._subscriptions.push(subscription);
            self.branch_list = Some(branch_list);
        }
        self.branch_list.clone().unwrap()
    }

    fn ensure_stash_list(
        &mut self,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Entity<StashList> {
        if self.stash_list.is_none() {
            let show_footer = !self.popover_style;
            let stash_list = cx.new(|cx| {
                stash_picker::create_embedded(
                    self.repository.clone(),
                    self.workspace.clone(),
                    self.width,
                    show_footer,
                    window,
                    cx,
                )
            });

            let subscription = cx.subscribe(&stash_list, |this, _, _: &DismissEvent, cx| {
                if this.tab == GitPickerTab::Stashes {
                    cx.emit(DismissEvent);
                }
            });

            self._subscriptions.push(subscription);
            self.stash_list = Some(stash_list);
        }
        self.stash_list.clone().unwrap()
    }

    fn activate_next_tab(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.tab = match self.tab {
            GitPickerTab::Branches => GitPickerTab::Stashes,
            GitPickerTab::Stashes => GitPickerTab::Branches,
        };
        self.ensure_active_picker(window, cx);
        self.focus_active_picker(window, cx);
        cx.notify();
    }

    fn activate_previous_tab(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.tab = match self.tab {
            GitPickerTab::Branches => GitPickerTab::Stashes,
            GitPickerTab::Stashes => GitPickerTab::Branches,
        };
        self.ensure_active_picker(window, cx);
        self.focus_active_picker(window, cx);
        cx.notify();
    }

    fn focus_active_picker(&self, window: &mut Window, cx: &mut App) {
        match self.tab {
            GitPickerTab::Branches => {
                if let Some(branch_list) = &self.branch_list {
                    branch_list.focus_handle(cx).focus(window, cx);
                }
            }
            GitPickerTab::Stashes => {
                if let Some(stash_list) = &self.stash_list {
                    stash_list.focus_handle(cx).focus(window, cx);
                }
            }
        }
    }

    fn render_tab_bar(&self, cx: &mut Context<Self>) -> impl IntoElement {
        let focus_handle = self.focus_handle(cx);
        let branches_focus_handle = focus_handle.clone();
        let stash_focus_handle = focus_handle;
        let mut tab_index = 0;

        h_flex().p_2().pb_0p5().w_full().child(
            ToggleButtonGroup::single_row(
                "git-picker-tabs",
                [
                    ToggleButtonSimple::new(
                        GitPickerTab::Branches.to_string(),
                        cx.listener(|this, _, window, cx| {
                            this.tab = GitPickerTab::Branches;
                            this.ensure_active_picker(window, cx);
                            this.focus_active_picker(window, cx);
                            cx.notify();
                        }),
                    )
                    .tooltip(move |_, cx| {
                        Tooltip::for_action_in(
                            "Toggle Branch Picker",
                            &ActivateBranchesTab,
                            &branches_focus_handle,
                            cx,
                        )
                    }),
                    ToggleButtonSimple::new(
                        GitPickerTab::Stashes.to_string(),
                        cx.listener(|this, _, window, cx| {
                            this.tab = GitPickerTab::Stashes;
                            this.ensure_active_picker(window, cx);
                            this.focus_active_picker(window, cx);
                            cx.notify();
                        }),
                    )
                    .tooltip(move |_, cx| {
                        Tooltip::for_action_in(
                            "Toggle Stash Picker",
                            &ActivateStashTab,
                            &stash_focus_handle,
                            cx,
                        )
                    }),
                ],
            )
            .label_size(LabelSize::Default)
            .style(ToggleButtonGroupStyle::Outlined)
            .tab_index(&mut tab_index)
            .auto_width()
            .selected_index(match self.tab {
                GitPickerTab::Branches => 0,
                GitPickerTab::Stashes => 1,
            }),
        )
    }

    fn render_repository(&self, cx: &mut Context<Self>) -> Option<impl IntoElement> {
        let workspace = self.workspace.upgrade()?;
        let project = workspace.read(cx).project();
        let repository = self.repository.as_ref()?.read(cx);
        let name = repository.display_name();
        let has_multiple_repositories = project.read(cx).repositories(cx).len() > 1;
        let focus_handle = self.focus_handle(cx);
        let repository_focus_handle = focus_handle.clone();
        let repository_path = repository
            .work_directory_abs_path
            .to_string_lossy()
            .into_owned();
        Some(
            h_flex()
                .px_2()
                .pt_2()
                .gap_2()
                .justify_between()
                .w_full()
                .when(has_multiple_repositories, |row| {
                    row.child(
                        Button::new("git-picker-repository", name.clone())
                            .aria_label(format!("Select Git repository, current repository {name}"))
                            .tab_index(0isize)
                            .label_size(LabelSize::Small)
                            .truncate(true)
                            .end_icon(Icon::new(IconName::ChevronDown).size(IconSize::XSmall))
                            .tooltip(move |_, cx| {
                                Tooltip::with_meta_in(
                                    "Select Git Repository",
                                    Some(&zed_actions::git::SelectRepo),
                                    repository_path.clone(),
                                    &repository_focus_handle,
                                    cx,
                                )
                            })
                            .on_click(cx.listener(|this, _, window, cx| {
                                this.open_repository_selector(window, cx);
                            })),
                    )
                })
                .when(!has_multiple_repositories, |row| {
                    row.child(
                        Label::new(name.clone())
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .truncate(),
                    )
                })
                .child(
                    Button::new("git-picker-worktrees", "Worktrees")
                        .tab_index(0isize)
                        .label_size(LabelSize::Small)
                        .tooltip(move |_, cx| {
                            Tooltip::with_meta_in(
                                "Switch or Create a Git Worktree",
                                Some(&zed_actions::git::Worktree),
                                name.clone(),
                                &focus_handle,
                                cx,
                            )
                        })
                        .on_click(cx.listener(|this, _, window, cx| {
                            this.open_worktrees(window, cx);
                        })),
                ),
        )
    }

    fn open_repository_selector(&self, window: &mut Window, cx: &mut Context<Self>) {
        let source = self.workspace.clone();
        let repository = self.repository.clone();
        cx.stop_propagation();
        cx.emit(DismissEvent);
        window.defer(cx, move |window, cx| {
            let Some(source) = source.upgrade() else {
                return;
            };
            let Some(multi) = window.root::<MultiWorkspace>().flatten() else {
                return;
            };
            if multi.read(cx).workspace() != &source {
                return;
            }
            source.update(cx, |workspace, cx| {
                if repository.as_ref().is_some_and(|repository| {
                    !workspace
                        .project()
                        .read(cx)
                        .repositories(cx)
                        .values()
                        .any(|repo| repo == repository)
                }) {
                    show_error_toast(
                        cx.entity(),
                        "select repository",
                        anyhow::anyhow!("The selected Git repository is no longer open"),
                        cx,
                    );
                    return;
                }
                repository_selector::open_for_repository(workspace, repository, window, cx);
            });
        });
    }

    fn open_worktrees(&self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(repository) = self.repository.clone() else {
            return;
        };
        let source = self.workspace.clone();
        cx.stop_propagation();
        cx.emit(DismissEvent);
        window.defer(cx, move |window, cx| {
            let Some(source) = source.upgrade() else {
                return;
            };
            let Some(multi) = window.root::<MultiWorkspace>().flatten() else {
                return;
            };
            if multi.read(cx).workspace() != &source {
                return;
            }
            source.update(cx, |workspace, cx| {
                let project = workspace.project().clone();
                if !project
                    .read(cx)
                    .repositories(cx)
                    .values()
                    .any(|repo| repo == &repository)
                {
                    show_error_toast(
                        cx.entity(),
                        "worktree list",
                        anyhow::anyhow!("The selected Git repository is no longer open"),
                        cx,
                    );
                    return;
                }
                let focused_dock = workspace.focused_dock_position(window, cx);
                let workspace_handle = cx.weak_entity();
                workspace.toggle_modal(window, cx, move |window, cx| {
                    WorktreePicker::new_modal_for_repository(
                        project,
                        workspace_handle,
                        Some(repository),
                        focused_dock,
                        window,
                        cx,
                    )
                });
            });
        });
    }

    fn render_active_picker(
        &mut self,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> impl IntoElement {
        match self.tab {
            GitPickerTab::Branches => {
                let branch_list = self.ensure_branch_list(window, cx);
                branch_list.into_any_element()
            }
            GitPickerTab::Stashes => {
                let stash_list = self.ensure_stash_list(window, cx);
                stash_list.into_any_element()
            }
        }
    }

    fn handle_modifiers_changed(
        &mut self,
        ev: &ModifiersChangedEvent,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        match self.tab {
            GitPickerTab::Branches => {
                if let Some(branch_list) = &self.branch_list {
                    branch_list.update(cx, |list, cx| {
                        list.handle_modifiers_changed(ev, window, cx);
                    });
                }
            }
            GitPickerTab::Stashes => {
                if let Some(stash_list) = &self.stash_list {
                    stash_list.update(cx, |list, cx| {
                        list.handle_modifiers_changed(ev, window, cx);
                    });
                }
            }
        }
    }

    fn handle_delete_branch(
        &mut self,
        _: &DeleteBranch,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(branch_list) = &self.branch_list {
            branch_list.update(cx, |list, cx| {
                list.handle_delete(&DeleteBranch, window, cx);
            });
        }
    }

    fn handle_force_delete_branch(
        &mut self,
        _: &ForceDeleteBranch,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(branch_list) = &self.branch_list {
            branch_list.update(cx, |list, cx| {
                list.handle_force_delete(&ForceDeleteBranch, window, cx);
            });
        }
    }

    fn set_active_branch_filter(
        &mut self,
        branch_filter: branch_picker::BranchFilter,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(branch_list) = &self.branch_list {
            branch_list.update(cx, |list, cx| {
                list.set_branch_filter(branch_filter, window, cx);
            });
        }
    }

    fn handle_show_all_branches(
        &mut self,
        _: &ShowAllBranches,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.set_active_branch_filter(branch_picker::BranchFilter::All, window, cx);
    }

    fn handle_show_local_branches(
        &mut self,
        _: &ShowLocalBranches,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.set_active_branch_filter(branch_picker::BranchFilter::Local, window, cx);
    }

    fn handle_show_remote_branches(
        &mut self,
        _: &ShowRemoteBranches,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.set_active_branch_filter(branch_picker::BranchFilter::Remote, window, cx);
    }

    fn handle_cycle_branch_filter(
        &mut self,
        _: &CycleBranchFilter,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(branch_list) = &self.branch_list {
            branch_list.update(cx, |list, cx| {
                list.cycle_branch_filter(window, cx);
            });
        }
    }

    fn handle_drop_stash(
        &mut self,
        _: &DropStashItem,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(stash_list) = &self.stash_list {
            stash_list.update(cx, |list, cx| {
                list.handle_drop_stash(&DropStashItem, window, cx);
            });
        }
    }

    fn handle_show_stash(
        &mut self,
        _: &ShowStashItem,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(stash_list) = &self.stash_list {
            stash_list.update(cx, |list, cx| {
                list.handle_show_stash(&ShowStashItem, window, cx);
            });
        }
    }
}

impl ModalView for GitPicker {}
impl EventEmitter<DismissEvent> for GitPicker {}

impl Focusable for GitPicker {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        match self.tab {
            GitPickerTab::Branches => {
                if let Some(branch_list) = &self.branch_list {
                    return branch_list.focus_handle(cx);
                }
            }
            GitPickerTab::Stashes => {
                if let Some(stash_list) = &self.stash_list {
                    return stash_list.focus_handle(cx);
                }
            }
        }
        cx.focus_handle()
    }
}

impl Render for GitPicker {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        v_flex()
            .occlude()
            .w(self.width)
            .elevation_3(cx)
            .overflow_hidden()
            .when(self.popover_style, |el| {
                el.on_mouse_down_out(cx.listener(|this, _, _, cx| {
                    if this
                        .branch_list
                        .as_ref()
                        .is_some_and(|branch_list| branch_list.read(cx).branch_filter_menu_open(cx))
                    {
                        return;
                    }
                    cx.emit(DismissEvent);
                }))
            })
            .key_context({
                let mut key_context = KeyContext::new_with_defaults();
                key_context.add("Pane");
                key_context.add("GitPicker");
                match self.tab {
                    GitPickerTab::Branches => key_context.add("GitBranchSelector"),
                    GitPickerTab::Stashes => key_context.add("StashList"),
                }
                key_context
            })
            .on_mouse_down(MouseButton::Left, |_, _, cx| {
                cx.stop_propagation();
            })
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| {
                cx.emit(DismissEvent);
            }))
            .on_action(
                cx.listener(|this, _: &zed_actions::git::SelectRepo, window, cx| {
                    this.open_repository_selector(window, cx);
                }),
            )
            .on_action(
                cx.listener(|this, _: &zed_actions::git::Worktree, window, cx| {
                    this.open_worktrees(window, cx);
                }),
            )
            .on_action(cx.listener(|this, _: &pane::ActivateNextItem, window, cx| {
                this.activate_next_tab(window, cx);
            }))
            .on_action(
                cx.listener(|this, _: &pane::ActivatePreviousItem, window, cx| {
                    this.activate_previous_tab(window, cx);
                }),
            )
            .on_action(cx.listener(|this, _: &ActivateBranchesTab, window, cx| {
                this.tab = GitPickerTab::Branches;
                this.ensure_active_picker(window, cx);
                this.focus_active_picker(window, cx);
                cx.notify();
            }))
            .on_action(cx.listener(|this, _: &ActivateStashTab, window, cx| {
                this.tab = GitPickerTab::Stashes;
                this.ensure_active_picker(window, cx);
                this.focus_active_picker(window, cx);
                cx.notify();
            }))
            .on_modifiers_changed(cx.listener(Self::handle_modifiers_changed))
            .when(self.tab == GitPickerTab::Branches, |el| {
                el.on_action(cx.listener(Self::handle_delete_branch))
                    .on_action(cx.listener(Self::handle_force_delete_branch))
                    .on_action(cx.listener(Self::handle_show_all_branches))
                    .on_action(cx.listener(Self::handle_show_local_branches))
                    .on_action(cx.listener(Self::handle_show_remote_branches))
                    .on_action(cx.listener(Self::handle_cycle_branch_filter))
            })
            .when(self.tab == GitPickerTab::Stashes, |el| {
                el.on_action(cx.listener(Self::handle_drop_stash))
                    .on_action(cx.listener(Self::handle_show_stash))
            })
            .children(self.render_repository(cx))
            .child(self.render_tab_bar(cx))
            .child(self.render_active_picker(window, cx))
    }
}

pub fn open_branches(
    workspace: &mut Workspace,
    _: &zed_actions::git::Branch,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    open_with_tab(workspace, GitPickerTab::Branches, window, cx);
}

pub fn open_stash(
    workspace: &mut Workspace,
    _: &zed_actions::git::ViewStash,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    open_with_tab(workspace, GitPickerTab::Stashes, window, cx);
}

fn open_with_tab(
    workspace: &mut Workspace,
    tab: GitPickerTab,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let workspace_handle = workspace.weak_handle();
    let repository = workspace.project().read(cx).active_repository(cx);

    workspace.toggle_modal(window, cx, |window, cx| {
        GitPicker::new(workspace_handle, repository, tab, rems(34.), window, cx)
    })
}

pub fn popover(
    workspace: WeakEntity<Workspace>,
    repository: Option<Entity<Repository>>,
    initial_tab: GitPickerTab,
    width: Rems,
    window: &mut Window,
    cx: &mut App,
) -> Entity<GitPicker> {
    cx.new(|cx| {
        let picker =
            GitPicker::new_internal(workspace, repository, initial_tab, width, true, window, cx);
        picker.focus_handle(cx).focus(window, cx);
        picker
    })
}

pub fn register(workspace: &mut Workspace) {
    workspace.register_action(|workspace, _: &zed_actions::git::Branch, window, cx| {
        open_with_tab(workspace, GitPickerTab::Branches, window, cx);
    });
    workspace.register_action(|workspace, _: &zed_actions::git::Switch, window, cx| {
        open_with_tab(workspace, GitPickerTab::Branches, window, cx);
    });
    workspace.register_action(
        |workspace, _: &zed_actions::git::CheckoutBranch, window, cx| {
            open_with_tab(workspace, GitPickerTab::Branches, window, cx);
        },
    );
    workspace.register_action(|workspace, _: &zed_actions::git::ViewStash, window, cx| {
        open_with_tab(workspace, GitPickerTab::Stashes, window, cx);
    });
}

#[cfg(test)]
mod tests {
    use std::{path::PathBuf, sync::Arc};

    use gpui::TestAppContext;
    use project::{FakeFs, Project};
    use serde_json::json;
    use settings::SettingsStore;
    use util::path;

    use super::*;

    #[gpui::test]
    async fn test_branch_popup_repository_selection_survives_refresh(cx: &mut TestAppContext) {
        use crate::repository_selector::RepositorySelector;

        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            let settings = SettingsStore::test(cx);
            cx.set_global(settings);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            crate::init(cx);
            <dyn fs::Fs>::set_global(fs.clone(), cx);
        });
        let roots = [path!("/checkouts/b/repo"), path!("/checkouts/c/repo")].map(PathBuf::from);
        let earlier_root = PathBuf::from(path!("/checkouts/a/repo"));
        for root in roots.iter().chain(std::iter::once(&earlier_root)) {
            let marker = root.join(".git");
            fs.insert_tree(root, json!({".git": {}})).await;
            fs.set_head_for_repo(&marker, &[], "0123456789012345678901234567890123456789");
            fs.set_branch_name(&marker, Some("main"));
        }

        let project = Project::test(fs, roots.each_ref().map(PathBuf::as_path), cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [first, second] = project.read_with(cx, |project, cx| {
            roots.each_ref().map(|root| {
                project
                    .repositories(cx)
                    .values()
                    .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == root.as_path())
                    .unwrap()
                    .clone()
            })
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let source = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let return_focus = source.update_in(cx, |workspace, window, cx| {
            let focus = workspace.active_pane().read(cx).focus_handle(cx);
            focus.focus(window, cx);
            focus
        });
        let assert_active = |expected: &Entity<Repository>, cx: &mut gpui::VisualTestContext| {
            project.read_with(cx, |project, cx| {
                assert_eq!(project.active_repository(cx).as_ref(), Some(expected));
            });
        };
        let open_selector = |cx: &mut gpui::VisualTestContext| {
            cx.dispatch_action(zed_actions::git::SelectRepo);
            cx.run_until_parked();
            source.read_with(cx, |workspace, cx| {
                workspace.active_modal::<RepositorySelector>(cx).unwrap()
            })
        };

        // The popup still shows the first repository after the active repository changes.
        first.update(cx, |repo, cx| repo.set_as_active_repository(cx));
        cx.dispatch_action(zed_actions::git::Branch);
        cx.run_until_parked();
        second.update(cx, |repo, cx| repo.set_as_active_repository(cx));
        open_selector(cx);
        cx.dispatch_action(menu::Confirm);
        cx.run_until_parked();
        assert_active(&first, cx);
        cx.update(|window, _| assert!(return_focus.is_focused(window)));

        open_selector(cx);
        cx.dispatch_action(menu::SelectNext);
        let _earlier = project
            .update(cx, |project, cx| {
                project.create_worktree(&earlier_root, true, cx)
            })
            .await
            .unwrap();
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert_eq!(project.repositories(cx).len(), 3)
        });
        cx.dispatch_action(menu::Confirm);
        cx.run_until_parked();
        assert_active(&second, cx);

        // A removed selection cannot confirm the source repository or its neighbor.
        first.update(cx, |repo, cx| repo.set_as_active_repository(cx));
        let selector = open_selector(cx);
        cx.dispatch_action(menu::SelectNext);
        project.update(cx, |project, cx| {
            project.remove_worktree_for_main_worktree_path(&roots[1], cx);
        });
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert_eq!(project.repositories(cx).len(), 2)
        });
        cx.dispatch_action(menu::Confirm);
        cx.run_until_parked();
        assert_active(&first, cx);
        source.read_with(cx, |workspace, cx| {
            assert_eq!(
                workspace.active_modal::<RepositorySelector>(cx),
                Some(selector)
            );
        });
        cx.dispatch_action(menu::Cancel);
        cx.run_until_parked();
        cx.update(|window, _| assert!(return_focus.is_focused(window)));
    }

    #[gpui::test]
    async fn test_branch_popup_worktrees_keeps_the_displayed_repository(cx: &mut TestAppContext) {
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            let settings = SettingsStore::test(cx);
            cx.set_global(settings);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            crate::init(cx);
            <dyn fs::Fs>::set_global(fs.clone(), cx);
        });
        let roots = [path!("/checkouts/a/repo"), path!("/checkouts/b/repo")].map(PathBuf::from);
        let targets = roots.each_ref().map(|root| root.with_file_name("topic"));
        let sha = "0123456789012345678901234567890123456789";
        for (root, target) in roots.iter().zip(&targets) {
            let marker = root.join(".git");
            fs.insert_tree(root, json!({".git": {}})).await;
            fs.set_head_for_repo(&marker, &[], sha);
            fs.set_branch_name(&marker, Some("main"));
            fs.add_linked_worktree_for_repo(
                &marker,
                false,
                git::repository::Worktree {
                    path: target.clone(),
                    ref_name: Some("refs/heads/topic".into()),
                    sha: sha.into(),
                    is_main: false,
                    is_bare: false,
                },
            )
            .await;
        }
        let project = Project::test(fs, roots.each_ref().map(PathBuf::as_path), cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [first, second] = project.read_with(cx, |project, cx| {
            roots.each_ref().map(|root| {
                project
                    .repositories(cx)
                    .values()
                    .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == root.as_path())
                    .unwrap()
                    .clone()
            })
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let source = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let return_focus = source.update_in(cx, |workspace, window, cx| {
            let focus = workspace.active_pane().read(cx).focus_handle(cx);
            focus.focus(window, cx);
            focus
        });

        let open_worktrees = |cx: &mut gpui::VisualTestContext| {
            first.update(cx, |repo, cx| repo.set_as_active_repository(cx));
            cx.dispatch_action(zed_actions::git::Branch);
            cx.run_until_parked();
            source.read_with(cx, |workspace, cx| {
                let git = workspace.active_modal::<GitPicker>(cx).unwrap();
                assert_eq!(git.read(cx).repository.as_ref(), Some(&first));
            });

            second.update(cx, |repo, cx| repo.set_as_active_repository(cx));
            cx.dispatch_action(zed_actions::git::Worktree);
            cx.run_until_parked();
            assert!(source.read_with(cx, |workspace, cx| {
                workspace.active_modal::<WorktreePicker>(cx).is_some()
            }));
        };

        open_worktrees(cx);
        cx.dispatch_action(menu::Cancel);
        cx.run_until_parked();
        cx.update(|window, _| assert!(return_focus.is_focused(window)));

        open_worktrees(cx);
        cx.simulate_input("topic");
        cx.dispatch_action(menu::Confirm);
        cx.run_until_parked();
        multi.read_with(cx, |multi, cx| {
            let workspace = multi.workspace().read(cx);
            let opened = workspace.root_paths(cx);
            assert_eq!(opened.len(), 2);
            assert!(opened.contains(&Arc::from(targets[0].as_path())));
            assert!(opened.contains(&Arc::from(roots[1].as_path())));
            assert!(!opened.contains(&Arc::from(targets[1].as_path())));
        });
    }
}
