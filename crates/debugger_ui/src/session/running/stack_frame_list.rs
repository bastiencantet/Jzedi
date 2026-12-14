use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use anyhow::{Context as _, Result, anyhow};
use dap::StackFrameId;
use dap::adapters::DebugAdapterName;
use db::kvp::KeyValueStore;
use futures::future::{AbortHandle, Abortable};
use gpui::{
    Action, AnyElement, Entity, EventEmitter, FocusHandle, Focusable, FontWeight, ListState,
    Subscription, Task, TaskExt, WeakEntity, list,
};
use util::paths::PathStyle;

use crate::{ToggleUserFrames, debugger_panel::DebugPanel};
use language::PointUtf16;
use project::debugger::breakpoint_store::ActiveStackFrame;
use project::debugger::session::{Session, SessionEvent, StackFrame, ThreadId, ThreadStatus};
use project::{ProjectItem, ProjectPath};
use ui::{Tooltip, WithScrollbar, prelude::*};
use workspace::{MultiWorkspace, Workspace, WorkspaceId};

use super::RunningState;

#[derive(Debug)]
pub enum StackFrameListEvent {
    SelectedStackFrameChanged(StackFrameId),
    BuiltEntries,
}

/// Represents the filter applied to the stack frame list
#[derive(PartialEq, Eq, Copy, Clone, Debug)]
pub(crate) enum StackFrameFilter {
    /// Show all frames
    All,
    /// Show only frames from the user's code
    OnlyUserFrames,
}

impl StackFrameFilter {
    fn from_str_or_default(s: impl AsRef<str>) -> Self {
        match s.as_ref() {
            "user" => StackFrameFilter::OnlyUserFrames,
            "all" => StackFrameFilter::All,
            _ => StackFrameFilter::All,
        }
    }
}

impl From<StackFrameFilter> for String {
    fn from(filter: StackFrameFilter) -> Self {
        match filter {
            StackFrameFilter::All => "all".to_string(),
            StackFrameFilter::OnlyUserFrames => "user".to_string(),
        }
    }
}

pub(crate) fn stack_frame_filter_key(
    adapter_name: &DebugAdapterName,
    workspace_id: WorkspaceId,
) -> String {
    let database_id: i64 = workspace_id.into();
    format!("stack-frame-list-filter-{}-{}", adapter_name.0, database_id)
}

pub struct StackFrameList {
    focus_handle: FocusHandle,
    _subscription: Subscription,
    session: Entity<Session>,
    state: WeakEntity<RunningState>,
    entries: Vec<StackFrameEntry>,
    workspace: WeakEntity<Workspace>,
    selected_ix: Option<usize>,
    opened_stack_frame_id: Option<StackFrameId>,
    list_state: ListState,
    list_filter: StackFrameFilter,
    filter_entries_indices: Vec<usize>,
    error: Option<SharedString>,
    _refresh_task: Task<()>,
    open_initial_frame: bool,
    source_navigation: Option<Arc<AbortHandle>>,
}

#[derive(Clone)]
struct SourceNavigation {
    navigation: Arc<AbortHandle>,
    snapshot: Option<usize>,
    thread_id: ThreadId,
    stack_frame_id: StackFrameId,
    origin_focus: Option<FocusHandle>,
    origin_window_active: bool,
}

impl SourceNavigation {
    fn is_current(&self, list: &WeakEntity<StackFrameList>, window: &Window, cx: &App) -> bool {
        list.read_with(cx, |list, cx| {
            (!self.origin_window_active || window.is_window_active())
                && list.is_active_debug_session(window, cx)
                && list.source_thread(cx) == Some(self.thread_id)
                && list.session.read(cx).active_snapshot_index() == self.snapshot
                && list.opened_stack_frame_id == Some(self.stack_frame_id)
                && list
                    .source_navigation
                    .as_ref()
                    .is_some_and(|active| Arc::ptr_eq(active, &self.navigation))
        })
        .unwrap_or(false)
    }
}

#[derive(Debug)]
struct RetiredStackNavigation;

impl std::fmt::Display for RetiredStackNavigation {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("The stack frame is no longer selected")
    }
}

impl std::error::Error for RetiredStackNavigation {}

#[derive(Debug, PartialEq, Eq)]
pub enum StackFrameEntry {
    Normal(dap::StackFrame),
    /// Used to indicate that the frame is artificial and is a visual label or separator
    Label(dap::StackFrame),
    Collapsed(Vec<dap::StackFrame>),
}

