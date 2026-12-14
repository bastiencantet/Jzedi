use crate::{
    conflict_view,
    git_panel::{GitPanel, GitStatusEntry},
    git_panel_settings::GitPanelSettings,
};
use anyhow::Result;
use buffer_diff::BufferDiff;
use collections::{HashMap, HashSet};
use editor::{
    Editor, EditorEvent, EditorSettings, SelectionEffects, SplittableEditor,
    multibuffer_context_lines, scroll::Autoscroll,
};
use futures_lite::future::yield_now;
use git::{repository::RepoPath, status::FileStatus};
use gpui::{
    App, AppContext as _, AsyncWindowContext, Entity, EventEmitter, FocusHandle, Focusable, Render,
    SharedString, Subscription, Task, WeakEntity,
};
use language::{Anchor, Buffer, BufferId, BufferSnapshot, Capability, OffsetRangeExt, Point};
use multi_buffer::{MultiBuffer, MultiBufferDiffHunk, PathKey, ToPoint};
use project::{
    ConflictSet, Project, ProjectPath,
    git_store::{
        Repository,
        diff_buffer_list::{self, BranchDiffEvent, DiffBase},
    },
};
use settings::{GitPanelGroupBy, GitPanelSortBy, Settings, SettingsStore};
use std::{collections::BTreeMap, ops::Range, sync::Arc};
use theme::ActiveTheme;
use ui::{CommonAnimationExt as _, KeyBinding, prelude::*};
use util::{ResultExt as _, rel_path::RelPath};
use workspace::{
    CloseActiveItem, ItemNavHistory, Workspace,
    item::{Item, SaveOptions},
};
use ztracing::instrument;

#[derive(Clone, Copy, PartialEq, Eq, Default)]
pub(crate) enum ComparisonWhitespace {
    #[default]
    Exact,
    Trim,
}

struct BufferSubscriptions {
    diff: Entity<BufferDiff>,
    display_diff: Entity<BufferDiff>,
    file_status: FileStatus,
    path_key: PathKey,
    display_buffer: Entity<Buffer>,
    main_buffer: Entity<Buffer>,
    _diff_subscription: Subscription,
    conflict_set: Option<Entity<ConflictSet>>,
    _conflict_set_subscription: Option<Subscription>,
}

#[derive(PartialEq, Eq)]
pub(crate) struct RestoreSelection {
    repository: Entity<Repository>,
    editor: Entity<Editor>,
    hunks: Vec<MultiBufferDiffHunk>,
    revisions: Vec<RestoreBufferRevision>,
}

struct RestoreBufferRevision {
    buffer: BufferSnapshot,
    file: (
        std::path::PathBuf,
        std::mem::Discriminant<language::DiskState>,
    ),
}

impl PartialEq for RestoreBufferRevision {
    fn eq(&self, other: &Self) -> bool {
        self.buffer.remote_id() == other.buffer.remote_id()
            && self.buffer.version() == other.buffer.version()
            && self.file == other.file
    }
}

impl Eq for RestoreBufferRevision {}

pub struct DiffMultibuffer {
    multibuffer: Entity<MultiBuffer>,
    branch_diff: Entity<diff_buffer_list::DiffBufferList>,
    editor: Entity<SplittableEditor>,
    buffer_subscriptions: HashMap<RepoPath, BufferSubscriptions>,
    workspace: WeakEntity<Workspace>,
    focus_handle: FocusHandle,
    pending_scroll: Option<PathKey>,
    review_comment_count: usize,
    empty_label: SharedString,
    showing_full_context: bool,
    comparison_whitespace: ComparisonWhitespace,
    _task: Task<Result<()>>,
    _subscription: Subscription,
}

impl DiffMultibuffer {
    pub(crate) fn new(
        branch_diff: Entity<diff_buffer_list::DiffBufferList>,
        multibuffer_capability: Capability,
        empty_label: impl Into<SharedString>,
        configure_editor: impl FnOnce(&mut SplittableEditor, &mut Context<SplittableEditor>) + 'static,
        project: Entity<Project>,
        workspace: Entity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let focus_handle = cx.focus_handle();
        let multibuffer = cx.new(|cx| {
            let mut multibuffer = MultiBuffer::new(multibuffer_capability);
            multibuffer.set_all_diff_hunks_expanded(cx);
            multibuffer
        });
        let editor = cx.new(|cx| {
            let mut diff_display_editor = SplittableEditor::new(
                EditorSettings::get_global(cx).diff_view_style,
                multibuffer.clone(),
                project.clone(),
                workspace.clone(),
                window,
                cx,
            );
            configure_editor(&mut diff_display_editor, cx);
            diff_display_editor.rhs_editor().update(cx, |editor, cx| {
                editor.set_show_diff_review_button(true, cx);
            });
            diff_display_editor
        });
        let editor_subscription = cx.subscribe_in(&editor, window, Self::handle_editor_event);

        let primary_editor = editor.read(cx).rhs_editor().clone();
        let review_comment_subscription =
            cx.subscribe(&primary_editor, |this, _editor, event: &EditorEvent, cx| {
                if let EditorEvent::ReviewCommentsChanged { total_count } = event {
                    this.review_comment_count = *total_count;
                    cx.notify();
                }
            });

        let branch_diff_subscription = cx.subscribe_in(
            &branch_diff,
            window,
            move |this, _git_store, event, window, cx| match event {
                BranchDiffEvent::FileListChanged => {
                    this._task = window.spawn(cx, {
                        let this = cx.weak_entity();
                        async |cx| Self::refresh(this, cx).await
                    })
                }
                BranchDiffEvent::DiffBaseChanged => {
                    this.pending_scroll.take();
                    this._task = window.spawn(cx, {
                        let this = cx.weak_entity();
                        async |cx| Self::refresh(this, cx).await
                    })
                }
            },
        );

        let mut was_sort_by = GitPanelSettings::get_global(cx).sort_by;
        let mut was_group_by = GitPanelSettings::get_global(cx).group_by;
        let mut was_tree_view = GitPanelSettings::get_global(cx).tree_view;
        let mut was_collapse_untracked_diff =
            GitPanelSettings::get_global(cx).collapse_untracked_diff;
        cx.observe_global_in::<SettingsStore>(window, move |this, window, cx| {
            let settings = GitPanelSettings::get_global(cx);
            let sort_by = settings.sort_by;
            let group_by = settings.group_by;
            let tree_view = settings.tree_view;
            let is_collapse_untracked_diff = settings.collapse_untracked_diff;
            if sort_by != was_sort_by
                || group_by != was_group_by
                || tree_view != was_tree_view
                || is_collapse_untracked_diff != was_collapse_untracked_diff
            {
                this._task = {
                    window.spawn(cx, {
                        let this = cx.weak_entity();
                        async |cx| Self::refresh(this, cx).await
                    })
                }
            }
            was_sort_by = sort_by;
            was_group_by = group_by;
            was_tree_view = tree_view;
            was_collapse_untracked_diff = is_collapse_untracked_diff;
        })
        .detach();

        let task = window.spawn(cx, {
            let this = cx.weak_entity();
            async |cx| Self::refresh(this, cx).await
        });

        Self {
            workspace: workspace.downgrade(),
            branch_diff,
            focus_handle,
            editor,
            multibuffer,
            buffer_subscriptions: Default::default(),
            pending_scroll: None,
            review_comment_count: 0,
            empty_label: empty_label.into(),
            showing_full_context: false,
            comparison_whitespace: ComparisonWhitespace::Exact,
            _task: task,
            _subscription: Subscription::join(
                branch_diff_subscription,
                Subscription::join(editor_subscription, review_comment_subscription),
            ),
        }
    }

