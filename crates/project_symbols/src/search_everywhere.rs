use std::{
    cell::RefCell,
    collections::HashMap,
    path::Path,
    rc::Rc,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
};

use command_palette_hooks::CommandPaletteFilter;
use editor::Editor;
use file_icons::FileIcons;
use fuzzy_nucleo::{Case, LengthPenalty, StringMatchCandidate};
use gpui::{
    Action, App, Context, DismissEvent, Entity, FocusHandle, Focusable, FontWeight, HighlightStyle,
    Role, Task, TaskExt, WeakEntity, Window, actions,
};
use language::{HighlightedTextBuilder, SymbolKind};
use picker::{Picker, PickerDelegate, PreviewUpdate};
use project::{
    Candidates, PathMatchCandidateSet, Project, ProjectPath, Symbol, WorktreeId,
    lsp_store::SymbolLocation,
};
use util::{
    ResultExt,
    paths::{PathWithPosition, is_absolute},
    rel_path::RelPath,
};
use workspace::{
    Workspace,
    ui::{
        HighlightedLabel, KeyBinding, KeybindingHint, ListItem, Tooltip,
        islands::{popup, tokens},
        prelude::*,
        utils::calculate_contrast_ratio,
    },
};

actions!(
    search_everywhere,
    [
        Toggle,
        /// Search the project for classes, interfaces, enums, and structs.
        FindClasses,
        FindFiles,
        FindSymbols,
        FindActions,
        NextTab,
        PreviousTab
    ]
);

const MIXED_RESULT_LIMIT: usize = 12;
const SCOPED_RESULT_LIMIT: usize = 100;
const RESULT_METADATA_WIDTH_RATIO: f32 = 0.4;

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
enum Scope {
    All,
    Classes,
    Files,
    Symbols,
    Actions,
}

const TABS: [Scope; 5] = [
    Scope::All,
    Scope::Classes,
    Scope::Files,
    Scope::Symbols,
    Scope::Actions,
];

impl Scope {
    fn includes(self, scope: Self) -> bool {
        self == Self::All || self == scope
    }
    fn label(self) -> &'static str {
        match self {
            Self::All => "All",
            Self::Classes => "Classes",
            Self::Files => "Files",
            Self::Symbols => "Symbols",
            Self::Actions => "Actions",
        }
    }
}

enum Hit {
    File(ProjectPath, String, Option<(u32, u32)>, Vec<usize>),
    Symbol(Symbol),
    Action(usize, Vec<usize>),
}

// Matching highlights and display labels can change without changing the selected result.
enum HitIdentity {
    File(ProjectPath, Option<(u32, u32)>),
    Symbol(Box<Symbol>),
    Action(usize),
}

impl HitIdentity {
    fn matches(&self, hit: &Hit) -> bool {
        match (self, hit) {
            (Self::File(path, location), Hit::File(other, _, other_location, _)) => {
                path == other && location == other_location
            }
            (Self::Symbol(symbol), Hit::Symbol(other)) => {
                symbol.path == other.path
                    && symbol.range == other.range
                    && symbol.name == other.name
                    && symbol.source_language_server_id == other.source_language_server_id
                    && symbol.source_worktree_id == other.source_worktree_id
            }
            (Self::Action(index), Hit::Action(other, _)) => index == other,
            _ => false,
        }
    }
}

impl Hit {
    fn identity(&self) -> HitIdentity {
        match self {
            Self::File(path, _, location, _) => HitIdentity::File(path.clone(), *location),
            Self::Symbol(symbol) => HitIdentity::Symbol(Box::new(symbol.clone())),
            Self::Action(index, _) => HitIdentity::Action(*index),
        }
    }
}

// The matcher returns byte offsets in the unsplit display text.
fn result_label(text: &str, start: usize, positions: &[usize]) -> HighlightedLabel {
    HighlightedLabel::new(
        text.to_owned(),
        positions
            .iter()
            .filter_map(|&position| {
                let position = position.checked_sub(start)?;
                (position < text.len() && text.is_char_boundary(position)).then_some(position)
            })
            .collect(),
    )
    .single_line()
}

fn file_result_detail(parent: &str, worktree_hint: Option<&str>) -> String {
    match (parent, worktree_hint) {
        ("", Some(hint)) => hint.to_owned(),
        (_, Some(hint)) => format!("{parent} · {hint}"),
        (_, None) => parent.to_owned(),
    }
}

fn result_detail_label(
    detail: &str,
    matched_prefix_len: usize,
    positions: &[usize],
) -> HighlightedLabel {
    let positions: Vec<_> = positions
        .iter()
        .copied()
        .filter(|&position| position < matched_prefix_len)
        .collect();
    result_label(detail, 0, &positions)
}

fn selected_result_highlight(selected: bool, cx: &App) -> Option<HighlightStyle> {
    if !selected {
        return None;
    }

    let colors = cx.theme().colors();
    let selection = colors
        .panel_active_selection_background
        .unwrap_or(colors.ghost_element_selected);
    // Keep matched characters distinct when the accent is too faint on the selected row.
    (calculate_contrast_ratio(colors.text_accent, selection) < 4.5).then_some(HighlightStyle {
        color: Some(colors.text),
        font_weight: Some(FontWeight::SEMIBOLD),
        ..Default::default()
    })
}

type LastQueries = Rc<RefCell<HashMap<Scope, String>>>;

struct Search {
    project: Entity<Project>,
    workspace: WeakEntity<Workspace>,
    previous_focus: Option<FocusHandle>,
    origin_worktree: Option<WorktreeId>,
    last_queries: Option<LastQueries>,
    actions: Vec<Box<dyn Action>>,
    names: Arc<Vec<StringMatchCandidate>>,
    recent_files: Vec<(ProjectPath, String)>,
    scope: Scope,
    include_ignored: bool,
    searching: bool,
    hits: Vec<Hit>,
    selected: usize,
    selection_query: String,
    selection_by_scope: HashMap<Scope, HitIdentity>,
    cancel: Arc<AtomicBool>,
}

impl Search {
    fn restore_selection(&mut self) {
        if let Some(identity) = self.selection_by_scope.get(&self.scope)
            && let Some(index) = self.hits.iter().position(|hit| identity.matches(hit))
        {
            self.selected = index;
        }
    }
}

fn switch_scope(
    picker: &mut Picker<Search>,
    scope: Scope,
    window: &mut Window,
    cx: &mut Context<Picker<Search>>,
) {
    if picker.query_has_marked_text(cx) {
        return;
    }
    let search = &mut picker.delegate;
    if scope != search.scope {
        if let Some(hit) = search.hits.get(search.selected) {
            search
                .selection_by_scope
                .entry(search.scope)
                .or_insert_with(|| hit.identity());
        }
        search.scope = scope;
        picker.refresh(window, cx);
    }
    window.focus(&picker.focus_handle(cx), cx);
}

fn cycle_scope(
    picker: &mut Picker<Search>,
    step: usize,
    window: &mut Window,
    cx: &mut Context<Picker<Search>>,
) {
    if picker.query_has_marked_text(cx) {
        cx.propagate();
        return;
    }
    let index = TABS
        .iter()
        .position(|scope| *scope == picker.delegate.scope)
        .unwrap();
    switch_scope(picker, TABS[(index + step) % TABS.len()], window, cx);
}

fn toggle_ignored_files(
    picker: &mut Picker<Search>,
    window: &mut Window,
    cx: &mut Context<Picker<Search>>,
) {
    if !picker.delegate.scope.includes(Scope::Files) || picker.query_has_marked_text(cx) {
        return;
    }
    if !picker
        .delegate
        .workspace
        .upgrade()
        .is_some_and(|workspace| is_origin_workspace(&workspace, window, cx))
    {
        return;
    }
    picker.delegate.include_ignored = !picker.delegate.include_ignored;
    picker.refresh(window, cx);
    window.focus(&picker.focus_handle(cx), cx);
}

pub(super) fn init(cx: &mut App) {
    cx.observe_new(|workspace: &mut Workspace, _, _: &mut Context<Workspace>| {
        let last_queries = LastQueries::default();
        register_search_action::<Toggle>(workspace, Scope::All, &last_queries);
        register_search_action::<FindClasses>(workspace, Scope::Classes, &last_queries);
        register_search_action::<FindFiles>(workspace, Scope::Files, &last_queries);
        register_search_action::<FindSymbols>(workspace, Scope::Symbols, &last_queries);
        register_search_action::<FindActions>(workspace, Scope::Actions, &last_queries);
    })
    .detach();
}

fn register_search_action<A: Action>(
    workspace: &mut Workspace,
    scope: Scope,
    last_queries: &LastQueries,
) {
    let last_queries = last_queries.clone();
    workspace.register_action(move |workspace, _: &A, window, cx| {
        open_search(workspace, scope, &last_queries, window, cx);
    });
}

fn islands_search(cx: &App) -> bool {
    matches!(cx.theme().name.as_ref(), "Islands Light" | "Islands Dark")
}

fn open_search(
    workspace: &mut Workspace,
    scope: Scope,
    last_queries: &LastQueries,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let islands = islands_search(cx);
    if (islands || scope != Scope::All)
        && let Some(picker) = workspace.active_modal::<Picker<Search>>(cx)
    {
        picker.update(cx, |picker, cx| {
            if islands && picker.delegate.scope == scope {
                toggle_ignored_files(picker, window, cx);
            } else if !picker.query_has_marked_text(cx) {
                switch_scope(picker, scope, window, cx);
            }
        });
        return;
    }
    let project = workspace.project().clone();
    let origin_worktree = workspace
        .active_item(cx)
        .and_then(|item| item.project_path(cx))
        .map(|path| path.worktree_id);
    let workspace_handle = cx.entity().downgrade();
    let recent_files = recent_files(workspace, project.read(cx), cx);
    let last_queries = islands.then(|| last_queries.clone());
    workspace.toggle_modal(window, cx, move |window, cx| {
        let initial_query = last_queries
            .as_ref()
            .and_then(|history| history.borrow().get(&scope).cloned());
        let previous_focus = window.focused(cx);
        let filter = CommandPaletteFilter::try_global(cx);
        let mut actions = window.available_actions(cx);
        actions.retain(|action| !filter.is_some_and(|filter| filter.is_hidden(action.as_ref())));
        actions.sort_by_key(|action| action.name());
        let names = Arc::new(
            actions
                .iter()
                .enumerate()
                .map(|(index, action)| {
                    StringMatchCandidate::new(
                        index,
                        command_palette::humanize_action_name(action.name()),
                    )
                })
                .collect(),
        );
        let delegate = Search {
            workspace: workspace_handle,
            project: project.clone(),
            previous_focus,
            origin_worktree,
            last_queries,
            actions,
            names,
            recent_files,
            scope,
            include_ignored: false,
            searching: false,
            hits: Vec::new(),
            selected: 0,
            selection_query: String::new(),
            selection_by_scope: HashMap::new(),
            cancel: Arc::default(),
        };
        let picker = if islands {
            let preview = picker_preview::editor_preview(project, window, cx);
            Picker::uniform_list_with_preview(delegate, preview, window, cx)
        } else {
            Picker::uniform_list(delegate, window, cx)
        };
        if let Some(query) = initial_query {
            picker.set_query(&query, window, cx);
            picker.select_query(window, cx);
        }
        picker
    });
}

#[derive(Debug)]
struct SearchOriginChanged;

impl std::fmt::Display for SearchOriginChanged {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("The Search Everywhere origin is no longer focused")
    }
}

impl std::error::Error for SearchOriginChanged {}

fn duplicate_worktree_hint(project: &Project, id: WorktreeId, cx: &App) -> Option<String> {
    let source = project.worktree_for_id(id, cx)?;
    let source = source.read(cx);
    project
        .worktree_store()
        .read(cx)
        .visible_worktrees_and_single_files(cx)
        .any(|tree| {
            let tree = tree.read(cx);
            tree.id() != id && tree.root_name() == source.root_name()
        })
        .then(|| {
            let root = source.abs_path();
            root.parent()
                .unwrap_or(&root)
                .to_string_lossy()
                .into_owned()
        })
}

fn is_origin_workspace(workspace: &Entity<Workspace>, window: &Window, cx: &App) -> bool {
    window
        .root::<workspace::MultiWorkspace>()
        .flatten()
        .is_none_or(|multi| multi.read(cx).workspace() == workspace)
}

