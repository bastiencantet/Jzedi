use super::*;
use std::ops::Range;

const MAX_DOCUMENT_BYTES: usize = 128 * 1024;
const MAX_QUERY_BYTES: usize = 1024;

#[derive(Default)]
struct Matches {
    text: SharedString,
    query: String,
    document_too_large: bool,
    total: usize,
    index: usize,
    active: Option<Range<usize>>,
    revision: u64,
    reveal: bool,
}

impl Matches {
    fn update(&mut self, text: &str, query: String) {
        let changed_query = self.query != query;
        if !changed_query && self.text.as_ref() == text {
            return;
        }
        let follow = changed_query || self.reveal;
        self.revision = self.revision.wrapping_add(1);
        self.document_too_large = text.len() > MAX_DOCUMENT_BYTES;
        self.text = if !self.document_too_large {
            text.to_owned().into()
        } else {
            SharedString::default()
        };
        self.query = query;
        self.total = if self.query.is_empty() || self.query.len() > MAX_QUERY_BYTES {
            0
        } else {
            self.text.match_indices(self.query.as_str()).count()
        };
        self.index = if changed_query {
            0
        } else {
            self.index.min(self.total.saturating_sub(1))
        };
        self.select(follow);
    }

    fn step(&mut self, previous: bool) {
        if self.total == 0 {
            return;
        }
        self.index = if previous {
            (self.index + self.total - 1) % self.total
        } else {
            (self.index + 1) % self.total
        };
        self.revision = self.revision.wrapping_add(1);
        self.select(true);
    }

    fn select(&mut self, reveal: bool) {
        self.active = (self.total > 0)
            .then(|| {
                self.text
                    .match_indices(self.query.as_str())
                    .nth(self.index)
                    .map(|(start, text)| start..start + text.len())
            })
            .flatten();
        self.reveal = reveal && self.active.is_some();
    }

    fn count_label(&self) -> String {
        if self.query.len() > MAX_QUERY_BYTES {
            "Search text is too long".into()
        } else if self.query.is_empty() {
            String::new()
        } else if self.document_too_large {
            "Document exceeds the search limit".into()
        } else if self.total == 0 {
            "No matches".into()
        } else {
            format!("{} of {}", self.index + 1, self.total)
        }
    }
}

pub(super) struct PaintedDocument {
    layout: TextLayout,
    text: SharedString,
    viewport: Bounds<Pixels>,
    wrapped: bool,
}

impl PaintedDocument {
    fn reflow_offset(&self, next: &Self) -> Option<Pixels> {
        if self.wrapped == next.wrapped
            && (!next.wrapped || self.viewport.size.width == next.viewport.size.width)
        {
            return None;
        }
        // Keep the first visible source position across reflow. An appended
        // suffix preserves that position, whereas a replaced buffer may not.
        if !next.text.starts_with(self.text.as_ref()) {
            return None;
        }
        let top = self.viewport.top();
        let index = match self
            .layout
            .index_for_position(point(self.layout.bounds().left(), top))
        {
            Ok(index) | Err(index) => index,
        };
        let before = self.layout.position_for_index(index)?;
        let after = next.layout.position_for_index(index)?;
        Some(next.viewport.top() - after.y + before.y - top)
    }
}

pub(super) struct DocumentFind {
    input: Entity<InputField>,
    matches: Matches,
    _edit: Subscription,
}

fn find_shortcut(event: &KeyDownEvent) -> bool {
    event.keystroke.key == "f" && event.keystroke.modifiers == Modifiers::secondary_key()
}

