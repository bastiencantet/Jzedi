use std::path::{Path, PathBuf};
use std::sync::Arc;

use anyhow::Context as _;
use collections::HashSet;
use fuzzy::StringMatchCandidate;
use git::repository::Worktree as GitWorktree;
use gpui::{
    Action, AnyElement, App, Context, DismissEvent, ElementId, Entity, EventEmitter, FocusHandle,
    Focusable, InteractiveElement, IntoElement, Modifiers, ModifiersChangedEvent, ParentElement,
    PromptLevel, Render, SharedString, Styled, Subscription, Task, TaskExt, WeakEntity, Window,
    actions,
};
use picker::{Picker, PickerDelegate, PickerEditorPosition};
use project::{
    Project,
    git_store::{Repository, RepositoryEvent},
    repo_identity_path_if_local,
};
use remote::same_remote_connection_identity;
use ui::{
    Button, CommonAnimationExt as _, Divider, HighlightedLabel, IconButton, KeyBinding, ListItem,
    ListItemSpacing, ListSubHeader, Tooltip,
    islands::{tokens, toolbar},
    prelude::*,
};
use util::{
    ResultExt as _,
    paths::{PathExt, is_absolute},
};
use workspace::{
    ModalView, MultiWorkspace, RemovalIntent, Workspace, dock::DockPosition,
    notifications::DetachAndPromptErr,
};

use crate::notifications::show_error_toast;
use crate::worktree_service::{RemoteBranchName, WorktreeCreateTarget, worktree_create_targets};
use zed_actions::{
    CreateWorktree, NewWorktreeBranchTarget, OpenWorktreeSetupTasks, SwitchWorktree,
};

actions!(
    worktree_picker,
    [
        /// Deletes the selected git worktree.
        DeleteWorktree,
        /// Force deletes the selected git worktree.
        ForceDeleteWorktree
    ]
);

pub struct WorktreePicker {
    picker: Entity<Picker<WorktreePickerDelegate>>,
    focus_handle: FocusHandle,
    _subscriptions: Vec<Subscription>,
}

enum WorktreePickerScope {
    Project,
    Repository(Option<Entity<Repository>>),
}

impl WorktreePicker {
    pub fn new(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let focused_dock = workspace
            .upgrade()
            .and_then(|workspace| workspace.read(cx).focused_dock_position(window, cx));
        Self::new_inner(
            project,
            workspace,
            WorktreePickerScope::Project,
            focused_dock,
            false,
            window,
            cx,
        )
    }

    pub fn open_for_repository(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        repository: Entity<Repository>,
        window: &mut Window,
        cx: &mut App,
    ) -> Option<Entity<Self>> {
        let source = workspace.upgrade()?;
        let source = source.read(cx);
        if source.project() != &project
            || !project
                .read(cx)
                .repositories(cx)
                .values()
                .any(|repo| repo == &repository)
        {
            return None;
        }
        let focused_dock = source.focused_dock_position(window, cx);
        Some(cx.new(|cx| {
            Self::new_inner(
                project,
                workspace,
                WorktreePickerScope::Repository(Some(repository)),
                focused_dock,
                false,
                window,
                cx,
            )
        }))
    }

    pub fn new_modal(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        focused_dock: Option<DockPosition>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        Self::new_inner(
            project,
            workspace,
            WorktreePickerScope::Project,
            focused_dock,
            true,
            window,
            cx,
        )
    }

    pub fn new_modal_for_repository(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        repository: Option<Entity<Repository>>,
        focused_dock: Option<DockPosition>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        Self::new_inner(
            project,
            workspace,
            WorktreePickerScope::Repository(repository),
            focused_dock,
            true,
            window,
            cx,
        )
    }

    fn new_inner(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        scope: WorktreePickerScope,
        focused_dock: Option<DockPosition>,
        show_footer: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let project_ref = project.read(cx);
        let (repository, creation_repository) = match scope {
            WorktreePickerScope::Project => (project_ref.active_repository(cx), None),
            WorktreePickerScope::Repository(repository) => (repository.clone(), repository),
        };

        let mut active_worktree_paths: HashSet<PathBuf> = project_ref
            .visible_worktrees(cx)
            .map(|wt| wt.read(cx).abs_path().to_path_buf())
            .collect();

        let project_worktree_paths = active_worktree_paths.clone();

        let has_multiple_repositories =
            creation_repository.is_none() && project_ref.repositories(cx).len() > 1;
        if let Some(repository) = &repository {
            active_worktree_paths.insert(repository.read(cx).work_directory_abs_path.to_path_buf());
        }
        let repository_identity_path = repository.as_ref().and_then(|repository| {
            let repository = repository.read(cx);
            repo_identity_path_if_local(&repository.common_dir_abs_path, repository.path_style)
                .map(Path::to_path_buf)
        });

        let current_branch_name = repository.as_ref().and_then(|repo| {
            repo.read(cx)
                .branch
                .as_ref()
                .map(|branch| branch.name().to_string())
        });

        let all_worktrees_request = repository
            .clone()
            .map(|repository| repository.update(cx, |repository, _| repository.worktrees()));

        let default_branch_request = repository.clone().map(|repository| {
            repository.update(cx, |repository, _| repository.default_branch(true))
        });

        let initial_matches = vec![WorktreeEntry::CreateFromCurrentBranch];

        let delegate = WorktreePickerDelegate {
            matches: initial_matches,
            all_worktrees: Vec::new(),
            worktree_list_generation: 0,
            repository_identity_path,
            project_worktree_paths,
            selected_index: 0,
            matches_query: String::new(),
            selection_invalidated: false,
            repository: repository.clone(),
            creation_repository,
            project,
            workspace,
            focused_dock,
            current_branch_name,
            default_branch: None,
            has_multiple_repositories,
            focus_handle: cx.focus_handle(),
            show_footer,
            modifiers: Modifiers::default(),
            active_worktree_paths,
            hovered_delete_index: None,
            deleting_worktree_paths: HashSet::default(),
        };

        let picker = cx.new(|cx| {
            Picker::list(delegate, window, cx)
                .list_measure_all()
                .show_scrollbar(true)
                .embedded()
        });

        let picker_focus_handle = picker.focus_handle(cx);
        picker.update(cx, |picker, _| {
            picker.delegate.focus_handle = picker_focus_handle;
        });

        let mut subscriptions = Vec::new();

        {
            let picker_handle = picker.downgrade();
            cx.spawn_in(window, async move |_this, cx| {
                if let Some(request) = all_worktrees_request
                    && let Some(worktrees) =
                        request.await.log_err().and_then(|result| result.log_err())
                {
                    picker_handle.update_in(cx, |picker, window, cx| {
                        if picker.delegate.accept_worktree_list(0, worktrees) {
                            picker.delegate.refresh_project_worktree_paths(window, cx);
                            picker.refresh(window, cx);
                        }
                    })?;
                }

                if let Some(request) = default_branch_request
                    && let Some(default_branch) = request.await.ok().and_then(Result::ok).flatten()
                {
                    picker_handle.update_in(cx, |picker, window, cx| {
                        picker.delegate.default_branch = RemoteBranchName::parse(&default_branch);
                        picker.refresh(window, cx);
                    })?;
                }

                anyhow::Ok(())
            })
            .detach_and_log_err(cx);
        }

        if let Some(repo) = &repository {
            let picker_entity = picker.downgrade();
            subscriptions.push(cx.subscribe_in(
                repo,
                window,
                move |_this, repo, event: &RepositoryEvent, window, cx| {
                    if matches!(
                        event,
                        RepositoryEvent::GitWorktreeListChanged | RepositoryEvent::HeadChanged
                    ) {
                        let branch = repo
                            .read(cx)
                            .branch
                            .as_ref()
                            .map(|branch| branch.name().to_owned());
                        let Ok(generation) = picker_entity.update(cx, |picker, _| {
                            picker.delegate.current_branch_name = branch;
                            picker.delegate.worktree_list_generation += 1;
                            picker.delegate.worktree_list_generation
                        }) else {
                            return;
                        };
                        let worktrees_request = repo.update(cx, |repo, _| repo.worktrees());
                        let picker = picker_entity.clone();
                        cx.spawn_in(window, async move |_, cx| {
                            let worktrees = worktrees_request.await??;
                            picker.update_in(cx, |picker, window, cx| {
                                if picker.delegate.accept_worktree_list(generation, worktrees) {
                                    picker.delegate.refresh_project_worktree_paths(window, cx);
                                    picker.refresh(window, cx);
                                }
                            })?;
                            anyhow::Ok(())
                        })
                        .detach_and_log_err(cx);
                    }
                },
            ));
        }

        subscriptions.push(cx.subscribe(&picker, |_, _, _, cx| {
            cx.emit(DismissEvent);
        }));

        Self {
            focus_handle: picker.focus_handle(cx),
            picker,
            _subscriptions: subscriptions,
        }
    }

    fn handle_modifiers_changed(
        &mut self,
        ev: &ModifiersChangedEvent,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.picker.update(cx, |picker, cx| {
            picker.delegate.modifiers = ev.modifiers;
            cx.notify();
        });
    }
}

impl Focusable for WorktreePicker {
    fn focus_handle(&self, _cx: &App) -> FocusHandle {
        self.focus_handle.clone()
    }
}

impl ModalView for WorktreePicker {}
impl EventEmitter<DismissEvent> for WorktreePicker {}

impl Render for WorktreePicker {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        v_flex()
            .key_context("WorktreePicker")
            .elevation_3(cx)
            .child(self.picker.clone())
            .on_modifiers_changed(cx.listener(Self::handle_modifiers_changed))
            .on_mouse_down_out(cx.listener(|_, _, _, cx| {
                cx.emit(DismissEvent);
            }))
            .on_action(cx.listener(|_, _: &OpenWorktreeSetupTasks, _, cx| {
                cx.emit(DismissEvent);
                cx.propagate();
            }))
            .on_action(cx.listener(|this, _: &DeleteWorktree, window, cx| {
                this.picker.update(cx, |picker, cx| {
                    if !picker.delegate.selection_invalidated {
                        let ix = picker.delegate.selected_index;
                        picker.delegate.delete_worktree(ix, false, window, cx);
                    }
                });
            }))
            .on_action(cx.listener(|this, _: &ForceDeleteWorktree, window, cx| {
                this.picker.update(cx, |picker, cx| {
                    if !picker.delegate.selection_invalidated {
                        let ix = picker.delegate.selected_index;
                        picker.delegate.delete_worktree(ix, true, window, cx);
                    }
                });
            }))
    }
}

#[derive(Clone)]
enum WorktreeEntry {
    CreateFromCurrentBranch,
    CreateFromDefaultBranch {
        default_branch: RemoteBranchName,
    },
    Separator,
    SectionHeader(SharedString),
    Worktree {
        worktree: GitWorktree,
        positions: Vec<usize>,
    },
    CreateNamed {
        name: String,
        from_branch: Option<RemoteBranchName>,
        disabled_reason: Option<String>,
    },
}

struct WorktreePickerDelegate {
    matches: Vec<WorktreeEntry>,
    all_worktrees: Vec<GitWorktree>,
    worktree_list_generation: u64,
    repository_identity_path: Option<PathBuf>,
    project_worktree_paths: HashSet<PathBuf>,
    active_worktree_paths: HashSet<PathBuf>,
    selected_index: usize,
    matches_query: String,
    selection_invalidated: bool,
    repository: Option<Entity<Repository>>,
    creation_repository: Option<Entity<Repository>>,
    project: Entity<Project>,
    workspace: WeakEntity<Workspace>,
    focused_dock: Option<DockPosition>,
    current_branch_name: Option<String>,
    default_branch: Option<RemoteBranchName>,
    has_multiple_repositories: bool,
    focus_handle: FocusHandle,
    show_footer: bool,
    modifiers: Modifiers,
    hovered_delete_index: Option<usize>,
    deleting_worktree_paths: HashSet<PathBuf>,
}

fn worktree_name_anchor<'a>(
    worktrees: &'a [GitWorktree],
    repository_identity_path: Option<&'a Path>,
) -> Option<&'a Path> {
    worktrees
        .iter()
        .find(|worktree| worktree.is_main)
        .map(|worktree| worktree.path.as_path())
        .or(repository_identity_path)
}

fn remove_worktree_command(path: &Path, force: bool) -> String {
    if force {
        format!("worktree remove --force {}", path.display())
    } else {
        format!("worktree remove {}", path.display())
    }
}

struct WorktreeRemoveForceDeletePrompt {
    required_error_substrings: &'static [&'static str],
    message: fn(&str) -> String,
}

impl WorktreeRemoveForceDeletePrompt {
    fn matches(&self, normalized_error_message: &str) -> bool {
        self.required_error_substrings
            .iter()
            .all(|substring| normalized_error_message.contains(substring))
    }
}

const WORKTREE_REMOVE_FORCE_DELETE_PROMPTS: &[WorktreeRemoveForceDeletePrompt] =
    &[WorktreeRemoveForceDeletePrompt {
        required_error_substrings: &[
            "contains modified or untracked files",
            "use --force to delete it",
        ],
        message: dirty_worktree_force_delete_prompt,
    }];

fn dirty_worktree_force_delete_prompt(display_name: &str) -> String {
    format!("Worktree \"{display_name}\" contains modified or untracked files. Force delete it?")
}

