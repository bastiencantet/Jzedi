use super::*;
use std::ops::Range;

#[derive(Default)]
pub(super) struct DocumentSelection {
    endpoints: Option<(usize, usize)>,
    dragging: bool,
    copied: bool,
}

impl DocumentSelection {
    pub(super) fn clear(&mut self) {
        *self = Self::default();
    }

    fn set(&mut self, anchor: usize, head: usize) {
        if self.endpoints != Some((anchor, head)) {
            self.endpoints = Some((anchor, head));
            self.copied = false;
        }
    }

    fn range(&self) -> Option<Range<usize>> {
        let (anchor, head) = self.endpoints?;
        (anchor != head).then(|| anchor.min(head)..anchor.max(head))
    }
}

impl DocumentViewport {
    pub(super) fn update_text_selection(&self, source: &str) {
        let mut selection = self.selection.borrow_mut();
        if selection.endpoints.is_some()
            && !self
                .painted
                .borrow()
                .as_ref()
                .is_some_and(|painted| source.starts_with(painted.text.as_ref()))
        {
            // Eviction or replacement changes the meaning of byte offsets.
            selection.clear();
        }
    }

    pub(super) fn document_highlights(
        &self,
        found: Option<Range<usize>>,
        cx: &App,
    ) -> impl Iterator<Item = (Range<usize>, HighlightStyle)> + use<> {
        let selected = self.selection.borrow().range();
        let colors = cx.theme().colors();
        let search = found.map(|range| {
            let overlaps = selected.as_ref().is_some_and(|selection| {
                range.start < selection.end && selection.start < range.end
            });
            let style = if overlaps {
                HighlightStyle {
                    underline: Some(UnderlineStyle {
                        thickness: px(1.),
                        color: Some(colors.text_accent),
                        ..Default::default()
                    }),
                    ..Default::default()
                }
            } else {
                HighlightStyle {
                    background_color: Some(colors.search_match_background),
                    ..Default::default()
                }
            };
            (range, style)
        });
        gpui::combine_highlights(
            selected.map(|range| {
                (
                    range,
                    HighlightStyle {
                        background_color: Some(colors.element_selection_background),
                        ..Default::default()
                    },
                )
            }),
            search,
        )
    }

    fn byte_at(&self, point: Point<Pixels>) -> Option<usize> {
        let painted = self.painted.borrow();
        let painted = painted.as_ref()?;
        let index = match painted.layout.index_for_position(point) {
            Ok(index) | Err(index) => index,
        };
        // Hit testing uses the shaped source, never the displayed soft breaks.
        painted.text.is_char_boundary(index).then_some(index)
    }

    fn extend_selection(&self, point: Point<Pixels>, window: &mut Window) {
        let mut selection = self.selection.borrow_mut();
        if !selection.dragging {
            return;
        }
        let Some((anchor, head)) = selection.endpoints else {
            return;
        };
        if let Some(index) = self.byte_at(point)
            && index != head
        {
            selection.set(anchor, index);
            self.unpin();
            window.refresh();
        }
    }

    fn copy_selection(&self, window: &mut Window, cx: &App) {
        let mut selection = self.selection.borrow_mut();
        let Some(range) = selection.range() else {
            return;
        };
        let painted = self.painted.borrow();
        let Some(text) = painted.as_ref().and_then(|painted| painted.text.get(range)) else {
            return;
        };
        cx.write_to_clipboard(ClipboardItem::new_string(text.to_owned()));
        selection.copied = true;
        window.refresh();
    }

    pub(super) fn copy_selection_button(
        &self,
        id: impl Into<ElementId>,
        enabled: bool,
        is_current: impl Fn(&App) -> bool + 'static,
    ) -> IconButton {
        let viewport = self.clone();
        let selection = self.selection.borrow();
        let (icon, label) = if selection.copied {
            (IconName::Check, "Copied selection")
        } else {
            (IconName::Copy, "Copy selection")
        };
        toolbar::panel_button(id, icon)
            .aria_label(label)
            .tooltip(move |_, cx| Tooltip::simple(label, cx))
            .tab_index(0)
            .disabled(!enabled || selection.range().is_none())
            .on_click(move |_, window, cx| {
                if is_current(cx) {
                    viewport.copy_selection(window, cx);
                }
            })
    }

