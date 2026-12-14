use crate::git_panel::GitStatusEntry;
use anyhow::{Context as _, Result};
use buffer_diff::DiffHunkSecondaryStatus;
use editor::{
    DiffStyleControls, Direction, Editor, EditorEvent, EditorSettings, SplittableEditor,
    ToggleSplitDiff,
    actions::{GoToHunk, GoToPreviousHunk, ToggleSoftWrap},
};
use git::{
    Commit, Restore, StageAndNext, ToggleStaged, UnstageAndNext, repository::RepoPath,
    status::StageStatus,
};
use git_ui_core::diff_controls::{
    DiffLineNumbers, ResetDiffWhitespaces, ToggleDiffLineNumbers, ToggleDiffWhitespaces,
    diff_action_button, diff_highlight_entries, diff_read_only_button, diff_title_bar,
    diff_tool_button, diff_whitespace_entries, dispatch_diff_toolbar_action,
    toggled_diff_whitespace,
};
use gpui::{
    Action, App, AppContext as _, Context, Empty, Entity, EventEmitter, FocusHandle, Focusable,
    IntoElement, Render, Subscription, Task, WeakEntity, Window,
};
use language::{Anchor, Buffer, Location, OffsetRangeExt as _, Point};
use multi_buffer::{MultiBuffer, PathKey, excerpt_context_lines};
use project::{
    Project, ProjectPath,
    git_store::{Repository, RepositoryId},
};
use settings::{Settings, SettingsStore, ShowWhitespaceSetting};
use std::{
    any::{Any, TypeId},
    ops::Range,
    sync::Arc,
};
use ui::{ContextMenu, IconPosition, PopoverMenu, Tooltip, islands::toolbar, prelude::*};
use util::paths::{PathExt as _, PathStyle};
use workspace::{
    Item, ItemHandle, ItemNavHistory, ToolbarItemEvent, ToolbarItemLocation, ToolbarItemView,
    Workspace,
    item::{ItemEvent, SaveOptions},
    notifications::NotifyTaskExt,
    searchable::SearchableItemHandle,
};

pub struct SoloDiffView {
    repository: Entity<Repository>,
    repository_id: RepositoryId,
    repo_path: RepoPath,
    buffer: Entity<Buffer>,
    diff: Entity<buffer_diff::BufferDiff>,
    editor: Entity<SplittableEditor>,
    line_numbers: DiffLineNumbers,
    workspace: WeakEntity<Workspace>,
    showing_full_file: bool,
    _settings_subscription: Subscription,
    _view_subscriptions: [Subscription; 5],
}

impl SoloDiffView {
    pub fn open_or_focus(
        entry: GitStatusEntry,
        repository: Entity<Repository>,
        workspace: WeakEntity<Workspace>,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<Entity<Self>>> {
        let Some(workspace_entity) = workspace.upgrade() else {
            return Task::ready(Err(anyhow::anyhow!("workspace was dropped")));
        };

        let existing = workspace_entity
            .read(cx)
            .items_of_type::<SoloDiffView>(cx)
            .find(|item| item.read(cx).matches(&repository, &entry.repo_path, cx));
        if let Some(existing) = existing {
            workspace_entity.update(cx, |workspace, cx| {
                workspace.activate_item(&existing, true, true, window, cx);
            });
            existing.focus_handle(cx).focus(window, cx);
            return Task::ready(Ok(existing));
        }

        let Some(project_path) = repository
            .read(cx)
            .repo_path_to_project_path(&entry.repo_path, cx)
        else {
            return Task::ready(Err(anyhow::anyhow!(
                "could not resolve repository path {:?}",
                entry.repo_path
            )));
        };

        let project = workspace_entity.read(cx).project().clone();
        let repo_path = entry.repo_path;
        window.spawn(cx, async move |cx| {
            let buffer = project
                .update(cx, |project, cx| {
                    project.open_buffer(project_path.clone(), cx)
                })
                .await?;
            let diff = project
                .update(cx, |project, cx| {
                    project.open_uncommitted_diff(buffer.clone(), cx)
                })
                .await?;

            workspace_entity.update_in(cx, |workspace, window, cx| {
                // Another request for the same file may have finished while the diff was loading.
                let existing = workspace
                    .items_of_type::<SoloDiffView>(cx)
                    .find(|item| item.read(cx).matches(&repository, &repo_path, cx));
                if let Some(existing) = existing {
                    workspace.activate_item(&existing, true, true, window, cx);
                    existing.focus_handle(cx).focus(window, cx);
                    return existing;
                }
                let workspace_handle = cx.entity();
                let view = cx.new(|cx| {
                    Self::new(
                        project,
                        repository,
                        repo_path,
                        buffer,
                        diff,
                        workspace_handle,
                        window,
                        cx,
                    )
                });

                workspace.add_item_to_active_pane(Box::new(view.clone()), None, true, window, cx);
                view
            })
        })
    }

    fn new(
        project: Entity<Project>,
        repository: Entity<Repository>,
        repo_path: RepoPath,
        buffer: Entity<Buffer>,
        diff: Entity<buffer_diff::BufferDiff>,
        workspace: Entity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let repository_id = repository.read(cx).id;
        let file_diff_settings = EditorSettings::get_global(cx).file_diff;
        let showing_full_file = file_diff_settings.show_full_file;
        let multibuffer = cx
            .new(|cx| Self::build_multibuffer(buffer.clone(), diff.clone(), showing_full_file, cx));
        let editor = cx.new(|cx| {
            let mut editor = SplittableEditor::new(
                EditorSettings::get_global(cx).diff_view_style,
                multibuffer,
                project.clone(),
                workspace.clone(),
                window,
                cx,
            );
            editor.enable_gutter_restore();
            editor.set_change_alignment(file_diff_settings.align_changes, window, cx);
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.set_should_serialize(false, cx);
                editor.set_allow_git_diff_scrollbar_markers(showing_full_file, cx);
                let snapshot = editor.snapshot(window, cx);
                editor.go_to_hunk_before_or_after_position(
                    &snapshot,
                    language::Point::new(0, 0),
                    Direction::Next,
                    true,
                    window,
                    cx,
                );
            });
            editor
        });