    pub(crate) fn diff_base<'a>(&'a self, cx: &'a App) -> &'a DiffBase {
        self.branch_diff.read(cx).diff_base()
    }

    pub(crate) fn branch_diff(&self) -> &Entity<diff_buffer_list::DiffBufferList> {
        &self.branch_diff
    }

    pub(crate) fn repo(&self, cx: &App) -> Option<Entity<Repository>> {
        self.branch_diff.read(cx).repo().cloned()
    }

    pub(crate) fn set_repo(&mut self, repo: Option<Entity<Repository>>, cx: &mut Context<Self>) {
        if self.repo(cx) == repo {
            return;
        }
        // Path keys are relative to the repository. Discard old excerpts
        // before a caller selects the same relative path in the new repo.
        self._task = Task::ready(Ok(()));
        self.pending_scroll = None;
        self.buffer_subscriptions.clear();
        let paths = self
            .multibuffer
            .read(cx)
            .snapshot(cx)
            .buffers_with_paths()
            .map(|(buffer, path)| (path.clone(), buffer.remote_id()))
            .collect::<Vec<_>>();
        self.editor.update(cx, |editor, cx| {
            let removed = paths.iter().map(|(_, buffer)| *buffer).collect::<Vec<_>>();
            editor.rhs_editor().update(cx, |editor, cx| {
                conflict_view::buffers_removed(editor, &removed, cx);
            });
            for (path, _) in paths {
                editor.remove_excerpts_for_path(path, cx);
            }
        });
        self.branch_diff.update(cx, |branch_diff, cx| {
            branch_diff.set_repo(repo, cx);
        });
    }

    pub(crate) fn is_dirty(&self, cx: &App) -> bool {
        self.multibuffer.read(cx).is_dirty(cx)
    }

    pub(crate) fn has_conflict(&self, cx: &App) -> bool {
        self.multibuffer.read(cx).has_conflict(cx)
    }

    pub(crate) fn multibuffer(&self) -> &Entity<MultiBuffer> {
        &self.multibuffer
    }

    pub(crate) fn move_to_entry(
        &mut self,
        entry: GitStatusEntry,
        repository: &Entity<Repository>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        // The list and the open diff can show different worktrees with the same relative path.
        if self.branch_diff.read(cx).repo() != Some(repository) {
            return;
        }
        let repo = repository.read(cx);
        let path_key = project_diff_path_key(repo, &entry.repo_path, entry.status, cx);

        self.move_to_path(path_key, window, cx)
    }

    pub(crate) fn move_to_project_path(
        &mut self,
        project_path: &ProjectPath,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(git_repo) = self.branch_diff.read(cx).repo() else {
            return;
        };
        let Some(repo_path) = git_repo
            .read(cx)
            .project_path_to_repo_path(project_path, cx)
        else {
            return;
        };
        let status = git_repo
            .read(cx)
            .status_for_path(&repo_path)
            .map(|entry| entry.status)
            .unwrap_or(FileStatus::Untracked);
        let path_key = project_diff_path_key(&git_repo.read(cx), &repo_path, status, cx);
        self.move_to_path(path_key, window, cx)
    }

