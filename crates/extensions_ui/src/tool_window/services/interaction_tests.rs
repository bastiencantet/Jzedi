use super::{
    Control, ServiceRole, ServiceRow, selected_service_menu_target, service_detail_focus_scope,
    service_detail_toolbar, service_menu_shortcut, service_toolbar_button, service_tree_navigation,
    service_tree_node_id, service_tree_rows,
};
use gpui::{
    Context, FocusHandle, KeyDownEvent, KeyUpEvent, Keystroke, Modifiers, MouseButton,
    ScrollHandle, TestAppContext, Window,
};
use std::cell::RefCell;
use std::rc::Rc;
use ui::prelude::*;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Input {
    Select(usize, Option<bool>),
    Menu(usize),
    Details(usize),
}

type RecordedInput = ((u64, u64), Input);

struct Fixture {
    frame: Option<(u64, u64)>,
    controls: Vec<Control>,
    allowed: bool,
    focus: FocusHandle,
    detail_scroll: ScrollHandle,
    inputs: Rc<RefCell<Vec<RecordedInput>>>,
}

impl Render for Fixture {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let frame = self.frame;
        let inputs = self.inputs.clone();
        let focus = service_detail_focus_scope((frame, 0), &self.focus, false, window, cx);
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .on_key_down(cx.listener(|this, event: &KeyDownEvent, window, _| {
                let Some(frame) = this.frame.filter(|_| this.focus.is_focused(window)) else {
                    return;
                };
                if service_menu_shortcut(&event.keystroke) {
                    if !event.is_held
                        && let Some((_, index)) = selected_service_menu_target(&this.controls)
                    {
                        this.inputs.borrow_mut().push((frame, Input::Menu(index)));
                    }
                } else if let Some((_, index, activate)) =
                    service_tree_navigation(&this.controls, event)
                {
                    this.inputs
                        .borrow_mut()
                        .push((frame, Input::Select(index, activate)));
                }
            }))
            .children(service_tree_rows(&self.controls).filter_map(|row| {
                let index = row.index?;
                Some(
                    v_flex()
                        .id(service_tree_node_id(frame, index))
                        .h(px(26.))
                        .debug_selector(|| format!("test-service-node-{index}"))
                        .child(Label::new(row.label.clone()))
                        .on_mouse_down(
                            MouseButton::Right,
                            cx.listener(move |this, _, _, _| {
                                if let Some(frame) = frame.filter(|id| this.frame == Some(*id)) {
                                    this.inputs.borrow_mut().push((frame, Input::Menu(index)));
                                }
                            }),
                        )
                        .on_click(cx.listener(move |this, _, _, _| {
                            if let Some(frame) = frame.filter(|id| this.frame == Some(*id)) {
                                this.inputs
                                    .borrow_mut()
                                    .push((frame, Input::Select(index, Some(false))));
                            }
                        })),
                )
            }))
            .child(v_flex().track_focus(&focus).child(service_detail_toolbar(
                &[Control::Button {
                    index: 20,
                    label: "Inspect".into(),
                    enabled: self.allowed,
                }],
                (frame, 0, 0),
                &self.detail_scroll,
                |_, focus, cx| {
                    let inputs = inputs.clone();
                    service_toolbar_button(
                        20,
                        "Inspect",
                        self.allowed && frame.is_some(),
                        None,
                        focus,
                        move |_, _, _| {
                            if let Some(frame) = frame {
                                inputs.borrow_mut().push((frame, Input::Details(20)));
                            }
                        },
                        cx,
                    )
                },
                window,
                cx,
            )))
    }
}

fn projection(selected: Option<usize>, swapped: bool) -> Vec<Control> {
    let (first, second) = if swapped {
        ((2, "Peer"), (1, "Primary"))
    } else {
        ((1, "Primary"), (2, "Peer"))
    };
    [
        (ServiceRole::Branch, first.0, 0, first.1),
        (ServiceRole::Item, 8, 1, "Same service"),
        (ServiceRole::Branch, second.0, 0, second.1),
        (ServiceRole::Item, 13, 1, "Same service"),
    ]
    .into_iter()
    .map(|(role, index, depth, label)| {
        let expanded = role == ServiceRole::Branch;
        Control::Service(ServiceRow {
            role,
            depth,
            selected: selected == Some(index),
            expanded,
            index: Some(index),
            label: label.to_owned(),
        })
    })
    .collect()
}

