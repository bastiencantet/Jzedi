use crate::{
    branch_diff::BranchDiff,
    diff_multibuffer::{ComparisonWhitespace, DiffMultibuffer},
    git_panel::{GitPanelAddon, GitStatusEntry},
    staged_diff::StagedDiff,
    unstaged_diff::UnstagedDiff,
};
use anyhow::{Context as _, Result};
use buffer_diff::DiffHunkSecondaryStatus;
use editor::{
    DefaultDiffHunkRenderer, DiffHighlightMode, DiffStyleControls, Editor, EditorEvent,
    SplittableEditor,
    actions::{GoToHunk, GoToPreviousHunk, SendReviewToAgent, ToggleSoftWrap},
};
use git::{Commit, StageAll, StageAndNext, ToggleStaged, UnstageAll, UnstageAndNext};
use git_ui_core::{
    diff_controls::{
        DiffLineNumbers, ResetDiffWhitespaces, ToggleDiffLineNumbers, ToggleDiffWhitespaces,
        diff_action_button, diff_display_dropdown, diff_highlight_entries, diff_hunk_status,
        diff_line_numbers_button, diff_soft_wrap_button, diff_whitespace_entries,
        toggled_diff_whitespace,
    },
    notifications::show_error_toast,
};
use gpui::{
    Action, App, AppContext as _, Entity, EventEmitter, FocusHandle, Focusable, Render,
    Subscription, Task, WeakEntity, actions,
};
use language::Capability;
use multi_buffer::MultiBuffer;
use project::{
    Project, ProjectPath,
    git_store::{
        Repository,
        diff_buffer_list::{self, DiffBase},
    },
};
use schemars::JsonSchema;
use serde::Deserialize;
use settings::{GitDiffBaseSetting, ShowWhitespaceSetting};
use std::any::{Any, TypeId};
use std::sync::Arc;
use ui::{DiffStat, IconPosition, Tooltip, prelude::*};
use workspace::{
    ItemNavHistory, SerializableItem, ToolbarItemEvent, ToolbarItemLocation, ToolbarItemView,
    Workspace,
    item::{Item, ItemEvent, ItemHandle, SaveOptions},
    searchable::SearchableItemHandle,
};
use zed_actions::git as git_actions;

actions!(
    git,
    [
        /// Shows the diff against the configured diff base: working changes
        /// relative to HEAD, or all branch changes relative to the default
        /// branch, following the `git.diff_base` setting.
        Diff,
        /// Shows working changes relative to HEAD.
        DiffHead,
        /// Toggles the git diff base between HEAD and the default branch.
        ToggleDiffBase,
        /// Adds files to the git staging area.
        Add,
        /// Opens a new agent thread with the branch diff for review.
        ReviewDiff,
        LeaderAndFollower,
        /// Compare with a specific branch
        CompareWithBranch,
    ]
);

/// Shows the diff between the working directory and your default
/// branch (typically main or master).
#[derive(PartialEq, Clone, Deserialize, Default, JsonSchema, Action)]
#[action(namespace = git, name = "DiffBranch", deprecated_aliases = ["git::BranchDiff"])]
pub(crate) struct DeployBranchDiff;

pub struct ProjectDiff {
    project: Entity<Project>,
    workspace: WeakEntity<Workspace>,
    diff: Entity<DiffMultibuffer>,
    line_numbers: DiffLineNumbers,
    _diff_observation: Subscription,
}

impl ProjectDiff {
    pub(crate) fn register(workspace: &mut Workspace, cx: &mut Context<Workspace>) {
        workspace.register_action(Self::deploy);
        workspace.register_action(|workspace, _: &DiffHead, window, cx| {
            Self::deploy_at(workspace, None, window, cx);
        });
        workspace.register_action(|workspace, _: &ToggleDiffBase, _window, cx| {
            settings::update_settings_file(
                workspace.app_state().fs.clone(),
                cx,
                move |settings, _| {
                    let git = settings.git.get_or_insert_default();
                    git.diff_base = Some(match git.diff_base.unwrap_or_default() {
                        GitDiffBaseSetting::Head => GitDiffBaseSetting::DefaultBranch,
                        GitDiffBaseSetting::DefaultBranch => GitDiffBaseSetting::Head,
                    });
                },
            );
        });
        workspace.register_action(
            |workspace, _: &git_actions::ViewUncommittedChanges, window, cx| {
                Self::deploy_at(workspace, None, window, cx);
            },
        );
        workspace.register_action(
            |workspace, _: &git_actions::ViewUnstagedChanges, window, cx| {
                UnstagedDiff::deploy_at(workspace, None, window, cx);
            },
        );
        workspace.register_action(
            |workspace, _: &git_actions::ViewStagedChanges, window, cx| {
                StagedDiff::deploy_at(workspace, None, window, cx);
            },
        );
        workspace.register_action(|workspace, _: &Add, window, cx| {
            Self::deploy_at(workspace, None, window, cx);
        });
        workspace::register_serializable_item::<ProjectDiff>(cx);
    }

    fn deploy(
        workspace: &mut Workspace,
        _: &Diff,
        window: &mut Window,
        cx: &mut Context<Workspace>,
    ) {
        let project = workspace.project().clone();
        if project.read(cx).git_store().read(cx).diff_base() == GitDiffBaseSetting::DefaultBranch {
            BranchDiff::deploy_branch_diff(workspace, window, cx);
            return;
        }
        Self::deploy_at(workspace, None, window, cx)
    }

    pub fn deploy_at(
        workspace: &mut Workspace,
        entry: Option<GitStatusEntry>,
        window: &mut Window,
        cx: &mut Context<Workspace>,
    ) {
        telemetry::event!(
            "Git Diff Opened",
            source = if entry.is_some() {
                "Git Panel"
            } else {
                "Action"
            }
        );
        let intended_repo = workspace.project().read(cx).active_repository(cx);

        let existing = workspace.items_of_type::<Self>(cx).next();
        let project_diff = if let Some(existing) = existing {
            existing.update(cx, |project_diff, cx| {
                project_diff.move_to_beginning(window, cx);
            });

            workspace.activate_item(&existing, true, true, window, cx);
            existing
        } else {
            let workspace_handle = cx.entity();
            let project_diff =
                cx.new(|cx| Self::new(workspace.project().clone(), workspace_handle, window, cx));
            workspace.add_item_to_active_pane(
                Box::new(project_diff.clone()),
                None,
                true,
                window,
                cx,
            );
            project_diff
        };

        if let Some(intended) = &intended_repo {
            let needs_switch = project_diff.read(cx).repo(cx).as_ref() != Some(intended);
            if needs_switch {
                project_diff.update(cx, |project_diff, cx| {
                    project_diff.set_repo(Some(intended.clone()), cx);
                });
            }
        }

        if let (Some(entry), Some(repository)) = (entry, intended_repo.as_ref()) {
            project_diff.update(cx, |project_diff, cx| {
                project_diff.move_to_entry(entry, repository, window, cx);
            })
        }
    }

    pub fn deploy_at_project_path(
        workspace: &mut Workspace,
        project_path: ProjectPath,
        window: &mut Window,
        cx: &mut Context<Workspace>,
    ) {
        telemetry::event!("Git Diff Opened", source = "Agent Panel");
        let project = workspace.project().read(cx);
        let target_repo = project
            .git_store()
            .read(cx)
            .repository_and_path_for_project_path(&project_path, cx)
            .map(|(repo, _)| repo);
        let Some(target_repo) = target_repo else {
            return;
        };
        let existing = workspace.items_of_type::<Self>(cx).next();
        let project_diff = if let Some(existing) = existing {
            workspace.activate_item(&existing, true, true, window, cx);
            existing
        } else {
            let workspace_handle = cx.entity();
            let project_diff =
                cx.new(|cx| Self::new(workspace.project().clone(), workspace_handle, window, cx));
            workspace.add_item_to_active_pane(
                Box::new(project_diff.clone()),
                None,
                true,
                window,
                cx,
            );
            project_diff
        };
        project_diff.update(cx, |project_diff, cx| {
            project_diff.set_repo(Some(target_repo), cx);
            project_diff.move_to_project_path(&project_path, window, cx);
        });
    }

    pub fn autoscroll(&self, cx: &mut Context<Self>) {
        self.diff.update(cx, |diff, cx| diff.autoscroll(cx));
    }

    fn new(
        project: Entity<Project>,
        workspace: Entity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let git_store = project.read(cx).git_store().clone();
        let branch_diff =
            cx.new(|cx| diff_buffer_list::DiffBufferList::new(DiffBase::Head, git_store, None, cx));
        Self::new_impl(branch_diff, project, workspace, window, cx)
    }

    fn new_impl(
        branch_diff: Entity<diff_buffer_list::DiffBufferList>,
        project: Entity<Project>,
        workspace: Entity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let workspace_handle = workspace.downgrade();
        let diff = cx.new(|cx| {
            DiffMultibuffer::new(
                branch_diff,
                Capability::ReadWrite,
                "No uncommitted changes",
                move |editor, cx| {
                    editor.set_diff_hunk_renderer(Some(Arc::new(DefaultDiffHunkRenderer)), cx);
                    editor.rhs_editor().update(cx, |rhs_editor, _cx| {
                        rhs_editor.set_read_only(false);
                        rhs_editor.register_addon(GitPanelAddon {
                            workspace: workspace_handle,
                        });
                    });
                },
                project.clone(),
                workspace.clone(),
                window,
                cx,
            )
        });
        Self::from_diff(diff, project, workspace, cx)
    }

    fn from_diff(
        diff: Entity<DiffMultibuffer>,
        project: Entity<Project>,
        workspace: Entity<Workspace>,
        cx: &mut Context<Self>,
    ) -> Self {
        let observation = cx.observe(&diff, |_, _, cx| cx.notify());
        let line_numbers = DiffLineNumbers::new(diff.read(cx).editor().clone(), cx);
        Self {
            project,
            workspace: workspace.downgrade(),
            diff,
            line_numbers,
            _diff_observation: observation,
        }
    }

    fn display_options_available(&self, cx: &App) -> bool {
        !self.multibuffer(cx).read(cx).is_empty() && self.repo(cx).is_some()
    }

    fn toggle_line_numbers(&self, cx: &mut Context<Self>) {
        if self.display_options_available(cx) {
            self.line_numbers.toggle(cx);
            cx.notify();
        }
    }

    fn toggle_soft_wrap(&self, cx: &mut Context<Self>) {
        if self.display_options_available(cx) {
            self.editor(cx)
                .update(cx, |editor, cx| editor.toggle_diff_soft_wrap(cx));
            cx.notify();
        }
    }

    fn set_whitespace(&self, setting: Option<ShowWhitespaceSetting>, cx: &mut Context<Self>) {
        if self.display_options_available(cx) {
            self.editor(cx)
                .update(cx, |editor, cx| editor.set_whitespace_override(setting, cx));
            cx.notify();
        }
    }

    pub fn diff_base<'a>(&'a self, cx: &'a App) -> &'a DiffBase {
        self.diff.read(cx).diff_base(cx)
    }

    pub(crate) fn repo(&self, cx: &App) -> Option<Entity<Repository>> {
        self.diff.read(cx).repo(cx)
    }

    pub(crate) fn set_repo(&mut self, repo: Option<Entity<Repository>>, cx: &mut Context<Self>) {
        self.diff
            .update(cx, |diff, cx| diff.set_repo(repo.clone(), cx));
    }

    pub fn move_to_entry(
        &mut self,
        entry: GitStatusEntry,
        repository: &Entity<Repository>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.diff.update(cx, |diff, cx| {
            diff.move_to_entry(entry, repository, window, cx)
        });
    }

    pub fn move_to_project_path(
        &mut self,
        project_path: &ProjectPath,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.diff.update(cx, |diff, cx| {
            diff.move_to_project_path(project_path, window, cx)
        });
    }

    fn move_to_beginning(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.diff
            .update(cx, |diff, cx| diff.move_to_beginning(window, cx));
    }

    pub fn calculate_changed_lines(&self, cx: &App) -> (u32, u32) {
        self.diff.read(cx).calculate_changed_lines(cx)
    }

    /// Returns the total count of review comments across all hunks/files.
    pub fn total_review_comment_count(&self, cx: &App) -> usize {
        self.diff.read(cx).total_review_comment_count()
    }

    /// Returns the splittable editor of the currently-shown diff view.
    pub fn editor(&self, cx: &App) -> Entity<SplittableEditor> {
        self.diff.read(cx).editor().clone()
    }

    /// Returns the multibuffer of the currently-shown diff view.
    pub fn multibuffer(&self, cx: &App) -> Entity<MultiBuffer> {
        self.diff.read(cx).multibuffer().clone()
    }

    fn writable_repository(&self, cx: &App) -> Option<Entity<Repository>> {
        if self.diff.read(cx).comparison_whitespace() == ComparisonWhitespace::Trim {
            return None;
        }
        let repo = self.repo(cx)?;
        let project = self.project.read(cx);
        (!project.is_read_only(cx)
            && project
                .repositories(cx)
                .values()
                .any(|candidate| candidate == &repo))
        .then_some(repo)
    }

    fn change_all_files_stage(&mut self, stage: bool, cx: &mut Context<Self>) {
        let Some(repo) = self.writable_repository(cx) else {
            return;
        };
        let operation = repo.update(cx, |repo, cx| {
            if stage {
                repo.stage_all(cx)
            } else {
                repo.unstage_all(cx)
            }
        });
        let workspace = self.workspace.clone();
        cx.spawn(async move |_, cx| {
            if let Err(error) = operation.await {
                cx.update(|cx| {
                    if let Some(workspace) = workspace.upgrade() {
                        show_error_toast(workspace, if stage { "add" } else { "reset" }, error, cx);
                    }
                });
            }
        })
        .detach();
    }

    fn button_states(&self, cx: &App) -> ButtonStates {
        let diff = self.diff.read(cx);
        if diff.comparison_whitespace() == ComparisonWhitespace::Trim {
            return ButtonStates {
                stage: false,
                unstage: false,
                selection: false,
                stage_all: false,
                unstage_all: false,
            };
        }
        let editor = diff.editor().read(cx).focused_editor().read(cx);
        let snapshot = editor.buffer().read(cx).snapshot(cx);
        let (selection, ranges) = diff.selected_ranges(cx);
        let mut has_staged_hunks = false;
        let mut has_unstaged_hunks = false;
        for hunk in editor.diff_hunks_for_selection(&ranges, &snapshot) {
            match hunk.status.secondary {
                DiffHunkSecondaryStatus::HasSecondaryHunk
                | DiffHunkSecondaryStatus::SecondaryHunkAdditionPending => {
                    has_unstaged_hunks = true;
                }
                DiffHunkSecondaryStatus::OverlapsWithSecondaryHunk => {
                    has_staged_hunks = true;
                    has_unstaged_hunks = true;
                }
                DiffHunkSecondaryStatus::NoSecondaryHunk
                | DiffHunkSecondaryStatus::SecondaryHunkRemovalPending => {
                    has_staged_hunks = true;
                }
            }
        }
        let mut stage_all = false;
        let mut unstage_all = false;
        if let Some(repo) = self.writable_repository(cx) {
            let repo = repo.read(cx);
            for entry in repo.cached_status() {
                if let Some(ops) = repo
                    .pending_ops_for_path(&entry.repo_path)
                    .filter(|ops| !ops.last_op_errored())
                {
                    let staged = ops.staging() || ops.staged();
                    stage_all |= !staged;
                    unstage_all |= staged;
                } else {
                    let status = entry.status.staging();
                    stage_all |= status.has_unstaged();
                    unstage_all |= status.has_staged();
                }
                if stage_all && unstage_all {
                    break;
                }
            }
        }

        ButtonStates {
            stage: has_unstaged_hunks,
            unstage: has_staged_hunks,
            selection,
            stage_all,
            unstage_all,
        }
    }

    #[cfg(any(test, feature = "test-support"))]
    pub fn excerpt_paths(&self, cx: &App) -> Vec<std::sync::Arc<util::rel_path::RelPath>> {
        self.diff.read(cx).excerpt_paths(cx)
    }

    #[cfg(any(test, feature = "test-support"))]
    pub fn excerpt_file_paths(&self, cx: &App) -> Vec<String> {
        self.diff.read(cx).excerpt_file_paths(cx)
    }
}

struct ButtonStates {
    stage: bool,
    unstage: bool,
    selection: bool,
    stage_all: bool,
    unstage_all: bool,
}

impl EventEmitter<EditorEvent> for ProjectDiff {}

impl Focusable for ProjectDiff {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.diff.read(cx).focus_handle(cx)
    }
}

impl Item for ProjectDiff {
    type Event = EditorEvent;

    fn tab_icon(&self, _window: &Window, _cx: &App) -> Option<Icon> {
        Some(Icon::new(IconName::GitBranch).color(Color::Muted))
    }

    fn to_item_events(event: &EditorEvent, f: &mut dyn FnMut(ItemEvent)) {
        Editor::to_item_events(event, f)
    }

    fn deactivated(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.diff
            .update(cx, |diff, cx| diff.deactivated(window, cx));
    }

    fn navigate(
        &mut self,
        data: Arc<dyn Any + Send>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> bool {
        self.diff
            .update(cx, |diff, cx| diff.navigate(data, window, cx))
    }

    fn tab_tooltip_text(&self, _: &App) -> Option<SharedString> {
        Some("Uncommitted Changes".into())
    }

    fn tab_content_text(&self, _detail: usize, _cx: &App) -> SharedString {
        "Changes".into()
    }

    fn telemetry_event_text(&self) -> Option<&'static str> {
        Some("Project Diff Opened")
    }

    fn as_searchable(&self, _: &Entity<Self>, cx: &App) -> Option<Box<dyn SearchableItemHandle>> {
        Some(Box::new(self.diff.read(cx).editor().clone()))
    }

    fn for_each_project_item(
        &self,
        cx: &App,
        f: &mut dyn FnMut(gpui::EntityId, &dyn project::ProjectItem),
    ) {
        self.diff.read(cx).for_each_project_item(cx, f)
    }

    fn active_project_path(&self, cx: &App) -> Option<ProjectPath> {
        self.diff.read(cx).active_project_path(cx)
    }

    fn set_nav_history(
        &mut self,
        nav_history: ItemNavHistory,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.diff
            .update(cx, |diff, cx| diff.set_nav_history(nav_history, cx));
    }

    fn can_split(&self) -> bool {
        true
    }