    pub(crate) fn move_to_beginning(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.change_selections(Default::default(), window, cx, |s| {
                    s.select_ranges(vec![multi_buffer::Anchor::Min..multi_buffer::Anchor::Min]);
                });
            });
        });
    }

    pub(crate) fn move_to_path(
        &mut self,
        path_key: PathKey,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if let Some(position) = self.multibuffer.read(cx).location_for_path(&path_key, cx) {
            self.pending_scroll = None;
            self.editor.update(cx, |editor, cx| {
                let left_position = editor.lhs_editor().and_then(|left| {
                    let position = left
                        .read(cx)
                        .buffer()
                        .read(cx)
                        .location_for_path(&path_key, cx)?;
                    Some((left, position))
                });
                for (editor, position) in
                    std::iter::once((editor.rhs_editor(), position)).chain(left_position)
                {
                    editor.update(cx, |editor, cx| {
                        editor.change_selections(
                            SelectionEffects::scroll(Autoscroll::focused()),
                            window,
                            cx,
                            |s| {
                                s.select_ranges([position..position]);
                            },
                        )
                    });
                }
            });
        } else {
            self.pending_scroll = Some(path_key);
        }
    }

    pub(crate) fn autoscroll(&self, cx: &mut Context<Self>) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.request_autoscroll(Autoscroll::fit(), cx);
            })
        })
    }

    pub(crate) fn calculate_changed_lines(&self, cx: &App) -> (u32, u32) {
        self.multibuffer.read(cx).snapshot(cx).total_changed_lines()
    }

    /// Returns the total count of review comments across all hunks/files.
    pub(crate) fn total_review_comment_count(&self) -> usize {
        self.review_comment_count
    }

    /// Returns a reference to the splittable editor.
    pub(crate) fn editor(&self) -> &Entity<SplittableEditor> {
        &self.editor
    }

    pub(crate) fn selected_ranges(
        &self,
        cx: &App,
    ) -> (bool, Vec<std::ops::Range<multi_buffer::Anchor>>) {
        let editor = self.editor.read(cx).focused_editor().read(cx);
        let ranges = editor
            .selections
            .disjoint_anchor_ranges()
            .collect::<Vec<_>>();
        let selection = ranges.iter().any(|range| range.start != range.end);
        (selection, ranges)
    }

    pub(crate) fn stage_or_unstage_selected_hunks(
        &mut self,
        stage: bool,
        move_to_next: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let editor = self.editor.read(cx).focused_editor().clone();
        editor.update(cx, |editor, cx| {
            editor.stage_or_unstage_selected_diff_hunks(stage, move_to_next, window, cx);
        });
    }

    pub(crate) fn restore_selection(&self, cx: &App) -> Option<RestoreSelection> {
        if self.comparison_whitespace == ComparisonWhitespace::Trim {
            return None;
        }
        let repository = self.repo(cx)?;
        let split = self.editor.read(cx);
        let editor = split.focused_editor();
        let source = editor.read(cx);
        let working_copy = split.rhs_editor().read(cx).buffer().read(cx);
        let snapshot = source.buffer().read(cx).snapshot(cx);
        let ranges = source
            .selections
            .disjoint_anchor_ranges()
            .collect::<Vec<_>>();
        let mut hunks = Vec::new();
        let mut seen = HashSet::default();
        for range in &ranges {
            if !range.start.is_valid(&snapshot) || !range.end.is_valid(&snapshot) {
                return None;
            }
            let start = range.start.to_point(&snapshot);
            let end = range.end.to_point(&snapshot);
            for hunk in source.diff_hunks_in_ranges(std::slice::from_ref(range), &snapshot) {
                if hunk.is_created_file() {
                    continue;
                }
                // The editor's row-based lookup also examines the end row.
                // A selection ending at the start of the next excerpt does
                // not include a hunk at that boundary, even for a deletion.
                if start != end {
                    let hunk_start = hunk.multi_buffer_range.start.to_point(&snapshot);
                    let hunk_end = hunk.multi_buffer_range.end.to_point(&snapshot);
                    let overlaps = hunk_start < end
                        && (hunk_end > start || (hunk_start == hunk_end && hunk_start == start));
                    if !overlaps {
                        continue;
                    }
                }
                if seen.insert((
                    hunk.buffer_id,
                    hunk.buffer_range.clone(),
                    hunk.diff_base_byte_range.clone(),
                )) {
                    hunks.push(hunk);
                }
            }
        }
        if hunks.is_empty() {
            return None;
        }
        // On the base side, the displayed range can outlive an edit to the
        // working copy while its diff is being recomputed.
        let mut revisions = Vec::new();
        let mut captured_buffers = HashSet::default();
        for hunk in &hunks {
            let buffer_id = snapshot.diff_for_buffer_id(hunk.buffer_id)?.buffer_id();
            if captured_buffers.insert(buffer_id) {
                let buffer = working_copy.buffer(buffer_id)?;
                if !self.is_current_display_buffer(&buffer, cx) {
                    return None;
                }
                let buffer = buffer.read(cx);
                let file = buffer.file()?;
                revisions.push(RestoreBufferRevision {
                    buffer: buffer.snapshot(),
                    file: (
                        file.full_path(cx),
                        std::mem::discriminant(&file.disk_state()),
                    ),
                });
            }
        }
        Some(RestoreSelection {
            repository,
            editor: editor.clone(),
            hunks,
            revisions,
        })
    }

    pub(crate) fn restore_selected_hunks(
        &self,
        expected: &RestoreSelection,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(current) = self
            .restore_selection(cx)
            .filter(|current| current == expected)
        else {
            return;
        };
        // For the base editor, apply_restore resolves the exact source hunks
        // through its working-copy action target instead of mapping a cursor.
        current.editor.update(cx, |editor, cx| {
            editor.apply_restore(current.hunks, window, cx);
        });
    }

    fn handle_editor_event(
        &mut self,
        editor: &Entity<SplittableEditor>,
        event: &EditorEvent,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        match event {
            EditorEvent::SelectionsChanged { local: true } => {
                // Only follow the git panel selection from the view the user is
                // actually interacting with. Background (non-active) diff views
                // refresh on their own and must not hijack the panel selection.
                if !editor.focus_handle(cx).contains_focused(window, cx) {
                    return;
                }
                let (Some(project_path), Some(repository)) =
                    (self.active_project_path(cx), self.repo(cx))
                else {
                    return;
                };
                let base = self.diff_base(cx).clone();
                self.workspace
                    .update(cx, |workspace, cx| {
                        if let Some(git_panel) = workspace.panel::<GitPanel>(cx) {
                            git_panel.update(cx, |git_panel, cx| {
                                git_panel.select_diff_entry_by_path(
                                    project_path,
                                    &repository,
                                    &base,
                                    window,
                                    cx,
                                )
                            })
                        }
                    })
                    .ok();
            }
            EditorEvent::Saved | EditorEvent::FileHandleChanged => {
                self._task =
                    cx.spawn_in(window, async move |this, cx| Self::refresh(this, cx).await);
            }

            _ => {}
        }
        if editor.focus_handle(cx).contains_focused(window, cx)
            && self.multibuffer.read(cx).is_empty()
        {
            self.focus_handle.focus(window, cx)
        }
    }

    fn repo_path_for_buffer(&self, buffer: &Entity<Buffer>, cx: &App) -> Option<RepoPath> {
        let repo = self.repo(cx)?;
        let file = buffer.read(cx).file()?;
        // File::full_path is a display path for visible worktrees. Resolve the
        // worktree ID and relative path even for the index's historical buffer.
        repo.read(cx).project_path_to_repo_path(
            &ProjectPath {
                worktree_id: file.worktree_id(cx),
                path: file.path().clone(),
            },
            cx,
        )
    }

    fn is_current_display_buffer(&self, buffer: &Entity<Buffer>, cx: &App) -> bool {
        let Some(path) = self.repo_path_for_buffer(buffer, cx) else {
            return false;
        };
        self.buffer_subscriptions
            .get(&path)
            .is_some_and(|subscription| {
                subscription.display_buffer == *buffer
                    && self.buffer_matches_repo_path(&subscription.main_buffer, &path, cx)
            })
    }

    fn buffer_matches_repo_path(&self, buffer: &Entity<Buffer>, path: &RepoPath, cx: &App) -> bool {
        self.repo_path_for_buffer(buffer, cx).as_ref() == Some(path)
    }

    pub(crate) fn comparison_whitespace(&self) -> ComparisonWhitespace {
        self.comparison_whitespace
    }

    pub(crate) fn set_comparison_whitespace(
        &mut self,
        comparison: ComparisonWhitespace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.comparison_whitespace == comparison || self.repo(cx).is_none() {
            return;
        }

        self.comparison_whitespace = comparison;
        // A visible selection in a reduced comparison does not own all the exact edits.
        self.editor.update(cx, |editor, cx| {
            editor.set_git_comparison_read_only(comparison == ComparisonWhitespace::Trim, cx);
        });
        let buffers = self
            .buffer_subscriptions
            .iter()
            .map(|(repo_path, sub)| {
                (
                    repo_path.clone(),
                    sub.path_key.clone(),
                    sub.file_status,
                    sub.display_buffer.clone(),
                    sub.main_buffer.clone(),
                    sub.diff.clone(),
                    sub.conflict_set.clone(),
                )
            })
            .collect::<Vec<_>>();
        let buffers_to_fold = buffers
            .into_iter()
            .filter_map(|(repo_path, key, status, buffer, main, diff, conflicts)| {
                self.register_buffer(
                    repo_path, key, status, buffer, main, diff, conflicts, window, cx,
                )
            })
            .collect::<Vec<_>>();
        if !buffers_to_fold.is_empty() {
            self.editor.update(cx, |editor, cx| {
                editor
                    .rhs_editor()
                    .update(cx, |editor, cx| editor.fold_buffers(buffers_to_fold, cx));
            });
        }
        if self.multibuffer.read(cx).is_empty() {
            self.focus_handle.focus(window, cx);
        }
        cx.notify();
    }

    pub(crate) fn has_exact_whitespace_fallback(&self) -> bool {
        self.comparison_whitespace == ComparisonWhitespace::Trim
            && self
                .buffer_subscriptions
                .values()
                .any(|buffer| buffer.diff == buffer.display_diff)
    }

    pub(crate) fn showing_full_context(&self) -> bool {
        self.showing_full_context
    }

    pub(crate) fn toggle_full_context(&mut self, cx: &mut Context<Self>) {
        if self.multibuffer.read(cx).is_empty() || self.repo(cx).is_none() {
            return;
        }

        self.showing_full_context = !self.showing_full_context;
        let multibuffer = self.multibuffer.read(cx);
        let files = self
            .buffer_subscriptions
            .iter()
            .filter(|(path, subscription)| {
                self.buffer_matches_repo_path(&subscription.main_buffer, path, cx)
                    && multibuffer
                        .location_for_path(&subscription.path_key, cx)
                        .is_some()
            })
            .map(|(_, subscription)| {
                let (ranges, context_lines) = self.visible_ranges(
                    &subscription.display_buffer,
                    &subscription.display_diff,
                    subscription.conflict_set.as_ref(),
                    cx,
                );
                (
                    subscription.path_key.clone(),
                    subscription.display_buffer.clone(),
                    subscription.display_diff.clone(),
                    ranges,
                    context_lines,
                )
            })
            .collect::<Vec<_>>();

        self.editor.update(cx, |editor, cx| {
            for (path, buffer, diff, ranges, context_lines) in files {
                editor.set_excerpts_for_path(path, buffer, ranges, context_lines, diff, cx);
            }
        });
        cx.notify();
    }

    fn visible_ranges(
        &self,
        display_buffer: &Entity<Buffer>,
        diff: &Entity<BufferDiff>,
        conflict_set: Option<&Entity<ConflictSet>>,
        cx: &App,
    ) -> (Vec<Range<Point>>, u32) {
        let snapshot = display_buffer.read(cx).snapshot();
        let diff_snapshot = diff.read(cx).snapshot(cx);

        let excerpt_ranges = {
            let diff_hunk_ranges = diff_snapshot
                .hunks_intersecting_range(
                    Anchor::min_max_range_for_buffer(snapshot.remote_id()),
                    &snapshot,
                )
                .map(|diff_hunk| diff_hunk.buffer_range.to_point(&snapshot));
            let conflict_ranges = conflict_set.and_then(|conflict_set| {
                let conflicts = conflict_set.read(cx).snapshot();
                let conflicts = conflicts
                    .conflicts
                    .iter()
                    .map(|conflict| conflict.range.to_point(&snapshot))
                    .collect::<Vec<_>>();
                (!conflicts.is_empty()).then_some(conflicts)
            });

            conflict_ranges.unwrap_or_else(|| diff_hunk_ranges.collect())
        };

        if self.showing_full_context && !excerpt_ranges.is_empty() {
            (vec![Point::zero()..snapshot.max_point()], 0)
        } else {
            (excerpt_ranges, multibuffer_context_lines(cx))
        }
    }

    #[instrument(skip_all)]
    fn register_buffer(
        &mut self,
        repo_path: RepoPath,
        path_key: PathKey,
        file_status: FileStatus,
        display_buffer: Entity<Buffer>,
        main_buffer: Entity<Buffer>,
        diff: Entity<BufferDiff>,
        conflict_set: Option<Entity<ConflictSet>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Option<BufferId> {
        // A load or diff notification for the old name can finish after the
        // working buffer has followed a rename.
        if !self.buffer_matches_repo_path(&main_buffer, &repo_path, cx) {
            return None;
        }
        let diff_subscription = cx.subscribe_in(&diff, window, {
            let repo_path = repo_path.clone();
            let path_key = path_key.clone();
            let display_buffer = display_buffer.clone();
            let main_buffer = main_buffer.clone();
            let diff = diff.clone();
            let conflict_set = conflict_set.clone();
            move |this, _, event, window, cx| match event {
                buffer_diff::BufferDiffEvent::DiffChanged(_) => {
                    this.buffer_ranges_changed(
                        repo_path.clone(),
                        path_key.clone(),
                        file_status,
                        display_buffer.clone(),
                        main_buffer.clone(),
                        diff.clone(),
                        conflict_set.clone(),
                        window,
                        cx,
                    );
                }
                buffer_diff::BufferDiffEvent::BaseTextChanged => {}
            }
        });
        let conflict_set_subscription = conflict_set.as_ref().map(|conflict_set| {
            cx.subscribe_in(conflict_set, window, {
                let repo_path = repo_path.clone();
                let path_key = path_key.clone();
                let display_buffer = display_buffer.clone();
                let main_buffer = main_buffer.clone();
                let diff = diff.clone();
                let conflict_set = Some(conflict_set.clone());
                move |this, _, _, window, cx| {
                    this.buffer_ranges_changed(
                        repo_path.clone(),
                        path_key.clone(),
                        file_status,
                        display_buffer.clone(),
                        main_buffer.clone(),
                        diff.clone(),
                        conflict_set.clone(),
                        window,
                        cx,
                    )
                }
            })
        });
        let snapshot = display_buffer.read(cx).snapshot();
        let display_diff = if self.comparison_whitespace == ComparisonWhitespace::Trim
            && !file_status.is_conflicted()
            && conflict_set
                .as_ref()
                .is_none_or(|conflicts| conflicts.read(cx).snapshot().conflicts.is_empty())
        {
            diff.read(cx)
                .trimmed_whitespace_comparison(&snapshot.text, cx)
                .map(|comparison| cx.new(|_| comparison))
                .unwrap_or_else(|| diff.clone())
        } else {
            diff.clone()
        };
        self.buffer_subscriptions.insert(
            repo_path,
            BufferSubscriptions {
                diff,
                display_diff: display_diff.clone(),
                file_status,
                path_key: path_key.clone(),
                display_buffer: display_buffer.clone(),
                main_buffer,
                _diff_subscription: diff_subscription,
                conflict_set: conflict_set.clone(),
                _conflict_set_subscription: conflict_set_subscription,
            },
        );

        let selected_file =
            self.editor.read(cx).focused_rhs_buffer(cx).as_ref() == Some(&display_buffer);
        let (excerpt_ranges, context_lines) =
            self.visible_ranges(&display_buffer, &display_diff, conflict_set.as_ref(), cx);

        let buffer_id = snapshot.text.remote_id();
        let mut needs_fold = false;

        let (was_empty, is_excerpt_newly_added) = self.editor.update(cx, |editor, cx| {
            let was_empty = editor.rhs_editor().read(cx).buffer().read(cx).is_empty();
            let is_newly_added = if self.comparison_whitespace == ComparisonWhitespace::Trim {
                editor.set_excerpts_for_path(
                    path_key.clone(),
                    display_buffer.clone(),
                    excerpt_ranges,
                    context_lines,
                    display_diff,
                    cx,
                )
            } else {
                editor.update_excerpts_for_path(
                    path_key.clone(),
                    display_buffer.clone(),
                    excerpt_ranges,
                    context_lines,
                    display_diff,
                    cx,
                )
            };
            if let Some(conflict_set) = conflict_set {
                editor.rhs_editor().update(cx, |editor, cx| {
                    conflict_view::buffer_ranges_updated(editor, conflict_set, cx);
                });
            }
            (was_empty, is_newly_added)
        });

        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, cx| {
                if was_empty {
                    editor.change_selections(
                        SelectionEffects::no_scroll(),
                        window,
                        cx,
                        |selections| {
                            selections.select_ranges([
                                multi_buffer::Anchor::Min..multi_buffer::Anchor::Min
                            ])
                        },
                    );
                }
                if is_excerpt_newly_added
                    && (file_status.is_deleted()
                        || (file_status.is_untracked()
                            && GitPanelSettings::get_global(cx).collapse_untracked_diff))
                {
                    needs_fold = true;
                }
            })
        });

        if self.multibuffer.read(cx).is_empty()
            && self
                .editor
                .read(cx)
                .focus_handle(cx)
                .contains_focused(window, cx)
        {
            self.focus_handle.focus(window, cx);
        } else if self.focus_handle.is_focused(window) && !self.multibuffer.read(cx).is_empty() {
            self.editor.update(cx, |editor, cx| {
                editor.focus_handle(cx).focus(window, cx);
            });
        }
        let selection_left_file = selected_file
            && self.editor.read(cx).focused_rhs_buffer(cx).as_ref() != Some(&display_buffer)
            && self
                .multibuffer
                .read(cx)
                .location_for_path(&path_key, cx)
                .is_some();
        if self.pending_scroll.as_ref() == Some(&path_key)
            || (self.pending_scroll.is_none() && selection_left_file)
        {
            self.move_to_path(path_key, window, cx);
        }

        needs_fold.then_some(buffer_id)
    }

    fn buffer_ranges_changed(
        &mut self,
        repo_path: RepoPath,
        path_key: PathKey,
        file_status: FileStatus,
        display_buffer: Entity<Buffer>,
        main_buffer: Entity<Buffer>,
        diff: Entity<BufferDiff>,
        conflict_set: Option<Entity<ConflictSet>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.comparison_whitespace == ComparisonWhitespace::Exact
            && display_buffer.read(cx).is_dirty()
        {
            return;
        }
        self.register_buffer(
            repo_path,
            path_key,
            file_status,
            display_buffer,
            main_buffer,
            diff,
            conflict_set,
            window,
            cx,
        );
    }

    #[instrument(skip(this, cx))]
    pub(crate) async fn refresh(this: WeakEntity<Self>, cx: &mut AsyncWindowContext) -> Result<()> {
        let (repo, entries) = this.update(cx, |this, cx| {
            let (repo, buffers_to_load) = this.branch_diff.update(cx, |branch_diff, cx| {
                let load_buffers = branch_diff.load_buffers(cx);
                (branch_diff.repo().cloned(), load_buffers)
            });
            let mut previous_paths = this
                .multibuffer
                .read(cx)
                .snapshot(cx)
                .buffers_with_paths()
                .map(|(buffer_snapshot, path_key)| (path_key.clone(), buffer_snapshot.remote_id()))
                .collect::<HashMap<_, _>>();

            let mut entries = BTreeMap::new();
            let mut live_repo_paths = HashSet::default();
            if let Some(repo) = &repo {
                let repo = repo.read(cx);
                for diff_buffer in buffers_to_load {
                    live_repo_paths.insert(diff_buffer.repo_path.clone());
                    let path_key = project_diff_path_key(
                        &repo,
                        &diff_buffer.repo_path,
                        diff_buffer.file_status,
                        cx,
                    );
                    if this
                        .buffer_subscriptions
                        .get(&diff_buffer.repo_path)
                        .is_none_or(|subscription| {
                            this.buffer_matches_repo_path(
                                &subscription.main_buffer,
                                &diff_buffer.repo_path,
                                cx,
                            )
                        })
                    {
                        previous_paths.remove(&path_key);
                    }
                    entries.insert(path_key, diff_buffer);
                }
            }

            let repo_path_by_display_id = this
                .buffer_subscriptions
                .iter()
                .map(|(repo_path, sub)| {
                    (sub.display_buffer.read(cx).remote_id(), repo_path.clone())
                })
                .collect::<HashMap<_, _>>();

            this.editor.update(cx, |editor, cx| {
                for (path, buffer_id) in previous_paths {
                    if let Some(repo_path) = repo_path_by_display_id.get(&buffer_id) {
                        this.buffer_subscriptions.remove(repo_path);
                    }
                    editor.rhs_editor().update(cx, |editor, cx| {
                        conflict_view::buffers_removed(editor, &[buffer_id], cx);
                    });
                    let _span = ztracing::info_span!("remove_excerpts_for_path");
                    _span.enter();
                    editor.remove_excerpts_for_path(path, cx);
                }
            });

            this.buffer_subscriptions
                .retain(|repo_path, _| live_repo_paths.contains(repo_path));

            (repo, entries)
        })?;

        let mut buffers_to_fold = Vec::new();

        for (path_key, entry) in entries {
            if let Some(loaded_buffer) = entry.load.await.log_err() {
                // We might be lagging behind enough that all future entry.load futures are no longer pending.
                // If that is the case, this task will never yield, starving the foreground thread of execution time.
                yield_now().await;
                cx.update(|window, cx| {
                    this.update(cx, |this, cx| {
                        if this.repo(cx) != repo {
                            return;
                        }
                        if let Some(buffer_id) = this.register_buffer(
                            entry.repo_path,
                            path_key,
                            entry.file_status,
                            loaded_buffer.display_buffer,
                            loaded_buffer.main_buffer,
                            loaded_buffer.diff,
                            loaded_buffer.conflict_set,
                            window,
                            cx,
                        ) {
                            buffers_to_fold.push(buffer_id);
                        }
                    })
                    .ok();
                })?;
            }
        }
        this.update(cx, |this, cx| {
            if this.repo(cx) != repo {
                return;
            }
            if !buffers_to_fold.is_empty() {
                this.editor.update(cx, |editor, cx| {
                    editor
                        .rhs_editor()
                        .update(cx, |editor, cx| editor.fold_buffers(buffers_to_fold, cx));
                });
            }
            // A registered buffer can acquire its first visible hunk on a later
            // DiffChanged event. Keep the requested path until it can be revealed.
            cx.notify();
        })?;

        Ok(())
    }

    pub(crate) fn active_project_path(&self, cx: &App) -> Option<ProjectPath> {
        // Historical comparison buffers also have a path even though they are
        // deliberately excluded by ProjectItem::project_path.
        let buffer = self.editor.read(cx).focused_rhs_buffer(cx)?;
        if !self.is_current_display_buffer(&buffer, cx) {
            return None;
        }
        let file = buffer.read(cx).file()?;
        Some(ProjectPath {
            worktree_id: file.worktree_id(cx),
            path: file.path().clone(),
        })
    }

    pub(crate) fn added_to_workspace(
        &mut self,
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.editor.update(cx, |editor, cx| {
            editor.added_to_workspace(workspace, window, cx)
        });
    }

    pub(crate) fn deactivated(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |primary_editor, cx| {
                primary_editor.deactivated(window, cx);
            })
        });
    }

    pub(crate) fn navigate(
        &mut self,
        data: Arc<dyn std::any::Any + Send>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> bool {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |primary_editor, cx| {
                primary_editor.navigate(data, window, cx)
            })
        })
    }

    pub(crate) fn set_nav_history(&mut self, nav_history: ItemNavHistory, cx: &mut Context<Self>) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |primary_editor, _| {
                primary_editor.set_nav_history(Some(nav_history));
            })
        });
    }

    pub(crate) fn for_each_project_item(
        &self,
        cx: &App,
        f: &mut dyn FnMut(gpui::EntityId, &dyn project::ProjectItem),
    ) {
        self.editor
            .read(cx)
            .rhs_editor()
            .read(cx)
            .for_each_project_item(cx, f)
    }

    pub(crate) fn save(
        &mut self,
        options: SaveOptions,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |primary_editor, cx| {
                primary_editor.save(options, project, window, cx)
            })
        })
    }

    pub(crate) fn reload(
        &mut self,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |primary_editor, cx| {
                primary_editor.reload(project, window, cx)
            })
        })
    }

    #[cfg(any(test, feature = "test-support"))]
    pub fn excerpt_paths(&self, cx: &App) -> Vec<std::sync::Arc<util::rel_path::RelPath>> {
        let snapshot = self
            .editor()
            .read(cx)
            .rhs_editor()
            .read(cx)
            .buffer()
            .read(cx)
            .snapshot(cx);
        snapshot
            .excerpts()
            .map(|excerpt| {
                snapshot
                    .path_for_buffer(excerpt.context.start.buffer_id)
                    .unwrap()
                    .path
                    .clone()
            })
            .collect()
    }

    /// Returns the real (worktree-relative) path of each excerpted buffer, in
    /// the order the excerpts appear in the multibuffer. Unlike
    /// [`Self::excerpt_paths`], this resolves the buffer's actual `File` rather
    /// than the (possibly synthetic) `PathKey` path used for sorting.
    #[cfg(any(test, feature = "test-support"))]
    pub fn excerpt_file_paths(&self, cx: &App) -> Vec<String> {
        let multibuffer = self
            .editor()
            .read(cx)
            .rhs_editor()
            .read(cx)
            .buffer()
            .clone();
        let snapshot = multibuffer.read(cx).snapshot(cx);
        let mut result = Vec::new();
        let mut last_buffer_id = None;
        for excerpt in snapshot.excerpts() {
            let buffer_id = excerpt.context.start.buffer_id;
            if last_buffer_id == Some(buffer_id) {
                continue;
            }
            last_buffer_id = Some(buffer_id);
            if let Some(buffer) = multibuffer.read(cx).buffer(buffer_id)
                && let Some(file) = buffer.read(cx).file()
            {
                result.push(file.path().as_unix_str().to_string());
            }
        }
        result
    }
}