        let mut previous_diff_view_style = EditorSettings::get_global(cx).diff_view_style;
        let settings_subscription =
            cx.observe_global_in::<SettingsStore>(window, move |this, window, cx| {
                let settings = EditorSettings::get_global(cx);
                let diff_view_style = settings.diff_view_style;
                let align_changes = settings.file_diff.align_changes;
                this.editor.update(cx, |editor, cx| {
                    editor.set_change_alignment(align_changes, window, cx);
                });
                if diff_view_style != previous_diff_view_style {
                    this.editor.update(cx, |editor, cx| {
                        if editor.diff_view_style() != diff_view_style {
                            editor.toggle_split(&ToggleSplitDiff, window, cx);
                        }
                    });
                    previous_diff_view_style = diff_view_style;
                    cx.notify();
                }
            });

        let view_subscriptions = [
            cx.observe(&editor, |_, _, cx| cx.notify()),
            cx.subscribe(&editor, |_, _, event, cx| {
                if matches!(event, EditorEvent::CapabilityChanged) {
                    cx.notify();
                }
            }),
            cx.observe(&repository, |_, _, cx| cx.notify()),
            cx.observe(&diff, |_, _, cx| cx.notify()),
            cx.subscribe(&diff, |this, _, event, cx| {
                if matches!(event, buffer_diff::BufferDiffEvent::DiffChanged(_))
                    && !this.showing_full_file
                {
                    let ranges = Self::hunk_ranges(&this.buffer, &this.diff, cx);
                    this.editor.update(cx, |editor, cx| {
                        editor.update_excerpts_for_path(
                            PathKey::for_buffer(&this.buffer, cx),
                            this.buffer.clone(),
                            ranges,
                            excerpt_context_lines(cx),
                            this.diff.clone(),
                            cx,
                        );
                    });
                    cx.notify();
                }
            }),
        ];
        Self {
            repository,
            repository_id,
            repo_path,
            buffer,
            diff,
            line_numbers: DiffLineNumbers::new(editor.clone(), cx),
            editor,
            workspace: workspace.downgrade(),
            showing_full_file,
            _settings_subscription: settings_subscription,
            _view_subscriptions: view_subscriptions,
        }
    }

    fn build_multibuffer(
        buffer: Entity<Buffer>,
        diff: Entity<buffer_diff::BufferDiff>,
        showing_full_file: bool,
        cx: &mut Context<MultiBuffer>,
    ) -> MultiBuffer {
        let (ranges, context_line_count) =
            Self::excerpt_ranges(&buffer, &diff, showing_full_file, cx);

        let mut multibuffer = MultiBuffer::without_headers(buffer.read(cx).capability());
        multibuffer.set_excerpts_for_buffer(buffer, ranges, context_line_count, cx);
        multibuffer.add_diff(diff, cx);
        multibuffer
    }

    fn excerpt_ranges(
        buffer: &Entity<Buffer>,
        diff: &Entity<buffer_diff::BufferDiff>,
        showing_full_file: bool,
        cx: &App,
    ) -> (Vec<Range<Point>>, u32) {
        if showing_full_file {
            (vec![Point::zero()..buffer.read(cx).max_point()], 0)
        } else {
            (
                Self::hunk_ranges(buffer, diff, cx),
                excerpt_context_lines(cx),
            )
        }
    }

    fn hunk_ranges(
        buffer: &Entity<Buffer>,
        diff: &Entity<buffer_diff::BufferDiff>,
        cx: &App,
    ) -> Vec<Range<Point>> {
        let buffer = buffer.read(cx);
        diff.read(cx)
            .snapshot(cx)
            .hunks_intersecting_range(
                Anchor::min_for_buffer(buffer.remote_id())
                    ..Anchor::max_for_buffer(buffer.remote_id()),
                buffer,
            )
            .map(|diff_hunk| diff_hunk.buffer_range.to_point(buffer))
            .collect()
    }

    fn set_showing_full_file(&mut self, showing_full_file: bool, cx: &mut Context<Self>) {
        if self.showing_full_file == showing_full_file {
            return;
        }

        let (ranges, context_line_count) =
            Self::excerpt_ranges(&self.buffer, &self.diff, showing_full_file, cx);

        self.editor.update(cx, |editor, cx| {
            let path = PathKey::for_buffer(&self.buffer, cx);
            editor.set_excerpts_for_path(
                path,
                self.buffer.clone(),
                ranges,
                context_line_count,
                self.diff.clone(),
                cx,
            );
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.set_allow_git_diff_scrollbar_markers(showing_full_file, cx);
            });
        });

        self.showing_full_file = showing_full_file;
        cx.notify();
    }

    fn is_selected(&self, item_id: gpui::EntityId, cx: &App) -> bool {
        self.workspace.upgrade().is_some_and(|workspace| {
            let workspace = workspace.read(cx);
            workspace.is_active_in_window()
                && workspace.panes().iter().any(|pane| {
                    pane.read(cx)
                        .active_item()
                        .is_some_and(|item| item.item_id() == item_id)
                })
        })
    }

    fn matches(&self, repository: &Entity<Repository>, repo_path: &RepoPath, cx: &App) -> bool {
        self.repository_id == repository.read(cx).id && &self.repo_path == repo_path
    }

    fn button_states(&self, cx: &App) -> SoloDiffButtonStates {
        let editor = self.editor.read(cx).focused_editor().read(cx);
        let snapshot = editor.buffer().read(cx).snapshot(cx);
        let ranges = editor
            .selections
            .disjoint_anchor_ranges()
            .collect::<Vec<_>>();
        let selection = ranges.iter().any(|range| range.start != range.end);

        let mut stage = false;
        let mut unstage = false;
        for hunk in editor.diff_hunks_for_selection(&ranges, &snapshot) {
            match hunk.status.secondary {
                DiffHunkSecondaryStatus::HasSecondaryHunk
                | DiffHunkSecondaryStatus::SecondaryHunkAdditionPending => {
                    stage = true;
                }
                DiffHunkSecondaryStatus::OverlapsWithSecondaryHunk => {
                    stage = true;
                    unstage = true;
                }
                DiffHunkSecondaryStatus::NoSecondaryHunk
                | DiffHunkSecondaryStatus::SecondaryHunkRemovalPending => {
                    unstage = true;
                }
            }
        }

        let stage_status = self
            .repository
            .read(cx)
            .status_for_path(&self.repo_path)
            .map(|entry| entry.status.staging())
            .unwrap_or(StageStatus::Unstaged);

        SoloDiffButtonStates {
            stage,
            unstage,
            restore: stage || unstage,
            selection,
            stage_file: stage_status.has_unstaged(),
            unstage_file: stage_status.has_staged(),
        }
    }

    fn dispatch_action(&self, action: &dyn Action, window: &mut Window, cx: &mut App) {
        dispatch_diff_toolbar_action(self.focus_handle(cx), action, window, cx);
    }

    fn display_options_available(&self, cx: &App) -> bool {
        !self
            .editor
            .read(cx)
            .rhs_editor()
            .read(cx)
            .buffer()
            .read(cx)
            .is_empty()
    }

    fn toggle_line_numbers(&self, cx: &mut Context<Self>) {
        if self.is_selected(cx.entity_id(), cx) && self.display_options_available(cx) {
            self.line_numbers.toggle(cx);
            cx.notify();
        }
    }

    fn toggle_soft_wrap(&self, cx: &mut Context<Self>) {
        if self.is_selected(cx.entity_id(), cx) && self.display_options_available(cx) {
            self.editor
                .update(cx, |editor, cx| editor.toggle_diff_soft_wrap(cx));
            cx.notify();
        }
    }

    fn set_whitespace(&self, setting: Option<ShowWhitespaceSetting>, cx: &mut Context<Self>) {
        if self.is_selected(cx.entity_id(), cx) && self.display_options_available(cx) {
            self.editor
                .update(cx, |editor, cx| editor.set_whitespace_override(setting, cx));
            cx.notify();
        }
    }

    fn source_project_path(&self, cx: &App) -> Option<ProjectPath> {
        let workspace = self.workspace.upgrade()?;
        let project = workspace.read(cx).project().read(cx);
        if !project
            .repositories(cx)
            .values()
            .any(|repo| repo == &self.repository)
        {
            return None;
        }
        let path = self
            .repository
            .read(cx)
            .repo_path_to_project_path(&self.repo_path, cx)?;
        let file = self.buffer.read(cx).file()?;
        (ProjectPath::from_file(file.as_ref(), cx) == path).then_some(path)
    }

    pub(crate) fn jump_to_source(&self, window: &mut Window, cx: &mut App) {
        let Some(path) = self.source_project_path(cx) else {
            return;
        };
        let editor = self.editor.read(cx).rhs_editor().clone();
        let source_location = {
            let editor = editor.read(cx);
            let position = editor.selections.newest_anchor().head();
            editor
                .buffer()
                .read(cx)
                .text_anchor_for_position(position, cx)
                .map(|(buffer, anchor)| Location {
                    buffer,
                    range: anchor..anchor,
                })
        };
        if let Some(location) = source_location {
            editor
                .update(cx, |editor, cx| {
                    editor.open_location(location, false, window, cx)
                })
                .detach_and_notify_err(self.workspace.clone(), window, cx);
        } else {
            self.workspace
                .update(cx, |workspace, cx| {
                    workspace.open_path(path, None, true, window, cx)
                })
                .map(|task| task.detach_and_notify_err(self.workspace.clone(), window, cx))
                .ok();
        }
    }

    fn change_file_stage(&self, stage: bool, window: &mut Window, cx: &mut Context<Self>) {
        if self.source_project_path(cx).is_none() {
            return;
        }
        let repository = self.repository.clone();
        let repo_path = self.repo_path.clone();
        let workspace = self.workspace.clone();
        let task = cx.spawn(async move |_, cx| {
            repository
                .update(cx, |repository, cx| {
                    if stage {
                        repository.stage_entries(vec![repo_path], cx)
                    } else {
                        repository.unstage_entries(vec![repo_path], cx)
                    }
                })
                .await
                .with_context(|| {
                    if stage {
                        "failed to stage file"
                    } else {
                        "failed to unstage file"
                    }
                })
        });
        task.detach_and_notify_err(workspace, window, cx);
    }
}