    pub(super) fn selectable_document(
        &self,
        document: Stateful<Div>,
        is_current: impl Fn(&App) -> bool + Clone + 'static,
        cx: &App,
    ) -> Stateful<Div> {
        let focus = self.focus(cx);
        let (down, down_current, click_focus) = (self.clone(), is_current.clone(), focus.clone());
        let (drag, drag_current) = (self.clone(), is_current.clone());
        let (up, up_current) = (self.clone(), is_current.clone());
        let (outside, outside_current) = (self.clone(), is_current.clone());
        let keys = self.clone();
        let (action, action_current, action_focus) =
            (self.clone(), is_current.clone(), focus.clone());
        document
            .cursor(CursorStyle::IBeam)
            .aria_description(if cfg!(target_os = "macos") {
                "Drag to select. Command+A selects all and Command+C copies the selection."
            } else {
                "Drag to select. Control+A selects all and Control+C copies the selection."
            })
            .on_mouse_down(MouseButton::Left, move |event, window, cx| {
                if !down_current(cx) {
                    return;
                }
                click_focus.focus(window, cx);
                let Some(index) = down.byte_at(event.position) else {
                    return;
                };
                let mut selection = down.selection.borrow_mut();
                let anchor = if event.modifiers.shift {
                    selection.endpoints.map_or(index, |(anchor, _)| anchor)
                } else {
                    index
                };
                selection.set(anchor, index);
                selection.dragging = true;
                window.refresh();
            })
            .on_mouse_move(move |event, window, cx| {
                if drag_current(cx) {
                    if event.dragging() {
                        drag.extend_selection(event.position, window);
                    } else {
                        drag.selection.borrow_mut().dragging = false;
                    }
                }
            })
            .on_mouse_up(MouseButton::Left, move |event, window, cx| {
                if up_current(cx) {
                    up.extend_selection(event.position, window);
                    up.selection.borrow_mut().dragging = false;
                }
            })
            .on_mouse_up_out(MouseButton::Left, move |_, _, cx| {
                if outside_current(cx) {
                    outside.selection.borrow_mut().dragging = false;
                }
            })
            .on_action(move |_: &editor::actions::Copy, window, cx| {
                if action_focus.is_focused(window) && action_current(cx) {
                    action.copy_selection(window, cx);
                } else {
                    cx.propagate();
                }
            })
            .on_key_down(move |event, window, cx| {
                if !focus.is_focused(window) || !is_current(cx) {
                    return;
                }
                let secondary = event.keystroke.modifiers == Modifiers::secondary_key();
                match event.keystroke.key.as_str() {
                    "c" if secondary => keys.copy_selection(window, cx),
                    "a" if secondary => {
                        if let Some(painted) = keys.painted.borrow().as_ref() {
                            let mut selection = keys.selection.borrow_mut();
                            selection.set(0, painted.text.len());
                            selection.dragging = false;
                            window.refresh();
                        }
                    }
                    "escape"
                        if !event.keystroke.modifiers.modified()
                            && keys.selection.borrow().endpoints.is_some() =>
                    {
                        keys.selection.borrow_mut().clear();
                        window.refresh();
                    }
                    _ => return,
                }
                cx.stop_propagation();
            })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tool_window::ServicesDocumentScrolls;
    use std::{cell::Cell, num::NonZeroU64, rc::Rc};

    #[gpui::test]
    fn services_document_copies_painted_source_selection_only_on_explicit_input(
        cx: &mut TestAppContext,
    ) {
        struct Fixture {
            text: String,
            viewports: ServicesDocumentScrolls,
            editor: NonZeroU64,
            shown: u64,
            current: Rc<Cell<u64>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                self.viewports
                    .prepare(1, 1, Some(0), &[(0, self.editor)].into());
                let (_, viewport) = self.viewports.active(1).unwrap();
                viewport.show_document();
                viewport.prepare_layout();
                let (shown, current) = (self.shown, self.current.clone());
                let is_current = move |_: &App| current.get() == shown;
                v_flex()
                    .w(px(260.))
                    .child(
                        div()
                            .debug_selector(|| "services-document-copy".into())
                            .child(viewport.copy_selection_button(
                                "copy",
                                true,
                                is_current.clone(),
                            )),
                    )
                    .child(
                        v_flex()
                            .id("selection-scroll")
                            .h(px(230.))
                            .track_scroll(&viewport.scroll)
                            .overflow_y_scroll()
                            .child(
                                viewport
                                    .searchable_document("same-title", &self.text, is_current, cx)
                                    .track_focus(&viewport.focus(cx)),
                            ),
                    )
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let source = format!(
            "head ét🚀 tail\nhttps://fixture.invalid/{}zz end\nfin",
            "a".repeat(75)
        );
        let start = source.find("ét🚀").unwrap();
        let end = source.find("zz end").unwrap();
        let expected = &source[start..end];
        let current = Rc::new(Cell::new(1));
        let (view, cx) = cx.add_window_view(|_, _| Fixture {
            text: source.clone(),
            viewports: ServicesDocumentScrolls::default(),
            editor: NonZeroU64::MIN,
            shown: 1,
            current: current.clone(),
        });
        let viewport = view.read_with(cx, |fixture, _| fixture.viewports.active(1).unwrap().1);
        viewport.wrapped.set(true);
        cx.update(|window, _| {
            window.activate_window();
            window.refresh();
        });
        cx.run_until_parked();
        let at = |index| {
            let paint = viewport.painted.borrow();
            let layout = &paint.as_ref().unwrap().layout;
            layout.position_for_index(index).unwrap() + point(px(0.25), layout.line_height() / 2.)
        };
        let (from, to) = (at(start), at(end));
        assert!(to.y > from.y + px(25.), "the URL must span visual lines");
        let copy = if cfg!(target_os = "macos") {
            "cmd-c"
        } else {
            "ctrl-c"
        };
        let select_all = if cfg!(target_os = "macos") {
            "cmd-a"
        } else {
            "ctrl-a"
        };

        cx.write_to_clipboard(ClipboardItem::new_string("sentinel".into()));
        cx.simulate_mouse_down(to, MouseButton::Left, Modifiers::none());
        cx.simulate_mouse_move(from, MouseButton::Left, Modifiers::none());
        cx.simulate_mouse_up(from, MouseButton::Left, Modifiers::none());
        assert_eq!(viewport.selection.borrow().range(), Some(start..end));
        cx.update(|_, cx| {
            let match_end = start + "ét🚀".len();
            let highlights: Vec<_> = viewport
                .document_highlights(Some(start..match_end), cx)
                .collect();
            assert_eq!(highlights[0].0, start..match_end);
            assert!(
                highlights[0].1.underline.is_some() && highlights[0].1.background_color.is_some()
            );
            assert_eq!(highlights[1].0, match_end..end);
        });
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some("sentinel")
        );
        cx.simulate_keystrokes(copy);
        assert!(viewport.selection.borrow().copied);
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some(expected)
        );

        view.update(cx, |fixture, cx| {
            fixture.text.push_str("\nlate 🙂");
            cx.notify();
        });
        cx.run_until_parked();
        let button = cx.debug_bounds("services-document-copy").unwrap().center();
        cx.write_to_clipboard(ClipboardItem::new_string("sentinel".into()));
        cx.simulate_click(button, Modifiers::none());
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some(expected)
        );