fn force_delete_prompt_for_worktree_remove_error(
    error: &anyhow::Error,
    display_name: &str,
) -> Option<String> {
    let normalized_error_message = error.to_string().to_lowercase();
    WORKTREE_REMOVE_FORCE_DELETE_PROMPTS
        .iter()
        .find(|prompt| prompt.matches(&normalized_error_message))
        .map(|prompt| (prompt.message)(display_name))
}

struct DeleteWorktreeTooltip {
    picker: WeakEntity<Picker<WorktreePickerDelegate>>,
    focus_handle: FocusHandle,
    delete_index: usize,
    _subscription: Subscription,
}

impl DeleteWorktreeTooltip {
    fn new(
        picker: Entity<Picker<WorktreePickerDelegate>>,
        focus_handle: FocusHandle,
        delete_index: usize,
        cx: &mut Context<Self>,
    ) -> Self {
        let subscription = cx.observe(&picker, |_, _, cx| cx.notify());
        Self {
            picker: picker.downgrade(),
            focus_handle,
            delete_index,
            _subscription: subscription,
        }
    }
}

impl Render for DeleteWorktreeTooltip {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let force_delete = self
            .picker
            .read_with(cx, |picker, _| {
                picker
                    .delegate
                    .is_force_delete_hovering_index(self.delete_index)
            })
            .unwrap_or(false);

        if force_delete {
            Tooltip::for_action_in(
                "Force Delete Worktree",
                &ForceDeleteWorktree,
                &self.focus_handle,
                cx,
            )
            .into_any_element()
        } else {
            Tooltip::with_meta_in(
                "Delete Worktree",
                Some(&DeleteWorktree),
                "Hold alt to force delete",
                &self.focus_handle,
                cx,
            )
            .into_any_element()
        }
    }
}

impl WorktreePickerDelegate {
    fn worktree_name_anchor(&self) -> Option<&Path> {
        worktree_name_anchor(
            &self.all_worktrees,
            self.repository_identity_path.as_deref(),
        )
    }

    fn build_fixed_entries(&self) -> Vec<WorktreeEntry> {
        worktree_create_targets(
            self.has_multiple_repositories,
            self.default_branch.clone(),
            self.current_branch_name.as_deref(),
        )
        .into_iter()
        .map(|target| match target {
            WorktreeCreateTarget::CurrentBranch => WorktreeEntry::CreateFromCurrentBranch,
            WorktreeCreateTarget::DefaultBranch(default_branch) => {
                WorktreeEntry::CreateFromDefaultBranch { default_branch }
            }
        })
        .collect()
    }

    fn accept_worktree_list(&mut self, generation: u64, worktrees: Vec<GitWorktree>) -> bool {
        if self.worktree_list_generation != generation {
            return false;
        }
        self.all_worktrees = worktrees
            .into_iter()
            .filter(|worktree| !worktree.is_bare)
            .collect();
        true
    }

    fn all_repo_worktrees(&self) -> &[GitWorktree] {
        &self.all_worktrees
    }

    fn creation_blocked_reason(&self, cx: &App) -> Option<SharedString> {
        let project = self.project.read(cx);
        if project.is_via_collab() {
            Some("Worktree creation is not supported in collaborative projects".into())
        } else if project.repositories(cx).is_empty() {
            Some("Requires a Git repository in the project".into())
        } else {
            None
        }
    }

    fn create_worktree(
        &self,
        action: CreateWorktree,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        if let Some(workspace) = self.workspace.upgrade() {
            workspace.update(cx, |workspace, cx| {
                crate::worktree_service::handle_create_worktree_for_repository(
                    workspace,
                    &action,
                    self.creation_repository.clone(),
                    window,
                    self.focused_dock,
                    cx,
                );
            });
        }
    }

    fn can_delete_worktree(&self, worktree: &GitWorktree, window: &Window, cx: &App) -> bool {
        !worktree.is_main
            && !self.active_worktree_paths.contains(&worktree.path)
            && !self
                .project_worktree_paths
                .iter()
                .any(|path| path.starts_with(&worktree.path))
            && !self.is_worktree_open(&worktree.path, window, cx)
    }

    fn is_worktree_open(&self, path: &Path, window: &Window, cx: &App) -> bool {
        let Some(workspace) = self.workspace.upgrade() else {
            return true;
        };
        let project = self.project.read(cx);
        let host = project.remote_connection_options(cx);
        let includes_path = |workspace: &Entity<Workspace>| {
            let workspace = workspace.read(cx);
            let candidate = workspace.project().read(cx);
            let path_style = candidate.path_style(cx);
            !candidate.is_via_collab()
                && same_remote_connection_identity(
                    host.as_ref(),
                    candidate.remote_connection_options(cx).as_ref(),
                )
                && (candidate.visible_worktrees(cx).any(|worktree| {
                    path_style
                        .strip_prefix(&worktree.read(cx).abs_path(), path)
                        .is_some()
                }) || workspace
                    .items(cx)
                    .filter_map(|item| item.project_path(cx))
                    .filter_map(|project_path| candidate.absolute_path(&project_path, cx))
                    .any(|opened_path| path_style.strip_prefix(&opened_path, path).is_some()))
        };

        window
            .root::<MultiWorkspace>()
            .flatten()
            .is_some_and(|multi_workspace| multi_workspace.read(cx).workspaces().any(includes_path))
            || workspace
                .read(cx)
                .app_state()
                .workspace_store
                .read(cx)
                .workspaces()
                .filter_map(WeakEntity::upgrade)
                .any(|workspace| includes_path(&workspace))
    }

    fn refresh_project_worktree_paths(&mut self, window: &mut Window, cx: &mut App) {
        let mut paths = self.active_worktree_paths.clone();

        if let Some(multi_workspace) = window.root::<MultiWorkspace>().flatten()
            && let Some(workspace) = self.workspace.upgrade()
        {
            let group_key = workspace.read(cx).project_group_key(cx);
            for group_workspace in multi_workspace
                .read(cx)
                .workspaces_for_project_group(&group_key, cx)
            {
                for worktree in group_workspace
                    .read(cx)
                    .project()
                    .read(cx)
                    .visible_worktrees(cx)
                {
                    paths.insert(worktree.read(cx).abs_path().to_path_buf());
                }
            }
        }

        self.project_worktree_paths = paths;
    }

    fn is_force_delete_hovering_index(&self, index: usize) -> bool {
        self.modifiers.alt && self.hovered_delete_index == Some(index)
    }

    fn delete_worktree(
        &mut self,
        ix: usize,
        force: bool,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        let Some(entry) = self.matches.get(ix) else {
            return;
        };
        let WorktreeEntry::Worktree { worktree, .. } = entry else {
            return;
        };
        if !self.can_delete_worktree(worktree, window, cx)
            || self.deleting_worktree_paths.contains(&worktree.path)
        {
            return;
        }

        let Some(repo) = self.repository.clone() else {
            return;
        };
        let path = worktree.path.clone();
        let display_name = worktree.directory_name(self.worktree_name_anchor());
        let workspace = self.workspace.clone();

        self.deleting_worktree_paths.insert(path.clone());
        if self.hovered_delete_index == Some(ix) {
            self.hovered_delete_index = None;
        }
        cx.notify();

        cx.spawn_in(window, async move |picker, cx| {
            let initial_result = match repo
                .update(cx, |repo, _| repo.remove_worktree(path.clone(), force))
                .await
            {
                Ok(result) => result,
                Err(error) => {
                    picker.update_in(cx, |picker, _window, cx| {
                        if picker.delegate.deleting_worktree_paths.remove(&path) {
                            cx.notify();
                        }
                    })?;
                    return Err(error.into());
                }
            };

            let (result, attempted_force) = match initial_result {
                Ok(()) => (Ok(()), force),
                Err(error) => {
                    log::error!("Failed to remove worktree: {}", error);

                    let force_delete_prompt = (!force)
                        .then(|| {
                            force_delete_prompt_for_worktree_remove_error(&error, &display_name)
                        })
                        .flatten();

                    if let Some(prompt_message) = force_delete_prompt {
                        picker.update_in(cx, |picker, _window, cx| {
                            if picker.delegate.deleting_worktree_paths.remove(&path) {
                                cx.notify();
                            }
                        })?;

                        let answer = cx.update(|window, cx| {
                            window.prompt(
                                PromptLevel::Warning,
                                &prompt_message,
                                None,
                                &["Force Delete", "Cancel"],
                                cx,
                            )
                        })?;

                        if answer.await != Ok(0) {
                            return Ok(());
                        }

                        let should_retry = picker.update_in(cx, |picker, window, cx| {
                            let can_delete = picker
                                .delegate
                                .all_worktrees
                                .iter()
                                .find(|worktree| worktree.path == path)
                                .is_some_and(|worktree| {
                                    picker.delegate.can_delete_worktree(worktree, window, cx)
                                });
                            if !can_delete
                                || !picker.delegate.deleting_worktree_paths.insert(path.clone())
                            {
                                return false;
                            }
                            cx.notify();
                            true
                        })?;

                        if !should_retry {
                            return Ok(());
                        }

                        let retry = match repo
                            .update(cx, |repo, _| repo.remove_worktree(path.clone(), true))
                            .await
                        {
                            Ok(result) => result,
                            Err(error) => {
                                picker.update_in(cx, |picker, _window, cx| {
                                    if picker.delegate.deleting_worktree_paths.remove(&path) {
                                        cx.notify();
                                    }
                                })?;
                                return Err(error.into());
                            }
                        };

                        if let Err(error) = &retry {
                            log::error!("Failed to force remove worktree: {error}");
                        }

                        (retry, true)
                    } else {
                        (Err(error), force)
                    }
                }
            };

            if let Err(error) = result {
                picker.update_in(cx, |picker, _window, cx| {
                    if picker.delegate.deleting_worktree_paths.remove(&path) {
                        cx.notify();
                    }
                })?;

                if let Some(workspace) = workspace.upgrade() {
                    cx.update(|_window, cx| {
                        show_error_toast(
                            workspace,
                            remove_worktree_command(&path, attempted_force),
                            error,
                            cx,
                        )
                    })?;
                }

                return Ok(());
            }

            picker.update_in(cx, |picker, _window, cx| {
                let delegate = &mut picker.delegate;
                delegate.deleting_worktree_paths.remove(&path);
                let selected_path = delegate
                    .worktree_path_at(delegate.selected_index)
                    .map(Path::to_path_buf);
                delegate.matches.retain(|e| {
                    !matches!(e, WorktreeEntry::Worktree { worktree, .. } if worktree.path == path)
                });
                delegate.all_worktrees.retain(|w| w.path != path);
                if let Some(selected_path) = selected_path {
                    delegate.restore_worktree_selection(&selected_path);
                } else {
                    delegate.selected_index = delegate
                        .selected_index
                        .min(delegate.matches.len().saturating_sub(1));
                }
                delegate.hovered_delete_index = None;
                cx.notify();
            })?;

            anyhow::Ok(())
        })
        .detach_and_log_err(cx);
    }

    /// Finds the workspace in this window (other than the picker's own
    /// workspace) that has `worktree_path` open as a visible worktree.
    fn workspace_for_open_worktree(
        &self,
        worktree_path: &Path,
        window: &Window,
        cx: &App,
    ) -> Option<Entity<Workspace>> {
        if self.active_worktree_paths.contains(worktree_path) {
            return None;
        }
        let multi_workspace = window.root::<MultiWorkspace>().flatten()?;
        let workspace = self.workspace.upgrade()?;
        let group_key = workspace.read(cx).project_group_key(cx);
        multi_workspace
            .read(cx)
            .workspaces_for_project_group(&group_key, cx)
            .into_iter()
            .find(|group_workspace| {
                *group_workspace != workspace
                    && group_workspace
                        .read(cx)
                        .project()
                        .read(cx)
                        .visible_worktrees(cx)
                        .any(|worktree| worktree.read(cx).abs_path().as_ref() == worktree_path)
            })
    }

    fn remove_worktree_from_window(
        &mut self,
        worktree_path: &Path,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        if self.deleting_worktree_paths.contains(worktree_path) {
            return;
        }
        let Some(workspace_to_remove) = self.workspace_for_open_worktree(worktree_path, window, cx)
        else {
            return;
        };
        let Some(window_handle) = window.window_handle().downcast::<MultiWorkspace>() else {
            return;
        };

        cx.spawn_in(window, async move |picker, cx| {
            let removed = window_handle
                .update(cx, |multi_workspace, window, cx| {
                    multi_workspace.remove(
                        [workspace_to_remove.clone()],
                        RemovalIntent::CloseProject,
                        window,
                        cx,
                    )
                })?
                .await?;

            if removed {
                picker.update_in(cx, |picker, window, cx| {
                    picker.delegate.refresh_project_worktree_paths(window, cx);
                    picker.refresh(window, cx);
                })?;
            }

            anyhow::Ok(())
        })
        .detach_and_log_err(cx);
    }

    fn worktree_path_at(&self, index: usize) -> Option<&Path> {
        match self.matches.get(index)? {
            WorktreeEntry::Worktree { worktree, .. } => Some(worktree.path.as_path()),
            _ => None,
        }
    }

    fn restore_worktree_selection(&mut self, path: &Path) {
        if let Some(index) = self.matches.iter().position(|entry| {
            matches!(entry, WorktreeEntry::Worktree { worktree, .. } if worktree.path == path)
        }) {
            self.selected_index = index;
        } else {
            // The refreshed list can reuse the old index for a different action.
            self.selected_index = 0;
            self.selection_invalidated = true;
        }
    }