impl DocumentViewport {
    fn open_find(&self, window: &mut Window, cx: &mut App) {
        let mut current = self.find.borrow_mut();
        let find = current.get_or_insert_with(|| {
            let input = cx.new(|cx| {
                InputField::new(window, cx, "Find in document")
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
            DocumentFind {
                input,
                matches: Matches::default(),
                _edit: edit,
            }
        });
        find.input.focus_handle(cx).focus(window, cx);
        window.refresh();
    }

    fn step_find(&self, previous: bool, window: &mut Window) {
        if let Some(find) = self.find.borrow_mut().as_mut() {
            find.matches.step(previous);
            window.refresh();
        }
    }

    fn find_composing(&self, cx: &App) -> bool {
        self.find
            .borrow()
            .as_ref()
            .is_some_and(|find| find.input.read(cx).editor().has_marked_text(cx))
    }

    fn dismiss_find(&self, window: &mut Window, cx: &mut App) {
        self.clear_find();
        self.focus(cx).focus(window, cx);
        window.refresh();
    }

    pub(super) fn find_key(
        &self,
        event: &KeyDownEvent,
        window: &mut Window,
        cx: &mut App,
        is_current: &impl Fn(&App) -> bool,
    ) {
        if find_shortcut(event) && is_current(cx) {
            self.open_find(window, cx);
            cx.stop_propagation();
        }
    }

    pub(super) fn find_bar(
        &self,
        id: SharedString,
        enabled: bool,
        is_current: impl Fn(&App) -> bool + Clone + 'static,
    ) -> Option<Stateful<Div>> {
        let state = self.find.borrow();
        let find = state.as_ref()?;
        let key_view = self.clone();
        let key_current = is_current.clone();
        let close_view = self.clone();
        let close_current = is_current.clone();
        let cancel_view = self.clone();
        let cancel_current = is_current.clone();
        let status = find.matches.count_label();
        let active = enabled && find.matches.total > 0;
        Some(
            h_flex()
                .id(id)
                .debug_selector(|| "services-document-find".into())
                .tab_group()
                .flex_wrap()
                .gap(toolbar::button_gap())
                .px_3()
                .py_1()
                .capture_action(move |_: &editor::actions::Cancel, window, cx| {
                    if cancel_current(cx) && !cancel_view.find_composing(cx) {
                        cancel_view.dismiss_find(window, cx);
                        cx.stop_propagation();
                    } else {
                        cx.propagate();
                    }
                })
                .capture_key_down(move |event, window, cx| {
                    if !key_current(cx) {
                        return;
                    }
                    let modifiers = event.keystroke.modifiers;
                    if find_shortcut(event) {
                        key_view.open_find(window, cx);
                    } else if event.keystroke.key == "escape" && !modifiers.modified() {
                        if key_view.find_composing(cx) {
                            return;
                        }
                        key_view.dismiss_find(window, cx);
                    } else if event.keystroke.key == "enter"
                        && !(Modifiers {
                            shift: false,
                            ..modifiers
                        })
                        .modified()
                        && key_view.find.borrow().as_ref().is_some_and(|find| {
                            find.input.focus_handle(cx).contains_focused(window, cx)
                        })
                    {
                        if key_view.find_composing(cx) {
                            return;
                        }
                        key_view.step_find(modifiers.shift, window);
                    } else {
                        return;
                    }
                    cx.stop_propagation();
                })
                .on_key_down(|event, window, cx| {
                    navigate_service_tab(event, window, cx);
                })
                .child(div().min_w(px(112.)).flex_1().child(find.input.clone()))
                .child(Label::new(status).size(LabelSize::Small))
                .children(
                    [
                        (
                            "previous-match",
                            "Previous match",
                            IconName::ChevronUp,
                            true,
                        ),
                        ("next-match", "Next match", IconName::ChevronDown, false),
                    ]
                    .map(|(id, label, icon, previous)| {
                        let viewport = self.clone();
                        let current = is_current.clone();
                        toolbar::panel_button(id, icon)
                            .aria_label(label)
                            .tooltip(move |_, cx| Tooltip::simple(label, cx))
                            .tab_index(0)
                            .disabled(!active)
                            .on_click(move |_, window, cx| {
                                if current(cx) {
                                    viewport.step_find(previous, window);
                                }
                            })
                    }),
                )
                .child(
                    toolbar::panel_button("dismiss-document-find", IconName::Close)
                        .aria_label("Close find")
                        .tooltip(|_, cx| Tooltip::simple("Close find", cx))
                        .tab_index(0)
                        .disabled(!enabled)
                        .on_click(move |_, window, cx| {
                            if close_current(cx) {
                                close_view.dismiss_find(window, cx);
                            }
                        }),
                ),
        )
    }

    pub(super) fn searchable_document(
        &self,
        id: impl Into<ElementId>,
        text: &str,
        is_current: impl Fn(&App) -> bool + Clone + 'static,
        cx: &App,
    ) -> Stateful<Div> {
        let mut state = self.find.borrow_mut();
        if let Some(find) = state.as_mut() {
            find.matches.update(text, find.input.read(cx).text(cx));
        }
        let highlights = state.as_ref().and_then(|find| find.matches.active.clone());
        let target = state.as_ref().and_then(|find| {
            if find.matches.reveal {
                Some((
                    find.input.entity_id(),
                    find.matches.revision,
                    find.matches.active.clone()?,
                ))
            } else {
                None
            }
        });
        drop(state);
        let source = SharedString::from(text.to_owned());
        let text = StyledText::new(source.clone()).with_highlights(highlights.map(|range| {
            (
                range,
                HighlightStyle {
                    background_color: Some(cx.theme().colors().search_match_background),
                    ..Default::default()
                },
            )
        }));
        let layout = text.layout().clone();
        let wrapped = self.wrapped.get();
        let reveal_view = self.clone();
        let reveal_current = is_current.clone();
        let document = service_document_text(cx)
            .when(wrapped, |doc| doc.w_full().min_w_0().whitespace_normal())
            .when(!wrapped, |doc| doc.whitespace_nowrap())
            .child(text)
            .on_children_prepainted(move |_, window, cx| {
                let viewport = reveal_view.clone();
                let current = reveal_current.clone();
                let next = PaintedDocument {
                    layout: layout.clone(),
                    text: source.clone(),
                    viewport: viewport.scroll.bounds(),
                    wrapped,
                };
                let previous = viewport.painted.replace(Some(next));
                if let Some((input, revision, range)) = target.as_ref() {
                    let Some(start) = layout.position_for_index(range.start) else {
                        return;
                    };
                    let Some(end) = layout.position_for_index(range.end) else {
                        return;
                    };
                    let (input, revision) = (*input, *revision);
                    let height = layout.line_height();
                    window.defer(cx, move |window, cx| {
                        if !current(cx) || viewport.wrapped.get() != wrapped {
                            return;
                        }
                        let mut state = viewport.find.borrow_mut();
                        let Some(find) = state.as_mut() else { return };
                        if find.input.entity_id() != input
                            || !find.matches.reveal
                            || find.matches.revision != revision
                        {
                            return;
                        }
                        find.matches.reveal = false;
                        viewport.unpin();
                        reveal_match(
                            &viewport.scroll,
                            (!wrapped).then_some(&viewport.horizontal),
                            start,
                            end,
                            height,
                        );
                        window.refresh();
                    });
                } else if viewport.pinned.get() != Some(true)
                    && let Some(previous) = previous
                    && let Some(delta) = viewport
                        .painted
                        .borrow()
                        .as_ref()
                        .and_then(|next| previous.reflow_offset(next))
                {
                    let before = viewport.scroll.offset();
                    let mut offset = before;
                    offset.y = (offset.y + delta).clamp(-viewport.scroll.max_offset().y, px(0.));
                    if offset != before {
                        let scroll = viewport.scroll.clone();
                        let wrap_state = viewport.wrapped.clone();
                        window.defer(cx, move |window, cx| {
                            if current(cx)
                                && wrap_state.get() == wrapped
                                && scroll.offset() == before
                            {
                                scroll.set_offset(offset);
                                window.refresh();
                            }
                        });
                    }
                }
            });
        let keys_view = self.clone();
        let keys_current = is_current.clone();
        let click_focus = self.focus(cx);
        service_document_box(id, document, wrapped)
            .when(!wrapped, |document| document.track_scroll(&self.horizontal))
            .on_mouse_down(MouseButton::Left, move |_, window, cx| {
                if is_current(cx) {
                    click_focus.focus(window, cx);
                }
            })
            .on_key_down(move |event, window, cx| {
                keys_view.find_key(event, window, cx, &keys_current);
            })
    }
}

fn reveal_match(
    vertical: &ScrollHandle,
    horizontal: Option<&ScrollHandle>,
    start: Point<Pixels>,
    end: Point<Pixels>,
    height: Pixels,
) {
    fn delta(start: Pixels, end: Pixels, low: Pixels, high: Pixels) -> Pixels {
        if start < low || end - start > high - low {
            low - start
        } else {
            (high - end).min(px(0.))
        }
    }
    let viewport = vertical.bounds();
    let mut offset = vertical.offset();
    offset.y = (offset.y + delta(start.y, end.y + height, viewport.top(), viewport.bottom()))
        .clamp(-vertical.max_offset().y, px(0.));
    vertical.set_offset(offset);

    let Some(horizontal) = horizontal else { return };
    let viewport = horizontal.bounds();
    let mut offset = horizontal.offset();
    offset.x = (offset.x
        + delta(
            start.x.min(end.x),
            start.x.max(end.x),
            viewport.left(),
            viewport.right(),
        ))
    .clamp(-horizontal.max_offset().x, px(0.));
    horizontal.set_offset(offset);
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{cell::Cell, rc::Rc};

    #[test]
    fn document_matches_use_literal_utf8_and_reveal_only_explicit_navigation() {
        let mut matches = Matches::default();
        let text = "first é🙂\nline é🙂";
        matches.update(text, "é🙂".into());
        assert_eq!(matches.total, 2);
        let first = matches.active.clone().unwrap();
        assert_eq!(&text[first.clone()], "é🙂");
        assert!(matches.reveal);
        matches.reveal = false;

        let appended = format!("{text}\npartial é🙂");
        matches.update(&appended, "é🙂".into());
        assert_eq!(matches.total, 3);
        assert_eq!(matches.active, Some(first.clone()));
        assert!(!matches.reveal);

        matches.step(true);
        assert_eq!(matches.count_label(), "3 of 3");
        let last = matches.active.clone().unwrap();
        assert_eq!(last.end, appended.len());
        assert_eq!(&appended[last], "é🙂");
        assert!(matches.reveal);
        matches.step(false);
        assert_eq!(matches.active, Some(first));

        matches.update(&appended, "É🙂".into());
        assert_eq!(matches.count_label(), "No matches");
        assert!(!matches.reveal);
        matches.step(true);
        assert!(matches.active.is_none());
        matches.update(&appended, "🙂".repeat(300));
        assert_eq!(matches.count_label(), "Search text is too long");
        matches.update(&"x".repeat(MAX_DOCUMENT_BYTES + 1), "x".into());
        assert_eq!(matches.count_label(), "Document exceeds the search limit");
    }

    #[gpui::test]
    fn services_document_find_reveals_matches_and_ignores_retired_frames(cx: &mut TestAppContext) {
        struct Fixture {
            text: String,
            width: Pixels,
            viewport: DocumentViewport,
            shown: u64,
            current: Rc<Cell<u64>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                let shown = self.shown;
                let current = self.current.clone();
                let is_current = move |_: &App| current.get() == shown;
                let document = self
                    .viewport
                    .searchable_document("same-title", &self.text, is_current.clone(), cx)
                    .track_focus(&self.viewport.focus(cx));
                v_flex()
                    .w(self.width)
                    .child(div().debug_selector(|| "document-wrap".into()).child(
                        service_document_wrap(
                            "wrap",
                            self.viewport.clone(),
                            true,
                            is_current.clone(),
                        ),
                    ))
                    .children(self.viewport.find_bar("find".into(), true, is_current))
                    .child(
                        v_flex()
                            .id("document-vertical-scroll")
                            .track_scroll(&self.viewport.scroll)
                            .h(px(120.))
                            .overflow_y_scroll()
                            .child(document),
                    )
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
        let current = Rc::new(Cell::new(1));
        let viewport = DocumentViewport::default();
        let (view, cx) = cx.add_window_view(|_, _| Fixture {
            text: format!(
                "start\nhttps://fixture.invalid/{}\n{}é🙂\n{}{}é🙂",
                "x".repeat(360),
                "filler\n".repeat(24),
                "middle\n".repeat(28),
                "....".repeat(150)
            ),
            width: px(380.),
            viewport: viewport.clone(),
            shown: 1,
            current: current.clone(),
        });
        cx.update(|window, cx| {
            window.activate_window();
            viewport.focus(cx).focus(window, cx);
        });
        cx.run_until_parked();
        let shortcut = if cfg!(target_os = "macos") {
            "cmd-f"
        } else {
            "ctrl-f"
        };
        cx.simulate_keystrokes(shortcut);
        assert!(cx.debug_bounds("services-document-find").is_some());
        cx.simulate_input("é🙂");
        cx.run_until_parked();
        assert_eq!(
            viewport
                .find
                .borrow()
                .as_ref()
                .unwrap()
                .matches
                .count_label(),
            "1 of 2"
        );
        let first = viewport.scroll.offset().y;
        assert!(first < px(0.));
        cx.simulate_keystrokes("enter");
        assert_eq!(
            viewport
                .find
                .borrow()
                .as_ref()
                .unwrap()
                .matches
                .count_label(),
            "2 of 2"
        );
        assert!(viewport.scroll.offset().y < first);
        assert!(viewport.horizontal.offset().x < px(0.));
        cx.simulate_keystrokes("shift-enter");
        assert_eq!(
            viewport
                .find
                .borrow()
                .as_ref()
                .unwrap()
                .matches
                .count_label(),
            "1 of 2"
        );

        let previous = viewport.scroll.offset();
        view.update(cx, |fixture, cx| {
            fixture.text.push_str("\nfinal partial é🙂");
            cx.notify();
        });
        cx.run_until_parked();
        assert_eq!(
            viewport
                .find
                .borrow()
                .as_ref()
                .unwrap()
                .matches
                .count_label(),
            "1 of 3"
        );
        assert_eq!(viewport.scroll.offset(), previous);

        let painted_match = || {
            let find = viewport.find.borrow();
            let index = find
                .as_ref()
                .unwrap()
                .matches
                .active
                .as_ref()
                .unwrap()
                .start;
            let painted = viewport.painted.borrow();
            let painted = painted.as_ref().unwrap();
            assert!(painted.text.is_char_boundary(index));
            assert!(painted.text[index..].starts_with("é🙂"));
            painted.layout.position_for_index(index).unwrap().y - painted.viewport.top()
        };
        let row = painted_match();
        let unwrapped_extent = viewport.scroll.max_offset().y;
        let old_horizontal = viewport.horizontal.offset();
        let wrap = cx.debug_bounds("document-wrap").unwrap().center();
        cx.simulate_click(wrap, Modifiers::none());
        cx.run_until_parked();
        assert!(viewport.wrapped.get());
        assert!(viewport.scroll.max_offset().y > unwrapped_extent);
        assert_eq!(viewport.horizontal.offset(), old_horizontal);
        assert!((painted_match() - row).abs() <= px(2.));

        view.update(cx, |fixture, cx| {
            fixture.width = px(320.);
            cx.notify();
        });
        cx.run_until_parked();
        assert!((painted_match() - row).abs() <= px(2.));
        let paused = viewport.scroll.offset();
        view.update(cx, |fixture, cx| {
            fixture.text.push_str("\nnew partial é🙂");
            cx.notify();
        });
        cx.run_until_parked();
        assert_eq!(viewport.scroll.offset(), paused);
        assert!((painted_match() - row).abs() <= px(2.));
        cx.update(|window, cx| viewport.open_find(window, cx));

        current.set(2);
        let wrap = cx.debug_bounds("document-wrap").unwrap().center();
        cx.simulate_click(wrap, Modifiers::none());
        assert!(
            viewport.wrapped.get(),
            "A retired frame cannot toggle wrapping"
        );
        cx.simulate_keystrokes("enter");
        assert_eq!(
            viewport
                .find
                .borrow()
                .as_ref()
                .unwrap()
                .matches
                .count_label(),
            "1 of 4"
        );
        view.update(cx, |fixture, cx| {
            fixture.shown = 2;
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, cx| viewport.open_find(window, cx));
        cx.simulate_keystrokes("escape");
        assert!(cx.debug_bounds("services-document-find").is_none());
        cx.update(|window, cx| assert!(viewport.focus(cx).is_focused(window)));

        let peer = DocumentViewport::default();
        current.set(3);
        view.update(cx, |fixture, cx| {
            fixture.viewport = peer.clone();
            fixture.shown = 3;
            cx.notify();
        });
        cx.run_until_parked();
        assert!(peer.find.borrow().is_none());
        assert!(!peer.wrapped.get());
        assert_eq!(peer.scroll.offset().y, px(0.));
    }
}
