//! Visual-only Services data for the opted-in desktop QA capture.
use super::*;
use anyhow::Context as _;

pub struct ServicesCapture {
    panel: Entity<PluginPanel>,
}

impl ServicesCapture {
    pub fn mount(
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Workspace>,
    ) -> Self {
        let panel = super::super::services_panel(workspace, window, cx);
        workspace.open_panel::<PluginPanel>(window, cx);
        workspace.set_panel_size_state::<PluginPanel>(
            workspace::dock::PanelSizeState {
                size: Some(px(420.)),
                flex: None,
            },
            window,
            cx,
        );
        panel.update(cx, |panel, cx| {
            panel.title = "Services · QA Inventory fixture".to_owned();
            panel.pending = fixture_controls();
            panel.closed = false;
            panel.shared = true;
            panel.focus.focus(window, cx);
            cx.notify();
        });
        Self { panel }
    }

    /// Wait for the selected row to have bounds before anchoring the native menu.
    pub fn ready(&self, submenu: bool, window: &mut Window, cx: &mut App) -> Result<bool> {
        self.panel.update(cx, |panel, cx| {
            if panel.closed || !window.is_window_active() {
                return Ok(false);
            }
            let (selected, _) = selected_service_menu_target(&panel.pending)
                .context("Services QA requires one selected row")?;
            let [Some(root), Some(group), Some(row)] =
                [0, 1, selected].map(|index| panel.tree_scroll.bounds_for_item(index))
            else {
                return Ok(false);
            };
            let viewport = panel.tree_scroll.bounds();
            let offset = panel.tree_scroll.offset();
            if viewport.size.width <= px(0.) || viewport.size.height <= px(0.) {
                return Ok(false);
            }
            anyhow::ensure!(
                service_tree_geometry_matches([root, group, row], viewport, offset, window.rem_size()),
                "Services QA tree geometry: root {root:?}, group {group:?}, selected {row:?}, viewport {viewport:?}, offset {offset:?}"
            );
            if let Some(menu) = panel.service_menu.as_ref() {
                return Ok(submenu
                    && menu.contains_focus(window, cx)
                    && !menu.focus_handle(cx).is_focused(window));
            }
            if !panel.focus.is_focused(window) {
                return Ok(false);
            }
            if !submenu {
                return Ok(true);
            }

            let position = scrolled_service_menu_position(viewport, row, offset);
            let invoke: std::rc::Rc<dyn Fn(u32, &mut Window, &mut App)> =
                std::rc::Rc::new(|_, _, _| {});
            let popup = ContextMenu::build(window, cx, |menu, window, cx| {
                cancel_service_popup_on_deactivation(window, cx);
                let icons = std::rc::Rc::new(fixture_menu_icons());
                append_menu_entries(menu, &fixture_menu(), &icons, &invoke)
            });
            panel.service_menu = Some(OpenServiceMenu {
                frame: (0, 0),
                token: 0,
                popup: popup.clone(),
                position: Some(position),
            });
            cx.notify();
            window.on_next_frame(move |window, cx| {
                popup.update(cx, |menu, cx| {
                    menu.focus_handle(cx).focus(window, cx);
                    menu.select_first(&menu::SelectFirst, window, cx);
                    menu.select_submenu_child(&menu::SelectChild, window, cx);
                });
            });
            Ok(false)
        })
    }
}

fn service_tree_geometry_matches(
    rows: [Bounds<Pixels>; 3],
    viewport: Bounds<Pixels>,
    offset: Point<Pixels>,
    rem: Pixels,
) -> bool {
    let pitch = tree::row_height().to_pixels(rem);
    let tolerance = px(0.5);
    rows.iter().all(|row| {
        (row.size.height - pitch).abs() <= tolerance
            && row.size.width > px(0.)
            && row.left() + offset.x >= viewport.left() - tolerance
            && row.right() + offset.x <= viewport.right() + tolerance
            && row.top() + offset.y >= viewport.top() - tolerance
            && row.bottom() + offset.y <= viewport.bottom() + tolerance
    }) && rows.windows(2).all(|pair| {
        (pair[1].top() - pair[0].top() - pitch).abs() <= tolerance
            && (pair[1].left() - pair[0].left()).abs() <= tolerance
    })
}