    fn replace_matches(&mut self, matches: Vec<WorktreeEntry>, query: String) {
        let same_query = self.matches_query == query;
        let selection = if same_query {
            self.worktree_path_at(self.selected_index)
                .map(Path::to_path_buf)
        } else {
            self.selection_invalidated = ambiguous_worktree_head(&matches, query.trim());
            None
        };
        let has_query = !query.is_empty();
        self.matches = matches;
        self.matches_query = query;
        self.hovered_delete_index = None;
        if let Some(path) = selection {
            self.restore_worktree_selection(&path);
        } else {
            self.sync_selected_index(has_query);
        }
    }

    fn open_worktree_in_new_window(
        &self,
        path: PathBuf,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        let (Some(workspace), Some(repository)) =
            (self.workspace.upgrade(), self.repository.clone())
        else {
            return;
        };
        workspace.update(cx, |workspace, cx| {
            let opening = crate::worktree_service::open_selected_worktree_in_new_window(
                workspace, path, repository, window, cx,
            );
            cx.spawn(async move |workspace, cx| {
                if let Err(error) = opening.await
                    && let Some(workspace) = workspace.upgrade()
                {
                    cx.update(|cx| show_error_toast(workspace, "worktree open", error, cx));
                }
            })
            .detach();
        });
    }

    fn sync_selected_index(&mut self, has_query: bool) {
        if !has_query {
            self.selected_index = self
                .selected_index
                .min(self.matches.len().saturating_sub(1));
            return;
        }

        if let Some(index) = self
            .matches
            .iter()
            .position(|entry| matches!(entry, WorktreeEntry::Worktree { .. }))
        {
            self.selected_index = index;
        } else if let Some(index) = self
            .matches
            .iter()
            .position(|entry| matches!(entry, WorktreeEntry::CreateNamed { .. }))
        {
            self.selected_index = index;
        } else {
            self.selected_index = 0;
        }
    }
}

impl PickerDelegate for WorktreePickerDelegate {
    type ListItem = AnyElement;