#[gpui::test]
fn services_namesake_rows_do_not_reuse_pointer_and_keyboard_input(cx: &mut TestAppContext) {
    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let inputs = Rc::new(RefCell::new(Vec::new()));
    let recorded = inputs.clone();
    let (view, cx) = cx.add_window_view(move |_, cx| Fixture {
        frame: Some((7, 1)),
        controls: projection(Some(8), false),
        allowed: true,
        focus: cx.focus_handle(),
        detail_scroll: ScrollHandle::new(),
        inputs: recorded,
    });
    let tree = view.read_with(cx, |view, _| view.focus.clone());
    cx.update(|window, cx| {
        window.activate_window();
        tree.focus(window, cx);
    });
    cx.run_until_parked();

    let namesake = cx.debug_bounds("test-service-node-8").unwrap().center();
    cx.simulate_mouse_down(namesake, MouseButton::Left, Modifiers::none());
    view.update(cx, |view, cx| {
        view.frame = Some((7, 2));
        view.controls = projection(Some(8), true);
        cx.notify();
    });
    cx.run_until_parked();
    cx.simulate_mouse_up(namesake, MouseButton::Left, Modifiers::none());
    assert!(inputs.borrow().is_empty());

    cx.simulate_event(KeyDownEvent {
        keystroke: Keystroke::parse("enter").unwrap(),
        is_held: true,
        prefer_character_input: false,
    });
    assert!(inputs.borrow().is_empty());
    cx.simulate_keystrokes("enter");
    cx.simulate_keystrokes("left");
    cx.simulate_keystrokes("shift-f10");
    let peer = cx.debug_bounds("test-service-node-8").unwrap().center();
    cx.simulate_mouse_down(peer, MouseButton::Right, Modifiers::none());
    cx.simulate_mouse_up(peer, MouseButton::Right, Modifiers::none());
    cx.simulate_click(peer, Modifiers::none());
    assert_eq!(
        inputs.take(),
        [
            ((7, 2), Input::Select(8, Some(true))),
            ((7, 2), Input::Select(2, Some(false))),
            ((7, 2), Input::Menu(8)),
            ((7, 2), Input::Menu(8)),
            ((7, 2), Input::Select(8, Some(false))),
        ]
    );

    cx.update(|window, cx| window.focus_next(cx));
    cx.run_until_parked();
    cx.update(|window, _| assert!(!tree.is_focused(window)));
    cx.simulate_event(KeyDownEvent {
        keystroke: Keystroke::parse("enter").unwrap(),
        is_held: false,
        prefer_character_input: false,
    });
    view.update(cx, |view, cx| {
        view.frame = Some((7, 3));
        view.controls = projection(None, true);
        view.allowed = false;
        cx.notify();
    });
    cx.run_until_parked();
    cx.simulate_event(KeyUpEvent {
        keystroke: Keystroke::parse("enter").unwrap(),
    });
    let denied = cx
        .debug_bounds("services-detail-action-20")
        .unwrap()
        .center();
    cx.simulate_click(denied, Modifiers::none());
    cx.simulate_keystrokes("shift-f10");
    cx.update(|window, _| assert!(tree.is_focused(window)));
    assert!(inputs.borrow().is_empty());

    view.update(cx, |view, cx| {
        view.frame = Some((8, 1));
        view.controls = projection(Some(8), false);
        view.allowed = true;
        cx.notify();
    });
    cx.run_until_parked();
    let available = cx
        .debug_bounds("services-detail-action-20")
        .unwrap()
        .center();
    cx.simulate_mouse_down(available, MouseButton::Left, Modifiers::none());
    view.update(cx, |view, cx| {
        view.frame = None;
        view.allowed = false;
        cx.notify();
    });
    cx.run_until_parked();
    view.update(cx, |view, cx| {
        view.frame = Some((9, 1));
        view.allowed = true;
        cx.notify();
    });
    cx.run_until_parked();
    cx.simulate_mouse_up(available, MouseButton::Left, Modifiers::none());
    assert!(inputs.borrow().is_empty());

    let available = cx
        .debug_bounds("services-detail-action-20")
        .unwrap()
        .center();
    cx.simulate_click(available, Modifiers::none());
    assert_eq!(inputs.take(), [((9, 1), Input::Details(20))]);
}