impl StackFrameList {
    pub fn new(
        workspace: WeakEntity<Workspace>,
        session: Entity<Session>,
        state: WeakEntity<RunningState>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let focus_handle = cx.focus_handle();

        let _subscription =
            cx.subscribe_in(&session, window, |this, _, event, window, cx| match event {
                SessionEvent::Threads => {
                    this.schedule_refresh(false, window, cx);
                }
                SessionEvent::Resumed(thread)
                    if this.session.read(cx).active_snapshot_index().is_none()
                        && thread.is_none_or(|thread| {
                            this.state
                                .read_with(cx, |state, _| state.thread_id)
                                .ok()
                                .flatten()
                                == Some(thread)
                        }) =>
                {
                    this.clear_selection(cx);
                    this.open_initial_frame = false;
                    this.schedule_refresh(false, window, cx);
                }
                SessionEvent::Stopped(Some(thread))
                    if this.session.read(cx).active_snapshot_index().is_none()
                        && this.source_thread(cx) == Some(*thread) =>
                {
                    this.reset_selection_for_thread(window, cx);
                }
                SessionEvent::Stopped(None) => this.schedule_refresh(false, window, cx),
                SessionEvent::StackTrace(thread) if this.source_thread(cx) == Some(*thread) => {
                    this.schedule_refresh(false, window, cx);
                }
                SessionEvent::HistoricSnapshotSelected => {
                    this.reset_selection_for_thread(window, cx)
                }
                _ => {}
            });

        let list_state = ListState::new(0, gpui::ListAlignment::Top, px(1000.));

        let list_filter = workspace
            .read_with(cx, |workspace, _| workspace.database_id())
            .ok()
            .flatten()
            .and_then(|database_id| {
                let key = stack_frame_filter_key(&session.read(cx).adapter(), database_id);
                KeyValueStore::global(cx)
                    .read_kvp(&key)
                    .ok()
                    .flatten()
                    .map(StackFrameFilter::from_str_or_default)
            })
            .unwrap_or(StackFrameFilter::All);

        let mut this = Self {
            session,
            workspace,
            focus_handle,
            state,
            _subscription,
            entries: Default::default(),
            filter_entries_indices: Vec::default(),
            error: None,
            selected_ix: None,
            opened_stack_frame_id: None,
            list_filter,
            list_state,
            _refresh_task: Task::ready(()),
            open_initial_frame: true,
            source_navigation: None,
        };
        this.schedule_refresh(true, window, cx);
        this
    }

    #[cfg(test)]
    pub(crate) fn entries(&self) -> &Vec<StackFrameEntry> {
        &self.entries
    }

    #[cfg(test)]
    pub(crate) fn flatten_entries(
        &self,
        show_collapsed: bool,
        show_labels: bool,
    ) -> Vec<dap::StackFrame> {
        self.entries
            .iter()
            .enumerate()
            .filter(|(ix, _)| {
                self.list_filter == StackFrameFilter::All
                    || self
                        .filter_entries_indices
                        .binary_search_by_key(&ix, |ix| ix)
                        .is_ok()
            })
            .flat_map(|(_, frame)| match frame {
                StackFrameEntry::Normal(frame) => vec![frame.clone()],
                StackFrameEntry::Label(frame) if show_labels => vec![frame.clone()],
                StackFrameEntry::Collapsed(frames) if show_collapsed => frames.clone(),
                _ => vec![],
            })
            .collect::<Vec<_>>()
    }

    fn stack_frames(&self, cx: &mut App) -> Result<Vec<StackFrame>> {
        if let Some(thread_id) = self.source_thread(cx) {
            self.session
                .update(cx, |this, cx| this.stack_frames(thread_id, cx))
        } else {
            Ok(Vec::default())
        }
    }

    fn source_thread(&self, cx: &App) -> Option<ThreadId> {
        let thread_id = self
            .state
            .read_with(cx, |state, _| state.thread_id)
            .ok()??;
        let session = self.session.read(cx);
        (session.active_snapshot_index().is_some()
            || (!session.is_terminated()
                && session.thread_status(thread_id) == ThreadStatus::Stopped))
            .then_some(thread_id)
    }

    #[cfg(test)]
    pub(crate) fn dap_stack_frames(&self, cx: &mut App) -> Vec<dap::StackFrame> {
        match self.list_filter {
            StackFrameFilter::All => self
                .stack_frames(cx)
                .unwrap_or_default()
                .into_iter()
                .map(|stack_frame| stack_frame.dap)
                .collect(),
            StackFrameFilter::OnlyUserFrames => self
                .filter_entries_indices
                .iter()
                .map(|ix| match &self.entries[*ix] {
                    StackFrameEntry::Label(label) => label,
                    StackFrameEntry::Collapsed(_) => panic!("Collapsed tabs should not be visible"),
                    StackFrameEntry::Normal(frame) => frame,
                })
                .cloned()
                .collect(),
        }
    }

    #[cfg(test)]
    pub(crate) fn list_filter(&self) -> StackFrameFilter {
        self.list_filter
    }

