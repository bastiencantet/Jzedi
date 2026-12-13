use super::{ServiceMenuEntry, ServiceMenuIcon, append_menu_entries};
use gpui::{App, Context, Entity, Modifiers, TestAppContext, Window};
use std::{cell::RefCell, rc::Rc};
use ui::{ContextMenu, prelude::*};

#[gpui::test]
fn rendered_services_menu_pointer_only_dispatches_the_enabled_copy_command(
    cx: &mut TestAppContext,
) {
    struct Fixture(Entity<ContextMenu>);

    impl Render for Fixture {
        fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
            v_flex().size_full().child(self.0.clone())
        }
    }

    cx.update(|cx| {
        settings::init(cx);
        theme_settings::init(theme::LoadThemes::JustBase, cx);
    });

    let commands = Rc::new(RefCell::new(Vec::new()));
    let recorded = commands.clone();
    let (_, cx) = cx.add_window_view(move |window, cx| {
        let invoke: Rc<dyn Fn(u32, &mut Window, &mut App)> =
            Rc::new(move |command, _, _| recorded.borrow_mut().push(command));
        Fixture(ContextMenu::build(window, cx, move |menu, _, _| {
            append_menu_entries(
                menu,
                &[
                    ServiceMenuEntry::Group {
                        label: "Unavailable group".into(),
                        enabled: false,
                        entries: vec![ServiceMenuEntry::Action {
                            id: 8,
                            label: "Hidden child".into(),
                            enabled: true,
                            checked: None,
                        }],
                    },
                    ServiceMenuEntry::Action {
                        id: 12,
                        label: "Unavailable copy".into(),
                        enabled: false,
                        checked: None,
                    },
                    ServiceMenuEntry::Separator,
                    ServiceMenuEntry::Action {
                        id: 37,
                        label: "Fixture copy".into(),
                        enabled: true,
                        checked: None,
                    },
                ],
                &Rc::new([(12, ServiceMenuIcon::Copy), (37, ServiceMenuIcon::Copy)].into()),
                &invoke,
            )
        }))
    });

    cx.run_until_parked();
    for selector in ["MENU_ITEM-Unavailable group", "MENU_ITEM-Unavailable copy"] {
        let bounds = cx
            .debug_bounds(selector)
            .expect("disabled entry is rendered");
        cx.simulate_click(bounds.center(), Modifiers::none());
        assert!(commands.borrow().is_empty());
        assert!(cx.debug_bounds("MENU_ITEM-Hidden child").is_none());
    }
    let copy = cx
        .debug_bounds("MENU_ITEM-Fixture copy")
        .expect("enabled entry is rendered");
    cx.simulate_click(copy.center(), Modifiers::none());
    assert_eq!(commands.borrow().as_slice(), &[37]);
}