#[gpui::test]
fn services_document_end_is_explicit_and_scoped_to_the_painted_editor(cx: &mut TestAppContext) {
    use super::{service_document_navigation, service_editor_document};
    use crate::tool_window::RenderedWindowControl;
    use std::cell::Cell;

    type Scope = ((u64, u64), usize);

    struct Pane {
        id: usize,
        shown: Option<RenderedWindowControl>,
        current: Rc<Cell<Option<Scope>>>,
        focus: FocusHandle,
        scroll: ScrollHandle,
        text: String,
    }

    impl Pane {
        fn render(&self, cx: &App) -> impl IntoElement {
            v_flex()
                .flex_1()
                .min_w_0()
                .h(px(160.))
                .id(("document-viewport", self.id))
                .track_scroll(&self.scroll)
                .overflow_y_scroll()
                .children(self.shown.map(|owner| {
                    let current = self.current.clone();
                    service_document_navigation(
                        service_editor_document("same-title", &self.text, cx),
                        self.focus.clone(),
                        self.scroll.clone(),
                        None,
                        move |_| {
                            current
                                .get()
                                .is_some_and(|(frame, tab)| owner.accepts(Some(frame), tab))
                        },
                        cx,
                    )
                    .debug_selector(move || format!("test-document-{}", owner.frame.0))
                }))
        }
    }

    struct Fixture {
        primary: Pane,
        peer: Pane,
    }

    impl Render for Fixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            h_flex()
                .id("two-worktrees")
                .size_full()
                .child(self.primary.render(cx))
                .child(self.peer.render(cx))
        }
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let primary_scope = Rc::new(Cell::new(Some(((7, 1), 1))));
    let peer_scope = Rc::new(Cell::new(Some(((8, 1), 1))));
    let primary_scroll = ScrollHandle::new();
    let peer_scroll = ScrollHandle::new();
    let (view, cx) = cx.add_window_view(|_, cx| {
        let pane = |frame: (u64, u64), current, scroll| Pane {
            id: frame.0 as usize,
            shown: Some(RenderedWindowControl { frame, tab: 1 }),
            current,
            focus: cx.focus_handle().tab_index(0).tab_stop(true),
            scroll,
            text: "existing line
".repeat(36),
        };
        Fixture {
            primary: pane((7, 1), primary_scope.clone(), primary_scroll.clone()),
            peer: pane((8, 1), peer_scope.clone(), peer_scroll.clone()),
        }
    });
    let primary_focus = view.read_with(cx, |fixture, _| fixture.primary.focus.clone());
    cx.update(|window, cx| {
        window.activate_window();
        primary_focus.focus(window, cx);
    });
    cx.run_until_parked();
    cx.simulate_keystrokes("end");
    let old_end = -primary_scroll.max_offset().y;
    assert!(old_end < px(0.));
    assert_eq!(primary_scroll.offset().y, old_end);
    assert_eq!(peer_scroll.offset().y, px(0.));

    cx.simulate_keystrokes("home shift-end");
    assert_eq!(primary_scroll.offset().y, px(0.));
    view.update(cx, |fixture, cx| {
        for pane in [&mut fixture.primary, &mut fixture.peer] {
            pane.text.push_str("arrived later
");
            pane.text.push_str("unterminated final line");
        }
        cx.notify();
    });
    cx.run_until_parked();
    let new_end = -primary_scroll.max_offset().y;
    assert!(new_end < old_end);
    assert_eq!(primary_scroll.offset().y, px(0.));
    assert_eq!(peer_scroll.offset().y, px(0.));
    cx.simulate_keystrokes("end");
    assert_eq!(primary_scroll.offset().y, new_end);

    // Advance the live frame, tab, and worktree before replacing the painted handler.
    primary_scope.set(Some(((7, 2), 1)));
    cx.simulate_keystrokes("home");
    assert_eq!(primary_scroll.offset().y, new_end);
    primary_scope.set(Some(((7, 1), 2)));
    cx.simulate_keystrokes("home");
    assert_eq!(primary_scroll.offset().y, new_end);
    primary_scope.set(Some(((9, 1), 1)));
    cx.simulate_keystrokes("home");
    assert_eq!(primary_scroll.offset().y, new_end);

    let replacement_scroll = ScrollHandle::new();
    view.update(cx, |fixture, cx| {
        fixture.primary.shown = Some(RenderedWindowControl {
            frame: (9, 1),
            tab: 1,
        });
        fixture.primary.focus = cx.focus_handle().tab_index(0).tab_stop(true);
        fixture.primary.scroll = replacement_scroll.clone();
        cx.notify();
    });
    cx.run_until_parked();
    assert!(cx.debug_bounds("test-document-7").is_none());
    assert!(cx.debug_bounds("test-document-9").is_some());
    cx.simulate_keystrokes("end");
    assert_eq!(replacement_scroll.offset().y, px(0.));

    view.update(cx, |fixture, cx| {
        fixture.primary.shown = None;
        primary_scope.set(None);
        cx.notify();
    });
    cx.run_until_parked();
    assert!(cx.debug_bounds("test-document-9").is_none());
    assert!(cx.debug_bounds("test-document-8").is_some());
    assert_eq!(peer_scroll.offset().y, px(0.));
    let peer_focus = view.read_with(cx, |fixture, _| fixture.peer.focus.clone());
    cx.update(|window, cx| peer_focus.focus(window, cx));
    cx.run_until_parked();
    cx.simulate_keystrokes("end");
    assert!(peer_scroll.offset().y < px(0.));
    assert_eq!(peer_scroll.offset().y, -peer_scroll.max_offset().y);
}