    pub fn opened_stack_frame_id(&self) -> Option<StackFrameId> {
        self.opened_stack_frame_id
    }

    fn clear_selection(&mut self, cx: &mut Context<Self>) {
        self.cancel_source_navigation();
        self.opened_stack_frame_id = None;
        self.selected_ix = None;
        self.entries.clear();
        self.filter_entries_indices.clear();
        self.list_state.reset(0);
        cx.notify();
    }

    pub(super) fn reset_selection_for_thread(
        &mut self,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.clear_selection(cx);
        self.schedule_refresh(true, window, cx);
    }

    pub(super) fn schedule_refresh(
        &mut self,
        select_first: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        const REFRESH_DEBOUNCE: Duration = Duration::from_millis(20);

        self.open_initial_frame |= select_first;
        self._refresh_task = cx.spawn_in(window, async move |this, cx| {
            let debounce = this
                .update(cx, |this, cx| {
                    let new_stack_frames = this.stack_frames(cx);
                    new_stack_frames.unwrap_or_default().is_empty() && !this.entries.is_empty()
                })
                .ok()
                .unwrap_or_default();

            if debounce {
                cx.background_executor().timer(REFRESH_DEBOUNCE).await;
            }
            this.update_in(cx, |this, window, cx| {
                this.build_entries(false, window, cx);
            })
            .ok();
        })
    }

    pub fn build_entries(
        &mut self,
        open_first_stack_frame: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.open_initial_frame |= open_first_stack_frame;
        let old_selected_frame_id = self
            .selected_ix
            .and_then(|ix| self.entries.get(ix))
            .and_then(|entry| match entry {
                StackFrameEntry::Normal(stack_frame) => Some(stack_frame.id),
                StackFrameEntry::Collapsed(_) | StackFrameEntry::Label(_) => None,
            });
        let mut entries = Vec::new();
        let mut collapsed_entries = Vec::new();
        let mut first_stack_frame = None;
        let mut first_stack_frame_with_path = None;
        let mut first_user_frame = None;
        let mut first_session_frame = None;

        let stack_frames = match self.stack_frames(cx) {
            Ok(stack_frames) => {
                self.error = None;
                stack_frames
            }
            Err(e) => {
                self.error = Some(format!("{}", e).into());
                self.entries.clear();
                self.selected_ix = None;
                self.list_state.reset(0);
                self.filter_entries_indices.clear();
                cx.emit(StackFrameListEvent::BuiltEntries);
                cx.notify();
                return;
            }
        };

        let (path_style, worktree_prefixes) = self
            .workspace
            .read_with(cx, |workspace, cx| {
                let roots = workspace
                    .visible_worktrees(cx)
                    .map(|tree| tree.read(cx).abs_path())
                    .collect::<Vec<_>>();
                (workspace.project().read(cx).path_style(cx), roots)
            })
            .unwrap_or_else(|_| (PathStyle::local(), Vec::new()));

        let session_root = self
            .session
            .read(cx)
            .worktree()
            .map(|tree| tree.read(cx).abs_path());
        let mut filter_entries_indices = Vec::default();
        for stack_frame in stack_frames.iter() {
            let path = Session::stack_frame_path(&stack_frame.dap, path_style);
            let frame_in_visible_worktree = path.as_deref().is_some_and(|path| {
                worktree_prefixes
                    .iter()
                    .any(|root| path_style.strip_prefix(path, root).is_some())
            });

            match stack_frame.dap.presentation_hint {
                Some(dap::StackFramePresentationHint::Deemphasize)
                | Some(dap::StackFramePresentationHint::Subtle) => {
                    collapsed_entries.push(stack_frame.dap.clone());
                }
                Some(dap::StackFramePresentationHint::Label) => {
                    entries.push(StackFrameEntry::Label(stack_frame.dap.clone()));
                }
                _ => {
                    let collapsed_entries = std::mem::take(&mut collapsed_entries);
                    if !collapsed_entries.is_empty() {
                        entries.push(StackFrameEntry::Collapsed(collapsed_entries.clone()));
                    }

                    first_stack_frame.get_or_insert(entries.len());

                    if let Some(path) = path.as_deref() {
                        first_stack_frame_with_path.get_or_insert(entries.len());
                        if frame_in_visible_worktree {
                            first_user_frame.get_or_insert(entries.len());
                            if session_root
                                .as_ref()
                                .is_some_and(|root| path_style.strip_prefix(path, root).is_some())
                            {
                                first_session_frame.get_or_insert(entries.len());
                            }
                        }
                    }
                    entries.push(StackFrameEntry::Normal(stack_frame.dap.clone()));
                    if frame_in_visible_worktree {
                        filter_entries_indices.push(entries.len() - 1);
                    }
                }
            }
        }

        let collapsed_entries = std::mem::take(&mut collapsed_entries);
        if !collapsed_entries.is_empty() {
            entries.push(StackFrameEntry::Collapsed(collapsed_entries));
        }
        self.entries = entries;
        self.filter_entries_indices = filter_entries_indices;

        let first = first_session_frame.or(first_user_frame).or_else(|| {
            (self.list_filter == StackFrameFilter::All)
                .then(|| first_stack_frame_with_path.or(first_stack_frame))
                .flatten()
        });
        if let Some(ix) = first.filter(|_| self.open_initial_frame) {
            self.open_initial_frame = false;
            self.selected_ix = Some(ix);
            self.activate_selected_entry(window, cx);
        } else if let Some(old_selected_frame_id) = old_selected_frame_id {
            self.selected_ix = self.entries.iter().position(|entry| match entry {
                StackFrameEntry::Normal(frame) => frame.id == old_selected_frame_id,
                StackFrameEntry::Collapsed(_) | StackFrameEntry::Label(_) => false,
            });
        } else {
            self.selected_ix = None;
        }

        match self.list_filter {
            StackFrameFilter::All => {
                self.list_state.reset(self.entries.len());
            }
            StackFrameFilter::OnlyUserFrames => {
                self.list_state.reset(self.filter_entries_indices.len());
            }
        }
        cx.emit(StackFrameListEvent::BuiltEntries);
        cx.notify();
    }

