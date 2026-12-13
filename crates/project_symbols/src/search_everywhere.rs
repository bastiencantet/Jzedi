use std::{
    path::Path,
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
    Action, App, Context, DismissEvent, Entity, FocusHandle, Focusable, Role, Task, TaskExt,
    WeakEntity, Window, actions,
};
use language::SymbolKind;
use picker::{Picker, PickerDelegate};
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

#[derive(Clone, Copy, PartialEq, Eq)]
enum Scope {
    All,
    Classes,
    Files,
    Symbols,
    Actions,
}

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

struct Search {
    project: Entity<Project>,
    workspace: WeakEntity<Workspace>,
    previous_focus: Option<FocusHandle>,
    actions: Vec<Box<dyn Action>>,
    names: Arc<Vec<StringMatchCandidate>>,
    recent_files: Vec<(ProjectPath, String)>,
    scope: Scope,
    include_ignored: bool,
    hits: Vec<Hit>,
    selected: usize,
    cancel: Arc<AtomicBool>,
}

pub(super) fn init(cx: &mut App) {
    cx.observe_new(|workspace: &mut Workspace, _, _: &mut Context<Workspace>| {
        workspace.register_action(|workspace, _: &Toggle, window, cx| {
            open_search(workspace, Scope::All, window, cx);
        });
        workspace.register_action(|workspace, _: &FindClasses, window, cx| {
            open_search(workspace, Scope::Classes, window, cx);
        });
        workspace.register_action(|workspace, _: &FindFiles, window, cx| {
            open_search(workspace, Scope::Files, window, cx);
        });
        workspace.register_action(|workspace, _: &FindSymbols, window, cx| {
            open_search(workspace, Scope::Symbols, window, cx);
        });
        workspace.register_action(|workspace, _: &FindActions, window, cx| {
            open_search(workspace, Scope::Actions, window, cx);
        });
    })
    .detach();
}

fn islands_search(cx: &App) -> bool {
    matches!(cx.theme().name.as_ref(), "Islands Light" | "Islands Dark")
}

