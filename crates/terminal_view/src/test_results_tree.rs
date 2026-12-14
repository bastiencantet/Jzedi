use std::{
    collections::{BTreeMap, HashMap},
    ops::Range,
    path::Path,
};

use gpui::{
    App, Context, DismissEvent, EventEmitter, FocusHandle, Focusable, KeyDownEvent, Role,
    ScrollStrategy, SharedString, Task, UniformListScrollHandle, WeakEntity, Window, uniform_list,
};
use project::{Project, WorktreeId};
use ui::{
    Modal, ModalHeader, Tooltip,
    islands::{toolbar, tree},
    prelude::*,
};
use workspace::{ModalView, Workspace};

use crate::{
    RerunFailedTests, TerminalView, open_test_location,
    test_results::{TestOutcome, TestResults, TestRun},
    test_workspace_is_active,
};

#[derive(Clone, Copy, PartialEq, Eq)]
enum RowKind {
    Project,
    File,
    Suite,
    Test(usize, TestOutcome),
}

struct Row {
    kind: RowKind,
    parent: Option<usize>,
    label: SharedString,
    depth: usize,
    expanded: bool,
}

impl Row {
    fn is_group(&self) -> bool {
        !matches!(self.kind, RowKind::Test(..))
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
struct OutcomeFilter {
    passed: bool,
    failed: bool,
    skipped: bool,
}

impl OutcomeFilter {
    fn only(outcome: Option<TestOutcome>) -> Self {
        Self {
            passed: outcome.is_none_or(|outcome| outcome == TestOutcome::Passed),
            failed: outcome.is_none_or(|outcome| outcome == TestOutcome::Failed),
            skipped: outcome.is_none_or(|outcome| outcome == TestOutcome::Skipped),
        }
    }

    fn shows(self, outcome: TestOutcome) -> bool {
        match outcome {
            TestOutcome::Passed => self.passed,
            TestOutcome::Failed => self.failed,
            TestOutcome::Skipped => self.skipped,
        }
    }
}

struct ResultsTree {
    rows: Vec<Row>,
    visible: Vec<usize>,
    selection: usize,
    filter: OutcomeFilter,
}

impl ResultsTree {
    fn from_results(results: &TestResults) -> Self {
        type ModuleKey<'a> = (&'a Path, Option<&'a str>);
        let mut projects: BTreeMap<(&Path, &str), BTreeMap<ModuleKey<'_>, Vec<usize>>> =
            BTreeMap::new();
        for (index, test) in results.tests.iter().enumerate() {
            projects
                .entry((&test.root, &test.project))
                .or_default()
                .entry((&test.path, test.pool.as_deref()))
                .or_default()
                .push(index);
        }
        let mut rows = Vec::new();
        for ((root, project), files) in projects {
            let project_row = rows.len();
            let label = if project.is_empty() {
                root.to_string_lossy().into_owned()
            } else {
                format!("{project} · {}", root.display())
            };
            rows.push(Row {
                kind: RowKind::Project,
                parent: None,
                label: label.into(),
                depth: 0,
                expanded: true,
            });
            for ((path, pool), tests) in files {
                let file_row = rows.len();
                let path = path.strip_prefix(root).unwrap_or(path).display();
                let label =
                    pool.map_or_else(|| path.to_string(), |pool| format!("{path} · {pool}"));
                rows.push(Row {
                    kind: RowKind::File,
                    parent: Some(project_row),
                    label: label.into(),
                    depth: 1,
                    expanded: true,
                });
                append_file_rows(&mut rows, file_row, tests, results);
            }
        }
        let mut tree = Self {
            rows,
            visible: Vec::new(),
            selection: 0,
            filter: OutcomeFilter::only(None),
        };
        tree.rebuild_visible();
        tree
    }

    fn included_rows(&self) -> Option<Vec<bool>> {
        (self.filter != OutcomeFilter::only(None)).then(|| {
            let mut included = vec![false; self.rows.len()];
            for (id, row) in self.rows.iter().enumerate().rev() {
                if matches!(row.kind, RowKind::Test(_, outcome) if self.filter.shows(outcome)) {
                    included[id] = true;
                }
                if included[id]
                    && let Some(parent) = row.parent
                {
                    included[parent] = true;
                }
            }
            included
        })
    }

    fn rebuild_visible(&mut self) {
        let included = self.included_rows();
        self.visible.clear();
        let mut shown = vec![false; self.rows.len()];
        for (id, row) in self.rows.iter().enumerate() {
            if included.as_ref().is_none_or(|included| included[id])
                && row
                    .parent
                    .is_none_or(|parent| shown[parent] && self.rows[parent].expanded)
            {
                self.visible.push(id);
                shown[id] = true;
            }
        }
    }

    fn set_filter(&mut self, filter: OutcomeFilter) {
        let previous = self.selected_id();
        self.filter = filter;
        self.rebuild_visible();
        self.selection = 0;
        if let Some(previous) = previous
            && self.visible.binary_search(&previous).is_ok()
        {
            self.select_id(previous);
        } else if let Some(first_test) = self
            .visible
            .iter()
            .position(|&id| !self.rows[id].is_group())
        {
            self.selection = first_test;
        }
    }

    fn selected_id(&self) -> Option<usize> {
        self.visible.get(self.selection).copied()
    }

    fn suite_tests(&self, id: usize) -> Option<Vec<usize>> {
        let suite = self.rows.get(id)?;
        if suite.kind != RowKind::Suite {
            return None;
        }
        Some(
            self.rows[id + 1..]
                .iter()
                .take_while(|row| row.depth > suite.depth)
                .filter_map(|row| match row.kind {
                    RowKind::Test(test, outcome) if outcome != TestOutcome::Skipped => Some(test),
                    _ => None,
                })
                .collect(),
        )
    }

    fn select_id(&mut self, id: usize) {
        if let Ok(index) = self.visible.binary_search(&id) {
            self.selection = index;
        }
    }

    fn restore_visible_ancestor(&mut self, mut id: Option<usize>) -> bool {
        while let Some(row) = id {
            if let Ok(index) = self.visible.binary_search(&row) {
                self.selection = index;
                return true;
            }
            id = self.rows[row].parent;
        }
        false
    }

    fn expansion_availability(&self) -> (bool, bool) {
        let included = self.included_rows();
        let mut can_expand = false;
        let mut can_collapse = false;
        for (id, row) in self.rows.iter().enumerate() {
            if row.is_group() && included.as_ref().is_none_or(|included| included[id]) {
                can_expand |= !row.expanded;
                can_collapse |= row.expanded;
            }
        }
        (can_expand, can_collapse)
    }

    fn set_all_expanded(&mut self, expanded: bool) {
        let previous = self.selected_id();
        let included = self.included_rows();
        for (id, row) in self.rows.iter_mut().enumerate() {
            if row.is_group() && included.as_ref().is_none_or(|included| included[id]) {
                row.expanded = expanded;
            }
        }
        self.rebuild_visible();
        self.selection = 0;
        self.restore_visible_ancestor(previous);
    }

    fn toggle(&mut self, id: usize) {
        self.rows[id].expanded = !self.rows[id].expanded;
        self.rebuild_visible();
        self.select_id(id);
    }

    fn move_by(&mut self, delta: isize) {
        self.selection = self
            .selection
            .saturating_add_signed(delta)
            .min(self.visible.len().saturating_sub(1));
    }

    fn move_left(&mut self) {
        let Some(id) = self.selected_id() else { return };
        let row = &self.rows[id];
        if row.is_group() && row.expanded {
            self.toggle(id);
        } else if let Some(parent) = row.parent {
            self.select_id(parent);
        }
    }

    fn move_right(&mut self) {
        let Some(id) = self.selected_id() else { return };
        let row = &self.rows[id];
        if row.is_group() && !row.expanded {
            self.toggle(id);
        } else if self
            .visible
            .get(self.selection + 1)
            .is_some_and(|next| self.rows[*next].parent == Some(id))
        {
            self.move_by(1);
        }
    }

    fn failure_target(&self, forward: bool) -> Option<usize> {
        if !self.filter.failed {
            return None;
        }
        let current = self.selected_id();
        let mut failures = self.rows.iter().enumerate().filter_map(|(id, row)| {
            (matches!(row.kind, RowKind::Test(_, TestOutcome::Failed)) && Some(id) != current)
                .then_some(id)
        });
        if forward {
            failures
                .clone()
                .find(|&id| Some(id) > current)
                .or_else(|| failures.next())
        } else {
            failures
                .clone()
                .rfind(|&id| Some(id) < current)
                .or_else(|| failures.next_back())
        }
    }

    fn move_to_failure(&mut self, forward: bool) -> bool {
        let Some(next) = self.failure_target(forward) else {
            return false;
        };
        let mut parent = self.rows[next].parent;
        while let Some(id) = parent {
            let row = &mut self.rows[id];
            row.expanded = true;
            parent = row.parent;
        }
        self.rebuild_visible();
        self.select_id(next);
        true
    }
}

fn append_file_rows(
    rows: &mut Vec<Row>,
    file_row: usize,
    tests: Vec<usize>,
    results: &TestResults,
) {
    struct Child<'a> {
        kind: RowKind,
        label: &'a str,
        children: Vec<usize>,
    }

    let mut nodes = vec![Child {
        kind: RowKind::File,
        label: "",
        children: Vec::new(),
    }];
    let mut suites = HashMap::new();
    for index in tests {
        let test = &results.tests[index];
        let mut parent = 0;
        if let Some(hierarchy) = &test.hierarchy {
            for suite in &hierarchy.suites {
                parent = *suites
                    .entry((parent, suite.id.as_str()))
                    .or_insert_with(|| {
                        let id = nodes.len();
                        nodes[parent].children.push(id);
                        nodes.push(Child {
                            kind: RowKind::Suite,
                            label: &suite.name,
                            children: Vec::new(),
                        });
                        id
                    });
            }
        }
        let label = test
            .hierarchy
            .as_ref()
            .map_or(test.name.as_str(), |tree| &tree.name);
        let id = nodes.len();
        nodes[parent].children.push(id);
        nodes.push(Child {
            kind: RowKind::Test(index, test.outcome),
            label,
            children: Vec::new(),
        });
    }

    // Keep preorder even when the input interleaves cases from different suites.
    let mut pending: Vec<_> = nodes[0]
        .children
        .iter()
        .rev()
        .map(|&id| (id, file_row))
        .collect();
    while let Some((id, parent)) = pending.pop() {
        let node = &nodes[id];
        let row = rows.len();
        rows.push(Row {
            kind: node.kind,
            parent: Some(parent),
            label: node.label.into(),
            depth: rows[parent].depth + 1,
            expanded: !matches!(node.kind, RowKind::Test(..)),
        });
        pending.extend(node.children.iter().rev().map(|&child| (child, row)));
    }
}

pub(crate) struct TestResultsModal {
    results: TestResults,
    tree: ResultsTree,
    workspace: WeakEntity<Workspace>,
    source: Option<WeakEntity<TerminalView>>,
    history: Option<ResultHistoryCursor>,
    focus_handle: FocusHandle,
    scroll_handle: UniformListScrollHandle,
    open_source_task: Task<()>,
    source_error: bool,
}

struct ReportNavigation {
    selection: Option<usize>,
    collapsed: Vec<usize>,
}

struct ResultHistoryCursor {
    reports: Vec<TestResults>,
    index: usize,
    navigation: HashMap<usize, ReportNavigation>,
}

impl ResultHistoryCursor {
    fn step(&mut self, offset: isize) -> bool {
        let next = self
            .index
            .saturating_add_signed(offset)
            .min(self.reports.len() - 1);
        std::mem::replace(&mut self.index, next) != next
    }