    pub fn go_to_stack_frame(
        &mut self,
        stack_frame_id: StackFrameId,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        let Some(stack_frame) = self
            .entries
            .iter()
            .flat_map(|entry| match entry {
                StackFrameEntry::Label(stack_frame) => std::slice::from_ref(stack_frame),
                StackFrameEntry::Normal(stack_frame) => std::slice::from_ref(stack_frame),
                StackFrameEntry::Collapsed(stack_frames) => stack_frames.as_slice(),
            })
            .find(|stack_frame| stack_frame.id == stack_frame_id)
            .cloned()
        else {
            return Task::ready(Err(anyhow!("No stack frame for ID")));
        };
        self.go_to_stack_frame_inner(stack_frame, window, cx)
    }

    fn go_to_stack_frame_inner(
        &mut self,
        stack_frame: dap::StackFrame,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.cancel_source_navigation();
        self.open_initial_frame = false;
        let Some(thread_id) = self.source_thread(cx) else {
            return Task::ready(Ok(()));
        };
        let snapshot = self.session.read(cx).active_snapshot_index();
        let stack_frame_id = stack_frame.id;
        self.opened_stack_frame_id = Some(stack_frame_id);
        cx.emit(StackFrameListEvent::SelectedStackFrameChanged(
            stack_frame_id,
        ));
        let path_style = self
            .workspace
            .read_with(cx, |workspace, cx| {
                workspace.project().read(cx).path_style(cx)
            })
            .unwrap_or_else(|_| PathStyle::local());
        let Some(abs_path) = Session::stack_frame_path(&stack_frame, path_style) else {
            // Adapter-owned sources still have a valid frame for scopes and stepping.
            return Task::ready(Ok(()));
        };
        let row = stack_frame.line.saturating_sub(1) as u32;
        let column = stack_frame.column.saturating_sub(1) as u32;
        let (abort, registration) = AbortHandle::new_pair();
        let navigation = Arc::new(abort);
        self.source_navigation = Some(navigation.clone());
        let target = SourceNavigation {
            navigation,
            snapshot,
            thread_id,
            origin_focus: window.focused(cx),
            origin_window_active: window.is_window_active(),
            stack_frame_id,
        };
        cx.spawn_in(window, async move |this, cx| {
            let navigation =
                Self::navigate_source(this, abs_path, target, PointUtf16::new(row, column), cx);
            Abortable::new(navigation, registration)
                .await
                .unwrap_or(Ok(()))
        })
    }