impl EventEmitter<EditorEvent> for SoloDiffView {}

impl Focusable for SoloDiffView {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.editor.focus_handle(cx)
    }
}

impl Item for SoloDiffView {
    type Event = EditorEvent;

    fn tab_icon(&self, _window: &Window, _cx: &App) -> Option<Icon> {
        Some(Icon::new(IconName::Diff).color(Color::Muted))
    }

    fn tab_content_text(&self, detail: usize, cx: &App) -> SharedString {
        let path = self.repo_path.as_ref();
        let name = if detail == 0 {
            self.buffer
                .read(cx)
                .file()
                .and_then(|file| {
                    let path = file.full_path(cx);
                    Some(path.file_name()?.to_string_lossy().into_owned())
                })
                .unwrap_or_else(|| path.display(PathStyle::local()).into_owned())
        } else {
            path.display(PathStyle::local()).into_owned()
        };
        format!("Diff — {name}").into()
    }

    fn tab_tooltip_text(&self, cx: &App) -> Option<SharedString> {
        let path = self
            .buffer
            .read(cx)
            .file()
            .map(|file| file.full_path(cx).compact().to_string_lossy().into_owned())
            .unwrap_or_else(|| {
                self.repo_path
                    .as_ref()
                    .display(PathStyle::local())
                    .into_owned()
            });
        Some(format!("Diff — {path}").into())
    }