    fn navigate(&mut self, offset: isize, tree: &mut ResultsTree) -> Option<TestResults> {
        let previous = self.index;
        if !self.step(offset) {
            return None;
        }
        let collapsed = tree
            .rows
            .iter()
            .enumerate()
            .filter_map(|(id, row)| (row.is_group() && !row.expanded).then_some(id))
            .collect();
        let selection = tree.selected_id();
        self.navigation.insert(
            previous,
            ReportNavigation {
                selection,
                collapsed,
            },
        );
        let filter = tree.filter;
        let report = self.reports[self.index].clone();
        *tree = tree_for_report(&report);
        tree.set_filter(filter);
        if let Some(state) = self.navigation.get(&self.index) {
            let default = tree.selected_id();
            for &id in &state.collapsed {
                tree.rows[id].expanded = false;
            }
            tree.rebuild_visible();
            tree.selection = 0;
            if !tree.restore_visible_ancestor(state.selection) {
                tree.restore_visible_ancestor(default);
            }
        }
        Some(report)
    }
}

impl TestResultsModal {
    pub(crate) fn new(
        results: TestResults,
        workspace: WeakEntity<Workspace>,
        source: WeakEntity<TerminalView>,
        cx: &mut Context<Self>,
    ) -> Self {
        if let Some(terminal) = source.upgrade() {
            cx.observe(&terminal, |modal, view, cx| {
                if !view.read(cx).has_current_test_results(&modal.results) {
                    modal.open_source_task = Task::ready(());
                    cx.emit(DismissEvent);
                }
            })
            .detach();
            cx.observe_release(&terminal, |modal, _, cx| {
                modal.open_source_task = Task::ready(());
                cx.emit(DismissEvent);
            })
            .detach();
        }
        Self::from_report(results, workspace, Some(source), cx)
    }

    pub(crate) fn with_history(
        reports: Vec<TestResults>,
        workspace: WeakEntity<Workspace>,
        cx: &mut Context<Self>,
    ) -> Self {
        let mut modal = Self::from_report(reports[0].clone(), workspace, None, cx);
        modal.history = Some(ResultHistoryCursor {
            reports,
            index: 0,
            navigation: HashMap::new(),
        });
        modal
    }

    fn from_report(
        results: TestResults,
        workspace: WeakEntity<Workspace>,
        source: Option<WeakEntity<TerminalView>>,
        cx: &mut Context<Self>,
    ) -> Self {
        // A workspace can still be in the middle of presenting this modal.
        let modal = cx.weak_entity();
        cx.defer(move |cx| {
            let Some(modal) = modal.upgrade() else { return };
            modal.update(cx, |modal, cx| {
                let Some(workspace) = modal.workspace.upgrade() else {
                    return;
                };
                let project = workspace.read(cx).project().clone();
                cx.subscribe(&project, |_, _, event, cx| {
                    if matches!(event, project::Event::WorktreeRemoved(_)) {
                        cx.notify();
                    }
                })
                .detach();
            });
        });
        let tree = tree_for_report(&results);
        let scroll_handle = UniformListScrollHandle::new();
        scroll_handle.scroll_to_item(tree.selection, ScrollStrategy::Nearest);
        Self {
            tree,
            results,
            workspace,
            source,
            history: None,
            // A tracked handle owns its tab order, independently of the enclosing div.
            focus_handle: cx.focus_handle().tab_index(0).tab_stop(true),
            scroll_handle,
            open_source_task: Task::ready(()),
            source_error: false,
        }
    }

    fn step_history(&mut self, offset: isize, cx: &mut Context<Self>) {
        let Some(report) = self
            .history
            .as_mut()
            .and_then(|history| history.navigate(offset, &mut self.tree))
        else {
            return;
        };
        self.open_source_task = Task::ready(());
        self.source_error = false;
        self.results = report;
        self.scroll_handle
            .scroll_to_item(self.tree.selection, ScrollStrategy::Top);
        cx.notify();
    }

    fn set_filter(&mut self, filter: OutcomeFilter, cx: &mut Context<Self>) {
        let selection = self.tree.selected_id();
        self.tree.set_filter(filter);
        self.cancel_open_on_selection_change(selection);
        self.scroll_handle
            .scroll_to_item(self.tree.selection, ScrollStrategy::Nearest);
        cx.notify();
    }

    fn cancel_open_on_selection_change(&mut self, previous: Option<usize>) {
        if self.tree.selected_id() != previous {
            self.open_source_task = Task::ready(());
            self.source_error = false;
        }
    }

    fn source_is_current(&self, cx: &App) -> bool {
        self.source.as_ref().is_some_and(|source| {
            source
                .read_with(cx, |source, _| {
                    source.has_current_test_results(&self.results)
                })
                .unwrap_or(false)
        })
    }

    fn run_worktrees_are_current(&self, run: &TestRun, cx: &App) -> bool {
        self.workspace
            .read_with(cx, |workspace, cx| {
                self.results
                    .run_worktrees_are_current(run, workspace.project().read(cx), cx)
            })
            .unwrap_or(false)
    }

    fn test_worktrees_are_current(&self, test: usize, cx: &App) -> bool {
        self.workspace
            .read_with(cx, |workspace, cx| {
                self.results.worktrees_are_current(
                    workspace.project().read(cx),
                    [&self.results.tests[test]],
                    cx,
                )
            })
            .unwrap_or(false)
    }

    fn expand_or_collapse_all(
        &mut self,
        expanded: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let selection = self.tree.selected_id();
        self.tree.set_all_expanded(expanded);
        self.cancel_open_on_selection_change(selection);
        self.scroll_handle
            .scroll_to_item(self.tree.selection, ScrollStrategy::Nearest);
        window.focus(&self.focus_handle, cx);
        cx.notify();
    }

    fn navigate_failure(&mut self, forward: bool, window: &mut Window, cx: &mut Context<Self>) {
        let previous = self.tree.selected_id();
        if self.tree.move_to_failure(forward) {
            self.cancel_open_on_selection_change(previous);
            self.scroll_handle
                .scroll_to_item(self.tree.selection, ScrollStrategy::Nearest);
            window.focus(&self.focus_handle, cx);
            cx.notify();
        }
    }

    fn key_down(&mut self, event: &KeyDownEvent, window: &mut Window, cx: &mut Context<Self>) {
        let modifiers = event.keystroke.modifiers;
        let key = event.keystroke.key.as_str();
        let previous_failure = key == "f2" && modifiers == gpui::Modifiers::shift();
        if key == "f2" && (!modifiers.modified() || previous_failure) {
            self.navigate_failure(!previous_failure, window, cx);
            cx.stop_propagation();
            return;
        }
        if modifiers.modified() || (!self.focus_handle.is_focused(window) && key != "escape") {
            return;
        }
        let selection = self.tree.selected_id();
        match key {
            "up" => self.tree.move_by(-1),
            "down" => self.tree.move_by(1),
            "home" => self.tree.selection = 0,
            "end" => self.tree.selection = self.tree.visible.len().saturating_sub(1),
            "left" => self.tree.move_left(),
            "right" => self.tree.move_right(),
            "pageup" if self.history.is_some() => self.step_history(-1, cx),
            "pagedown" if self.history.is_some() => self.step_history(1, cx),
            "enter" | "space" => {
                if let Some(id) = self.tree.selected_id() {
                    self.activate(id, window, cx);
                }
            }
            "escape" => cx.emit(DismissEvent),
            _ => return,
        }
        cx.stop_propagation();
        self.cancel_open_on_selection_change(selection);
        self.scroll_handle
            .scroll_to_item(self.tree.selection, ScrollStrategy::Nearest);
        cx.notify();
    }

    fn activate(&mut self, id: usize, window: &mut Window, cx: &mut Context<Self>) {
        match self.tree.rows[id].kind {
            RowKind::Test(test, _) => {
                if self.source.is_some() && !self.source_is_current(cx) {
                    cx.emit(DismissEvent);
                    return;
                }
                self.source_error = false;
                if !self.test_worktrees_are_current(test, cx) {
                    self.source_error = true;
                    cx.notify();
                    return;
                }
                let selected_report = self.results.clone();
                let opening = open_test_location(
                    self.workspace.clone(),
                    &self.results.tests[test],
                    self.results.source_revisions.clone(),
                    {
                        let modal = cx.weak_entity();
                        let selected_report = selected_report.clone();
                        move |cx| {
                            let Some(modal) = modal.upgrade() else {
                                return false;
                            };
                            let view = modal.read(cx);
                            view.selection_is_current(&selected_report, id, test, cx)
                                && view
                                    .workspace
                                    .read_with(cx, |workspace, cx| {
                                        workspace.active_modal::<Self>(cx).as_ref() == Some(&modal)
                                    })
                                    .unwrap_or(false)
                        }
                    },
                    window,
                    cx,
                );
                self.open_source_task = cx.spawn_in(window, async move |modal, cx| {
                    let opened = match opening.await {
                        Ok(opened) => opened,
                        Err(error) => {
                            log::warn!("Failed to open test source: {error:#}");
                            false
                        }
                    };
                    modal
                        .update_in(cx, |modal, window, cx| {
                            if !test_workspace_is_active(&modal.workspace, window, cx)
                                || !std::sync::Arc::ptr_eq(
                                    &modal.results.tests,
                                    &selected_report.tests,
                                )
                                || modal.tree.selected_id() != Some(id)
                            {
                                return;
                            }
                            if opened {
                                cx.emit(DismissEvent);
                            } else {
                                modal.source_error = true;
                                cx.notify();
                            }
                        })
                        .ok();
                });
            }
            _ => self.tree.toggle(id),
        }
    }

    fn selection_is_current(&self, report: &TestResults, id: usize, test: usize, cx: &App) -> bool {
        std::sync::Arc::ptr_eq(&self.results.tests, &report.tests)
            && self.tree.selected_id() == Some(id)
            && self.test_worktrees_are_current(test, cx)
            && (self.source.is_none() || self.source_is_current(cx))
    }