#[gpui::test]
fn services_document_pin_follows_only_until_manual_scroll_or_retirement(cx: &mut TestAppContext) {
    use super::{
        DocumentViewport, service_document_navigation, service_document_pin, service_document_wrap,
    };
    use crate::tool_window::{RenderedWindowControl, ServicesDocumentScrolls};
    use std::{cell::Cell, num::NonZeroU64};

    type Scope = ((u64, u64), usize);
    struct Fixture {
        shown: Option<RenderedWindowControl>,
        current: Rc<Cell<Option<Scope>>>,
        editors: std::collections::BTreeMap<usize, NonZeroU64>,
        viewports: ServicesDocumentScrolls,
        texts: [String; 3],
    }

    impl Render for Fixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            v_flex()
                .id("pin-test")
                .size_full()
                .children(self.shown.map(|owner| {
                    let tab = owner.tab;
                    self.viewports
                        .prepare(owner.frame.0, tab, Some(tab), &self.editors);
                    let (_, viewport) = self.viewports.active(tab).unwrap();
                    let index = self.editors[&tab].get() as usize - 1;
                    viewport.show_document();
                    viewport.prepare_layout();
                    let current = self.current.clone();
                    let is_current = move |_: &gpui::App| {
                        current
                            .get()
                            .is_some_and(|(frame, tab)| owner.accepts(Some(frame), tab))
                    };
                    v_flex()
                        .child(
                            h_flex()
                                .child(div().debug_selector(|| "pin-toggle".into()).child(
                                    service_document_pin(
                                        "pin",
                                        viewport.clone(),
                                        true,
                                        is_current.clone(),
                                    ),
                                ))
                                .child(div().debug_selector(|| "pin-wrap".into()).child(
                                    service_document_wrap(
                                        "wrap",
                                        viewport.clone(),
                                        true,
                                        is_current.clone(),
                                    ),
                                )),
                        )
                        .child(
                            v_flex()
                                .id("pin-scroll")
                                .debug_selector(|| "pin-viewport".into())
                                .h(px(160.))
                                .track_scroll(&viewport.scroll)
                                .overflow_y_scroll()
                                .child(service_document_navigation(
                                    viewport.searchable_document(
                                        "same-title",
                                        &self.texts[index],
                                        is_current.clone(),
                                        cx,
                                    ),
                                    viewport.focus(cx),
                                    viewport.scroll.clone(),
                                    Some(viewport),
                                    is_current,
                                    cx,
                                )),
                        )
                }))
        }
    }

    fn move_to(fixture: &mut Fixture, frame: u64, tab: usize) {
        let owner = RenderedWindowControl {
            frame: (7, frame),
            tab,
        };
        fixture.shown = Some(owner);
        fixture.current.set(Some((owner.frame, tab)));
    }

    fn viewport(
        view: &gpui::Entity<Fixture>,
        cx: &mut gpui::VisualTestContext,
        tab: usize,
    ) -> DocumentViewport {
        view.read_with(cx, |fixture, _| fixture.viewports.active(tab).unwrap().1)
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let current = Rc::new(Cell::new(Some(((7, 1), 1))));
    let (view, cx) = cx.add_window_view(|_, _| Fixture {
        shown: Some(RenderedWindowControl {
            frame: (7, 1),
            tab: 1,
        }),
        current: current.clone(),
        editors: [
            (1, NonZeroU64::new(1).unwrap()),
            (2, NonZeroU64::new(2).unwrap()),
        ]
        .into(),
        viewports: ServicesDocumentScrolls::default(),
        texts: std::array::from_fn(|_| {
            format!(
                "https://fixture.invalid/{}\n{}",
                "x".repeat(1000),
                "existing line\n".repeat(36)
            )
        }),
    });
    let first = viewport(&view, cx, 1);
    let focus = cx.update(|window, cx| {
        let focus = first.focus(cx);
        window.activate_window();
        focus.focus(window, cx);
        focus
    });
    cx.run_until_parked();
    cx.simulate_keystrokes("end");
    let end = first.scroll.offset().y;
    assert!(end < px(0.));
    assert_eq!(first.pinned.get(), Some(false));

    view.update(cx, |fixture, cx| {
        fixture.texts[0].push_str("late line\nunterminated tail");
        fixture.texts[1].push_str("peer line\n");
        move_to(fixture, 2, 1);
        cx.notify();
    });
    cx.run_until_parked();
    assert_eq!(first.scroll.offset().y, end);
    assert!(first.scroll.offset().y > -first.scroll.max_offset().y);
    cx.update(|window, _| assert!(focus.is_focused(window)));

    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(true));
    assert_eq!(first.scroll.offset().y, -first.scroll.max_offset().y);
    let extent = first.scroll.max_offset().y;
    let wrap = cx.debug_bounds("pin-wrap").unwrap().center();
    cx.simulate_click(wrap, Modifiers::none());
    cx.run_until_parked();
    assert!(first.wrapped.get() && first.scroll.max_offset().y > extent);
    assert_eq!(first.pinned.get(), Some(true));
    assert_eq!(first.scroll.offset().y, -first.scroll.max_offset().y);
    view.update(cx, |fixture, cx| {
        move_to(fixture, 3, 2);
        cx.notify();
    });
    cx.run_until_parked();
    let peer = viewport(&view, cx, 2);
    assert_eq!(peer.scroll.offset().y, px(0.));
    assert_eq!(peer.pinned.get(), Some(false));
    assert!(!peer.wrapped.get());

    let old_extent = first.scroll.max_offset().y;
    view.update(cx, |fixture, cx| {
        fixture.editors = [
            (1, NonZeroU64::new(2).unwrap()),
            (2, NonZeroU64::new(1).unwrap()),
        ]
        .into();
        fixture.texts[0].push_str(&"\nmore lines\n".repeat(7));
        move_to(fixture, 4, 2);
        cx.notify();
    });
    cx.run_until_parked();
    assert!(first.scroll.max_offset().y > old_extent);
    assert_eq!(first.scroll.offset().y, -first.scroll.max_offset().y);
    assert_eq!(peer.scroll.offset().y, px(0.));

    let wheel = cx.debug_bounds("pin-viewport").unwrap().center();
    cx.simulate_event(gpui::ScrollWheelEvent {
        position: wheel,
        delta: gpui::ScrollDelta::Pixels(gpui::point(px(0.), px(65.))),
        modifiers: Modifiers::none(),
        touch_phase: gpui::TouchPhase::Moved,
    });
    cx.run_until_parked();
    let manual = first.scroll.offset().y;
    assert!(manual > -first.scroll.max_offset().y);
    assert_eq!(first.pinned.get(), Some(false));
    view.update(cx, |fixture, cx| {
        fixture.texts[0].push_str("\narrived while paused");
        move_to(fixture, 5, 2);
        cx.notify();
    });
    cx.run_until_parked();
    assert_eq!(first.scroll.offset().y, manual);

    let wrap = cx.debug_bounds("pin-wrap").unwrap().center();
    cx.simulate_click(wrap, Modifiers::none());
    cx.run_until_parked();
    assert!(!first.wrapped.get());
    assert_eq!(first.pinned.get(), Some(false));
    assert!(first.scroll.offset().y > -first.scroll.max_offset().y);
    let manual = first.scroll.offset().y;

    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    current.set(Some(((7, 6), 2)));
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(false), "A stale button cannot start following");
    view.update(cx, |fixture, cx| {
        move_to(fixture, 6, 2);
        fixture.texts[0] = "trimmed line\n".repeat(18);
        cx.notify();
    });
    cx.run_until_parked();
    assert_eq!(first.pinned.get(), Some(false));
    assert_eq!(first.scroll.offset().y, manual.max(-first.scroll.max_offset().y));

    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(true));
    view.update(cx, |fixture, cx| {
        fixture.shown = None;
        fixture.current.set(None);
        cx.notify();
    });
    cx.run_until_parked();
    assert!(cx.debug_bounds("pin-toggle").is_none());
    view.update(cx, |fixture, cx| {
        move_to(fixture, 7, 2);
        cx.notify();
    });
    cx.run_until_parked();
    assert_eq!(first.pinned.get(), Some(true), "Cancel returns to the same editor");
    cx.update(|window, cx| first.focus(cx).focus(window, cx));
    cx.run_until_parked();
    cx.simulate_keystrokes("home");
    assert_eq!(first.pinned.get(), Some(false));
    assert_eq!(first.scroll.offset().y, px(0.));
    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(true));
    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(false));
    let pin = cx.debug_bounds("pin-toggle").unwrap().center();
    cx.simulate_click(pin, Modifiers::none());
    assert_eq!(first.pinned.get(), Some(true));

    view.update(cx, |fixture, cx| {
        fixture.editors.insert(2, NonZeroU64::new(3).unwrap());
        move_to(fixture, 8, 2);
        cx.notify();
    });
    cx.run_until_parked();
    let replacement = viewport(&view, cx, 2);
    assert_eq!(replacement.pinned.get(), Some(false));
    assert_eq!(replacement.scroll.offset().y, px(0.));
    assert!(!replacement.wrapped.get());
    assert_eq!(peer.scroll.offset().y, px(0.));
}
#[gpui::test]
fn services_namesake_activation_does_not_cross_a_painted_frame(cx: &mut TestAppContext) {
    use super::{ServiceRowClick, rendered_tree_navigation, service_row_click};
    use gpui::{MouseDownEvent, MouseUpEvent, Pixels, Point};
    use std::cell::Cell;

    struct Surface {
        shown: (u64, u64),
        live: Rc<Cell<(u64, u64)>>,
        controls: Vec<Control>,
        armed: Option<ServiceRowClick>,
        focus: FocusHandle,
        inputs: Rc<RefCell<Vec<RecordedInput>>>,
    }

    impl Render for Surface {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let frame = self.shown;
            v_flex()
                .id("services-namesake-activation")
                .track_focus(&self.focus)
                .on_key_down(cx.listener(move |this, event, window, _| {
                    if this.focus.is_focused(window)
                        && let Some((_, index, activate)) = rendered_tree_navigation(
                            Some(frame),
                            Some(this.live.get()),
                            &this.controls,
                            event,
                        )
                    {
                        this.inputs
                            .borrow_mut()
                            .push((frame, Input::Select(index, activate)));
                    }
                }))
                .children(service_tree_rows(&self.controls).filter_map(|row| {
                    let index = row.index?;
                    let target = ServiceRowClick { frame, index };
                    let selected = row.selected;
                    Some(
                        div()
                            .id(service_tree_node_id(Some(frame), index))
                            .h(px(26.))
                            .debug_selector(|| format!("activation-row-{index}"))
                            .child(Label::new(row.label.clone()))
                            .on_click(cx.listener(move |this, event: &gpui::ClickEvent, _, _| {
                                if this.live.get() == frame
                                    && let Some(activate) = service_row_click(
                                        &mut this.armed,
                                        target,
                                        selected,
                                        event.click_count(),
                                    )
                                {
                                    this.inputs
                                        .borrow_mut()
                                        .push((frame, Input::Select(index, Some(activate))));
                                }
                            })),
                    )
                }))
        }
    }

    fn click(cx: &mut gpui::VisualTestContext, position: Point<Pixels>, count: usize) {
        cx.simulate_event(MouseDownEvent {
            button: MouseButton::Left,
            position,
            modifiers: Modifiers::none(),
            click_count: count,
            first_mouse: false,
        });
        cx.simulate_event(MouseUpEvent {
            button: MouseButton::Left,
            position,
            modifiers: Modifiers::none(),
            click_count: count,
        });
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let inputs = Rc::new(RefCell::new(Vec::new()));
    let live = Rc::new(Cell::new((7, 1)));
    let (view, cx) = cx.add_window_view(|_, cx| Surface {
        shown: live.get(),
        live: live.clone(),
        controls: projection(Some(8), false),
        armed: None,
        focus: cx.focus_handle(),
        inputs: inputs.clone(),
    });
    let focus = view.read_with(cx, |view, _| view.focus.clone());
    cx.update(|window, cx| {
        window.activate_window();
        focus.focus(window, cx);
    });
    cx.run_until_parked();
    let row = cx.debug_bounds("activation-row-8").unwrap().center();
    click(cx, row, 1);
    assert!(inputs.borrow().is_empty());

    live.set((7, 2));
    cx.simulate_keystrokes("enter");
    assert!(
        inputs.borrow().is_empty(),
        "A key routed from the old paint cannot activate the new frame"
    );
    view.update(cx, |view, cx| {
        view.shown = live.get();
        view.controls = projection(Some(8), true);
        cx.notify();
    });
    cx.run_until_parked();
    let replacement = cx.debug_bounds("activation-row-8").unwrap().center();
    click(cx, replacement, 2);
    assert!(
        inputs.borrow().is_empty(),
        "Two same-named occurrences cannot share a click sequence"
    );

    let peer = cx.debug_bounds("activation-row-13").unwrap().center();
    click(cx, peer, 1);
    assert_eq!(inputs.take(), [((7, 2), Input::Select(13, Some(false)))]);
    view.update(cx, |view, cx| {
        live.set((7, 3));
        view.shown = live.get();
        view.controls = projection(Some(13), true);
        cx.notify();
    });
    cx.run_until_parked();
    let peer = cx.debug_bounds("activation-row-13").unwrap().center();
    click(cx, peer, 1);
    click(cx, peer, 2);
    assert_eq!(inputs.take(), [((7, 3), Input::Select(13, Some(true)))]);
    cx.simulate_keystrokes("enter");
    assert_eq!(inputs.take(), [((7, 3), Input::Select(13, Some(true)))]);
}