impl EventEmitter<EditorEvent> for DiffMultibuffer {}

impl Focusable for DiffMultibuffer {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        if self.multibuffer.read(cx).is_empty() {
            self.focus_handle.clone()
        } else {
            self.editor.focus_handle(cx)
        }
    }
}

impl DiffMultibuffer {
    fn is_loading(&self, cx: &App) -> bool {
        self.branch_diff.read(cx).is_tree_base_loading() || !self._task.is_ready()
    }

    pub(crate) fn close_if_still_empty(
        diff: &Entity<Self>,
        expected_repo: Option<&WeakEntity<Repository>>,
        window: &mut Window,
        cx: &mut App,
    ) {
        let this = diff.read(cx);
        if !window.is_window_active()
            || !this.multibuffer.read(cx).is_empty()
            || this.is_loading(cx)
            || this.repo(cx).map(|repo| repo.downgrade()).as_ref() != expected_repo
        {
            return;
        }
        let Some(workspace) = this.workspace.upgrade() else {
            return;
        };
        let workspace = workspace.read(cx);
        if !workspace.is_active_in_window() {
            return;
        }
        let pane = workspace
            .panes()
            .iter()
            .find(|pane| {
                pane.read(cx)
                    .active_item()
                    .and_then(|item| item.act_as::<SplittableEditor>(cx))
                    .is_some_and(|editor| editor == this.editor)
            })
            .cloned();
        if let Some(pane) = pane {
            pane.update(cx, |pane, cx| {
                pane.close_active_item(&CloseActiveItem::default(), window, cx)
            })
            .detach_and_log_err(cx);
        }
    }
}