    fn to_item_events(event: &EditorEvent, f: &mut dyn FnMut(ItemEvent)) {
        Editor::to_item_events(event, f)
    }

    fn telemetry_event_text(&self) -> Option<&'static str> {
        Some("Solo Diff View Opened")
    }

    fn deactivated(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.editor.deactivated(window, cx);
    }

    fn act_as_type<'a>(
        &'a self,
        type_id: TypeId,
        self_handle: &'a Entity<Self>,
        cx: &'a App,
    ) -> Option<gpui::AnyEntity> {
        if type_id == TypeId::of::<Self>() {
            Some(self_handle.clone().into())
        } else if type_id == TypeId::of::<SplittableEditor>() {
            None
        } else {
            self.editor.act_as_type(type_id, cx)
        }
    }

    fn as_searchable(&self, _: &Entity<Self>, _: &App) -> Option<Box<dyn SearchableItemHandle>> {
        Some(Box::new(self.editor.clone()))
    }

    fn for_each_project_item(
        &self,
        cx: &App,
        f: &mut dyn FnMut(gpui::EntityId, &dyn project::ProjectItem),
    ) {
        self.editor.for_each_project_item(cx, f)
    }

    fn set_nav_history(
        &mut self,
        nav_history: ItemNavHistory,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, _| {
                editor.set_nav_history(Some(nav_history));
            })
        });
    }

    fn navigate(
        &mut self,
        data: Arc<dyn Any + Send>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> bool {
        self.editor.update(cx, |editor, cx| {
            editor
                .rhs_editor()
                .update(cx, |editor, cx| editor.navigate(data, window, cx))
        })
    }

    fn breadcrumb_location(&self, _: &App) -> ToolbarItemLocation {
        ToolbarItemLocation::Hidden
    }

    fn added_to_workspace(
        &mut self,
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.added_to_workspace(workspace, window, cx)
            })
        });
    }

    fn can_save(&self, cx: &App) -> bool {
        self.editor.read(cx).rhs_editor().read(cx).can_save(cx)
    }

    fn save(
        &mut self,
        options: SaveOptions,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.editor.save(options, project, window, cx)
    }
}