    fn selected_test(&self) -> Option<usize> {
        match self.tree.rows.get(self.tree.selected_id()?)?.kind {
            RowKind::Test(test, _) => Some(test),
            _ => None,
        }
    }

    fn selected_failure_message(&self) -> Option<&str> {
        let test = self.results.tests.get(self.selected_test()?)?;
        if test.outcome != TestOutcome::Failed {
            return None;
        }
        test.failure_message.as_deref()
    }

    fn can_rerun_failures(&self, cx: &App) -> bool {
        self.source_is_current(cx)
            && self.results.can_rerun()
            && self.run_worktrees_are_current(&TestRun::Failures, cx)
    }

    fn rerun_failures(
        &mut self,
        _: &RerunFailedTests,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let entity = cx.entity();
        let presented = self
            .workspace
            .read_with(cx, |workspace, cx| {
                workspace.active_modal::<Self>(cx).as_ref() == Some(&entity)
            })
            .unwrap_or(false);
        if !presented
            || !self.can_rerun_failures(cx)
            || !test_workspace_is_active(&self.workspace, window, cx)
        {
            return;
        }
        let Some(source) = &self.source else { return };
        let started = source
            .update(cx, |source, cx| {
                source.run_report_tests(self.results.clone(), TestRun::Failures, window, cx)
            })
            .unwrap_or(false);
        if started {
            cx.emit(DismissEvent);
        }
    }

    fn selected_suite_run(&self, cx: &App) -> Option<TestRun> {
        let id = self.tree.selected_id()?;
        if !self.source_is_current(cx) {
            return None;
        }
        let tests = self.tree.suite_tests(id)?;
        if !self.results.can_run_suite(&tests) {
            return None;
        }
        let run = TestRun::Suite {
            name: self.tree.rows[id].label.clone(),
            tests,
        };
        self.run_worktrees_are_current(&run, cx).then_some(run)
    }

    fn run_selected_suite(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let (Some(run), Some(source)) = (self.selected_suite_run(cx), &self.source) else {
            return;
        };
        let started = source
            .update(cx, |source, cx| {
                source.run_report_tests(self.results.clone(), run, window, cx)
            })
            .unwrap_or(false);
        if started {
            cx.emit(DismissEvent);
        }
    }

    fn can_debug_selected(&self, cx: &App) -> bool {
        let Some(test) = self.selected_test().filter(|test| {
            self.source_is_current(cx)
                && self.results.can_debug(*test)
                && self.test_worktrees_are_current(*test, cx)
        }) else {
            return false;
        };
        let path = &self.results.tests[test].path;
        self.workspace
            .read_with(cx, |workspace, cx| {
                let project = workspace.project().read(cx);
                workspace.debugger_provider().is_some()
                    && project.is_local()
                    && debug_worktree_for_test(project, path, cx).is_some()
            })
            .unwrap_or(false)
    }

    fn debug_selected(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(test) = self.selected_test() else {
            return;
        };
        if !self.source_is_current(cx) || !test_workspace_is_active(&self.workspace, window, cx) {
            cx.emit(DismissEvent);
            return;
        }
        if !self.test_worktrees_are_current(test, cx) {
            return;
        }
        let Ok(Some(scenario)) = self.results.debug_scenario(test) else {
            return;
        };
        let path = &self.results.tests[test].path;
        let started = self
            .workspace
            .update(cx, |workspace, cx| {
                let Some(provider) = workspace.debugger_provider() else {
                    return false;
                };
                let project = workspace.project().read(cx);
                if !project.is_local() {
                    return false;
                }
                let Some(worktree_id) = debug_worktree_for_test(project, path, cx) else {
                    return false;
                };
                provider.start_session(
                    scenario,
                    task::TaskContext {
                        cwd: self.results.launch_cwd().map(Path::to_path_buf),
                        ..Default::default()
                    }
                    .into(),
                    None,
                    Some(worktree_id),
                    window,
                    cx,
                );
                true
            })
            .unwrap_or(false);
        if started {
            cx.emit(DismissEvent);
        }
    }

    fn render_row(&self, id: usize, window: &Window, cx: &mut Context<Self>) -> impl IntoElement {
        let row = &self.tree.rows[id];
        let selected = Some(id) == self.tree.selected_id();
        let focused = self.focus_handle.is_focused(window);
        let colors = tree::row_colors_for_focus(cx, selected, focused);
        let duration = match row.kind {
            RowKind::Test(test, _) => self.results.tests[test].duration_label(),
            _ => None,
        };
        let (icon, status, color) = match row.kind {
            RowKind::Project | RowKind::File | RowKind::Suite => (
                if row.expanded {
                    IconName::ChevronDown
                } else {
                    IconName::ChevronRight
                },
                "",
                Color::Muted,
            ),
            RowKind::Test(_, outcome) => match outcome {
                TestOutcome::Passed => (IconName::Check, "Passed", Color::Success),
                TestOutcome::Skipped => (IconName::Dash, "Skipped", Color::Muted),
                TestOutcome::Failed => (IconName::XCircle, "Failed", Color::Error),
            },
        };
        h_flex()
            .id(("test-result-row", id))
            .debug_selector(move || {
                if selected {
                    "test-result-selected-row".into()
                } else {
                    format!("test-result-row-{id}")
                }
            })
            .role(Role::TreeItem)
            .aria_level(row.depth + 1)
            .aria_selected(selected)
            .when(selected && focused, |row| row.aria_active_descendant())
            .aria_label(if let Some(duration) = &duration {
                format!("{status} · {} · {duration}", row.label).into()
            } else if status.is_empty() {
                row.label.clone()
            } else {
                format!("{status} · {}", row.label).into()
            })
            .when(row.is_group(), |row_element| {
                row_element.aria_expanded(row.expanded)
            })
            .h(tree::row_height())
            .pl(tree::DISCLOSURE_WIDTH * row.depth as f32)
            .pr(tree::ROW_GAP)
            .gap(tree::ROW_GAP)
            .rounded(tree::ROW_RADIUS)
            .when(selected, |row| row.bg(colors.selected))
            .hover(|row| row.bg(colors.hover))
            .active(|row| row.bg(colors.pressed))
            .cursor_pointer()
            .when_else(
                row.is_group(),
                |row_element| {
                    row_element.child(
                        h_flex()
                            .id("test-result-disclosure")
                            .role(Role::Button)
                            .aria_label(if row.expanded { "Collapse" } else { "Expand" })
                            .child(Icon::new(icon).size(IconSize::Small).color(color))
                            .on_click(cx.listener(move |modal, _, window, cx| {
                                cx.stop_propagation();
                                window.focus(&modal.focus_handle, cx);
                                modal.activate(id, window, cx);
                                cx.notify();
                            })),
                    )
                },
                |row_element| row_element.child(Icon::new(icon).size(IconSize::Small).color(color)),
            )
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .child(Label::new(row.label.clone()).truncate()),
            )
            .when(duration.is_none() && !status.is_empty(), |row| {
                row.child(
                    Label::new(status)
                        .size(LabelSize::Small)
                        .color(color)
                        .single_line(),
                )
            })
            .when_some(duration, |row, duration| {
                row.child(
                    div()
                        .flex_none()
                        .debug_selector(move || {
                            if selected {
                                "test-result-selected-duration".into()
                            } else {
                                format!("test-result-duration-{id}")
                            }
                        })
                        .child(
                            Label::new(duration)
                                .size(LabelSize::Small)
                                .color(if selected && focused {
                                    Color::Default
                                } else {
                                    Color::Muted
                                })
                                .single_line(),
                        ),
                )
            })
            .on_click(
                cx.listener(move |modal, event: &gpui::ClickEvent, window, cx| {
                    window.focus(&modal.focus_handle, cx);
                    let previous = modal.tree.selected_id();
                    modal.tree.select_id(id);
                    modal.cancel_open_on_selection_change(previous);
                    if event.click_count() > 1 {
                        modal.activate(id, window, cx);
                    }
                    cx.notify();
                }),
            )
    }
}

fn debug_worktree_for_test(project: &Project, path: &Path, cx: &App) -> Option<WorktreeId> {
    let style = project.path_style(cx);
    project
        .visible_worktrees(cx)
        .filter_map(|worktree| {
            let worktree = worktree.read(cx);
            let root = worktree.abs_path();
            let relative = style.strip_prefix(path, &root)?;
            Some((relative.components().count(), worktree.id()))
        })
        .min_by_key(|&(relative_depth, _)| relative_depth)
        .map(|(_, id)| id)
        .or_else(|| {
            project
                .project_path_for_absolute_path(path, cx)
                .map(|path| path.worktree_id)
        })
}

fn tree_for_report(results: &TestResults) -> ResultsTree {
    let mut tree = ResultsTree::from_results(results);
    if let Some(first_failed) = tree
        .rows
        .iter()
        .position(|row| matches!(row.kind, RowKind::Test(_, TestOutcome::Failed)))
    {
        tree.select_id(first_failed);
    }
    tree
}