impl Render for DiffMultibuffer {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let is_empty = self.multibuffer.read(cx).is_empty();
        let is_loading = self.is_loading(cx);
        let trimmed = self.comparison_whitespace == ComparisonWhitespace::Trim;
        let empty_label = if trimmed && !self.buffer_subscriptions.is_empty() {
            SharedString::from("No differences after trimming spaces and tabs")
        } else {
            self.empty_label.clone()
        };

        div()
            .track_focus(&self.focus_handle)
            .key_context(if is_empty { "EmptyPane" } else { "GitDiff" })
            .bg(cx.theme().colors().editor_background)
            .flex()
            .items_center()
            .justify_center()
            .size_full()
            .when(is_empty && is_loading, |el| {
                let rems = TextSize::Large.rems(cx);
                el.child(
                    Icon::new(IconName::LoadCircle)
                        .size(IconSize::Custom(rems))
                        .color(Color::Accent)
                        .with_rotate_animation(3)
                        .into_any_element(),
                )
            })
            .when(is_empty && !is_loading, |el| {
                let remote_button = if !trimmed
                    && let Some(panel) = self
                        .workspace
                        .upgrade()
                        .and_then(|workspace| workspace.read(cx).panel::<GitPanel>(cx))
                {
                    panel.update(cx, |panel, cx| panel.render_remote_button(cx))
                } else {
                    None
                };
                let keybinding_focus_handle = self.focus_handle(cx);
                let expected_repo = self.repo(cx).map(|repo| repo.downgrade());
                let diff = cx.weak_entity();
                el.child(
                    v_flex()
                        .gap_1()
                        .child(h_flex().justify_around().child(Label::new(empty_label)))
                        .map(|el| match remote_button {
                            Some(button) => el.child(h_flex().justify_around().child(button)),
                            None if !trimmed => el.child(
                                h_flex()
                                    .justify_around()
                                    .child(Label::new("Remote up to date")),
                            ),
                            None => el,
                        })
                        .child(
                            h_flex().justify_around().mt_1().child(
                                Button::new("project-diff-close-button", "Close")
                                    .debug_selector(|| "project-diff-close-button".into())
                                    .tab_index(0isize)
                                    .key_binding(KeyBinding::for_action_in(
                                        &CloseActiveItem::default(),
                                        &keybinding_focus_handle,
                                        cx,
                                    ))
                                    .on_click(move |_, window, cx| {
                                        if let Some(diff) = diff.upgrade() {
                                            Self::close_if_still_empty(
                                                &diff,
                                                expected_repo.as_ref(),
                                                window,
                                                cx,
                                            );
                                        }
                                    }),
                            ),
                        ),
                )
            })
            .when(!is_empty, |el| el.child(self.editor.clone()))
    }
}

