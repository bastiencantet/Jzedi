use crate::git_panel::GitStatusEntry;
use anyhow::{Context as _, Result};
use buffer_diff::DiffHunkSecondaryStatus;
use editor::{
    DiffStyleControls, Direction, Editor, EditorEvent, EditorSettings, SplittableEditor,
    ToggleSplitDiff,
    actions::{GoToHunk, GoToPreviousHunk},
};
use git::{
    Commit, Restore, StageAndNext, ToggleStaged, UnstageAndNext, repository::RepoPath,
    status::StageStatus,
};
use gpui::{
    Action, App, AppContext as _, Context, Empty, Entity, EventEmitter, FocusHandle, Focusable,
    IntoElement, Render, Subscription, Task, WeakEntity, Window,
};
use language::{Anchor, Buffer, Location, OffsetRangeExt as _, Point};
use multi_buffer::{MultiBuffer, PathKey, excerpt_context_lines};
use project::{
    Project,
    git_store::{Repository, RepositoryId},
};
use settings::{Settings, SettingsStore};
use std::{
    any::{Any, TypeId},
    ops::Range,
    sync::Arc,
};
use ui::{
    ButtonLike, ContextMenu, IconPosition, PopoverMenu, Tooltip, islands::toolbar, prelude::*,
};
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
    workspace: WeakEntity<Workspace>,
    showing_full_file: bool,
    _settings_subscription: Subscription,
    _view_subscriptions: [Subscription; 3],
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
            cx.observe(&repository, |_, _, cx| cx.notify()),
            cx.observe(&diff, |_, _, cx| cx.notify()),
        ];
        Self {
            repository,
            repository_id,
            repo_path,
            buffer,
            diff,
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
            editor.remove_excerpts_for_path(path.clone(), cx);
            editor.update_excerpts_for_path(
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

    fn matches(&self, repository: &Entity<Repository>, repo_path: &RepoPath, cx: &App) -> bool {
        self.repository_id == repository.read(cx).id && &self.repo_path == repo_path
    }

    fn button_states(&self, cx: &App) -> SoloDiffButtonStates {
        let editor = self.editor.read(cx).rhs_editor().read(cx);
        let multibuffer = editor.buffer().read(cx);
        let snapshot = multibuffer.snapshot(cx);
        let prev_next = snapshot.diff_hunks().next().is_some();
        let mut selection = true;

        let mut ranges = editor
            .selections
            .disjoint_anchor_ranges()
            .collect::<Vec<_>>();
        if !ranges.iter().any(|range| range.start != range.end) {
            selection = false;
            let anchor = editor.selections.newest_anchor().head();
            if let Some((_, excerpt_range)) = snapshot.excerpt_containing(anchor..anchor)
                && let Some(range) = snapshot
                    .anchor_in_buffer(excerpt_range.context.start)
                    .zip(snapshot.anchor_in_buffer(excerpt_range.context.end))
                    .map(|(start, end)| start..end)
            {
                ranges = vec![range];
            } else {
                ranges = Vec::new();
            }
        }

        let mut stage = false;
        let mut unstage = false;
        for hunk in editor.diff_hunks_in_ranges(&ranges, &snapshot) {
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
            prev_next,
            selection,
            stage_file: stage_status.has_unstaged(),
            unstage_file: stage_status.has_staged(),
        }
    }

    fn dispatch_action(&self, action: &dyn Action, window: &mut Window, cx: &mut App) {
        self.focus_handle(cx).focus(window, cx);
        let action = action.boxed_clone();
        cx.defer(move |cx| {
            cx.dispatch_action(action.as_ref());
        });
    }

    pub(crate) fn jump_to_source(&self, window: &mut Window, cx: &mut App) {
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
        } else if let Some(path) = self
            .repository
            .read(cx)
            .repo_path_to_project_path(&self.repo_path, cx)
        {
            self.workspace
                .update(cx, |workspace, cx| {
                    workspace.open_path(path, None, true, window, cx)
                })
                .map(|task| task.detach_and_notify_err(self.workspace.clone(), window, cx))
                .ok();
        }
    }

    fn change_file_stage(&self, stage: bool, window: &mut Window, cx: &mut Context<Self>) {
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

fn diff_tool_button(name: &'static str, label: &'static str, cx: &App) -> ButtonLike {
    let folder = if name == "settings" {
        "jzedi_changes"
    } else {
        "jzedi_diff"
    };
    ui::islands::toolbar::icon_button(name)
        .aria_label(label)
        .tab_index(0isize)
        .child(ui::islands::toolbar::icon(name, folder, cx))
        .when(name != "settings", |button| {
            button.tooltip(Tooltip::text(label))
        })
}

impl Render for SoloDiffView {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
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
        let ratio = editor.split_ratio(cx);
        let locked = editor.rhs_editor().read(cx).read_only(cx);
        let colors = cx.theme().colors();
        let style = toolbar::style(cx);
        let heading = h_flex()
            .h(style.row_height)
            .flex_none()
            .w_full()
            .overflow_hidden()
            .bg(colors.editor_background)
            .border_b_1()
            .border_color(colors.border_variant)
            .child(
                h_flex()
                    .min_w_0()
                    .px(style.horizontal_padding)
                    .gap(style.group_gap)
                    .overflow_hidden()
                    .flex_basis(gpui::DefiniteLength::Fraction(ratio.unwrap_or(1.0)))
                    .child(
                        Icon::new(IconName::Lock)
                            .size(IconSize::XSmall)
                            .color(Color::Muted),
                    )
                    .child(Label::new(base).size(LabelSize::Small))
                    .when(ratio.is_none(), |row| {
                        row.child(Label::new(format!("→ {local}")).size(LabelSize::Small))
                    })
                    .child(
                        Label::new(path)
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .truncate(),
                    ),
            )
            .when(ratio.is_some(), |row| {
                row.child(
                    h_flex()
                        .flex_1()
                        .min_w_0()
                        .px(style.horizontal_padding)
                        .gap(style.group_gap)
                        .when(locked, |row| {
                            row.child(
                                Icon::new(IconName::Lock)
                                    .size(IconSize::XSmall)
                                    .color(Color::Muted),
                            )
                        })
                        .child(Label::new(local).size(LabelSize::Small).truncate()),
                )
            });
        v_flex()
            .size_full()
            .overflow_hidden()
            .child(heading)
            .child(div().flex_1().min_h_0().w_full().child(self.editor.clone()))
    }
}

pub struct SoloDiffStyleToolbar {
    solo_diff: Option<WeakEntity<SoloDiffView>>,
}

pub struct SoloDiffGitToolbar {
    solo_diff: Option<WeakEntity<SoloDiffView>>,
}

impl SoloDiffStyleToolbar {
    pub fn new(_: &mut Context<Self>) -> Self {
        Self { solo_diff: None }
    }

    fn solo_diff(&self) -> Option<Entity<SoloDiffView>> {
        self.solo_diff.as_ref()?.upgrade()
    }

    fn toggle_showing_full_file(&mut self, cx: &mut Context<Self>) {
        if let Some(solo_diff) = self.solo_diff() {
            solo_diff.update(cx, |solo_diff, cx| {
                solo_diff.set_showing_full_file(!solo_diff.showing_full_file, cx);
            });
        }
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
        self.solo_diff = active_pane_item
            .and_then(|item| item.act_as::<SoloDiffView>(cx))
            .map(|entity| entity.downgrade());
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
        let has_changes = view.button_states(cx).prev_next;
        let editor = view.editor.read(cx).rhs_editor().clone();
        let locked = editor.read(cx).read_only(cx);
        let immutable = editor.read(cx).buffer().read(cx).read_only();
        let path = view
            .repository
            .read(cx)
            .repo_path_to_project_path(&view.repo_path, cx);
        let previous = solo_diff.clone();
        let next = solo_diff.clone();
        let style = toolbar::style(cx);
        let source = solo_diff.clone();
        h_flex()
            .gap(toolbar::button_gap())
            .child(
                diff_tool_button("up", "Previous Difference", cx)
                    .disabled(!has_changes)
                    .on_click(move |_, window, cx| {
                        previous.update(cx, |view, cx| {
                            view.dispatch_action(&GoToPreviousHunk, window, cx)
                        })
                    }),
            )
            .child(
                diff_tool_button("down", "Next Difference", cx)
                    .disabled(!has_changes)
                    .on_click(move |_, window, cx| {
                        next.update(cx, |view, cx| view.dispatch_action(&GoToHunk, window, cx))
                    }),
            )
            .child(style.group_separator())
            .child(
                diff_tool_button("edit", "Jump to Source", cx)
                    .disabled(path.is_none())
                    .on_click(move |_, window, cx| {
                        source.update(cx, |view, cx| view.jump_to_source(window, cx));
                    }),
            )
            .child(
                Label::new("1 file")
                    .size(LabelSize::Small)
                    .color(Color::Muted),
            )
            .child(style.group_separator())
            .child(
                toolbar::panel_button(
                    "solo-diff-toggle-excerpts",
                    if full {
                        IconName::ChevronDownUp
                    } else {
                        IconName::ChevronUpDown
                    },
                )
                .tab_index(0isize)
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
                .on_click(cx.listener(|this, _, _, cx| this.toggle_showing_full_file(cx))),
            )
            .child(
                diff_tool_button(
                    if locked { "locked" } else { "unlocked" },
                    if locked {
                        "Enable Editing"
                    } else {
                        "Disable Editing"
                    },
                    cx,
                )
                .disabled(immutable)
                .on_click(move |_, _, cx| {
                    editor.update(cx, |editor, cx| {
                        editor.set_read_only(!locked);
                        cx.notify();
                    });
                    solo_diff.update(cx, |_, cx| cx.notify());
                }),
            )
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

    fn dispatch_action(&self, action: &dyn Action, window: &mut Window, cx: &mut Context<Self>) {
        if let Some(solo_diff) = self.solo_diff() {
            solo_diff.update(cx, |solo_diff, cx| {
                solo_diff.dispatch_action(action, window, cx);
            });
        }
    }

    fn stage_file(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        if let Some(solo_diff) = self.solo_diff() {
            solo_diff.update(cx, |solo_diff, cx| {
                solo_diff.change_file_stage(true, window, cx);
            });
        }
    }

    fn unstage_file(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        if let Some(solo_diff) = self.solo_diff() {
            solo_diff.update(cx, |solo_diff, cx| {
                solo_diff.change_file_stage(false, window, cx);
            });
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
    prev_next: bool,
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
        let toolbar = cx.weak_entity();
        let workspace = view.workspace.clone();
        h_flex()
            .gap_2()
            .flex_none()
            .child(Label::new(count_label).size(LabelSize::Small))
            .child(DiffStyleControls::new(view.editor.clone()))
            .child(
                PopoverMenu::new("diff-settings")
                    .trigger_with_tooltip(
                        diff_tool_button("settings", "Diff Settings and Git Actions", cx),
                        Tooltip::text("Diff Settings and Git Actions"),
                    )
                    .anchor(gpui::Anchor::TopRight)
                    .menu(move |window, cx| {
                        let toolbar = toolbar.clone();
                        let workspace = workspace.clone();
                        let align_changes = EditorSettings::get_global(cx).file_diff.align_changes;
                        Some(ContextMenu::build(window, cx, move |menu, _, _| {
                            let action = |action: Box<dyn Action>| {
                                let toolbar = toolbar.clone();
                                move |window: &mut Window, cx: &mut App| {
                                    toolbar
                                        .update(cx, |bar, cx| {
                                            bar.dispatch_action(action.as_ref(), window, cx)
                                        })
                                        .ok();
                                }
                            };
                            let stage = toolbar.clone();
                            let unstage = toolbar.clone();
                            menu.entry(
                                "Toggle Soft Wraps",
                                None,
                                action(Box::new(editor::actions::ToggleSoftWrap)),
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
                                    stage.update(cx, |bar, cx| bar.stage_file(window, cx)).ok();
                                })
                            })
                            .when(states.unstage_file, |menu| {
                                menu.entry("Unstage File", None, move |window, cx| {
                                    unstage
                                        .update(cx, |bar, cx| bar.unstage_file(window, cx))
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