    async fn navigate_source(
        this: WeakEntity<Self>,
        abs_path: Arc<Path>,
        target: SourceNavigation,
        point: PointUtf16,
        cx: &mut gpui::AsyncWindowContext,
    ) -> Result<()> {
        if !cx.update(|window, cx| target.is_current(&this, window, cx))? {
            return Ok(());
        }
        let (workspace, session) =
            this.read_with(cx, |this, _| (this.workspace.clone(), this.session.clone()))?;
        let project = workspace.read_with(cx, |workspace, _| workspace.project().clone())?;
        let local_fs = project.read_with(cx, |project, _| {
            project.is_local().then(|| project.fs().clone())
        });
        let abs_path = if let Some(fs) = local_fs {
            fs.canonicalize(&abs_path)
                .await
                .map(Arc::<Path>::from)
                .unwrap_or(abs_path)
        } else {
            abs_path
        };
        let session_worktree = session.read_with(cx, |session, _| session.worktree());
        let (worktree, relative_path) = project
            .update(cx, |project, cx| {
                if let Some(worktree) = session_worktree {
                    let root = worktree.read(cx).abs_path();
                    if let Some(relative) = project.path_style(cx).strip_prefix(&abs_path, &root) {
                        return Task::ready(Ok((worktree, relative.into_arc())));
                    }
                }
                project.find_or_create_worktree(&abs_path, false, cx)
            })
            .await?;
        let buffer = project
            .update(cx, |project, cx| {
                project.open_buffer(
                    ProjectPath {
                        worktree_id: worktree.read(cx).id(),
                        path: relative_path,
                    },
                    cx,
                )
            })
            .await?;
        let position = buffer.read_with(cx, |buffer, _| {
            let snapshot = buffer.snapshot();
            snapshot.anchor_after(
                snapshot.clip_point_utf16(text::Unclipped(point), language::Bias::Left),
            )
        });
        if !cx.update(|window, cx| target.is_current(&this, window, cx))? {
            return Ok(());
        }
        let opened_item = workspace
            .update_in(cx, |workspace, window, cx| {
                let project_path = buffer
                    .read(cx)
                    .project_path(cx)
                    .context("Could not select a stack frame for unnamed buffer")?;
                let debug_pane = workspace
                    .project()
                    .read(cx)
                    .breakpoint_store()
                    .read(cx)
                    .active_debug_line_pane_id()
                    .and_then(|id| workspace.pane_for_entity_id(id))
                    .or_else(|| {
                        // Reuse a pane that already shows the source if none owns the debug line.
                        workspace
                            .panes()
                            .iter()
                            .find(|pane| {
                                pane.read(cx)
                                    .active_item()
                                    .and_then(|item| item.project_path(cx))
                                    .is_some_and(|path| path == project_path)
                            })
                            .cloned()
                    })
                    .map(|pane| pane.downgrade());
                let source = this.clone();
                let target = target.clone();
                anyhow::Ok(workspace.open_path_preview_with_check(
                    project_path,
                    debug_pane,
                    true,
                    true,
                    true,
                    Some(move |window: &Window, cx: &App| {
                        if target.is_current(&source, window, cx)
                            && target
                                .origin_focus
                                .as_ref()
                                .is_none_or(|focus| focus.contains_focused(window, cx))
                        {
                            Ok(())
                        } else {
                            Err(RetiredStackNavigation.into())
                        }
                    }),
                    window,
                    cx,
                ))
            })??
            .await;
        let opened_item = match opened_item {
            Err(error) if error.is::<RetiredStackNavigation>() => return Ok(()),
            result => result?,
        };

        if !cx.update(|window, cx| target.is_current(&this, window, cx))? {
            return Ok(());
        }
        workspace.update(cx, |workspace, cx| {
            let pane_id = workspace
                .pane_for(&*opened_item)
                .map(|pane| pane.entity_id());
            project.read(cx).breakpoint_store().update(cx, |store, cx| {
                if let Some(pane_id) = pane_id {
                    store.set_active_debug_pane_id(pane_id);
                }
                store.set_active_position(
                    ActiveStackFrame {
                        session_id: session.read(cx).session_id(),
                        thread_id: target.thread_id,
                        stack_frame_id: target.stack_frame_id,
                        path: abs_path,
                        position,
                    },
                    cx,
                );
            });
        })
    }

    fn is_active_debug_session(&self, window: &Window, cx: &App) -> bool {
        if window
            .root::<MultiWorkspace>()
            .flatten()
            .is_some_and(|multi| {
                multi.read(cx).workspace().entity_id() != self.workspace.entity_id()
            })
        {
            return false;
        }
        self.workspace
            .read_with(cx, |workspace, cx| {
                workspace
                    .panel::<DebugPanel>(cx)
                    .and_then(|panel| panel.read(cx).active_session())
                    .is_some_and(|active| active.read(cx).session(cx) == self.session)
            })
            .unwrap_or(false)
    }

    pub(crate) fn cancel_source_navigation(&mut self) {
        if let Some(previous) = self.source_navigation.take() {
            previous.abort();
        }
    }

    pub fn restart_stack_frame(&mut self, stack_frame_id: u64, cx: &mut Context<Self>) {
        if self.session.read(cx).active_snapshot_index().is_none()
            && self.source_thread(cx).is_some()
        {
            self.cancel_source_navigation();
            self.session.update(cx, |state, cx| {
                state.restart_stack_frame(stack_frame_id, cx)
            });
        }
    }

    fn is_current_row(
        &self,
        ix: usize,
        id: StackFrameId,
        thread: Option<ThreadId>,
        cx: &App,
    ) -> bool {
        thread.is_some()
            && self.source_thread(cx) == thread
            && matches!(self.entries.get(ix), Some(StackFrameEntry::Normal(frame)) if frame.id == id)
    }