const CONFLICT_SORT_PREFIX: u64 = 1;
const TRACKED_SORT_PREFIX: u64 = 2;
const NEW_SORT_PREFIX: u64 = 3;

/// Computes a stable [`PathKey`] for a buffer in the project diff.
///
/// The key is an intrinsic function of the file's own repo path and status; it
/// never depends on which other buffers happen to be present in the
/// multibuffer. This is required because the multibuffer uses the path key both
/// to order excerpts and to identify which excerpts belong to a given buffer, so
/// a key that shifted as files were added or removed would break that identity.
///
/// Status grouping is encoded in the `sort_prefix`, and the within-group order
/// is encoded in the (possibly synthetic) path so that `PathKey`'s natural
/// ordering reproduces the git panel's order. The path here is only ever used
/// for sorting and multibuffer identity; the path shown in the UI comes from the
/// buffer's own `File`.
pub(crate) fn project_diff_path_key(
    repo: &Repository,
    repo_path: &RepoPath,
    status: FileStatus,
    cx: &App,
) -> PathKey {
    let settings = GitPanelSettings::get_global(cx);
    let sort_prefix = if settings.group_by != GitPanelGroupBy::Status {
        TRACKED_SORT_PREFIX
    } else if repo.had_conflict_on_last_merge_head_change(repo_path) {
        CONFLICT_SORT_PREFIX
    } else if status.is_created() {
        NEW_SORT_PREFIX
    } else {
        TRACKED_SORT_PREFIX
    };
    let path = project_diff_sort_path(repo_path, settings.tree_view, settings.sort_by);
    PathKey::with_sort_prefix(sort_prefix, path)
}