        cx.update(|window, cx| viewport.focus(cx).focus(window, cx));
        cx.run_until_parked();
        cx.write_to_clipboard(ClipboardItem::new_string("sentinel".into()));
        current.set(2);
        cx.simulate_keystrokes(copy);
        cx.simulate_click(button, Modifiers::none());
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some("sentinel")
        );

        view.update(cx, |fixture, cx| {
            fixture.shown = 2;
            fixture.text.replace_range(..4, "peer");
            cx.notify();
        });
        cx.run_until_parked();
        assert!(viewport.selection.borrow().range().is_none());
        cx.update(|window, cx| viewport.focus(cx).focus(window, cx));
        cx.run_until_parked();
        cx.simulate_keystrokes(select_all);
        assert_eq!(
            viewport.selection.borrow().range(),
            Some(0..source.len() + "\nlate 🙂".len())
        );

        cx.simulate_keystrokes(copy);
        let all = view.read_with(cx, |fixture, _| fixture.text.clone());
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some(all.as_str()),
        );

        cx.write_to_clipboard(ClipboardItem::new_string("sentinel".into()));
        current.set(3);
        view.update(cx, |fixture, cx| {
            fixture.shown = 3;
            fixture.editor = NonZeroU64::new(2).unwrap();
            cx.notify();
        });
        cx.run_until_parked();
        let peer = view.read_with(cx, |fixture, _| fixture.viewports.active(1).unwrap().1);
        assert!(!peer.wrapped.get());
        assert!(peer.selection.borrow().range().is_none());
        cx.update(|window, cx| peer.focus(cx).focus(window, cx));
        cx.run_until_parked();
        cx.simulate_keystrokes(copy);
        assert_eq!(
            cx.read_from_clipboard()
                .and_then(|item| item.text())
                .as_deref(),
            Some("sentinel")
        );
    }
}
