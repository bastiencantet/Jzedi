use super::*;
use std::{ops::Range, rc::Rc};

type DocumentScope = Rc<dyn Fn(&App) -> bool>;

struct DocumentDrag {
    token: Rc<()>,
    current: DocumentScope,
    queued: bool,
    _blur: Subscription,
}

#[derive(Default)]
pub(super) struct DocumentSelection {
    endpoints: Option<(usize, usize)>,
    drag: Option<DocumentDrag>,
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

    pub(in crate::tool_window) fn cancel_selection_drag(&self) {
        self.selection.borrow_mut().drag.take();
    }

    fn drag_index(&self, pointer: Point<Pixels>) -> Option<usize> {
        let bounds = self.scroll.bounds();
        if bounds.size.height <= px(1.) || !(bounds.left()..bounds.right()).contains(&pointer.x) {
            return None;
        }
        let y = pointer
            .y
            .clamp(bounds.top() + px(0.5), bounds.bottom() - px(0.5));
        self.byte_at(point(pointer.x, y))
    }

    fn drag_scroll_offset(&self, pointer: Point<Pixels>) -> Option<Point<Pixels>> {
        let bounds = self.scroll.bounds();
        if !(bounds.left()..bounds.right()).contains(&pointer.x) {
            return None;
        }
        // Keep the edge strips disjoint in a short pane. Beyond either strip,
        // cap the motion to one small step per platform frame.
        let margin = px(24.).min(bounds.size.height / 3.);
        let top = bounds.top() + margin;
        let bottom = bounds.bottom() - margin;
        let delta = if pointer.y < top {
            ((top - pointer.y) / 3.).min(px(16.))
        } else if pointer.y > bottom {
            ((bottom - pointer.y) / 3.).min(px(16.)) * -1.
        } else {
            return None;
        };
        let previous = self.scroll.offset();
        let y = (previous.y + delta).clamp(-self.scroll.max_offset().y, px(0.));
        (y != previous.y).then_some(point(previous.x, y))
    }

    fn extend_selection(&self, pointer: Point<Pixels>, window: &mut Window) {
        let mut selection = self.selection.borrow_mut();
        if selection.drag.is_none() {
            return;
        }
        let Some((anchor, head)) = selection.endpoints else {
            return;
        };
        if let Some(index) = self.drag_index(pointer)
            && index != head
        {
            selection.set(anchor, index);
            self.unpin();
            window.refresh();
        }
    }

    fn paint_drag(
        &self,
        current: DocumentScope,
        focus: FocusHandle,
        window: &mut Window,
        cx: &App,
    ) {
        let mut selection = self.selection.borrow_mut();
        if !window.is_window_active() || !focus.is_focused(window) {
            selection.drag = None;
            return;
        }
        let head = selection.endpoints.map(|(_, head)| head);
        let Some(drag) = selection.drag.as_mut() else {
            return;
        };
        if !current(cx) {
            return;
        }
        // An append can publish a fresh frame while the same editor is being
        // dragged. A queued step must use the most recently painted guard.
        drag.current = current;
        let pointer = window.mouse_position();
        if drag.queued
            || (self.drag_scroll_offset(pointer).is_none()
                && !self
                    .drag_index(pointer)
                    .is_some_and(|index| head != Some(index)))
        {
            return;
        }
        drag.queued = true;
        let token = drag.token.clone();
        let viewport = self.clone();
        window.on_next_frame(move |window, cx| {
            let current = {
                let mut selection = viewport.selection.borrow_mut();
                let Some(drag) = selection
                    .drag
                    .as_mut()
                    .filter(|drag| Rc::ptr_eq(&token, &drag.token))
                else {
                    return;
                };
                drag.queued = false;
                drag.current.clone()
            };
            if !window.is_window_active() || !focus.is_focused(window) {
                viewport.cancel_selection_drag();
                return;
            }
            if !current(cx) {
                return;
            }
            let pointer = window.mouse_position();
            // The off-screen extent becomes selectable only after it is
            // painted. Map the head using the latest glyphs before scrolling again.
            viewport.extend_selection(pointer, window);
            if let Some(offset) = viewport.drag_scroll_offset(pointer) {
                viewport.unpin();
                viewport.scroll.set_offset(offset);
                window.refresh();
            }
        });
    }