    fn clone_on_split(
        &self,
        _workspace_id: Option<workspace::WorkspaceId>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Option<Entity<Self>>>
    where
        Self: Sized,
    {
        let Some(workspace) = self.workspace.upgrade() else {
            return Task::ready(None);
        };
        Task::ready(Some(cx.new(|cx| {
            ProjectDiff::new(self.project.clone(), workspace, window, cx)
        })))
    }

    fn is_dirty(&self, cx: &App) -> bool {
        self.diff.read(cx).is_dirty(cx)
    }

    fn has_conflict(&self, cx: &App) -> bool {
        self.diff.read(cx).has_conflict(cx)
    }

    fn can_save(&self, _: &App) -> bool {
        true
    }

    fn save(
        &mut self,
        options: SaveOptions,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.diff
            .update(cx, |diff, cx| diff.save(options, project, window, cx))
    }

    fn save_as(
        &mut self,
        _: Entity<Project>,
        _: ProjectPath,
        _window: &mut Window,
        _: &mut Context<Self>,
    ) -> Task<Result<()>> {
        unreachable!()
    }

    fn reload(
        &mut self,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.diff
            .update(cx, |diff, cx| diff.reload(project, window, cx))
    }

    fn act_as_type<'a>(
        &'a self,
        type_id: TypeId,
        self_handle: &'a Entity<Self>,
        cx: &'a App,
    ) -> Option<gpui::AnyEntity> {
        if type_id == TypeId::of::<Self>() {
            Some(self_handle.clone().into())
        } else if type_id == TypeId::of::<Editor>() {
            Some(
                self.diff
                    .read(cx)
                    .editor()
                    .read(cx)
                    .rhs_editor()
                    .clone()
                    .into(),
            )
        } else if type_id == TypeId::of::<SplittableEditor>() {
            Some(self.diff.read(cx).editor().clone().into())
        } else if type_id == TypeId::of::<diff_buffer_list::DiffBufferList>() {
            Some(self.diff.read(cx).branch_diff().clone().into())
        } else {
            None
        }
    }

    fn added_to_workspace(
        &mut self,
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.diff.update(cx, |diff, cx| {
            diff.added_to_workspace(workspace, window, cx)
        });
    }
}

impl Render for ProjectDiff {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        div()
            .size_full()
            .on_action(cx.listener(|diff, _: &ToggleDiffLineNumbers, _, cx| {
                diff.toggle_line_numbers(cx);
            }))
            .on_action(cx.listener(|diff, _: &ToggleDiffWhitespaces, _, cx| {
                let setting = toggled_diff_whitespace(diff.editor(cx).read(cx), cx);
                diff.set_whitespace(Some(setting), cx);
            }))
            .on_action(cx.listener(|diff, _: &ResetDiffWhitespaces, _, cx| {
                diff.set_whitespace(None, cx);
            }))
            .when(
                self.diff.read(cx).comparison_whitespace() == ComparisonWhitespace::Trim,
                |this| this.on_action(cx.listener(|_, _: &Commit, _, _| {})),
            )
            .on_action(cx.listener(|diff, _: &StageAll, _, cx| {
                diff.change_all_files_stage(true, cx);
            }))
            .on_action(cx.listener(|diff, _: &UnstageAll, _, cx| {
                diff.change_all_files_stage(false, cx);
            }))
            .child(self.diff.clone())
    }
}

impl SerializableItem for ProjectDiff {
    fn serialized_item_kind() -> &'static str {
        "ProjectDiff"
    }

    fn cleanup(
        _: workspace::WorkspaceId,
        _: Vec<workspace::ItemId>,
        _: &mut Window,
        _: &mut App,
    ) -> Task<Result<()>> {
        Task::ready(Ok(()))
    }

    fn deserialize(
        project: Entity<Project>,
        workspace: WeakEntity<Workspace>,
        _workspace_id: workspace::WorkspaceId,
        _item_id: workspace::ItemId,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<Entity<Self>>> {
        window.spawn(cx, async move |cx| {
            cx.update(|window, cx| {
                let git_store = project.read(cx).git_store().clone();
                let branch_diff = cx.new(|cx| {
                    diff_buffer_list::DiffBufferList::new(DiffBase::Head, git_store, None, cx)
                });
                let workspace = workspace.upgrade().context("workspace gone")?;
                anyhow::Ok(
                    cx.new(|cx| ProjectDiff::new_impl(branch_diff, project, workspace, window, cx)),
                )
            })?
        })
    }

    fn serialize(
        &mut self,
        _: &mut Workspace,
        _: workspace::ItemId,
        _: bool,
        _: &mut Context<Self>,
    ) -> Option<Task<Result<()>>> {
        Some(Task::ready(Ok(())))
    }

    fn should_serialize(&self, _: &Self::Event) -> bool {
        false
    }
}

pub(crate) mod persistence {

    use anyhow::Context as _;
    use db::{
        sqlez::{domain::Domain, thread_safe_connection::ThreadSafeConnection},
        sqlez_macros::sql,
    };
    use project::git_store::diff_buffer_list::DiffBase;
    use workspace::{ItemId, WorkspaceDb, WorkspaceId};

    pub struct ProjectDiffDb(ThreadSafeConnection);

    impl Domain for ProjectDiffDb {
        const NAME: &str = stringify!(ProjectDiffDb);

        // Legacy databases stored branch diffs under the "ProjectDiff" item
        // kind, disambiguated by the `diff_base` column. Step 1 rewrites those
        // item kinds so that each diff view owns its serialized kind.
        const MIGRATIONS: &[&str] = &[
            sql!(
                CREATE TABLE project_diffs(
                    workspace_id INTEGER,
                    item_id INTEGER UNIQUE,

                    diff_base TEXT,

                    PRIMARY KEY(workspace_id, item_id),
                    FOREIGN KEY(workspace_id) REFERENCES workspaces(workspace_id)
                    ON DELETE CASCADE
                ) STRICT;
            ),
            r#"
                UPDATE items SET kind = 'BranchDiff'
                WHERE kind = 'ProjectDiff' AND EXISTS (
                    SELECT 1 FROM project_diffs
                    WHERE project_diffs.item_id = items.item_id
                    AND project_diffs.workspace_id = items.workspace_id
                    AND project_diffs.diff_base LIKE '{"Merge"%'
                );
            "#,
        ];
    }

    db::static_connection!(ProjectDiffDb, [WorkspaceDb]);

    impl ProjectDiffDb {
        pub async fn save_project_diff_base(
            &self,
            item_id: ItemId,
            workspace_id: WorkspaceId,
            diff_base: DiffBase,
        ) -> anyhow::Result<()> {
            self.write(move |connection| {
                let sql_stmt = sql!(
                    INSERT OR REPLACE INTO project_diffs(item_id, workspace_id, diff_base) VALUES (?, ?, ?)
                );
                let diff_base_str = serde_json::to_string(&diff_base)?;
                let mut query = connection.exec_bound::<(ItemId, WorkspaceId, String)>(sql_stmt)?;
                query((item_id, workspace_id, diff_base_str)).context(format!(
                    "exec_bound failed to execute or parse for: {}",
                    sql_stmt
                ))
            })
            .await
        }

        pub fn get_project_diff_base(
            &self,
            item_id: ItemId,
            workspace_id: WorkspaceId,
        ) -> anyhow::Result<DiffBase> {
            let sql_stmt =
                sql!(SELECT diff_base FROM project_diffs WHERE item_id =  ?AND workspace_id =  ?);
            let diff_base_str = self.select_row_bound::<(ItemId, WorkspaceId), String>(sql_stmt)?(
                (item_id, workspace_id),
            )
            .context(::std::format!(
                "Error in get_diff_base, select_row_bound failed to execute or parse for: {}",
                sql_stmt
            ))?;
            let Some(diff_base_str) = diff_base_str else {
                return Ok(DiffBase::Head);
            };
            serde_json::from_str(&diff_base_str).context("deserializing diff base")
        }
    }
}

#[derive(Clone, PartialEq, Eq)]
struct ProjectDiffToolbarTarget {
    item: WeakEntity<ProjectDiff>,
    repository: Option<WeakEntity<Repository>>,
}

pub struct ProjectDiffToolbar {
    project_diff: Option<WeakEntity<ProjectDiff>>,
    editor_observation: Option<Subscription>,
    context_focus: FocusHandle,
}

impl ProjectDiffToolbar {
    pub fn new(_: &Workspace, cx: &mut Context<Self>) -> Self {
        Self {
            project_diff: None,
            editor_observation: None,
            context_focus: cx.focus_handle(),
        }
    }

    fn project_diff(&self, _: &App) -> Option<Entity<ProjectDiff>> {
        self.project_diff.as_ref()?.upgrade()
    }

    fn target(&self, cx: &App) -> Option<ProjectDiffToolbarTarget> {
        let item = self.project_diff(cx)?;
        let workspace = item.read(cx).workspace.upgrade()?;
        let workspace = workspace.read(cx);
        if !workspace.is_active_in_window()
            || !workspace.panes().iter().any(|pane| {
                pane.read(cx)
                    .active_item()
                    .is_some_and(|active| active.item_id() == item.entity_id())
            })
        {
            return None;
        }

        Some(ProjectDiffToolbarTarget {
            item: item.downgrade(),
            repository: item.read(cx).repo(cx).map(|repo| repo.downgrade()),
        })
    }

    fn toggle_context(&self, expected: &ProjectDiffToolbarTarget, cx: &mut Context<Self>) {
        if self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            diff.read(cx)
                .diff
                .clone()
                .update(cx, |diff, cx| diff.toggle_full_context(cx));
        }
    }

    fn toggle_line_numbers(&self, expected: &ProjectDiffToolbarTarget, cx: &mut Context<Self>) {
        if self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            diff.update(cx, |diff, cx| diff.toggle_line_numbers(cx));
        }
    }

    fn toggle_soft_wrap(&self, expected: &ProjectDiffToolbarTarget, cx: &mut Context<Self>) {
        if self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            diff.update(cx, |diff, cx| diff.toggle_soft_wrap(cx));
        }
    }

    fn set_comparison_whitespace(
        &self,
        expected: &ProjectDiffToolbarTarget,
        comparison: ComparisonWhitespace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            diff.read(cx).diff.clone().update(cx, |diff, cx| {
                diff.set_comparison_whitespace(comparison, window, cx);
            });
        }
    }

    fn set_highlight_mode(
        &self,
        expected: &ProjectDiffToolbarTarget,
        mode: DiffHighlightMode,
        cx: &mut Context<Self>,
    ) {
        if expected.repository.is_some()
            && self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            let diff = diff.read(cx);
            if !diff.multibuffer(cx).read(cx).is_empty() {
                diff.editor(cx)
                    .update(cx, |editor, cx| editor.set_diff_highlight_mode(mode, cx));
            }
        }
    }

    fn set_whitespace(
        &self,
        expected: &ProjectDiffToolbarTarget,
        setting: Option<ShowWhitespaceSetting>,
        cx: &mut Context<Self>,
    ) {
        if self.target(cx).as_ref() == Some(expected)
            && let Some(diff) = expected.item.upgrade()
        {
            diff.update(cx, |diff, cx| diff.set_whitespace(setting, cx));
        }
    }

    fn dispatch_action(
        &self,
        expected: &ProjectDiffToolbarTarget,
        action: &dyn Action,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.target(cx).as_ref() != Some(expected) {
            return;
        }
        let Some(diff) = expected.item.upgrade() else {
            return;
        };
        let focus = diff.focus_handle(cx);
        focus.focus(window, cx);

        let expected = expected.clone();
        let toolbar = cx.weak_entity();
        let action = action.boxed_clone();
        window.defer(cx, move |window, cx| {
            if focus.is_focused(window)
                && toolbar
                    .upgrade()
                    .is_some_and(|toolbar| toolbar.read(cx).target(cx).as_ref() == Some(&expected))
            {
                focus.dispatch_action(action.as_ref(), window, cx);
            }
        });
    }

    fn change_all_files_stage(
        &self,
        stage: bool,
        expected_diff: &WeakEntity<ProjectDiff>,
        expected_repo: Option<&WeakEntity<Repository>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(diff) = self.project_diff(cx) else {
            return;
        };
        if self
            .target(cx)
            .is_none_or(|target| &target.item != expected_diff)
            || !diff
                .read(cx)
                .writable_repository(cx)
                .is_some_and(|repo| Some(&repo.downgrade()) == expected_repo)
        {
            return;
        }
        diff.focus_handle(cx).focus(window, cx);
        diff.update(cx, |diff, cx| diff.change_all_files_stage(stage, cx));
    }
}

impl EventEmitter<ToolbarItemEvent> for ProjectDiffToolbar {}

impl ToolbarItemView for ProjectDiffToolbar {
    fn set_active_pane_item(
        &mut self,
        active_pane_item: Option<&dyn ItemHandle>,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) -> ToolbarItemLocation {
        self.project_diff = active_pane_item
            .and_then(|item| item.act_as::<ProjectDiff>(cx))
            .map(|entity| entity.downgrade());
        self.editor_observation = self.project_diff(cx).map(|diff| {
            let editor = diff.read(cx).editor(cx);
            let model = diff.read(cx).diff.clone();
            Subscription::join(
                cx.observe(&editor, |_, _, cx| cx.notify()),
                cx.observe(&model, |_, _, cx| cx.notify()),
            )
        });
        if self.project_diff.is_some() {
            ToolbarItemLocation::PrimaryRight
        } else {
            ToolbarItemLocation::Hidden
        }
    }

    fn pane_focus_update(
        &mut self,
        _pane_focused: bool,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) {
    }
}

impl Render for ProjectDiffToolbar {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let Some(project_diff) = self.project_diff(cx) else {
            return div().into_any_element();
        };
        let focus_handle = project_diff.focus_handle(cx);
        let editor = project_diff.read(cx).editor(cx);
        let button_states = project_diff.read(cx).button_states(cx);
        let (can_go_previous, can_go_next) = editor.read(cx).diff_hunk_navigation(cx);
        let review_count = project_diff.read(cx).total_review_comment_count(cx);

        let multibuffer = project_diff.read(cx).multibuffer(cx).read(cx);
        let is_multibuffer_empty = multibuffer.is_empty();
        let snapshot = multibuffer.snapshot(cx);
        let (additions, deletions) = snapshot.total_changed_lines();
        let hunk_count = snapshot.total_diff_hunks();

        let stage_all = !button_states.unstage_all || button_states.stage_all;
        let (bulk_id, bulk_label, bulk_tooltip, bulk_action, bulk_enabled) = if stage_all {
            (
                "stage-all",
                "Stage All",
                "Stage All Changes",
                StageAll.boxed_clone(),
                button_states.stage_all,
            )
        } else {
            (
                "unstage-all",
                "Unstage All",
                "Unstage All Changes",
                UnstageAll.boxed_clone(),
                button_states.unstage_all,
            )
        };
        let expected_diff = project_diff.downgrade();
        let expected_repo = project_diff
            .read(cx)
            .writable_repository(cx)
            .map(|repo| repo.downgrade());

