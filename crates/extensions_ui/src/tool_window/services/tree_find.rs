use super::*;
use std::{cell::RefCell, rc::Rc};

type Frame = (u64, u64);
const MAX_QUERY_BYTES: usize = 1024;

#[derive(Clone, Copy, PartialEq, Eq)]
struct Occurrence {
    frame: Frame,
    position: usize,
    index: usize,
}

#[derive(Default)]
struct Matches {
    frame: Option<Frame>,
    query: String,
    items: Vec<Occurrence>,
    active: Option<usize>,
    revision: u64,
    reveal: bool,
}

impl Matches {
    fn prepare(&mut self, frame: Frame, query: String, controls: &[Control]) {
        let same_frame = self.frame == Some(frame);
        let changed_query = self.query != query;
        if same_frame && !changed_query {
            return;
        }
        self.revision = self.revision.wrapping_add(1);
        self.frame = Some(frame);
        self.query = query;
        self.items.clear();
        if self.query.len() <= MAX_QUERY_BYTES && !self.query.trim().is_empty() {
            let query = self.query.trim().to_lowercase();
            self.items.extend(
                service_tree_rows(controls)
                    .enumerate()
                    .filter(|(_, row)| {
                        matches!(row.role, ServiceRole::Branch | ServiceRole::Item)
                            && row.label.to_lowercase().contains(&query)
                    })
                    .filter_map(|(position, row)| {
                        Some(Occurrence {
                            frame,
                            position,
                            index: row.index?,
                        })
                    }),
            );
        }
        // The wire row index is only an occurrence within this published frame.
        // A refresh may put a different provider at the very same index and label.
        self.active = (same_frame && changed_query && !self.items.is_empty()).then_some(0);
        self.reveal = self.active.is_some();
    }

    fn step(&mut self, previous: bool) {
        let count = self.items.len();
        if count == 0 {
            return;
        }
        self.active = Some(match self.active {
            Some(index) if previous => (index + count - 1) % count,
            Some(index) => (index + 1) % count,
            None if previous => count - 1,
            None => 0,
        });
        self.revision = self.revision.wrapping_add(1);
        self.reveal = true;
    }

    fn current(&self) -> Option<Occurrence> {
        self.active.map(|index| self.items[index])
    }

    fn status(&self) -> String {
        if self.query.len() > MAX_QUERY_BYTES {
            "Search text is too long".into()
        } else if self.query.trim().is_empty() {
            String::new()
        } else if self.items.is_empty() {
            "No matches".into()
        } else if let Some(active) = self.active {
            format!("{} of {}", active + 1, self.items.len())
        } else {
            format!("{} matches", self.items.len())
        }
    }
}

pub(super) fn tree_find_shortcut(event: &KeyDownEvent) -> bool {
    event.keystroke.key == "f" && event.keystroke.modifiers == Modifiers::secondary_key()
}

pub(in super::super) struct TreeFind {
    input: Entity<InputField>,
    matches: Rc<RefCell<Matches>>,
    _edit: Subscription,
}

impl TreeFind {
    pub(super) fn new(frame: Frame, window: &mut Window, cx: &mut App) -> Self {
        let input = cx.new(|cx| {
            InputField::new(window, cx, "Find visible resources")
                .start_icon(IconName::MagnifyingGlass)
                .label_min_width(px(0.))
        });
        let edit = input.read(cx).editor().clone().subscribe(
            Box::new(|event, window, _| {
                if event == ui_input::ErasedEditorEvent::BufferEdited {
                    window.refresh();
                }
            }),
            window,
            cx,
        );
        Self {
            input,
            matches: Rc::new(RefCell::new(Matches {
                frame: Some(frame),
                ..Matches::default()
            })),
            _edit: edit,
        }
    }

    pub(super) fn id(&self) -> EntityId {
        self.input.entity_id()
    }

    pub(super) fn focus(&self, window: &mut Window, cx: &mut App) {
        self.input.focus_handle(cx).focus(window, cx);
    }

    pub(super) fn prepare(&self, frame: Option<Frame>, controls: &[Control], cx: &App) {
        if let Some(frame) = frame {
            self.matches
                .borrow_mut()
                .prepare(frame, self.input.read(cx).text(cx), controls);
        }
    }

    pub(super) fn highlights(&self, frame: Option<Frame>, position: usize, index: usize) -> bool {
        self.matches.borrow().current().is_some_and(|result| {
            frame == Some(result.frame) && (position, index) == (result.position, result.index)
        })
    }