    fn drag_listener(&self, current: DocumentScope, focus: FocusHandle) -> impl IntoElement {
        let viewport = self.clone();
        canvas(
            |_, _, _| (),
            move |_, (), window, cx| {
                viewport.paint_drag(current.clone(), focus.clone(), window, cx);

                let (motion, motion_scope, motion_focus) =
                    (viewport.clone(), current.clone(), focus.clone());
                window.on_mouse_event(move |event: &MouseMoveEvent, phase, window, cx| {
                    if phase != DispatchPhase::Capture || !motion_scope(cx) {
                        return;
                    }
                    if !event.dragging()
                        || !window.is_window_active()
                        || !motion_focus.is_focused(window)
                    {
                        motion.cancel_selection_drag();
                    } else if motion.selection.borrow().drag.is_some() {
                        motion.extend_selection(event.position, window);
                        if motion.drag_scroll_offset(event.position).is_some() {
                            window.refresh();
                        }
                    }
                });

                let (release, release_scope) = (viewport.clone(), current.clone());
                window.on_mouse_event(move |event: &MouseUpEvent, phase, window, cx| {
                    if phase == DispatchPhase::Capture && event.button == MouseButton::Left {
                        if release_scope(cx)
                            && window.is_window_active()
                            && focus.is_focused(window)
                        {
                            release.extend_selection(event.position, window);
                        }
                        release.cancel_selection_drag();
                    }
                });

                window.on_mouse_event(move |_: &MouseExitEvent, phase, _, _| {
                    if phase == DispatchPhase::Capture {
                        viewport.cancel_selection_drag();
                    }
                });
            },
        )
        .absolute()
        .size(px(0.))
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
            .tab_index(0isize)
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
        let scope: DocumentScope = Rc::new(is_current.clone());
        let drag_scope = scope.clone();
        let keys = self.clone();
        let (action, action_current, action_focus) =
            (self.clone(), is_current.clone(), focus.clone());
        document
            .child(self.drag_listener(scope, focus.clone()))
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
                let weak = Rc::downgrade(&down.selection);
                let token = Rc::new(());
                let blur_token = token.clone();
                let blur = window.on_focus_out(&click_focus, cx, move |_, _, _| {
                    if let Some(selection) = weak.upgrade() {
                        let mut selection = selection.borrow_mut();
                        if selection
                            .drag
                            .as_ref()
                            .is_some_and(|drag| Rc::ptr_eq(&blur_token, &drag.token))
                        {
                            selection.drag = None;
                        }
                    }
                });
                selection.drag = Some(DocumentDrag {
                    token,
                    current: drag_scope.clone(),
                    queued: false,
                    _blur: blur,
                });
                window.refresh();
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
                            selection.drag = None;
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
    use core::prelude::v1::test;
    use super::*;
    use crate::tool_window::ServicesDocumentScrolls;
    use std::{cell::Cell, num::NonZeroU64, rc::Rc};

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
                        .child(viewport.copy_selection_button("copy", true, is_current.clone())),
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

    #[gpui::test]
    fn services_document_copies_painted_source_selection_only_on_explicit_input(
        cx: &mut TestAppContext,
    ) {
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

    #[gpui::test]
    fn services_document_edge_drag_reverses_and_cancels_on_retirement(cx: &mut TestAppContext) {
        fn advance(cx: &mut VisualTestContext, frames: usize) {
            for _ in 0..frames {
                cx.update(|window, cx| {
                    window.simulate_next_frame(cx);
                    window.draw(cx).clear(cx);
                });
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let source = (0..110)
            .map(|row| {
                format!(
                    "{row:03} été 🚀 https://fixture.invalid/{}\n",
                    "x".repeat(75)
                )
            })
            .collect::<String>();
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
        advance(cx, 1);

        let bounds = viewport.scroll.bounds();
        let x = bounds.left() + px(12.);
        let first = point(x, bounds.top() + px(38.));
        let below = point(x, bounds.bottom() + px(28.));
        let above = point(x, bounds.top() - px(18.));
        let clipboard =
            |cx: &VisualTestContext| cx.read_from_clipboard().and_then(|item| item.text());
        let copy = if cfg!(target_os = "macos") {
            "cmd-c"
        } else {
            "ctrl-c"
        };
        cx.write_to_clipboard(ClipboardItem::new_string("sentinel".into()));
        cx.simulate_mouse_down(first, MouseButton::Left, Modifiers::none());
        let anchor = viewport.selection.borrow().endpoints.unwrap().0;
        cx.simulate_mouse_move(below, MouseButton::Left, Modifiers::none());
        advance(cx, 20);
        let down = viewport.scroll.offset().y;
        assert!(
            down < -bounds.size.height,
            "the selection can extend past one screen"
        );
        let before_append = viewport.selection.borrow().range().unwrap();
        assert_eq!(before_append.start, anchor);

        current.set(2);
        view.update(cx, |fixture, cx| {
            fixture.shown = 2;
            fixture.text.push_str("évent tardif 🚀\n");
            cx.notify();
        });
        advance(cx, 5);
        let appended = viewport.selection.borrow().range().unwrap();
        assert_eq!(appended.start, anchor);
        assert!(appended.end > before_append.end);

        let down = viewport.scroll.offset().y;
        cx.simulate_mouse_move(above, MouseButton::Left, Modifiers::none());
        advance(cx, 1);
        let step = viewport.scroll.offset().y - down;
        assert!(step > px(0.) && step <= px(16.));
        advance(cx, 4);
        assert!(viewport.scroll.offset().y > down);
        let reversed = viewport.selection.borrow().range().unwrap();
        assert_eq!(reversed.start, anchor);
        assert!(reversed.end < appended.end);
        cx.simulate_mouse_up(above, MouseButton::Left, Modifiers::none());
        let stopped = viewport.scroll.offset();
        let selected = viewport.selection.borrow().range().unwrap();
        advance(cx, 3);
        assert!(viewport.selection.borrow().drag.is_none());
        assert_eq!(viewport.scroll.offset(), stopped);
        assert_eq!(clipboard(cx).as_deref(), Some("sentinel"));
        cx.simulate_keystrokes(copy);
        assert_eq!(clipboard(cx).as_deref(), source.get(selected));

        cx.simulate_mouse_down(first, MouseButton::Left, Modifiers::none());
        cx.simulate_mouse_move(below, MouseButton::Left, Modifiers::none());
        cx.update(|window, cx| window.blur(cx));
        advance(cx, 2);
        assert!(viewport.selection.borrow().drag.is_none());
        let stopped = viewport.scroll.offset();
        cx.update(|window, cx| viewport.focus(cx).focus(window, cx));
        advance(cx, 3);
        assert_eq!(viewport.scroll.offset(), stopped);

        cx.simulate_mouse_down(first, MouseButton::Left, Modifiers::none());
        cx.simulate_mouse_move(below, MouseButton::Left, Modifiers::none());
        current.set(3);
        view.update(cx, |fixture, cx| {
            fixture.shown = 3;
            fixture.text.replace_range(..3, "new");
            cx.notify();
        });
        let stopped = viewport.scroll.offset();
        advance(cx, 3);
        assert!(viewport.selection.borrow().range().is_none());
        assert!(viewport.selection.borrow().drag.is_none());
        assert_eq!(viewport.scroll.offset(), stopped);

        cx.simulate_mouse_down(first, MouseButton::Left, Modifiers::none());
        cx.simulate_mouse_move(below, MouseButton::Left, Modifiers::none());
        assert!(viewport.selection.borrow().drag.is_some());
        current.set(4);
        view.update(cx, |fixture, cx| {
            fixture.shown = 4;
            fixture.editor = NonZeroU64::new(2).unwrap();
            cx.notify();
        });
        advance(cx, 3);
        let peer = view.read_with(cx, |fixture, _| fixture.viewports.active(1).unwrap().1);
        assert!(viewport.selection.borrow().drag.is_none());
        assert!(peer.selection.borrow().range().is_none());
        assert_eq!(peer.scroll.offset().y, px(0.));
    }
}