impl Render for TestResultsModal {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let (mut passed, mut skipped, mut failed) = (0, 0, 0);
        for test in self.results.tests.iter() {
            match test.outcome {
                TestOutcome::Passed => passed += 1,
                TestOutcome::Skipped => skipped += 1,
                TestOutcome::Failed => failed += 1,
            }
        }
        let (can_expand, can_collapse) = self.tree.expansion_availability();
        let list = uniform_list(
            "test-results-rows",
            self.tree.visible.len(),
            cx.processor(|modal, range: Range<usize>, window, cx| {
                range
                    .map(|index| {
                        modal
                            .render_row(modal.tree.visible[index], window, cx)
                            .into_any_element()
                    })
                    .collect()
            }),
        )
        .track_scroll(&self.scroll_handle)
        .h_full();
        let can_rerun = self.can_rerun_failures(cx);
        let can_debug = self.can_debug_selected(cx);
        let can_run_suite = self.selected_suite_run(cx).is_some();
        let controls = v_flex()
            .flex_none()
            .gap_1()
            .when_some(self.history.as_ref(), |modal, history| {
                modal.child(
                    h_flex()
                        .min_w_0()
                        .gap(toolbar::button_gap())
                        .child(
                            Button::new("newer-test-results", "Newer")
                                .size(ButtonSize::Compact)
                                .tab_index(0isize)
                                .disabled(history.index == 0)
                                .on_click(
                                    cx.listener(|modal, _, _, cx| modal.step_history(-1, cx)),
                                ),
                        )
                        .child(
                            Button::new("older-test-results", "Older")
                                .size(ButtonSize::Compact)
                                .tab_index(0isize)
                                .disabled(history.index + 1 == history.reports.len())
                                .on_click(cx.listener(|modal, _, _, cx| modal.step_history(1, cx))),
                        )
                        .child(
                            div().min_w_0().flex_1().child(
                                Label::new(format!(
                                    "{} of {} · {}",
                                    history.index + 1,
                                    history.reports.len(),
                                    self.results.description(),
                                ))
                                .truncate(),
                            ),
                        ),
                )
            })
            .child(
                h_flex()
                    .gap_1()
                    .flex_wrap()
                    .children(
                        [
                            ("expand-test-tree", "Expand All", true, can_expand),
                            ("collapse-test-tree", "Collapse All", false, can_collapse),
                        ]
                        .map(|(id, label, expanded, available)| {
                            Button::new(id, label)
                                .debug_selector(move || id.into())
                                .size(ButtonSize::Compact)
                                .disabled(!available)
                                .when(available, |button| button.tab_index(0isize))
                                .on_click(cx.listener(move |modal, _, window, cx| {
                                    modal.expand_or_collapse_all(expanded, window, cx);
                                }))
                        }),
                    )
                    .children(
                        [
                            ("show-passed-tests", "Show Passed", true),
                            ("show-skipped-tests", "Show Skipped", false),
                        ]
                        .map(|(id, label, passed)| {
                            let filter = self.tree.filter;
                            Button::new(id, label)
                                .debug_selector(move || id.into())
                                .size(ButtonSize::Compact)
                                .tab_index(0isize)
                                .toggle_state(if passed {
                                    filter.passed
                                } else {
                                    filter.skipped
                                })
                                .on_click(cx.listener(move |modal, _, _, cx| {
                                    let mut filter = modal.tree.filter;
                                    if passed {
                                        filter.passed = !filter.passed;
                                    } else {
                                        filter.skipped = !filter.skipped;
                                    }
                                    modal.set_filter(filter, cx);
                                }))
                        }),
                    ),
            )
            .child(
                h_flex().gap(toolbar::button_gap()).flex_wrap().children(
                    [
                        (
                            "previous-test-failure",
                            "Previous Failure",
                            "Previous Failure (Shift+F2)",
                            IconName::ArrowUp,
                            false,
                        ),
                        (
                            "next-test-failure",
                            "Next Failure",
                            "Next Failure (F2)",
                            IconName::ArrowDown,
                            true,
                        ),
                    ]
                    .map(|(id, label, hint, icon, forward)| {
                        let available = self.tree.failure_target(forward).is_some();
                        toolbar::icon_button(id)
                            .debug_selector(move || id.into())
                            .child(Icon::new(icon).size(IconSize::Custom(toolbar::icon_size())))
                            .aria_label(label)
                            .aria_description(hint)
                            .tooltip(Tooltip::text(hint))
                            .disabled(!available)
                            .when(available, |button| button.tab_index(0isize))
                            .on_click(cx.listener(move |modal, _, window, cx| {
                                modal.navigate_failure(forward, window, cx);
                            }))
                    }),
                ),
            )
            .when(can_rerun || can_debug || can_run_suite, |toolbar| {
                toolbar.child(
                    h_flex()
                        .gap_1()
                        .flex_wrap()
                        .when(can_rerun, |row| {
                            row.child(
                                Button::new("rerun-failed-results", "Rerun Failed Tests")
                                    .size(ButtonSize::Compact)
                                    .debug_selector(|| "rerun-failed-results".into())
                                    .tooltip(Tooltip::for_action_title_in(
                                        "Rerun Failed Tests",
                                        &RerunFailedTests,
                                        &self.focus_handle,
                                    ))
                                    .on_click(cx.listener(|modal, _, window, cx| {
                                        modal.rerun_failures(&RerunFailedTests, window, cx);
                                    }))
                                    .tab_index(0isize),
                            )
                        })
                        .when(can_debug, |row| {
                            row.child(
                                Button::new("debug-selected-test", "Debug Test")
                                    .size(ButtonSize::Compact)
                                    .debug_selector(|| "debug-selected-test".into())
                                    .tab_index(0isize)
                                    .on_click(cx.listener(|modal, _, window, cx| {
                                        modal.debug_selected(window, cx)
                                    })),
                            )
                        })
                        .when(can_run_suite, |row| {
                            row.child(
                                Button::new("run-selected-suite", "Run Suite")
                                    .size(ButtonSize::Compact)
                                    .debug_selector(|| "run-selected-suite".into())
                                    .tab_index(0isize)
                                    .on_click(cx.listener(|modal, _, window, cx| {
                                        modal.run_selected_suite(window, cx);
                                    })),
                            )
                        }),
                )
            })
            .child(
                h_flex().gap(toolbar::button_gap()).flex_wrap().children(
                    [
                        ("test-result-filter-all", "All", None),
                        (
                            "test-result-filter-failed",
                            "Failed",
                            Some(TestOutcome::Failed),
                        ),
                        (
                            "test-result-filter-passed",
                            "Passed",
                            Some(TestOutcome::Passed),
                        ),
                        (
                            "test-result-filter-skipped",
                            "Skipped",
                            Some(TestOutcome::Skipped),
                        ),
                    ]
                    .map(|(id, label, outcome)| {
                        let filter = OutcomeFilter::only(outcome);
                        Button::new(id, label)
                            .debug_selector(move || id.into())
                            .size(ButtonSize::Compact)
                            .tab_index(0isize)
                            .toggle_state(self.tree.filter == filter)
                            .on_click(
                                cx.listener(move |modal, _, _, cx| modal.set_filter(filter, cx)),
                            )
                    }),
                ),
            );
        let viewport = window.viewport_size();
        let rem = window.rem_size();
        // The modal layer positions the dialog in a zero-height wrapper.
        // Size against the window, leaving room for its top inset.
        let height = px(420.)
            .max(rem * 27.)
            .min((viewport.height - rem * 6.).max(px(0.)));
        let min_tree_height = (tree::row_height().to_pixels(rem) * 2.).min(height * 0.4);
        let chrome = v_flex()
            .id("test-results-chrome")
            .debug_selector(|| "test-results-chrome".into())
            .min_h_0()
            .flex_shrink_1()
            .overflow_y_scroll()
            .gap_1()
            .child(controls)
            .when_some(self.selected_failure_message(), |chrome, message| {
                let report = self.results.tests.clone();
                let selected = self.selected_test();
                chrome.child(
                    h_flex()
                        .w_full()
                        .min_w_0()
                        .flex_none()
                        .items_start()
                        .gap_1()
                        .debug_selector(|| "test-result-failure-message".into())
                        .child(
                            div().min_w_0().flex_1().child(
                                Label::new(message.to_owned())
                                    .size(LabelSize::Small)
                                    .color(Color::Error)
                                    .line_clamp(3),
                            ),
                        )
                        .child(
                            div()
                                .flex_none()
                                .debug_selector(|| "copy-test-failure".into())
                                .child(
                                    IconButton::new("copy-test-failure", IconName::Copy)
                                        .size(ButtonSize::Compact)
                                        .aria_label("Copy Failure Message")
                                        .tooltip(Tooltip::text("Copy Failure Message"))
                                        .tab_index(0isize)
                                        .on_click(cx.listener(move |modal, _, _, cx| {
                                            if !std::sync::Arc::ptr_eq(
                                                &report,
                                                &modal.results.tests,
                                            ) || modal.selected_test() != selected
                                                || (modal.source.is_some()
                                                    && !modal.source_is_current(cx))
                                            {
                                                return;
                                            }
                                            if let Some(message) = modal.selected_failure_message()
                                            {
                                                cx.write_to_clipboard(
                                                    gpui::ClipboardItem::new_string(
                                                        message.to_owned(),
                                                    ),
                                                );
                                            }
                                        })),
                                ),
                        ),
                )
            })
            .when(self.source_error, |chrome| {
                chrome.child(Label::new("Could not open the test source.").color(Color::Error))
            });
        v_flex()
            .id("test-results-modal")
            .debug_selector(|| "test-results-modal".into())
            .tab_group()
            .key_context("TestResults")
            .on_action(cx.listener(Self::rerun_failures))
            .on_key_down(cx.listener(Self::key_down))
            .w(px(640.).min(viewport.width * 0.9))
            .h(height)
            .flex_none()
            .p_3()
            .child(
                Modal::new("test-results", None)
                    .header(
                        ModalHeader::new()
                            .headline(if self.history.is_some() {
                                "Test Result History"
                            } else {
                                "Test Results"
                            })
                            .description(format!(
                                "{passed} passed · {failed} failed · {skipped} skipped"
                            )),
                    )
                    .show_dismiss(true)
                    .child(
                        v_flex()
                            .flex_1()
                            .min_h_0()
                            .overflow_hidden()
                            .gap_1()
                            .child(chrome)
                            .child(
                                v_flex()
                                    .id("test-results-tree")
                                    .debug_selector(|| "test-results-tree".into())
                                    .role(Role::Tree)
                                    .track_focus(&self.focus_handle)
                                    .aria_label("Test Results")
                                    .flex_1()
                                    .min_h(min_tree_height)
                                    .when_else(
                                        self.tree.visible.is_empty(),
                                        |body| {
                                            body.child(
                                                Label::new(if self.tree.rows.is_empty() {
                                                    "No test cases reported."
                                                } else {
                                                    "No test cases match the filter."
                                                })
                                                .color(Color::Muted),
                                            )
                                        },
                                        |body| body.child(list),
                                    ),
                            ),
                    ),
            )
    }
}

impl Focusable for TestResultsModal {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus_handle.clone()
    }
}