    pub(super) fn reveal(
        &self,
        tree: Div,
        scroll: ScrollHandle,
        frame: Option<Frame>,
        is_current: impl Fn(&App) -> bool + Clone + 'static,
    ) -> Div {
        let state = self.matches.borrow();
        let Some(target) = state
            .current()
            .filter(|target| state.reveal && Some(target.frame) == frame)
        else {
            return tree;
        };
        let revision = state.revision;
        let matches = self.matches.clone();
        let input = self.input.clone();
        tree.on_children_prepainted(move |_, window, cx| {
            let Some(row) = scroll.bounds_for_item(target.position) else {
                return;
            };
            let scroll = scroll.clone();
            let matches = matches.clone();
            let current = is_current.clone();
            let input = input.clone();
            window.defer(cx, move |window, cx| {
                if !current(cx) {
                    return;
                }
                let mut state = matches.borrow_mut();
                if !state.reveal
                    || state.revision != revision
                    || state.current() != Some(target)
                    || state.query != input.read(cx).text(cx)
                {
                    return;
                }
                state.reveal = false;
                let viewport = scroll.bounds();
                let mut offset = scroll.offset();
                let top = row.top() + offset.y;
                let bottom = row.bottom() + offset.y;
                let shift = if top < viewport.top() || row.size.height > viewport.size.height {
                    viewport.top() - top
                } else {
                    (viewport.bottom() - bottom).min(px(0.))
                };
                if shift != px(0.) {
                    offset.y = (offset.y + shift).clamp(-scroll.max_offset().y, px(0.));
                    scroll.set_offset(offset);
                    window.refresh();
                }
            });
        })
    }

    pub(super) fn bar(
        &self,
        enabled: bool,
        is_current: impl Fn(&App) -> bool + Clone + 'static,
        close: impl Fn(&mut Window, &mut App) -> bool + Clone + 'static,
    ) -> Stateful<Div> {
        let state = self.matches.borrow();
        let active = enabled && !state.items.is_empty();
        let status = state.status();
        let enter = navigate(self.matches.clone(), self.input.clone(), is_current.clone());
        let arrows = enter.clone();
        let keys_input = self.input.clone();
        let cancel_input = self.input.clone();
        let keys_current = is_current.clone();

        let cancel = close.clone();
        let dismiss = close.clone();

        h_flex()
            .id("services-tree-find")
            .debug_selector(|| "services-tree-find".into())
            .tab_group()
            .flex_wrap()
            .gap(toolbar::button_gap())
            .px_1()
            .py_1()
            .capture_action(move |_: &editor::actions::Cancel, window, cx| {
                if !cancel_input.read(cx).editor().has_marked_text(cx) && cancel(window, cx) {
                    cx.stop_propagation();
                } else {
                    cx.propagate();
                }
            })
            .capture_key_down(move |event, window, cx| {
                if keys_input.read(cx).editor().has_marked_text(cx) {
                    return;
                }
                let modifiers = event.keystroke.modifiers;
                if event.keystroke.key == "escape" && !modifiers.modified() {
                    if close(window, cx) {
                        cx.stop_propagation();
                    }
                    return;
                }
                if !keys_current(cx) {
                    return;
                }
                if tree_find_shortcut(event) {
                    keys_input.focus_handle(cx).focus(window, cx);
                } else if event.keystroke.key == "enter"
                    && !(Modifiers {
                        shift: false,
                        ..modifiers
                    })
                    .modified()
                    && keys_input.focus_handle(cx).contains_focused(window, cx)
                {
                    enter(modifiers.shift, window, cx);
                } else {
                    return;
                }
                cx.stop_propagation();
            })
            .on_key_down(|event, window, cx| {
                navigate_service_tab(event, window, cx);
            })
            .child(div().min_w(px(110.)).flex_1().child(self.input.clone()))
            .child(Label::new(status).size(LabelSize::Small))
            .children(
                [
                    (
                        "previous-resource",
                        "Previous match",
                        IconName::ChevronUp,
                        true,
                    ),
                    ("next-resource", "Next match", IconName::ChevronDown, false),
                ]
                .map(|(id, label, icon, previous)| {
                    let arrows = arrows.clone();
                    toolbar::panel_button(id, icon)
                        .aria_label(label)
                        .tooltip(move |_, cx| Tooltip::simple(label, cx))
                        .tab_index(0isize)
                        .disabled(!active)
                        .on_click(move |_, window, cx| arrows(previous, window, cx))
                }),
            )
            .child(
                toolbar::panel_button("close-tree-find", IconName::Close)
                    .aria_label("Close tree find")
                    .tooltip(|_, cx| Tooltip::simple("Close tree find", cx))
                    .tab_index(0isize)
                    .on_click(move |_, window, cx| {
                        dismiss(window, cx);
                    }),
            )
    }
}