    fn name() -> &'static str {
        "worktree picker"
    }

    fn placeholder_text(&self, _window: &mut Window, _cx: &mut App) -> Arc<str> {
        "Find or create a worktree…".into()
    }

    fn editor_position(&self) -> PickerEditorPosition {
        PickerEditorPosition::Start
    }

    fn match_count(&self) -> usize {
        self.matches.len()
    }

    fn selected_index(&self) -> usize {
        self.selected_index
    }

    fn set_selected_index(
        &mut self,
        ix: usize,
        _window: &mut Window,
        _cx: &mut Context<Picker<Self>>,
    ) {
        self.selected_index = ix;
        self.selection_invalidated = false;
    }

    fn set_hovered_index(
        &mut self,
        ix: usize,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        // A row can move under a stationary pointer when the list refreshes.
        if !self.selection_invalidated {
            self.set_selected_index(ix, window, cx);
        }
    }

    fn can_select(&self, ix: usize, _window: &mut Window, _cx: &mut Context<Picker<Self>>) -> bool {
        !matches!(
            self.matches.get(ix),
            Some(WorktreeEntry::Separator | WorktreeEntry::SectionHeader(_))
        )
    }

    fn update_matches(
        &mut self,
        query: String,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Task<()> {
        let repo_worktrees = self.all_repo_worktrees().to_vec();

        let project = self.project.read(cx);
        let path_query = query.as_str();
        let compact_path = project.is_local() && path_query.starts_with("~/");
        if is_absolute(path_query, project.path_style(cx)) || path_query.starts_with("~/") {
            // A pasted path is an exact checkout lookup. Do not select a parent
            // checkout or offer to create a worktree when the path is missing.
            let matches = repo_worktrees
                .into_iter()
                .filter(|worktree| {
                    worktree.path == Path::new(path_query)
                        || (compact_path && worktree.path.compact() == Path::new(path_query))
                })
                .map(|worktree| WorktreeEntry::Worktree {
                    worktree,
                    positions: Vec::new(),
                })
                .collect();
            self.replace_matches(matches, query);
            return Task::ready(());
        }

        let normalized_query = query.replace(' ', "-");
        let worktree_name_anchor = self.worktree_name_anchor().map(Path::to_path_buf);
        let has_named_worktree = self.all_worktrees.iter().any(|worktree| {
            worktree.directory_name(worktree_name_anchor.as_deref()) == normalized_query
        });
        let create_named_disabled_reason: Option<String> = if self.has_multiple_repositories {
            Some("Cannot create a named worktree in a project with multiple repositories".into())
        } else if has_named_worktree {
            Some("A worktree with this name already exists".into())
        } else {
            None
        };

        let show_default_branch_create =
            !self.has_multiple_repositories && self.default_branch.is_some();
        let default_branch = self.default_branch.clone();

        if query.is_empty() {
            let mut matches = self.build_fixed_entries();

            if !repo_worktrees.is_empty() {
                let project_paths = &self.project_worktree_paths;

                let sort_by_name = |a: &GitWorktree, b: &GitWorktree| {
                    a.directory_name(worktree_name_anchor.as_deref())
                        .cmp(&b.directory_name(worktree_name_anchor.as_deref()))
                        .then_with(|| a.path.cmp(&b.path))
                };

                let (mut open_here, mut others): (Vec<_>, Vec<_>) = repo_worktrees
                    .into_iter()
                    .partition(|worktree| project_paths.contains(&worktree.path));
                open_here.sort_by(sort_by_name);
                others.sort_by(sort_by_name);

                matches.push(WorktreeEntry::Separator);

                if open_here.len() > 1 {
                    matches.push(WorktreeEntry::SectionHeader("This Window".into()));
                    for worktree in open_here {
                        matches.push(WorktreeEntry::Worktree {
                            worktree,
                            positions: Vec::new(),
                        });
                    }

                    if !others.is_empty() {
                        matches.push(WorktreeEntry::SectionHeader("Other Worktrees".into()));
                    }

                    for worktree in others {
                        matches.push(WorktreeEntry::Worktree {
                            worktree,
                            positions: Vec::new(),
                        });
                    }
                } else {
                    for worktree in open_here.into_iter().chain(others) {
                        matches.push(WorktreeEntry::Worktree {
                            worktree,
                            positions: Vec::new(),
                        });
                    }
                }
            }

            self.replace_matches(matches, query);
            return Task::ready(());
        }

        let candidates: Vec<_> = repo_worktrees
            .iter()
            .enumerate()
            .map(|(ix, worktree)| {
                StringMatchCandidate::new(
                    ix,
                    &worktree.directory_name(worktree_name_anchor.as_deref()),
                )
            })
            .collect();

        let executor = cx.background_executor().clone();

        let task = cx.background_executor().spawn(async move {
            let matches = fuzzy::match_strings(
                &candidates,
                &query,
                true,
                true,
                10000,
                &Default::default(),
                executor,
            )
            .await;
            (matches, query)
        });

        let repo_worktrees_clone = repo_worktrees;
        cx.spawn_in(window, async move |picker, cx| {
            let (fuzzy_matches, query) = task.await;

            picker
                .update_in(cx, |picker, _window, cx| {
                    let mut new_matches: Vec<WorktreeEntry> = Vec::new();

                    let filter = query.trim();
                    let mut included = HashSet::default();
                    for (index, worktree) in repo_worktrees_clone.iter().enumerate() {
                        if worktree_matches_head(worktree, filter) {
                            included.insert(index);
                            new_matches.push(WorktreeEntry::Worktree {
                                worktree: worktree.clone(),
                                positions: Vec::new(),
                            });
                        }
                    }

                    for candidate in fuzzy_matches {
                        if included.insert(candidate.candidate_id) {
                            new_matches.push(WorktreeEntry::Worktree {
                                worktree: repo_worktrees_clone[candidate.candidate_id].clone(),
                                positions: candidate.positions,
                            });
                        }
                    }

                    if !filter.is_empty() {
                        let case_sensitive = filter.chars().any(char::is_uppercase);
                        let folded = filter.to_lowercase();
                        let contains = |value: &str| {
                            if case_sensitive {
                                value.contains(filter)
                            } else {
                                value.to_lowercase().contains(&folded)
                            }
                        };
                        for (index, worktree) in repo_worktrees_clone.iter().enumerate() {
                            if !included.contains(&index)
                                && (worktree.branch_name().is_some_and(contains)
                                    || contains(&worktree.path.to_string_lossy()))
                            {
                                new_matches.push(WorktreeEntry::Worktree {
                                    worktree: worktree.clone(),
                                    positions: Vec::new(),
                                });
                            }
                        }
                    }

                    if !new_matches.is_empty() {
                        new_matches.push(WorktreeEntry::Separator);
                    }
                    if show_default_branch_create {
                        if let Some(ref default_branch) = default_branch {
                            new_matches.push(WorktreeEntry::CreateNamed {
                                name: normalized_query.clone(),
                                from_branch: Some(default_branch.clone()),
                                disabled_reason: create_named_disabled_reason.clone(),
                            });
                        }
                    } else {
                        new_matches.push(WorktreeEntry::CreateNamed {
                            name: normalized_query.clone(),
                            from_branch: None,
                            disabled_reason: create_named_disabled_reason.clone(),
                        });
                    }

                    picker.delegate.replace_matches(new_matches, query);

                    cx.notify();
                })
                .log_err();
        })
    }

    fn confirm(&mut self, secondary: bool, window: &mut Window, cx: &mut Context<Picker<Self>>) {
        if self.selection_invalidated {
            return;
        }
        let Some(entry) = self.matches.get(self.selected_index) else {
            return;
        };

        match entry {
            WorktreeEntry::Separator | WorktreeEntry::SectionHeader(_) => return,
            WorktreeEntry::CreateFromCurrentBranch => {
                if self.creation_blocked_reason(cx).is_some() {
                    return;
                }
                self.create_worktree(
                    CreateWorktree {
                        worktree_name: None,
                        branch_target: NewWorktreeBranchTarget::CurrentBranch,
                    },
                    window,
                    cx,
                );
            }
            WorktreeEntry::CreateFromDefaultBranch { default_branch } => {
                if self.creation_blocked_reason(cx).is_some() {
                    return;
                }
                self.create_worktree(
                    CreateWorktree {
                        worktree_name: None,
                        branch_target: NewWorktreeBranchTarget::RemoteBranch {
                            remote_name: default_branch.remote_name.clone(),
                            branch_name: default_branch.branch_name.clone(),
                        },
                    },
                    window,
                    cx,
                );
            }
            WorktreeEntry::Worktree { worktree, .. } => {
                if self.deleting_worktree_paths.contains(&worktree.path) {
                    return;
                }

                let is_current = self.active_worktree_paths.contains(&worktree.path);
                if is_current && secondary {
                    return;
                }

                if !is_current {
                    if secondary {
                        self.open_worktree_in_new_window(worktree.path.clone(), window, cx);
                    } else if let (Some(workspace), Some(repository)) =
                        (self.workspace.upgrade(), self.repository.clone())
                    {
                        workspace.update(cx, |workspace, cx| {
                            crate::worktree_service::handle_switch_worktree_for_repository(
                                workspace,
                                &SwitchWorktree {
                                    path: worktree.path.clone(),
                                    display_name: worktree
                                        .directory_name(self.worktree_name_anchor()),
                                },
                                Some(repository),
                                window,
                                self.focused_dock,
                                cx,
                            );
                        });
                    }
                }
            }
            WorktreeEntry::CreateNamed {
                name,
                from_branch,
                disabled_reason: None,
            } => {
                let branch_target = match from_branch {
                    Some(branch) => NewWorktreeBranchTarget::RemoteBranch {
                        remote_name: branch.remote_name.clone(),
                        branch_name: branch.branch_name.clone(),
                    },
                    None => NewWorktreeBranchTarget::CurrentBranch,
                };
                self.create_worktree(
                    CreateWorktree {
                        worktree_name: Some(name.clone()),
                        branch_target,
                    },
                    window,
                    cx,
                );
            }
            WorktreeEntry::CreateNamed {
                disabled_reason: Some(_),
                ..
            } => {
                return;
            }
        }

        cx.emit(DismissEvent);
    }

    fn dismissed(&mut self, _window: &mut Window, _cx: &mut Context<Picker<Self>>) {}

    fn match_element_id(&self, ix: usize) -> Option<ElementId> {
        Some(match self.matches.get(ix)? {
            WorktreeEntry::Worktree { worktree, .. } => {
                Arc::<Path>::from(worktree.path.as_path()).into()
            }
            WorktreeEntry::CreateFromCurrentBranch => "create-from-current".into(),
            WorktreeEntry::CreateFromDefaultBranch { default_branch } => (
                ElementId::from("create-from-default"),
                default_branch.display_name(),
            )
                .into(),
            WorktreeEntry::CreateNamed {
                name, from_branch, ..
            } => {
                let kind = match from_branch {
                    Some(branch) => (
                        ElementId::from("create-named-from-default"),
                        branch.display_name(),
                    )
                        .into(),
                    None => ElementId::from("create-named-from-current"),
                };
                (kind, name.clone()).into()
            }
            WorktreeEntry::Separator | WorktreeEntry::SectionHeader(_) => return None,
        })
    }

    fn render_match(
        &self,
        ix: usize,
        selected: bool,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<Self::ListItem> {
        let entry = self.matches.get(ix)?;
        let selected = selected && !self.selection_invalidated;

        match entry {
            WorktreeEntry::Separator => Some(
                div()
                    .py(DynamicSpacing::Base04.rems(cx))
                    .child(Divider::horizontal())
                    .into_any_element(),
            ),
            WorktreeEntry::SectionHeader(label) => Some(
                ListSubHeader::new(label.clone())
                    .inset(true)
                    .into_any_element(),
            ),
            WorktreeEntry::CreateFromCurrentBranch => {
                let branch_label = WorktreeCreateTarget::CurrentBranch.branch_label(
                    self.has_multiple_repositories,
                    self.current_branch_name.as_deref(),
                );

                let label = format!("Create new worktree based on {branch_label}");

                let item = create_new_list_item(
                    SharedString::new_static("create-from-current"),
                    label.into(),
                    self.creation_blocked_reason(cx),
                    selected,
                );

                Some(item.into_any_element())
            }
            WorktreeEntry::CreateFromDefaultBranch { default_branch } => {
                let branch_label = WorktreeCreateTarget::DefaultBranch(default_branch.clone())
                    .branch_label(
                        self.has_multiple_repositories,
                        self.current_branch_name.as_deref(),
                    );
                let label = format!("Create new worktree based on {branch_label}");

                let item = create_new_list_item(
                    SharedString::new_static("create-from-main"),
                    label.into(),
                    self.creation_blocked_reason(cx),
                    selected,
                );

                Some(item.into_any_element())
            }
            WorktreeEntry::Worktree {
                worktree,
                positions,
            } => {
                let display_name = worktree.directory_name(self.worktree_name_anchor());
                let first_line = display_name.lines().next().unwrap_or(&display_name);
                let positions: Vec<_> = positions
                    .iter()
                    .copied()
                    .filter(|&pos| pos < first_line.len())
                    .collect();
                let path = worktree.path.compact().to_string_lossy().to_string();
                let sha = worktree.sha.chars().take(7).collect::<String>();

                let is_current = self.active_worktree_paths.contains(&worktree.path);
                let branch = worktree.branch_name().unwrap_or("Detached HEAD");
                let location = format!("{branch} · {} · {}", worktree.sha, worktree.path.display());
                let label = if is_current {
                    format!("Current Worktree · {first_line} · {location}")
                } else {
                    format!("{first_line} · {location}")
                };
                let is_deleting = self.deleting_worktree_paths.contains(&worktree.path);
                let can_delete = self.can_delete_worktree(worktree, window, cx);
                let can_remove_from_window =
                    !is_current && self.project_worktree_paths.contains(&worktree.path);

                let entry_icon = if is_current {
                    IconName::Check
                } else {
                    IconName::GitWorktree
                };
                let picker = cx.entity();

                Some(
                    ListItem::new(SharedString::from(format!("worktree-{ix}")))
                        .inset(true)
                        .spacing(ListItemSpacing::Sparse)
                        .toggle_state(selected)
                        .active_selection()
                        .aria_role(gpui::Role::ListItem)
                        .aria_label(label)
                        .tooltip(Tooltip::text(location))
                        .child(
                            h_flex()
                                .w_full()
                                .min_w_0()
                                .gap(tokens::scaled(tokens::SPACING_MD))
                                .debug_selector(|| "worktree-result-row".into())
                                .child(
                                    div()
                                        .flex_none()
                                        .debug_selector(move || {
                                            if is_current {
                                                "worktree-current-marker".into()
                                            } else {
                                                "worktree-linked-marker".into()
                                            }
                                        })
                                        .child(
                                            Icon::new(entry_icon)
                                                .color(if is_current {
                                                    Color::Accent
                                                } else {
                                                    Color::Muted
                                                })
                                                .size(IconSize::Custom(toolbar::icon_size())),
                                        ),
                                )
                                .child(
                                    v_flex()
                                        .flex_1()
                                        .min_w_0()
                                        .child(
                                            HighlightedLabel::new(first_line.to_owned(), positions)
                                                .truncate(),
                                        )
                                        .child(
                                            h_flex()
                                                .w_full()
                                                .min_w_0()
                                                .gap_1p5()
                                                .child(
                                                    div()
                                                        .min_w_0()
                                                        .max_w(relative(0.45))
                                                        .debug_selector(|| {
                                                            "worktree-result-head".into()
                                                        })
                                                        .child(
                                                            Label::new(branch.to_owned())
                                                                .size(LabelSize::Small)
                                                                .color(Color::Muted)
                                                                .single_line()
                                                                .truncate(),
                                                        ),
                                                )
                                                .child(worktree_detail_separator())
                                                .when(!sha.is_empty(), |this| {
                                                    this.child(
                                                        div().flex_none().child(
                                                            Label::new(sha)
                                                                .size(LabelSize::Small)
                                                                .color(Color::Muted)
                                                                .single_line(),
                                                        ),
                                                    )
                                                    .child(worktree_detail_separator())
                                                })
                                                .child(
                                                    div()
                                                        .min_w_0()
                                                        .flex_1()
                                                        .debug_selector(|| {
                                                            "worktree-result-path".into()
                                                        })
                                                        .child(
                                                            Label::new(path)
                                                                .truncate_start()
                                                                .single_line()
                                                                .color(Color::Muted)
                                                                .size(LabelSize::Small),
                                                        ),
                                                ),
                                        ),
                                ),
                        )
                        .when(is_deleting, |this| {
                            this.end_slot(
                                h_flex()
                                    .gap_1()
                                    .child(
                                        Icon::new(IconName::LoadCircle)
                                            .size(IconSize::Small)
                                            .color(Color::Muted)
                                            .with_rotate_animation(2),
                                    )
                                    .child(
                                        Label::new("Deleting…")
                                            .size(LabelSize::Small)
                                            .color(Color::Muted),
                                    ),
                            )
                        })
                        .when(!is_deleting && !is_current, |this| {
                            let open_path = worktree.path.clone();
                            let open_in_new_window_button =
                                IconButton::new(("open-new-window", ix), IconName::ArrowUpRight)
                                    .icon_size(IconSize::Small)
                                    .tooltip(Tooltip::text("Open in New Window"))
                                    .on_click(cx.listener(move |picker, _, window, cx| {
                                        if picker.delegate.worktree_path_at(ix)
                                            != Some(open_path.as_path())
                                            || picker
                                                .delegate
                                                .deleting_worktree_paths
                                                .contains(&open_path)
                                        {
                                            return;
                                        }
                                        picker.delegate.open_worktree_in_new_window(
                                            open_path.clone(),
                                            window,
                                            cx,
                                        );
                                        cx.emit(DismissEvent);
                                    }));

                            let focus_handle_delete = self.focus_handle.clone();
                            let force_delete = self.is_force_delete_hovering_index(ix);
                            let delete_path = worktree.path.clone();
                            let delete_button = div()
                                .id(("delete-worktree-hover", ix))
                                .on_hover(cx.listener(move |picker, hovered: &bool, _, cx| {
                                    if *hovered {
                                        picker.delegate.hovered_delete_index = Some(ix);
                                    } else if picker.delegate.hovered_delete_index == Some(ix) {
                                        picker.delegate.hovered_delete_index = None;
                                    }
                                    cx.notify();
                                }))
                                .child(
                                    IconButton::new(("delete-worktree", ix), IconName::Trash)
                                        .icon_size(IconSize::Small)
                                        .when(force_delete, |this| this.icon_color(Color::Error))
                                        .tooltip(move |_, cx| {
                                            cx.new(|cx| {
                                                DeleteWorktreeTooltip::new(
                                                    picker.clone(),
                                                    focus_handle_delete.clone(),
                                                    ix,
                                                    cx,
                                                )
                                            })
                                            .into()
                                        })
                                        .on_click(cx.listener(move |picker, _, window, cx| {
                                            if picker.delegate.worktree_path_at(ix)
                                                == Some(delete_path.as_path())
                                            {
                                                let force = picker.delegate.modifiers.alt;
                                                picker
                                                    .delegate
                                                    .delete_worktree(ix, force, window, cx);
                                            }
                                        })),
                                );

                            this.end_slot(
                                h_flex()
                                    .gap_0p5()
                                    .child(open_in_new_window_button)
                                    .when(can_remove_from_window, |this| {
                                        let worktree_path = worktree.path.clone();
                                        this.child(
                                            IconButton::new(
                                                ("remove-worktree-from-window", ix),
                                                IconName::Close,
                                            )
                                            .icon_size(IconSize::Small)
                                            .tooltip(Tooltip::text("Remove Worktree from Window"))
                                            .on_click(
                                                cx.listener(move |picker, _, window, cx| {
                                                    picker.delegate.remove_worktree_from_window(
                                                        &worktree_path,
                                                        window,
                                                        cx,
                                                    );
                                                }),
                                            ),
                                        )
                                    })
                                    .when(can_delete, |this| this.child(delete_button)),
                            )
                            .show_end_slot_on_hover()
                        })
                        .into_any_element(),
                )
            }
            WorktreeEntry::CreateNamed {
                name,
                from_branch,
                disabled_reason,
            } => {
                let branch_label = from_branch
                    .as_ref()
                    .map(RemoteBranchName::display_name)
                    .unwrap_or_else(|| {
                        self.current_branch_name
                            .clone()
                            .unwrap_or_else(|| "HEAD".to_string())
                    });
                let label = format!("Create \"{name}\" based on {branch_label}");
                let element_id = match from_branch {
                    Some(branch) => format!("create-named-from-{}", branch.display_name()),
                    None => "create-named-from-current".to_string(),
                };

                let item = create_new_list_item(
                    element_id.into(),
                    label.into(),
                    disabled_reason.clone().map(SharedString::from),
                    selected,
                );

                Some(item.into_any_element())
            }
        }
    }

    fn searchbar_trailer(
        &self,
        _window: &mut Window,
        _cx: &mut Context<Picker<Self>>,
    ) -> Option<AnyElement> {
        if self.show_footer {
            return None;
        }

        let focus_handle = self.focus_handle.clone();

        Some(
            IconButton::new("configure-worktree-tasks", IconName::Settings)
                .icon_size(IconSize::Small)
                .tooltip(move |_window, cx| {
                    Tooltip::for_action_in(
                        "Automate Worktree Setup",
                        &OpenWorktreeSetupTasks,
                        &focus_handle,
                        cx,
                    )
                })
                .on_click(|_, window, cx| {
                    window.dispatch_action(OpenWorktreeSetupTasks.boxed_clone(), cx)
                })
                .into_any_element(),
        )
    }

    fn render_footer(
        &self,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<AnyElement> {
        if !self.show_footer {
            return None;
        }

        let focus_handle = self.focus_handle.clone();
        let selected_entry = (!self.selection_invalidated)
            .then(|| self.matches.get(self.selected_index))
            .flatten();

        let is_creating = selected_entry.is_some_and(|e| {
            matches!(
                e,
                WorktreeEntry::CreateFromCurrentBranch
                    | WorktreeEntry::CreateFromDefaultBranch { .. }
                    | WorktreeEntry::CreateNamed { .. }
            )
        });

        let selected_worktree = selected_entry.and_then(|entry| match entry {
            WorktreeEntry::Worktree { worktree, .. } => Some(worktree),
            _ => None,
        });

        let can_delete = selected_entry.is_some_and(|e| {
            matches!(e, WorktreeEntry::Worktree { worktree, .. } if self.can_delete_worktree(worktree, window, cx))
        });

        let is_current = selected_entry.is_some_and(|e| {
            matches!(e, WorktreeEntry::Worktree { worktree, .. } if self.active_worktree_paths.contains(&worktree.path))
        });

        let is_deleting = selected_entry.is_some_and(|e| {
            matches!(e, WorktreeEntry::Worktree { worktree, .. } if self.deleting_worktree_paths.contains(&worktree.path))
        });

        let footer = h_flex()
            .debug_selector(|| "worktree-footer".into())
            .w_full()
            .min_w_0()
            .p_1p5()
            .gap(toolbar::button_gap())
            .flex_wrap()
            .justify_between()
            .border_t_1()
            .border_color(cx.theme().colors().border_variant)
            .child(
                Button::new("configure-worktree-tasks", "Automate Setup")
                    .key_binding(
                        KeyBinding::for_action_in(&OpenWorktreeSetupTasks, &focus_handle, cx)
                            .map(|kb| kb.size(rems_from_px(12_f32))),
                    )
                    .on_click(|_, window, cx| {
                        window.dispatch_action(OpenWorktreeSetupTasks.boxed_clone(), cx)
                    }),
            );

        if self.selection_invalidated
            && ambiguous_worktree_head(&self.matches, self.matches_query.trim())
        {
            return Some(
                footer
                    .child(
                        div().w_full().min_w_0().child(
                            Label::new("Multiple worktrees share this HEAD. Select a checkout.")
                                .size(LabelSize::Small)
                                .color(Color::Muted),
                        ),
                    )
                    .into_any_element(),
            );
        }

        if is_creating {
            Some(
                footer
                    .child(
                        Button::new("create-worktree", "Create")
                            .key_binding(
                                KeyBinding::for_action_in(&menu::Confirm, &focus_handle, cx)
                                    .map(|kb| kb.size(rems_from_px(12_f32))),
                            )
                            .on_click(|_, window, cx| {
                                window.dispatch_action(menu::Confirm.boxed_clone(), cx)
                            }),
                    )
                    .into_any(),
            )
        } else if let Some(worktree) = selected_worktree {
            let path = Arc::<Path>::from(worktree.path.as_path());
            let expected_path = path.clone();
            let picker = cx.weak_entity();
            let activate_worktree = move |secondary, window: &mut Window, cx: &mut App| {
                let Some(picker) = picker.upgrade() else {
                    return;
                };
                let picker = picker.read(cx);
                let delegate = &picker.delegate;
                if delegate.selection_invalidated
                    || picker.query(cx) != delegate.matches_query
                    || delegate.worktree_path_at(delegate.selected_index)
                        != Some(expected_path.as_ref())
                {
                    return;
                }
                let action = if secondary {
                    menu::SecondaryConfirm.boxed_clone()
                } else {
                    menu::Confirm.boxed_clone()
                };
                window.dispatch_action(action, cx);
            };
            let open_new = activate_worktree.clone();
            Some(
                footer
                    .child(
                        h_flex()
                            .id(path)
                            .min_w_0()
                            .max_w_full()
                            .flex_wrap()
                            .gap(toolbar::button_gap())
                            .when(is_deleting, |this| {
                                this.child(
                                    Button::new("delete-worktree", "Deleting…")
                                        .loading(true)
                                        .disabled(true),
                                )
                            })
                            .when(!is_deleting && can_delete, |this| {
                                let focus_handle = focus_handle.clone();
                                this.child(
                                    Button::new("delete-worktree", "Delete")
                                        .key_binding(
                                            KeyBinding::for_action_in(
                                                &DeleteWorktree,
                                                &focus_handle,
                                                cx,
                                            )
                                            .map(|kb| kb.size(rems_from_px(12_f32))),
                                        )
                                        .on_click(|_, window, cx| {
                                            window.dispatch_action(DeleteWorktree.boxed_clone(), cx)
                                        }),
                                )
                            })
                            .when(!is_deleting && !is_current, |this| {
                                let focus_handle = focus_handle.clone();
                                this.child(
                                    Button::new("open-in-new-window", "Open in New Window")
                                        .debug_selector(|| "worktree-footer-open-new-window".into())
                                        .key_binding(
                                            KeyBinding::for_action_in(
                                                &menu::SecondaryConfirm,
                                                &focus_handle,
                                                cx,
                                            )
                                            .map(|kb| kb.size(rems_from_px(12_f32))),
                                        )
                                        .on_click(move |_, window, cx| {
                                            open_new(true, window, cx);
                                        }),
                                )
                            })
                            .when(!is_deleting && is_current, |this| {
                                this.child(
                                    div()
                                        .debug_selector(|| "worktree-footer-current".into())
                                        .child(Label::new("Current Worktree").color(Color::Muted)),
                                )
                            })
                            .when(!is_deleting && !is_current, |this| {
                                this.child(
                                    Button::new("open-worktree", "Open")
                                        .debug_selector(|| "worktree-footer-open".into())
                                        .key_binding(
                                            KeyBinding::for_action_in(
                                                &menu::Confirm,
                                                &focus_handle,
                                                cx,
                                            )
                                            .map(|kb| kb.size(rems_from_px(12_f32))),
                                        )
                                        .on_click(move |_, window, cx| {
                                            activate_worktree(false, window, cx);
                                        }),
                                )
                            }),
                    )
                    .into_any(),
            )
        } else {
            None
        }
    }
}

fn worktree_matches_head(worktree: &GitWorktree, filter: &str) -> bool {
    worktree.branch_name() == Some(filter)
        || worktree.ref_name.as_deref() == Some(filter)
        || worktree_matches_oid(worktree, filter)
}

fn worktree_matches_oid(worktree: &GitWorktree, filter: &str) -> bool {
    filter.len() >= 4
        && filter.bytes().all(|byte| byte.is_ascii_hexdigit())
        && worktree
            .sha
            .get(..filter.len())
            .is_some_and(|prefix| prefix.eq_ignore_ascii_case(filter))
}

fn ambiguous_worktree_head(matches: &[WorktreeEntry], filter: &str) -> bool {
    matches.iter().filter(|entry| {
        matches!(entry, WorktreeEntry::Worktree { worktree, .. } if worktree_matches_oid(worktree, filter))
    }).nth(1).is_some()
}

fn worktree_detail_separator() -> impl IntoElement {
    div()
        .flex_none()
        .child(Label::new("·").color(Color::Muted).size(LabelSize::Small))
}

fn create_new_list_item(
    id: SharedString,
    label: SharedString,
    disabled_tooltip: Option<SharedString>,
    selected: bool,
) -> AnyElement {
    let is_disabled = disabled_tooltip.is_some();

    ListItem::new(id)
        .inset(true)
        .spacing(ListItemSpacing::Sparse)
        .toggle_state(selected)
        .child(
            h_flex()
                .w_full()
                .gap_2p5()
                .child(
                    Icon::new(IconName::Plus)
                        .map(|this| {
                            if is_disabled {
                                this.color(Color::Disabled)
                            } else {
                                this.color(Color::Muted)
                            }
                        })
                        .size(IconSize::Small),
                )
                .child(Label::new(label).when(is_disabled, |this| this.color(Color::Disabled))),
        )
        .when_some(disabled_tooltip, |this, reason| {
            this.tooltip(Tooltip::text(reason))
        })
        .into_any_element()
}

pub async fn open_remote_worktree(
    connection_options: remote::RemoteConnectionOptions,
    paths: Vec<PathBuf>,
    app_state: Arc<workspace::AppState>,
    workspace: gpui::WeakEntity<Workspace>,
    cx: &mut gpui::AsyncWindowContext,
) -> anyhow::Result<()> {
    let connect_task = workspace.update_in(cx, |workspace, window, cx| {
        workspace.toggle_modal(window, cx, |window, cx| {
            remote_connection::RemoteConnectionModal::new(
                &connection_options,
                Vec::new(),
                window,
                cx,
            )
        });

        let prompt = workspace
            .active_modal::<remote_connection::RemoteConnectionModal>(cx)
            .expect("Modal just created")
            .read(cx)
            .prompt
            .clone();

        remote_connection::connect(
            remote::remote_client::ConnectionIdentifier::setup(),
            connection_options.clone(),
            prompt,
            window,
            cx,
        )
        .prompt_err("Failed to connect", window, cx, |_, _, _| None)
    })?;

    let session = connect_task.await;

    workspace
        .update_in(cx, |workspace, _window, cx| {
            if let Some(prompt) =
                workspace.active_modal::<remote_connection::RemoteConnectionModal>(cx)
            {
                prompt.update(cx, |prompt, cx| prompt.finished(cx))
            }
        })
        .ok();

    let Some(Some(session)) = session else {
        return Ok(());
    };

    let new_project = cx.update(|_, cx| {
        project::Project::remote(
            session,
            app_state.client.clone(),
            app_state.node_runtime.clone(),
            app_state.user_store.clone(),
            app_state.languages.clone(),
            app_state.fs.clone(),
            true,
            cx,
        )
    })?;

    let workspace_position = cx
        .update(|_, cx| {
            workspace::remote_workspace_position_from_db(connection_options.clone(), &paths, cx)
        })?
        .await
        .context("fetching workspace position from db")?;

    let mut options =
        cx.update(|_, cx| (app_state.build_window_options)(workspace_position.display, cx))?;
    options.window_bounds = workspace_position.window_bounds;

    let new_window = cx.open_window(options, |window, cx| {
        let workspace = cx.new(|cx| {
            let mut workspace =
                Workspace::new(None, new_project.clone(), app_state.clone(), window, cx);
            workspace.centered_layout = workspace_position.centered_layout;
            workspace
        });
        cx.new(|cx| MultiWorkspace::new(workspace, window, cx))
    })?;

    workspace::open_remote_project_with_existing_connection(
        connection_options,
        new_project,
        paths,
        app_state,
        new_window,
        None,
        None,
        cx,
    )
    .await?;

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use fs::FakeFs;
    use gpui::{AppContext, TestAppContext, VisualTestContext};
    use project::project_settings::ProjectSettings;
    use project::{Project, WorktreeSettings};
    use serde_json::json;
    use settings::Settings as _;
    use settings::SettingsStore;
    use util::path;
    use workspace::MultiWorkspace;

    fn init_test(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let settings_store = SettingsStore::test(cx);
            cx.set_global(settings_store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            ProjectSettings::register(cx);
            WorktreeSettings::register(cx);
        });
    }

    #[test]
    fn test_bare_repository_worktree_uses_generated_name() {
        let worktree = GitWorktree {
            path: PathBuf::from("/worktrees/zed/plum-warbler/zed"),
            ref_name: None,
            sha: "8166e3d".into(),
            is_main: false,
            is_bare: false,
        };
        let worktrees = [worktree.clone()];
        let name_anchor = worktree_name_anchor(&worktrees, Some(Path::new("/repos/zed")));

        assert_eq!(worktree.directory_name(name_anchor), "plum-warbler");
    }

    async fn init_worktree_picker_test(
        cx: &mut TestAppContext,
    ) -> (
        Arc<FakeFs>,
        Entity<WorktreePicker>,
        Entity<project::git_store::Repository>,
        PathBuf,
        VisualTestContext,
    ) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/root"),
            json!({
                "project": {
                    ".git": {},
                    "file.txt": "buffer_text",
                },
                "worktrees": {},
            }),
        )
        .await;
        fs.set_head_for_repo(
            path!("/root/project/.git").as_ref(),
            &[("file.txt", "buffer_text".to_string())],
            "deadbeef",
        );

        let project = Project::test(fs.clone(), [path!("/root/project").as_ref()], cx).await;
        cx.executor().run_until_parked();

        let repository = project.read_with(cx, |project, cx| {
            project.repositories(cx).values().next().unwrap().clone()
        });
        let worktree_path = PathBuf::from(path!("/root/worktrees/dirty-wt"));

        cx.update(|cx| {
            repository.update(cx, |repository, _| {
                repository.create_worktree(
                    git::repository::CreateWorktreeTarget::NewBranch {
                        branch_name: "dirty-wt".to_string(),
                        base_sha: Some("deadbeef".to_string()),
                    },
                    worktree_path.clone(),
                )
            })
        })
        .await
        .unwrap()
        .unwrap();

        let window_handle =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = window_handle
            .read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone())
            .unwrap();

        let mut cx = VisualTestContext::from_window(window_handle.into(), cx);

        let worktree_picker = cx.update(|window, cx| {
            cx.new(|cx| WorktreePicker::new(project, workspace.downgrade(), window, cx))
        });

        cx.run_until_parked();

        (fs, worktree_picker, repository, worktree_path, cx)
    }

    fn worktree_index(
        worktree_picker: &Entity<WorktreePicker>,
        worktree_path: &Path,
        cx: &mut VisualTestContext,
    ) -> usize {
        worktree_picker.update(cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                picker
                    .delegate
                    .matches
                    .iter()
                    .position(|entry| {
                        matches!(entry, WorktreeEntry::Worktree { worktree, .. } if worktree.path == *worktree_path)
                    })
                    .expect("worktree should appear in picker")
            })
        })
    }

    #[gpui::test]
    async fn test_worktree_popover_only_focuses_the_current_presentation(cx: &mut TestAppContext) {
        use editor::Editor;
        use gpui::{InputEvent as _, KeyDownEvent, KeyUpEvent, Keystroke};
        use ui::{PopoverMenu, PopoverMenuHandle};

        struct PickerHost {
            picker: Entity<WorktreePicker>,
            handle: PopoverMenuHandle<WorktreePicker>,
            trigger: FocusHandle,
            editor: Entity<Editor>,
        }

        impl Render for PickerHost {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                let picker = self.picker.clone();
                v_flex()
                    .size_full()
                    .p_4()
                    .child(
                        PopoverMenu::new("worktree-focus-popover")
                            .with_handle(self.handle.clone())
                            .menu(move |_, _| Some(picker.clone()))
                            .trigger(
                                Button::new("worktree-focus-trigger", "Worktree")
                                    .track_focus(&self.trigger)
                                    .tab_index(0isize)
                                    .debug_selector(|| "worktree-focus-trigger".into()),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(480.))
                            .debug_selector(|| "worktree-focus-editor".into())
                            .child(self.editor.clone()),
                    )
            }
        }

        let (_, picker, _, _, _) = init_worktree_picker_test(cx).await;
        cx.update(|cx| {
            cx.bind_keys([gpui::KeyBinding::new(
                "escape",
                menu::Cancel,
                Some("Picker"),
            )])
        });
        let handle = PopoverMenuHandle::default();
        let host = cx.add_window(|window, cx| PickerHost {
            picker: picker.clone(),
            handle: handle.clone(),
            trigger: cx.focus_handle(),
            editor: cx.new(|cx| Editor::single_line(window, cx)),
        });
        let (trigger, editor, input) = host
            .read_with(cx, |host, cx| {
                (
                    host.trigger.clone(),
                    host.editor.read(cx).focus_handle(cx),
                    picker.read(cx).focus_handle(cx),
                )
            })
            .unwrap();
        let view = &mut VisualTestContext::from_window(host.into(), cx);
        view.simulate_resize(gpui::size(px(960.), px(900.)));

        let frame = |view: &mut VisualTestContext| {
            view.update(|window, cx| {
                window.draw(cx).clear(cx);
                window.simulate_next_frame(cx);
            })
        };
        let click = |view: &mut VisualTestContext, selector| {
            view.update(|window, cx| window.draw(cx).clear(cx));
            let bounds = view.debug_bounds(selector).unwrap();
            view.simulate_click(bounds.center(), Modifiers::none());
        };

        click(view, "worktree-focus-trigger");
        assert!(handle.is_deployed());
        frame(view);
        click(view, "worktree-focus-editor");
        assert!(!handle.is_deployed());
        frame(view);
        view.update(|window, _| assert!(editor.is_focused(window)));
        view.simulate_input("kept");
        assert_eq!(
            host.read_with(view, |host, cx| host.editor.read(cx).text(cx))
                .unwrap(),
            "kept"
        );

        click(view, "worktree-focus-trigger");
        frame(view);
        click(view, "worktree-focus-editor");
        click(view, "worktree-focus-trigger");
        assert!(handle.is_deployed());
        // A click can give the trigger focus. Keep the outside editor active until
        // the new presentation reaches its own second frame.
        view.update(|window, cx| editor.focus(window, cx));
        frame(view);
        view.update(|window, _| assert!(editor.is_focused(window)));
        frame(view);
        view.update(|window, cx| assert!(input.contains_focused(window, cx)));
        view.simulate_keystrokes("escape");
        assert!(!handle.is_deployed());

        view.update(|window, cx| {
            trigger.focus(window, cx);
            window.draw(cx).clear(cx);
            let keystroke = Keystroke::parse("enter").unwrap();
            window.dispatch_event(
                KeyDownEvent {
                    keystroke: keystroke.clone(),
                    is_held: false,
                    prefer_character_input: false,
                }
                .to_platform_input(),
                cx,
            );
            window.dispatch_event(KeyUpEvent { keystroke }.to_platform_input(), cx);
        });
        assert!(handle.is_deployed());
        frame(view);
        frame(view);
        view.update(|window, cx| assert!(input.contains_focused(window, cx)));
        view.simulate_keystrokes("escape");
        assert!(!handle.is_deployed());
        view.update(|window, _| assert!(trigger.is_focused(window)));
    }

    #[gpui::test]
    async fn test_repository_worktree_picker_creates_only_in_the_displayed_checkout(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            <dyn fs::Fs>::set_global(fs.clone(), cx);
            cx.bind_keys([gpui::KeyBinding::new(
                "enter",
                menu::Confirm,
                Some("Picker"),
            )]);
        });
        let first = Path::new(path!("/projects/first/repo"));
        let selected = Path::new(path!("/projects/selected/repo"));
        let selected_head = "fedcba9876543210fedcba9876543210fedcba98";
        for (root, sha) in [
            (first, "0123456789012345678901234567890123456789"),
            (selected, selected_head),
        ] {
            fs.insert_tree(root, json!({".git": {}})).await;
            fs.set_head_for_repo(&root.join(".git"), &[], sha);
        }
        fs.set_branch_name(&first.join(".git"), Some("main"));
        let project = Project::test(fs, [first, selected], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [first_repo, selected_repo] = project.read_with(cx, |project, cx| {
            [first, selected].map(|root| {
                project
                    .repositories(cx)
                    .values()
                    .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == root)
                    .unwrap()
                    .clone()
            })
        });
        selected_repo.read_with(cx, |repo, _| {
            assert!(repo.branch.is_none());
            assert_eq!(
                repo.head_commit.as_ref().unwrap().sha.as_ref(),
                selected_head
            );
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let source = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let shown_repo = selected_repo.clone();
        let source_handle = source.downgrade();
        source.update_in(cx, |workspace, window, cx| {
            workspace.toggle_modal(window, cx, move |window, cx| {
                WorktreePicker::new_modal_for_repository(
                    project.clone(),
                    source_handle,
                    Some(shown_repo),
                    None,
                    window,
                    cx,
                )
            });
        });
        first_repo.update(cx, |repo, cx| repo.set_as_active_repository(cx));
        cx.run_until_parked();
        let picker = source.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<WorktreePicker>(cx)
                .unwrap()
                .read(cx)
                .picker
                .clone()
        });
        picker.update_in(cx, |picker, window, cx| {
            let index = picker
                .delegate
                .matches
                .iter()
                .position(|entry| matches!(entry, WorktreeEntry::CreateFromCurrentBranch))
                .expect("create based on the displayed checkout's HEAD");
            picker.set_selected_index(index, None, true, window, cx);
        });

        cx.simulate_keystrokes("enter");
        cx.run_until_parked();

        let first_worktrees = first_repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        assert_eq!(first_worktrees.len(), 1);
        assert!(first_worktrees[0].is_main);
        let selected_worktrees = selected_repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        let linked = selected_worktrees
            .iter()
            .find(|tree| !tree.is_main)
            .unwrap();
        assert_eq!(
            selected_worktrees
                .iter()
                .filter(|tree| !tree.is_main)
                .count(),
            1
        );
        multi.read_with(cx, |multi, cx| {
            assert_eq!(
                multi.workspace().read(cx).root_paths(cx),
                [Arc::<Path>::from(linked.path.as_path())]
            );
        });
    }

    #[cfg(unix)]
    #[gpui::test]
    async fn test_worktree_picker_filters_and_opens_exact_checkout_in_a_narrow_window(
        cx: &mut TestAppContext,
    ) {
        use gpui::{MouseButton, MouseDownEvent, MouseUpEvent, PlatformInput};

        init_test(cx);
        editor::test::use_production_assets(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            <dyn fs::Fs>::set_global(fs.clone(), cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([
                gpui::KeyBinding::new("enter", menu::Confirm, Some("Picker")),
                gpui::KeyBinding::new("shift-enter", menu::SecondaryConfirm, Some("Picker")),
                gpui::KeyBinding::new("escape", menu::Cancel, Some("Picker")),
            ]);
        });
        let first = PathBuf::from(path!("/projects/first/repo"));
        let selected = PathBuf::from(path!("/projects/selected/repo"));
        let peer_link = PathBuf::from(path!("/checkouts/peer/shared/repo"));
        let linked = PathBuf::from(path!("/checkouts/Étage réservé/shared/repo"));
        let detached = PathBuf::from(path!("/checkouts/detached/repo"));
        let sha = "0123456789012345678901234567890123456789";
        let detached_sha = "fedcba9876543210fedcba9876543210fedcba98";
        let branch = "feature/a-very-long-branch-name-for-a-linked-checkout";
        let reference = format!("refs/heads/{branch}");
        for (root, checkout) in [(&first, &peer_link), (&selected, &linked)] {
            let dot_git = root.join(".git");
            fs.insert_tree(root, json!({".git": {}})).await;
            fs.set_head_for_repo(&dot_git, &[], sha);
            fs.set_branch_name(&dot_git, Some("main"));
            fs.add_linked_worktree_for_repo(
                &dot_git,
                false,
                GitWorktree {
                    path: checkout.clone(),
                    ref_name: Some("refs/heads/fixture".into()),
                    sha: sha.into(),
                    is_main: false,
                    is_bare: false,
                },
            )
            .await;
            // Keep the fake admin directory flat while giving both checkouts
            // the same real slash-qualified ref.
            fs.with_git_state(&dot_git, false, |state| {
                state.refs.insert(reference.clone(), sha.to_owned());
            })
            .unwrap();
            fs.insert_file(
                &dot_git.join("worktrees/fixture/HEAD"),
                format!("ref: {reference}").into_bytes(),
            )
            .await;
        }
        let project = Project::test(fs, [first.as_path(), selected.as_path()], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [peer, repo] = project.read_with(cx, |project, cx| {
            [&first, &selected].map(|root| {
                project
                    .repositories(cx)
                    .values()
                    .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == root)
                    .unwrap()
                    .clone()
            })
        });
        repo.update(cx, |repo, _| {
            repo.create_worktree(
                git::repository::CreateWorktreeTarget::Detached {
                    base_sha: Some(detached_sha.to_owned()),
                },
                detached.clone(),
            )
        })
        .await
        .unwrap()
        .unwrap();

        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let opener = cx.update(|window, cx| {
            window.activate_window();
            let opener = workspace.read(cx).active_pane().focus_handle(cx);
            opener.focus(window, cx);
            opener
        });
        let open = |cx: &mut VisualTestContext| {
            let owner = repo.clone();
            let source = workspace.downgrade();
            let project = project.clone();
            workspace.update_in(cx, |workspace, window, cx| {
                workspace.toggle_modal(window, cx, move |window, cx| {
                    WorktreePicker::new_modal_for_repository(
                        project,
                        source,
                        Some(owner),
                        None,
                        window,
                        cx,
                    )
                });
            });
            cx.run_until_parked();
            workspace.read_with(cx, |workspace, cx| {
                workspace
                    .active_modal::<WorktreePicker>(cx)
                    .unwrap()
                    .read(cx)
                    .picker
                    .clone()
            })
        };
        let viewport = gpui::size(px(390.), px(650.));
        cx.simulate_resize(viewport);
        let picker = open(cx);
        peer.update(cx, |peer, cx| peer.set_as_active_repository(cx));
        cx.simulate_input(branch);
        cx.run_until_parked();
        let assert_target = |cx: &VisualTestContext,
                             picker: &Entity<Picker<WorktreePickerDelegate>>,
                             expected: &Path| {
            picker.read_with(cx, |picker, _| {
                let delegate = &picker.delegate;
                let paths: Vec<_> = (0..delegate.matches.len())
                    .filter_map(|index| delegate.worktree_path_at(index))
                    .collect();
                assert_eq!(paths, [expected]);
                assert_eq!(
                    delegate.worktree_path_at(delegate.selected_index),
                    Some(expected)
                );
                assert_eq!(delegate.repository.as_ref(), Some(&repo));
            });
        };
        assert_target(cx, &picker, &linked);
        for (theme, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            cx.update(|_, cx| {
                use gpui::UpdateGlobal as _;
                cx.update_global::<SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                    });
                });
                let theme = theme::ThemeRegistry::global(cx).get(theme).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            let row = cx.debug_bounds("worktree-result-row").expect("linked row");
            let marker = cx.debug_bounds("worktree-linked-marker").unwrap();
            let head = cx.debug_bounds("worktree-result-head").unwrap();
            let path = cx.debug_bounds("worktree-result-path").unwrap();
            let footer = cx.debug_bounds("worktree-footer").unwrap();
            let open_new = cx.debug_bounds("worktree-footer-open-new-window").unwrap();
            assert!((marker.size.width - px(16. * rem / 13.)).abs() <= px(0.5));
            assert!(head.right() <= path.left() && path.size.width > px(0.));
            assert!(row.left() >= px(0.) && row.right() <= viewport.width);
            assert!(open_new.left() >= footer.left() && open_new.right() <= footer.right());
            assert!(cx.debug_bounds("worktree-current-marker").is_none());
        }
        picker.update_in(cx, |picker, window, cx| {
            picker.set_query(&detached_sha[..7], window, cx);
        });
        cx.run_until_parked();
        assert_target(cx, &picker, &detached);
        assert!(cx.debug_bounds("worktree-result-head").is_some());

        picker.update_in(cx, |picker, window, cx| {
            picker.set_query(selected.to_str().unwrap(), window, cx);
        });
        cx.run_until_parked();
        assert_target(cx, &picker, &selected);
        assert!(cx.debug_bounds("worktree-current-marker").is_some());
        assert!(cx.debug_bounds("worktree-footer-current").is_some());
        assert!(cx.debug_bounds("worktree-footer-open-new-window").is_none());

        picker.update_in(cx, |picker, window, cx| {
            picker.set_query(&sha[..7], window, cx);
        });
        cx.run_until_parked();
        picker.read_with(cx, |picker, _| {
            assert!(picker.delegate.selection_invalidated);
            assert!(ambiguous_worktree_head(&picker.delegate.matches, &sha[..7]));
        });
        cx.simulate_keystrokes("enter");
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).is_some()
        }));
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        cx.update(|window, _| assert!(opener.is_focused(window)));

        let picker = open(cx);
        let windows = cx.update(|_, cx| cx.windows().len());
        cx.simulate_input(linked.join("missing").to_str().unwrap());
        cx.run_until_parked();
        picker.read_with(cx, |picker, _| assert!(picker.delegate.matches.is_empty()));
        cx.simulate_keystrokes("enter");
        assert_eq!(cx.update(|_, cx| cx.windows().len()), windows);

        picker.update_in(cx, |picker, window, cx| {
            picker.set_query(linked.to_str().unwrap(), window, cx);
        });
        cx.run_until_parked();
        assert_target(cx, &picker, &linked);

        let open_new = "worktree-footer-open-new-window";
        let position = cx.debug_bounds(open_new).unwrap().center();
        cx.simulate_mouse_move(position, None, Modifiers::none());
        cx.update(|window, cx| {
            window.dispatch_event(
                PlatformInput::MouseDown(MouseDownEvent {
                    position,
                    button: MouseButton::Left,
                    modifiers: Modifiers::none(),
                    click_count: 1,
                    first_mouse: false,
                }),
                cx,
            );
            picker.update(cx, |picker, cx| {
                picker.set_query(&detached_sha[..7], window, cx)
            });
        });
        cx.run_until_parked();
        assert_target(cx, &picker, &detached);
        let position = cx.debug_bounds(open_new).unwrap().center();
        cx.update(|window, cx| {
            window.dispatch_event(
                PlatformInput::MouseUp(MouseUpEvent {
                    position,
                    button: MouseButton::Left,
                    modifiers: Modifiers::none(),
                    click_count: 1,
                }),
                cx,
            );
        });
        cx.run_until_parked();
        assert_eq!(cx.update(|_, cx| cx.windows().len()), windows);
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).is_some()
        }));

        picker.update_in(cx, |picker, window, cx| {
            picker.set_query(linked.to_str().unwrap(), window, cx);
        });
        cx.run_until_parked();
        assert_target(cx, &picker, &linked);
        cx.simulate_keystrokes("shift-enter");
        cx.run_until_parked();

        let opened = cx.update(|_, cx| {
            cx.windows()
                .into_iter()
                .filter_map(|window| window.downcast::<MultiWorkspace>())
                .filter_map(|window| window.read(cx).ok())
                .map(|multi| multi.workspace().clone())
                .filter(|candidate| candidate != &workspace)
                .collect::<Vec<_>>()
        });
        assert_eq!(opened.len(), 1);
        assert_eq!(
            opened[0].read_with(cx, |workspace, cx| workspace.root_paths(cx)),
            [Arc::<Path>::from(linked)]
        );
        let original = workspace.read_with(cx, |workspace, cx| workspace.root_paths(cx));
        assert_eq!(original.len(), 2);
        assert!(original.iter().any(|root| root.as_ref() == first));
        assert!(original.iter().any(|root| root.as_ref() == selected));
    }

    #[gpui::test]
    async fn test_worktree_picker_refresh_does_not_retarget_keyboard_actions(
        cx: &mut TestAppContext,
    ) {
        let (_, _, repository, selected_path, mut cx) = init_worktree_picker_test(cx).await;
        let earlier = selected_path.with_file_name("another-wt");
        let neighbor = selected_path.with_file_name("later-wt");
        let (workspace, opener) = cx.update(|window, cx| {
            cx.bind_keys([
                gpui::KeyBinding::new("enter", menu::Confirm, Some("Picker")),
                gpui::KeyBinding::new("shift-enter", menu::SecondaryConfirm, Some("Picker")),
                gpui::KeyBinding::new("escape", menu::Cancel, Some("Picker")),
                gpui::KeyBinding::new("delete", DeleteWorktree, Some("WorktreePicker")),
            ]);
            let multi = window.root::<MultiWorkspace>().flatten().unwrap();
            let workspace = multi.read(cx).workspace().clone();
            let opener = workspace.read(cx).active_pane().focus_handle(cx);
            opener.focus(window, cx);
            workspace.update(cx, |workspace, cx| {
                let project = workspace.project().clone();
                let workspace_handle = workspace.weak_handle();
                workspace.toggle_modal(window, cx, move |window, cx| {
                    WorktreePicker::new_modal(project, workspace_handle, None, window, cx)
                });
            });
            (workspace, opener)
        });
        cx.run_until_parked();
        let popup = workspace.read_with(&cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).unwrap()
        });
        let index = worktree_index(&popup, &selected_path, &mut cx);
        popup.update_in(&mut cx, |popup, window, cx| {
            popup.picker.update(cx, |picker, cx| {
                picker.set_selected_index(index, None, true, window, cx);
            });
        });

        for path in [&earlier, &neighbor] {
            repository
                .update(&mut cx, |repo, _| {
                    repo.create_worktree(
                        git::repository::CreateWorktreeTarget::NewBranch {
                            branch_name: path.file_name().unwrap().to_str().unwrap().to_owned(),
                            base_sha: Some("deadbeef".to_string()),
                        },
                        path.to_path_buf(),
                    )
                })
                .await
                .unwrap()
                .unwrap();
        }
        async fn refresh(
            popup: &Entity<WorktreePicker>,
            repository: &Entity<Repository>,
            cx: &mut VisualTestContext,
        ) {
            let worktrees = repository
                .update(cx, |repo, _| repo.worktrees())
                .await
                .unwrap()
                .unwrap();
            popup.update_in(cx, |popup, window, cx| {
                popup.picker.update(cx, |picker, cx| {
                    let delegate = &mut picker.delegate;
                    let previous_generation = delegate.worktree_list_generation;
                    let previous_rows = delegate.all_worktrees.clone();
                    delegate.worktree_list_generation += 1;
                    assert!(delegate.accept_worktree_list(previous_generation + 1, worktrees));
                    assert!(!delegate.accept_worktree_list(previous_generation, previous_rows));
                    picker.refresh(window, cx);
                });
            });
            cx.run_until_parked();
        }

        refresh(&popup, &repository, &mut cx).await;
        let selected_index = popup.read_with(&cx, |popup, cx| {
            let delegate = &popup.picker.read(cx).delegate;
            assert_ne!(delegate.selected_index, index);
            assert_eq!(
                delegate.worktree_path_at(delegate.selected_index),
                Some(selected_path.as_path())
            );
            delegate.selected_index
        });

        repository
            .update(&mut cx, |repo, _| {
                repo.remove_worktree(selected_path.clone(), false)
            })
            .await
            .unwrap()
            .unwrap();
        refresh(&popup, &repository, &mut cx).await;

        popup.read_with(&cx, |popup, cx| {
            let delegate = &popup.picker.read(cx).delegate;
            assert_eq!(
                delegate.worktree_path_at(selected_index),
                Some(neighbor.as_path())
            );
            assert!(delegate.selection_invalidated);
        });

        cx.simulate_keystrokes("shift-enter delete enter");
        cx.run_until_parked();
        assert_eq!(
            workspace.read_with(&cx, |workspace, cx| workspace
                .active_modal::<WorktreePicker>(cx)),
            Some(popup)
        );
        assert!(repo_contains_worktree(&repository, &neighbor, &mut cx).await);

        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        assert!(workspace.read_with(&cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).is_none()
        }));
        cx.update(|window, _| assert!(opener.is_focused(window)));
    }

    #[gpui::test]
    async fn test_current_checkout_opened_from_a_subdirectory_has_no_open_action(
        cx: &mut TestAppContext,
    ) {
        let (fs, _, _, checkout, mut cx) = init_worktree_picker_test(cx).await;
        let child = checkout.join("packages").join("frontend");
        fs.insert_tree(&child, json!({"file.txt": "nested project"}))
            .await;
        let project = Project::test(fs, [child.as_path()], &mut cx.cx).await;
        project
            .update(&mut cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let window = cx
            .cx
            .add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let mut cx = VisualTestContext::from_window(window.into(), &mut cx.cx);
        let (workspace, opener) = cx.update(|window, cx| {
            cx.bind_keys([
                gpui::KeyBinding::new("enter", menu::Confirm, Some("Picker")),
                gpui::KeyBinding::new("shift-enter", menu::SecondaryConfirm, Some("Picker")),
            ]);
            window.activate_window();
            let multi = window.root::<MultiWorkspace>().flatten().unwrap();
            let workspace = multi.read(cx).workspace().clone();
            let opener = workspace.read(cx).active_pane().focus_handle(cx);
            opener.focus(window, cx);
            workspace.update(cx, |workspace, cx| {
                let workspace_handle = workspace.weak_handle();
                let repo = project.read(cx).active_repository(cx).unwrap();
                assert_eq!(repo.read(cx).work_directory_abs_path.as_ref(), checkout);
                workspace.toggle_modal(window, cx, move |window, cx| {
                    WorktreePicker::new_modal_for_repository(
                        project,
                        workspace_handle,
                        Some(repo),
                        None,
                        window,
                        cx,
                    )
                });
            });
            (workspace, opener)
        });
        cx.run_until_parked();
        let popup = workspace.read_with(&cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).unwrap()
        });
        let index = worktree_index(&popup, &checkout, &mut cx);
        popup.update_in(&mut cx, |popup, window, cx| {
            popup.picker.update(cx, |picker, cx| {
                assert!(!picker.delegate.project_worktree_paths.contains(&checkout));
                assert!(picker.delegate.active_worktree_paths.contains(&checkout));
                picker.set_selected_index(index, None, true, window, cx);
            });
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("worktree-footer-current").is_some());
        assert!(cx.debug_bounds("worktree-footer-open").is_none());
        assert!(cx.debug_bounds("worktree-footer-open-new-window").is_none());
        let windows = cx.update(|_, cx| cx.windows().len());

        cx.simulate_keystrokes("shift-enter");
        assert_eq!(
            workspace.read_with(&cx, |workspace, cx| workspace
                .active_modal::<WorktreePicker>(cx)),
            Some(popup),
        );
        assert_eq!(cx.update(|_, cx| cx.windows().len()), windows);

        cx.simulate_keystrokes("enter");
        assert!(workspace.read_with(&cx, |workspace, cx| {
            workspace.active_modal::<WorktreePicker>(cx).is_none()
                && workspace.root_paths(cx) == [Arc::<Path>::from(child)]
        }));
        cx.update(|window, _| assert!(opener.is_focused(window)));
    }

    #[gpui::test]
    async fn test_worktree_opened_through_a_subdirectory_cannot_be_deleted(
        cx: &mut TestAppContext,
    ) {
        let (_, worktree_picker, repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;
        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);

        cx.update(|window, cx| {
            worktree_picker.update(cx, |worktree_picker, cx| {
                worktree_picker.picker.update(cx, |picker, cx| {
                    picker
                        .delegate
                        .project_worktree_paths
                        .insert(worktree_path.join("packages").join("frontend"));
                    picker.delegate.delete_worktree(index, true, window, cx);
                });
            });
        });
        cx.run_until_parked();

        assert!(repo_contains_worktree(&repository, &worktree_path, &mut cx).await);
    }

    #[gpui::test]
    async fn test_worktree_with_a_file_open_in_a_hidden_root_cannot_be_deleted(
        cx: &mut TestAppContext,
    ) {
        let (fs, worktree_picker, repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;
        let hidden_directory = worktree_path.join("subdir");
        fs.insert_tree(&hidden_directory, json!({"hidden.txt": "open file"}))
            .await;
        let file_path = hidden_directory.join("hidden.txt");
        let other_project = Project::test(fs, [], &mut cx.cx).await;
        let other_workspace = cx.update(|window, cx| {
            let multi_workspace = window.root::<MultiWorkspace>().flatten().unwrap();
            let other_workspace = cx.new(|cx| Workspace::test_new(other_project, window, cx));
            multi_workspace.update(cx, |multi_workspace, cx| {
                multi_workspace.add(other_workspace.clone(), window, cx);
            });
            other_workspace
        });
        let item = other_workspace
            .update_in(&mut cx, |workspace, window, cx| {
                workspace.open_abs_path(
                    file_path,
                    workspace::OpenOptions {
                        visible: Some(workspace::OpenVisible::None),
                        ..Default::default()
                    },
                    window,
                    cx,
                )
            })
            .await
            .expect("fixture file opens");
        cx.run_until_parked();
        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        cx.update(|window, cx| {
            assert!(item.project_path(cx).is_some());
            assert!(
                other_workspace
                    .read(cx)
                    .project()
                    .read(cx)
                    .visible_worktrees(cx)
                    .next()
                    .is_none()
            );
            worktree_picker.update(cx, |worktree_picker, cx| {
                worktree_picker.picker.update(cx, |picker, cx| {
                    picker.delegate.delete_worktree(index, true, window, cx);
                });
            });
        });
        cx.run_until_parked();
        assert!(repo_contains_worktree(&repository, &worktree_path, &mut cx).await);
    }

    #[gpui::test]
    async fn test_worktree_opened_in_another_project_group_cannot_be_deleted(
        cx: &mut TestAppContext,
    ) {
        let (fs, worktree_picker, repository, worktree_path, mut visual_cx) =
            init_worktree_picker_test(cx).await;
        let subdirectory = worktree_path.join("packages").join("frontend");
        fs.insert_tree(&subdirectory, json!({"file.txt": "frontend"}))
            .await;
        fs.insert_tree(path!("/root/other"), json!({"file.txt": "other"}))
            .await;
        fs.with_git_state(path!("/root/project/.git").as_ref(), true, |state| {
            state
                .worktrees_requiring_force_delete
                .insert(worktree_path.clone());
        })
        .unwrap();
        let other_project = Project::test(
            fs,
            [subdirectory.as_path(), path!("/root/other").as_ref()],
            cx,
        )
        .await;
        let index = worktree_index(&worktree_picker, &worktree_path, &mut visual_cx);
        visual_cx.update(|window, cx| {
            worktree_picker.update(cx, |worktree_picker, cx| {
                worktree_picker.picker.update(cx, |picker, cx| {
                    picker.delegate.delete_worktree(index, false, window, cx);
                });
            });
        });
        visual_cx.run_until_parked();
        assert!(visual_cx.has_pending_prompt());

        visual_cx.update(|window, cx| {
            let multi_workspace = window.root::<MultiWorkspace>().flatten().unwrap();
            let other_workspace = cx.new(|cx| Workspace::test_new(other_project, window, cx));
            multi_workspace.update(cx, |multi_workspace, cx| {
                multi_workspace.add(other_workspace, window, cx);
            });
            worktree_picker.update(cx, |worktree_picker, cx| {
                worktree_picker.picker.update(cx, |picker, cx| {
                    assert!(
                        !picker
                            .delegate
                            .project_worktree_paths
                            .contains(&subdirectory)
                    );
                    picker.delegate.delete_worktree(index, true, window, cx);
                });
            });
        });
        visual_cx.simulate_prompt_answer("Force Delete");
        visual_cx.run_until_parked();

        assert!(repo_contains_worktree(&repository, &worktree_path, &mut visual_cx).await);
    }

    fn picker_contains_worktree(
        worktree_picker: &Entity<WorktreePicker>,
        worktree_path: &Path,
        cx: &mut VisualTestContext,
    ) -> bool {
        worktree_picker.update(cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                picker.delegate.all_worktrees.iter().any(|worktree| {
                    worktree.path == *worktree_path
                }) && picker.delegate.matches.iter().any(|entry| {
                    matches!(entry, WorktreeEntry::Worktree { worktree, .. } if worktree.path == *worktree_path)
                })
            })
        })
    }

    fn deleting_worktree_paths(
        worktree_picker: &Entity<WorktreePicker>,
        cx: &mut VisualTestContext,
    ) -> HashSet<PathBuf> {
        worktree_picker.update(cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                picker.delegate.deleting_worktree_paths.clone()
            })
        })
    }

    async fn repo_contains_worktree(
        repository: &Entity<project::git_store::Repository>,
        worktree_path: &Path,
        cx: &mut VisualTestContext,
    ) -> bool {
        let worktrees = repository
            .update(cx, |repository, _| repository.worktrees())
            .await
            .unwrap()
            .unwrap();
        worktrees
            .iter()
            .any(|worktree| worktree.path == *worktree_path)
    }

    #[gpui::test]
    async fn test_delete_worktree_marks_row_pending_immediately(cx: &mut TestAppContext) {
        let (_, worktree_picker, _repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.delete_worktree(index, false, window, cx);
            })
        });

        let pending_paths = deleting_worktree_paths(&worktree_picker, &mut cx);
        assert_eq!(pending_paths.len(), 1);
        assert!(pending_paths.contains(&worktree_path));

        cx.run_until_parked();
    }

    #[gpui::test]
    async fn test_delete_worktree_clears_pending_and_removes_row_on_success(
        cx: &mut TestAppContext,
    ) {
        let (_, worktree_picker, repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.delete_worktree(index, false, window, cx);
            })
        });
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).contains(&worktree_path));

        cx.run_until_parked();

        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).is_empty());
        assert!(!picker_contains_worktree(
            &worktree_picker,
            &worktree_path,
            &mut cx
        ));
        assert!(
            !repo_contains_worktree(&repository, &worktree_path, &mut cx).await,
            "worktree should be removed after successful delete"
        );
    }

    #[gpui::test]
    async fn test_remote_default_branch_is_preferred_create_target(cx: &mut TestAppContext) {
        let (_fs, worktree_picker, _repository, _worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                assert_eq!(picker.delegate.selected_index, 0);
                match picker.delegate.matches.first() {
                    Some(WorktreeEntry::CreateFromDefaultBranch { default_branch }) => {
                        assert_eq!(default_branch.display_name(), "origin/main");
                    }
                    _ => panic!("remote default branch should be the first create target"),
                }
            })
        });

        let update_matches = worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker
                    .delegate
                    .update_matches("feature".to_string(), window, cx)
            })
        });
        update_matches.await;
        cx.run_until_parked();

        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker
                .picker
                .update(cx, |picker, _| match picker.delegate.matches.first() {
                    Some(WorktreeEntry::CreateNamed {
                        from_branch: Some(default_branch),
                        ..
                    }) => {
                        assert_eq!(default_branch.display_name(), "origin/main");
                    }
                    _ => panic!("named worktree creation should prefer the remote default branch"),
                })
        });
    }

    #[gpui::test]
    async fn test_current_branch_create_target_is_shown_without_default_branch(
        cx: &mut TestAppContext,
    ) {
        let (_fs, worktree_picker, _repository, _worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.default_branch = None;
                picker.refresh(window, cx);
            });
        });
        cx.run_until_parked();

        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                assert!(matches!(
                    picker.delegate.matches.first(),
                    Some(WorktreeEntry::CreateFromCurrentBranch)
                ));
                assert!(
                    !picker.delegate.matches.iter().any(|entry| matches!(
                        entry,
                        WorktreeEntry::CreateFromDefaultBranch { .. }
                    ))
                );
            });
        });
    }

    #[gpui::test]
    async fn test_delete_dirty_worktree_prompts_for_force_delete(cx: &mut TestAppContext) {
        let (fs, worktree_picker, repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        fs.with_git_state(path!("/root/project/.git").as_ref(), true, |state| {
            state
                .worktrees_requiring_force_delete
                .insert(worktree_path.clone());
        })
        .expect("failed to mark test worktree as requiring force delete");

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.delete_worktree(index, false, window, cx);
            })
        });
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).contains(&worktree_path));

        cx.run_until_parked();
        assert!(cx.has_pending_prompt());
        assert!(
            !deleting_worktree_paths(&worktree_picker, &mut cx).contains(&worktree_path),
            "pending delete state should clear while waiting for force-delete confirmation"
        );

        cx.simulate_prompt_answer("Force Delete");
        cx.run_until_parked();

        assert!(!cx.has_pending_prompt());
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).is_empty());
        assert!(!picker_contains_worktree(
            &worktree_picker,
            &worktree_path,
            &mut cx
        ));
        assert!(
            !repo_contains_worktree(&repository, &worktree_path, &mut cx).await,
            "worktree should be removed after confirming force delete"
        );
    }

    #[gpui::test]
    async fn test_duplicate_delete_worktree_is_ignored_while_pending(cx: &mut TestAppContext) {
        let (fs, worktree_picker, _repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        fs.with_git_state(path!("/root/project/.git").as_ref(), true, |state| {
            state
                .worktrees_requiring_force_delete
                .insert(worktree_path.clone());
        })
        .expect("failed to mark test worktree as requiring force delete");

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.delete_worktree(index, false, window, cx);
                picker.delegate.delete_worktree(index, false, window, cx);
            })
        });

        let pending_paths = deleting_worktree_paths(&worktree_picker, &mut cx);
        assert_eq!(pending_paths.len(), 1);
        assert!(pending_paths.contains(&worktree_path));

        cx.run_until_parked();
        assert!(cx.has_pending_prompt());
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).is_empty());

        cx.simulate_prompt_answer("Cancel");
        cx.run_until_parked();

        assert!(!cx.has_pending_prompt());
        assert!(picker_contains_worktree(
            &worktree_picker,
            &worktree_path,
            &mut cx
        ));
    }

    #[gpui::test]
    async fn test_selected_deleting_worktree_cannot_be_opened(cx: &mut TestAppContext) {
        let (_, worktree_picker, _repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        let subscription = cx.update(|_, cx| {
            cx.subscribe(&worktree_picker, |_, _: &DismissEvent, _| {
                panic!("DismissEvent should not be emitted for a deleting worktree");
            })
        });

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.selected_index = index;
                picker.delegate.delete_worktree(index, false, window, cx);
                picker.delegate.confirm(false, window, cx);
            })
        });

        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).contains(&worktree_path));

        drop(subscription);
        cx.run_until_parked();
    }

    #[gpui::test]
    async fn test_force_delete_worktree_deletes_without_prompt(cx: &mut TestAppContext) {
        let (fs, worktree_picker, repository, worktree_path, mut cx) =
            init_worktree_picker_test(cx).await;

        fs.with_git_state(path!("/root/project/.git").as_ref(), true, |state| {
            state
                .worktrees_requiring_force_delete
                .insert(worktree_path.clone());
        })
        .expect("failed to mark test worktree as requiring force delete");

        let index = worktree_index(&worktree_picker, &worktree_path, &mut cx);
        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker.delegate.modifiers = Modifiers::alt();
                picker.delegate.delete_worktree(index, true, window, cx);
            })
        });
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).contains(&worktree_path));

        cx.run_until_parked();

        assert!(!cx.has_pending_prompt());
        assert!(deleting_worktree_paths(&worktree_picker, &mut cx).is_empty());
        assert!(!picker_contains_worktree(
            &worktree_picker,
            &worktree_path,
            &mut cx
        ));
        assert!(
            !repo_contains_worktree(&repository, &worktree_path, &mut cx).await,
            "worktree should be removed by explicit force delete"
        );
    }

    #[gpui::test]
    async fn test_open_worktrees_are_grouped_under_section_header(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/root"),
            json!({
                "project": {
                    ".git": {},
                    "file.txt": "buffer_text",
                },
                "worktrees": {},
            }),
        )
        .await;
        fs.set_head_for_repo(
            path!("/root/project/.git").as_ref(),
            &[("file.txt", "buffer_text".to_string())],
            "deadbeef",
        );

        let project = Project::test(fs.clone(), [path!("/root/project").as_ref()], cx).await;
        cx.executor().run_until_parked();

        let repository = project.read_with(cx, |project, cx| {
            project.repositories(cx).values().next().unwrap().clone()
        });
        let second_worktree_path = PathBuf::from(path!("/root/worktrees/second-wt"));

        cx.update(|cx| {
            repository.update(cx, |repository, _| {
                repository.create_worktree(
                    git::repository::CreateWorktreeTarget::NewBranch {
                        branch_name: "second-wt".to_string(),
                        base_sha: Some("deadbeef".to_string()),
                    },
                    second_worktree_path.clone(),
                )
            })
        })
        .await
        .unwrap()
        .unwrap();

        // Open the second worktree as a visible worktree of the active project so
        // that two worktrees of the same repo are open in this window.
        project
            .update(cx, |project, cx| {
                project.create_worktree(&second_worktree_path, true, cx)
            })
            .await
            .unwrap();
        cx.executor().run_until_parked();

        let window_handle =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = window_handle
            .read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone())
            .unwrap();

        let mut cx = VisualTestContext::from_window(window_handle.into(), cx);
        let worktree_picker = cx.update(|window, cx| {
            cx.new(|cx| WorktreePicker::new(project, workspace.downgrade(), window, cx))
        });
        cx.run_until_parked();

        let project_path = PathBuf::from(path!("/root/project"));
        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                let matches = &picker.delegate.matches;

                let header_index = matches
                    .iter()
                    .position(|entry| {
                        matches!(entry, WorktreeEntry::SectionHeader(label) if label.as_ref() == "This Window")
                    })
                    .expect("section header should be present when multiple worktrees are open");

                let grouped_paths: Vec<&Path> = matches[header_index + 1..]
                    .iter()
                    .map_while(|entry| match entry {
                        WorktreeEntry::Worktree { worktree, .. } => Some(worktree.path.as_path()),
                        _ => None,
                    })
                    .collect();

                assert!(
                    grouped_paths.contains(&project_path.as_path()),
                    "main worktree should be grouped under the header"
                );
                assert!(
                    grouped_paths.contains(&second_worktree_path.as_path()),
                    "second open worktree should be grouped under the header"
                );
            })
        });
    }

    #[gpui::test]
    async fn test_remove_open_worktree_workspace_from_window(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/root"),
            json!({
                "project": {
                    ".git": {},
                    "file.txt": "buffer_text",
                },
                "worktrees": {},
            }),
        )
        .await;
        fs.set_head_for_repo(
            path!("/root/project/.git").as_ref(),
            &[("file.txt", "buffer_text".to_string())],
            "deadbeef",
        );

        let project = Project::test(fs.clone(), [path!("/root/project").as_ref()], cx).await;
        cx.executor().run_until_parked();

        let repository = project.read_with(cx, |project, cx| {
            project.repositories(cx).values().next().unwrap().clone()
        });
        let worktree_path = PathBuf::from(path!("/root/worktrees/open-wt"));
        cx.update(|cx| {
            repository.update(cx, |repository, _| {
                repository.create_worktree(
                    git::repository::CreateWorktreeTarget::NewBranch {
                        branch_name: "open-wt".to_string(),
                        base_sha: Some("deadbeef".to_string()),
                    },
                    worktree_path.clone(),
                )
            })
        })
        .await
        .unwrap()
        .unwrap();

        let worktree_project = Project::test(fs.clone(), [worktree_path.as_path()], cx).await;
        cx.executor().run_until_parked();

        let main_group_key = project.read_with(cx, |project, cx| project.project_group_key(cx));
        let worktree_group_key =
            worktree_project.read_with(cx, |project, cx| project.project_group_key(cx));
        assert_eq!(
            main_group_key, worktree_group_key,
            "the worktree workspace should belong to the same project group as the main repo"
        );

        let window_handle =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = window_handle
            .read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone())
            .unwrap();
        let worktree_workspace = window_handle
            .update(cx, |multi_workspace, window, cx| {
                let worktree_workspace =
                    cx.new(|cx| Workspace::test_new(worktree_project.clone(), window, cx));
                multi_workspace.add(worktree_workspace.clone(), window, cx);
                worktree_workspace
            })
            .unwrap();

        let mut cx = VisualTestContext::from_window(window_handle.into(), cx);
        let worktree_picker = cx.update(|window, cx| {
            cx.new(|cx| WorktreePicker::new(project, workspace.downgrade(), window, cx))
        });
        cx.run_until_parked();

        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                assert!(
                    picker
                        .delegate
                        .project_worktree_paths
                        .contains(&worktree_path),
                    "the worktree should be considered open in this window"
                );
            })
        });

        worktree_picker.update_in(&mut cx, |worktree_picker, window, cx| {
            worktree_picker.picker.update(cx, |picker, cx| {
                picker
                    .delegate
                    .remove_worktree_from_window(&worktree_path, window, cx);
            })
        });
        cx.run_until_parked();

        window_handle
            .read_with(&cx, |multi_workspace, _| {
                assert!(
                    multi_workspace
                        .workspaces()
                        .all(|workspace| *workspace != worktree_workspace),
                    "the worktree workspace should be removed from the window"
                );
            })
            .unwrap();

        worktree_picker.update(&mut cx, |worktree_picker, cx| {
            worktree_picker.picker.update(cx, |picker, _| {
                assert!(
                    !picker
                        .delegate
                        .project_worktree_paths
                        .contains(&worktree_path),
                    "the worktree should no longer be considered open in this window"
                );
            })
        });

        assert!(
            repo_contains_worktree(&repository, &worktree_path, &mut cx).await,
            "removing the worktree from the window should not delete the git worktree"
        );
    }
}