impl Render for SoloDiffView {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let repository = self.repository.read(cx);
        let branch = repository.branch.as_ref();
        let base = branch
            .and_then(|branch| branch.most_recent_commit.as_ref())
            .and_then(|commit| commit.sha.get(..8))
            .unwrap_or("HEAD")
            .to_owned();
        let local = branch
            .map(|branch| format!("{} (Local)", branch.name()))
            .unwrap_or_else(|| "Local".to_owned());
        let path = self
            .repo_path
            .as_ref()
            .display(PathStyle::local())
            .into_owned();
        let editor = self.editor.read(cx);
        let split = editor.split_title_layout(window, cx);
        let locked = editor.rhs_editor().read(cx).read_only(cx);
        let heading = diff_title_bar(base, local, Some(path), locked, split, cx);
        v_flex()
            .size_full()
            .overflow_hidden()
            .on_action(cx.listener(|this, _: &ToggleDiffLineNumbers, _, cx| {
                this.toggle_line_numbers(cx);
            }))
            .on_action(cx.listener(|this, _: &ToggleDiffWhitespaces, _, cx| {
                let setting = toggled_diff_whitespace(this.editor.read(cx), cx);
                this.set_whitespace(Some(setting), cx);
            }))
            .on_action(cx.listener(|this, _: &ResetDiffWhitespaces, _, cx| {
                this.set_whitespace(None, cx);
            }))
            .child(heading)
            .child(div().flex_1().min_h_0().w_full().child(self.editor.clone()))
    }
}

pub struct SoloDiffStyleToolbar {
    solo_diff: Option<WeakEntity<SoloDiffView>>,
    _capability_subscription: Option<Subscription>,
}

pub struct SoloDiffGitToolbar {
    solo_diff: Option<WeakEntity<SoloDiffView>>,
}

impl SoloDiffStyleToolbar {
    pub fn new(_: &mut Context<Self>) -> Self {
        Self {
            solo_diff: None,
            _capability_subscription: None,
        }
    }

    fn solo_diff(&self) -> Option<Entity<SoloDiffView>> {
        self.solo_diff.as_ref()?.upgrade()
    }

    fn with_current_diff(
        &self,
        expected: &WeakEntity<SoloDiffView>,
        cx: &mut Context<Self>,
        callback: impl FnOnce(&mut SoloDiffView, &mut Context<SoloDiffView>),
    ) {
        if self.solo_diff.as_ref() == Some(expected)
            && let Some(solo_diff) = expected.upgrade()
            && solo_diff.read(cx).is_selected(solo_diff.entity_id(), cx)
        {
            solo_diff.update(cx, callback);
        }
    }

    fn toggle_showing_full_file(
        &self,
        expected: &WeakEntity<SoloDiffView>,
        cx: &mut Context<Self>,
    ) {
        self.with_current_diff(expected, cx, |solo_diff, cx| {
            if solo_diff.showing_full_file
                || !SoloDiffView::hunk_ranges(&solo_diff.buffer, &solo_diff.diff, cx).is_empty()
            {
                solo_diff.set_showing_full_file(!solo_diff.showing_full_file, cx);
            }
        });
    }
}

impl EventEmitter<ToolbarItemEvent> for SoloDiffStyleToolbar {}

impl ToolbarItemView for SoloDiffStyleToolbar {
    fn set_active_pane_item(
        &mut self,
        active_pane_item: Option<&dyn ItemHandle>,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) -> ToolbarItemLocation {
        let solo_diff = active_pane_item.and_then(|item| item.act_as::<SoloDiffView>(cx));
        self._capability_subscription = solo_diff.as_ref().map(|view| {
            let editor = view.read(cx).editor.clone();
            Subscription::join(
                cx.observe(view, |_, _, cx| cx.notify()),
                cx.subscribe(&editor, |_, _, event, cx| {
                    if matches!(event, EditorEvent::CapabilityChanged) {
                        cx.notify();
                    }
                }),
            )
        });
        self.solo_diff = solo_diff.map(|entity| entity.downgrade());
        if self.solo_diff.is_some() {
            ToolbarItemLocation::PrimaryLeft
        } else {
            ToolbarItemLocation::Hidden
        }
    }
}

impl Render for SoloDiffStyleToolbar {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let Some(solo_diff) = self.solo_diff() else {
            return Empty.into_any_element();
        };