#[gpui::test]
fn closing_the_selected_namesake_log_returns_focus_to_the_tree(cx: &mut TestAppContext) {
    use super::{rendered_tree_navigation, service_detail_button};
    use crate::tool_window::ServicesDocumentScrolls;
    use gpui::App;
    use std::{cell::Cell, num::NonZeroU64};

    struct Surface {
        frame: (u64, u64),
        tab: usize,
        controls: Vec<Control>,
        scrolls: ServicesDocumentScrolls,
        tree: FocusHandle,
        close: FocusHandle,
        navigation: Rc<Cell<Option<usize>>>,
    }

    impl Render for Surface {
        fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            let frame = self.frame;
            let focus =
                service_detail_focus_scope((Some(frame), self.tab), &self.tree, false, window, cx);
            v_flex()
                .id("services-namesake-close")
                .track_focus(&self.tree)
                .on_key_down(cx.listener(move |this, event, window, _| {
                    if this.tree.is_focused(window)
                        && let Some((_, index, _)) = rendered_tree_navigation(
                            Some(frame),
                            Some(this.frame),
                            &this.controls,
                            event,
                        )
                    {
                        this.navigation.set(Some(index));
                    }
                }))
                .child(v_flex().track_focus(&focus).when(self.tab != 0, |details| {
                    details.child(service_detail_button(
                        "close-namesake-log",
                        "Close Pod log",
                        true,
                        &self.close,
                        cx.listener(|this, _, _, cx| {
                            // The second editor survives and fills the closed editor's ordinal.
                            this.frame.1 += 1;
                            this.controls.drain(6..8);
                            let ids = [(6, NonZeroU64::new(2).unwrap())].into();
                            this.tab = this
                                .scrolls
                                .tab_after_refresh(this.tab, this.frame.0, &this.controls, &ids)
                                .expect("the painted editor had tab identity");
                            cx.notify();
                        }),
                    ))
                }))
        }
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let navigation = Rc::new(Cell::new(None));
    let (view, cx) = cx.add_window_view(|_, cx| {
        let mut controls = projection(Some(8), false);
        controls.extend([
            Control::Tab("Services".into()),
            Control::Service(ServiceRow {
                role: ServiceRole::Details,
                depth: 0,
                selected: false,
                expanded: false,
                index: None,
                label: String::new(),
            }),
            Control::Tab("Pod log".into()),
            Control::Label("First source".into()),
            Control::Tab("Pod log".into()),
            Control::Label("Peer source".into()),
        ]);
        let ids = [
            (6, NonZeroU64::new(1).unwrap()),
            (8, NonZeroU64::new(2).unwrap()),
        ]
        .into();
        let mut scrolls = ServicesDocumentScrolls::default();
        scrolls.prepare(7, 1, Some(6), &ids);
        Surface {
            frame: (7, 1),
            tab: 1,
            controls,
            scrolls,
            tree: cx.focus_handle(),
            close: cx.focus_handle().tab_index(0).tab_stop(true),
            navigation: navigation.clone(),
        }
    });
    let (tree, close) = view.read_with(cx, |view, _| (view.tree.clone(), view.close.clone()));
    cx.update(|window, cx: &mut App| {
        window.activate_window();
        close.focus(window, cx);
    });
    cx.run_until_parked();
    cx.simulate_keystrokes("enter");
    cx.simulate_event(KeyUpEvent {
        keystroke: Keystroke::parse("enter").unwrap(),
    });
    cx.run_until_parked();
    assert_eq!(view.read_with(cx, |view, _| view.tab), 0);
    cx.update(|window, _| assert!(tree.is_focused(window)));
    cx.simulate_keystrokes("down");
    assert_eq!(navigation.get(), Some(2));
}