        let target = ProjectDiffToolbarTarget {
            item: expected_diff.clone(),
            repository: project_diff.read(cx).repo(cx).map(|repo| repo.downgrade()),
        };
        let diff_model = project_diff.read(cx).diff.read(cx);
        let comparison_whitespace = diff_model.comparison_whitespace();
        let review_only = comparison_whitespace == ComparisonWhitespace::Trim;
        let exact_fallback = diff_model.has_exact_whitespace_fallback();
        let showing_full_context = diff_model.showing_full_context();
        let context_available = !is_multibuffer_empty && target.repository.is_some();
        let context_target = target.clone();
        let wrap_target = target.clone();
        let line_numbers_target = target.clone();
        let display_target = target.clone();
        let toolbar = cx.weak_entity();
        let whitespace_setting = editor.read(cx).whitespace_override(cx);
        let highlight_mode = editor.read(cx).diff_highlight_mode(cx);
        let display_settings = diff_display_dropdown(
            "project-diff-whitespace",
            target.repository.is_some() && (context_available || review_only),
            "Diff Display",
            move |menu| {
                let mut menu = menu.header("Compare Whitespace");
                for (label, mode) in [
                    ("Do not ignore", ComparisonWhitespace::Exact),
                    (
                        "Trim spaces and tabs (review only)",
                        ComparisonWhitespace::Trim,
                    ),
                ] {
                    let toolbar = toolbar.clone();
                    let target = display_target.clone();
                    menu = menu.toggleable_entry(
                        label,
                        comparison_whitespace == mode,
                        IconPosition::Start,
                        None,
                        move |window, cx| {
                            toolbar
                                .update(cx, |toolbar, cx| {
                                    toolbar.set_comparison_whitespace(&target, mode, window, cx);
                                })
                                .ok();
                        },
                    );
                }
                let whitespace_toolbar = toolbar.clone();
                let whitespace_target = display_target.clone();
                let menu = diff_whitespace_entries(
                    menu.separator().header("Whitespace Characters"),
                    context_available,
                    whitespace_setting,
                    move |setting, cx| {
                        whitespace_toolbar
                            .update(cx, |toolbar, cx| {
                                toolbar.set_whitespace(&whitespace_target, setting, cx);
                            })
                            .ok();
                    },
                );
                let toolbar = toolbar.clone();
                let target = display_target.clone();
                diff_highlight_entries(
                    menu.separator().header("Highlighting"),
                    context_available,
                    highlight_mode,
                    move |mode, cx| {
                        toolbar
                            .update(cx, |toolbar, cx| {
                                toolbar.set_highlight_mode(&target, mode, cx);
                            })
                            .ok();
                    },
                )
            },
        );
        let on_action = |action: Box<dyn Action>| {
            let target = target.clone();
            cx.listener(move |this, _, window, cx| {
                this.dispatch_action(&target, action.as_ref(), window, cx);
            })
        };
        let repo_scope = target
            .repository
            .as_ref()
            .map(|repo| repo.entity_id())
            .unwrap_or_else(|| project_diff.entity_id());
        let row = h_flex()
            .id(("changes-diff-toolbar-repo", repo_scope))
            .debug_selector(|| "changes-diff-toolbar".into())
            .w_full()
            .min_w_0()
            .my_neg_1()
            .py_1()
            .gap_1p5()
            .flex_wrap()
            .justify_between()
            .child(
                h_flex()
                    .flex_none()
                    .gap(ui::islands::toolbar::button_gap())
                    .child(
                        diff_action_button(
                            "up",
                            "Previous Change",
                            !can_go_previous,
                            &GoToPreviousHunk,
                            &focus_handle,
                            cx,
                        )
                        .on_click(on_action(GoToPreviousHunk.boxed_clone())),
                    )
                    .child(
                        diff_action_button(
                            "down",
                            "Next Change",
                            !can_go_next,
                            &GoToHunk,
                            &focus_handle,
                            cx,
                        )
                        .on_click(on_action(GoToHunk.boxed_clone())),
                    ),
            )
            .child(
                ui::islands::toolbar::icon_button("project-diff-context")
                    .debug_selector(|| "project-diff-context".into())
                    .aria_label("Show Unchanged Context")
                    .toggle_state(showing_full_context && context_available)
                    .disabled(!context_available)
                    .when(!is_multibuffer_empty, |button| {
                        button.track_focus(&self.context_focus).tab_index(0isize)
                    })
                    .child(
                        Icon::new(IconName::FoldVertical)
                            .size(IconSize::Custom(ui::islands::toolbar::icon_size())),
                    )
                    .tooltip(Tooltip::text(if is_multibuffer_empty {
                        "No changes to show in context"
                    } else if showing_full_context {
                        "Show Changes Only"
                    } else {
                        "Show Unchanged Context"
                    }))
                    .on_click(
                        cx.listener(move |this, _, _, cx| this.toggle_context(&context_target, cx)),
                    ),
            )
            .child(
                diff_line_numbers_button(
                    "project-diff-line-numbers",
                    project_diff.read(cx).display_options_available(cx),
                    project_diff.read(cx).line_numbers.visible(cx),
                    &focus_handle,
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.toggle_line_numbers(&line_numbers_target, cx);
                })),
            )
            .child(
                diff_soft_wrap_button(
                    "project-diff-soft-wrap",
                    context_available && editor.read(cx).can_toggle_diff_soft_wrap(cx),
                    editor.read(cx).soft_wrap_enabled(cx),
                    &focus_handle,
                    cx,
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.toggle_soft_wrap(&wrap_target, cx);
                })),
            )
            .child(display_settings)
            .when(target.repository.is_some(), |this| {
                this.child(diff_hunk_status(hunk_count))
            })
            .when(review_only, |this| {
                this.child(
                    Label::new(if exact_fallback {
                        "Review only · Some files use exact comparison"
                    } else {
                        "Trimmed comparison · Review only"
                    })
                    .size(LabelSize::Small)
                    .color(Color::Muted),
                )
            })
            .when(!is_multibuffer_empty, |this| {
                this.child(DiffStyleControls::new(editor).focus_editor_after_selection())
                    .child(DiffStat::new(
                        "project-diff-stat",
                        additions as usize,
                        deletions as usize,
                    ))
            })
            .child(
                h_group_sm()
                    .flex_none()
                    .when(button_states.selection, |this| {
                        this.child(
                            Button::new("stage", "Toggle Staged")
                                .debug_selector(|| "project-diff-toggle-staged".into())
                                .when(button_states.stage || button_states.unstage, |button| {
                                    button.tab_index(0isize)
                                })
                                .tooltip(Tooltip::for_action_title_in(
                                    "Toggle Staged",
                                    &ToggleStaged,
                                    &focus_handle,
                                ))
                                .disabled(!button_states.stage && !button_states.unstage)
                                .on_click(on_action(ToggleStaged.boxed_clone())),
                        )
                    })
                    .when(!button_states.selection, |this| {
                        this.child(
                            Button::new("stage", "Stage")
                                .disabled(!button_states.stage)
                                .when(button_states.stage, |button| button.tab_index(0isize))
                                .tooltip(Tooltip::for_action_title_in(
                                    "Stage and Go to Next Hunk",
                                    &StageAndNext,
                                    &focus_handle,
                                ))
                                .on_click(on_action(StageAndNext.boxed_clone())),
                        )
                        .child(
                            Button::new("unstage", "Unstage")
                                .disabled(!button_states.unstage)
                                .when(button_states.unstage, |button| button.tab_index(0isize))
                                .tooltip(Tooltip::for_action_title_in(
                                    "Unstage and Go to Next Hunk",
                                    &UnstageAndNext,
                                    &focus_handle,
                                ))
                                .on_click(on_action(UnstageAndNext.boxed_clone())),
                        )
                    }),
            )
            .child(
                Button::new(bulk_id, bulk_label)
                    .debug_selector(move || bulk_id.into())
                    .width(rems(5.))
                    .disabled(!bulk_enabled)
                    .when(bulk_enabled, |button| button.tab_index(0isize))
                    .tooltip(Tooltip::for_action_title_in(
                        bulk_tooltip,
                        bulk_action.as_ref(),
                        &focus_handle,
                    ))
                    .on_click(cx.listener(move |this, _, window, cx| {
                        this.change_all_files_stage(
                            stage_all,
                            &expected_diff,
                            expected_repo.as_ref(),
                            window,
                            cx,
                        );
                    })),
            )
            .child(
                Button::new("commit", "Commit")
                    .disabled(review_only)
                    .tooltip(Tooltip::for_action_title_in(
                        "Commit",
                        &Commit,
                        &focus_handle,
                    ))
                    .on_click(on_action(Commit.boxed_clone())),
            )
            .when(review_count > 0, |el| {
                el.child(
                    render_send_review_to_agent_button(review_count, &focus_handle)
                        .on_click(on_action(SendReviewToAgent.boxed_clone())),
                )
            });
        div()
            .id(("changes-diff-toolbar-item", project_diff.entity_id()))
            .w_full()
            .min_w_0()
            .on_action(cx.listener(move |this, _: &ToggleSoftWrap, _, cx| {
                this.toggle_soft_wrap(&target, cx);
            }))
            .child(row)
            .into_any_element()
    }
}

pub(crate) fn render_send_review_to_agent_button(
    review_count: usize,
    focus_handle: &FocusHandle,
) -> Button {
    Button::new(
        "send-review",
        format!("Send Review to Agent ({})", review_count),
    )
    .start_icon(
        Icon::new(IconName::ZedAssistant)
            .size(IconSize::Small)
            .color(Color::Muted),
    )
    .tooltip(Tooltip::for_action_title_in(
        "Send all review comments to the Agent panel",
        &SendReviewToAgent,
        focus_handle,
    ))
}

#[cfg(test)]
mod tests {
    use buffer_diff::DiffHunkSecondaryStatus;
    use db::indoc;
    use editor::test::editor_test_context::{EditorTestContext, assert_state_with_diff};
    use gpui::TestAppContext;
    use language::OffsetRangeExt as _;
    use multi_buffer::PathKey;
    use project::{FakeFs, Fs as _};
    use serde_json::json;
    use settings::{DiffViewStyle, GitPanelGroupBy, GitPanelSortBy, Settings, SettingsStore};
    use std::path::Path;
    use unindent::Unindent as _;
    use util::{path, rel_path::rel_path};

    use workspace::MultiWorkspace;

    use super::*;

    #[ctor::ctor(unsafe)]
    fn init_logger() {
        zlog::init_test();
    }