fn navigate(
    matches: Rc<RefCell<Matches>>,
    input: Entity<InputField>,
    is_current: impl Fn(&App) -> bool + Clone + 'static,
) -> impl Fn(bool, &mut Window, &mut App) + Clone + 'static {
    move |previous, window, cx| {
        let query_is_current = matches.borrow().query == input.read(cx).text(cx);
        if is_current(cx) && query_is_current {
            matches.borrow_mut().step(previous);
            window.refresh();
        }
    }
}

#[cfg(test)]
mod tests {
    use core::prelude::v1::test;
    use super::*;
    use std::cell::Cell;

    fn row(role: ServiceRole, depth: u8, index: Option<usize>, label: &str) -> Control {
        Control::Service(ServiceRow {
            role,
            depth,
            index,
            label: label.to_owned(),
            selected: false,
            expanded: false,
        })
    }

    fn tree() -> Vec<Control> {
        use ServiceRole::*;
        let mut controls = vec![
            row(Branch, 0, Some(1), "First provider"),
            row(Item, 1, Some(2), "Échantillon"),
            row(Empty, 1, None, "Échantillon unavailable"),
        ];
        controls.extend((3..24).map(|id| row(Item, 1, Some(id), "filler")));
        controls.extend([
            row(Branch, 0, Some(24), "Second provider"),
            row(Item, 1, Some(25), "Échantillon"),
            row(Branch, 1, Some(26), "Collapsed group"),
            row(Details, 0, None, ""),
            row(Item, 1, Some(27), "Échantillon hidden in details"),
        ]);
        controls
    }

    #[test]
    fn tree_find_invalidates_homonymous_occurrences_at_every_new_frame() {
        let mut matches = Matches {
            frame: Some((7, 1)),
            ..Matches::default()
        };
        let mut controls = tree();
        matches.prepare((7, 1), "éCHAN".into(), &controls);
        assert_eq!(matches.items.len(), 2);
        let original = matches.current().unwrap();
        assert_eq!((original.position, original.index), (1, 2));
        matches.step(true);
        assert_eq!(matches.current().unwrap().index, 25);
        matches.step(false);
        assert_eq!(matches.current().unwrap().index, 2);

        controls.swap(1, 25);
        matches.prepare((7, 2), "éCHAN".into(), &controls);
        assert_eq!(matches.status(), "2 matches");
        assert!(matches.current().is_none() && !matches.reveal);
        matches.step(false);
        assert_eq!(matches.current().unwrap().index, 2);
        matches.prepare((7, 3), "éCHAN".into(), &controls[..1]);
        assert_eq!(matches.status(), "No matches");
        assert!(matches.current().is_none());
        matches.prepare((8, 1), "éCHAN".into(), &tree());
        assert_eq!(matches.status(), "2 matches");
        assert!(matches.current().is_none() && !matches.reveal);
    }

