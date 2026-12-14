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