fn open_search(
    workspace: &mut Workspace,
    scope: Scope,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let islands = islands_search(cx);
    if (islands || scope != Scope::All)
        && let Some(picker) = workspace.active_modal::<Picker<Search>>(cx)
    {
        picker.update(cx, |picker, cx| {
            if islands && picker.delegate.scope == scope {
                if scope.includes(Scope::Files) {
                    picker.delegate.include_ignored = !picker.delegate.include_ignored;
                    picker.refresh(window, cx);
                }
            } else {
                picker.delegate.scope = scope;
                picker.refresh(window, cx);
            }
            if islands {
                window.focus(&picker.focus_handle(cx), cx);
            }
        });
        return;
    }
    let project = workspace.project().clone();
    let workspace_handle = cx.entity().downgrade();
    let recent_files = recent_files(workspace, project.read(cx), cx);
    workspace.toggle_modal(window, cx, move |window, cx| {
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
        Picker::uniform_list(
            Search {
                workspace: workspace_handle,
                project,
                previous_focus,
                actions,
                names,
                recent_files,
                scope,
                include_ignored: false,
                hits: Vec::new(),
                selected: 0,
                cancel: Arc::default(),
            },
            window,
            cx,
        )
    });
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

impl PickerDelegate for Search {
    type ListItem = ListItem;
    fn name() -> &'static str {
        "Search Everywhere"
    }
    fn match_count(&self) -> usize {
        self.hits.len()
    }
    fn selected_index(&self) -> usize {
        self.selected
    }
    fn set_selected_index(&mut self, index: usize, _: &mut Window, _: &mut Context<Picker<Self>>) {
        self.selected = index;
    }
    fn placeholder_text(&self, _: &mut Window, _: &mut App) -> Arc<str> {
        "Search Everywhere".into()
    }
    fn dismissed(&mut self, _: &mut Window, _: &mut Context<Picker<Self>>) {}

    fn render_editor(
        &self,
        editor: &Arc<dyn picker::ErasedEditor>,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<gpui::Div> {
        const TABS: [Scope; 5] = [
            Scope::All,
            Scope::Classes,
            Scope::Files,
            Scope::Symbols,
            Scope::Actions,
        ];
        let index = TABS
            .iter()
            .position(|scope| *scope == self.scope)
            .unwrap_or_default();
        let change_tab = |picker: &mut Picker<Self>,
                          scope,
                          window: &mut Window,
                          cx: &mut Context<Picker<Self>>| {
            picker.delegate.scope = scope;
            picker.refresh(window, cx);
            window.focus(&picker.focus_handle(cx), cx);
            cx.notify();
        };
        let islands = islands_search(cx);
        let query = if islands {
            editor.render_with_font_size(window, cx, rems(1.))
        } else {
            editor.render(window, cx)
        };
        Some(
            v_flex()
                .key_context("SearchEverywhere")
                .on_action(cx.listener(move |picker, _: &NextTab, window, cx| {
                    change_tab(picker, TABS[(index + 1) % TABS.len()], window, cx)
                }))
                .on_action(cx.listener(move |picker, _: &PreviousTab, window, cx| {
                    change_tab(
                        picker,
                        TABS[(index + TABS.len() - 1) % TABS.len()],
                        window,
                        cx,
                    )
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
                                move |picker, _, window, cx| change_tab(picker, scope, window, cx),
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
        let background = cx.theme().colors().surface_background;
        let hints = [
            ("menu::SelectNext", "Next Result"),
            ("search_everywhere::NextTab", "Next Tab"),
            ("menu::Confirm", "Open"),
            ("menu::Cancel", "Close"),
        ]
        .into_iter()
        .filter_map(|(name, label)| {
            let action = cx.build_action(name, None).log_err()?;
            let binding = KeyBinding::for_action_in(action.as_ref(), &focus, cx);
            binding
                .has_binding(window)
                .then(|| KeybindingHint::new(binding, background).suffix(label))
        })
        .collect::<Vec<_>>();

        let files_scope = (self.scope.includes(Scope::Files)
            && (islands_search(cx) || self.include_ignored))
            .then(|| {
                let (id, label) = if self.include_ignored {
                    ("search-files-with-ignored", "Includes ignored files")
                } else {
                    ("search-files-project", "Project files")
                };
                div()
                    .debug_selector(move || id.into())
                    .child(Label::new(label).size(LabelSize::Small).single_line())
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

    fn finalize_update_matches(
        &mut self,
        _: String,
        _: std::time::Duration,
        _: &mut Window,
        _: &mut Context<Picker<Self>>,
    ) -> bool {
        !self.hits.is_empty()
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
        let scope = self.scope;
        let limit = if scope == Scope::All {
            MIXED_RESULT_LIMIT
        } else {
            SCOPED_RESULT_LIMIT
        };

        if query.trim().is_empty() {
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
        let sets: Vec<_> = worktrees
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
        let names = self.names.clone();
        let symbols = (scope == Scope::Classes || scope.includes(Scope::Symbols)).then(|| {
            self.project
                .update(cx, |project, cx| project.symbols(&query, cx))
        });
        cx.spawn_in(window, async move |picker, cx| {
            let mut hits = Vec::new();
            if scope.includes(Scope::Files) {
                for found in fuzzy_nucleo::match_path_sets(
                    &sets,
                    if location.is_some() {
                        parsed.path.to_str().unwrap_or(&query)
                    } else {
                        &query
                    },
                    &None,
                    Case::Ignore,
                    limit,
                    &cancel,
                    cx.background_executor().clone(),
                )
                .await
                {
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
                .update(cx, |picker, cx| {
                    picker.delegate.hits = hits;
                    cx.notify();
                })
                .log_err();
            if let Some(task) = symbols
                && let Some(symbols) = task.await.log_err()
                && !cancel.load(Ordering::Acquire)
            {
                picker
                    .update(cx, |picker, cx| {
                        let symbols = symbols.into_iter().filter(|symbol| {
                            scope != Scope::Classes
                                || matches!(
                                    symbol.kind,
                                    SymbolKind::Class
                                        | SymbolKind::Interface
                                        | SymbolKind::Enum
                                        | SymbolKind::Struct
                                )
                        });
                        picker
                            .delegate
                            .hits
                            .extend(symbols.take(limit).map(Hit::Symbol));
                        cx.notify();
                    })
                    .log_err();
            }
        })
    }

    fn render_match(
        &self,
        index: usize,
        selected: bool,
        window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<ListItem> {
        let path_style = self.project.read(cx).path_style(cx);
        let muted_icon = |name| Icon::new(name).color(Color::Muted);
        let (icon, name, detail, action, name_start, positions) = match self.hits.get(index)? {
            Hit::File(_, path, _, positions) => {
                let (parent, name) = path
                    .rsplit_once(path_style.primary_separator())
                    .unwrap_or(("", path));
                let icon = FileIcons::get_icon(Path::new(name), cx)
                    .map(Icon::from_path)
                    .unwrap_or_else(|| muted_icon(IconName::File));
                (
                    icon,
                    name,
                    parent.to_owned(),
                    None,
                    path.len() - name.len(),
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
                    positions.as_slice(),
                )
            }
            Hit::Symbol(symbol) => {
                let path = match &symbol.path {
                    SymbolLocation::InProject(path) => path.path.display(path_style),
                    SymbolLocation::OutsideProject { abs_path, .. } => abs_path.to_string_lossy(),
                };
                (
                    muted_icon(IconName::Code),
                    symbol.name.as_str(),
                    format!("{path}:{}", symbol.range.start.0.row + 1),
                    None,
                    0,
                    &[] as &[usize],
                )
            }
        };
        let row = popup::result_row(index)
            .active_selection()
            .toggle_state(selected)
            .start_slot(icon.size(IconSize::Small))
            .when(!detail.is_empty(), |row| {
                row.tooltip(Tooltip::text(format!("{name} · {detail}")))
            });
        let highlight_matches = islands_search(cx);
        let name = if highlight_matches && !positions.is_empty() {
            result_label(name, name_start, positions)
                .truncate()
                .into_any_element()
        } else {
            Label::new(name.to_owned())
                .single_line()
                .truncate()
                .into_any_element()
        };
        let detail = (!detail.is_empty()).then(|| {
            if highlight_matches && !positions.is_empty() {
                result_label(&detail, 0, positions)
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
            .gap(tokens::scaled(tokens::SPACING_SM))
            .child(div().min_w_0().flex_1().overflow_hidden().child(name))
            .when_some(detail, |labels, detail| {
                labels.child(
                    div()
                        .min_w_0()
                        .max_w(relative(0.4))
                        .overflow_hidden()
                        .child(detail),
                )
            });

        Some(row.child(labels).when_some(action, |row, action| {
            let binding = KeyBinding::new(&**action, self.previous_focus.clone(), cx);
            row.when(
                binding.keyboard_shortcut_text(window, cx).is_some(),
                |row| row.end_slot(binding),
            )
        }))
    }
    fn confirm(&mut self, secondary: bool, window: &mut Window, cx: &mut Context<Picker<Self>>) {
        let Some(hit) = self.hits.get(self.selected) else {
            return;
        };
        match hit {
            Hit::File(path, _, location, _) => {
                if let Some(task) = self
                    .workspace
                    .update(cx, |workspace, cx| {
                        let pane =
                            secondary.then(|| workspace.adjacent_pane(window, cx).downgrade());
                        workspace.open_path(path.clone(), pane, true, window, cx)
                    })
                    .log_err()
                {
                    if let Some((row, column)) = *location {
                        cx.spawn_in(window, async move |_, cx| {
                            let item = task.await?;
                            if let Some(editor) = item.downcast::<Editor>() {
                                editor.update_in(cx, |editor, window, cx| {
                                    if let Some(buffer) = editor.buffer().read(cx).as_singleton() {
                                        let point = buffer
                                            .read(cx)
                                            .snapshot()
                                            .point_from_external_input(row, column);
                                        editor.go_to_singleton_buffer_point(point, window, cx);
                                    }
                                })?;
                            }
                            anyhow::Ok(())
                        })
                        .detach_and_log_err(cx);
                    } else {
                        task.detach_and_log_err(cx);
                    }
                }
            }
            Hit::Symbol(symbol) => super::open_symbol(
                &self.project,
                self.workspace.clone(),
                symbol.clone(),
                secondary,
                window,
                cx,
            ),
            Hit::Action(index, _) => {
                let Some(action) = self.actions.get(*index).map(|action| action.boxed_clone())
                else {
                    return;
                };
                let previous_focus = self.previous_focus.clone();
                cx.emit(DismissEvent);
                // The selected action can open another picker in the same modal layer.
                window.defer(cx, move |window, cx| {
                    if let Some(focus) = previous_focus {
                        window.focus(&focus, cx);
                    }
                    window.dispatch_action(action, cx);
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
        assert_eq!(
            result_label(parent, 0, &positions).highlight_indices(),
            &[7, 9, 10]
        );
        assert_eq!(
            result_label(name, start, &positions).highlight_indices(),
            &[0, 2]
        );
    }

    #[gpui::test]
    async fn test_find_files_action_replaces_search_actions(cx: &mut TestAppContext) {
        crate::tests::init_test(cx);
        cx.update(init);

        let project = Project::test(FakeFs::new(cx.executor()), [], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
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
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/project"),
            json!({"previous.rs": "", "current.rs": ""}),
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
                    if current == "current.rs" && previous == "previous.rs"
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

                search.update_in(cx, |picker, window, cx| {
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

            for id in ["KEY_BINDING-enter", "KEY_BINDING-escape"] {
                let key = cx.debug_bounds(id).expect("footer shortcut");
                assert!(key.left() >= footer.left() && key.right() <= footer.right());
                assert!(key.top() >= footer.top() && key.bottom() <= footer.bottom());
                assert!(label.right() <= key.left() || label.bottom() <= key.top());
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
        check_scope(cx, Scope::All, false, &project_files);
        double_shift(cx);
        check_scope(cx, Scope::All, true, &including_ignored);
        cx.simulate_keystrokes("ctrl-alt-shift-e");
        cx.run_until_parked();
        check_scope(cx, Scope::All, false, &project_files);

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

        double_shift(cx);
        cx.simulate_input("feature-preview.ignored.rs");
        cx.run_until_parked();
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