fn fixture_controls() -> Vec<Control> {
    use ServiceRole::*;
    let row = |role, depth, selected, expanded, index, label: &str| {
        Control::Service(ServiceRow {
            role,
            depth,
            selected,
            expanded,
            index,
            label: label.to_owned(),
        })
    };
    vec![
        row(Refresh, 0, false, false, Some(0), "Refresh"),
        row(Add, 0, false, false, Some(1), "Add service"),
        row(Notice, 0, false, false, None, "Local QA data only"),
        row(Branch, 0, false, true, Some(2), "Local engine"),
        row(Branch, 1, false, true, Some(3), "Inventory"),
        row(Item, 2, true, false, Some(4), "local"),
        row(Item, 2, false, false, Some(5), "cache"),
        row(Branch, 1, false, false, Some(6), "Stopped services"),
        row(Details, 0, false, false, None, ""),
        Control::Label("Selected local · QA fixture data".into()),
        Control::Label("Status: Ready".into()),
        Control::Separator,
        Control::Button {
            index: 7,
            label: "Inspect inventory".into(),
            enabled: false,
        },
        Control::Tab("Logs".into()),
        Control::Label("Fixture log: local service ready".into()),
        Control::Tab("Metadata".into()),
        Control::Label("Source: local QA fixture".into()),
    ]
}

fn fixture_menu_icons() -> BTreeMap<u32, ServiceMenuIcon> {
    [(1, ServiceMenuIcon::Copy), (4, ServiceMenuIcon::Stop)].into()
}

fn fixture_menu() -> Vec<ServiceMenuEntry> {
    vec![
        ServiceMenuEntry::Group {
            label: "Inventory".into(),
            enabled: true,
            entries: vec![
                ServiceMenuEntry::Action {
                    id: 1,
                    label: "Copy fixture identity".into(),
                    enabled: true,
                    checked: None,
                },
                ServiceMenuEntry::Action {
                    id: 2,
                    label: "Show status".into(),
                    enabled: true,
                    checked: Some(true),
                },
                ServiceMenuEntry::Action {
                    id: 4,
                    label: "Stop fixture service".into(),
                    enabled: false,
                    checked: None,
                },
            ],
        },
        ServiceMenuEntry::Separator,
        ServiceMenuEntry::Action {
            id: 3,
            label: "Restart service".into(),
            enabled: false,
            checked: None,
        },
    ]
}

#[cfg(test)]
mod tests {
    use super::{
        Control, ServiceMenuEntry, ServiceMenuIcon, fixture_controls, fixture_menu,
        fixture_menu_icons, selected_service_menu_target,
        service_tree_geometry_matches,
    };
    use gpui::{Bounds, point, px, size};

    #[test]
    fn services_preview_geometry_requires_full_rows_and_exact_pitch() {
        let viewport = Bounds::new(point(px(0.), px(0.)), size(px(260.), px(170.)));
        for (rem, pitch) in [(13., 24.), (19.5, 36.)] {
            let at = |top| Bounds::new(point(px(4.), px(top)), size(px(252.), px(pitch)));
            let rows = [at(8.), at(8. + pitch), at(8. + 2. * pitch)];
            assert!(service_tree_geometry_matches(
                rows,
                viewport,
                point(px(0.), px(0.)),
                px(rem)
            ));
            assert!(!service_tree_geometry_matches(
                rows,
                viewport,
                point(px(0.), px(-10.)),
                px(rem)
            ));
            assert!(!service_tree_geometry_matches(
                [rows[0], rows[1], at(10. + 2. * pitch)],
                viewport,
                point(px(0.), px(0.)),
                px(rem)
            ));
        }
    }

    #[test]
    fn services_preview_has_one_selected_leaf_and_multiple_detail_tabs() {
        let controls = fixture_controls();
        assert_eq!(selected_service_menu_target(&controls), Some((2, 4)));
        assert_eq!(
            controls
                .iter()
                .filter(|control| matches!(control, Control::Tab(_)))
                .count(),
            2
        );
        assert!(
            !controls.iter().any(|control| matches!(
                control,
                Control::ExternalUrl(_) | Control::TextField { .. }
            ))
        );
        let menu = fixture_menu();
        assert!(matches!(
            menu.first(),
            Some(ServiceMenuEntry::Group { enabled: true, entries, .. })
                if matches!(entries.as_slice(), [
                    ServiceMenuEntry::Action { id: 1, enabled: true, .. },
                    ServiceMenuEntry::Action { id: 2, checked: Some(true), .. },
                    ServiceMenuEntry::Action { id: 4, enabled: false, .. },
                ])
        ));
        assert_eq!(fixture_menu_icons().get(&1), Some(&ServiceMenuIcon::Copy));
        assert_eq!(fixture_menu_icons().get(&4), Some(&ServiceMenuIcon::Stop));
    }
}