    #[gpui::test]
    fn services_tree_find_reveals_exact_rows_without_dispatching_selection(
        cx: &mut TestAppContext,
    ) {
        struct Fixture {
            frame: Frame,
            live: Rc<Cell<Frame>>,
            controls: Vec<Control>,
            search: Option<TreeFind>,
            scroll: ScrollHandle,
            tree_focus: FocusHandle,
            other_focus: FocusHandle,
            activations: Rc<Cell<usize>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                let frame = self.frame;
                let bar = self.search.as_ref().map(|search| {
                    let owner = cx.weak_entity();
                    let id = search.id();
                    let live = self.live.clone();
                    let current = move |cx: &App| {
                        live.get() == frame
                            && owner.upgrade().is_some_and(|view| {
                                view.read(cx)
                                    .search
                                    .as_ref()
                                    .is_some_and(|find| find.id() == id)
                            })
                    };
                    search.prepare(Some(frame), &self.controls, cx);
                    let close = cx.weak_entity();
                    let bar = search.bar(true, current.clone(), move |window, cx| {
                        close.upgrade().is_some_and(|view| {
                            view.update(cx, |fixture, cx| {
                                fixture.search = None;
                                fixture.tree_focus.focus(window, cx);
                                cx.notify();
                                true
                            })
                        })
                    });
                    (search, current, bar)
                });
                let rows = v_flex()
                    .when_some(bar.as_ref(), |tree, (search, current, _)| {
                        search.reveal(tree, self.scroll.clone(), Some(frame), current.clone())
                    })
                    .id("test-tree-find-scroll")
                    .h(px(100.))
                    .w(px(380.))
                    .track_scroll(&self.scroll)
                    .track_focus(&self.tree_focus)
                    .overflow_y_scroll()
                    .on_key_down(cx.listener(|fixture, event, window, cx| {
                        if !fixture.tree_focus.is_focused(window) {
                            return;
                        }
                        if tree_find_shortcut(event) && fixture.live.get() == fixture.frame {
                            let search = fixture
                                .search
                                .get_or_insert_with(|| TreeFind::new(fixture.frame, window, cx));
                            search.focus(window, cx);
                            cx.stop_propagation();
                            cx.notify();
                        } else if service_tree_navigation(&fixture.controls, event).is_some() {
                            fixture.activations.set(fixture.activations.get() + 1);
                        }
                    }))
                    .children(service_tree_rows(&self.controls).enumerate().map(
                        |(position, row)| {
                            let found = row.index.is_some_and(|index| {
                                self.search.as_ref().is_some_and(|search| {
                                    search.highlights(Some(frame), position, index)
                                })
                            });
                            div()
                                .h(px(22.))
                                .flex_none()
                                .debug_selector(|| {
                                    if found {
                                        format!("tree-result-{position}")
                                    } else {
                                        format!("row-{position}")
                                    }
                                })
                                .child(Label::new(row.label.clone()))
                        },
                    ));
                v_flex()
                    .children(bar.map(|(_, _, bar)| bar))
                    .child(rows)
                    .child(div().id("other-surface").track_focus(&self.other_focus))
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
            cx.bind_keys([KeyBinding::new(
                "escape",
                editor::actions::Cancel,
                Some("Editor"),
            )]);
        });
        let live = Rc::new(Cell::new((7, 1)));
        let activations = Rc::new(Cell::new(0));
        let scroll = ScrollHandle::new();
        let (view, cx) = cx.add_window_view(|_, cx| Fixture {
            frame: live.get(),
            live: live.clone(),
            controls: tree(),
            search: None,
            scroll: scroll.clone(),
            tree_focus: cx.focus_handle(),
            other_focus: cx.focus_handle(),
            activations: activations.clone(),
        });
        let (tree_focus, other_focus) = view.read_with(cx, |fixture, _| {
            (fixture.tree_focus.clone(), fixture.other_focus.clone())
        });
        let shortcut = if cfg!(target_os = "macos") {
            "cmd-f"
        } else {
            "ctrl-f"
        };
        cx.update(|window, cx| {
            window.activate_window();
            other_focus.focus(window, cx);
        });
        cx.run_until_parked();
        cx.simulate_keystrokes(shortcut);
        assert!(cx.debug_bounds("services-tree-find").is_none());

        cx.update(|window, cx| tree_focus.focus(window, cx));
        cx.run_until_parked();
        cx.simulate_keystrokes(shortcut);
        cx.simulate_input("éCHAN");
        cx.run_until_parked();
        assert!(cx.debug_bounds("tree-result-1").is_some());
        assert_eq!(scroll.offset().y, px(0.));
        cx.simulate_keystrokes("enter");
        assert!(cx.debug_bounds("tree-result-25").is_some());
        assert!(scroll.offset().y < px(0.));
        cx.simulate_keystrokes("shift-enter");
        assert!(cx.debug_bounds("tree-result-1").is_some());
        let reached = scroll.offset();

        live.set((7, 2));
        cx.simulate_keystrokes("enter");
        assert_eq!(scroll.offset(), reached);
        view.update(cx, |fixture, cx| {
            fixture.frame = (7, 2);
            fixture.controls.swap(1, 25);
            cx.notify();
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("tree-result-1").is_none());
        assert!(cx.debug_bounds("tree-result-25").is_none());
        assert_eq!(scroll.offset(), reached);
        cx.simulate_keystrokes("enter");
        assert!(cx.debug_bounds("tree-result-1").is_some());
        let find_input = view.read_with(cx, |fixture, _| {
            fixture.search.as_ref().unwrap().input.clone()
        });
        cx.update(|window, cx| {
            find_input.update(cx, |field, cx| field.set_text("missing", window, cx));
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("tree-result-1").is_none());
        view.read_with(cx, |fixture, _| {
            assert_eq!(
                fixture.search.as_ref().unwrap().matches.borrow().status(),
                "No matches"
            );
        });
        cx.simulate_keystrokes("escape");
        assert!(cx.debug_bounds("services-tree-find").is_none());
        cx.update(|window, _| assert!(tree_focus.is_focused(window)));
        assert_eq!(activations.get(), 0);
    }
}