        let view = solo_diff.read(cx);
        let full = view.showing_full_file;
        let can_toggle_context = full
            || view
                .diff
                .read(cx)
                .snapshot(cx)
                .hunks(view.buffer.read(cx))
                .next()
                .is_some();
        let context_view = solo_diff.downgrade();
        let (can_go_previous, can_go_next) = view.editor.read(cx).diff_hunk_navigation(cx);
        let editor_focus = view.focus_handle(cx);
        let editor = view.editor.read(cx).rhs_editor().clone();
        let locked = editor.read(cx).read_only(cx);
        let immutable = editor.read(cx).buffer().read(cx).read_only();
        let path = view.source_project_path(cx);
        let previous = solo_diff.downgrade();
        let next = solo_diff.downgrade();
        let style = toolbar::style(cx);
        let source = solo_diff.downgrade();
        let lock_view = solo_diff.downgrade();
        h_flex()
            .id(("solo-diff-style-item", solo_diff.entity_id()))
            .gap(toolbar::button_gap())
            .child(
                diff_action_button(
                    "up",
                    "Previous Difference",
                    !can_go_previous,
                    &GoToPreviousHunk,
                    &editor_focus,
                    cx,
                )
                .on_click(cx.listener(move |this, _, window, cx| {
                    this.with_current_diff(&previous, cx, |view, cx| {
                        view.dispatch_action(&GoToPreviousHunk, window, cx);
                    });
                })),
            )
            .child(
                diff_action_button(
                    "down",
                    "Next Difference",
                    !can_go_next,
                    &GoToHunk,
                    &editor_focus,
                    cx,
                )
                .on_click(cx.listener(move |this, _, window, cx| {
                    this.with_current_diff(&next, cx, |view, cx| {
                        view.dispatch_action(&GoToHunk, window, cx);
                    });
                })),
            )
            .child(style.group_separator())
            .child(
                diff_tool_button("edit", "Jump to Source", path.is_none(), cx).on_click(
                    cx.listener(move |this, _, window, cx| {
                        this.with_current_diff(&source, cx, |view, cx| {
                            view.jump_to_source(window, cx)
                        });
                    }),
                ),
            )
            .child(
                Label::new("1 file")
                    .size(LabelSize::Small)
                    .color(Color::Muted),
            )
            .child(style.group_separator())
            .child(
                toolbar::icon_button("solo-diff-toggle-excerpts")
                    .child(
                        Icon::new(if full {
                            IconName::ChevronDownUp
                        } else {
                            IconName::ChevronUpDown
                        })
                        .size(IconSize::Custom(toolbar::icon_size())),
                    )
                    .debug_selector(|| "solo-diff-toggle-excerpts".into())
                    .disabled(!can_toggle_context)
                    .toggle_state(full)
                    .when(can_toggle_context, |button| button.tab_index(0isize))
                    .aria_label(if full {
                        "Collapse Unchanged Fragments"
                    } else {
                        "Expand Unchanged Fragments"
                    })
                    .tooltip(Tooltip::text(if full {
                        "Collapse Unchanged Fragments"
                    } else {
                        "Expand Unchanged Fragments"
                    }))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.toggle_showing_full_file(&context_view, cx)
                    })),
            )
            .children(diff_read_only_button(locked, immutable, cx).map(|button| {
                button.on_click(cx.listener(move |this, _, _, cx| {
                    this.with_current_diff(&lock_view, cx, |_, cx| {
                        editor.update(cx, |editor, cx| {
                            if !editor.buffer().read(cx).read_only() {
                                editor.set_read_only(!editor.read_only(cx));
                                cx.notify();
                            }
                        });
                        cx.notify();
                    });
                }))
            }))
            .into_any_element()
    }
}

impl SoloDiffGitToolbar {
    pub fn new(_: &mut Context<Self>) -> Self {
        Self { solo_diff: None }
    }

    fn solo_diff(&self) -> Option<Entity<SoloDiffView>> {
        self.solo_diff.as_ref()?.upgrade()
    }

    fn with_current_diff(
        &self,
        expected: &WeakEntity<SoloDiffView>,
        cx: &mut Context<Self>,
        callback: impl FnOnce(&mut SoloDiffView, &mut Context<SoloDiffView>),
    ) {
        if self.solo_diff.as_ref() == Some(expected)
            && let Some(solo_diff) = expected.upgrade()
            && solo_diff.read(cx).is_selected(solo_diff.entity_id(), cx)
        {
            solo_diff.update(cx, callback);
        }
    }
}

impl EventEmitter<ToolbarItemEvent> for SoloDiffGitToolbar {}

impl ToolbarItemView for SoloDiffGitToolbar {
    fn set_active_pane_item(
        &mut self,
        active_pane_item: Option<&dyn ItemHandle>,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) -> ToolbarItemLocation {
        self.solo_diff = active_pane_item
            .and_then(|item| item.act_as::<SoloDiffView>(cx))
            .map(|entity| entity.downgrade());
        if self.solo_diff.is_some() {
            ToolbarItemLocation::PrimaryRight
        } else {
            ToolbarItemLocation::Hidden
        }
    }
}