impl EventEmitter<DismissEvent> for TestResultsModal {}
impl ModalView for TestResultsModal {}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::test_results::{TestCaseResult, TestHierarchy, TestSuite};

    fn case(root: &str, outcome: TestOutcome) -> TestCaseResult {
        TestCaseResult {
            path: Path::new(root).join("core app/calc.test.ts"),
            root: root.into(),
            project: "node".into(),
            pool: Some("forks".into()),
            name: "same test name".into(),
            hierarchy: None,
            outcome,
            line: Some(5),
            column: Some(1),
            failure_message: None,
            duration_ms: None,
            failure_line: None,
            failure_column: None,
            unambiguous: true,
        }
    }

    #[test]
    fn test_result_tree_keyboard_navigation_keeps_worktrees_distinct() {
        let results = TestResults::for_test(vec![
            case("/fixtures/main", TestOutcome::Passed),
            case("/fixtures/linked", TestOutcome::Failed),
            case("/fixtures/linked", TestOutcome::Skipped),
        ]);
        let mut tree = ResultsTree::from_results(&results);
        assert_eq!(tree.visible.len(), 7);
        assert!(tree.rows[0].label.as_ref().contains("linked"));
        tree.move_right(); // project -> file
        tree.move_right(); // file -> first test
        assert!(
            tree.rows[tree.selected_id().unwrap()].kind == RowKind::Test(1, TestOutcome::Failed)
        );
        tree.move_by(1);
        assert!(
            tree.rows[tree.selected_id().unwrap()].kind == RowKind::Test(2, TestOutcome::Skipped)
        );
        tree.move_left(); // test -> file
        tree.move_left(); // collapse the file without changing selection
        assert_eq!(tree.visible.len(), 5);
        assert!(tree.rows[tree.selected_id().unwrap()].kind == RowKind::File);
        tree.move_left(); // file -> project
        tree.move_left(); // collapse the project
        assert_eq!(tree.visible.len(), 4);
        tree.move_by(1);
        assert!(
            tree.rows[tree.selected_id().unwrap()]
                .label
                .as_ref()
                .contains("main")
        );
        tree.move_right();
        tree.move_right();
        assert!(
            tree.rows[tree.selected_id().unwrap()].kind == RowKind::Test(0, TestOutcome::Passed)
        );
    }

    #[test]
    fn test_result_filter_preserves_identity_and_prunes_empty_worktrees() {
        let mut nested = case("/fixtures/linked", TestOutcome::Failed);
        nested.name = "outer > inner > checks a > b".into();
        let results = TestResults::for_test(vec![
            case("/fixtures/main", TestOutcome::Passed),
            nested,
            case("/fixtures/linked", TestOutcome::Passed),
        ]);
        let mut tree = tree_for_report(&results);
        let failed = tree.selected_id().unwrap();
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Failed)));
        assert_eq!(tree.visible.len(), 3);
        assert_eq!(tree.selected_id(), Some(failed));
        assert_eq!(
            tree.rows[failed].label.as_ref(),
            "outer > inner > checks a > b"
        );
        tree.move_left();
        tree.move_left();
        assert_eq!(tree.visible.len(), 2);
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Skipped)));
        assert!(tree.selected_id().is_none());
        tree.set_filter(OutcomeFilter::only(None));
        assert_eq!(tree.visible.len(), 5);
        tree.move_to_failure(true);
        assert_eq!(tree.selected_id(), Some(failed));
        assert_eq!(tree.visible.len(), 7);
    }

    #[test]
    fn test_nested_suite_rows_keep_duplicate_names_and_legacy_cases_distinct() {
        let nested_case = |outer_id: &str, outcome| {
            let mut test = case("/fixtures/linked", outcome);
            test.name = "outer > suite > inner > checks a > b".into();
            test.hierarchy = Some(TestHierarchy {
                name: "checks a > b".into(),
                suites: vec![
                    TestSuite {
                        id: outer_id.into(),
                        name: "outer > suite".into(),
                    },
                    TestSuite {
                        id: "inner".into(),
                        name: "inner".into(),
                    },
                ],
            });
            test
        };
        let mut legacy = case("/fixtures/linked", TestOutcome::Skipped);
        legacy.name = "legacy > untouched".into();
        let results = TestResults::for_test(vec![
            nested_case("left", TestOutcome::Failed),
            nested_case("right", TestOutcome::Passed),
            legacy,
            nested_case("left", TestOutcome::Skipped),
        ]);
        let mut tree = tree_for_report(&results);
        assert_eq!(tree.visible.len(), 10);
        let selected = tree.selected_id().unwrap();
        assert_eq!(tree.rows[selected].depth, 4);
        assert!(tree.rows[selected].kind == RowKind::Test(0, TestOutcome::Failed));
        assert_eq!(tree.rows[selected].label.as_ref(), "checks a > b");
        tree.move_left();
        let inner = tree.selected_id().unwrap();
        assert_eq!(tree.rows[inner].label.as_ref(), "inner");
        assert_eq!(tree.suite_tests(inner), Some(vec![0]));
        tree.move_left();
        assert_eq!(tree.visible.len(), 8);
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Failed)));
        assert_eq!(tree.visible.len(), 4);
        assert_eq!(tree.selected_id(), Some(inner));
        assert_eq!(tree.suite_tests(inner), Some(vec![0]));
        tree.move_to_failure(true);
        assert_eq!(tree.selected_id(), Some(selected));
        assert_eq!(tree.visible.len(), 5);
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Passed)));
        assert_eq!(tree.visible.len(), 5);
        let passed = tree.selected_id().unwrap();
        assert!(tree.rows[passed].kind == RowKind::Test(1, TestOutcome::Passed));
        assert_ne!(tree.rows[passed].parent, Some(inner));
        assert_eq!(tree.suite_tests(inner), Some(vec![0]));
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Skipped)));
        let mut leaves = tree
            .visible
            .iter()
            .filter_map(|&id| (!tree.rows[id].is_group()).then_some(tree.rows[id].label.as_ref()));
        assert_eq!(leaves.next(), Some("checks a > b"));
        assert_eq!(leaves.next(), Some("legacy > untouched"));
        assert_eq!(leaves.next(), None);
    }

    #[test]
    fn test_failure_navigation_wraps_and_respects_the_outcome_filter() {
        let results = TestResults::for_test(vec![
            case("/fixtures/main", TestOutcome::Failed),
            case("/fixtures/linked", TestOutcome::Failed),
            case("/fixtures/linked", TestOutcome::Passed),
        ]);
        let mut tree = tree_for_report(&results);
        let first = tree.selected_id().unwrap();
        tree.move_to_failure(true);
        let last = tree.selected_id().unwrap();
        assert_ne!(first, last);
        tree.move_to_failure(true);
        assert_eq!(tree.selected_id(), Some(first));
        tree.move_to_failure(false);
        assert_eq!(tree.selected_id(), Some(last));
        tree.set_filter(OutcomeFilter::only(Some(TestOutcome::Passed)));
        let passed = tree.selected_id();
        assert!(!tree.move_to_failure(true));
        assert_eq!(tree.selected_id(), passed);

        let single = TestResults::for_test(vec![case("/fixtures/main", TestOutcome::Failed)]);
        let mut tree = tree_for_report(&single);
        let selected = tree.selected_id();
        assert!(!tree.move_to_failure(true));
        assert!(!tree.move_to_failure(false));
        assert_eq!(tree.selected_id(), selected);
    }

    #[test]
    fn test_empty_test_report_has_no_navigable_rows() {
        let mut tree = ResultsTree::from_results(&TestResults::for_test(Vec::new()));
        tree.move_by(1);
        tree.move_left();
        tree.move_right();
        assert!(tree.selected_id().is_none());
    }

    #[cfg(unix)]
    #[gpui::test]
    async fn test_vitest_result_buttons_target_the_current_worktree(cx: &mut gpui::TestAppContext) {
        use crate::{terminal_panel::TerminalPanel, test_results::PendingTestResults};
        use base64::{Engine as _, engine::general_purpose::STANDARD};
        use gpui::{Entity, Modifiers, VisualTestContext};
        use project::debugger::session::ThreadStatus;
        use serde_json::{Value, json};
        #[cfg(unix)]
        use std::os::unix::process::ExitStatusExt as _;
        #[cfg(windows)]
        use std::os::windows::process::ExitStatusExt as _;
        use std::{cell::RefCell, fs as disk, path::PathBuf, process::ExitStatus, rc::Rc};
        use task::{DebugScenario, SharedTaskContext, Shell, SpawnInTerminal};
        use workspace::{DebuggerProvider, MultiWorkspace};

        #[derive(Default, Clone)]
        struct CapturedDebug(
            Rc<RefCell<Vec<(DebugScenario, SharedTaskContext, Option<WorktreeId>)>>>,
        );

        impl DebuggerProvider for CapturedDebug {
            fn start_session(
                &self,
                scenario: DebugScenario,
                context: SharedTaskContext,
                _: Option<Entity<language::Buffer>>,
                worktree: Option<WorktreeId>,
                _: &mut Window,
                _: &mut App,
            ) {
                self.0.borrow_mut().push((scenario, context, worktree));
            }

            fn spawn_task_or_modal(
                &self,
                _: &mut Workspace,
                _: &zed_actions::Spawn,
                _: &mut Window,
                _: &mut Context<Workspace>,
            ) {
                panic!("Debug Test must call start_session directly");
            }

            fn task_scheduled(&self, _: &mut App) {}
            fn debug_scenario_scheduled(&self, _: &mut App) {}
            fn debug_scenario_scheduled_last(&self, _: &App) -> bool {
                false
            }
            fn active_thread_state(&self, _: &App) -> Option<ThreadStatus> {
                None
            }
        }

        editor::test::use_production_assets(cx);
        let app = cx.update(workspace::AppState::test);
        cx.update(|cx| {
            let islands = cx
                .asset_source()
                .load("themes/islands/islands.json")
                .unwrap()
                .unwrap();
            theme_settings::load_user_theme(&theme::ThemeRegistry::global(cx), &islands)
                .expect("bundled Islands themes");
            crate::init(cx);
            editor::init(cx);
            cx.bind_keys([gpui::KeyBinding::new(
                "alt-r",
                RerunFailedTests,
                Some("TestResults"),
            )]);
        });
        let fs = app.fs.as_fake();
        let fixture = tempfile::tempdir().unwrap();
        let roots = ["checkout A", "checkout B"].map(|name| fixture.path().join(name).join("repo"));
        let packages = roots.each_ref().map(|root| root.join("packages/ui tests"));
        let report_output = |output: &Path, tests: Value| {
            let session = output
                .parent()
                .unwrap()
                .file_name()
                .unwrap()
                .to_str()
                .unwrap();
            disk::write(
                output,
                json!({"session": session, "tests": tests}).to_string(),
            )
            .unwrap();
        };
        let linked_failure = "assertion failed in checkout 1\nexpected: linked response\nactual: old response\nfixture: same path.test.tsx";
        let mut late_report = None;
        let mut pending = Vec::new();
        let mut expected = Vec::new();
        for (index, (root, package)) in roots.iter().zip(&packages).enumerate() {
            fs.insert_tree(
                root,
                json!({"packages": {"ui tests": {"same path.test.tsx": "// fixture"}}}),
            )
            .await;
            let modules = package.join("node_modules/vitest");
            disk::create_dir_all(&modules).unwrap();
            disk::write(modules.join("package.json"), r#"{"version":"3.2.4"}"#).unwrap();
            let origin = SpawnInTerminal {
                command: Some("npm".into()),
                args: ["exec", "--", "vitest", "run"].map(str::to_owned).into(),
                cwd: Some(package.clone()),
                env: [("QA_WORKTREE".into(), root.display().to_string())]
                    .into_iter()
                    .collect(),
                shell: Shell::Program("/bin/sh".into()),
                ..Default::default()
            };
            let (prepared, report) = PendingTestResults::prepare(&origin).unwrap().unwrap();
            let output = Path::new(&prepared.env["JZEDI_VITEST_REPORT"]);
            let mut failure = json!({
                "path": package.join("same path.test.tsx"),
                "root": package,
                "project": "probe",
                "pool": "forks",
                "name": "suite worker breakpoint",
                "hierarchy": {"name": "worker breakpoint", "suites": [{"id": "suite", "name": "suite"}]},
                "outcome": "failed",
                "line": 5,
                "column": 1,
                "failure_line": 9,
                "failure_column": 32,
                "unambiguous": true,
            });
            expected.push(failure.clone());
            failure["failure_message"] = if index == 1 {
                json!(linked_failure)
            } else {
                json!("assertion failed in checkout 0")
            };
            if index == 0 {
                let (late, report) = PendingTestResults::prepare(&origin).unwrap().unwrap();
                let mut later_failure = failure.clone();
                later_failure["failure_message"] = json!("late assertion from checkout A");
                report_output(
                    Path::new(&late.env["JZEDI_VITEST_REPORT"]),
                    json!([later_failure]),
                );
                late_report = Some(report);
            }
            let mut skipped = failure.clone();
            skipped["name"] = json!("suite skipped");
            skipped["hierarchy"]["name"] = json!("skipped");
            skipped["outcome"] = json!("skipped");
            skipped["line"] = json!(17);
            skipped["failure_line"] = Value::Null;
            skipped["failure_column"] = Value::Null;
            let mut ambiguous = skipped.clone();
            ambiguous["name"] = json!("parameterized 1");
            ambiguous["hierarchy"] = json!({"name": "parameterized 1", "suites": []});
            ambiguous["outcome"] = json!("passed");
            ambiguous["line"] = json!(19);
            ambiguous["unambiguous"] = json!(false);
            let mut other_expansion = ambiguous.clone();
            other_expansion["name"] = json!("parameterized 2");
            other_expansion["hierarchy"]["name"] = json!("parameterized 2");
            let mut control = ambiguous.clone();
            control["name"] = json!("control");
            control["hierarchy"]["name"] = json!("control");
            control["line"] = json!(15);
            control["unambiguous"] = json!(true);
            report_output(
                output,
                json!([failure, skipped, ambiguous, other_expansion, control]),
            );
            pending.push(report);
        }

        let project = Project::test(fs, roots.each_ref().map(PathBuf::as_path), cx).await;
        let worktree_b = project.read_with(cx, |project, cx| {
            assert_eq!(project.visible_worktrees(cx).count(), 2);
            project
                .visible_worktrees(cx)
                .find(|worktree| worktree.read(cx).abs_path().as_ref() == roots[1].as_path())
                .unwrap()
                .read(cx)
                .id()
        });
        let debug = CapturedDebug::default();
        let window =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let (workspace, panel, sources) = window
            .update(cx, |multi, window, cx| {
                let workspace = multi.workspace().clone();
                let (panel, sources) = workspace.update(cx, |workspace, cx| {
                    workspace.set_debugger_provider(debug.clone());
                    let panel = cx.new(|cx| TerminalPanel::new(workspace, window, cx));
                    let pane = panel.update(cx, |panel, _| {
                        panel.captured_test_tasks = Some(Vec::new());
                        panel.active_pane.clone()
                    });
                    let sources = pending
                        .into_iter()
                        .map(|mut report| {
                            report.record_source_context(project.read(cx), cx);
                            let terminal = cx.new(|cx| {
                                terminal::TerminalBuilder::new_display_only(
                                    terminal::terminal_settings::CursorShape::default(),
                                    terminal::terminal_settings::AlternateScroll::On,
                                    None,
                                    0,
                                    cx.background_executor(),
                                    util::paths::PathStyle::local(),
                                )
                                .subscribe(cx)
                            });
                            let source = cx.new(|cx| {
                                let mut view = TerminalView::new(
                                    terminal,
                                    workspace.weak_handle(),
                                    None,
                                    project.downgrade(),
                                    window,
                                    cx,
                                );
                                #[cfg(unix)]
                                let failed_exit = ExitStatus::from_raw(1 << 8);
                                #[cfg(windows)]
                                let failed_exit = ExitStatus::from_raw(1);
                                view.read_test_results_after_exit(
                                    report,
                                    Task::ready(Some(failed_exit)),
                                    window,
                                    cx,
                                );
                                view
                            });
                            pane.update(cx, |pane, cx| {
                                pane.add_item(
                                    Box::new(source.clone()),
                                    true,
                                    false,
                                    None,
                                    window,
                                    cx,
                                );
                            });
                            source
                        })
                        .collect::<Vec<_>>();
                    workspace.add_panel(panel.clone(), window, cx);
                    workspace.open_panel::<TerminalPanel>(window, cx);
                    (panel, sources)
                });
                (workspace, panel, sources)
            })
            .unwrap();

        let cx = &mut VisualTestContext::from_window(window.into(), cx);
        let viewport = gpui::size(gpui::px(1000.), gpui::px(700.));
        cx.simulate_resize(viewport);
        cx.update(|window, _| window.activate_window());
        cx.run_until_parked();
        let open_report = |index: usize, cx: &mut VisualTestContext| {
            workspace.update_in(cx, |workspace, window, cx| {
                workspace.open_panel::<TerminalPanel>(window, cx);
            });
            panel.update_in(cx, |panel, window, cx| {
                panel.active_pane.update(cx, |pane, cx| {
                    let tab = pane.index_for_item(&sources[index]).unwrap();
                    pane.activate_item(tab, true, true, window, cx);
                });
            });
            cx.run_until_parked();
            cx.update(|window, cx| {
                assert!(window.is_window_active());
                assert!(
                    workspace
                        .read(cx)
                        .focused_dock_position(window, cx)
                        .is_some()
                );
                assert!(sources[index].focus_handle(cx).contains_focused(window, cx));
            });
            cx.dispatch_action(crate::ShowTestResults);
            cx.run_until_parked();
            workspace.update_in(cx, |workspace, window, cx| {
                let modal = workspace
                    .active_modal::<TestResultsModal>(cx)
                    .unwrap()
                    .read(cx);
                assert!(modal.focus_handle.is_focused(window));
                assert_eq!(modal.results.launch_cwd(), Some(packages[index].as_path()));
                assert_eq!(
                    modal.results.tests[0].navigation_position(),
                    (Some(9), Some(32))
                );
            });
        };
        let click = |selector, cx: &mut VisualTestContext| {
            let button = cx.debug_bounds(selector).expect("visible test action");
            cx.simulate_click(button.center(), Modifiers::none());
            cx.run_until_parked();
            workspace.read_with(cx, |workspace, cx| {
                assert!(workspace.active_modal::<TestResultsModal>(cx).is_none());
            });
        };

        // Open A's report, close it, then use the same test and suite names in B.
        open_report(0, cx);
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        open_report(1, cx);
        let (finish_a, exit_a) = futures::channel::oneshot::channel();
        sources[0].update_in(cx, |source, window, cx| {
            let mut report = late_report.take().unwrap();
            report.record_source_context(project.read(cx), cx);
            source.read_test_results_after_exit(
                report,
                cx.background_spawn(async move { exit_a.await.ok() }),
                window,
                cx,
            );
        });
        #[cfg(unix)]
        let failed_exit = ExitStatus::from_raw(1 << 8);
        #[cfg(windows)]
        let failed_exit = ExitStatus::from_raw(1);
        finish_a.send(failed_exit).unwrap();
        cx.run_until_parked();
        sources[0].read_with(cx, |source, _| {
            assert_eq!(
                source.test_results.as_ref().unwrap().tests[0]
                    .failure_message
                    .as_deref(),
                Some("late assertion from checkout A"),
            );
        });

        let mut message_height = gpui::px(0.);
        for (name, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            cx.update(|_, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| gpui::px(rem));
            });
            cx.run_until_parked();
            workspace.read_with(cx, |workspace, cx| {
                let modal = workspace
                    .active_modal::<TestResultsModal>(cx)
                    .unwrap()
                    .read(cx);
                assert_eq!(modal.selected_failure_message(), Some(linked_failure));
                assert_eq!(modal.results.launch_cwd(), Some(packages[1].as_path()));
                assert_eq!(
                    modal.results.tests[0].navigation_position(),
                    (Some(9), Some(32))
                );
            });
            let message = cx
                .debug_bounds("test-result-failure-message")
                .expect("selected failure");
            let tree = cx.debug_bounds("test-results-tree").expect("results tree");
            assert!(message.size.height > message_height);
            assert!(message.bottom() <= tree.top() + gpui::px(0.5));
            let modal = cx
                .debug_bounds("test-results-modal")
                .expect("presented results");
            let chrome = cx
                .debug_bounds("test-results-chrome")
                .expect("results controls");
            let two_rows =
                cx.update(|window, _| tree::row_height().to_pixels(window.rem_size()) * 2.);
            assert!(
                tree.size.height > gpui::px(36.)
                    && tree.size.height + gpui::px(0.5) >= two_rows
                    && tree.bottom() <= modal.bottom() + gpui::px(0.5)
                    && chrome.bottom() <= tree.top() + gpui::px(0.5)
                    && modal.bottom() <= viewport.height + gpui::px(0.5),
                "{name} at {rem}px: viewport {viewport:?}, modal {modal:?}, controls {chrome:?}, tree {tree:?}",
            );
            let rerun = cx.debug_bounds("rerun-failed-results").unwrap();
            let debug = cx.debug_bounds("debug-selected-test").unwrap();
            assert!(rerun.right() <= debug.left());
            assert!((rerun.top() - debug.top()).abs() <= gpui::px(0.5));
            let copy = cx
                .debug_bounds("copy-test-failure")
                .expect("visible Copy Failure Message");
            assert!(copy.bottom() <= tree.top());
            message_height = message.size.height;

            cx.write_to_clipboard(gpui::ClipboardItem::new_string("sentinel".into()));
            cx.update(|window, cx| window.focus_prev(cx));
            cx.simulate_keystrokes("space");
            cx.simulate_event(gpui::KeyUpEvent {
                keystroke: gpui::Keystroke::parse("space").unwrap(),
            });
            assert_eq!(
                cx.read_from_clipboard()
                    .and_then(|item| item.text())
                    .as_deref(),
                Some(linked_failure)
            );
            cx.update(|window, cx| window.focus_next(cx));
            workspace.update_in(cx, |workspace, window, cx| {
                let modal = workspace
                    .active_modal::<TestResultsModal>(cx)
                    .unwrap()
                    .read(cx);
                assert!(modal.focus_handle.is_focused(window));
            });
        }
        assert!(cx.debug_bounds("debug-selected-test").is_some());
        assert!(cx.debug_bounds("run-selected-suite").is_none());
        cx.simulate_keystrokes("down");
        workspace.read_with(cx, |workspace, cx| {
            let modal = workspace
                .active_modal::<TestResultsModal>(cx)
                .unwrap()
                .read(cx);
            assert_eq!(
                modal.selected_test(),
                Some(1),
                "the skipped row is selected"
            );
        });
        assert!(cx.debug_bounds("test-result-failure-message").is_none());
        assert!(cx.debug_bounds("copy-test-failure").is_none());
        assert!(cx.debug_bounds("debug-selected-test").is_none());
        assert!(cx.debug_bounds("run-selected-suite").is_none());
        cx.simulate_keystrokes("down");
        workspace.read_with(cx, |workspace, cx| {
            let modal = workspace
                .active_modal::<TestResultsModal>(cx)
                .unwrap()
                .read(cx);
            let selected = modal
                .selected_test()
                .expect("a parameterized row is selected");
            assert!(!modal.results.tests[selected].unambiguous);
        });
        assert!(cx.debug_bounds("debug-selected-test").is_none());
        click("rerun-failed-results", cx);

        open_report(1, cx);
        cx.simulate_keystrokes("left");
        workspace.read_with(cx, |workspace, cx| {
            let modal = workspace
                .active_modal::<TestResultsModal>(cx)
                .unwrap()
                .read(cx);
            let row = &modal.tree.rows[modal.tree.selected_id().unwrap()];
            assert!(row.kind == RowKind::Suite);
        });
        assert!(cx.debug_bounds("debug-selected-test").is_none());
        click("run-selected-suite", cx);

        open_report(1, cx);
        cx.update(|window, cx| window.focus_prev(cx));
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        cx.update(|window, cx| {
            assert!(
                workspace
                    .read(cx)
                    .active_modal::<TestResultsModal>(cx)
                    .is_none()
            );
            assert!(sources[1].focus_handle(cx).contains_focused(window, cx));
        });

        // From the tree, Copy Failure Message and the four filters precede
        // Debug in reverse tab order. Run Suite is absent on a test row.
        let focus_debug_button = |cx: &mut VisualTestContext| {
            assert!(cx.debug_bounds("debug-selected-test").is_some());
            for _ in 0..6 {
                cx.update(|window, cx| window.focus_prev(cx));
            }
        };

        open_report(1, cx);
        focus_debug_button(cx);
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        assert!(debug.0.borrow().is_empty());
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_modal::<TestResultsModal>(cx).is_none());
        });

        open_report(1, cx);
        focus_debug_button(cx);
        cx.simulate_keystrokes("space");
        cx.simulate_event(gpui::KeyUpEvent {
            keystroke: gpui::Keystroke::parse("space").unwrap(),
        });
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_modal::<TestResultsModal>(cx).is_none());
        });
        let debug_launches = debug.0.borrow();
        let [(scenario, context, worktree)] = debug_launches.as_slice() else {
            panic!("expected exactly one debug launch");
        };
        assert_eq!(*worktree, Some(worktree_b));
        assert_eq!(context.cwd.as_deref(), Some(packages[1].as_path()));
        assert_eq!(scenario.config["cwd"], json!(packages[1]));
        assert_eq!(scenario.config["env"]["QA_WORKTREE"], json!(roots[1]));
        assert_eq!(scenario.config["pauseForSourceMap"], true);
        assert!(
            scenario
                .label
                .contains(&format!("{}/same path.test.tsx:5", packages[1].display()))
        );
        let inline = scenario.config["runtimeArgs"][1].as_str().unwrap();
        let encoded = inline
            .strip_prefix("import('data:text/javascript;base64,")
            .unwrap()
            .strip_suffix("')")
            .unwrap();
        let driver = String::from_utf8(STANDARD.decode(encoded).unwrap()).unwrap();
        let selection = driver
            .lines()
            .next()
            .unwrap()
            .strip_prefix("const debugTestSelection = ")
            .unwrap()
            .strip_suffix(';')
            .unwrap();
        assert_eq!(
            serde_json::from_str::<Value>(selection).unwrap(),
            json!([expected[1]])
        );

        let tasks = panel.update(cx, |panel, _| panel.captured_test_tasks.take().unwrap());
        assert_eq!(tasks.len(), 2);
        for ((task, pending), label) in tasks
            .into_iter()
            .zip(["Vitest failed tests", "Vitest suite: suite"])
        {
            let _pending = pending.expect("selection files stay alive through launch");
            assert!(task.label.starts_with(label), "{}", task.label);
            assert_eq!(task.command.as_deref(), Some("node"));
            assert_eq!(task.cwd.as_deref(), Some(packages[1].as_path()));
            let argument = shlex::split(&task.args[1]).unwrap();
            let selected: Value =
                serde_json::from_slice(&disk::read(&argument[0]).unwrap()).unwrap();
            assert_eq!(selected, json!([expected[1]]));
        }
        drop(debug_launches);
        panel.update(cx, |panel, _| panel.captured_test_tasks = Some(Vec::new()));

        open_report(1, cx);
        let modal = workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<TestResultsModal>(cx).unwrap()
        });
        modal.update_in(cx, |modal, window, cx| {
            let previous = modal.tree.selected_id();
            modal.activate(previous.unwrap(), window, cx);
            modal.tree.move_by(1);
            modal.cancel_open_on_selection_change(previous);
        });
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_item_as::<editor::Editor>(cx).is_none());
            assert!(workspace.active_modal::<TestResultsModal>(cx).is_some());
        });

        let source_fs = project.read_with(cx, |project, _| project.fs().clone());
        let removed = packages[1].join("same path.test.tsx");
        source_fs
            .remove_file(&removed, Default::default())
            .await
            .unwrap();
        let launch = panel.update_in(cx, |panel, window, cx| {
            let report = sources[1].read(cx).test_results.as_ref().unwrap().clone();
            panel.run_report_tests(
                sources[1].downgrade(),
                report,
                TestRun::Failures,
                window,
                cx,
            )
        });
        let error = launch.await.unwrap_err().to_string();
        assert!(error.contains("reported Vitest test file is missing"));
        assert!(error.contains(&removed.display().to_string()));
        assert!(panel.read_with(cx, |panel, _| {
            panel.captured_test_tasks.as_ref().unwrap().is_empty()
        }));
        source_fs
            .as_fake()
            .insert_file(&removed, b"// fixture".to_vec())
            .await;
        cx.run_until_parked();

        let launch = cx.update(|window, cx| {
            let report = sources[1].read(cx).test_results.as_ref().unwrap().clone();
            let launch = panel.update(cx, |panel, cx| {
                panel.run_report_tests(
                    sources[1].downgrade(),
                    report,
                    TestRun::Failures,
                    window,
                    cx,
                )
            });
            project.update(cx, |project, cx| project.remove_worktree(worktree_b, cx));
            launch
        });
        assert!(
            launch
                .await
                .unwrap_err()
                .to_string()
                .contains("worktree changed")
        );
        let reopened = project
            .update(cx, |project, cx| {
                project.create_worktree(&roots[1], true, cx)
            })
            .await
            .unwrap();
        assert_ne!(
            reopened.read_with(cx, |worktree, _| worktree.id()),
            worktree_b
        );
        cx.run_until_parked();
        cx.simulate_keystrokes("up");
        assert!(cx.debug_bounds("rerun-failed-results").is_none());
        assert!(cx.debug_bounds("debug-selected-test").is_none());
        modal.update_in(cx, |modal, window, cx| modal.debug_selected(window, cx));
        cx.simulate_keystrokes("enter");
        cx.run_until_parked();
        assert!(modal.read_with(cx, |modal, _| modal.source_error));
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_item_as::<editor::Editor>(cx).is_none()
        }));
        assert!(panel.read_with(cx, |panel, _| {
            panel.captured_test_tasks.as_ref().unwrap().is_empty()
        }));
        assert_eq!(debug.0.borrow().len(), 1);
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();

        open_report(0, cx);
        cx.simulate_keystrokes("alt-r");
        cx.run_until_parked();
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<TestResultsModal>(cx).is_none()
        }));
        let tasks = panel.update(cx, |panel, _| panel.captured_test_tasks.take().unwrap());
        assert_eq!(tasks.len(), 1);
        assert_eq!(tasks[0].0.cwd.as_deref(), Some(packages[0].as_path()));
    }

    #[gpui::test]
    async fn test_vitest_debug_prefers_the_nested_visible_worktree(cx: &mut gpui::TestAppContext) {
        let app = cx.update(workspace::AppState::test);
        let fs = app.fs.as_fake();
        fs.insert_tree(
            "/fixture",
            serde_json::json!({ "linked": { "calc.test.ts": "test code" }, "base.test.ts": "test" }),
        )
        .await;
        let project = Project::test(fs, [Path::new("/fixture")], cx).await;
        let base = project.read_with(cx, |project, cx| {
            project.visible_worktrees(cx).next().unwrap()
        });
        let store = project.read_with(cx, |project, _| project.worktree_store());
        let linked = store
            .update(cx, |store, cx| {
                store.create_worktree(Path::new("/fixture/linked"), true, cx)
            })
            .await
            .unwrap();
        assert_ne!(base, linked);
        project.read_with(cx, |project, cx| {
            assert_eq!(
                debug_worktree_for_test(project, Path::new("/fixture/linked/calc.test.ts"), cx),
                Some(linked.read(cx).id()),
            );
            assert_eq!(
                debug_worktree_for_test(project, Path::new("/fixture/base.test.ts"), cx),
                Some(base.read(cx).id()),
            );
        });
    }

    #[gpui::test]
    fn test_failure_controls_keep_navigation_in_the_current_report(cx: &mut gpui::TestAppContext) {
        use gpui::Modifiers;

        editor::test::use_production_assets(cx);
        cx.update(workspace::AppState::test);
        cx.update(|cx| {
            let islands = cx
                .asset_source()
                .load("themes/islands/islands.json")
                .unwrap()
                .unwrap();
            theme_settings::load_user_theme(&theme::ThemeRegistry::global(cx), &islands).unwrap();
        });
        let failed_case = |root| {
            let mut failed = case(root, TestOutcome::Failed);
            failed.duration_ms = Some(17);
            failed.hierarchy = Some(TestHierarchy {
                name: failed.name.clone(),
                suites: ["outer", "inner"]
                    .map(|name| TestSuite {
                        id: name.into(),
                        name: name.into(),
                    })
                    .into(),
            });
            failed
        };
        let report = TestResults::for_test(vec![
            failed_case("/fixtures/checkout A/repo"),
            failed_case("/fixtures/checkout B/repo"),
            case("/fixtures/checkout A/repo", TestOutcome::Passed),
            case("/fixtures/checkout B/repo", TestOutcome::Skipped),
        ]);
        let prior =
            TestResults::for_test(vec![case("/fixtures/checkout B/repo", TestOutcome::Passed)]);
        let (modal, cx) = cx.add_window_view(|window, cx| {
            let modal =
                TestResultsModal::with_history(vec![report, prior], WeakEntity::new_invalid(), cx);
            modal.focus_handle.focus(window, cx);
            modal
        });
        cx.simulate_resize(gpui::size(px(1000.), px(700.)));
        let tree_focus = modal.read_with(cx, |modal, _| modal.focus_handle.clone());
        let click = |selector, cx: &mut gpui::VisualTestContext| {
            let button = cx
                .debug_bounds(selector)
                .expect("mounted test results control");
            cx.simulate_click(button.center(), Modifiers::none());
            cx.run_until_parked();
        };
        let selected =
            |cx: &gpui::VisualTestContext| modal.read_with(cx, |modal, _| modal.selected_test());
        for (theme, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            cx.update(|_, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(theme).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            let tree = cx.debug_bounds("test-results-tree").unwrap();
            assert!(tree.size.height > gpui::px(36.));
            let previous = cx.debug_bounds("previous-test-failure").unwrap();
            let next = cx.debug_bounds("next-test-failure").unwrap();
            assert!(previous.right() <= next.left());
            assert!(next.bottom() <= tree.top());
            assert_eq!(selected(cx), Some(0));
            let expected_selection =
                cx.update(|_, cx| tree::row_colors_for_focus(cx, true, true).selected);
            let row_selector = "test-result-selected-row";
            let row = cx.debug_bounds(row_selector).unwrap();
            let duration = cx.debug_bounds("test-result-selected-duration").unwrap();
            assert!((row.size.height - px(24. * rem / 13.)).abs() <= px(0.5));
            assert!(duration.left() >= row.left() && duration.right() <= row.right());
            assert!(
                cx.painted_quads(row_selector)
                    .iter()
                    .any(|quad| { quad.background.as_solid() == Some(expected_selection) })
            );

            cx.simulate_keystrokes("left left left left");
            assert_eq!(selected(cx), None);
            click("previous-test-failure", cx);
            assert_eq!(selected(cx), Some(1));
            click("next-test-failure", cx);
            assert_eq!(selected(cx), Some(0));
            cx.update(|window, _| assert!(tree_focus.is_focused(window)));

            // Four outcome filters precede the tree in reverse tab order.
            for _ in 0..5 {
                cx.update(|window, cx| window.focus_prev(cx));
            }
            cx.simulate_keystrokes("space");
            cx.simulate_event(gpui::KeyUpEvent {
                keystroke: gpui::Keystroke::parse("space").unwrap(),
            });
            assert_eq!(selected(cx), Some(1));
            cx.update(|window, _| assert!(tree_focus.is_focused(window)));
            cx.simulate_keystrokes("shift-f2");
            assert_eq!(selected(cx), Some(0));

            cx.simulate_keystrokes("pagedown");
            click("next-test-failure", cx);
            cx.simulate_keystrokes("f2 shift-f2");
            modal.read_with(cx, |modal, _| {
                assert_eq!(modal.results.tests[0].outcome, TestOutcome::Passed);
                assert!(modal.tree.failure_target(true).is_none());
                assert!(modal.tree.failure_target(false).is_none());
            });
            cx.simulate_keystrokes("pageup");
            assert_eq!(selected(cx), Some(0));

            let expand = cx.debug_bounds("expand-test-tree").unwrap();
            let collapse = cx.debug_bounds("collapse-test-tree").unwrap();
            let passed = cx.debug_bounds("show-passed-tests").unwrap();
            let skipped = cx.debug_bounds("show-skipped-tests").unwrap();
            assert!(expand.right() <= collapse.left());
            assert!(passed.right() <= skipped.left());
            assert!(skipped.bottom() <= previous.top());

            click("collapse-test-tree", cx);
            modal.read_with(cx, |modal, _| {
                assert_eq!(modal.tree.visible.len(), 2);
                assert_eq!(modal.tree.expansion_availability(), (true, false));
            });
            cx.update(|window, _| assert!(tree_focus.is_focused(window)));
            cx.simulate_keystrokes("f2 f2");
            assert_eq!(selected(cx), Some(1));
            click("expand-test-tree", cx);
            assert_eq!(selected(cx), Some(1));

            // The four quick filters, two failure buttons, and Show Skipped
            // are between the tree and Show Passed in reverse tab order.
            for _ in 0..8 {
                cx.update(|window, cx| window.focus_prev(cx));
            }
            cx.simulate_keystrokes("space");
            cx.simulate_event(gpui::KeyUpEvent {
                keystroke: gpui::Keystroke::parse("space").unwrap(),
            });
            modal.read_with(cx, |modal, _| {
                assert!(!modal.tree.filter.passed);
                assert!(modal.tree.filter.skipped);
                assert!(modal.tree.visible.iter().any(|&id| {
                    matches!(
                        modal.tree.rows[id].kind,
                        RowKind::Test(_, TestOutcome::Skipped)
                    )
                }));
                assert!(!modal.tree.visible.iter().any(|&id| {
                    matches!(
                        modal.tree.rows[id].kind,
                        RowKind::Test(_, TestOutcome::Passed)
                    )
                }));
            });
            click("show-skipped-tests", cx);
            modal.read_with(cx, |modal, _| {
                assert!(modal.tree.filter == OutcomeFilter::only(Some(TestOutcome::Failed)));
                assert_eq!(
                    modal
                        .tree
                        .visible
                        .iter()
                        .filter_map(|&id| match modal.tree.rows[id].kind {
                            RowKind::Test(test, _) => Some(test),
                            _ => None,
                        })
                        .collect::<Vec<_>>(),
                    [0, 1],
                );
            });
            click("collapse-test-tree", cx);
            cx.simulate_keystrokes("pagedown");
            modal.read_with(cx, |modal, _| {
                assert!(modal.tree.visible.is_empty());
                assert_eq!(modal.tree.expansion_availability(), (false, false));
            });
            click("expand-test-tree", cx);
            cx.simulate_keystrokes("pageup f2");
            assert_eq!(selected(cx), Some(1), "restore the collapsed checkout B");
            click("show-passed-tests", cx);
            click("show-skipped-tests", cx);
            click("expand-test-tree", cx);
            cx.simulate_keystrokes("shift-f2");
            assert_eq!(selected(cx), Some(0));
        }

        cx.simulate_resize(gpui::size(px(350.), px(670.)));
        cx.run_until_parked();
        let chrome = cx.debug_bounds("test-results-chrome").unwrap();
        for selector in [
            "previous-test-failure",
            "next-test-failure",
            "test-result-filter-all",
            "test-result-filter-failed",
            "test-result-filter-passed",
            "test-result-filter-skipped",
        ] {
            let control = cx
                .debug_bounds(selector)
                .expect("mounted narrow-window control");
            assert!(control.left() >= chrome.left() && control.right() <= chrome.right());
        }
        cx.simulate_keystrokes("f2");
        assert_eq!(selected(cx), Some(1));
        let inactive = cx.update(|window, cx| {
            window.focus_prev(cx);
            assert!(!tree_focus.is_focused(window));
            tree::row_colors_for_focus(cx, true, false).selected
        });
        cx.run_until_parked();
        assert!(
            cx.painted_quads("test-result-selected-row")
                .iter()
                .any(|quad| { quad.background.as_solid() == Some(inactive) })
        );
        cx.update(|window, cx| window.focus_next(cx));
        cx.simulate_keystrokes("pagedown end");
        assert_eq!(selected(cx), Some(0));
        assert!(cx.debug_bounds("test-result-selected-row").is_some());
        assert!(cx.debug_bounds("test-result-selected-duration").is_none());
    }

    #[gpui::test]
    fn test_result_filter_can_be_selected_from_the_keyboard(cx: &mut gpui::TestAppContext) {
        cx.update(workspace::AppState::test);
        let report = TestResults::for_test(vec![
            case("/fixtures/linked", TestOutcome::Failed),
            case("/fixtures/linked", TestOutcome::Skipped),
        ]);
        let (modal, cx) = cx.add_window_view(|window, cx| {
            let modal = TestResultsModal::with_history(vec![report], WeakEntity::new_invalid(), cx);
            modal.focus_handle.focus(window, cx);
            modal
        });
        cx.update(|window, cx| window.focus_prev(cx));
        cx.simulate_keystrokes("space");
        cx.simulate_event(gpui::KeyUpEvent {
            keystroke: gpui::Keystroke::parse("space").unwrap(),
        });
        modal.read_with(cx, |modal, _| {
            assert!(modal.tree.filter == OutcomeFilter::only(Some(TestOutcome::Skipped)));
            assert_eq!(modal.selected_test(), Some(1));
        });
        let tree_focus = modal.read_with(cx, |modal, _| modal.focus_handle.clone());
        cx.update(|window, cx| {
            window.focus_next(cx);
            assert!(tree_focus.is_focused(window));
        });
    }

    #[test]
    fn test_history_restores_the_selected_failed_suite_only_in_its_report() {
        use crate::test_results::{TestHierarchy, TestSuite};

        let mut failed = case("/fixtures/checkout A", TestOutcome::Failed);
        failed.hierarchy = Some(TestHierarchy {
            name: "same test".into(),
            suites: vec![TestSuite {
                id: "suite".into(),
                name: "failed suite".into(),
            }],
        });
        let newest = TestResults::for_test(vec![failed]);
        let older = TestResults::for_test(vec![case("/fixtures/checkout B", TestOutcome::Passed)]);
        let mut tree = tree_for_report(&newest);
        let suite = tree
            .rows
            .iter()
            .position(|row| row.kind == RowKind::Suite)
            .unwrap();
        tree.select_id(suite);
        tree.toggle(suite);
        let mut history = ResultHistoryCursor {
            reports: vec![newest, older],
            index: 0,
            navigation: HashMap::new(),
        };
        let report = history.navigate(1, &mut tree).unwrap();
        assert_eq!(report.tests[0].outcome, TestOutcome::Passed);
        assert!(tree.rows.iter().all(|row| row.kind != RowKind::Suite));
        let report = history.navigate(-1, &mut tree).unwrap();
        assert_eq!(report.tests[0].outcome, TestOutcome::Failed);
        assert_eq!(tree.selected_id(), Some(suite));
        assert!(!tree.rows[suite].expanded);
        assert_eq!(tree.suite_tests(suite), Some(vec![0]));
    }

    #[test]
    fn test_result_history_stays_within_report_boundaries() {
        let mut history = ResultHistoryCursor {
            reports: vec![
                TestResults::for_test(Vec::new()),
                TestResults::for_test(Vec::new()),
            ],
            index: 0,
            navigation: HashMap::new(),
        };
        assert!(!history.step(-1));
        assert!(history.step(1));
        assert_eq!(history.index, 1);
        assert!(!history.step(1));
        assert!(history.step(-1));
        assert_eq!(history.index, 0);
    }
}