    fn render_label_entry(
        &self,
        stack_frame: &dap::StackFrame,
        _cx: &mut Context<Self>,
    ) -> AnyElement {
        h_flex()
            .rounded_md()
            .justify_between()
            .w_full()
            .group("")
            .id(("label-stack-frame", stack_frame.id))
            .p_1()
            .on_any_mouse_down(|_, _, cx| {
                cx.stop_propagation();
            })
            .child(
                v_flex().justify_center().gap_0p5().child(
                    Label::new(stack_frame.name.clone())
                        .size(LabelSize::Small)
                        .weight(FontWeight::BOLD)
                        .truncate()
                        .color(Color::Info),
                ),
            )
            .into_any()
    }

    fn render_normal_entry(
        &self,
        ix: usize,
        stack_frame: &dap::StackFrame,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let source = stack_frame.source.clone();
        let is_selected_frame = Some(ix) == self.selected_ix;
        let rendered_thread = self.source_thread(cx);
        let rendered_id = stack_frame.id;

        let path = source.and_then(|s| s.path.or(s.name));
        let formatted_path = path.map(|path| format!("{}:{}", path, stack_frame.line,));
        let formatted_path = formatted_path.map(|path| {
            Label::new(path)
                .size(LabelSize::XSmall)
                .line_height_style(LineHeightStyle::UiLabel)
                .truncate()
                .color(Color::Muted)
        });

        let supports_frame_restart = self
            .session
            .read(cx)
            .capabilities()
            .supports_restart_frame
            .unwrap_or_default();

        let should_deemphasize = matches!(
            stack_frame.presentation_hint,
            Some(
                dap::StackFramePresentationHint::Subtle
                    | dap::StackFramePresentationHint::Deemphasize
            )
        );
        h_flex()
            .rounded_md()
            .justify_between()
            .w_full()
            .group("")
            .id(("stack-frame", stack_frame.id))
            .p_1()
            .when(is_selected_frame, |this| {
                this.bg(cx.theme().colors().element_hover)
            })
            .on_any_mouse_down(|_, _, cx| {
                cx.stop_propagation();
            })
            .on_click(cx.listener(move |this, _, window, cx| {
                if this.is_current_row(ix, rendered_id, rendered_thread, cx) {
                    this.selected_ix = Some(ix);
                    this.activate_selected_entry(window, cx);
                }
            }))
            .hover(|style| style.bg(cx.theme().colors().element_hover).cursor_pointer())
            .overflow_x_scroll()
            .child(
                v_flex()
                    .gap_0p5()
                    .child(
                        Label::new(stack_frame.name.clone())
                            .size(LabelSize::Small)
                            .truncate()
                            .when(should_deemphasize, |this| this.color(Color::Muted)),
                    )
                    .children(formatted_path),
            )
            .when(
                supports_frame_restart && stack_frame.can_restart.unwrap_or(true),
                |this| {
                    this.child(
                        h_flex()
                            .id(("restart-stack-frame", stack_frame.id))
                            .visible_on_hover("")
                            .absolute()
                            .right_2()
                            .overflow_hidden()
                            .rounded_md()
                            .border_1()
                            .border_color(cx.theme().colors().element_selected)
                            .bg(cx.theme().colors().element_background)
                            .hover(|style| {
                                style
                                    .bg(cx.theme().colors().ghost_element_hover)
                                    .cursor_pointer()
                            })
                            .child(
                                IconButton::new(
                                    ("restart-stack-frame", stack_frame.id),
                                    IconName::RotateCcw,
                                )
                                .icon_size(IconSize::Small)
                                .on_click(cx.listener({
                                    move |this, _, _window, cx| {
                                        if this.is_current_row(ix, rendered_id, rendered_thread, cx)
                                        {
                                            this.restart_stack_frame(rendered_id, cx);
                                        }
                                    }
                                }))
                                .tooltip(move |window, cx| {
                                    Tooltip::text("Restart Stack Frame")(window, cx)
                                }),
                            ),
                    )
                },
            )
            .into_any()
    }

    pub(crate) fn expand_collapsed_entry(&mut self, ix: usize, cx: &mut Context<Self>) {
        let Some(StackFrameEntry::Collapsed(stack_frames)) = self.entries.get_mut(ix) else {
            return;
        };
        let entries = std::mem::take(stack_frames)
            .into_iter()
            .map(StackFrameEntry::Normal);
        // HERE
        let entries_len = entries.len();
        self.entries.splice(ix..ix + 1, entries);
        let (Ok(filtered_indices_start) | Err(filtered_indices_start)) =
            self.filter_entries_indices.binary_search(&ix);

        for idx in &mut self.filter_entries_indices[filtered_indices_start..] {
            *idx += entries_len - 1;
        }

        self.selected_ix = Some(ix);
        self.list_state.reset(self.entries.len());
        cx.emit(StackFrameListEvent::BuiltEntries);
        cx.notify();
    }