    fn init_test(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = SettingsStore::test(cx);
            cx.set_global(store);
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(DiffViewStyle::Unified);
                });
            });
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            crate::init(cx);
        });
    }

    use zed_actions::git as git_actions;

    use crate::project_diff::{self, ProjectDiff};

    #[test]
    fn test_legacy_branch_diff_rows_migrate_to_their_own_kind() {
        use db::sqlez::{
            connection::Connection,
            domain::{Domain as _, Migrator as _},
        };

        let connection = Connection::open_memory(Some(
            "test_legacy_branch_diff_rows_migrate_to_their_own_kind",
        ));
        connection.exec("PRAGMA foreign_keys = OFF").unwrap()().unwrap();
        workspace::WorkspaceDb::migrate(&connection).unwrap();
        connection
            .migrate(
                persistence::ProjectDiffDb::NAME,
                &persistence::ProjectDiffDb::MIGRATIONS[..1],
                &mut |_, _, _| false,
            )
            .unwrap();

        connection
            .exec(
                "INSERT INTO workspaces(workspace_id) VALUES (1);
                INSERT INTO panes(pane_id, workspace_id, active) VALUES (1, 1, 1);
                INSERT INTO items(item_id, workspace_id, pane_id, kind, position, active) VALUES
                    (1, 1, 1, 'ProjectDiff', 0, 1),
                    (2, 1, 1, 'ProjectDiff', 1, 0)",
            )
            .unwrap()()
        .unwrap();
        let head = serde_json::to_string(&DiffBase::Head).unwrap();
        let merge = serde_json::to_string(&DiffBase::Merge {
            base_ref: "main".into(),
        })
        .unwrap();
        connection
            .exec_bound::<(String, String)>(
                "INSERT INTO project_diffs(workspace_id, item_id, diff_base) VALUES (1, 1, ?), (1, 2, ?)",
            )
            .unwrap()((head, merge))
        .unwrap();

        persistence::ProjectDiffDb::migrate(&connection).unwrap();

        let kinds = connection
            .select::<(i64, String)>("SELECT item_id, kind FROM items ORDER BY item_id")
            .unwrap()()
        .unwrap();
        assert_eq!(
            kinds,
            [
                (1, "ProjectDiff".to_string()),
                (2, "BranchDiff".to_string())
            ]
        );
    }

    #[gpui::test]
    async fn test_diff_action_follows_diff_base_setting(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "committed.txt": "head\n",
            }),
        )
        .await;
        fs.set_head_and_index_for_repo(
            Path::new(path!("/project/.git")),
            &[("committed.txt", "head\n".into())],
        );
        fs.set_merge_base_content_for_repo(
            Path::new(path!("/project/.git")),
            &[("committed.txt", "base\n".into())],
        );

        let project = Project::test(fs, [Path::new(path!("/project"))], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace =
            multi_workspace.read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone());
        cx.focus(&workspace);

        cx.update(|_window, cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.git.get_or_insert_default().diff_base =
                        Some(GitDiffBaseSetting::DefaultBranch);
                });
            });
        });
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert_eq!(
                project.git_store().read(cx).diff_base(),
                GitDiffBaseSetting::DefaultBranch
            );
        });

        cx.update(|window, cx| {
            window.dispatch_action(ToggleDiffBase.boxed_clone(), cx);
        });
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert_eq!(
                project.git_store().read(cx).diff_base(),
                GitDiffBaseSetting::DefaultBranch
            );
        });

        cx.update(|window, cx| {
            window.dispatch_action(ToggleDiffBase.boxed_clone(), cx);
        });
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert_eq!(
                project.git_store().read(cx).diff_base(),
                GitDiffBaseSetting::Head
            );
        });

        cx.update(|window, cx| {
            window.dispatch_action(ToggleDiffBase.boxed_clone(), cx);
        });
        cx.run_until_parked();

        cx.update(|window, cx| {
            window.dispatch_action(Diff.boxed_clone(), cx);
        });
        cx.run_until_parked();
        workspace.update(cx, |workspace, cx| {
            assert!(workspace.active_item_as::<BranchDiff>(cx).is_some());
            assert_eq!(workspace.items_of_type::<ProjectDiff>(cx).count(), 0);
        });

        cx.update(|window, cx| {
            window.dispatch_action(DiffHead.boxed_clone(), cx);
        });
        cx.run_until_parked();
        workspace.update(cx, |workspace, cx| {
            assert!(workspace.active_item_as::<ProjectDiff>(cx).is_some());
        });

        cx.update(|_window, cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.git.get_or_insert_default().diff_base = Some(GitDiffBaseSetting::Head);
                });
            });
        });
        cx.run_until_parked();
        let repository_id = project.read_with(cx, |project, cx| {
            assert_eq!(
                project.git_store().read(cx).diff_base(),
                GitDiffBaseSetting::Head
            );
            project.active_repository(cx).unwrap().read(cx).id
        });

        cx.update(|window, cx| {
            window.dispatch_action(DeployBranchDiff.boxed_clone(), cx);
        });
        cx.run_until_parked();
        project.read_with(cx, |project, cx| {
            assert!(
                project
                    .git_store()
                    .read(cx)
                    .display_diff_for_repo(repository_id)
                    .is_none()
            );
        });
    }

    #[gpui::test]
    async fn test_update_on_uncommit(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "README.md": "# My cool project\n".to_owned()
            }),
        )
        .await;
        fs.set_head_and_index_for_repo(
            Path::new(path!("/project/.git")),
            &[("README.md", "# My cool project\n".to_owned())],
        );
        let project = Project::test(fs.clone(), [Path::new(path!("/project"))], cx).await;
        let worktree_id = project.read_with(cx, |project, cx| {
            project.worktrees(cx).next().unwrap().read(cx).id()
        });
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        cx.run_until_parked();

        let _editor = workspace
            .update_in(cx, |workspace, window, cx| {
                workspace.open_path((worktree_id, rel_path("README.md")), None, true, window, cx)
            })
            .await
            .unwrap()
            .downcast::<Editor>()
            .unwrap();

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(project_diff::Diff.boxed_clone(), cx);
        });
        cx.run_until_parked();
        let item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        cx.focus(&item);
        let editor = item.read_with(cx, |item, cx| item.editor(cx).read(cx).rhs_editor().clone());

        fs.set_head_and_index_for_repo(
            Path::new(path!("/project/.git")),
            &[(
                "README.md",
                "# My cool project\nDetails to come.\n".to_owned(),
            )],
        );
        cx.run_until_parked();

        let mut cx = EditorTestContext::for_editor_in(editor, cx).await;

        cx.assert_excerpts_with_selections("[EXCERPT]\nˇ# My cool project\nDetails to come.\n");
    }

    #[gpui::test]
    async fn test_deploy_at_respects_active_repository_selection(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project_a"),
            json!({
                ".git": {},
                "a.txt": "CHANGED_A\n",
            }),
        )
        .await;
        fs.insert_tree(
            path!("/project_b"),
            json!({
                ".git": {},
                "b.txt": "CHANGED_B\n",
            }),
        )
        .await;

        fs.set_head_and_index_for_repo(
            Path::new(path!("/project_a/.git")),
            &[("a.txt", "original_a\n".to_string())],
        );
        fs.set_head_and_index_for_repo(
            Path::new(path!("/project_b/.git")),
            &[("b.txt", "original_b\n".to_string())],
        );

        let project = Project::test(
            fs.clone(),
            [
                Path::new(path!("/project_a")),
                Path::new(path!("/project_b")),
            ],
            cx,
        )
        .await;

        let (worktree_a_id, worktree_b_id) = project.read_with(cx, |project, cx| {
            let mut worktrees: Vec<_> = project.worktrees(cx).collect();
            worktrees.sort_by_key(|w| w.read(cx).abs_path());
            (worktrees[0].read(cx).id(), worktrees[1].read(cx).id())
        });

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        cx.run_until_parked();

        // Select project A explicitly and open the diff.
        workspace.update(cx, |workspace, cx| {
            let git_store = workspace.project().read(cx).git_store().clone();
            git_store.update(cx, |git_store, cx| {
                git_store.set_active_repo_for_worktree(worktree_a_id, cx);
            });
        });
        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(project_diff::Diff.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let diff_item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let paths_a = diff_item.read_with(cx, |diff, cx| diff.excerpt_paths(cx));
        assert_eq!(paths_a.len(), 1);
        assert_eq!(*paths_a[0], *"a.txt");

        // Switch the explicit active repository to project B and re-run the diff action.
        workspace.update(cx, |workspace, cx| {
            let git_store = workspace.project().read(cx).git_store().clone();
            git_store.update(cx, |git_store, cx| {
                git_store.set_active_repo_for_worktree(worktree_b_id, cx);
            });
        });
        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(project_diff::Diff.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let same_diff_item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        assert_eq!(diff_item.entity_id(), same_diff_item.entity_id());

        let paths_b = diff_item.read_with(cx, |diff, cx| diff.excerpt_paths(cx));
        assert_eq!(paths_b.len(), 1);
        assert_eq!(*paths_b[0], *"b.txt");
    }

    #[gpui::test]
    async fn test_split_diff_panel_shortcut_switches_editors(cx: &mut TestAppContext) {
        init_test(cx);
        cx.update(|cx| {
            cx.bind_keys([gpui::KeyBinding::new(
                "ctrl-shift-tab",
                editor::FocusOppositeDiffPane,
                Some("SplitDiff > Editor"),
            )]);
        });
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        fs.insert_tree(root, json!({ ".git": {}, "file.txt": "after\n" }))
            .await;
        fs.set_head_and_index_for_repo(&root.join(".git"), &[("file.txt", "before\n".into())]);
        let project = Project::test(fs, [root], cx).await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        cx.simulate_resize(gpui::size(px(960.), px(480.)));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at(workspace, None, window, cx)
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        split.update_in(cx, |editor, window, cx| editor.split(window, cx));
        cx.run_until_parked();
        let (left, right) = split.read_with(cx, |editor, _| {
            (
                editor.lhs_editor().unwrap().clone(),
                editor.rhs_editor().clone(),
            )
        });
        cx.focus(&right);
        cx.run_until_parked();

        use workspace::searchable::{SearchEvent, SearchableItem};
        let invalidations = std::rc::Rc::new(std::cell::Cell::new(0));
        let _subscription = cx.update(|window, cx| {
            split.update(cx, |editor, cx| {
                editor.search_bar_visibility_changed(true, window, cx)
            });
            let invalidations = invalidations.clone();
            cx.subscribe(&split, move |_, event: &SearchEvent, _| {
                if matches!(event, SearchEvent::MatchesInvalidated) {
                    invalidations.set(invalidations.get() + 1);
                }
            })
        });
        cx.run_until_parked();
        let initial = invalidations.get();
        let find = |word: &str, cx: &mut gpui::VisualTestContext| {
            let query = project::search::SearchQuery::text(
                word,
                false,
                true,
                false,
                Default::default(),
                Default::default(),
                false,
                None,
            )
            .unwrap();
            split.update_in(cx, |editor, window, cx| {
                editor.find_matches_with_token(Arc::new(query), window, cx)
            })
        };
        let (right_matches, right_token) = find("after", cx).await;
        assert_eq!(right_matches.len(), 1);

        cx.simulate_keystrokes("ctrl-shift-tab");
        left.update_in(cx, |editor, window, cx| {
            assert!(editor.focus_handle(cx).is_focused(window));
        });
        let after_left = invalidations.get();
        assert!(after_left > initial);
        let (left_matches, left_token) = find("before", cx).await;
        assert_eq!(left_matches.len(), 1);
        assert!(left_token != right_token);
        cx.simulate_keystrokes("ctrl-shift-tab");
        assert!(invalidations.get() > after_left);
        right.update_in(cx, |editor, window, cx| {
            assert!(editor.focus_handle(cx).is_focused(window));
        });
    }

    #[gpui::test]
    async fn test_staging_restore_and_undo_keep_the_index_in_unified_diff(cx: &mut TestAppContext) {
        assert_staging_restore_and_undo(cx, DiffViewStyle::Unified).await;
    }

    #[gpui::test]
    async fn test_staging_restore_and_undo_keep_the_index_in_split_diff(cx: &mut TestAppContext) {
        assert_staging_restore_and_undo(cx, DiffViewStyle::Split).await;
    }

    async fn assert_staging_restore_and_undo(cx: &mut TestAppContext, style: DiffViewStyle) {
        init_test(cx);
        editor::test::use_production_assets(cx);
        cx.update(|cx| {
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            let theme = theme::ThemeRegistry::global(cx)
                .get(if style == DiffViewStyle::Split {
                    "Islands Dark"
                } else {
                    "Islands Light"
                })
                .unwrap();
            theme::GlobalTheme::update_theme(cx, theme);
            theme_settings::adjust_ui_font_size(cx, |_| {
                px(if style == DiffViewStyle::Split {
                    19.5
                } else {
                    13.
                })
            });
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(style)
                });
            });
        });

        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        let dot_git = root.join(".git");
        let file = root.join("same.txt");
        let gap = (0..20)
            .map(|row| format!("context {row}\n"))
            .collect::<String>();
        let committed = format!("first original\n{gap}last original\n");
        let working = format!("first edited\n{gap}last edited\n");
        let staged = format!("first edited\n{gap}last original\n");
        fs.insert_tree(root, json!({ ".git": {}, "same.txt": working.clone() }))
            .await;
        fs.set_head_and_index_for_repo(&dot_git, &[("same.txt", committed)]);
        let project = Project::test(fs.clone(), [root], cx).await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        cx.simulate_resize(gpui::size(px(1500.), px(800.)));
        workspace.update_in(cx, |workspace, window, cx| {
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            workspace
                .active_pane()
                .read(cx)
                .toolbar()
                .clone()
                .update(cx, |pane, cx| {
                    pane.add_item(toolbar, window, cx);
                });
            ProjectDiff::deploy_at(workspace, None, window, cx);
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        if style == DiffViewStyle::Split {
            split.update_in(cx, |editor, window, cx| editor.split(window, cx));
            cx.run_until_parked();
        }
        let rhs = split.read_with(cx, |editor, _| {
            assert_eq!(editor.is_split(), style == DiffViewStyle::Split);
            editor.rhs_editor().clone()
        });
        let anchor_for_hunk = |editor: &Editor, index: usize, cx: &App| {
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            let hunk = snapshot.diff_hunks().nth(index).unwrap();
            hunk.multi_buffer_range.start
        };
        let staging_editor =
            split.read_with(cx, |editor, _| editor.lhs_editor().unwrap_or(&rhs).clone());
        staging_editor.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let first = anchor_for_hunk(editor, 0, cx);
            let next = anchor_for_hunk(editor, 1, cx);
            editor.change_selections(
                editor::SelectionEffects::no_scroll(),
                window,
                cx,
                |selections| {
                    selections.select_ranges([first..next]);
                },
            );
        });
        cx.run_until_parked();
        let toggle = cx
            .debug_bounds("project-diff-toggle-staged")
            .expect("mounted Toggle Staged control");
        cx.simulate_click(toggle.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        cx.update(|window, cx| assert!(staging_editor.focus_handle(cx).is_focused(window)));
        let index = || {
            fs.with_git_state(&dot_git, false, |state| {
                let key = ::git::repository::RepoPath::from_rel_path(rel_path("same.txt"));
                String::from_utf8(state.index_contents.get(&key).unwrap().clone()).unwrap()
            })
            .unwrap()
        };
        assert_eq!(index(), staged);
        assert_eq!(
            String::from_utf8(fs.read_file_sync(&file).unwrap()).unwrap(),
            working
        );

        // An edit between the selection and the queued action must not stage
        // new text or unstage the original selection, even in the same file.
        for (stage, hunk_index, edited) in [(true, 1, "last moved!"), (false, 0, "first moved!")] {
            let (buffer, caret) = cx.update(|window, cx| {
                let (buffer, range, caret) = rhs.update(cx, |editor, cx| {
                    let snapshot = editor.buffer().read(cx).snapshot(cx);
                    let hunk = snapshot.diff_hunks().nth(hunk_index).unwrap();
                    let caret = hunk.multi_buffer_range.start;
                    editor.focus_handle(cx).focus(window, cx);
                    editor.change_selections(
                        editor::SelectionEffects::no_scroll(),
                        window,
                        cx,
                        |selections| selections.select_ranges([caret..caret]),
                    );
                    (
                        editor.buffer().read(cx).buffer(hunk.buffer_id).unwrap(),
                        hunk.buffer_range,
                        editor.selections.newest_anchor().head(),
                    )
                });
                let action: Box<dyn Action> = if stage {
                    StageAndNext.boxed_clone()
                } else {
                    UnstageAndNext.boxed_clone()
                };
                window.dispatch_action(action, cx);
                buffer.update(cx, |buffer, cx| {
                    let range = range.to_offset(&buffer.snapshot());
                    buffer.edit([(range, format!("{edited}\n"))], None, cx);
                });
                (buffer, caret)
            });
            cx.run_until_parked();
            rhs.read_with(cx, |editor, _| {
                assert_eq!(editor.selections.newest_anchor().head(), caret);
            });
            assert_eq!(index(), staged);
            buffer.update(cx, |buffer, cx| {
                let len = buffer.len();
                buffer.edit([(0..len, working.clone())], None, cx);
            });
            rhs.update_in(cx, |editor, window, cx| {
                editor.save(SaveOptions::default(), project.clone(), window, cx)
            })
            .await
            .unwrap();
            cx.run_until_parked();
        }

        let restore_editor = split.read_with(cx, |editor, _| {
            editor.lhs_editor().cloned().unwrap_or_else(|| rhs.clone())
        });
        let selection = restore_editor.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let anchor = anchor_for_hunk(editor, 1, cx);
            editor.change_selections(
                editor::SelectionEffects::no_scroll(),
                window,
                cx,
                |selections| {
                    selections.select_ranges([anchor..anchor]);
                },
            );
            editor.selections.newest_anchor().head()
        });
        let diff_model = diff.read_with(cx, |diff, _| diff.diff.downgrade());
        cx.update(|window, cx| {
            window.spawn(cx, async move |cx| {
                DiffMultibuffer::refresh(diff_model, cx).await
            })
        })
        .await
        .unwrap();
        restore_editor.update_in(cx, |editor, window, cx| {
            assert!(editor.focus_handle(cx).is_focused(window));
            assert_eq!(editor.selections.newest_anchor().head(), selection);
            editor.git_restore(&Default::default(), window, cx);
        });
        rhs.update_in(cx, |editor, window, cx| {
            editor.save(SaveOptions::default(), project.clone(), window, cx)
        })
        .await
        .unwrap();
        cx.run_until_parked();
        assert_eq!(index(), staged);
        assert_eq!(
            String::from_utf8(fs.read_file_sync(&file).unwrap()).unwrap(),
            staged
        );
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("same.txt")),
        );

        rhs.update_in(cx, |editor, window, cx| {
            editor.undo(&Default::default(), window, cx);
            editor.save(SaveOptions::default(), project.clone(), window, cx)
        })
        .await
        .unwrap();
        cx.run_until_parked();
        assert_eq!(index(), staged);
        assert_eq!(
            String::from_utf8(fs.read_file_sync(&file).unwrap()).unwrap(),
            working
        );
    }

    #[gpui::test]
    async fn test_hunk_restore_does_not_unstage_a_whole_added_file(cx: &mut TestAppContext) {
        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        let dot_git = root.join(".git");
        fs.insert_tree(root, json!({ ".git": {}, "new.txt": "working text\n" }))
            .await;
        fs.set_head_for_repo(&dot_git, &[], "deadbeef");
        fs.set_index_for_repo(&dot_git, &[("new.txt", "staged text\n".into())]);
        let project = Project::test(fs.clone(), [root], cx).await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at(workspace, None, window, cx)
        });
        cx.run_until_parked();
        let item = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let rhs = item.read_with(cx, |item, cx| item.editor(cx).read(cx).rhs_editor().clone());
        rhs.update_in(cx, |editor, window, cx| {
            editor.restore_diff_hunks_in_ranges(
                vec![editor::Anchor::Min..editor::Anchor::Max],
                window,
                cx,
            );
        });
        cx.run_until_parked();
        fs.with_git_state(&dot_git, false, |state| {
            let path = ::git::repository::RepoPath::from_rel_path(rel_path("new.txt"));
            assert_eq!(
                state.index_contents.get(&path).unwrap().as_slice(),
                b"staged text\n"
            );
        })
        .unwrap();
        assert_eq!(
            fs.read_file_sync(root.join("new.txt")).unwrap(),
            b"working text\n"
        );
    }

    #[gpui::test]
    async fn test_changes_bulk_stage_targets_the_displayed_worktree(cx: &mut TestAppContext) {
        use crate::git_panel::{FirstEntry, GitPanel, await_git_panel_entries};
        use gpui::Modifiers;
        use workspace::item::test::TestItem;

        init_test(cx);
        editor::test::use_production_assets(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            language_model::init(cx);
            <dyn project::Fs>::set_global(fs.clone(), cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([
                gpui::KeyBinding::new("ctrl-alt-7", UnstageAll, Some("GitDiff > Editor")),
                gpui::KeyBinding::new(
                    "cmd-up",
                    FirstEntry,
                    Some("GitPanel && ChangesList && !GitBranchSelector && !GitRepositorySelector"),
                ),
            ]);
        });
        let left = Path::new(path!("/first/repo"));
        let right = Path::new(path!("/second/repo"));
        let sha = "0123456789012345678901234567890123456789";
        fs.insert_tree(left, json!({".git": {}, "same.txt": "working A\n"}))
            .await;
        fs.add_linked_worktree_for_repo(
            &left.join(".git"),
            false,
            ::git::repository::Worktree {
                path: right.to_path_buf(),
                ref_name: Some("refs/heads/topic".into()),
                sha: sha.into(),
                is_main: false,
                is_bare: false,
            },
        )
        .await;
        fs.insert_file(&right.join("same.txt"), b"working B\n".to_vec())
            .await;
        for root in [left, right] {
            let marker = root.join(".git");
            fs.set_head_for_repo(&marker, &[("same.txt", "base\n".into())], sha);
            fs.set_index_for_repo(&marker, &[("same.txt", "base\n".into())]);
        }
        fs.insert_file(&right.join("z.txt"), b"neighbor edit\n".to_vec())
            .await;
        fs.set_head_for_repo(
            &right.join(".git"),
            &[
                ("same.txt", "base\n".into()),
                ("z.txt", "neighbor base\n".into()),
            ],
            sha,
        );
        fs.set_index_for_repo(
            &right.join(".git"),
            &[
                ("same.txt", "base\n".into()),
                ("z.txt", "neighbor base\n".into()),
            ],
        );
        let project = Project::test(fs.clone(), [left, right], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [left_path, right_path] = [left, right].map(|root| {
            project.read_with(cx, |project, cx| {
                project
                    .project_path_for_absolute_path(&root.join("same.txt"), cx)
                    .unwrap()
            })
        });
        let neighbor = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&right.join("z.txt"), cx)
                .unwrap()
        });
        let git_store = project.read_with(cx, |project, _| project.git_store().clone());
        let index = |root: &Path| {
            fs.with_git_state(&root.join(".git"), false, |state| {
                let key = ::git::repository::RepoPath::from_rel_path(rel_path("same.txt"));
                state.index_contents.get(&key).unwrap().clone()
            })
            .unwrap()
        };
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.simulate_resize(gpui::size(px(1500.), px(800.)));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let other = cx.new(TestItem::new);
        let (panel, toolbar) = workspace.update_in(cx, |workspace, window, cx| {
            git_store.update(cx, |store, cx| {
                store.set_active_repo_for_path(&left_path, cx)
            });
            let panel = GitPanel::new_test(workspace, window, cx);
            workspace.add_panel(panel.clone(), window, cx);
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            workspace
                .active_pane()
                .read(cx)
                .toolbar()
                .clone()
                .update(cx, |pane, cx| {
                    pane.add_item(toolbar.clone(), window, cx);
                });
            workspace.add_item_to_active_pane(Box::new(other.clone()), None, true, window, cx);
            ProjectDiff::deploy_at_project_path(workspace, right_path.clone(), window, cx);
            (panel, toolbar)
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let right_repo = diff
            .read_with(cx, |diff, cx| diff.repo(cx).unwrap())
            .downgrade();
        let select_panel_left = |cx: &mut gpui::VisualTestContext| {
            git_store.update(cx, |store, cx| {
                store.set_active_repo_for_path(&left_path, cx)
            });
            cx.run_until_parked();
        };
        let assert_different_targets = |cx: &gpui::VisualTestContext| {
            panel.read_with(cx, |panel, cx| {
                let repo = panel.active_repository().unwrap().read(cx);
                assert_eq!(repo.work_directory_abs_path.as_ref(), left);
            });
            diff.read_with(cx, |diff, cx| {
                assert_eq!(
                    diff.diff.read(cx).active_project_path(cx),
                    Some(right_path.clone())
                );
                assert_eq!(diff.repo(cx).unwrap().downgrade(), right_repo);
            });
        };
        select_panel_left(cx);
        assert_different_targets(cx);

        // A rendered callback for B must be inert if the same diff item has since moved to A.
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, left_path.clone(), window, cx);
        });
        toolbar.update_in(cx, |toolbar, window, cx| {
            toolbar.change_all_files_stage(true, &diff.downgrade(), Some(&right_repo), window, cx);
        });
        cx.run_until_parked();
        assert_eq!(index(left), b"base\n");
        assert_eq!(index(right), b"base\n");

        for (split, name, rem) in [(false, "Islands Light", 13.), (true, "Islands Dark", 19.5)] {
            workspace.update_in(cx, |workspace, window, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                ProjectDiff::deploy_at_project_path(workspace, right_path.clone(), window, cx);
            });
            cx.run_until_parked();
            let editor = diff.read_with(cx, |diff, cx| diff.editor(cx));
            if split {
                editor.update_in(cx, |editor, window, cx| editor.split(window, cx));
                cx.run_until_parked();
            }
            assert_eq!(editor.read_with(cx, |editor, _| editor.is_split()), split);
            select_panel_left(cx);
            assert_different_targets(cx);
            let stage = cx
                .debug_bounds("stage-all")
                .expect("visible Stage All control");
            cx.simulate_click(stage.center(), Modifiers::none());

            cx.update(|window, cx| assert!(diff.focus_handle(cx).is_focused(window)));
            assert_eq!(index(left), b"base\n");
            assert_eq!(index(right), b"working B\n");

            let unstage = cx
                .debug_bounds("unstage-all")
                .expect("visible Unstage All control");
            assert_eq!(stage.size, unstage.size);
            cx.simulate_keystrokes("ctrl-alt-7");
            assert_eq!(index(left), b"base\n");
            assert_eq!(index(right), b"base\n");
            cx.update(|window, cx| assert!(diff.focus_handle(cx).is_focused(window)));
        }
        // Dispatch in the same foreground update as the tab change so the
        // repository job can only complete after the editor has lost focus.
        let other_focus = cx.update(|window, cx| {
            window.dispatch_action(StageAll.boxed_clone(), cx);
            workspace.update(cx, |workspace, cx| {
                assert!(workspace.activate_item(&other, true, true, window, cx));
                other.focus_handle(cx)
            })
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(other_focus.is_focused(window)));
        assert_eq!(index(left), b"base\n");
        assert_eq!(index(right), b"working B\n");
        assert_eq!(
            fs.read_file_sync(&left.join("same.txt")).unwrap(),
            b"working A\n"
        );
        assert_eq!(
            fs.read_file_sync(&right.join("same.txt")).unwrap(),
            b"working B\n"
        );

        cx.simulate_resize(gpui::size(px(820.), px(750.)));
        workspace.update_in(cx, |workspace, window, cx| {
            assert!(workspace.activate_item(&diff, true, true, window, cx));
            workspace.open_panel::<GitPanel>(window, cx);
        });
        cx.run_until_parked();
        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        for (split_view, name, rem) in [(false, "Islands Light", 13.), (true, "Islands Dark", 19.5)]
        {
            split.update_in(cx, |editor, window, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                if editor.is_split() != split_view {
                    editor.toggle_split(&editor::ToggleSplitDiff, window, cx);
                }
            });
            cx.run_until_parked();
            select_panel_left(cx);
            await_git_panel_entries(&panel, cx).await;
            let focus = panel.read_with(cx, |panel, cx| panel.focus_handle(cx));
            diff.update_in(cx, |diff, window, cx| {
                diff.move_to_project_path(&neighbor, window, cx)
            });
            cx.update(|window, cx| focus.focus(window, cx));
            cx.run_until_parked();
            assert_eq!(
                diff.read_with(cx, |diff, cx| diff.active_project_path(cx)),
                Some(neighbor.clone())
            );

            // The same relative path exists in both worktrees. Only moving in the
            // matching repository may change the displayed diff selection.
            cx.simulate_keystrokes("cmd-up");
            cx.run_until_parked();
            assert_eq!(
                panel.read_with(cx, |panel, _| panel
                    .selected_file_history_target()
                    .unwrap()
                    .1),
                ::git::repository::RepoPath::from_rel_path(rel_path("same.txt")),
            );
            assert_eq!(
                diff.read_with(cx, |diff, cx| diff.active_project_path(cx)),
                Some(neighbor.clone())
            );
            cx.update(|window, _| assert!(focus.is_focused(window)));

            git_store.update(cx, |store, cx| {
                store.set_active_repo_for_path(&right_path, cx)
            });
            cx.run_until_parked();
            await_git_panel_entries(&panel, cx).await;
            cx.simulate_keystrokes("cmd-up");
            cx.run_until_parked();
            assert_eq!(
                diff.read_with(cx, |diff, cx| diff.active_project_path(cx)),
                Some(right_path.clone())
            );
            cx.update(|window, _| assert!(focus.is_focused(window)));
        }
        assert_eq!(index(left), b"base\n");
        assert_eq!(index(right), b"working B\n");
    }

    #[gpui::test]
    async fn test_project_diff_switches_same_named_worktrees_without_retargeting_stage(
        cx: &mut TestAppContext,
    ) {
        assert_project_diff_stage_stays_in_its_worktree(cx, DiffViewStyle::Unified).await;
    }

    #[gpui::test]
    async fn test_project_diff_switches_same_named_worktrees_without_retargeting_stage_in_split_diff(
        cx: &mut TestAppContext,
    ) {
        assert_project_diff_stage_stays_in_its_worktree(cx, DiffViewStyle::Split).await;
    }

    async fn assert_project_diff_stage_stays_in_its_worktree(
        cx: &mut TestAppContext,
        style: DiffViewStyle,
    ) {
        use DiffHunkSecondaryStatus::{
            HasSecondaryHunk, NoSecondaryHunk, OverlapsWithSecondaryHunk,
        };
        use workspace::item::test::TestItem;

        init_test(cx);
        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(style)
                });
            });
        });

        let fs = FakeFs::new(cx.executor());
        let left = Path::new(path!("/first/repo"));
        let right = Path::new(path!("/second/repo"));
        let context = (0..20)
            .map(|row| format!("context {row}\n"))
            .collect::<String>();
        let committed = format!("first original\nsecond original\n{context}last original\n");
        let left_index = format!("first A staged\nsecond original\n{context}last original\n");
        let left_working = format!("first A staged\nsecond original\n{context}last A working\n");
        let right_index = format!("first B staged\nsecond original\n{context}last original\n");
        let right_working = format!("first B staged\nsecond B working\n{context}last B working\n");
        let right_after_stage =
            format!("first B staged\nsecond original\n{context}last B working\n");

        fs.insert_tree(
            left,
            json!({ ".git": {}, "same.txt": left_working.clone() }),
        )
        .await;
        let sha = "0123456789012345678901234567890123456789";
        fs.add_linked_worktree_for_repo(
            &left.join(".git"),
            false,
            ::git::repository::Worktree {
                path: right.to_path_buf(),
                ref_name: Some("refs/heads/topic".into()),
                sha: sha.into(),
                is_main: false,
                is_bare: false,
            },
        )
        .await;
        fs.insert_file(&right.join("same.txt"), right_working.as_bytes().to_vec())
            .await;
        for (root, index) in [(left, &left_index), (right, &right_index)] {
            let dot_git = root.join(".git");
            fs.set_head_for_repo(&dot_git, &[("same.txt", committed.clone())], sha);
            fs.set_index_for_repo(&dot_git, &[("same.txt", index.to_string())]);
        }
        let read_index = |root: &Path| {
            fs.with_git_state(&root.join(".git"), false, |state| {
                let key = ::git::repository::RepoPath::from_rel_path(rel_path("same.txt"));
                String::from_utf8(state.index_contents.get(&key).unwrap().clone()).unwrap()
            })
            .unwrap()
        };
        let project = Project::test(fs.clone(), [left, right], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let [left_path, right_path] = [left, right].map(|root| {
            project.read_with(cx, |project, cx| {
                project
                    .project_path_for_absolute_path(&root.join("same.txt"), cx)
                    .unwrap()
            })
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let other_item = cx.new(TestItem::new);
        let toolbar = workspace.update_in(cx, |workspace, window, cx| {
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            workspace
                .active_pane()
                .read(cx)
                .toolbar()
                .clone()
                .update(cx, |pane_toolbar, cx| {
                    pane_toolbar.add_item(toolbar.clone(), window, cx);
                });
            workspace.add_item_to_active_pane(Box::new(other_item.clone()), None, true, window, cx);
            ProjectDiff::deploy_at_project_path(workspace, left_path.clone(), window, cx);
            toolbar
        });
        cx.run_until_parked();
        let item = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let split = item.read_with(cx, |diff, cx| diff.editor(cx));
        if style == DiffViewStyle::Split {
            split.update_in(cx, |editor, window, cx| editor.split(window, cx));
            cx.run_until_parked();
        }
        let rhs = split.read_with(cx, |editor, _| {
            assert_eq!(editor.is_split(), style == DiffViewStyle::Split);
            editor.rhs_editor().clone()
        });
        let statuses = |editor: &Editor, cx: &App| {
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            editor
                .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], &snapshot)
                .map(|hunk| hunk.status.secondary)
                .collect::<Vec<_>>()
        };
        assert_eq!(
            rhs.read_with(cx, statuses),
            [NoSecondaryHunk, HasSecondaryHunk]
        );

        let current_hunk = |editor: &Entity<Editor>, cx: &gpui::VisualTestContext| {
            editor.read_with(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                let head = editor.selections.newest_anchor().head();
                editor
                    .diff_hunks_in_ranges(&[head..head], &snapshot)
                    .next()
                    .unwrap()
                    .diff_base_byte_range
            })
        };
        cx.simulate_resize(gpui::size(px(1500.), px(750.)));
        cx.run_until_parked();
        let expected_hunk = split.update_in(cx, |split, window, cx| {
            let active = split.lhs_editor().unwrap_or(&rhs).clone();
            let expected = active.update(cx, |editor, cx| {
                editor.focus_handle(cx).focus(window, cx);
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                let hunk = snapshot.diff_hunks().last().unwrap();
                let anchor = hunk.multi_buffer_range.start;
                editor.change_selections(
                    editor::SelectionEffects::no_scroll(),
                    window,
                    cx,
                    |selections| {
                        selections.select_ranges([anchor..anchor]);
                    },
                );
                hunk.diff_base_byte_range
            });
            // The deferred companion selection has not run yet.
            split.toggle_split(&editor::ToggleSplitDiff, window, cx);
            expected
        });
        cx.run_until_parked();

        let other_side = split.read_with(cx, |split, _| split.lhs_editor().unwrap_or(&rhs).clone());
        assert_eq!(current_hunk(&other_side, cx), expected_hunk);
        assert_eq!(
            item.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(left_path.clone())
        );
        split.update_in(cx, |editor, window, cx| {
            editor.toggle_split(&editor::ToggleSplitDiff, window, cx);
        });
        cx.run_until_parked();
        assert_eq!(
            item.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(left_path.clone())
        );

        let (eof_selection, eof_change) = rhs.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            let change = snapshot.diff_hunks().last().unwrap();
            let selection = change.multi_buffer_range.start;
            editor.change_selections(
                editor::SelectionEffects::no_scroll(),
                window,
                cx,
                |selections| selections.select_ranges([selection..selection]),
            );
            editor.set_scroll_anchor(
                editor::scroll::ScrollAnchor {
                    anchor: selection,
                    offset: Default::default(),
                },
                window,
                cx,
            );
            (selection, change.diff_base_byte_range)
        });
        cx.run_until_parked();
        let scroll = rhs.update_in(cx, |editor, _, cx| editor.scroll_position(cx));
        let context_button = cx
            .debug_bounds("project-diff-context")
            .expect("mounted context");
        assert!(
            !rhs.read_with(cx, |editor, cx| editor.text(cx))
                .contains("context 10")
        );
        cx.simulate_click(context_button.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        assert!(
            rhs.read_with(cx, |editor, cx| editor.text(cx))
                .contains("context 10")
        );
        assert_eq!(current_hunk(&rhs, cx), eof_change);
        rhs.update_in(cx, |editor, window, cx| {
            assert_eq!(editor.selections.newest_anchor().head(), eof_selection);
            assert!(editor.focus_handle(cx).is_focused(window));
            assert!(editor.scroll_position(cx).y >= scroll.y);
        });

        cx.simulate_click(context_button.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        assert!(
            !rhs.read_with(cx, |editor, cx| editor.text(cx))
                .contains("context 10")
        );
        assert_eq!(current_hunk(&rhs, cx), eof_change);
        assert_eq!(
            rhs.update_in(cx, |editor, _, cx| editor.scroll_position(cx)),
            scroll
        );
        cx.simulate_click(context_button.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        let stale_target = toolbar.read_with(cx, |toolbar, cx| toolbar.target(cx).unwrap());
        let initial_wrap = split.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx));
        let wrap = cx
            .debug_bounds("project-diff-soft-wrap")
            .expect("Changes soft-wrap button");
        cx.simulate_click(wrap.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        split.read_with(cx, |editor, cx| {
            assert_eq!(editor.soft_wrap_enabled(cx), !initial_wrap);
            if let Some(lhs) = editor.lhs_editor() {
                let left = lhs.read(cx).soft_wrap_mode(cx);
                let right = editor.rhs_editor().read(cx).soft_wrap_mode(cx);
                assert_eq!(std::mem::discriminant(&left), std::mem::discriminant(&right));
                if let (editor::SoftWrap::Bounded(left), editor::SoftWrap::Bounded(right)) =
                    (left, right)
                {
                    assert_eq!(left, right);
                }
            }
        });
        assert_eq!(current_hunk(&rhs, cx), eof_change);
        let whitespace = cx
            .debug_bounds("project-diff-whitespace")
            .expect("Changes whitespace dropdown");
        cx.simulate_click(whitespace.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        let show = cx
            .debug_bounds("MENU_ITEM-Show Whitespaces")
            .expect("Show Whitespaces action");
        cx.simulate_click(show.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        split.read_with(cx, |editor, cx| {
            assert_eq!(
                editor.rhs_editor().read(cx).whitespace_setting(cx),
                ShowWhitespaceSetting::All
            );
            if let Some(lhs) = editor.lhs_editor() {
                assert_eq!(
                    lhs.read(cx).whitespace_setting(cx),
                    ShowWhitespaceSetting::All
                );
            }
        });
        assert_eq!(current_hunk(&rhs, cx), eof_change);
        let default_numbers =
            cx.update(|_, cx| editor::EditorSettings::get_global(cx).gutter.line_numbers);
        let numbers = cx
            .debug_bounds("project-diff-line-numbers")
            .expect("mounted line numbers");
        cx.simulate_click(numbers.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        assert_eq!(
            rhs.read_with(cx, |editor, cx| editor.line_numbers_enabled(cx)),
            !default_numbers
        );
        assert_eq!(current_hunk(&rhs, cx), eof_change);
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_index);
        let position = cx.debug_bounds("project-diff-context").unwrap().center();
        cx.update(|window, cx| {
            window.dispatch_event(
                gpui::PlatformInput::MouseDown(gpui::MouseDownEvent {
                    position,
                    button: gpui::MouseButton::Left,
                    modifiers: gpui::Modifiers::none(),
                    click_count: 1,
                    first_mouse: false,
                }),
                cx,
            );
        });

        // Queue staging while A supplies the hunks, then switch to B and focus
        // a different tab before the async task can read a new editor snapshot.
        let other_focus = workspace.update_in(cx, |workspace, window, cx| {
            rhs.update(cx, |editor, cx| {
                editor.stage_or_unstage_diff_hunks(
                    true,
                    vec![editor::Anchor::Min..editor::Anchor::Max],
                    window,
                    cx,
                );
            });
            ProjectDiff::deploy_at_project_path(workspace, right_path.clone(), window, cx);
            assert!(workspace.activate_item(&other_item, true, true, window, cx));
            let focus = other_item.read(cx).focus_handle(cx);
            assert!(focus.is_focused(window));
            focus
        });
        cx.run_until_parked();
        item.update_in(cx, |item, window, cx| {
            assert!(other_focus.is_focused(window));
            assert_eq!(
                item.diff.read(cx).active_project_path(cx),
                Some(right_path.clone())
            );
            assert_eq!(
                item.repo(cx)
                    .unwrap()
                    .read(cx)
                    .work_directory_abs_path
                    .as_ref(),
                right
            );
        });
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_index);
        assert_eq!(
            rhs.read_with(cx, statuses),
            [OverlapsWithSecondaryHunk, HasSecondaryHunk]
        );

        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, right_path.clone(), window, cx);
        });
        cx.run_until_parked();
        let peer_position = cx.debug_bounds("project-diff-context").unwrap().center();
        cx.update(|window, cx| {
            window.dispatch_event(
                gpui::PlatformInput::MouseUp(gpui::MouseUpEvent {
                    position: peer_position,
                    button: gpui::MouseButton::Left,
                    modifiers: gpui::Modifiers::none(),
                    click_count: 1,
                }),
                cx,
            );
        });
        toolbar.update_in(cx, |toolbar, window, cx| {
            toolbar.toggle_context(&stale_target, cx);
            toolbar.toggle_line_numbers(&stale_target, cx);
            toolbar.toggle_soft_wrap(&stale_target, cx);
            toolbar.set_whitespace(&stale_target, Some(ShowWhitespaceSetting::None), cx);
            toolbar.set_highlight_mode(&stale_target, DiffHighlightMode::Lines, cx);
            toolbar.dispatch_action(&stale_target, &StageAndNext, window, cx);
        });
        cx.run_until_parked();
        assert!(
            rhs.read_with(cx, |editor, cx| editor.text(cx))
                .contains("context 10")
        );
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_index);

        // On B the last hunk is at the same file row as A's unstaged hunk.
        // Staging it must leave B's partially staged first hunk intact.
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, right_path.clone(), window, cx);
            rhs.update(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                let last_hunk = snapshot.diff_hunks().nth(1).unwrap();
                let anchor = last_hunk.multi_buffer_range.start;
                editor.stage_or_unstage_diff_hunks(true, vec![anchor..anchor], window, cx);
            });
        });
        cx.run_until_parked();
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_after_stage);
        assert_eq!(
            split.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx)),
            !initial_wrap
        );
        assert_eq!(
            split.read_with(cx, |editor, cx| editor.whitespace_override(cx)),
            Some(ShowWhitespaceSetting::All)
        );
        assert_eq!(
            split.read_with(cx, |editor, cx| editor.diff_highlight_mode(cx)),
            DiffHighlightMode::Words
        );
        assert_eq!(
            rhs.read_with(cx, |editor, cx| editor.line_numbers_enabled(cx)),
            !default_numbers
        );
        cx.update(|_, cx| {
            assert_eq!(
                editor::EditorSettings::get_global(cx).gutter.line_numbers,
                default_numbers
            )
        });
        assert!(
            rhs.read_with(cx, |editor, cx| editor.text(cx))
                .contains("context 10")
        );

        assert_eq!(
            rhs.read_with(cx, statuses),
            [OverlapsWithSecondaryHunk, NoSecondaryHunk]
        );

        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, left_path.clone(), window, cx);
        });
        cx.run_until_parked();
        let reopened = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        assert_eq!(reopened, item);
        assert_eq!(
            reopened.read_with(cx, |diff, cx| diff.diff.read(cx).active_project_path(cx)),
            Some(left_path.clone())
        );
        assert_eq!(
            rhs.read_with(cx, statuses),
            [NoSecondaryHunk, HasSecondaryHunk]
        );
        assert_eq!(
            split.read_with(cx, |editor, _| editor.is_split()),
            style == DiffViewStyle::Split
        );
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_after_stage);
        for (root, working) in [(left, &left_working), (right, &right_working)] {
            assert_eq!(
                fs.read_file_sync(&root.join("same.txt")).unwrap(),
                working.as_bytes()
            );
        }

        let model = reopened.read_with(cx, |diff, _| diff.diff.clone());
        let selected_editor = split.read_with(cx, |split, _| {
            split
                .lhs_editor()
                .unwrap_or_else(|| split.rhs_editor())
                .clone()
        });
        selected_editor.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            let range = snapshot.diff_hunks().next().unwrap().multi_buffer_range;
            editor.change_selections(
                editor::SelectionEffects::no_scroll(),
                window,
                cx,
                |selections| {
                    selections.select_ranges([range]);
                },
            );
        });
        let stale_restore = model.read_with(cx, |diff, cx| diff.restore_selection(cx).unwrap());
        let renamed = ProjectPath {
            worktree_id: left_path.worktree_id,
            path: rel_path("renamed.txt").into(),
        };
        let entry = project.read_with(cx, |project, cx| {
            project.entry_for_path(&left_path, cx).unwrap().id
        });
        project
            .update(cx, |project, cx| {
                project.rename_entry(entry, renamed.clone(), cx)
            })
            .await
            .unwrap();
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        cx.run_until_parked();

        let shown = reopened.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx));
        assert_eq!(
            shown
                .iter()
                .filter(|path| path.as_str() == "renamed.txt")
                .count(),
            1
        );
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, renamed.clone(), window, cx);
        });
        cx.run_until_parked();
        assert_eq!(
            model.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(renamed.clone())
        );
        model.update_in(cx, |model, window, cx| {
            model.restore_selected_hunks(&stale_restore, window, cx);
        });
        assert_eq!(
            rhs.read_with(cx, |editor, cx| editor
                .active_buffer(cx)
                .unwrap()
                .read(cx)
                .text()),
            left_working
        );

        fs.remove_file(&left.join("renamed.txt"), Default::default())
            .await
            .unwrap();
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        cx.run_until_parked();
        assert!(
            !reopened
                .read_with(cx, |diff, cx| diff.excerpt_file_paths(cx))
                .iter()
                .any(|path| path == "renamed.txt")
        );
        assert_ne!(
            model.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(renamed)
        );

        let sibling = right_path;
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, sibling.clone(), window, cx);
        });
        cx.run_until_parked();
        assert_eq!(
            model.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(sibling)
        );
        assert_eq!(read_index(left), left_index);
        assert_eq!(read_index(right), right_after_stage);
        assert_eq!(
            fs.read_file_sync(&right.join("same.txt")).unwrap(),
            right_working.as_bytes()
        );
    }

    #[gpui::test]
    async fn test_project_diff_actions_filter_mixed_staged_and_unstaged_hunks(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);

        let committed_contents = r#"
            fn main() {
                println!("hello world");
            }
        "#
        .unindent();
        let staged_contents = r#"
            fn main() {
                println!("goodbye world");
            }
        "#
        .unindent();
        let file_contents = r#"
            // print goodbye
            fn main() {
                println!("goodbye world");
            }
        "#
        .unindent();

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "src": {
                    "main.rs": file_contents,
                }
            }),
        )
        .await;

        fs.set_head_for_repo(
            Path::new(path!("/project/.git")),
            &[("src/main.rs", committed_contents)],
            "deadbeef",
        );
        fs.set_index_for_repo(
            Path::new(path!("/project/.git")),
            &[("src/main.rs", staged_contents)],
        );

        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        cx.run_until_parked();

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(project_diff::Diff.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let diff_item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let diff_editor =
            diff_item.read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());
        assert_eq!(
            diff_editor.read_with(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], &snapshot)
                    .map(|hunk| hunk.status.secondary)
                    .collect::<Vec<_>>()
            }),
            vec![
                DiffHunkSecondaryStatus::HasSecondaryHunk,
                DiffHunkSecondaryStatus::NoSecondaryHunk,
            ]
        );

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(git_actions::ViewUnstagedChanges.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let unstaged_item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<UnstagedDiff>(cx).unwrap()
        });
        assert_ne!(diff_item.entity_id(), unstaged_item.entity_id());
        let unstaged_editor = workspace.update(cx, |workspace, cx| {
            let active_item = workspace.active_item(cx).unwrap();
            assert_eq!(active_item.tab_content_text(0, cx), "Unstaged Changes");
            active_item
                .act_as::<DiffMultibuffer>(cx)
                .unwrap()
                .read(cx)
                .editor()
                .read(cx)
                .rhs_editor()
                .clone()
        });
        assert_eq!(
            unstaged_editor.read_with(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], &snapshot)
                    .map(|hunk| hunk.status.secondary)
                    .collect::<Vec<_>>()
            }),
            vec![DiffHunkSecondaryStatus::NoSecondaryHunk]
        );

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(git_actions::ViewUncommittedChanges.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let uncommitted_item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        assert_eq!(diff_item.entity_id(), uncommitted_item.entity_id());
        assert_eq!(
            uncommitted_item.read_with(cx, |diff, cx| diff.tab_content_text(0, cx)),
            "Changes"
        );
        let uncommitted_editor = uncommitted_item
            .read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());
        assert_eq!(
            uncommitted_editor.read_with(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], &snapshot)
                    .map(|hunk| hunk.status.secondary)
                    .collect::<Vec<_>>()
            }),
            vec![
                DiffHunkSecondaryStatus::HasSecondaryHunk,
                DiffHunkSecondaryStatus::NoSecondaryHunk,
            ]
        );

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(git_actions::ViewStagedChanges.boxed_clone(), cx);
        });
        cx.run_until_parked();

        let staged_editor = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<StagedDiff>(cx).unwrap();
            let active_item = workspace.active_item(cx).unwrap();
            assert_eq!(active_item.tab_content_text(0, cx), "Staged Changes");
            active_item
                .act_as::<DiffMultibuffer>(cx)
                .unwrap()
                .read(cx)
                .editor()
                .read(cx)
                .rhs_editor()
                .clone()
        });
        assert_eq!(
            staged_editor.read_with(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], &snapshot)
                    .map(|hunk| hunk.status.secondary)
                    .collect::<Vec<_>>()
            }),
            vec![DiffHunkSecondaryStatus::NoSecondaryHunk]
        );
    }

    #[gpui::test]
    async fn test_changes_viewer_switch_wraps_and_keeps_diff_focus(cx: &mut TestAppContext) {
        use gpui::Modifiers;

        init_test(cx);
        editor::test::use_production_assets(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| {
            <dyn project::Fs>::set_global(fs.clone(), cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.minimum_split_diff_width = Some(110.);
                });
            });
            cx.bind_keys([
                gpui::KeyBinding::new("f7", GoToHunk, Some("Editor && DiffEditor")),
                gpui::KeyBinding::new("shift-f7", GoToPreviousHunk, Some("Editor && DiffEditor")),
                gpui::KeyBinding::new("end", menu::SelectLast, Some("menu")),
                gpui::KeyBinding::new("up", menu::SelectPrevious, Some("menu")),
                gpui::KeyBinding::new("enter", menu::Confirm, Some("menu")),
                gpui::KeyBinding::new("escape", menu::Cancel, Some("menu")),
            ]);
        });
        let roots = [
            Path::new(path!("/first/repo")),
            Path::new(path!("/second/repo")),
        ];
        let gap = (0..30)
            .map(|row| format!("context {row}\n"))
            .collect::<String>();
        for (index, root) in roots.iter().enumerate() {
            let first = if index == 0 {
                "old first"
            } else {
                "old   first"
            };
            fs.insert_tree(
                root,
                json!({".git": {}, "same.txt": format!("{first}\n{gap}new last {index}\n")}),
            )
            .await;
            fs.set_head_and_index_for_repo(
                &root.join(".git"),
                &[("same.txt", format!("old first\n{gap}old last\n"))],
            );
        }
        let project = Project::test(fs, roots, cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let target = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&roots[1].join("same.txt"), cx)
                .unwrap()
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.update(|window, _| window.activate_window());
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace.update_in(cx, |workspace, window, cx| {
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            workspace
                .active_pane()
                .read(cx)
                .toolbar()
                .clone()
                .update(cx, |pane, cx| {
                    pane.add_item(toolbar, window, cx);
                });
            ProjectDiff::deploy_at_project_path(workspace, target.clone(), window, cx);
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx));
        let click = |selector, cx: &mut gpui::VisualTestContext| {
            let button = cx
                .debug_bounds(selector)
                .expect("mounted diff viewer control");
            cx.simulate_click(button.center(), Modifiers::none());
            cx.run_until_parked();
        };

        for (name, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            let width = px(370.);
            cx.simulate_resize(gpui::size(width, px(720.)));
            cx.update(|_, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            let toolbar = cx.debug_bounds("changes-diff-toolbar").unwrap();
            let previous = cx.debug_bounds("up-diff-action").unwrap();
            let next = cx.debug_bounds("down-diff-action").unwrap();
            let split = cx.debug_bounds("diff-style-split").unwrap();
            let unified = cx.debug_bounds("diff-style-unified").unwrap();
            assert!(previous.left() < next.left());
            assert!(split.left() < unified.left());
            assert_eq!(split.size, unified.size);
            let status = cx
                .debug_bounds("diff-hunk-status-2")
                .expect("both differences");
            for control in [previous, next, split, unified, status] {
                assert!(control.left() >= toolbar.left() && control.right() <= width);
                assert!(control.bottom() <= toolbar.bottom());
            }

            click("diff-style-split", cx);
            editor.read_with(cx, |editor, _| {
                assert_eq!(editor.diff_view_style(), DiffViewStyle::Split);
                assert!(!editor.is_split(), "the split is requested but too narrow");
            });
            cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));

            cx.simulate_resize(gpui::size(px(1500.), px(820.)));
            cx.run_until_parked();
            assert!(editor.read_with(cx, |editor, _| editor.is_split()));
            assert_eq!(
                editor.read_with(cx, |editor, cx| editor.active_project_path(cx)),
                Some(target.clone())
            );

            let rhs = editor.read_with(cx, |editor, _| editor.rhs_editor().clone());
            rhs.update_in(cx, |rhs, window, cx| {
                let snapshot = rhs.buffer().read(cx).snapshot(cx);
                let first = snapshot
                    .diff_hunks()
                    .next()
                    .unwrap()
                    .multi_buffer_range
                    .start;
                rhs.change_selections(
                    editor::SelectionEffects::no_scroll(),
                    window,
                    cx,
                    |selections| {
                        selections.select_ranges([first..first]);
                    },
                );
            });
            cx.simulate_keystrokes("f7");
            let second = rhs.read_with(cx, |rhs, cx| {
                assert_eq!(editor.read(cx).diff_hunk_navigation(cx), (true, false));
                rhs.selections.newest_anchor().head()
            });
            cx.simulate_keystrokes("shift-f7");
            assert_ne!(
                rhs.read_with(cx, |rhs, _| rhs.selections.newest_anchor().head()),
                second
            );
            cx.simulate_keystrokes("f7");
            assert!(cx.debug_bounds("down-disabled-icon").is_some());
            click("diff-style-unified", cx);
            editor.read_with(cx, |editor, cx| {
                assert_eq!(editor.diff_view_style(), DiffViewStyle::Unified);
                assert!(!editor.is_split());
                assert_eq!(editor.active_project_path(cx), Some(target.clone()));
                assert_eq!(editor.diff_hunk_navigation(cx), (true, false));
            });
            cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));
        }

        let diff_positions = |cx: &gpui::VisualTestContext| {
            editor.read_with(cx, |editor, cx| {
                editor
                    .rhs_editor()
                    .read(cx)
                    .buffer()
                    .read(cx)
                    .snapshot(cx)
                    .diff_hunks()
                    .map(|hunk| (hunk.multi_buffer_range, hunk.diff_base_byte_range))
                    .collect::<Vec<_>>()
            })
        };
        let hunks = diff_positions(cx);
        assert_eq!(
            hunks.len(),
            2,
            "whitespace-only and textual changes are distinct hunks"
        );

        click("project-diff-whitespace", cx);
        click("MENU_ITEM-Hide Whitespaces", cx);
        assert_eq!(diff_positions(cx), hunks);

        click("project-diff-whitespace", cx);
        cx.debug_bounds("MENU_ITEM-Highlight lines")
            .expect("highlighting menu entry");
        cx.simulate_keystrokes("end up enter");
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.diff_highlight_mode(cx)),
            DiffHighlightMode::Lines
        );
        assert_eq!(diff_positions(cx), hunks);
        cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));

        click("diff-style-split", cx);
        editor.read_with(cx, |editor, cx| {
            assert_eq!(
                editor.lhs_editor().unwrap().read(cx).diff_highlight_mode(),
                DiffHighlightMode::Lines
            );
            assert_eq!(
                editor.rhs_editor().read(cx).diff_highlight_mode(),
                DiffHighlightMode::Lines
            );
        });
        let peer = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&roots[0].join("same.txt"), cx)
                .unwrap()
        });
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, peer.clone(), window, cx);
        });
        cx.run_until_parked();
        editor.read_with(cx, |editor, cx| {
            assert_eq!(editor.active_project_path(cx), Some(peer.clone()));
            assert_eq!(editor.diff_highlight_mode(cx), DiffHighlightMode::Lines);
        });
        assert!(cx.debug_bounds("diff-hunk-status-1").is_some());
        assert!(cx.debug_bounds("diff-hunk-status-2").is_none());
        click("project-diff-whitespace", cx);
        cx.simulate_keystrokes("end escape");
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.diff_highlight_mode(cx)),
            DiffHighlightMode::Lines
        );
        cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));
        click("project-diff-whitespace", cx);
        cx.simulate_keystrokes("end enter");
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.diff_highlight_mode(cx)),
            DiffHighlightMode::Words
        );

        click("project-diff-whitespace", cx);
        cx.simulate_keystrokes("end up enter");
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.diff_highlight_mode(cx)),
            DiffHighlightMode::Lines
        );
        cx.dispatch_action(workspace::pane::CloseActiveItem::default());
        cx.run_until_parked();
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, target.clone(), window, cx);
        });
        cx.run_until_parked();
        let reopened = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        assert_ne!(reopened, diff);
        reopened.read_with(cx, |diff, cx| {
            let editor = diff.editor(cx).read(cx);
            assert_eq!(editor.active_project_path(cx), Some(target));
            assert_eq!(editor.diff_highlight_mode(cx), DiffHighlightMode::Words);
        });
    }

    #[gpui::test]
    async fn test_changes_trim_whitespace_is_review_only_and_resets_to_exact(
        cx: &mut TestAppContext,
    ) {
        use gpui::Modifiers;

        init_test(cx);
        editor::test::use_production_assets(cx);
        cx.update(|cx| {
            cx.bind_keys([
                gpui::KeyBinding::new("home", menu::SelectFirst, Some("menu")),
                gpui::KeyBinding::new("down", menu::SelectNext, Some("menu")),
                gpui::KeyBinding::new("enter", menu::Confirm, Some("menu")),
            ]);
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.minimum_split_diff_width = Some(110.);
                });
            });
        });
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/comparison/repo"));
        let gap = (0..24)
            .map(|row| format!("keep {row}\n"))
            .collect::<String>();
        let base = format!("  first \n{gap}old words\n");
        let index = format!("first\n{gap}old words\n");
        let working = format!("first\n{gap}new words\n");
        fs.insert_tree(
            root,
            json!({".git": {}, "same.txt": working, "spaces.txt": "clean\n"}),
        )
        .await;
        fs.set_head_for_repo(
            &root.join(".git"),
            &[("same.txt", base), ("spaces.txt", " clean \n".into())],
            "0123456789012345678901234567890123456789",
        );
        fs.set_index_for_repo(
            &root.join(".git"),
            &[
                ("same.txt", index.clone()),
                ("spaces.txt", " clean \n".into()),
            ],
        );
        let project = Project::test(fs.clone(), [root], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let target = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&root.join("same.txt"), cx)
                .unwrap()
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.simulate_resize(gpui::size(px(1500.), px(820.)));
        cx.update(|window, _| window.activate_window());
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace.update_in(cx, |workspace, window, cx| {
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            workspace
                .active_pane()
                .read(cx)
                .toolbar()
                .clone()
                .update(cx, |pane, cx| {
                    pane.add_item(toolbar, window, cx);
                });
            ProjectDiff::deploy_at_project_path(workspace, target.clone(), window, cx);
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        let hunks = |cx: &gpui::VisualTestContext| {
            diff.read_with(cx, |diff, cx| {
                diff.multibuffer(cx)
                    .read(cx)
                    .snapshot(cx)
                    .diff_hunks()
                    .map(|hunk| {
                        (
                            hunk.buffer_id,
                            hunk.diff_base_byte_range,
                            hunk.status.secondary,
                        )
                    })
                    .collect::<Vec<_>>()
            })
        };
        let exact = hunks(cx);
        assert_eq!(exact.len(), 3);
        assert!(cx.debug_bounds("diff-hunk-status-3").is_some());
        assert_eq!(
            exact
                .iter()
                .filter(|(_, _, status)| *status == DiffHunkSecondaryStatus::NoSecondaryHunk)
                .count(),
            1
        );

        let click = |selector, cx: &mut gpui::VisualTestContext| {
            let button = cx.debug_bounds(selector).expect("mounted diff control");
            cx.simulate_click(button.center(), Modifiers::none());
            cx.run_until_parked();
        };
        click("project-diff-whitespace", cx);
        cx.simulate_keystrokes("home down enter");
        let staged = exact
            .iter()
            .find(|(_, _, status)| *status == DiffHunkSecondaryStatus::NoSecondaryHunk)
            .unwrap();
        let retained = exact
            .iter()
            .find(|(buffer, _, status)| {
                *buffer == staged.0 && *status == DiffHunkSecondaryStatus::HasSecondaryHunk
            })
            .unwrap();
        assert_eq!(hunks(cx), vec![retained.clone()]);
        cx.run_until_parked();
        assert!(cx.debug_bounds("diff-hunk-status-1").is_some());
        assert!(cx.debug_bounds("diff-hunk-status-3").is_none());
        let model = diff.read_with(cx, |diff, _| diff.diff.clone());
        assert!(!model.read_with(cx, |model, _| model.has_exact_whitespace_fallback()));
        cx.update(|window, cx| assert!(split.focus_handle(cx).is_focused(window)));

        click("diff-style-split", cx);
        split.update_in(cx, |split, window, cx| {
            split.rhs_editor().update(cx, |editor, cx| {
                let snapshot = editor.buffer().read(cx).snapshot(cx);
                let start = snapshot
                    .diff_hunks()
                    .next()
                    .unwrap()
                    .multi_buffer_range
                    .start;
                editor.change_selections(
                    editor::SelectionEffects::no_scroll(),
                    window,
                    cx,
                    |selections| {
                        selections.select_ranges([start..start]);
                    },
                );
                editor.focus_handle(cx).focus(window, cx);
            });
        });
        split.read_with(cx, |split, cx| {
            assert!(split.rhs_editor().read(cx).read_only(cx));
            assert!(split.lhs_editor().unwrap().read(cx).read_only(cx));
            assert_eq!(split.diff_hunk_navigation(cx), (false, false));
        });
        cx.dispatch_action(StageAndNext);
        cx.dispatch_action(UnstageAndNext);
        cx.dispatch_action(StageAll);
        cx.dispatch_action(UnstageAll);
        cx.dispatch_action(::git::Restore);
        cx.run_until_parked();
        assert_eq!(
            fs.with_git_state(&root.join(".git"), false, |state| {
                state
                    .index_contents
                    .get(&::git::repository::RepoPath::from_rel_path(rel_path(
                        "same.txt",
                    )))
                    .unwrap()
                    .clone()
            })
            .unwrap()
            .as_slice(),
            index.as_bytes()
        );
        assert_eq!(
            fs.read_file_sync(&root.join("same.txt")).unwrap(),
            working.as_bytes()
        );

        click("project-diff-whitespace", cx);
        cx.simulate_keystrokes("home enter");
        assert_eq!(hunks(cx), exact);
        cx.run_until_parked();
        assert!(cx.debug_bounds("diff-hunk-status-3").is_some());
        assert!(!split.read_with(cx, |split, cx| split.rhs_editor().read(cx).read_only(cx)));
    }

    #[gpui::test]
    async fn test_changes_empty_diff_close_keeps_the_new_tab(cx: &mut TestAppContext) {
        use gpui::Modifiers;
        use workspace::item::test::TestItem;

        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        fs.insert_tree(root, json!({".git": {}, "same.txt": "clean\n"}))
            .await;
        fs.set_head_and_index_for_repo(&root.join(".git"), &[("same.txt", "clean\n".into())]);
        let project = Project::test(fs.clone(), [root], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.update(|window, _| window.activate_window());
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let other = cx.new(TestItem::new);
        let toolbar =
            workspace.update_in(cx, |workspace, window, cx| {
                let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
                workspace.active_pane().read(cx).toolbar().clone().update(
                    cx,
                    |pane_toolbar, cx| {
                        pane_toolbar.add_item(toolbar.clone(), window, cx);
                    },
                );
                workspace.add_item_to_active_pane(Box::new(other.clone()), None, true, window, cx);
                ProjectDiff::deploy_at(workspace, None, window, cx);
                toolbar
            });
        cx.run_until_parked();
        cx.debug_bounds("project-diff-close-button")
            .expect("visible empty diff Close");
        assert!(cx.debug_bounds("diff-hunk-status-0").is_some());
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let model = diff.read_with(cx, |diff, _| diff.diff.clone());
        let context = cx
            .debug_bounds("project-diff-context")
            .expect("disabled context control");
        cx.simulate_click(context.center(), Modifiers::none());
        assert!(!model.read_with(cx, |diff, _| diff.showing_full_context()));
        toolbar.update(cx, |toolbar, cx| {
            let target = toolbar.target(cx).unwrap();
            toolbar.toggle_context(&target, cx);
        });
        assert!(!model.read_with(cx, |diff, _| diff.showing_full_context()));
        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx));
        let initial_wrap = editor.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx));
        let wrap = cx
            .debug_bounds("project-diff-soft-wrap")
            .expect("disabled wrap control");
        cx.simulate_click(wrap.center(), Modifiers::none());
        toolbar.update(cx, |toolbar, cx| {
            let target = toolbar.target(cx).unwrap();
            toolbar.toggle_soft_wrap(&target, cx);
        });
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx)),
            initial_wrap
        );
        let default_numbers = diff.read_with(cx, |diff, cx| diff.line_numbers.visible(cx));
        let whitespace = cx
            .debug_bounds("project-diff-whitespace")
            .expect("disabled whitespace control");
        cx.simulate_click(whitespace.center(), Modifiers::none());
        cx.run_until_parked();
        assert!(cx.debug_bounds("MENU_ITEM-Show Whitespaces").is_none());
        let numbers = cx
            .debug_bounds("project-diff-line-numbers")
            .expect("disabled line numbers");
        cx.simulate_click(numbers.center(), Modifiers::none());
        toolbar.update(cx, |toolbar, cx| {
            let target = toolbar.target(cx).unwrap();
            toolbar.toggle_line_numbers(&target, cx);
        });
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.line_numbers.visible(cx)),
            default_numbers
        );
        let repo = model
            .read_with(cx, |diff, cx| diff.repo(cx).unwrap())
            .downgrade();
        workspace.update_in(cx, |workspace, window, cx| {
            assert!(workspace.activate_item(&other, true, true, window, cx));
        });
        // A callback from the previous frame must leave both tabs and focus alone.
        cx.update(|window, cx| {
            DiffMultibuffer::close_if_still_empty(&model, Some(&repo), window, cx)
        });
        cx.run_until_parked();
        cx.update(|window, cx| assert!(other.focus_handle(cx).is_focused(window)));

        workspace.update_in(cx, |workspace, window, cx| {
            assert!(workspace.activate_item(&diff, true, true, window, cx));
        });
        cx.run_until_parked();
        let file = root.join("same.txt");
        fs.insert_file(&file, b"changed\n".to_vec()).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        cx.run_until_parked();
        assert!(!model.read_with(cx, |model, cx| model.multibuffer().read(cx).is_empty()));
        cx.update(|window, cx| {
            DiffMultibuffer::close_if_still_empty(&model, Some(&repo), window, cx);
        });
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert_eq!(
                workspace.active_item_as::<ProjectDiff>(cx).as_ref(),
                Some(&diff)
            );
        });

        fs.insert_file(&file, b"clean\n".to_vec()).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        cx.run_until_parked();
        let close = cx
            .debug_bounds("project-diff-close-button")
            .expect("mounted Close");
        cx.simulate_click(close.center(), Modifiers::none());
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert_eq!(workspace.items_of_type::<ProjectDiff>(cx).count(), 0);
            assert_eq!(
                workspace.active_item(cx).unwrap().item_id(),
                other.entity_id()
            );
        });
        cx.update(|window, cx| assert!(other.focus_handle(cx).is_focused(window)));
    }

    #[gpui::test]
    async fn test_changes_toolbar_navigation_keeps_the_origin_window_and_uses_real_icons(
        cx: &mut TestAppContext,
    ) {
        use gpui::{ImgResourceLoader, Modifiers, Resource};
        use std::time::Duration;
        use theme::ActiveTheme as _;

        init_test(cx);
        editor::test::use_production_assets(cx);
        cx.update(|cx| {
            let themes = cx
                .asset_source()
                .load("themes/islands/islands.json")
                .unwrap()
                .unwrap();
            theme_settings::load_user_theme(&theme::ThemeRegistry::global(cx), &themes)
                .expect("bundled Islands themes");
            cx.bind_keys([
                gpui::KeyBinding::new("f7", GoToHunk, Some("Editor && DiffEditor")),
                gpui::KeyBinding::new("shift-f7", GoToPreviousHunk, Some("Editor && DiffEditor")),
            ]);
        });
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        let gap = (0..30)
            .map(|row| format!("context {row}\n"))
            .collect::<String>();
        fs.insert_tree(
            root,
            json!({".git": {}, "changes.txt": format!("new first\n{gap}new last")}),
        )
        .await;
        fs.set_head_and_index_for_repo(
            &root.join(".git"),
            &[("changes.txt", format!("old first\n{gap}old last"))],
        );
        let project = Project::test(fs, [root], cx).await;
        let neighbor_window = cx
            .add_empty_window()
            .update(|window, _| window.window_handle());
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        cx.simulate_resize(gpui::size(px(1500.), px(800.)));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let toolbar = workspace.update_in(cx, |workspace, window, cx| {
            let toolbar = cx.new(|cx| ProjectDiffToolbar::new(workspace, cx));
            let pane_toolbar = workspace.active_pane().read(cx).toolbar().clone();
            pane_toolbar.update(cx, |pane_toolbar, cx| {
                pane_toolbar.add_item(toolbar.clone(), window, cx)
            });
            ProjectDiff::deploy_at(workspace, None, window, cx);
            toolbar
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx));

        for split in [false, true] {
            if split {
                editor.update_in(cx, |editor, window, cx| editor.split(window, cx));
                cx.run_until_parked();
                assert!(editor.read_with(cx, |editor, _| editor.is_split()));
            }
            let pane = editor.read_with(cx, |editor, _| {
                editor
                    .lhs_editor()
                    .unwrap_or_else(|| editor.rhs_editor())
                    .clone()
            });
            for (name, suffix) in [("Islands Light", ""), ("Islands Dark", "_dark")] {
                for (rem, target, glyph, pitch) in [(13., 24., 16., 26.), (19.5, 36., 24., 39.)] {
                    pane.update_in(cx, |pane, window, cx| {
                        let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                        theme::GlobalTheme::update_theme(cx, theme);
                        theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                        pane.focus_handle(cx).focus(window, cx);
                        let snapshot = pane.buffer().read(cx).snapshot(cx);
                        let first = snapshot
                            .diff_hunks()
                            .next()
                            .unwrap()
                            .multi_buffer_range
                            .start;
                        pane.change_selections(
                            editor::SelectionEffects::scroll(editor::scroll::Autoscroll::focused()),
                            window,
                            cx,
                            |selections| {
                                selections.select_ranges([first..first]);
                            },
                        );
                    });
                    cx.run_until_parked();

                    let navigation = |cx: &gpui::VisualTestContext| {
                        editor.read_with(cx, |editor, cx| editor.diff_hunk_navigation(cx))
                    };
                    assert_eq!(navigation(cx), (false, true));
                    let up = cx.debug_bounds("up-diff-action").expect("previous button");
                    let down = cx.debug_bounds("down-diff-action").expect("next button");
                    let disabled = cx
                        .debug_bounds("up-disabled-icon")
                        .expect("disabled previous glyph");
                    let enabled = cx.debug_bounds("down-icon").expect("enabled next glyph");
                    let close = |actual: Pixels, expected: Pixels| {
                        assert!((actual - expected).abs() <= px(0.5))
                    };
                    for bounds in [up, down] {
                        close(bounds.size.width, px(target));
                        close(bounds.size.height, px(target));
                    }
                    close(down.center().x - up.center().x, px(pitch));
                    close(up.center().y, down.center().y);
                    for (icon, button) in [(disabled, up), (enabled, down)] {
                        close(icon.size.width, px(glyph));
                        close(icon.size.height, px(glyph));
                        close(icon.center().y, button.center().y);
                    }
                    cx.update(|window, cx| {
                        assert_eq!(cx.theme().name.as_ref(), name);
                        let next =
                            Resource::Embedded(format!("icons/jzedi_diff/down{suffix}.svg").into());
                        window
                            .get_asset::<ImgResourceLoader>(&next, cx)
                            .expect("next icon request completed")
                            .expect("next artwork decoded");
                        let previous = format!("icons/jzedi_diff/up{suffix}.svg");
                        assert!(
                            cx.asset_source().load(&previous).unwrap().is_some(),
                            "disabled SVG artwork"
                        );
                    });

                    cx.simulate_mouse_move(up.center(), None, Modifiers::none());
                    cx.simulate_click(up.center(), Modifiers::none());
                    assert_eq!(navigation(cx), (false, true));
                    cx.simulate_mouse_move(down.center(), None, Modifiers::none());
                    cx.executor().advance_clock(Duration::from_secs(1));
                    cx.run_until_parked();
                    assert!(cx.debug_bounds("tooltip-header").is_some());
                    assert!(cx.debug_bounds("KEY_BINDING-f7").is_some());

                    if split && rem == 13. && suffix.is_empty() {
                        // A deferred command must stay in the originating window even
                        // when the application-wide active window is a different one.
                        toolbar.update_in(cx, |toolbar, window, cx| {
                            let target = toolbar.target(cx).unwrap();
                            toolbar.dispatch_action(&target, &GoToHunk, window, cx);
                            neighbor_window
                                .update(cx, |_, window, _| window.activate_window())
                                .unwrap();
                            assert_eq!(cx.active_window(), Some(neighbor_window));
                        });
                    } else {
                        cx.simulate_click(down.center(), Modifiers::none());
                    }
                    cx.run_until_parked();
                    assert_eq!(navigation(cx), (true, false));
                    assert_eq!(cx.debug_bounds("down-disabled-icon"), Some(enabled));
                    cx.update(|window, cx| {
                        assert!(pane.focus_handle(cx).is_focused(window));
                        let previous =
                            Resource::Embedded(format!("icons/jzedi_diff/up{suffix}.svg").into());
                        window
                            .get_asset::<ImgResourceLoader>(&previous, cx)
                            .expect("previous icon request completed")
                            .expect("previous artwork decoded");
                    });
                    cx.simulate_keystrokes("shift-f7");
                    assert_eq!(navigation(cx), (false, true));
                }
            }
        }
        cx.simulate_resize(gpui::size(px(620.), px(750.)));
        for theme_name in ["Islands Light", "Islands Dark"] {
            cx.update(|window, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(theme_name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(19.5));
                window.activate_window();
            });
            cx.run_until_parked();
            let context_bounds = cx
                .debug_bounds("project-diff-context")
                .expect("context at narrow width");
            cx.update(|window, _| {
                assert!(context_bounds.origin.x >= px(0.));
                assert!(context_bounds.right() <= window.viewport_size().width);
            });
            let focus = toolbar.read_with(cx, |toolbar, _| toolbar.context_focus.clone());
            cx.update(|window, cx| focus.focus(window, cx));
            cx.run_until_parked();

            for show in [true, false] {
                cx.update(|window, cx| {
                    let keystroke = gpui::Keystroke::parse("enter").unwrap();
                    window.dispatch_event(
                        gpui::PlatformInput::KeyDown(gpui::KeyDownEvent {
                            keystroke: keystroke.clone(),
                            is_held: false,
                            prefer_character_input: false,
                        }),
                        cx,
                    );
                    window.dispatch_event(
                        gpui::PlatformInput::KeyUp(gpui::KeyUpEvent { keystroke }),
                        cx,
                    );
                });
                cx.run_until_parked();
                assert_eq!(
                    diff.read_with(cx, |diff, cx| diff.diff.read(cx).showing_full_context()),
                    show,
                );
                cx.update(|window, _| assert!(focus.is_focused(window)));
            }
        }
    }

    #[gpui::test]
    async fn test_diff_hunk_shortcuts_cross_files_and_stop_in_unified_diff(
        cx: &mut TestAppContext,
    ) {
        assert_diff_hunk_shortcuts_cross_files_and_stop(cx, DiffViewStyle::Unified).await;
    }

    #[gpui::test]
    async fn test_diff_hunk_shortcuts_cross_files_and_stop_in_split_diff(cx: &mut TestAppContext) {
        assert_diff_hunk_shortcuts_cross_files_and_stop(cx, DiffViewStyle::Split).await;
    }

    async fn assert_diff_hunk_shortcuts_cross_files_and_stop(
        cx: &mut TestAppContext,
        style: DiffViewStyle,
    ) {
        init_test(cx);
        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(style)
                });
            });
            cx.bind_keys([
                gpui::KeyBinding::new("f7", zed_actions::editor::MoveDown, None),
                gpui::KeyBinding::new("f7", GoToHunk, Some("Editor && DiffEditor")),
                gpui::KeyBinding::new("shift-f7", GoToPreviousHunk, Some("Editor && DiffEditor")),
            ]);
        });

        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        let gap = (0..30)
            .map(|row| format!("context {row}\n"))
            .collect::<String>();
        let committed_a = format!("{}{gap}last original\n", "first original\n".repeat(24));
        let working_a = format!("{}{gap}last edited\n", "first edited\n".repeat(24));
        fs.insert_tree(
            root,
            json!({ ".git": {}, "a.txt": working_a, "b.txt": "original\nlast edited\n" }),
        )
        .await;
        fs.set_head_and_index_for_repo(
            &root.join(".git"),
            &[
                ("a.txt", committed_a),
                ("b.txt", "original\nlast original\n".into()),
            ],
        );
        let project = Project::test(fs, [root], cx).await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        cx.simulate_resize(gpui::size(px(1000.), px(400.)));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at(workspace, None, window, cx)
        });
        cx.run_until_parked();
        let diff = workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        if style == DiffViewStyle::Split {
            split.update_in(cx, |editor, window, cx| editor.split(window, cx));
            cx.run_until_parked();
        }
        let (rhs, navigation_editor) = split.read_with(cx, |editor, _| {
            assert_eq!(editor.is_split(), style == DiffViewStyle::Split);
            let rhs = editor.rhs_editor().clone();
            let navigation_editor = editor.lhs_editor().cloned().unwrap_or_else(|| rhs.clone());
            (rhs, navigation_editor)
        });

        let hunk_start = |editor: &Editor, index: usize, cx: &App| {
            editor
                .buffer()
                .read(cx)
                .snapshot(cx)
                .diff_hunks()
                .nth(index)
                .unwrap()
                .multi_buffer_range
                .start
        };
        // Refresh the index while keeping the first hunk visible in the HEAD diff.
        rhs.update_in(cx, |editor, window, cx| {
            let anchor = hunk_start(editor, 0, cx);
            editor.stage_or_unstage_diff_hunks(true, vec![anchor..anchor], window, cx);
        });
        cx.run_until_parked();
        rhs.read_with(cx, |editor, cx| {
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            let statuses = snapshot
                .diff_hunks()
                .map(|hunk| hunk.status.secondary)
                .collect::<Vec<_>>();
            assert_eq!(
                statuses,
                [
                    DiffHunkSecondaryStatus::NoSecondaryHunk,
                    DiffHunkSecondaryStatus::HasSecondaryHunk,
                    DiffHunkSecondaryStatus::HasSecondaryHunk,
                ]
            );
        });

        let select_hunk =
            |editor: &mut Editor, index, window: &mut Window, cx: &mut Context<Editor>| {
                let anchor = hunk_start(editor, index, cx);
                editor.change_selections(
                    editor::SelectionEffects::no_scroll(),
                    window,
                    cx,
                    |selections| {
                        selections.select_ranges([anchor..anchor]);
                    },
                );
            };
        navigation_editor.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            editor.set_scroll_position(gpui::point(0., 0.), window, cx);
            select_hunk(editor, 2, window, cx);
            assert_eq!(
                editor.newest_selection_on_screen(window, cx),
                std::cmp::Ordering::Greater
            );
            select_hunk(editor, 0, window, cx);
        });
        cx.run_until_parked();

        let head = |editor: &Editor, _: &App| editor.selections.newest_anchor().head();
        let arrow_states = |editor: &SplittableEditor, cx: &App| editor.diff_hunk_navigation(cx);
        assert_eq!(split.read_with(cx, arrow_states), (false, true));

        let first = navigation_editor.read_with(cx, head);
        cx.simulate_keystrokes("shift-f7");
        assert_eq!(navigation_editor.read_with(cx, head), first);

        cx.simulate_keystrokes("f7");
        let second = navigation_editor.read_with(cx, head);
        assert_eq!(split.read_with(cx, arrow_states), (true, true));
        assert_ne!(second, first);
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("a.txt"))
        );

        cx.simulate_keystrokes("f7");
        let last = navigation_editor.read_with(cx, head);
        assert_eq!(split.read_with(cx, arrow_states), (true, false));
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("b.txt"))
        );
        cx.simulate_keystrokes("f7");
        assert_eq!(navigation_editor.read_with(cx, head), last);

        cx.simulate_keystrokes("shift-f7");
        assert_eq!(navigation_editor.read_with(cx, head), second);
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("a.txt"))
        );
        assert_eq!(
            split.read_with(cx, |editor, cx| editor.active_project_path(cx)),
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx))
        );
        navigation_editor.update_in(cx, |editor, window, cx| {
            assert!(editor.focus_handle(cx).is_focused(window));
        });

        // The same change disappears after staging from the index-based view.
        // Keep navigation on the surviving change instead of a removed excerpt.
        workspace.update_in(cx, |workspace, window, cx| {
            UnstagedDiff::deploy_at(workspace, None, window, cx);
        });
        cx.run_until_parked();
        let unstaged = workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_item(cx)
                .unwrap()
                .act_as::<DiffMultibuffer>(cx)
                .unwrap()
        });
        let unstaged_split = unstaged.read_with(cx, |diff, _| diff.editor().clone());
        if style == DiffViewStyle::Split {
            unstaged_split.update_in(cx, |split, window, cx| split.split(window, cx));
            cx.run_until_parked();
        }
        let editor = unstaged_split.read_with(cx, |split, _| {
            split
                .lhs_editor()
                .unwrap_or_else(|| split.rhs_editor())
                .clone()
        });
        editor.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let snapshot = editor.buffer().read(cx).snapshot(cx);
            assert_eq!(snapshot.diff_hunks().count(), 2);
            select_hunk(editor, 0, window, cx);
        });
        cx.run_until_parked();
        assert_eq!(
            unstaged.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("a.txt")),
        );
        cx.update(|window, cx| window.dispatch_action(StageAndNext.boxed_clone(), cx));
        cx.run_until_parked();
        assert_eq!(
            unstaged.read_with(cx, |diff, cx| diff.active_project_path(cx).unwrap().path),
            Arc::from(rel_path("b.txt")),
        );
        assert_eq!(unstaged_split.read_with(cx, arrow_states), (false, false));
        let surviving = editor.read_with(cx, head);
        cx.simulate_keystrokes("shift-f7 f7");
        assert_eq!(editor.read_with(cx, head), surviving);
        cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));
    }

    #[gpui::test]
    async fn test_reveal_project_entry_follows_left_diff_cursor_in_linked_checkout(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(DiffViewStyle::Split);
                });
            });
        });
        let fs = FakeFs::new(cx.executor());
        let main = Path::new(path!("/first/repo"));
        let linked = Path::new(path!("/second/repo"));
        let files = ["a.txt", "same.txt"];
        fs.insert_tree(
            main,
            json!({ ".git": {}, "a.txt": "main a", "same.txt": "main same" }),
        )
        .await;
        let sha = "0123456789012345678901234567890123456789";
        fs.add_linked_worktree_for_repo(
            &main.join(".git"),
            false,
            ::git::repository::Worktree {
                path: linked.to_path_buf(),
                ref_name: Some("refs/heads/topic".into()),
                sha: sha.into(),
                is_main: false,
                is_bare: false,
            },
        )
        .await;
        for file in files {
            fs.insert_file(&linked.join(file), format!("linked {file}").into_bytes())
                .await;
        }
        let base = files.map(|name| (name, format!("base {name}")));
        fs.set_head_for_repo(&linked.join(".git"), &base, sha);
        fs.set_index_for_repo(&linked.join(".git"), &base);

        let project = Project::test(fs, [main, linked], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.simulate_resize(gpui::size(px(960.), px(480.)));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let (paths, linked_ids, main_ids) = project.read_with(cx, |project, cx| {
            let paths_for = |root: &Path| {
                files.map(|name| {
                    project
                        .project_path_for_absolute_path(&root.join(name), cx)
                        .unwrap()
                })
            };
            let ids_for = |paths: &[ProjectPath; 2]| {
                std::array::from_fn::<_, 2, _>(|i| {
                    project.entry_for_path(&paths[i], cx).unwrap().id
                })
            };
            let paths = paths_for(linked);
            let linked_ids = ids_for(&paths);
            (paths, linked_ids, ids_for(&paths_for(main)))
        });
        workspace.update_in(cx, |workspace, window, cx| {
            ProjectDiff::deploy_at_project_path(workspace, paths[0].clone(), window, cx);
        });
        cx.run_until_parked();
        let (diff, first_entry) = workspace.read_with(cx, |workspace, cx| {
            let item = workspace.active_item(cx).unwrap();
            (
                item.downcast::<ProjectDiff>().unwrap(),
                item.project_entry_ids(cx).first().copied(),
            )
        });
        let index = if first_entry == Some(linked_ids[0]) {
            1
        } else {
            0
        };
        assert_ne!(first_entry, Some(linked_ids[index]));
        assert_ne!(main_ids[index], linked_ids[index]);

        let split = diff.read_with(cx, |diff, cx| diff.editor(cx));
        split.update_in(cx, |editor, window, cx| editor.split(window, cx));
        cx.run_until_parked();
        let left = split.read_with(cx, |editor, _| editor.lhs_editor().unwrap().clone());
        left.update_in(cx, |editor, window, cx| {
            editor.focus_handle(cx).focus(window, cx);
            let anchor = editor
                .buffer()
                .read(cx)
                .snapshot(cx)
                .diff_hunks()
                .nth(index)
                .unwrap()
                .multi_buffer_range
                .start;
            editor.change_selections(
                editor::SelectionEffects::no_scroll(),
                window,
                cx,
                |selections| {
                    selections.select_ranges([anchor..anchor]);
                },
            );
        });
        cx.run_until_parked();
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.active_project_path(cx)),
            Some(paths[index].clone())
        );

        let revealed = std::rc::Rc::new(std::cell::Cell::new(None));
        let _subscription = cx.update(|_, cx| {
            let revealed = revealed.clone();
            cx.subscribe(&project, move |_, event, _| {
                if let project::Event::RevealInProjectPanel(id) = event {
                    revealed.set(Some(*id));
                }
            })
        });
        cx.dispatch_action(workspace::RevealInProjectPanel::default());
        cx.run_until_parked();
        assert_eq!(revealed.get(), Some(linked_ids[index]));

        cx.dispatch_action(workspace::RevealInProjectPanel {
            entry_id: Some(main_ids[index].to_proto()),
        });
        cx.run_until_parked();
        assert_eq!(revealed.get(), Some(main_ids[index]));
    }

    #[gpui::test]
    async fn test_go_to_prev_hunk_multibuffer(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/a"),
            json!({
                ".git": {},
                "a.txt": "created\n",
                "b.txt": "really changed\n",
                "c.txt": "unchanged\n"
            }),
        )
        .await;

        fs.set_head_and_index_for_repo(
            Path::new(path!("/a/.git")),
            &[
                ("b.txt", "before\n".to_string()),
                ("c.txt", "unchanged\n".to_string()),
                ("d.txt", "deleted\n".to_string()),
            ],
        );

        let project = Project::test(fs, [Path::new(path!("/a"))], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());

        cx.run_until_parked();

        cx.focus(&workspace);
        cx.update(|window, cx| {
            window.dispatch_action(project_diff::Diff.boxed_clone(), cx);
        });

        cx.run_until_parked();

        let item = workspace.update(cx, |workspace, cx| {
            workspace.active_item_as::<ProjectDiff>(cx).unwrap()
        });
        cx.focus(&item);
        let editor = item.read_with(cx, |item, cx| item.editor(cx).read(cx).rhs_editor().clone());

        let mut cx = EditorTestContext::for_editor_in(editor, cx).await;

        cx.set_selections_state(indoc!(
            "
            before
            really changed

            deleted

            ˇcreated
        "
        ));

        cx.dispatch_action(editor::actions::GoToPreviousHunk);

        cx.assert_excerpts_with_selections(indoc!(
            "
            [EXCERPT]
            before
            really changed
            [EXCERPT]
            ˇ[FOLDED]
            [EXCERPT]
            created
        "
        ));

        cx.dispatch_action(editor::actions::GoToPreviousHunk);

        cx.assert_excerpts_with_selections(indoc!(
            "
            [EXCERPT]
            ˇbefore
            really changed
            [EXCERPT]
            [FOLDED]
            [EXCERPT]
            created
        "
        ));
    }

    #[gpui::test]
    async fn test_save_after_restore(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "foo.txt": "FOO\n",
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;

        fs.set_head_for_repo(
            path!("/project/.git").as_ref(),
            &[("foo.txt", "foo\n".into())],
            "deadbeef",
        );
        fs.set_index_for_repo(
            path!("/project/.git").as_ref(),
            &[("foo.txt", "foo\n".into())],
        );

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());
        assert_state_with_diff(
            &editor,
            cx,
            &"
                - ˇfoo
                + FOO
            "
            .unindent(),
        );

        editor
            .update_in(cx, |editor, window, cx| {
                editor.git_restore(&Default::default(), window, cx);
                editor.save(SaveOptions::default(), project.clone(), window, cx)
            })
            .await
            .unwrap();
        cx.run_until_parked();

        assert_state_with_diff(&editor, cx, &"ˇ".unindent());

        let text = String::from_utf8(fs.read_file_sync("/project/foo.txt").unwrap()).unwrap();
        assert_eq!(text, "foo\n");
    }

    #[gpui::test]
    async fn test_diff_reveals_requested_file_after_refresh_without_its_hunks(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        let root = Path::new(path!("/project"));
        fs.insert_tree(root, json!({".git": {}, "bar": "BAR\n", "foo": "FOO\n"}))
            .await;
        let marker = root.join(".git");
        fs.set_head_and_index_for_repo(
            &marker,
            &[("bar", "bar\n".into()), ("foo", "FOO\n".into())],
        );
        let project = Project::test(fs.clone(), [root], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx)),
            ["bar"]
        );
        let foo = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&root.join("foo"), cx)
                .unwrap()
        });
        let model = diff.read_with(cx, |diff, _| diff.diff.clone());
        let refresh = model.update_in(cx, |model, window, cx| {
            let repo = model.repo(cx).unwrap();
            let repo = repo.read(cx);
            let path = repo.project_path_to_repo_path(&foo, cx).unwrap();
            let bar = ::git::repository::RepoPath::from_rel_path(rel_path("bar"));
            let status = repo.status_for_path(&bar).unwrap().status;
            let path_key = crate::diff_multibuffer::project_diff_path_key(repo, &path, status, cx);
            model.move_to_path(path_key, window, cx);
            let model = cx.weak_entity();
            window.spawn(cx, async move |cx| {
                DiffMultibuffer::refresh(model, cx).await
            })
        });
        refresh.await.unwrap();
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx)),
            ["bar"]
        );

        fs.set_head_and_index_for_repo(
            &marker,
            &[("bar", "bar\n".into()), ("foo", "foo\n".into())],
        );
        cx.run_until_parked();
        assert_eq!(
            diff.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx)),
            ["bar", "foo"]
        );
        assert_eq!(
            model.read_with(cx, |model, cx| model.active_project_path(cx)),
            Some(foo)
        );
    }

    #[gpui::test]
    async fn test_scroll_to_beginning_with_deletion(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "bar": "BAR\n",
                "foo": "FOO\n",
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        fs.set_head_and_index_for_repo(
            path!("/project/.git").as_ref(),
            &[("bar", "bar\n".into()), ("foo", "foo\n".into())],
        );
        cx.run_until_parked();

        let editor = cx.update_window_entity(&diff, |diff, window, cx| {
            diff.diff.update(cx, |diff, cx| {
                diff.move_to_path(
                    PathKey::with_sort_prefix(2, rel_path("foo").into_arc()),
                    window,
                    cx,
                )
            });
            diff.editor(cx).read(cx).rhs_editor().clone()
        });
        assert_state_with_diff(
            &editor,
            cx,
            &"
                - bar
                + BAR

                - ˇfoo
                + FOO
            "
            .unindent(),
        );

        let editor = cx.update_window_entity(&diff, |diff, window, cx| {
            diff.diff.update(cx, |diff, cx| {
                diff.move_to_path(
                    PathKey::with_sort_prefix(2, rel_path("bar").into_arc()),
                    window,
                    cx,
                )
            });
            diff.editor(cx).read(cx).rhs_editor().clone()
        });
        assert_state_with_diff(
            &editor,
            cx,
            &"
                - ˇbar
                + BAR

                - foo
                + FOO
            "
            .unindent(),
        );
    }

    #[gpui::test]
    async fn test_hunks_after_restore_then_modify(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "foo": "modified\n",
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        fs.set_head_for_repo(
            path!("/project/.git").as_ref(),
            &[("foo", "original\n".into())],
            "deadbeef",
        );

        let buffer = project
            .update(cx, |project, cx| {
                project.open_local_buffer(path!("/project/foo"), cx)
            })
            .await
            .unwrap();
        let buffer_editor = cx.new_window_entity(|window, cx| {
            Editor::for_buffer(buffer, Some(project.clone()), window, cx)
        });
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        let diff_editor =
            diff.read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());

        assert_state_with_diff(
            &diff_editor,
            cx,
            &"
                - ˇoriginal
                + modified
            "
            .unindent(),
        );

        let prev_buffer_hunks =
            cx.update_window_entity(&buffer_editor, |buffer_editor, window, cx| {
                let snapshot = buffer_editor.snapshot(window, cx);
                let snapshot = &snapshot.buffer_snapshot();
                let prev_buffer_hunks = buffer_editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], snapshot)
                    .collect::<Vec<_>>();
                buffer_editor.git_restore(&Default::default(), window, cx);
                prev_buffer_hunks
            });
        assert_eq!(prev_buffer_hunks.len(), 1);
        cx.run_until_parked();

        let new_buffer_hunks =
            cx.update_window_entity(&buffer_editor, |buffer_editor, window, cx| {
                let snapshot = buffer_editor.snapshot(window, cx);
                let snapshot = &snapshot.buffer_snapshot();
                buffer_editor
                    .diff_hunks_in_ranges(&[editor::Anchor::Min..editor::Anchor::Max], snapshot)
                    .collect::<Vec<_>>()
            });
        assert_eq!(new_buffer_hunks.as_slice(), &[]);

        cx.update_window_entity(&buffer_editor, |buffer_editor, window, cx| {
            buffer_editor.set_text("different\n", window, cx);
            buffer_editor.save(
                SaveOptions {
                    format: false,
                    force_format: false,
                    autosave: false,
                },
                project.clone(),
                window,
                cx,
            )
        })
        .await
        .unwrap();

        cx.run_until_parked();

        cx.update_window_entity(&buffer_editor, |buffer_editor, window, cx| {
            buffer_editor.expand_all_diff_hunks(&Default::default(), window, cx);
        });

        assert_state_with_diff(
            &buffer_editor,
            cx,
            &"
                - original
                + different
                  ˇ"
            .unindent(),
        );

        assert_state_with_diff(
            &diff_editor,
            cx,
            &"
                - ˇoriginal
                + different
            "
            .unindent(),
        );
    }

    #[gpui::test]
    async fn test_new_hunk_in_modified_file(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "foo.txt": "
                    one
                    two
                    three
                    four
                    five
                    six
                    seven
                    eight
                    nine
                    ten
                    ELEVEN
                    twelve
                ".unindent()
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        fs.set_head_and_index_for_repo(
            Path::new(path!("/project/.git")),
            &[(
                "foo.txt",
                "
                    one
                    two
                    three
                    four
                    five
                    six
                    seven
                    eight
                    nine
                    ten
                    eleven
                    twelve
                "
                .unindent(),
            )],
        );
        cx.run_until_parked();

        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());

        assert_state_with_diff(
            &editor,
            cx,
            &"
                  ˇnine
                  ten
                - eleven
                + ELEVEN
                  twelve
            "
            .unindent(),
        );

        // The project diff updates its excerpts when a new hunk appears in a buffer that already has a diff.
        let buffer = project
            .update(cx, |project, cx| {
                project.open_local_buffer(path!("/project/foo.txt"), cx)
            })
            .await
            .unwrap();
        buffer.update(cx, |buffer, cx| {
            buffer.edit_via_marked_text(
                &"
                    one
                    «TWO»
                    three
                    four
                    five
                    six
                    seven
                    eight
                    nine
                    ten
                    ELEVEN
                    twelve
                "
                .unindent(),
                None,
                cx,
            );
        });
        project
            .update(cx, |project, cx| project.save_buffer(buffer.clone(), cx))
            .await
            .unwrap();
        cx.run_until_parked();

        assert_state_with_diff(
            &editor,
            cx,
            &"
                  one
                - two
                + TWO
                  three
                  four
                  five
                  ˇnine
                  ten
                - eleven
                + ELEVEN
                  twelve
            "
            .unindent(),
        );
    }

    #[gpui::test]
    async fn test_sort_by_name_tie_breaks_on_path(cx: &mut TestAppContext) {
        init_test(cx);

        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    let git_panel = settings.git_panel.get_or_insert_default();
                    git_panel.sort_by = Some(GitPanelSortBy::Name);
                    git_panel.group_by = Some(GitPanelGroupBy::None);
                });
            });
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "lib": { "foo.rs": "LIB FOO\n" },
                "src": { "foo.rs": "SRC FOO\n" },
                "m.rs": "M\n",
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        fs.set_head_and_index_for_repo(
            path!("/project/.git").as_ref(),
            &[
                ("lib/foo.rs", "lib foo\n".into()),
                ("src/foo.rs", "src foo\n".into()),
                ("m.rs", "m\n".into()),
            ],
        );
        cx.run_until_parked();

        // Sorted by file name, the two `foo.rs` files come before `m.rs`, and the
        // tie between them is broken by the full path (`lib/` before `src/`).
        // A plain path sort would instead order them `lib/foo.rs`, `m.rs`,
        // `src/foo.rs`.
        let paths = diff.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx));
        assert_eq!(paths, vec!["lib/foo.rs", "src/foo.rs", "m.rs"]);
    }

    #[gpui::test]
    async fn test_tree_view_orders_directories_before_files(cx: &mut TestAppContext) {
        init_test(cx);

        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    let git_panel = settings.git_panel.get_or_insert_default();
                    git_panel.tree_view = Some(true);
                    git_panel.group_by = Some(GitPanelGroupBy::None);
                });
            });
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".git": {},
                "src": {
                    "a.rs": "A\n",
                    "m.rs": "M\n",
                    "sub": { "b.rs": "B\n" },
                },
            }),
        )
        .await;
        let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();

        fs.set_head_and_index_for_repo(
            path!("/project/.git").as_ref(),
            &[
                ("src/a.rs", "a\n".into()),
                ("src/m.rs", "m\n".into()),
                ("src/sub/b.rs", "b\n".into()),
            ],
        );
        cx.run_until_parked();

        // In tree view the `src/sub/` directory sorts before the files directly
        // in `src/`. A plain path sort would interleave them as `src/a.rs`,
        // `src/m.rs`, `src/sub/b.rs`.
        let paths = diff.read_with(cx, |diff, cx| diff.excerpt_file_paths(cx));
        assert_eq!(paths, vec!["src/sub/b.rs", "src/a.rs", "src/m.rs"]);
    }

    #[gpui::test]
    async fn test_excerpts_splitting_after_restoring_the_middle_excerpt(cx: &mut TestAppContext) {
        init_test(cx);

        let git_contents = indoc! {r#"
            #[rustfmt::skip]
            fn main() {
                let x = 0.0; // this line will be removed
                // 1
                // 2
                // 3
                let y = 0.0; // this line will be removed
                // 1
                // 2
                // 3
                let arr = [
                    0.0, // this line will be removed
                    0.0, // this line will be removed
                    0.0, // this line will be removed
                    0.0, // this line will be removed
                ];
            }
        "#};
        let buffer_contents = indoc! {"
            #[rustfmt::skip]
            fn main() {
                // 1
                // 2
                // 3
                // 1
                // 2
                // 3
                let arr = [
                ];
            }
        "};

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/a"),
            json!({
                ".git": {},
                "main.rs": buffer_contents,
            }),
        )
        .await;

        fs.set_head_and_index_for_repo(
            Path::new(path!("/a/.git")),
            &[("main.rs", git_contents.to_owned())],
        );

        let project = Project::test(fs, [Path::new(path!("/a"))], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());

        cx.run_until_parked();

        let diff = cx.new_window_entity(|window, cx| {
            ProjectDiff::new(project.clone(), workspace, window, cx)
        });
        cx.run_until_parked();
        let editor = diff.read_with(cx, |diff, cx| diff.editor(cx).read(cx).rhs_editor().clone());

        let mut cx = EditorTestContext::for_editor_in(editor, cx).await;

        cx.assert_excerpts_with_selections(&format!("[EXCERPT]\nˇ{git_contents}"));

        cx.dispatch_action(editor::actions::GoToHunk);
        cx.dispatch_action(editor::actions::GoToHunk);
        cx.dispatch_action(git::Restore);
        cx.dispatch_action(editor::actions::MoveToBeginning);

        cx.assert_excerpts_with_selections(&format!("[EXCERPT]\nˇ{git_contents}"));
    }
}