fn is_search_origin_focused(
    workspace: &Entity<Workspace>,
    previous_focus: Option<&FocusHandle>,
    window: &Window,
    cx: &App,
) -> bool {
    window.is_window_active()
        && is_origin_workspace(workspace, window, cx)
        && previous_focus.is_none_or(|focus| focus.is_focused(window))
}

fn recent_files(workspace: &Workspace, project: &Project, cx: &App) -> Vec<(ProjectPath, String)> {
    let include_root_name = project
        .worktree_store()
        .read(cx)
        .visible_worktrees_and_single_files(cx)
        .count()
        > 1;
    let path_style = project.path_style(cx);

    workspace
        .recent_navigation_history_iter(cx)
        .filter_map(|(path, _)| {
            let entry = project.entry_for_path(&path, cx)?;
            if !entry.is_file() {
                return None;
            }
            let worktree = project.worktree_for_id(path.worktree_id, cx)?;
            let label = if include_root_name || path.path.is_empty() {
                worktree
                    .read(cx)
                    .root_name()
                    .join(&path.path)
                    .display(path_style)
                    .into_owned()
            } else {
                path.path.display(path_style).into_owned()
            };
            Some((path, label))
        })
        .take(SCOPED_RESULT_LIMIT)
        .collect()
}

impl Drop for Search {
    fn drop(&mut self) {
        self.cancel.store(true, Ordering::Release);
    }
}

fn is_type_symbol(kind: &SymbolKind) -> bool {
    matches!(
        kind,
        SymbolKind::Class | SymbolKind::Interface | SymbolKind::Enum | SymbolKind::Struct
    )
}