fn project_diff_sort_path(
    repo_path: &RelPath,
    tree_view: bool,
    sort_by: GitPanelSortBy,
) -> Arc<RelPath> {
    if tree_view {
        tree_sort_path(repo_path)
    } else {
        match sort_by {
            GitPanelSortBy::Path => repo_path.into_arc(),
            GitPanelSortBy::Name => name_sort_path(repo_path),
        }
    }
}

/// Builds a synthetic path that sorts by file name first, falling back to the
/// full path to keep the key unique per file.
fn name_sort_path(repo_path: &RelPath) -> Arc<RelPath> {
    let Some(file_name) = repo_path.file_name() else {
        return repo_path.into_arc();
    };
    let synthetic = format!("{}/{}", file_name, repo_path.as_unix_str());
    RelPath::from_unix_str(&synthetic)
        .map(|path| path.into_arc())
        .unwrap_or_else(|_| repo_path.into_arc())
}

/// Builds a synthetic path whose natural component-wise ordering reproduces a
/// folder-first tree order. Each directory component is prefixed with a NUL
/// byte, which can never appear in a real path component and sorts before every
/// printable character, so at each level directories sort before files.
fn tree_sort_path(repo_path: &RelPath) -> Arc<RelPath> {
    let components: Vec<&str> = repo_path.components().collect();
    if components.len() <= 1 {
        return repo_path.into_arc();
    }
    let last = components.len() - 1;
    let mut synthetic = String::new();
    for (index, component) in components.into_iter().enumerate() {
        if index > 0 {
            synthetic.push('/');
        }
        if index < last {
            synthetic.push('\0');
        }
        synthetic.push_str(component);
    }
    RelPath::from_unix_str(&synthetic)
        .map(|path| path.into_arc())
        .unwrap_or_else(|_| repo_path.into_arc())
}