struct SoloDiffButtonStates {
    stage: bool,
    unstage: bool,
    restore: bool,
    selection: bool,
    stage_file: bool,
    unstage_file: bool,
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::TestAppContext;
    use multi_buffer::MultiBufferRow;

    #[gpui::test]
    fn test_changes_only_multibuffer_has_one_buffer_and_expand_controls(cx: &mut TestAppContext) {
        let base_text = (0..20)
            .map(|line| format!("line {line}"))
            .collect::<Vec<_>>()
            .join("\n");
        let current_text = base_text.replace("line 10", "changed line 10");
        let buffer = cx.new(|cx| Buffer::local(current_text, cx));
        let diff = cx.new(|cx| {
            buffer_diff::BufferDiff::new_with_base_text(
                &base_text,
                &buffer.read(cx).text_snapshot(),
                cx,
            )
        });
        let multibuffer = cx.new(|cx| SoloDiffView::build_multibuffer(buffer, diff, false, cx));

        let (is_singleton, buffer_count, has_expand_controls) =
            multibuffer.update(cx, |multibuffer, cx| {
                (
                    multibuffer.is_singleton(),
                    multibuffer.snapshot(cx).all_buffer_ids().count(),
                    multibuffer
                        .snapshot(cx)
                        .row_infos(MultiBufferRow(0))
                        .any(|row| row.expand_info.is_some()),
                )
            });

        assert!(!is_singleton);
        assert_eq!(buffer_count, 1);
        assert!(has_expand_controls);
    }
}

impl Render for SoloDiffGitToolbar {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let Some(solo_diff) = self.solo_diff() else {
            return gpui::Empty.into_any_element();
        };