    fn render_collapsed_entry(
        &self,
        ix: usize,
        stack_frames: &Vec<dap::StackFrame>,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let first_stack_frame = &stack_frames[0];
        let rendered_id = first_stack_frame.id;
        let rendered_thread = self.source_thread(cx);
        let is_selected = Some(ix) == self.selected_ix;

        h_flex()
            .rounded_md()
            .justify_between()
            .w_full()
            .group("")
            .id(("stack-frame", first_stack_frame.id))
            .p_1()
            .when(is_selected, |this| {
                this.bg(cx.theme().colors().element_hover)
            })
            .on_any_mouse_down(|_, _, cx| {
                cx.stop_propagation();
            })
            .on_click(cx.listener(move |this, _, window, cx| {
                if rendered_thread.is_some()
                    && this.source_thread(cx) == rendered_thread
                    && matches!(this.entries.get(ix), Some(StackFrameEntry::Collapsed(frames))
                        if frames.first().is_some_and(|frame| frame.id == rendered_id))
                {
                    this.selected_ix = Some(ix);
                    this.activate_selected_entry(window, cx);
                }
            }))
            .hover(|style| style.bg(cx.theme().colors().element_hover).cursor_pointer())
            .child(
                v_flex()
                    .text_ui_sm(cx)
                    .truncate()
                    .text_color(cx.theme().colors().text_muted)
                    .child(format!(
                        "Show {} more{}",
                        stack_frames.len(),
                        first_stack_frame
                            .source
                            .as_ref()
                            .and_then(|source| source.origin.as_ref())
                            .map_or(String::new(), |origin| format!(": {}", origin))
                    )),
            )
            .into_any()
    }

    fn render_entry(&self, ix: usize, cx: &mut Context<Self>) -> AnyElement {
        let ix = match self.list_filter {
            StackFrameFilter::All => ix,
            StackFrameFilter::OnlyUserFrames => self.filter_entries_indices[ix],
        };

        match &self.entries[ix] {
            StackFrameEntry::Label(stack_frame) => self.render_label_entry(stack_frame, cx),
            StackFrameEntry::Normal(stack_frame) => self.render_normal_entry(ix, stack_frame, cx),
            StackFrameEntry::Collapsed(stack_frames) => {
                self.render_collapsed_entry(ix, stack_frames, cx)
            }
        }
    }

