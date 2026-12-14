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