        let view = solo_diff.read(cx);
        let states = view.button_states(cx);
        let count = view
            .diff
            .read(cx)
            .snapshot(cx)
            .hunks(view.buffer.read(cx))
            .count();
        let count_label = if count == 1 {
            "1 difference".to_owned()
        } else {
            format!("{count} differences")
        };
        let expected = solo_diff.downgrade();
        let toolbar = cx.weak_entity();
        let workspace = view.workspace.clone();
        h_flex()
            .id(("solo-diff-git-item", solo_diff.entity_id()))
            .gap_2()
            .flex_none()
            .child(Label::new(count_label).size(LabelSize::Small))
            .child(DiffStyleControls::new(view.editor.clone()))
            .child(
                PopoverMenu::new("diff-settings")
                    .trigger_with_tooltip(
                        diff_tool_button("settings", "Diff Settings and Git Actions", false, cx)
                            .debug_selector(|| "solo-diff-settings".into()),
                        Tooltip::text("Diff Settings and Git Actions"),
                    )
                    .anchor(gpui::Anchor::TopRight)
                    .menu(move |window, cx| {
                        let toolbar = toolbar.clone();
                        let expected = expected.clone();
                        let workspace = workspace.clone();
                        let align_changes = EditorSettings::get_global(cx).file_diff.align_changes;
                        let line_numbers = expected.upgrade().and_then(|view| {
                            let view = view.read(cx);
                            view.display_options_available(cx)
                                .then(|| view.line_numbers.visible(cx))
                        });
                        let soft_wrap = expected.upgrade().and_then(|view| {
                            let view = view.read(cx);
                            let editor = view.editor.read(cx);
                            (view.display_options_available(cx)
                                && editor.can_toggle_diff_soft_wrap(cx))
                            .then(|| editor.soft_wrap_enabled(cx))
                        });
                        let override_setting = expected
                            .upgrade()
                            .and_then(|view| view.read(cx).editor.read(cx).whitespace_override(cx));
                        let highlight_mode = expected
                            .upgrade()
                            .map(|view| view.read(cx).editor.read(cx).diff_highlight_mode(cx))
                            .unwrap_or_default();
                        Some(ContextMenu::build(window, cx, move |menu, _, _| {
                            let action = |action: Box<dyn Action>| {
                                let toolbar = toolbar.clone();
                                let expected = expected.clone();
                                move |window: &mut Window, cx: &mut App| {
                                    toolbar
                                        .update(cx, |bar, cx| {
                                            bar.with_current_diff(&expected, cx, |view, cx| {
                                                view.dispatch_action(action.as_ref(), window, cx);
                                            });
                                        })
                                        .ok();
                                }
                            };
                            let stage = toolbar.clone();
                            let unstage = toolbar.clone();
                            let stage_target = expected.clone();
                            let unstage_target = expected.clone();
                            let numbers_toolbar = toolbar.clone();
                            let numbers_target = expected.clone();
                            let toggle_numbers = move |_: &mut Window, cx: &mut App| {
                                numbers_toolbar
                                    .update(cx, |toolbar, cx| {
                                        toolbar.with_current_diff(
                                            &numbers_target,
                                            cx,
                                            |view, cx| {
                                                view.toggle_line_numbers(cx);
                                            },
                                        );
                                    })
                                    .ok();
                            };
                            let whitespace_toolbar = toolbar.clone();
                            let whitespace_target = expected.clone();
                            let menu = diff_whitespace_entries(
                                menu,
                                line_numbers.is_some(),
                                override_setting,
                                move |setting, cx| {
                                    whitespace_toolbar
                                        .update(cx, |toolbar, cx| {
                                            toolbar.with_current_diff(
                                                &whitespace_target,
                                                cx,
                                                |view, cx| {
                                                    view.set_whitespace(setting, cx);
                                                },
                                            );
                                        })
                                        .ok();
                                },
                            );
                            let highlight_toolbar = toolbar.clone();
                            let highlight_target = expected.clone();
                            let menu = diff_highlight_entries(
                                menu,
                                line_numbers.is_some(),
                                highlight_mode,
                                move |mode, cx| {
                                    highlight_toolbar
                                        .update(cx, |toolbar, cx| {
                                            toolbar.with_current_diff(
                                                &highlight_target,
                                                cx,
                                                |view, cx| {
                                                    if view.display_options_available(cx) {
                                                        view.editor.update(cx, |editor, cx| {
                                                            editor.set_diff_highlight_mode(mode, cx)
                                                        });
                                                    }
                                                },
                                            );
                                        })
                                        .ok();
                                },
                            );
                            let wrap_toolbar = toolbar.clone();
                            let wrap_target = expected.clone();
                            menu.toggleable_entry_disabled_when(
                                "Toggle Soft Wraps",
                                soft_wrap.unwrap_or(false),
                                soft_wrap.is_none(),
                                IconPosition::Start,
                                Some(Box::new(ToggleSoftWrap)),
                                move |_, cx| {
                                    wrap_toolbar
                                        .update(cx, |toolbar, cx| {
                                            toolbar.with_current_diff(
                                                &wrap_target,
                                                cx,
                                                |view, cx| {
                                                    view.toggle_soft_wrap(cx);
                                                },
                                            );
                                        })
                                        .ok();
                                },
                            )
                            .toggleable_entry_disabled_when(
                                "Show Line Numbers",
                                line_numbers.unwrap_or(false),
                                line_numbers.is_none(),
                                IconPosition::Start,
                                None,
                                toggle_numbers,
                            )
                            .toggleable_entry(
                                "Align Changes",
                                align_changes,
                                IconPosition::Start,
                                None,
                                move |_, cx| {
                                    if let Some(workspace) = workspace.upgrade() {
                                        let fs = workspace.read(cx).app_state().fs.clone();
                                        settings::update_settings_file(
                                            fs,
                                            cx,
                                            move |settings, _| {
                                                settings
                                                    .git
                                                    .get_or_insert_default()
                                                    .file_diff
                                                    .get_or_insert_default()
                                                    .align_changes = Some(!align_changes);
                                            },
                                        );
                                    }
                                },
                            )
                            .entry(
                                "Diff View Settings…",
                                None,
                                action(Box::new(zed_actions::OpenSettingsAt {
                                    path: "diff_view_style".into(),
                                    target: None,
                                })),
                            )
                            .separator()
                            .when(states.selection, |menu| {
                                menu.entry("Toggle Staged", None, action(Box::new(ToggleStaged)))
                            })
                            .when(!states.selection && states.stage, |menu| {
                                menu.entry(
                                    "Stage and Go to Next Change",
                                    None,
                                    action(Box::new(StageAndNext)),
                                )
                            })
                            .when(!states.selection && states.unstage, |menu| {
                                menu.entry(
                                    "Unstage and Go to Next Change",
                                    None,
                                    action(Box::new(UnstageAndNext)),
                                )
                            })
                            .when(states.restore, |menu| {
                                menu.entry(
                                    "Restore Selected Change",
                                    None,
                                    action(Box::new(Restore)),
                                )
                            })
                            .when(states.stage_file, |menu| {
                                menu.entry("Stage File", None, move |window, cx| {
                                    stage
                                        .update(cx, |bar, cx| {
                                            bar.with_current_diff(&stage_target, cx, |view, cx| {
                                                view.change_file_stage(true, window, cx);
                                            });
                                        })
                                        .ok();
                                })
                            })
                            .when(states.unstage_file, |menu| {
                                menu.entry("Unstage File", None, move |window, cx| {
                                    unstage
                                        .update(cx, |bar, cx| {
                                            bar.with_current_diff(
                                                &unstage_target,
                                                cx,
                                                |view, cx| {
                                                    view.change_file_stage(false, window, cx);
                                                },
                                            );
                                        })
                                        .ok();
                                })
                            })
                            .separator()
                            .entry(
                                "Commit…",
                                None,
                                action(Box::new(Commit)),
                            )
                        }))
                    }),
            )
            .into_any_element()
    }
}