    fn selectable_rows(&self) -> impl DoubleEndedIterator<Item = (usize, usize)> + '_ {
        let count = match self.list_filter {
            StackFrameFilter::All => self.entries.len(),
            StackFrameFilter::OnlyUserFrames => self.filter_entries_indices.len(),
        };
        (0..count).filter_map(|row| {
            let ix = match self.list_filter {
                StackFrameFilter::All => row,
                StackFrameFilter::OnlyUserFrames => self.filter_entries_indices[row],
            };
            (!matches!(self.entries.get(ix), None | Some(StackFrameEntry::Label(_))))
                .then_some((row, ix))
        })
    }

    fn select_row(&mut self, target: Option<(usize, usize)>, cx: &mut Context<Self>) {
        if self.selected_ix != target.map(|(_, ix)| ix) {
            self.cancel_source_navigation();
            self.open_initial_frame = false;
        }
        self.selected_ix = target.map(|(row, ix)| {
            self.list_state.scroll_to_reveal_item(row);
            ix
        });
        cx.notify();
    }

    fn select_next(&mut self, _: &menu::SelectNext, _window: &mut Window, cx: &mut Context<Self>) {
        let target = self
            .selectable_rows()
            .find(|&(_, ix)| self.selected_ix.is_none_or(|current| ix > current))
            .or_else(|| self.selectable_rows().next());
        self.select_row(target, cx);
    }

    fn select_previous(
        &mut self,
        _: &menu::SelectPrevious,
        _window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let target = self
            .selectable_rows()
            .rev()
            .find(|&(_, ix)| self.selected_ix.is_none_or(|current| ix < current))
            .or_else(|| self.selectable_rows().next_back());
        self.select_row(target, cx);
    }

    fn select_first(
        &mut self,
        _: &menu::SelectFirst,
        _window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let target = self.selectable_rows().next();
        self.select_row(target, cx);
    }

    fn select_last(&mut self, _: &menu::SelectLast, _window: &mut Window, cx: &mut Context<Self>) {
        let target = self.selectable_rows().next_back();
        self.select_row(target, cx);
    }

    fn activate_selected_entry(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(ix) = self.selected_ix else {
            return;
        };
        let Some(entry) = self.entries.get_mut(ix) else {
            return;
        };
        match entry {
            StackFrameEntry::Normal(stack_frame) => {
                let stack_frame = stack_frame.clone();
                self.go_to_stack_frame_inner(stack_frame, window, cx)
                    .detach_and_log_err(cx)
            }
            StackFrameEntry::Label(_) => {
                return;
            }
            StackFrameEntry::Collapsed(_) => self.expand_collapsed_entry(ix, cx),
        }
        cx.notify();
    }

    fn confirm(&mut self, _: &menu::Confirm, window: &mut Window, cx: &mut Context<Self>) {
        self.activate_selected_entry(window, cx);
    }

    pub(crate) fn toggle_frame_filter(
        &mut self,
        thread_status: Option<ThreadStatus>,
        cx: &mut Context<Self>,
    ) {
        self.list_filter = match self.list_filter {
            StackFrameFilter::All => StackFrameFilter::OnlyUserFrames,
            StackFrameFilter::OnlyUserFrames => StackFrameFilter::All,
        };

        if let Some(database_id) = self
            .workspace
            .read_with(cx, |workspace, _| workspace.database_id())
            .ok()
            .flatten()
        {
            let key = stack_frame_filter_key(&self.session.read(cx).adapter(), database_id);
            let kvp = KeyValueStore::global(cx);
            let filter: String = self.list_filter.into();
            cx.background_spawn(async move { kvp.write_kvp(key, filter).await })
                .detach();
        }

        if let Some(ThreadStatus::Stopped) = thread_status {
            match self.list_filter {
                StackFrameFilter::All => {
                    self.list_state.reset(self.entries.len());
                }
                StackFrameFilter::OnlyUserFrames => {
                    self.list_state.reset(self.filter_entries_indices.len());
                    if !self
                        .selected_ix
                        .map(|ix| self.filter_entries_indices.contains(&ix))
                        .unwrap_or_default()
                    {
                        self.selected_ix = None;
                    }
                }
            }

            if let Some(ix) = self.selected_ix {
                let scroll_to = match self.list_filter {
                    StackFrameFilter::All => ix,
                    StackFrameFilter::OnlyUserFrames => self
                        .filter_entries_indices
                        .binary_search_by_key(&ix, |ix| *ix)
                        .expect("This index will always exist"),
                };
                self.list_state.scroll_to_reveal_item(scroll_to);
            }

            cx.emit(StackFrameListEvent::BuiltEntries);
            cx.notify();
        }
    }

    fn render_list(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        div().p_1().size_full().child(
            list(
                self.list_state.clone(),
                cx.processor(|this, ix, _window, cx| this.render_entry(ix, cx)),
            )
            .size_full(),
        )
    }

    pub(crate) fn render_control_strip(&self) -> AnyElement {
        let tooltip_title = match self.list_filter {
            StackFrameFilter::All => "Show stack frames from your project",
            StackFrameFilter::OnlyUserFrames => "Show all stack frames",
        };

        h_flex()
            .child(
                IconButton::new(
                    "filter-by-visible-worktree-stack-frame-list",
                    IconName::Filter,
                )
                .tooltip(move |_window, cx| {
                    Tooltip::for_action(tooltip_title, &ToggleUserFrames, cx)
                })
                .toggle_state(self.list_filter == StackFrameFilter::OnlyUserFrames)
                .icon_size(IconSize::Small)
                .on_click(|_, window, cx| {
                    window.dispatch_action(ToggleUserFrames.boxed_clone(), cx)
                }),
            )
            .into_any_element()
    }
}

impl Render for StackFrameList {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        div()
            .track_focus(&self.focus_handle)
            .size_full()
            .on_action(cx.listener(Self::select_next))
            .on_action(cx.listener(Self::select_previous))
            .on_action(cx.listener(Self::select_first))
            .on_action(cx.listener(Self::select_last))
            .on_action(cx.listener(Self::confirm))
            .when_some(self.error.clone(), |el, error| {
                el.child(
                    h_flex()
                        .bg(cx.theme().status().warning_background)
                        .border_b_1()
                        .border_color(cx.theme().status().warning_border)
                        .pl_1()
                        .child(Icon::new(IconName::Warning).color(Color::Warning))
                        .gap_2()
                        .child(
                            Label::new(error)
                                .size(LabelSize::Small)
                                .color(Color::Warning),
                        ),
                )
            })
            .child(self.render_list(window, cx))
            .vertical_scrollbar_for(&self.list_state, window, cx)
    }
}

impl Focusable for StackFrameList {
    fn focus_handle(&self, _: &gpui::App) -> gpui::FocusHandle {
        self.focus_handle.clone()
    }
}

impl EventEmitter<StackFrameListEvent> for StackFrameList {}