#[gpui::test]
fn services_retry_keeps_refusal_through_refresh_in_a_narrow_pane(cx: &mut TestAppContext) {
    use super::{service_detail_button, service_failure_notice};
    use crate::tool_window::WindowInput;
    use gpui::App;

    struct RetryPane {
        error: Option<String>,
        retry_focus: FocusHandle,
        attempts: usize,
    }

    fn retry() -> WindowInput {
        WindowInput::Click {
            index: 20,
            activate: None,
        }
    }

    impl Render for RetryPane {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            v_flex()
                .size_full()
                .p_2()
                .children(self.error.as_ref().map(|message| {
                    service_failure_notice("fixture-service-error", message)
                        .debug_selector(|| "fixture-service-error".into())
                }))
                .child(service_detail_button(
                    "fixture-retry",
                    "Retry",
                    true,
                    &self.retry_focus,
                    cx.listener(|this, _, _, cx| {
                        retry().feedback(true).start(&mut this.error);
                        this.attempts += 1;
                        cx.notify();
                    }),
                ))
        }
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });
    let original = format!(
        "Service refused the request: {}
Provider diagnostic",
        "detail ".repeat(100)
    );
    let (view, cx) = cx.add_window_view(|_, cx| RetryPane {
        error: Some(original.clone()),
        retry_focus: cx.focus_handle().tab_index(0).tab_stop(true),
        attempts: 0,
    });
    let size = gpui::size(px(240.), px(170.));
    cx.simulate_resize(size);
    let focus = view.read_with(cx, |pane, _| pane.retry_focus.clone());
    cx.update(|window, cx: &mut App| {
        window.activate_window();
        focus.focus(window, cx);
    });

    for input in [
        WindowInput::Snapshot,
        WindowInput::RefreshChangedFiles,
        WindowInput::ServiceMenu(7),
        WindowInput::FinishServiceMenu {
            token: 11,
            command: None,
        },
    ] {
        view.update(cx, |pane, cx| {
            let feedback = input.feedback(true);
            feedback.start(&mut pane.error);
            assert_eq!(pane.error.as_deref(), Some(original.as_str()));
            feedback.complete(&mut pane.error, None);
            cx.notify();
        });
        cx.run_until_parked();
        let bounds = cx
            .debug_bounds("fixture-service-error")
            .expect("A passive refresh erased the refusal");
        assert!(bounds.left() >= px(0.) && bounds.right() <= size.width);
        assert!(bounds.size.height < px(60.));
        cx.update(|window, _| assert!(focus.is_focused(window)));
    }

    cx.simulate_keystrokes("enter");
    cx.simulate_event(KeyUpEvent {
        keystroke: Keystroke::parse("enter").unwrap(),
    });
    cx.run_until_parked();
    view.update(cx, |pane, cx| {
        assert_eq!(pane.attempts, 1);
        assert_eq!(pane.error.as_deref(), Some(original.as_str()));
        retry().feedback(true).complete(&mut pane.error, None);
        cx.notify();
    });
    cx.run_until_parked();
    assert!(cx.debug_bounds("fixture-service-error").is_none());
    cx.update(|window, _| assert!(focus.is_focused(window)));
}