impl PickerDelegate for Search {
    type ListItem = ListItem;
    fn name() -> &'static str {
        "Search Everywhere"
    }
    fn match_count(&self) -> usize {
        self.hits.len()
    }
    fn select_on_hover_in(&self, cx: &App) -> bool {
        !islands_search(cx)
    }
    fn selected_index(&self) -> usize {
        self.selected
    }
    fn set_selected_index(&mut self, index: usize, _: &mut Window, _: &mut Context<Picker<Self>>) {
        self.selected = index;
        if let Some(hit) = self.hits.get(index) {
            self.selection_by_scope.insert(self.scope, hit.identity());
        }
    }
    fn placeholder_text(&self, _: &mut Window, _: &mut App) -> Arc<str> {
        "Search Everywhere".into()
    }
    fn no_matches_text(&self, _: &mut Window, cx: &mut App) -> Option<SharedString> {
        Some(
            if !islands_search(cx) {
                "No matches"
            } else if self.searching {
                "Searching…"
            } else if !self.selection_query.trim().is_empty() {
                "Nothing found"
            } else {
                match self.scope {
                    Scope::All => "No recent files or actions",
                    Scope::Classes => "Search classes",
                    Scope::Files => "No recent files",
                    Scope::Symbols => "Search symbols",
                    Scope::Actions => "No available actions",
                }
            }
            .into(),
        )
    }

    fn dismissed(&mut self, _: &mut Window, _: &mut Context<Picker<Self>>) {}

    fn on_modal_dismiss(&mut self, query: String) {
        self.cancel.store(true, Ordering::Release);
        if let Some(history) = &self.last_queries
            && !query.trim().is_empty()
        {
            let mut history = history.borrow_mut();
            if self.scope != Scope::All {
                history.insert(self.scope, query.clone());
            }
            history.insert(Scope::All, query);
        }
    }

    fn render_editor(
        &self,
        editor: &Arc<dyn picker::ErasedEditor>,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<gpui::Div> {
        let islands = islands_search(cx);
        let query = if islands {
            editor.render_with_font_size(window, cx, rems(1.))
        } else {
            editor.render(window, cx)
        };
        Some(
            v_flex()
                .key_context("SearchEverywhere")
                .on_action(cx.listener(|picker, _: &NextTab, window, cx| {
                    cycle_scope(picker, 1, window, cx);
                }))
                .on_action(cx.listener(|picker, _: &PreviousTab, window, cx| {
                    cycle_scope(picker, TABS.len() - 1, window, cx);
                }))
                .child(
                    h_flex()
                        .id("search-everywhere-tabs")
                        .debug_selector(|| "search-everywhere-tabs".into())
                        .border_b_1()
                        .border_color(cx.theme().colors().border_variant)
                        .role(Role::TabList)
                        .aria_label("Search Scope")
                        .pl(tokens::scaled(tokens::SPACING_SM))
                        .pr(tokens::scaled(9.))
                        .pt(tokens::scaled(tokens::SPACING_XS))
                        .flex_wrap()
                        .children(TABS.map(|scope| {
                            popup::scope_tab_with_selected_surface(
                                scope.label(),
                                scope.label(),
                                self.scope == scope,
                                cx,
                            )
                            .debug_selector(move || format!("search-scope-{}", scope.label()))
                            .on_click(cx.listener(
                                move |picker, _, window, cx| {
                                    switch_scope(picker, scope, window, cx)
                                },
                            ))
                        })),
                )
                // New UI uses the popup surface with an inset horizontal rule
                // between the input and results (PopupUtil).
                .child(
                    h_flex()
                        .debug_selector(|| "search-everywhere-field".into())
                        .min_h(tokens::scaled(29.))
                        .mx(tokens::scaled(12.))
                        .px(tokens::scaled(2.))
                        .py(tokens::scaled(6.))
                        .gap(tokens::scaled(tokens::SPACING_SM + tokens::SPACING_XS))
                        .border_b_1()
                        .border_color(cx.theme().colors().border_variant)
                        .child(
                            div()
                                .flex_none()
                                .debug_selector(|| "search-everywhere-field-icon".into())
                                .child(
                                    Icon::new(IconName::MagnifyingGlass)
                                        .size(if islands {
                                            IconSize::Custom(tokens::scaled(tokens::ICON_SIZE))
                                        } else {
                                            IconSize::Small
                                        })
                                        .color(Color::Muted),
                                ),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w_0()
                                .debug_selector(|| "search-everywhere-query-editor".into())
                                .child(query),
                        ),
                ),
        )
    }

    fn render_footer(
        &self,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<AnyElement> {
        let focus = window.focused(cx)?;
        let islands = islands_search(cx);
        let colors = cx.theme().colors();
        let background = if islands {
            colors.elevated_surface_background
        } else {
            colors.surface_background
        };
        let hints = [
            ("menu::SelectNext", "Next Result"),
            ("search_everywhere::NextTab", "Next Tab"),
            ("search_everywhere::PreviousTab", "Previous Tab"),
            (
                "menu::Confirm",
                if self.scope == Scope::Actions {
                    "Run"
                } else {
                    "Open"
                },
            ),
            ("menu::Cancel", "Close"),
        ]
        .into_iter()
        .chain(
            (islands && self.scope != Scope::Actions)
                .then_some(("picker::TogglePreview", "Preview")),
        )
        .filter_map(|(name, label)| {
            let action = cx.build_action(name, None).log_err()?;
            let binding = KeyBinding::for_action_in(action.as_ref(), &focus, cx);
            binding.has_binding(window).then(|| {
                let key = KeybindingHint::new(binding, background);
                if islands {
                    h_flex()
                        .flex_none()
                        .debug_selector(move || format!("search-footer-hint-{name}"))
                        .gap(tokens::scaled(4.))
                        .child(key)
                        .child(
                            Label::new(label)
                                .size(LabelSize::Small)
                                .color(Color::Muted)
                                .single_line(),
                        )
                        .into_any_element()
                } else {
                    key.suffix(label).into_any_element()
                }
            })
        })
        .collect::<Vec<_>>();

        let files_scope = (self.scope.includes(Scope::Files) && (islands || self.include_ignored))
            .then(|| {
                let (id, label, action) = if self.include_ignored {
                    (
                        "search-files-with-ignored",
                        "Includes ignored files",
                        "Exclude ignored files",
                    )
                } else {
                    (
                        "search-files-project",
                        "Project files",
                        "Include ignored files",
                    )
                };
                if islands {
                    Button::new(id, label)
                        .debug_selector(move || id.into())
                        .style(ButtonStyle::Subtle)
                        .size(ButtonSize::Compact)
                        .label_size(LabelSize::Small)
                        .toggle_state(self.include_ignored)
                        .aria_description(action)
                        .tooltip(Tooltip::text(action))
                        .on_click(cx.listener(|picker, _, window, cx| {
                            toggle_ignored_files(picker, window, cx);
                        }))
                        .into_any_element()
                } else {
                    div()
                        .debug_selector(move || id.into())
                        .child(Label::new(label).size(LabelSize::Small).single_line())
                        .into_any_element()
                }
            });
        if hints.is_empty() && files_scope.is_none() {
            return None;
        }
        Some(
            popup::footer(cx)
                .debug_selector(|| "search-everywhere-footer".into())
                .px(tokens::scaled(20.))
                .py(tokens::scaled(6.))
                .children(files_scope)
                .children(hints)
                .into_any_element(),
        )
    }

    fn keep_pending_confirmation_on_refresh(&self) -> bool {
        false
    }

    fn try_get_preview_data_for_match(&self, cx: &App) -> Option<PreviewUpdate> {
        if !islands_search(cx) {
            return None;
        }
        match self.hits.get(self.selected)? {
            Hit::File(path, _, _, _) => Some(PreviewUpdate::from_project_path(path.clone())),
            Hit::Symbol(symbol) => Some(PreviewUpdate::from_symbol(symbol.clone())),
            Hit::Action(_, _) => {
                let mut message = HighlightedTextBuilder::default();
                message.push_plain("No preview for actions");
                Some(PreviewUpdate::message(message.build()))
            }
        }
    }

    fn finalize_update_matches(
        &mut self,
        _: String,
        _: std::time::Duration,
        _: &mut Window,
        _: &mut Context<Picker<Self>>,
    ) -> bool {
        self.hits.get(self.selected).is_some_and(|hit| {
            self.selection_by_scope
                .get(&self.scope)
                .is_none_or(|identity| identity.matches(hit))
        })
    }

    fn update_matches(
        &mut self,
        query: String,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Task<()> {
        self.cancel.store(true, Ordering::Release);
        self.cancel = Arc::default();
        self.selected = 0;
        self.hits.clear();
        if self.selection_query != query {
            self.selection_by_scope.clear();
            self.selection_query.clone_from(&query);
        }
        let scope = self.scope;
        let limit = if scope == Scope::All {
            MIXED_RESULT_LIMIT
        } else {
            SCOPED_RESULT_LIMIT
        };

        self.searching = !query.trim().is_empty();
        if !self.searching {
            if scope.includes(Scope::Files) {
                self.hits.extend(
                    self.recent_files.iter().take(limit).map(|(path, label)| {
                        Hit::File(path.clone(), label.clone(), None, Vec::new())
                    }),
                );
            }
            if scope.includes(Scope::Actions) {
                self.hits.extend(
                    self.names
                        .iter()
                        .take(limit)
                        .map(|candidate| Hit::Action(candidate.id, Vec::new())),
                );
            }
            self.restore_selection();
            return Task::ready(());
        }

        let cancel = self.cancel.clone();
        let project = self.project.read(cx);
        let path_style = project.path_style(cx);
        let worktrees = project
            .worktree_store()
            .read(cx)
            .visible_worktrees_and_single_files(cx)
            .collect::<Vec<_>>();
        let include_root_name = worktrees.len() > 1;
        let parsed = PathWithPosition::parse_str(&query);
        let location = parsed
            .row
            .filter(|_| scope.includes(Scope::Files))
            .and_then(|row| {
                let raw = Path::new(query.trim());
                let literal_file = if is_absolute(query.trim(), path_style) {
                    project
                        .project_path_for_absolute_path(raw, cx)
                        .and_then(|path| project.entry_for_path(&path, cx))
                        .is_some_and(|entry| entry.is_file())
                } else {
                    RelPath::new(raw, path_style).is_ok_and(|relative| {
                        worktrees.iter().any(|tree| {
                            tree.read(cx)
                                .entry_for_path(&relative)
                                .is_some_and(|entry| entry.is_file())
                        })
                    })
                };
                (!literal_file).then_some((
                    row.saturating_sub(1),
                    parsed.column.unwrap_or(1).saturating_sub(1),
                ))
            });
        let mut sets: Vec<_> = worktrees
            .into_iter()
            .map(|tree| {
                let tree = tree.read(cx);
                PathMatchCandidateSet {
                    snapshot: tree.snapshot(),
                    include_root_name,
                    // Broaden the existing snapshot only. Scan exclusions,
                    // visible worktrees and the other contributors keep their own rules.
                    include_ignored: self.include_ignored
                        || tree.root_entry().is_some_and(|entry| entry.is_ignored),
                    candidates: Candidates::Files,
                }
            })
            .collect();
        let origin_worktree = self.origin_worktree;
        let names = self.names.clone();
        let symbols = (scope == Scope::Classes || scope.includes(Scope::Symbols)).then(|| {
            self.project
                .update(cx, |project, cx| project.symbols(&query, cx))
        });
        cx.spawn_in(window, async move |picker, cx| {
            let mut hits = Vec::new();
            if scope.includes(Scope::Files) {
                let file_query = if location.is_some() {
                    parsed.path.to_str().unwrap_or(&query)
                } else {
                    &query
                };
                let executor = cx.background_executor().clone();
                // Search the current checkout separately so tied rows cannot crowd it
                // out at the contributor's result limit.
                let origin = origin_worktree
                    .filter(|_| sets.len() > 1)
                    .and_then(|id| sets.iter().position(|set| set.snapshot.id() == id))
                    .map(|index| {
                        let set = sets.remove(index);
                        let query = file_query.to_owned();
                        let executor = executor.clone();
                        let cancel = cancel.clone();
                        executor.clone().spawn(async move {
                            fuzzy_nucleo::match_path_sets(
                                &[set],
                                &query,
                                &None,
                                Case::Ignore,
                                limit,
                                &cancel,
                                executor,
                            )
                            .await
                        })
                    });
                let mut matches = fuzzy_nucleo::match_path_sets(
                    &sets,
                    file_query,
                    &None,
                    Case::Ignore,
                    limit,
                    &cancel,
                    executor,
                )
                .await;
                if let Some(origin) = origin {
                    matches.extend(origin.await);
                    matches.sort_by(|left, right| {
                        let is_origin = |id| Some(WorktreeId::from_usize(id)) == origin_worktree;
                        right
                            .score
                            .total_cmp(&left.score)
                            .then_with(|| {
                                is_origin(right.worktree_id).cmp(&is_origin(left.worktree_id))
                            })
                            .then_with(|| right.cmp(left))
                    });
                    matches.truncate(limit);
                }
                for found in matches {
                    let display = found
                        .path_prefix
                        .join(&found.path)
                        .display(path_style)
                        .into_owned();
                    hits.push(Hit::File(
                        ProjectPath {
                            worktree_id: WorktreeId::from_usize(found.worktree_id),
                            path: found.path,
                        },
                        display,
                        location,
                        found.positions,
                    ));
                }
            }
            if scope.includes(Scope::Actions) {
                hits.extend(
                    fuzzy_nucleo::match_strings_async(
                        names.as_slice(),
                        &query,
                        Case::Ignore,
                        LengthPenalty::On,
                        limit,
                        &cancel,
                        cx.background_executor().clone(),
                    )
                    .await
                    .into_iter()
                    .map(|found| Hit::Action(found.candidate_id, found.positions)),
                );
            }
            if cancel.load(Ordering::Acquire) {
                return;
            }
            picker
                .update_in(cx, |picker, window, cx| {
                    if !Arc::ptr_eq(&picker.delegate.cancel, &cancel) {
                        return;
                    }
                    picker.delegate.hits = hits;
                    picker.delegate.searching = symbols.is_some();
                    picker.delegate.restore_selection();
                    if scope == Scope::All && symbols.is_some() {
                        picker.refresh_preview(window, cx);
                    }
                    cx.notify();
                })
                .log_err();
            let Some(task) = symbols else {
                return;
            };
            let symbols = task.await.log_err();
            if cancel.load(Ordering::Acquire) {
                return;
            }
            picker
                .update(cx, |picker, cx| {
                    if !Arc::ptr_eq(&picker.delegate.cancel, &cancel) {
                        return;
                    }
                    picker.delegate.searching = false;
                    if let Some(symbols) = symbols {
                        let symbols = symbols.into_iter().filter(|symbol| {
                            scope != Scope::Classes || is_type_symbol(&symbol.kind)
                        });
                        picker
                            .delegate
                            .hits
                            .extend(symbols.take(limit).map(Hit::Symbol));
                        picker.delegate.restore_selection();
                    }
                    cx.notify();
                })
                .log_err();
        })
    }

    fn render_match(
        &self,
        index: usize,
        selected: bool,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<ListItem> {
        let project = self.project.read(cx);
        let path_style = project.path_style(cx);
        let islands = islands_search(cx);
        let muted_icon = |name| Icon::new(name).color(Color::Muted);
        let (icon, name, detail, action, name_start, detail_source_len, positions) = match self
            .hits
            .get(index)?
        {
            Hit::File(source, path, _, positions) => {
                let (parent, name) = path
                    .rsplit_once(path_style.primary_separator())
                    .unwrap_or(("", path));
                let icon = FileIcons::get_icon(Path::new(name), cx)
                    .map(Icon::from_path)
                    .unwrap_or_else(|| muted_icon(IconName::File));
                let hint = duplicate_worktree_hint(project, source.worktree_id, cx);
                let detail = file_result_detail(parent, hint.as_deref());
                (
                    icon,
                    name,
                    detail,
                    None,
                    path.len() - name.len(),
                    parent.len(),
                    positions.as_slice(),
                )
            }
            Hit::Action(id, positions) => {
                let qualified_name = self.names.get(*id)?.string.as_ref();
                let (category, name) = qualified_name
                    .split_once(": ")
                    .unwrap_or(("", qualified_name));
                (
                    muted_icon(IconName::BoltOutlined),
                    name,
                    category.to_owned(),
                    self.actions.get(*id),
                    qualified_name.len() - name.len(),
                    category.len(),
                    positions.as_slice(),
                )
            }
            Hit::Symbol(symbol) => {
                let path = match &symbol.path {
                    SymbolLocation::InProject(path) => path.path.display(path_style),
                    SymbolLocation::OutsideProject { abs_path, .. } => abs_path.to_string_lossy(),
                };
                (
                    muted_icon(if islands && is_type_symbol(&symbol.kind) {
                        IconName::Box
                    } else {
                        IconName::Code
                    }),
                    symbol.name.as_str(),
                    format!("{path}:{}", symbol.range.start.0.row + 1),
                    None,
                    0,
                    0,
                    &[] as &[usize],
                )
            }
        };
        let row = popup::result_row(index)
            .active_selection()
            .toggle_state(selected)
            .start_slot(icon.size(IconSize::Small))
            .when(islands, ListItem::preserve_selection_on_hover)
            .when(islands || !detail.is_empty(), |row| {
                let text = if detail.is_empty() {
                    name.to_owned()
                } else {
                    format!("{name} · {detail}")
                };
                row.tooltip(Tooltip::text(text))
            });
        let highlight = selected_result_highlight(islands && selected && !positions.is_empty(), cx);
        let name = if islands && !positions.is_empty() {
            result_label(name, name_start, positions)
                .when_some(highlight, HighlightedLabel::highlight_style)
                .truncate()
                .into_any_element()
        } else {
            Label::new(name.to_owned())
                .single_line()
                .truncate()
                .into_any_element()
        };
        let detail = (!detail.is_empty()).then(|| {
            if islands && !positions.is_empty() {
                result_detail_label(&detail, detail_source_len, positions)
                    .when_some(highlight, HighlightedLabel::highlight_style)
                    .size(LabelSize::Small)
                    .color(Color::Muted)
                    .truncate_start()
                    .into_any_element()
            } else {
                Label::new(detail)
                    .size(LabelSize::Small)
                    .color(Color::Muted)
                    .single_line()
                    .truncate_start()
                    .into_any_element()
            }
        });

        let labels = h_flex()
            .debug_selector(move || format!("search-everywhere-result-{index}"))
            .min_w_0()
            .w_full()
            .gap(tokens::scaled(tokens::SPACING_SM));
        let shortcut = action
            .map(|action| KeyBinding::new(&**action, self.previous_focus.clone(), cx))
            .filter(|binding| binding.keyboard_shortcut_text(window, cx).is_some());
        if !islands {
            let labels = labels
                .child(div().min_w_0().flex_1().overflow_hidden().child(name))
                .when_some(detail, |labels, detail| {
                    labels.child(
                        div()
                            .min_w_0()
                            .max_w(relative(RESULT_METADATA_WIDTH_RATIO))
                            .overflow_hidden()
                            .child(detail),
                    )
                });
            return Some(
                row.child(labels)
                    .when_some(shortcut, |row, key| row.end_slot(key)),
            );
        }

        // Locations belong to the result title. Action groups stay trailing,
        // with the resolved accelerator next to the action it invokes.
        let is_action = action.is_some();
        let leading = h_flex()
            .min_w_0()
            .max_w(relative(if !is_action && detail.is_some() {
                1. - RESULT_METADATA_WIDTH_RATIO
            } else {
                1.
            }))
            .gap(tokens::scaled(tokens::SPACING_SM))
            .when(is_action, |group| group.flex_1())
            .when(!is_action, |group| group.flex_shrink_0())
            .child(
                div()
                    .min_w_0()
                    .flex_shrink_1()
                    .overflow_hidden()
                    .debug_selector(move || format!("search-result-name-{index}"))
                    .child(name),
            )
            .when_some(shortcut, |group, key| {
                group.child(div().flex_none().child(key))
            });
        Some(
            row.child(
                labels
                    .overflow_hidden()
                    .when(!is_action, |row| row.pr(tokens::scaled(tokens::SPACING_SM)))
                    .child(leading)
                    .when_some(detail, |labels, detail| {
                        labels.child(
                            div()
                                .min_w_0()
                                .overflow_hidden()
                                .flex_shrink_1()
                                .when(is_action, |detail| {
                                    detail.max_w(relative(RESULT_METADATA_WIDTH_RATIO))
                                })
                                .debug_selector(move || format!("search-result-detail-{index}"))
                                .child(detail),
                        )
                    }),
            ),
        )
    }
    fn confirm(&mut self, secondary: bool, window: &mut Window, cx: &mut Context<Picker<Self>>) {
        let Some(workspace) = self.workspace.upgrade() else {
            return;
        };
        if !is_origin_workspace(&workspace, window, cx) {
            return;
        }
        let Some(hit) = self.hits.get(self.selected) else {
            return;
        };
        match hit {
            Hit::File(path, _, location, _) => {
                let origin = workspace.downgrade();
                let previous_focus = self.previous_focus.clone();
                let Some(entry) = self
                    .project
                    .read(cx)
                    .entry_for_path(path, cx)
                    .filter(|entry| entry.is_file())
                else {
                    return;
                };
                let expected_entry = entry.id;
                let path = path.clone();
                let location = *location;
                let task = workspace.update(cx, |workspace, cx| {
                    let pane = secondary.then(|| workspace.adjacent_pane(window, cx).downgrade());
                    let origin = origin.clone();
                    let expected_path = path.clone();
                    workspace.open_path_with_check(
                        path,
                        pane,
                        move |window, cx| {
                            let current = origin.upgrade().is_some_and(|workspace| {
                                is_search_origin_focused(
                                    &workspace,
                                    previous_focus.as_ref(),
                                    window,
                                    cx,
                                ) && workspace
                                    .read(cx)
                                    .project()
                                    .read(cx)
                                    .entry_for_path(&expected_path, cx)
                                    .is_some_and(|entry| {
                                        entry.id == expected_entry && entry.is_file()
                                    })
                            });
                            if current {
                                Ok(())
                            } else {
                                Err(SearchOriginChanged.into())
                            }
                        },
                        window,
                        cx,
                    )
                });
                cx.spawn_in(window, async move |_, cx| {
                    let item = match task.await {
                        Ok(item) => item,
                        Err(error) if error.is::<SearchOriginChanged>() => return Ok(()),
                        Err(error) => return Err(error),
                    };
                    if let Some((row, column)) = location
                        && let Some(editor) = item.downcast::<Editor>()
                    {
                        editor.update_in(cx, |editor, window, cx| {
                            if !window.is_window_active()
                                || !editor.focus_handle(cx).is_focused(window)
                                || !origin.upgrade().is_some_and(|workspace| {
                                    is_origin_workspace(&workspace, window, cx)
                                })
                            {
                                return;
                            }
                            if let Some(buffer) = editor.buffer().read(cx).as_singleton() {
                                let point = buffer
                                    .read(cx)
                                    .snapshot()
                                    .point_from_external_input(row, column);
                                editor.go_to_singleton_buffer_point(point, window, cx);
                            }
                        })?;
                    }
                    Ok(())
                })
                .detach_and_log_err(cx);
            }
            Hit::Symbol(symbol) => {
                let previous_focus = self.previous_focus.clone();
                super::open_symbol(
                    &self.project,
                    self.workspace.clone(),
                    symbol.clone(),
                    secondary,
                    move |workspace, window, cx| {
                        is_search_origin_focused(workspace, previous_focus.as_ref(), window, cx)
                    },
                    window,
                    cx,
                );
            }
            Hit::Action(index, _) => {
                let Some(action) = self.actions.get(*index).map(|action| action.boxed_clone())
                else {
                    return;
                };
                let previous_focus = self.previous_focus.clone();
                let workspace = workspace.downgrade();
                cx.emit(DismissEvent);
                // Open the next picker from the originating editor's context, after dismissal.
                window.defer(cx, move |window, cx| {
                    let Some(workspace) = workspace.upgrade() else {
                        return;
                    };
                    if !is_search_origin_focused(&workspace, previous_focus.as_ref(), window, cx) {
                        return;
                    }
                    if let Some(focus) = previous_focus {
                        focus.dispatch_action(action.as_ref(), window, cx);
                    } else {
                        window.dispatch_action(action, cx);
                    }
                });
                return;
            }
        }
        cx.emit(DismissEvent);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::{
        ImageAssetLoader, ImgResourceLoader, KeyBinding, Modifiers, Resource, TestAppContext,
    };
    use project::FakeFs;
    use serde_json::json;
    use std::path::Path;
    use util::path;
    use workspace::MultiWorkspace;

    #[test]
    fn test_result_highlights_follow_split_utf8_labels() {
        let path = "source/αxβ/π.rs";
        let (parent, name) = path.rsplit_once('/').unwrap();
        let start = path.len() - name.len();
        let positions = [7, 9, 10, parent.len(), start, start + 2];
        let detail = file_result_detail(parent, Some("/other/checkout"));
        assert_eq!(detail, "source/αxβ · /other/checkout");
        assert_eq!(
            result_detail_label(&detail, parent.len(), &positions).highlight_indices(),
            &[7, 9, 10]
        );
        let root_detail = file_result_detail("", Some("/other/checkout"));
        assert_eq!(root_detail, "/other/checkout");
        assert!(
            result_detail_label(&root_detail, 0, &[0, 1])
                .highlight_indices()
                .is_empty()
        );
        assert_eq!(
            result_label(name, start, &positions).highlight_indices(),
            &[0, 2]
        );
    }

    #[gpui::test]
    async fn test_search_everywhere_distinguishes_pending_symbol_results(cx: &mut TestAppContext) {
        use futures::{StreamExt, channel::oneshot};
        use language::{FakeLspAdapter, Language, LanguageConfig, LanguageMatcher};

        cx.set_asset_source(assets::Assets);
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.theme.theme = Some(settings::ThemeSelection::Static(
                        settings::ThemeName("Islands Light".into()),
                    ));
                });
            });
            cx.bind_keys([
                KeyBinding::new("shift shift", Toggle, Some("Workspace")),
                KeyBinding::new("ctrl-shift-n", FindFiles, Some("Workspace")),
                KeyBinding::new("ctrl-shift-a", FindActions, Some("Workspace")),
                KeyBinding::new("ctrl-alt-p", picker::TogglePreview, Some("Picker")),
                KeyBinding::new("escape", menu::Cancel, Some("Picker")),
                KeyBinding::new("tab", NextTab, Some("SearchEverywhere")),
            ]);
        });

        let fs = FakeFs::new(cx.executor());
        let roots = [path!("/project"), path!("/peer/project")];
        fs.insert_tree(
            roots[0],
            json!({"main.rs": "", "preview.rs": "fn origin() {}"}),
        )
        .await;
        fs.insert_tree(roots[1], json!({"preview.rs": "fn peer() {}"}))
            .await;
        let project = Project::test(fs, roots.map(Path::new), cx).await;
        let (origin, expected, peer) = project.read_with(cx, |project, cx| {
            let path_for = |root, file| {
                project
                    .project_path_for_absolute_path(&Path::new(root).join(file), cx)
                    .unwrap()
            };
            (
                path_for(roots[0], "main.rs"),
                path_for(roots[0], "preview.rs"),
                path_for(roots[1], "preview.rs"),
            )
        });
        let registry = project.read_with(cx, |project, _| project.languages().clone());
        registry.add(Arc::new(Language::new(
            LanguageConfig {
                name: "Rust".into(),
                matcher: LanguageMatcher {
                    path_suffixes: vec!["rs".into()],
                    ..Default::default()
                }
                .into(),
                ..Default::default()
            },
            None,
        )));
        let mut servers = registry.register_fake_lsp(
            "Rust",
            FakeLspAdapter {
                capabilities: lsp::ServerCapabilities {
                    workspace_symbol_provider: Some(lsp::OneOf::Left(true)),
                    ..Default::default()
                },
                ..Default::default()
            },
        );
        let _buffer = project
            .update(cx, |project, cx| {
                project.open_local_buffer_with_lsp(path!("/project/main.rs"), cx)
            })
            .await
            .unwrap();
        let server = servers.next().await.unwrap();
        let (started_tx, started_rx) = oneshot::channel();
        let (release_tx, release_rx) = oneshot::channel();
        let mut gate = Some((started_tx, release_rx));
        let (preview_started_tx, preview_started_rx) = oneshot::channel();
        let (preview_release_tx, preview_release_rx) = oneshot::channel();
        let mut preview_gate = Some((preview_started_tx, preview_release_rx));
        let (preview_returned_tx, preview_returned_rx) = oneshot::channel();
        let mut preview_returned_tx = Some(preview_returned_tx);
        let _handled =
            server.set_request_handler::<lsp::WorkspaceSymbolRequest, _, _>(move |params, _| {
                let gate = match params.query.as_str() {
                    "missing" => gate.take(),
                    "preview.rs" => preview_gate.take(),
                    _ => None,
                };
                let preview_returned_tx = if params.query == "preview.rs" {
                    preview_returned_tx.take()
                } else {
                    None
                };
                async move {
                    if let Some((started_tx, release_rx)) = gate {
                        started_tx.send(()).unwrap();
                        release_rx.await.unwrap();
                    }
                    let mut symbols = Vec::new();
                    if params.query == "preview.rs" {
                        #[allow(deprecated)]
                        symbols.push(lsp::SymbolInformation {
                            name: "preview.rs".into(),
                            kind: lsp::SymbolKind::FUNCTION,
                            tags: None,
                            deprecated: None,
                            container_name: None,
                            location: lsp::Location::new(
                                lsp::Uri::from_file_path(Path::new(path!("/project/main.rs")))
                                    .unwrap(),
                                lsp::Range::new(lsp::Position::new(0, 0), lsp::Position::new(0, 0)),
                            ),
                        });
                    }
                    if let Some(preview_returned_tx) = preview_returned_tx {
                        preview_returned_tx.send(()).unwrap();
                    }
                    Ok(Some(lsp::WorkspaceSymbolResponse::Flat(symbols)))
                }
            });

        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        cx.update(|window, _| window.activate_window());
        workspace
            .update_in(cx, |workspace, window, cx| {
                workspace.open_path(origin, None, true, window, cx)
            })
            .await
            .unwrap();
        cx.simulate_resize(gpui::size(px(960.), px(700.)));
        cx.run_until_parked();
        let origin_focus = cx.update(|window, cx| window.focused(cx).unwrap());
        cx.update(|window, cx| window.dispatch_action(Box::new(FindClasses), cx));
        cx.run_until_parked();
        let search = workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).unwrap()
        });
        let assert_status = |cx: &mut gpui::VisualTestContext, scope, status: &str| {
            search.update_in(cx, |picker, window, cx| {
                assert!(picker.delegate.scope == scope);
                assert_eq!(picker.delegate.match_count(), 0);
                assert_eq!(
                    picker.delegate.no_matches_text(window, cx).as_deref(),
                    Some(status)
                );
                assert!(picker.focus_handle(cx).is_focused(window));
            });
            assert!(cx.debug_bounds("picker-empty-state").is_some());
        };
        assert_status(cx, Scope::Classes, "Search classes");
        cx.simulate_input("missing");
        started_rx.await.unwrap();
        cx.run_until_parked();
        assert_status(cx, Scope::Classes, "Searching…");
        release_tx.send(()).unwrap();
        cx.run_until_parked();
        assert_status(cx, Scope::Classes, "Nothing found");
        cx.simulate_keystrokes("tab");
        cx.run_until_parked();
        assert_status(cx, Scope::Files, "Nothing found");
        search.read_with(cx, |picker, cx| assert_eq!(picker.query(cx), "missing"));

        cx.simulate_keystrokes("ctrl-shift-a");
        search.read_with(cx, |picker, _| {
            assert!(picker.delegate.scope == Scope::Actions)
        });
        search.update_in(cx, |picker, window, cx| picker.select_query(window, cx));
        cx.simulate_input("preview.rs");
        cx.simulate_keystrokes("ctrl-shift-n");
        cx.run_until_parked();
        let assert_files = |cx: &mut gpui::VisualTestContext, scope, searching| {
            search.update_in(cx, |picker, window, cx| {
                assert!(picker.delegate.scope == scope);
                assert_eq!(picker.delegate.searching, searching);
                assert_eq!(picker.query(cx), "preview.rs");
                let mut files = picker.delegate.hits.iter().filter_map(|hit| match hit {
                    Hit::File(path, _, _, _) => Some(path),
                    Hit::Action(..) if scope == Scope::All => None,
                    _ => panic!("unexpected result from another scope"),
                });
                assert_eq!(files.next(), Some(&expected));
                assert_eq!(files.next(), Some(&peer));
                assert!(files.next().is_none());
                assert_eq!(picker.delegate.selected, 0);
                assert!(picker.focus_handle(cx).is_focused(window));
            });
        };
        assert_files(cx, Scope::Files, false);
        cx.simulate_keystrokes("ctrl-alt-p");
        cx.run_until_parked();
        assert!(cx.debug_bounds("picker-preview-right").is_some());
        assert!(cx.debug_bounds("picker-preview-editor").is_some());

        cx.update(|_, cx| {
            let theme = theme::ThemeRegistry::global(cx)
                .get("Islands Dark")
                .unwrap();
            theme::GlobalTheme::update_theme(cx, theme);
            theme_settings::adjust_ui_font_size(cx, |_| px(19.5));
            assert_eq!(cx.theme().name.as_ref(), "Islands Dark");
        });
        cx.simulate_resize(gpui::size(px(390.), px(880.)));
        for _ in 0..2 {
            cx.simulate_modifiers_change(Modifiers::shift());
            cx.simulate_modifiers_change(Modifiers::none());
        }
        preview_started_rx.await.unwrap();
        cx.run_until_parked();
        assert_files(cx, Scope::All, true);
        let preview = cx
            .debug_bounds("picker-preview-below")
            .expect("stacked preview");
        let row = cx.debug_bounds("search-everywhere-result-0").unwrap();
        assert!(row.bottom() <= preview.top());
        assert!(cx.debug_bounds("picker-preview-editor").is_some());

        cx.simulate_keystrokes("ctrl-shift-n");
        cx.run_until_parked();
        assert_files(cx, Scope::Files, false);
        // The fake server may either answer or honor cancellation of the old request.
        let _ = preview_release_tx.send(());
        let _ = preview_returned_rx.await;
        cx.run_until_parked();
        assert_files(cx, Scope::Files, false);
        assert!(cx.debug_bounds("picker-preview-editor").is_some());

        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).is_none()
        }));
        cx.update(|window, _| assert!(origin_focus.is_focused(window)));
    }

    #[gpui::test]
    async fn test_find_files_action_replaces_search_actions(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });

        let project = Project::test(FakeFs::new(cx.executor()), [], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        cx.update(|window, _| window.activate_window());
        cx.run_until_parked();
        let workspace = multi_workspace.read_with(cx, |workspace, _| workspace.workspace().clone());
        cx.update(|window, cx| {
            cx.bind_keys([
                KeyBinding::new("enter", menu::Confirm, Some("Picker")),
                KeyBinding::new("ctrl-alt-7", FindFiles, None),
            ]);
            window.dispatch_action(Box::new(FindActions), cx);
        });
        let viewport = gpui::size(px(390.), px(550.));
        cx.simulate_resize(viewport);
        cx.run_until_parked();

        let actions = workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("Actions search opens")
        });
        actions.update_in(cx, |picker, window, cx| {
            assert!(picker.focus_handle(cx).is_focused(window));
            picker.set_query("find files", window, cx);
        });
        cx.run_until_parked();
        actions.read_with(cx, |picker, _| {
            let Some(Hit::Action(index, positions)) =
                picker.delegate.hits.get(picker.delegate.selected)
            else {
                panic!("Find Files should be selected");
            };
            assert_eq!(picker.delegate.actions[*index].name(), FindFiles.name());
            let full = picker.delegate.names[*index].string.as_ref();
            let (_, name) = full.split_once(": ").expect("action group and name");
            let label = result_label(name, full.len() - name.len(), positions);
            assert_eq!(label.text(), "find files");
            assert!(label.highlight_indices().contains(&0));
            assert!(label.highlight_indices().contains(&5));
        });
        let field = cx
            .debug_bounds("search-everywhere-field")
            .expect("search field remains visible");
        let shortcut = cx.debug_bounds("KEY_BINDING-7").expect("visible shortcut");
        assert!(shortcut.left() >= field.left() - px(8.));
        assert!(shortcut.right() <= field.right() + px(8.));
        assert!(field.right() <= viewport.width);

        for (theme, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            workspace.update_in(cx, |_, _, cx| {
                cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                    });
                });
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            assert_eq!(
                actions.read_with(cx, |picker, _| picker.delegate.selected),
                0
            );
            let name = cx
                .debug_bounds("search-result-name-0")
                .expect("action name");
            let shortcut = cx.debug_bounds("KEY_BINDING-7").expect("inline shortcut");
            let category = cx
                .debug_bounds("search-result-detail-0")
                .expect("trailing action group");
            let row = cx
                .debug_bounds("search-everywhere-result-0")
                .expect("action result");
            assert!(shortcut.left() >= name.right());
            assert!(shortcut.left() - name.right() <= px(6. * rem / 13.));
            assert!(shortcut.right() <= category.left());
            assert!(shortcut.top() >= row.top() && shortcut.bottom() <= row.bottom());
            assert!(category.right() <= row.right());
        }

        cx.simulate_keystrokes("enter");
        cx.run_until_parked();

        workspace.read_with(cx, |workspace, cx| {
            let files = workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("Files search replaces Actions search");
            assert!(files != actions);
            assert!(files.read(cx).delegate.scope == Scope::Files);
            assert_eq!(files.read(cx).query(cx), "");
        });
    }

    #[gpui::test]
    async fn test_search_everywhere_chrome_and_result_pitch_scale(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            cx.bind_keys([
                KeyBinding::new("down", menu::SelectNext, Some("Picker")),
                KeyBinding::new("up", menu::SelectPrevious, Some("Picker")),
                KeyBinding::new("tab", NextTab, Some("SearchEverywhere")),
                KeyBinding::new("shift-tab", PreviousTab, Some("SearchEverywhere")),
            ]);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({"a-long-source-directory-name-for-the-layout-fixture": {"src": {"previous_with_a_filename_long_enough_to_clip_before_the_inline_location.rs": ""}}, "current.rs": ""}),
        )
        .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |workspace, _| workspace.workspace().clone());

        for path in [
            path!(
                "/project/a-long-source-directory-name-for-the-layout-fixture/src/previous_with_a_filename_long_enough_to_clip_before_the_inline_location.rs"
            ),
            path!("/project/current.rs"),
        ] {
            let path = project.read_with(cx, |project, cx| {
                project
                    .project_path_for_absolute_path(Path::new(path), cx)
                    .expect("project contains the fixture file")
            });
            workspace
                .update_in(cx, |workspace, window, cx| {
                    workspace.open_path(path, None, true, window, cx)
                })
                .await
                .expect("fixture file opens");
        }

        let viewport = gpui::size(px(390.), px(600.));
        cx.simulate_resize(viewport);
        cx.update(|window, cx| window.dispatch_action(Box::new(Toggle), cx));
        cx.run_until_parked();
        let search = workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("All scopes open")
        });
        let assert_empty_query_results = |picker: &Picker<Search>, cx: &App| {
            assert!(picker.query(cx).is_empty());
            assert!(matches!(
                picker.delegate.hits.as_slice(),
                [Hit::File(_, current, _, _), Hit::File(_, previous, _, _), ..]
                    if current == "current.rs" && previous.ends_with("/src/previous_with_a_filename_long_enough_to_clip_before_the_inline_location.rs")
            ));
        };
        search.read_with(cx, |picker, cx| {
            assert!(picker.delegate.scope == Scope::All);
            assert_empty_query_results(picker, cx);
        });

        assert!(cx.debug_bounds("popup-selected-tab-marker").is_some());
        assert!(cx.debug_bounds("popup-selected-tab-surface").is_none());
        let ordinary_rem = cx.update(|window, _| window.rem_size());
        let ordinary_query = cx
            .debug_bounds("search-everywhere-query-editor")
            .expect("classic query editor");
        assert_eq!(
            ordinary_query.size.height,
            (ordinary_rem * (0.875 * 1.2)).round()
        );
        for (theme_name, selection_fill, tab_fill, tab_border) in [
            ("Islands Light", "#D4E2FF", "#D4E2FFB3", "#A0BDF8"),
            ("Islands Dark", "#2E436E", "#25324D", "#35538F"),
        ] {
            for zoom in [1., 1.5] {
                let rem = 13. * zoom;
                workspace.update_in(cx, |_, _, cx| {
                    cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                        store.update_user_settings(cx, |settings| {
                            settings.theme.theme = Some(settings::ThemeSelection::Static(
                                settings::ThemeName(theme_name.into()),
                            ));
                        });
                    });
                    theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                });
                cx.run_until_parked();

                let tabs = cx
                    .debug_bounds("search-everywhere-tabs")
                    .expect("scope tabs");
                let all = cx.debug_bounds("search-scope-All").expect("All tab");
                let marker = cx
                    .debug_bounds("popup-selected-tab-marker")
                    .expect("selected scope marker");
                let surface = cx
                    .debug_bounds("popup-selected-tab-surface")
                    .expect("Islands selected tab surface");
                assert!((all.size.height - px(40. * zoom)).abs() <= px(0.5));
                assert!((marker.left() - all.left()).abs() <= px(0.5));
                assert!((marker.right() - all.right()).abs() <= px(0.5));
                assert!((marker.bottom() - all.bottom()).abs() <= px(0.5));
                assert!((all.left() - tabs.left() - px(4. * zoom)).abs() <= px(0.5));
                assert!((all.top() - tabs.top() - px(2. * zoom)).abs() <= px(0.5));
                assert!((surface.left() - all.left() - px(4. * zoom)).abs() <= px(0.5));
                assert!((all.right() - surface.right() - px(4. * zoom)).abs() <= px(0.5));
                assert!((surface.top() - all.top() - px(6. * zoom)).abs() <= px(0.5));
                assert!((all.bottom() - surface.bottom() - px(6. * zoom)).abs() <= px(0.5));
                assert!((surface.size.height - px(28. * zoom)).abs() <= px(0.5));
                assert!(tabs.left() >= px(0.) && tabs.right() <= viewport.width);

                let (scale, loaded_name) =
                    cx.update(|window, cx| (window.scale_factor(), cx.theme().name.clone()));
                assert_eq!(loaded_name.as_ref(), theme_name);
                let paint = cx.painted_quads("popup-selected-tab-surface");
                assert!(paint.iter().any(|quad| {
                    quad.background.as_solid() == Some(theme::try_parse_color(tab_fill).unwrap())
                        && quad.corner_radii.top_left == gpui::ScaledPixels(6. * zoom * scale)
                }));
                assert!(paint.iter().any(|quad| {
                    quad.border_color == theme::try_parse_color(tab_border).unwrap()
                        && quad.border_widths.top == gpui::ScaledPixels(scale)
                }));
                let classes = cx
                    .debug_bounds("search-scope-Classes")
                    .expect("unselected tab");
                assert!(cx.painted_quads_at(classes.center()).iter().all(|quad| {
                    quad.background.as_solid() != Some(theme::try_parse_color(tab_fill).unwrap())
                }));
                let field = cx
                    .debug_bounds("search-everywhere-field")
                    .expect("search field");
                let icon = cx
                    .debug_bounds("search-everywhere-field-icon")
                    .expect("search icon");
                let query_editor = cx
                    .debug_bounds("search-everywhere-query-editor")
                    .expect("query editor");
                assert_eq!(query_editor.size.height, px((rem * 1.2).round()));
                assert!((icon.size.width - px(16. * zoom)).abs() <= px(0.5));
                assert!((icon.size.height - px(16. * zoom)).abs() <= px(0.5));
                assert!((query_editor.left() - icon.right() - px(6. * zoom)).abs() <= px(0.5));
                assert!(query_editor.right() <= field.right());
                assert!((query_editor.center().y - icon.center().y).abs() <= px(0.5));
                let first = cx
                    .debug_bounds("search-everywhere-result-0")
                    .expect("first result");
                let second = cx
                    .debug_bounds("search-everywhere-result-1")
                    .expect("second result");
                assert!((field.left() - tabs.left() - px(12. * zoom)).abs() < px(0.1));
                assert!((tabs.right() - field.right() - px(12. * zoom)).abs() < px(0.1));
                assert!((icon.left() - field.left() - px(2. * zoom)).abs() < px(0.1));
                assert!(field.size.height >= px(29. * zoom));
                assert!((field.top() - tabs.bottom()).abs() <= px(0.5));
                assert!(field.right() <= viewport.width);
                for selector in ["search-everywhere-tabs", "search-everywhere-field"] {
                    assert!(
                        cx.painted_quads(selector)
                            .iter()
                            .any(|quad| { quad.border_widths.bottom == gpui::ScaledPixels(scale) })
                    );
                }
                assert!((second.top() - first.top() - px(24. * zoom)).abs() < px(0.1));
                let name = cx.debug_bounds("search-result-name-1").expect("file name");
                let path = cx
                    .debug_bounds("search-result-detail-1")
                    .expect("inline parent path");
                assert!((path.left() - name.right() - px(4. * zoom)).abs() <= px(0.5));
                assert!(
                    second.right() - path.right() >= px(4. * zoom) - px(0.5),
                    "the result path {path:?} lost its trailing inset inside {second:?}",
                );
                assert!(path.top() >= second.top() && path.bottom() <= second.bottom());
                assert!(
                    path.size.width >= second.size.width * 0.3,
                    "{theme_name} at {zoom}x: the long filename crowded out the path: {path:?}",
                );

                cx.simulate_mouse_move(field.center(), None, Modifiers::none());
                cx.simulate_mouse_move(second.center(), None, Modifiers::none());
                cx.run_until_parked();
                search.update_in(cx, |picker, window, cx| {
                    assert_eq!(
                        picker.delegate.selected_index(),
                        0,
                        "{theme_name} at {zoom}x: pointer hover moved the keyboard selection",
                    );
                    assert!(picker.focus_handle(cx).is_focused(window));
                });
                let expected = Some(theme::try_parse_color(selection_fill).unwrap());
                assert!(
                    cx.painted_quads_at(first.center())
                        .iter()
                        .any(|quad| quad.background.as_solid() == expected)
                );
                assert!(
                    cx.painted_quads_at(second.center())
                        .iter()
                        .all(|quad| quad.background.as_solid() != expected)
                );
                search.read_with(cx, |_, cx| {
                    let highlight = selected_result_highlight(true, cx);
                    if theme_name == "Islands Dark" {
                        let highlight = highlight.expect("selected dark match needs readable ink");
                        let fill = expected.expect("selected row fill");
                        let ink = highlight.color.expect("selected match foreground");
                        assert!(calculate_contrast_ratio(ink, fill) >= 4.5);
                        assert_eq!(highlight.font_weight, Some(FontWeight::SEMIBOLD));
                    } else {
                        assert!(highlight.is_none(), "readable accent should be retained");
                    }
                    assert!(selected_result_highlight(false, cx).is_none());
                });

                cx.simulate_keystrokes("down");
                cx.run_until_parked();
                search.update_in(cx, |picker, window, cx| {
                    assert_eq!(picker.delegate.selected_index(), 1);
                    assert!(picker.focus_handle(cx).is_focused(window));
                });
                assert!(
                    cx.painted_quads_at(second.center())
                        .iter()
                        .any(|quad| quad.background.as_solid() == expected)
                );
                cx.simulate_keystrokes("up");
                cx.run_until_parked();
                search.read_with(cx, |picker, _| {
                    assert_eq!(picker.delegate.selected_index(), 0)
                });

                for (key, scope) in [("tab", Scope::Classes), ("shift-tab", Scope::All)] {
                    cx.simulate_keystrokes(key);
                    cx.run_until_parked();
                    search.update_in(cx, |picker, window, cx| {
                        assert!(
                            picker.delegate.scope == scope,
                            "{theme_name} at {zoom}x: {key}"
                        );
                        assert!(picker.focus_handle(cx).is_focused(window));
                        assert!(picker.query(cx).is_empty());
                    });
                }
            }
        }

        cx.update(|window, cx| window.dispatch_action(Box::new(FindActions), cx));
        cx.run_until_parked();
        search.update_in(cx, |picker, window, cx| {
            assert!(picker.delegate.scope == Scope::Actions);
            assert!(picker.focus_handle(cx).is_focused(window));
        });
        let actions = cx
            .debug_bounds("search-scope-Actions")
            .expect("Actions tab");
        let marker = cx
            .debug_bounds("popup-selected-tab-marker")
            .expect("marker moved to Actions");
        assert!((marker.left() - actions.left()).abs() <= px(0.5));
        assert!((marker.right() - actions.right()).abs() <= px(0.5));
        cx.update(|window, cx| window.dispatch_action(Box::new(NextTab), cx));
        search.read_with(cx, |picker, _| assert!(picker.delegate.scope == Scope::All));
        cx.update(|window, cx| window.dispatch_action(Box::new(PreviousTab), cx));
        search.read_with(cx, |picker, _| {
            assert!(picker.delegate.scope == Scope::Actions)
        });
        cx.update(|window, cx| window.dispatch_action(Box::new(FindFiles), cx));
        cx.run_until_parked();
        search.read_with(cx, |picker, cx| {
            assert!(picker.delegate.scope == Scope::Files);
            assert_empty_query_results(picker, cx);
        });
    }

    #[gpui::test]
    async fn test_search_everywhere_opens_line_and_column_in_the_selected_worktree(
        cx: &mut TestAppContext,
    ) {
        crate::tests::init_test(cx);
        cx.update(init);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/projects"),
            json!({
                "main": { "repo": {"test file.ts": "first\nsecond\nthird\n", "literal.ts:12": "literal"} },
                "linked": { "repo": {"test file.ts": "linked\nsecond\nthird\n"} }
            }),
        )
        .await;
        let base = path!("/projects/main/repo");
        let linked = path!("/projects/linked/repo");
        let project = Project::test(fs, [base.as_ref(), linked.as_ref()], cx).await;
        let target_path = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(&Path::new(linked).join("test file.ts"), cx)
                .unwrap()
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        cx.update(|window, _| window.activate_window());
        cx.run_until_parked();
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        cx.update(|window, cx| {
            cx.bind_keys([KeyBinding::new("enter", menu::Confirm, Some("Picker"))]);
            window.dispatch_action(Box::new(FindFiles), cx);
        });
        cx.run_until_parked();
        let picker = workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).unwrap()
        });
        if !cfg!(target_os = "windows") {
            picker.update_in(cx, |picker, window, cx| {
                picker.set_query("literal.ts:12", window, cx)
            });
            cx.run_until_parked();
            picker.read_with(cx, |picker, _| {
                assert!(matches!(picker.delegate.hits.as_slice(), [Hit::File(_, name, None, _)] if name.ends_with("literal.ts:12")));
            });
        }
        picker.update_in(cx, |picker, window, cx| {
            picker.set_query("test file.ts:3:4", window, cx)
        });
        cx.run_until_parked();
        picker.update_in(cx, |picker, window, cx| {
            assert_eq!(picker.delegate.hits.len(), 2);
            let selected = picker
                .delegate
                .hits
                .iter()
                .position(
                    |hit| matches!(hit, Hit::File(path, _, Some((2, 3)), _) if *path == target_path),
                )
                .unwrap();
            picker.set_selected_index(selected, None, false, window, cx);
        });
        cx.simulate_keystrokes("enter");
        cx.run_until_parked();
        let editor = workspace.read_with(cx, |workspace, cx| {
            let active = workspace.active_item(cx).unwrap();
            assert_eq!(active.project_path(cx), Some(target_path));
            active.downcast::<Editor>().unwrap()
        });
        let mut editor =
            editor::test::editor_test_context::EditorTestContext::for_editor_in(editor, cx).await;
        editor.assert_editor_state("linked\nsecond\nthiˇrd\n");
    }

    #[gpui::test]
    async fn test_double_shift_keeps_homonymous_files_in_the_origin_worktree(
        cx: &mut TestAppContext,
    ) {
        cx.set_asset_source(assets::Assets);
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([
                KeyBinding::new("shift shift", Toggle, Some("Workspace")),
                KeyBinding::new("escape", menu::Cancel, Some("Picker")),
                KeyBinding::new("enter", menu::Confirm, Some("Picker")),
                KeyBinding::new("tab", NextTab, Some("SearchEverywhere")),
                KeyBinding::new("shift-tab", PreviousTab, Some("SearchEverywhere")),
                KeyBinding::new("down", menu::SelectNext, Some("Picker")),
                KeyBinding::new("ctrl-alt-p", picker::TogglePreview, Some("Picker")),
                KeyBinding::new("ctrl-a", editor::actions::SelectAll, Some("Editor")),
            ]);
        });

        let fs = FakeFs::new(cx.executor());
        let roots = [path!("/projects/linked/repo"), path!("/projects/base/repo")];
        let main_git = Path::new(roots[1]).join(".git");
        let registration = main_git.join("worktrees").join("linked");
        fs.insert_tree(
            path!("/projects"),
            json!({
                "linked": {"repo": {
                    ".git": format!("gitdir: {}", registration.display()),
                    "seed.ts": "", "other.ts": "", "src": {"shared.ts": "linked"}
                }},
                "base": {"repo": {
                    ".git": {"worktrees": {"linked": {
                        "HEAD": "ref: refs/heads/topic\n",
                        "commondir": "../..\n",
                        "gitdir": Path::new(roots[0]).join(".git"),
                    }}},
                    "seed.ts": "", "other.ts": "", "src": {"shared.ts": "base"}
                }}
            }),
        )
        .await;
        let project = Project::test(fs, roots.map(Path::new), cx).await;
        let paths_for = |name| {
            project.read_with(cx, |project, cx| {
                roots.map(|root| {
                    project
                        .project_path_for_absolute_path(&Path::new(root).join(name), cx)
                        .unwrap()
                })
            })
        };
        let seeds = paths_for("seed.ts");
        let alternatives = paths_for("other.ts");
        let matches = paths_for(path!("src/shared.ts"));
        // The default fuzzy tie-break favors the higher ID.
        assert!(seeds[0].worktree_id.to_usize() < seeds[1].worktree_id.to_usize());

        let first =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        // Both windows use one client. Each WorkspaceStore registers its RPC handlers once.
        let app_state = first
            .read_with(cx, |multi, cx| {
                multi.workspace().read(cx).app_state().clone()
            })
            .unwrap();
        let second = cx.add_window(|window, cx| {
            window.activate_window();
            let workspace =
                cx.new(|cx| Workspace::new(None, project.clone(), app_state, window, cx));
            MultiWorkspace::new(workspace, window, cx)
        });
        let windows = [first, second];
        let workspaces = windows.each_ref().map(|window| {
            window
                .read_with(cx, |multi, _| multi.workspace().clone())
                .unwrap()
        });
        let [mut left, mut right] = windows
            .each_ref()
            .map(|window| gpui::VisualTestContext::from_window(**window, cx));
        for ((workspace, seed), view) in workspaces
            .iter()
            .zip(seeds.iter().cloned())
            .zip([&mut left, &mut right])
        {
            workspace
                .update_in(view, |workspace, window, cx| {
                    workspace.open_path(seed, None, true, window, cx)
                })
                .await
                .unwrap();
            view.run_until_parked();
            view.simulate_resize(gpui::size(px(960.), px(700.)));
        }
        let alternative = workspaces[0]
            .update_in(&mut left, |workspace, window, cx| {
                workspace.open_path(alternatives[0].clone(), None, false, window, cx)
            })
            .await
            .unwrap()
            .downcast::<Editor>()
            .unwrap();
        workspaces[0]
            .update_in(&mut left, |workspace, window, cx| {
                workspace.open_path(seeds[0].clone(), None, true, window, cx)
            })
            .await
            .unwrap();
        left.run_until_parked();
        let search = |index: usize, cx: &mut gpui::VisualTestContext| {
            cx.update(|window, _| window.activate_window());
            // The test platform dispatches activation asynchronously and cancels pending taps.
            cx.run_until_parked();
            cx.update(|window, _| assert!(window.is_window_active()));
            for _ in 0..2 {
                cx.simulate_modifiers_change(Modifiers::shift());
                cx.simulate_modifiers_change(Modifiers::none());
            }
            cx.run_until_parked();
            workspaces[index].read_with(cx, |workspace, cx| {
                workspace
                    .active_modal::<Picker<Search>>(cx)
                    .expect("Double Shift should open search in the active workspace")
            })
        };

        for (name, rem, height) in [("Islands Light", 13., 24.), ("Islands Dark", 19.5, 36.)] {
            left.update(|_, cx| {
                let theme = theme::ThemeRegistry::global(cx).get(name).unwrap();
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            let old_focus = left.update(|window, cx| window.focused(cx).unwrap());
            let picker = search(0, &mut left);
            picker.update_in(&mut left, |picker, window, cx| {
                picker.set_query("other.ts", window, cx);
            });
            let superseded = picker.read_with(&left, |picker, _| picker.delegate.cancel.clone());
            picker.update_in(&mut left, |picker, window, cx| {
                picker.set_query("shared.ts", window, cx);
            });
            assert!(superseded.load(Ordering::Acquire));

            // Completing a new search in another window must not retarget this one.
            let peer = search(1, &mut right);
            peer.update_in(&mut right, |picker, window, cx| {
                picker.set_query("shared.ts", window, cx)
            });
            right.run_until_parked();
            for ((picker, expected), view) in [(&picker, &matches[0]), (&peer, &matches[1])]
                .into_iter()
                .zip([&mut left, &mut right])
            {
                picker.read_with(view, |picker, cx| {
                    let [Hit::File(first, _, _, _), Hit::File(second, _, _, _)] =
                        picker.delegate.hits.as_slice()
                    else {
                        panic!("expected both copies of shared.ts");
                    };
                    assert_eq!(first, expected);
                    assert_ne!(first.worktree_id, second.worktree_id);
                    let project = picker.delegate.project.read(cx);
                    assert_ne!(
                        duplicate_worktree_hint(project, first.worktree_id, cx).unwrap(),
                        duplicate_worktree_hint(project, second.worktree_id, cx).unwrap(),
                    );
                });
            }
            let pending = peer.update_in(&mut right, |picker, window, cx| {
                picker.update_matches("other.ts".into(), window, cx);
                picker.delegate.cancel.clone()
            });
            assert!(!pending.load(Ordering::Acquire));
            right.simulate_keystrokes("escape");
            assert!(pending.load(Ordering::Acquire));
            peer.read_with(&right, |picker, _| assert!(picker.delegate.hits.is_empty()));
            left.update(|window, _| window.activate_window());
            left.run_until_parked();
            left.update(|_, cx| assert_eq!(cx.theme().name.as_ref(), name));
            let field = left.debug_bounds("search-everywhere-field").unwrap();
            let first = left.debug_bounds("search-everywhere-result-0").unwrap();
            let second = left.debug_bounds("search-everywhere-result-1").unwrap();
            let detail = left.debug_bounds("search-result-detail-0").unwrap();
            let label = left.debug_bounds("search-result-name-0").unwrap();
            assert!((second.top() - first.top() - px(height)).abs() <= px(0.5));
            assert!(field.bottom() <= first.top());
            assert!(label.right() <= detail.left() && detail.right() <= first.right());
            assert!((label.center().y - detail.center().y).abs() <= px(1.));

            left.simulate_keystrokes("tab tab");
            left.simulate_keystrokes("down");
            picker.read_with(&left, |picker, cx| {
                assert!(picker.delegate.scope == Scope::Files);
                assert_eq!(picker.query(cx), "shared.ts");
                assert!(matches!(
                    picker.delegate.hits.get(picker.delegate.selected),
                    Some(Hit::File(path, _, _, _)) if path == &matches[1]
                ));
            });
            let original_path = workspaces[0].read_with(&left, |workspace, cx| {
                workspace
                    .active_item(cx)
                    .and_then(|item| item.project_path(cx))
            });
            assert_ne!(original_path.as_ref(), Some(&matches[1]));
            left.simulate_keystrokes("ctrl-alt-p");
            assert!(left.debug_bounds("picker-preview-editor").is_some());
            left.update(|window, _| assert!(!old_focus.is_focused(window)));
            workspaces[0].read_with(&left, |workspace, cx| {
                assert_eq!(
                    workspace
                        .active_item(cx)
                        .and_then(|item| item.project_path(cx)),
                    original_path,
                );
            });
            left.simulate_keystrokes("tab tab");
            picker.read_with(&left, |picker, cx| {
                assert!(picker.delegate.scope == Scope::Actions);
                assert_eq!(picker.query(cx), "shared.ts");
                assert!(picker.delegate.hits.is_empty());
            });
            assert!(left.debug_bounds("picker-preview-editor").is_none());
            left.simulate_keystrokes("shift-tab shift-tab");
            picker.read_with(&left, |picker, cx| {
                assert_eq!(picker.query(cx), "shared.ts");
                assert!(matches!(
                    picker.delegate.hits.get(picker.delegate.selected),
                    Some(Hit::File(path, _, _, _)) if path == &matches[1]
                ));
            });
            assert!(left.debug_bounds("picker-preview-editor").is_some());
            left.simulate_keystrokes("ctrl-alt-p");
            picker.update_in(&mut left, |picker, window, cx| {
                picker.set_query("other.ts", window, cx);
            });
            left.run_until_parked();
            picker.read_with(&left, |picker, _| {
                assert!(matches!(
                    picker.delegate.hits.get(picker.delegate.selected),
                    Some(Hit::File(path, _, _, _)) if path == &alternatives[0]
                ));
            });
            picker.update_in(&mut left, |picker, window, cx| {
                picker.set_query("shared.ts", window, cx);
            });
            left.run_until_parked();
            picker.read_with(&left, |picker, _| {
                assert!(matches!(
                    picker.delegate.hits.get(picker.delegate.selected),
                    Some(Hit::File(path, _, _, _)) if path == &matches[0]
                ));
            });
            left.simulate_keystrokes("escape");
            left.update(|window, _| assert!(old_focus.is_focused(window)));
            let reopened = search(0, &mut left);
            reopened.read_with(&left, |picker, cx| {
                assert_eq!(picker.query(cx), "shared.ts");
                assert!(matches!(picker.delegate.hits.first(), Some(Hit::File(path, _, _, _)) if path == &matches[0]));
            });
            // Confirmation starts loading before dismissal. Focus a different
            // editor in the same foreground update, before the result can open.
            left.update(|window, cx| {
                window.dispatch_action(Box::new(menu::Confirm), cx);
                workspaces[0].update(cx, |workspace, cx| {
                    assert!(workspace.activate_item(&alternative, true, true, window, cx));
                });
            });
            left.run_until_parked();
            workspaces[0].read_with(&left, |workspace, cx| {
                assert!(workspace.active_modal::<Picker<Search>>(cx).is_none());
                assert_eq!(
                    workspace
                        .active_item(cx)
                        .and_then(|item| item.project_path(cx)),
                    Some(alternatives[0].clone()),
                );
            });
            left.update(|window, cx| assert!(alternative.focus_handle(cx).is_focused(window)));

            let reopened = search(0, &mut left);
            reopened.read_with(&left, |picker, cx| {
                assert_eq!(picker.query(cx), "shared.ts");
                assert!(matches!(picker.delegate.hits.first(), Some(Hit::File(path, _, _, _)) if path == &matches[0]));
            });
            left.simulate_keystrokes("enter");
            let editor = workspaces[0].read_with(&left, |workspace, cx| {
                assert_eq!(
                    workspace
                        .active_item(cx)
                        .and_then(|item| item.project_path(cx)),
                    Some(matches[0].clone())
                );
                workspace
                    .active_item(cx)
                    .unwrap()
                    .downcast::<Editor>()
                    .unwrap()
            });

            let actions = search(0, &mut left);
            left.simulate_marked_text(Some("候"));
            let marked_query = actions.read_with(&left, |picker, cx| {
                assert!(picker.query_has_marked_text(cx));
                let query = picker.query(cx);
                assert!(query.contains('候'));
                query
            });
            left.simulate_keystrokes("shift-tab enter");
            actions.read_with(&left, |picker, cx| {
                assert!(picker.delegate.scope == Scope::All);
                assert_eq!(picker.query(cx), marked_query);
            });
            left.simulate_marked_text(None);

            actions.update_in(&mut left, |picker, window, cx| {
                picker.set_query("", window, cx);
            });
            left.run_until_parked();
            left.simulate_keystrokes("tab tab");
            // Queue Enter while Symbols has no results, then switch to the
            // empty-query action list before that request completes.
            left.update(|window, cx| {
                window.dispatch_action(Box::new(NextTab), cx);
                window.dispatch_action(Box::new(menu::Confirm), cx);
                window.dispatch_action(Box::new(NextTab), cx);
            });
            left.run_until_parked();
            workspaces[0].read_with(&left, |workspace, cx| {
                assert_eq!(
                    workspace.active_modal::<Picker<Search>>(cx).as_ref(),
                    Some(&actions),
                );
            });

            actions.update_in(&mut left, |picker, window, cx| {
                picker.set_query("Select All", window, cx);
            });
            left.run_until_parked();
            actions.update_in(&mut left, |picker, window, cx| {
                assert!(picker.delegate.scope == Scope::Actions);
                let index = picker
                    .delegate
                    .hits
                    .iter()
                    .position(|hit| {
                        matches!(hit, Hit::Action(index, _) if picker.delegate.actions[*index].name() == "editor::SelectAll")
                    })
                    .expect("Select All in the originating editor's action context");
                picker.set_selected_index(index, None, true, window, cx);
            });
            left.simulate_keystrokes("enter");
            left.update(|window, cx| {
                editor.update(cx, |editor, cx| {
                    assert!(editor.focus_handle(cx).is_focused(window));
                    let snapshot = editor.display_snapshot(cx);
                    let selection = editor.selections.newest::<language::Point>(&snapshot);
                    assert_eq!(selection.start, language::Point::new(0, 0));
                    assert_eq!(selection.end, language::Point::new(0, 6));
                });
            });
            workspaces[1].read_with(&right, |workspace, cx| {
                assert_eq!(
                    workspace
                        .active_item(cx)
                        .and_then(|item| item.project_path(cx)),
                    Some(seeds[1].clone()),
                );
            });
        }
    }

    fn use_intellij_icon_theme(name: &str, cx: &mut App) {
        let icons = theme::ThemeRegistry::global(cx)
            .get_icon_theme(name)
            .unwrap();
        theme::GlobalTheme::update_icon_theme(cx, icons);
    }

    #[gpui::test]
    async fn test_intellij_file_icon_paths_decode_from_real_assets(cx: &mut TestAppContext) {
        cx.set_asset_source(assets::Assets);
        crate::tests::init_test(cx);
        let bundled = cx.read(|cx| cx.asset_source().list("icons/file_icons/").unwrap());

        for (theme, suffix) in [
            ("IntelliJ Community (Light)", ""),
            ("IntelliJ Community (Dark)", "_dark"),
        ] {
            cx.update(|cx| use_intellij_icon_theme(theme, cx));
            let files = [
                ("test.ts", "typeScript"),
                ("test.mts", "typeScript"),
                ("test.cts", "typeScript"),
                ("test.js", "javaScript"),
                ("config.json", "json"),
                ("extensionless", "unknown"),
            ];
            let mut cases = files
                .map(|(file, icon)| {
                    let actual = cx.read(|cx| FileIcons::get_icon(Path::new(file), cx).unwrap());
                    (
                        actual,
                        format!("icons/file_icons/jetbrains/{icon}{suffix}.svg"),
                    )
                })
                .to_vec();
            cases.push((
                cx.read(|cx| FileIcons::get_icon(Path::new("component.tsx"), cx).unwrap()),
                "icons/file_icons/react.svg".into(),
            ));
            cases.push((
                cx.read(|cx| FileIcons::get_folder_icon(false, Path::new("src"), cx).unwrap()),
                format!("icons/file_icons/jetbrains/folder{suffix}.svg"),
            ));
            for (path, expected) in cases {
                assert_eq!(path.as_ref(), expected);
                assert!(bundled.contains(&path), "no asset with exact path {path}");
                let resource = Resource::Embedded(path.clone());
                cx.update(|cx| cx.fetch_asset::<ImageAssetLoader>(&resource).0)
                    .await
                    .unwrap_or_else(|error| panic!("cannot render {path}: {error:?}"));
            }
        }
    }

    #[gpui::test]
    async fn test_double_shift_from_command_palette_uses_editor_focus(cx: &mut TestAppContext) {
        cx.set_asset_source(assets::Assets);
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            use_intellij_icon_theme("IntelliJ Community (Light)", cx);
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({"active.ts": "", "preview.js": ""}),
        )
        .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |workspace, _| workspace.workspace().clone());
        let path = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(Path::new(path!("/project/active.ts")), cx)
                .expect("project contains the fixture file")
        });
        workspace
            .update_in(cx, |workspace, window, cx| {
                workspace.open_path(path, None, true, window, cx)
            })
            .await
            .expect("fixture file opens");
        cx.run_until_parked();
        let editor_focus = cx.update(|window, cx| {
            let resource = Resource::Embedded("icons/file_icons/jetbrains/typeScript.svg".into());
            assert!(cx.has_asset::<ImgResourceLoader>(&resource));
            window
                .get_asset::<ImgResourceLoader>(&resource, cx)
                .expect("editor tab icon request completed")
                .expect("editor tab icon decoded");
            cx.bind_keys([
                KeyBinding::new("shift shift", Toggle, Some("Workspace")),
                KeyBinding::new("escape", menu::Cancel, Some("Picker")),
            ]);
            window.focused(cx).expect("editor has focus")
        });

        workspace.update_in(cx, |workspace, window, cx| {
            command_palette::CommandPalette::toggle(workspace, "", window, cx);
        });
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(
                workspace
                    .active_modal::<command_palette::CommandPalette>(cx)
                    .is_some()
            );
        });
        cx.update(|window, _| assert!(!editor_focus.is_focused(window)));

        for _ in 0..2 {
            cx.simulate_modifiers_change(Modifiers::shift());
            cx.simulate_modifiers_change(Modifiers::none());
        }
        cx.run_until_parked();

        let picker = workspace.read_with(cx, |workspace, cx| {
            assert!(
                workspace
                    .active_modal::<command_palette::CommandPalette>(cx)
                    .is_none()
            );
            workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("Double Shift replaces the command palette with Search Everywhere")
        });
        picker.update_in(cx, |picker, window, cx| {
            assert!(picker.focus_handle(cx).is_focused(window));
            assert!(picker.delegate.scope == Scope::All);
            assert!(picker.delegate.previous_focus.as_ref() == Some(&editor_focus));
        });
        picker.update_in(cx, |picker, window, cx| {
            picker.set_query("preview.js", window, cx)
        });
        cx.run_until_parked();
        picker.read_with(cx, |picker, _| {
            assert!(picker.delegate.hits.iter().any(|hit| {
                matches!(hit, Hit::File(_, path, _, _) if path.ends_with("preview.js"))
            }));
        });
        cx.update(|window, cx| {
            let resource = Resource::Embedded("icons/file_icons/jetbrains/javaScript.svg".into());
            assert!(cx.has_asset::<ImgResourceLoader>(&resource));
            window
                .get_asset::<ImgResourceLoader>(&resource, cx)
                .expect("Search Everywhere result icon request completed")
                .expect("Search Everywhere result icon decoded");
        });

        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_modal::<Picker<Search>>(cx).is_none());
        });
        cx.update(|window, _| assert!(editor_focus.is_focused(window)));
    }

    #[gpui::test]
    async fn test_islands_double_shift_searches_indexed_ignored_files(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        cx.update(|cx| {
            init(cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.theme.theme = Some(settings::ThemeSelection::Static(
                        settings::ThemeName("Islands Light".into()),
                    ));
                    settings.project.worktree.file_scan_exclusions =
                        Some(vec!["**/feature-preview.excluded.rs".to_string()].into());
                });
            });
        });
        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({
                ".gitignore": "*.ignored.rs\n",
                "focus.rs": "",
                "feature-preview.rs": "",
                "feature-preview.ignored.rs": "",
                "feature-preview.excluded.rs": "",
            }),
        )
        .await;
        fs.insert_tree(
            path!("/outside"),
            json!({"feature-preview.external.rs": ""}),
        )
        .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        let path = project.read_with(cx, |project, cx| {
            project
                .project_path_for_absolute_path(Path::new(path!("/project/focus.rs")), cx)
                .unwrap()
        });
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        cx.update(|window, _| window.activate_window());
        cx.run_until_parked();
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        workspace
            .update_in(cx, |workspace, window, cx| {
                workspace.open_path(path, None, true, window, cx)
            })
            .await
            .expect("open editor for focus restoration");
        cx.simulate_resize(gpui::size(px(490.), px(650.)));
        let editor_focus = cx.update(|window, cx| {
            assert_eq!(cx.theme().name.as_ref(), "Islands Light");
            theme_settings::adjust_ui_font_size(cx, |_| px(19.5));
            cx.bind_keys([
                KeyBinding::new("shift shift", Toggle, Some("Workspace")),
                KeyBinding::new("ctrl-alt-shift-e", Toggle, Some("Workspace")),
                KeyBinding::new("ctrl-shift-n", FindFiles, Some("Workspace")),
                KeyBinding::new("down", menu::SelectNext, Some("Picker")),
                KeyBinding::new("tab", NextTab, Some("SearchEverywhere")),
                KeyBinding::new("escape", menu::Cancel, Some("Picker")),
                KeyBinding::new("enter", menu::Confirm, Some("Picker")),
            ]);
            window.focused(cx).expect("editor focus")
        });
        let double_shift = |cx: &mut gpui::VisualTestContext| {
            for _ in 0..2 {
                cx.simulate_modifiers_change(Modifiers::shift());
                cx.simulate_modifiers_change(Modifiers::none());
            }
            cx.run_until_parked();
        };
        double_shift(cx);
        let picker = workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("search popup")
        });
        cx.simulate_input("feature-preview");
        cx.run_until_parked();
        let check_scope = |cx: &mut gpui::VisualTestContext,
                           scope: Scope,
                           include_ignored: bool,
                           expected: &[&str]| {
            picker.update_in(cx, |picker, window, cx| {
                assert!(picker.delegate.scope == scope);
                assert_eq!(picker.query(cx), "feature-preview");
                assert!(picker.focus_handle(cx).is_focused(window));
                assert_eq!(picker.delegate.include_ignored, include_ignored);
                let mut files = picker
                    .delegate
                    .hits
                    .iter()
                    .filter_map(|hit| match hit {
                        Hit::File(_, path, _, _) => Some(path.as_str()),
                        _ => None,
                    })
                    .collect::<Vec<_>>();
                files.sort_unstable();
                assert_eq!(files, expected);
            });
            let id = if include_ignored {
                "search-files-with-ignored"
            } else {
                "search-files-project"
            };
            let label = cx.debug_bounds(id).expect("visible scope label");
            assert!(label.left() >= px(0.) && label.right() <= px(490.));
            let footer = cx
                .debug_bounds("search-everywhere-footer")
                .expect("search footer");
            assert!(footer.top() >= px(0.) && footer.bottom() <= px(650.));
            assert!(label.top() >= footer.top() && label.bottom() <= footer.bottom());

            for (id, name) in [
                ("KEY_BINDING-down", "search-footer-hint-menu::SelectNext"),
                (
                    "KEY_BINDING-tab",
                    "search-footer-hint-search_everywhere::NextTab",
                ),
                ("KEY_BINDING-enter", "search-footer-hint-menu::Confirm"),
                ("KEY_BINDING-escape", "search-footer-hint-menu::Cancel"),
            ] {
                let key = cx.debug_bounds(id).expect("footer shortcut");
                let hint = cx.debug_bounds(name).expect("complete footer hint");
                assert!(key.left() >= footer.left() && key.right() <= footer.right());
                assert!(key.top() >= footer.top() && key.bottom() <= footer.bottom());
                assert!(label.right() <= key.left() || label.bottom() <= key.top());
                assert!(
                    hint.left() >= footer.left()
                        && hint.right() <= footer.right()
                        && hint.top() >= footer.top()
                        && hint.bottom() <= footer.bottom(),
                    "{name}: complete hint {hint:?} clipped by footer {footer:?}",
                );
                assert!(
                    key.right() < hint.right(),
                    "{name}: hint has no text after its key"
                );
            }
            let last = if include_ignored {
                "search-everywhere-result-1"
            } else {
                "search-everywhere-result-0"
            };
            let last = cx.debug_bounds(last).expect("last fixture result");
            assert!(last.bottom() <= footer.top());
        };
        let project_files = ["feature-preview.rs"];
        let including_ignored = ["feature-preview.ignored.rs", "feature-preview.rs"];
        for (theme, rem) in [
            ("Islands Light", 13.),
            ("Islands Dark", 13.),
            ("Islands Dark", 19.5),
            ("Islands Light", 19.5),
        ] {
            cx.update(|_, cx| {
                let theme = theme::ThemeRegistry::global(cx)
                    .get(theme)
                    .expect("Islands theme");
                theme::GlobalTheme::update_theme(cx, theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            check_scope(cx, Scope::All, false, &project_files);
        }
        double_shift(cx);
        check_scope(cx, Scope::All, true, &including_ignored);
        cx.simulate_keystrokes("ctrl-alt-shift-e");
        cx.run_until_parked();
        check_scope(cx, Scope::All, false, &project_files);

        let scope_button = cx
            .debug_bounds("search-files-project")
            .expect("project files scope control");
        cx.simulate_click(scope_button.center(), Modifiers::none());
        cx.run_until_parked();
        check_scope(cx, Scope::All, true, &including_ignored);
        cx.simulate_keystrokes("ctrl-alt-shift-e");
        cx.run_until_parked();
        check_scope(cx, Scope::All, false, &project_files);

        cx.simulate_keystrokes("ctrl-shift-n");
        cx.run_until_parked();
        check_scope(cx, Scope::Files, false, &project_files);
        let scope_button = cx
            .debug_bounds("search-files-project")
            .expect("Files tab scope control");
        cx.simulate_click(scope_button.center(), Modifiers::none());
        cx.run_until_parked();
        check_scope(cx, Scope::Files, true, &including_ignored);
        cx.simulate_keystrokes("ctrl-shift-n");
        cx.run_until_parked();
        check_scope(cx, Scope::Files, false, &project_files);
        double_shift(cx);
        check_scope(cx, Scope::All, false, &project_files);

        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_modal::<Picker<Search>>(cx).is_none());
        });
        cx.update(|window, _| assert!(editor_focus.is_focused(window)));

        // Reopening through the same gesture should recall the query even after
        // a different picker has occupied the modal layer.
        workspace.update_in(cx, |workspace, window, cx| {
            command_palette::CommandPalette::toggle(workspace, "", window, cx);
        });
        cx.run_until_parked();
        double_shift(cx);
        let reopened = workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).unwrap()
        });
        reopened.read_with(cx, |picker, cx| {
            assert_eq!(picker.query(cx), "feature-preview")
        });
        cx.simulate_input("feature-preview.ignored.rs");
        cx.run_until_parked();
        reopened.read_with(cx, |picker, cx| {
            assert_eq!(picker.query(cx), "feature-preview.ignored.rs")
        });
        double_shift(cx);
        cx.simulate_keystrokes("enter");
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            assert!(workspace.active_modal::<Picker<Search>>(cx).is_none());
            let path = workspace
                .active_item(cx)
                .and_then(|item| item.project_path(cx));
            assert_eq!(
                path.as_ref().map(|path| path.path.as_unix_str()),
                Some("feature-preview.ignored.rs")
            );
        });
    }

    #[gpui::test]
    async fn test_empty_search_restores_recent_files(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        cx.update(init);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({ "previous.rs": "", "current.rs": "", "unopened.rs": "" }),
        )
        .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |workspace, _| workspace.workspace().clone());

        for path in [path!("/project/previous.rs"), path!("/project/current.rs")] {
            let path = project.read_with(cx, |project, cx| {
                project
                    .project_path_for_absolute_path(Path::new(path), cx)
                    .expect("project contains the file")
            });
            workspace
                .update_in(cx, |workspace, window, cx| {
                    workspace.open_path(path, None, true, window, cx)
                })
                .await
                .expect("file opens");
        }

        let previous_focus = cx.update(|window, cx| {
            cx.bind_keys([
                KeyBinding::new("shift shift", Toggle, Some("Workspace")),
                KeyBinding::new("ctrl-shift-n", FindFiles, Some("Workspace")),
                KeyBinding::new("ctrl-alt-shift-e", Toggle, Some("Workspace")),
            ]);
            window.focused(cx).expect("editor has focus")
        });
        let tap_shift = |cx: &mut gpui::VisualTestContext| {
            cx.simulate_modifiers_change(Modifiers::shift());
            cx.simulate_modifiers_change(Modifiers::none());
        };
        let search_is_open = |cx: &gpui::VisualTestContext| {
            workspace.read_with(cx, |workspace, cx| {
                workspace.active_modal::<Picker<Search>>(cx).is_some()
            })
        };
        cx.simulate_modifiers_change(Modifiers::shift());
        cx.simulate_keystrokes("shift-x");
        cx.simulate_modifiers_change(Modifiers::none());
        tap_shift(cx);
        assert!(!search_is_open(cx), "typing with Shift is not a Shift tap");

        tap_shift(cx);

        let picker = workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<Picker<Search>>(cx)
                .expect("Search Everywhere is open")
        });
        let recent = |picker: &Picker<Search>, _: &App| {
            let files = picker
                .delegate
                .hits
                .iter()
                .filter_map(|hit| match hit {
                    Hit::File(_, path, _, _) => Some(path.as_str()),
                    _ => None,
                })
                .collect::<Vec<_>>();
            assert_eq!(files, ["current.rs", "previous.rs"]);
        };
        picker.read_with(cx, recent);

        picker.update_in(cx, |picker, window, cx| {
            picker.update_matches("unopened".to_string(), window, cx);
            picker.update_matches(String::new(), window, cx);
        });
        cx.run_until_parked();
        picker.read_with(cx, recent);

        cx.simulate_input("unopened");
        cx.run_until_parked();
        picker.read_with(cx, |picker, cx| {
            assert_eq!(picker.query(cx), "unopened");
        });
        cx.simulate_keystrokes("ctrl-shift-n");
        cx.run_until_parked();
        picker.read_with(cx, |picker, cx| {
            assert!(picker.delegate.scope == Scope::Files);
            assert_eq!(picker.query(cx), "unopened");
            let [Hit::File(_, path, _, positions)] = picker.delegate.hits.as_slice() else {
                panic!("Files scope should contain only the matching result");
            };
            assert_eq!(path, "unopened.rs");
            assert_eq!(
                result_label(path, 0, positions).highlight_indices(),
                &[0, 1, 2, 3, 4, 5, 6, 7]
            );
        });

        cx.simulate_modifiers_change(Modifiers::shift());
        cx.simulate_modifiers_change(Modifiers::shift() | Modifiers::alt());
        cx.simulate_modifiers_change(Modifiers::shift());
        cx.simulate_modifiers_change(Modifiers::none());
        tap_shift(cx);
        assert!(
            search_is_open(cx),
            "a multi-modifier gesture is not a Shift tap"
        );
        tap_shift(cx);
        assert!(!search_is_open(cx));
        cx.update(|window, _| assert!(previous_focus.is_focused(window)));

        cx.simulate_keystrokes("ctrl-alt-shift-e");
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).is_some()
        }));
        cx.simulate_keystrokes("ctrl-alt-shift-e");
        assert!(workspace.read_with(cx, |workspace, cx| {
            workspace.active_modal::<Picker<Search>>(cx).is_none()
        }));
        cx.update(|window, _| assert!(previous_focus.is_focused(window)));
    }
}
