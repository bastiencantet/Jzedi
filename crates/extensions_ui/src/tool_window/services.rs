//! Native tree and detail panes for the semantic Services protocol.
use super::*;
#[cfg(all(target_os = "macos", debug_assertions))]
pub(super) mod qa;
use potpourri::bridge::windows::{
    ServiceMenuEntry, ServiceMenuIcon, ServiceRole, ServiceRow, TableSort,
};
use std::collections::BTreeMap;
use ui::{
    ButtonLike, ContextMenu, ContextMenuEntry, IconPosition, Tooltip,
    islands::{
        tokens::{SPACING_MD, scaled},
        toolbar, tree,
    },
};

fn render_service_table(
    table: &ProjectedTable,
    interactive: bool,
    on_action: impl Fn(TableAction, &mut App) + Clone + 'static,
    observe_cell: impl Fn(AnyElement, usize, usize) -> AnyElement,
    window: &Window,
    cx: &App,
) -> AnyElement {
    let islands = matches!(cx.theme().name.as_ref(), "Islands Light" | "Islands Dark");
    // The table already insets these children by a quarter rem. The Swing
    // renderer uses an eight-point total inset for every heading.
    let heading_padding = scaled(SPACING_MD).to_pixels(window.rem_size())
        - gpui::rems(0.25).to_pixels(window.rem_size());
    let headers = table
        .columns
        .iter()
        .enumerate()
        .map(|(index, column)| {
            let arrow = match column.sort {
                TableSort::Unsorted => "",
                TableSort::Ascending => " ↑",
                TableSort::Descending => " ↓",
            };
            let title = format!("{}{}", column.label, arrow);
            let label = if islands {
                let label = div()
                    .debug_selector(move || format!("service-table-heading-label-{index}"))
                    .child(
                        Label::new(title.clone()).color(if column.sortable && !interactive {
                            Color::Disabled
                        } else {
                            Color::Default
                        }),
                    );
                if column.sortable {
                    let on_action = on_action.clone();
                    // ButtonSize::None contributes one point of internal padding.
                    div()
                        .pl(heading_padding - px(1.))
                        .child(
                            ButtonLike::new(("service-table-sort", index))
                                .debug_selector(move || {
                                    format!("service-table-sort-button-{index}")
                                })
                                .style(ButtonStyle::Subtle)
                                .size(ButtonSize::None)
                                .height(ButtonSize::Default.rems().into())
                                .disabled(!interactive)
                                .aria_label(title)
                                .on_click(move |_, _, cx| {
                                    on_action(TableAction::SortColumn(index), cx)
                                })
                                .child(label),
                        )
                        .into_any_element()
                } else {
                    div().pl(heading_padding).child(label).into_any_element()
                }
            } else if column.sortable {
                let on_action = on_action.clone();
                Button::new(("service-table-sort", index), title)
                    .debug_selector(move || format!("service-table-sort-button-{index}"))
                    .style(ButtonStyle::Subtle)
                    .disabled(!interactive)
                    .on_click(move |_, _, cx| on_action(TableAction::SortColumn(index), cx))
                    .into_any_element()
            } else {
                Label::new(title).into_any_element()
            };
            div()
                .id(("service-table-header", index))
                .role(Role::ColumnHeader)
                .debug_selector(move || format!("service-table-column-{index}"))
                .child(label)
        })
        .collect();
    let states = table
        .rows
        .iter()
        .map(|row| (row.selected, row.control.is_some()))
        .collect::<Vec<_>>();
    let selected_background = cx.theme().colors().element_selected;
    let mut native = ui::Table::new(table.columns.len())
        .hide_row_hover()
        .header(headers)
        .map_row(move |(index, row), _, _| {
            let (selected, selectable) = states[index];
            let on_action = on_action.clone();
            row.role(Role::Row)
                .aria_selected(selected)
                .debug_selector(move || format!("service-table-row-{index}"))
                .when(selected, |row| row.bg(selected_background))
                .when(interactive && selectable, |row| {
                    row.tab_index(0)
                        .cursor_pointer()
                        .on_click(move |_, _, cx| on_action(TableAction::SelectRow(index), cx))
                })
                .into_any_element()
        });
    for (row_index, row) in table.rows.iter().enumerate() {
        native = native.row(
            row.cells
                .iter()
                .enumerate()
                .map(|(column, value)| {
                    div()
                        .id(("service-table-cell", column))
                        .role(Role::Cell)
                        .debug_selector(move || format!("service-table-cell-{row_index}-{column}"))
                        .child(observe_cell(
                            Label::new(value.clone()).into_any_element(),
                            row_index,
                            column,
                        ))
                })
                .collect(),
        );
    }
    div()
        .id(("service-table", table.controls.start))
        .role(Role::Table)
        .debug_selector(|| "services-native-table".into())
        .child(native)
        .into_any_element()
}

pub(super) struct OpenServiceMenu {
    frame: (u64, u64),
    token: u64,
    popup: Entity<ContextMenu>,
    position: Option<Point<Pixels>>,
}

#[derive(Clone, Copy)]
pub(super) struct PointerMenuDismissal {
    frame: (u64, u64),
    token: u64,
    button: MouseButton,
}

impl PointerMenuDismissal {
    fn matches(self, frame: Option<(u64, u64)>, button: Option<MouseButton>) -> bool {
        frame == Some(self.frame) && button.is_none_or(|button| button == self.button)
    }
}

#[derive(Clone, Copy)]
pub(super) enum ServiceMenuAnchor {
    Pointer(Point<Pixels>),
    SelectedRow,
}

impl OpenServiceMenu {
    pub(super) fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.popup.focus_handle(cx)
    }

    pub(super) fn contains_focus(&self, window: &Window, cx: &App) -> bool {
        self.popup.read(cx).contains_focus(window, cx)
    }
}

fn cancel_service_popup_on_deactivation(window: &mut Window, cx: &Context<ContextMenu>) {
    cx.observe_window_activation(window, |menu, window, cx| {
        if !window.is_window_active() {
            menu.cancel(&menu::Cancel, window, cx);
        }
    })
    .detach();
}

fn native_service_menu_icon(
    icons: &BTreeMap<u32, ServiceMenuIcon>,
    command: u32,
    checked: Option<bool>,
) -> Option<IconName> {
    if checked.is_some() {
        return None;
    }
    match icons.get(&command)? {
        ServiceMenuIcon::Stop => Some(IconName::Stop),
        ServiceMenuIcon::Copy => Some(IconName::Copy),
    }
}

fn append_menu_entries(
    mut menu: ContextMenu,
    entries: &[ServiceMenuEntry],
    icons: &std::rc::Rc<BTreeMap<u32, ServiceMenuIcon>>,
    invoke: &std::rc::Rc<dyn Fn(u32, &mut Window, &mut App)>,
) -> ContextMenu {
    for entry in entries {
        menu = match entry {
            ServiceMenuEntry::Separator => menu.separator(),
            ServiceMenuEntry::Action {
                id,
                label,
                enabled,
                checked,
            } => {
                let id = *id;
                let invoke = invoke.clone();
                let mut item = ContextMenuEntry::new(label.clone())
                    .disabled(!enabled)
                    .handler(move |window, cx| invoke(id, window, cx));
                if let Some(icon) = native_service_menu_icon(icons, id, *checked) {
                    item = item.icon(icon);
                }
                if let Some(checked) = checked {
                    item = item.toggleable(IconPosition::Start, *checked);
                }
                menu.item(item)
            }
            ServiceMenuEntry::Group {
                label,
                enabled: true,
                entries,
            } => {
                let entries = entries.clone();
                let icons = icons.clone();
                let invoke = invoke.clone();
                menu.submenu(label.clone(), move |menu, _, _| {
                    append_menu_entries(menu, &entries, &icons, &invoke)
                })
            }
            ServiceMenuEntry::Group {
                label,
                enabled: false,
                ..
            } => menu.item(ContextMenuEntry::new(label.clone()).disabled(true)),
        };
    }
    menu
}

fn glyph(name: IconName, color: Color) -> Icon {
    Icon::new(name).size(IconSize::Medium).color(color)
}

fn service_strip(cx: &App) -> Div {
    h_flex()
        .h(scaled(34.))
        .flex_none()
        .border_b_1()
        .border_color(toolbar::style(cx).separator)
}

fn service_disclosure_slot() -> Div {
    div().w(ButtonSize::Default.rems()).flex_none()
}

fn service_selection(
    colors: &theme::ThemeColors,
    selected: bool,
    tree_focused: bool,
) -> Option<Hsla> {
    selected.then(|| tree::selection_background(colors, colors.panel_background, tree_focused))
}

pub(super) fn service_tree_rows(controls: &[Control]) -> impl Iterator<Item = &ServiceRow> {
    controls
        .iter()
        .filter_map(|control| match control {
            Control::Service(row) => Some(row),
            _ => None,
        })
        .take_while(|row| row.role != ServiceRole::Details)
        .filter(|row| match row.role {
            ServiceRole::Branch | ServiceRole::Item => row.index.is_some(),
            ServiceRole::Empty | ServiceRole::Error => true,
            _ => false,
        })
}

fn service_menu_shortcut(keystroke: &Keystroke) -> bool {
    match keystroke.key.as_str() {
        "menu" => !keystroke.modifiers.modified(),
        "f10" => {
            keystroke.modifiers
                == (Modifiers {
                    shift: true,
                    ..Modifiers::default()
                })
        }
        _ => false,
    }
}

fn selected_service_menu_target(controls: &[Control]) -> Option<(usize, usize)> {
    let mut selected = service_tree_rows(controls)
        .enumerate()
        .filter_map(|(position, row)| {
            if row.selected && matches!(row.role, ServiceRole::Branch | ServiceRole::Item) {
                row.index.map(|index| (position, index))
            } else {
                None
            }
        });
    let target = selected.next()?;
    selected.next().is_none().then_some(target)
}

fn scrolled_service_menu_position(
    tree: Bounds<Pixels>,
    row: Bounds<Pixels>,
    offset: Point<Pixels>,
) -> Point<Pixels> {
    point(
        (row.left() + offset.x).clamp(tree.left(), tree.right()),
        (row.bottom() + offset.y).clamp(tree.top(), tree.bottom()),
    )
}

impl PluginPanel {
    fn service_menu_position(&self, anchor: ServiceMenuAnchor) -> Option<Point<Pixels>> {
        match anchor {
            ServiceMenuAnchor::Pointer(position) => Some(position),
            ServiceMenuAnchor::SelectedRow => {
                let session = self.session.as_ref()?;
                let (position, _) = selected_service_menu_target(&session.controls)?;
                let row = self.tree_scroll.bounds_for_item(position)?;
                Some(scrolled_service_menu_position(
                    self.tree_scroll.bounds(),
                    row,
                    self.tree_scroll.offset(),
                ))
            }
        }
    }

    pub(super) fn prepare_service_menu(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(session) = self.session.as_ref() else {
            return;
        };
        let Some(anchor) = self.service_menu_anchor.take() else {
            return;
        };
        let Some(data) = session
            .service_menu_snapshot
            .as_ref()
            .filter(|menu| !menu.entries.is_empty())
        else {
            return;
        };
        let frame = session.control_frame();
        let token = data.token;
        let panel = cx.entity().downgrade();
        let invoke: std::rc::Rc<dyn Fn(u32, &mut Window, &mut App)> =
            std::rc::Rc::new(move |command, window, cx| {
                if let Some(panel) = panel.upgrade() {
                    panel.update(cx, |panel, cx| {
                        panel.finish_native_service_menu(frame, token, Some(command), window, cx);
                    });
                }
            });
        let popup = ContextMenu::build(window, cx, |menu, window, cx| {
            cancel_service_popup_on_deactivation(window, cx);
            let icons = std::rc::Rc::new(data.icons.clone());
            append_menu_entries(menu, &data.entries, &icons, &invoke)
        });
        let panel = cx.entity().downgrade();
        window
            .subscribe(&popup, cx, move |popup, _: &DismissEvent, window, cx| {
                let outside_press = popup.read(cx).outside_mouse_down();
                if let Some(panel) = panel.upgrade() {
                    panel.update(cx, |panel, cx| {
                        if !panel.service_menu_is_current(frame, token) {
                            return;
                        }
                        if let Some((_, button)) = outside_press {
                            // Give the clicked control first use of the frame on release.
                            panel.pointer_menu_dismissal = Some(PointerMenuDismissal {
                                frame,
                                token,
                                button,
                            });
                            panel.dismiss_service_menu();
                            cx.notify();
                        } else {
                            panel.finish_native_service_menu(frame, token, None, window, cx);
                        }
                    });
                }
            })
            .detach();
        self.service_menu = Some(OpenServiceMenu {
            frame,
            token,
            popup,
            position: None,
        });
        let weak = cx.entity().downgrade();
        window.on_next_frame(move |window, cx| {
            let Some(panel) = weak.upgrade() else {
                return;
            };
            panel.update(cx, |panel, cx| {
                if !panel.service_menu_is_current(frame, token) {
                    return;
                }
                let position = panel.service_menu_position(anchor);
                if !window.is_window_active()
                    || !panel.focus.is_focused(window)
                    || position.is_none()
                {
                    panel.finish_native_service_menu(frame, token, None, window, cx);
                    return;
                }
                let menu = panel.service_menu.as_mut().unwrap();
                menu.position = position;
                cx.notify();
                let weak = cx.entity().downgrade();
                window.on_next_frame(move |window, cx| {
                    if let Some(panel) = weak.upgrade() {
                        panel.update(cx, |panel, cx| {
                            if !panel.service_menu_is_current(frame, token) {
                                return;
                            }
                            if window.is_window_active() && panel.focus.is_focused(window) {
                                let menu = panel.service_menu.as_ref().unwrap();
                                menu.focus_handle(cx).focus(window, cx);
                            } else {
                                panel.finish_native_service_menu(frame, token, None, window, cx);
                            }
                        });
                    }
                });
            });
        });
    }

    fn service_menu_is_current(&self, frame: (u64, u64), token: u64) -> bool {
        self.control_frame_is_current(Some(frame))
            && self
                .service_menu
                .as_ref()
                .is_some_and(|menu| menu.frame == frame && menu.token == token)
    }

    pub(super) fn window_watch_target(&self) -> Option<WindowWatchTarget> {
        if self.pointer_menu_dismissal.is_some() {
            // Let the clicked native row keep first use of the original frame.
            return None;
        }
        Some(match &self.service_menu {
            Some(menu) => WindowWatchTarget::ServiceMenu(menu.token),
            None => WindowWatchTarget::Frame,
        })
    }

    pub(super) fn current_service_menu_token(&self) -> Option<u64> {
        self.service_menu
            .as_ref()
            .map(|menu| menu.token)
            .or_else(|| self.pointer_menu_dismissal.map(|pending| pending.token))
    }

    pub(super) fn finish_pointer_menu_dismissal(
        &mut self,
        button: Option<MouseButton>,
        cx: &mut Context<Self>,
    ) {
        let frame = self.session.as_ref().map(Session::control_frame);
        if let Some(pending) = self.pointer_menu_dismissal
            && pending.matches(frame, button)
        {
            self.send_input(
                WindowInput::FinishServiceMenu {
                    token: pending.token,
                    command: None,
                },
                cx,
            );
        }
    }

    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
    pub(super) fn focused_native_menu_token(
        &self,
        frame: (u64, u64),
        window: &Window,
        cx: &App,
    ) -> Option<u64> {
        self.service_menu.as_ref().and_then(|menu| {
            (menu.position.is_some()
                && self.service_menu_is_current(frame, menu.token)
                && menu.contains_focus(window, cx))
            .then_some(menu.token)
        })
    }

    pub(super) fn finish_native_service_menu(
        &mut self,
        frame: (u64, u64),
        token: u64,
        command: Option<u32>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if !self.service_menu_is_current(frame, token)
            || command.is_some_and(|id| {
                !window.is_window_active()
                    || !self
                        .session
                        .as_ref()
                        .and_then(|session| session.service_menu_snapshot.as_ref())
                        .is_some_and(|menu| menu.token == token && menu.allows_command(id))
            })
        {
            return;
        }
        let Some(menu) = self.service_menu.take() else {
            return;
        };
        if window.is_window_active() && (command.is_some() || menu.contains_focus(window, cx)) {
            self.focus.focus(window, cx);
        }
        self.send_input(WindowInput::FinishServiceMenu { token, command }, cx);
    }

    pub(super) fn open_service_menu(
        &mut self,
        index: usize,
        frame: Option<(u64, u64)>,
        position: Option<Point<Pixels>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if !self.control_frame_is_current(frame) {
            return;
        }
        self.focus.focus(window, cx);
        self.service_menu_anchor = Some(match position {
            Some(position) => ServiceMenuAnchor::Pointer(position),
            None => {
                if let Some(visible) = self.session.as_ref().and_then(|session| {
                    service_tree_rows(&session.controls).position(|row| row.index == Some(index))
                }) {
                    self.tree_scroll.scroll_to_item(visible);
                }
                ServiceMenuAnchor::SelectedRow
            }
        });
        self.send_input(WindowInput::ServiceMenu(index), cx);
        cx.stop_propagation();
    }

    fn navigate_services(
        &mut self,
        event: &KeyDownEvent,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        use ServiceRole::*;
        if !self.focus.is_focused(window) {
            return;
        }
        if event.keystroke.key == "escape" && self.pointer_menu_dismissal.is_some() {
            self.finish_pointer_menu_dismissal(None, cx);
            cx.stop_propagation();
            return;
        }
        if event.keystroke.key == "escape" {
            // The popup is prepared before its deferred focus transfer.
            if let Some(menu) = self.service_menu.as_ref() {
                let (frame, token) = (menu.frame, menu.token);
                self.finish_native_service_menu(frame, token, None, window, cx);
                cx.stop_propagation();
                return;
            }
            if self.service_menu_anchor.take().is_some() {
                cx.stop_propagation();
                return;
            }
        }
        if self.busy {
            return;
        }
        let Some(session) = self.session.as_ref() else {
            return;
        };
        if service_menu_shortcut(&event.keystroke) {
            if !event.is_held
                && let Some((_, index)) = selected_service_menu_target(&session.controls)
            {
                let frame = session.control_frame();
                self.open_service_menu(index, Some(frame), None, window, cx);
            }
            return;
        }
        if event.keystroke.modifiers.modified() {
            return;
        }
        let nodes: Vec<_> = service_tree_rows(&session.controls)
            .enumerate()
            .filter(|(_, row)| matches!(row.role, Branch | Item))
            .collect();
        if nodes.is_empty() {
            return;
        }
        let selected = nodes.iter().position(|(_, row)| row.selected);
        let pos = selected.unwrap_or(0);
        let row = nodes[pos].1;
        let (target, action) = match event.keystroke.key.as_str() {
            "down" => (
                selected.map_or(0, |p| (p + 1).min(nodes.len() - 1)),
                Some(false),
            ),
            "up" => (pos.saturating_sub(1), Some(false)),
            "home" => (0, Some(false)),
            "end" => (nodes.len() - 1, Some(false)),
            "right" if row.role == Branch && !row.expanded => (pos, None),
            "right"
                if nodes
                    .get(pos + 1)
                    .is_some_and(|(_, next)| next.depth > row.depth) =>
            {
                (pos + 1, Some(false))
            }
            "left" if row.expanded => (pos, None),
            "left" => (
                nodes[..pos]
                    .iter()
                    .rposition(|(_, prev)| prev.depth < row.depth)
                    .unwrap_or(pos),
                Some(false),
            ),
            "enter" if selected.is_some() => (pos, Some(true)),
            _ => return,
        };
        let (visible, row) = nodes[target];
        if let Some(index) = row.index {
            cx.stop_propagation();
            self.tree_scroll.scroll_to_item(visible);
            self.dispatch_control(index, action, cx);
        }
    }

    fn service_node(&self, row: &ServiceRow, tree_focused: bool, cx: &Context<Self>) -> AnyElement {
        let branch = row.role == ServiceRole::Branch;
        let index = row.index.expect("Service nodes have an action");
        let frame = self.session.as_ref().map(Session::control_frame);
        let selected_background =
            service_selection(cx.theme().colors(), row.selected, tree_focused);
        let hover_background =
            selected_background.unwrap_or_else(|| tree::row_colors(cx, false).hover);
        let icon = match (branch, row.depth) {
            (true, 0) => IconName::Blocks,
            (true, _) => IconName::Server,
            _ => IconName::Box,
        };
        let disclosure_label = format!(
            "{} {}",
            if row.expanded { "Collapse" } else { "Expand" },
            row.label
        );
        let disclosure = service_disclosure_slot().when(branch, |el| {
            el.child(
                toolbar::panel_button(
                    ("service-expand", index),
                    if row.expanded {
                        IconName::ChevronDown
                    } else {
                        IconName::ChevronRight
                    },
                )
                .aria_label(disclosure_label.clone())
                .aria_expanded(row.expanded)
                .disabled(self.busy)
                .tooltip(move |_, cx| Tooltip::simple(disclosure_label.clone(), cx))
                .on_click(cx.listener(move |this, _, _, cx| {
                    cx.stop_propagation();
                    if this.control_frame_is_current(frame) {
                        this.click(index, cx);
                    }
                })),
            )
        });
        let title = row.label.clone();
        let panel = cx.entity().downgrade();
        h_flex()
            .id(("service-node", index))
            .role(Role::TreeItem)
            .aria_label(title.clone())
            .aria_selected(row.selected)
            .aria_level(usize::from(row.depth) + 1)
            .aria_keyshortcuts("Shift+F10")
            .when(row.selected, |el| el.aria_active_descendant())
            .when(branch, |el| el.aria_expanded(row.expanded))
            .on_a11y_action(AccessibleAction::ShowContextMenu, move |_, window, cx| {
                if let Some(panel) = panel.upgrade() {
                    panel.update(cx, |panel, cx| {
                        panel.open_service_menu(index, frame, None, window, cx);
                    });
                }
            })
            .h(tree::row_height())
            .flex_none()
            .pl(scaled(3. + 18. * row.depth as f32))
            .pr_2()
            .rounded(tree::ROW_RADIUS)
            .when_some(selected_background, |el, background| el.bg(background))
            .hover(|style| style.bg(hover_background))
            .cursor_pointer()
            .child(disclosure)
            .child(glyph(
                icon,
                if row.depth == 0 {
                    Color::Accent
                } else {
                    Color::Muted
                },
            ))
            .child(
                div()
                    .ml_1p5()
                    .min_w_0()
                    .flex_1()
                    .child(Label::new(title.clone()).truncate()),
            )
            .tooltip(move |_, cx| Tooltip::simple(title.clone(), cx))
            .on_mouse_down(
                MouseButton::Right,
                cx.listener(move |this, event: &MouseDownEvent, window, cx| {
                    this.open_service_menu(index, frame, Some(event.position), window, cx);
                }),
            )
            .on_click(cx.listener(move |this, event: &ClickEvent, window, cx| {
                if cfg!(target_os = "macos") && event.modifiers().control {
                    this.open_service_menu(index, frame, Some(event.position()), window, cx);
                } else if this.control_frame_is_current(frame) {
                    this.focus.focus(window, cx);
                    this.dispatch_control(index, Some(event.click_count() > 1), cx);
                }
            }))
            .into_any_element()
    }

    pub(super) fn services_view(
        &self,
        controls: &[Control],
        window: &Window,
        cx: &Context<Self>,
    ) -> AnyElement {
        use ServiceRole::*;
        let frame = self.session.as_ref().map(Session::control_frame);
        let style = toolbar::style(cx);
        let colors = cx.theme().colors();
        let rows = controls
            .iter()
            .filter_map(|control| match control {
                Control::Service(row) => Some(row),
                _ => None,
            })
            .collect::<Vec<_>>();
        let current = service_tree_rows(controls).find(|row| row.selected);
        let tree_focused = window.is_window_active() && self.focus.is_focused(window);
        let notice = rows
            .iter()
            .find(|r| r.role == Notice)
            .map(|r| r.label.clone());
        let title = self
            .title
            .strip_prefix("Services · ")
            .unwrap_or(&self.title)
            .to_owned();
        let compact =
            self.position != DockPosition::Bottom || window.viewport_size().width < px(680.);
        let mut header = h_flex()
            .h(scaled(36.))
            .flex_none()
            .px_2()
            .gap_2()
            .border_b_1()
            .border_color(style.separator)
            .child(Label::new("Services").weight(FontWeight::SEMIBOLD))
            .child(
                h_flex()
                    .h_full()
                    .gap_1p5()
                    .px_2()
                    .min_w_0()
                    .border_b_2()
                    .border_color(colors.border_focused)
                    .child(glyph(IconName::Box, Color::Accent))
                    .child(Label::new(title.clone()).truncate()),
            );
        for saved in &self.others {
            let window_id = saved.session.control_frame().0;
            header = header.child(
                Button::new(
                    ("other-plugin", window_id),
                    saved
                        .title
                        .strip_prefix("Services · ")
                        .unwrap_or(&saved.title)
                        .to_owned(),
                )
                .disabled(self.busy)
                .on_click(cx.listener(move |this, _, _, cx| this.select(window_id, cx))),
            );
        }
        let jvm = if self.shared {
            "Shared JVM"
        } else {
            "Dedicated JVM"
        };
        header = header
            .child(div().flex_1())
            .when(self.busy, |h| {
                h.child(
                    Label::new("Updating…")
                        .color(Color::Muted)
                        .size(LabelSize::Small),
                )
            })
            .when(!compact, |h| {
                h.child(Label::new(jvm).size(LabelSize::Small).color(Color::Muted))
            })
            .child(
                toolbar::panel_button("close-services", IconName::Close)
                    .aria_label("Close plugin window")
                    .disabled(self.busy)
                    .tooltip(|_, cx| Tooltip::simple("Close plugin window", cx))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if this.control_frame_is_current(frame) {
                            this.close_current(cx);
                        }
                    })),
            );

        let mut tools = service_strip(cx).px_1().gap(toolbar::button_gap());
        for row in rows
            .iter()
            .filter(|row| matches!(row.role, Refresh | Add | Remove))
        {
            let Some(index) = row.index else { continue };
            let icon = match row.role {
                Add => IconName::Plus,
                Remove => IconName::Dash,
                _ => IconName::RotateCw,
            };
            let hint = if row.role == Add {
                format!("{} · {}", row.label, notice.as_deref().unwrap_or_default())
            } else {
                row.label.clone()
            };
            tools = tools.child(
                toolbar::panel_button(("service-action", index), icon)
                    .aria_label(row.label.clone())
                    .disabled(self.busy)
                    .tooltip(move |_, cx| Tooltip::simple(hint.clone(), cx))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if this.control_frame_is_current(frame) {
                            this.click(index, cx);
                        }
                    })),
            );
        }
        if let Some(hint) = notice {
            tools = tools.child(div().flex_1()).child(
                h_flex()
                    .id("session-scope")
                    .gap_1()
                    .pr_1()
                    .child(
                        Label::new("Session only")
                            .size(LabelSize::Small)
                            .color(Color::Muted),
                    )
                    .child(
                        Icon::new(IconName::Info)
                            .size(IconSize::Small)
                            .color(Color::Muted),
                    )
                    .tooltip(move |_, cx| Tooltip::simple(hint.clone(), cx)),
            );
        }
        let mut nodes = v_flex()
            .id("services-tree")
            .role(Role::Tree)
            .aria_label("Services")
            .track_scroll(&self.tree_scroll)
            .flex_1()
            .min_h_0()
            .p_1()
            .overflow_y_scroll();
        for (position, row) in service_tree_rows(controls).enumerate() {
            match row.role {
                Branch | Item => nodes = nodes.child(self.service_node(row, tree_focused, cx)),
                Empty => {
                    nodes = nodes.child(
                        div().pl(scaled(26. + 18. * row.depth as f32)).py_1().child(
                            Label::new(row.label.clone())
                                .size(LabelSize::Small)
                                .color(Color::Muted),
                        ),
                    )
                }
                Error => {
                    let message = row.label.clone();
                    let cause = message.rsplit(" — ").next().unwrap_or(&message);
                    let brief = cause.rsplit(['.', '/']).next().unwrap_or(cause);
                    nodes = nodes.child(
                        h_flex()
                            .id(("service-warning", position))
                            .pl(scaled(8. + 18. * row.depth as f32))
                            .pr_1()
                            .h(tree::row_height())
                            .gap_1()
                            .child(glyph(IconName::Warning, Color::Warning))
                            .child(
                                Label::new(format!("Unavailable · {brief}"))
                                    .size(LabelSize::Small)
                                    .color(Color::Muted)
                                    .truncate(),
                            )
                            .tooltip(move |_, cx| Tooltip::simple(message.clone(), cx)),
                    )
                }
                _ => {}
            }
        }
        let sidebar = v_flex()
            .min_h_0()
            .flex_none()
            .border_color(style.separator)
            .when(compact, |s| s.w_full().h(relative(0.52)).border_b_1())
            .when(!compact, |s| {
                s.h_full()
                    .w(relative(0.30))
                    .min_w(px(235.))
                    .max_w(scaled(380.))
                    .border_r_1()
            })
            .child(tools)
            .child(nodes);

        let mut detail = v_flex()
            .id("service-content")
            .tab_group()
            .track_scroll(&self.service_detail_scroll)
            .min_h_0()
            .flex_1()
            .p_3()
            .gap_2()
            .overflow_y_scroll();
        if let Some(error) = &self.error {
            detail = detail.child(Label::new(error.clone()).color(Color::Error));
        }
        let mut tabs = h_flex().flex_wrap().gap_1().px_2().py_1();
        let body = controls
            .iter()
            .enumerate()
            .skip_while(|(_, c)| !matches!(c, Control::Service(row) if row.role == Details))
            .skip(1);
        let mut titles = vec!["Details"];
        titles.extend(body.clone().filter_map(|(_, control)| match control {
            Control::Tab(name) => Some(name.as_str()),
            _ => None,
        }));
        let selected_tab = self.tab.min(titles.len() - 1);
        for (index, name) in titles.iter().enumerate() {
            tabs = tabs.child(
                Button::new(("service-tab", index), (*name).to_owned())
                    .style(if index == selected_tab {
                        ButtonStyle::Filled
                    } else {
                        ButtonStyle::Subtle
                    })
                    .disabled(self.busy)
                    .on_click(cx.listener(move |panel, _, _, cx| {
                        if panel.control_frame_is_current(frame) {
                            panel.set_tab(index);
                            cx.notify();
                        }
                    })),
            );
        }
        let mut has_content = false;
        let mut section = 0;
        let tables = self
            .session
            .as_ref()
            .map_or(self.pending_tables.as_slice(), Session::projected_tables);
        for (position, control) in body {
            if matches!(control, Control::Tab(_)) {
                section += 1;
                continue;
            }
            if section != selected_tab {
                continue;
            }
            if let Some(table) = tables
                .iter()
                .find(|table| table.controls.contains(&position))
            {
                if position == table.controls.start {
                    let panel = cx.entity().downgrade();
                    let token = table.token;
                    let interact = !self.busy && frame.is_some();
                    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
                    let painted_in_render = std::rc::Rc::new(std::cell::Cell::new(0));
                    let table = render_service_table(
                        table,
                        interact,
                        move |action, cx| {
                            panel
                                .update(cx, |panel, cx| {
                                    if let Some(frame) =
                                        frame.filter(|id| panel.control_frame_is_current(Some(*id)))
                                        && panel.tab == selected_tab
                                    {
                                        panel.send_input(
                                            WindowInput::Table {
                                                frame,
                                                token,
                                                action,
                                            },
                                            cx,
                                        );
                                    }
                                })
                                .ok();
                        },
                        |cell, _row, _column| {
                            #[cfg(all(
                                target_os = "macos",
                                debug_assertions,
                                feature = "islands-preview"
                            ))]
                            let cell = super::live_qa::observe_table_cell(
                                cell,
                                (frame, selected_tab, token),
                                (_row, _column),
                                &painted_in_render,
                                window,
                                cx,
                            );
                            cell
                        },
                        window,
                        cx,
                    );
                    detail = detail.child(table);
                    has_content = true;
                }
                continue;
            }
            let element = match control {
                Control::Service(row) if row.role == Error => Label::new(row.label.clone())
                    .color(Color::Error)
                    .into_any_element(),
                Control::Label(text) | Control::Item(text) if !text.is_empty() => {
                    let label = Label::new(text.clone())
                        .color(Color::Muted)
                        .into_any_element();
                    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
                    let label =
                        super::live_qa::observe_label(label, text, frame, selected_tab, window, cx);
                    label
                }
                Control::Separator => Divider::horizontal().into_any_element(),
                Control::Button {
                    index,
                    label,
                    enabled,
                } => {
                    let i = *index;
                    let origin = frame.map(|frame| super::RenderedWindowControl {
                        frame,
                        tab: selected_tab,
                    });
                    Button::new(("service-detail", i), label.clone())
                        .disabled(self.busy || !enabled)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if this.control_frame_is_current(frame)
                                && origin.is_some_and(|origin| origin.accepts(frame, this.tab))
                            {
                                this.click(i, cx);
                            }
                        }))
                        .into_any_element()
                }
                Control::Toggle { .. } => self.render_window_toggle(control, cx),
                Control::TextField {
                    index,
                    label,
                    value,
                    enabled,
                } => self.render_text_field(*index, label, value, *enabled, cx),
                Control::Unsupported(kind) => Label::new(format!("Unsupported control · {kind}"))
                    .color(Color::Muted)
                    .into_any_element(),
                _ => continue,
            };
            has_content = true;
            detail = detail.child(element);
        }
        if !has_content {
            let hint = if current.is_some_and(|r| r.expanded) {
                "Select a service in the tree to view its details"
            } else if current.is_some_and(|r| r.role == Branch) {
                "Expand the group to browse its services"
            } else if current.is_some() {
                "No details available"
            } else {
                "Select a service to view its details"
            };
            detail = detail.child(Label::new(hint).color(Color::Muted));
        }
        let heading = if selected_tab == 0 {
            current.map_or_else(|| "Details".to_string(), |r| r.label.clone())
        } else {
            titles[selected_tab].to_owned()
        };
        let info = v_flex()
            .min_w_0()
            .min_h_0()
            .flex_1()
            .overflow_hidden()
            .child(
                service_strip(cx)
                    .px_3()
                    .gap_2()
                    .child(glyph(
                        match current {
                            Some(r) if r.role == Item => IconName::Box,
                            Some(r) if r.depth == 0 => IconName::Blocks,
                            Some(_) => IconName::Server,
                            None => IconName::ListTree,
                        },
                        Color::Muted,
                    ))
                    .child(Label::new(heading).weight(FontWeight::MEDIUM).truncate()),
            )
            .children(self.render_window_url(controls, cx))
            .when(titles.len() > 1, |pane| pane.child(tabs))
            .child(if !has_content && self.error.is_none() {
                detail.items_center().justify_center()
            } else {
                detail
            });
        let panel = cx.weak_entity();
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .on_key_down(cx.listener(Self::navigate_services))
            .when(
                self.service_menu.is_some() || self.pointer_menu_dismissal.is_some(),
                |view| {
                    view.child(
                        canvas(
                            |_, _, _| (),
                            move |_, _, window, _| {
                                window.on_mouse_event(
                                    move |event: &MouseUpEvent, phase, window, cx| {
                                        if phase == DispatchPhase::Capture {
                                            let panel = panel.clone();
                                            let button = event.button;
                                            window.defer(cx, move |_, cx| {
                                                if let Some(panel) = panel.upgrade() {
                                                    panel.update(cx, |panel, cx| {
                                                        panel.finish_pointer_menu_dismissal(
                                                            Some(button),
                                                            cx,
                                                        );
                                                    });
                                                }
                                            });
                                        }
                                    },
                                );
                            },
                        )
                        .absolute()
                        .w(px(0.))
                        .h(px(0.)),
                    )
                },
            )
            .overflow_hidden()
            .child(header)
            .child(
                h_flex()
                    .flex_1()
                    .min_h_0()
                    .items_stretch()
                    .when(compact, |el| el.flex_col())
                    .child(sidebar)
                    .child(info),
            )
            .when_some(
                self.service_menu
                    .as_ref()
                    .and_then(|menu| menu.position.map(|position| (position, menu.popup.clone()))),
                |panel, (position, popup)| {
                    panel.child(
                        deferred(
                            anchored()
                                .position(position)
                                .anchor(Anchor::TopLeft)
                                .snap_to_window_with_margin(px(8.))
                                .child(popup),
                        )
                        .with_priority(1),
                    )
                },
            )
            .into_any_element()
    }
}

#[cfg(test)]
mod tests {
    use super::{
        Control, PointerMenuDismissal, ServiceMenuEntry, ServiceRole, ServiceRow,
        append_menu_entries, cancel_service_popup_on_deactivation, scrolled_service_menu_position,
        selected_service_menu_target, service_disclosure_slot, service_menu_shortcut,
        service_selection, service_strip, toolbar, tree,
    };
    use gpui::{
        Bounds, DismissEvent, Entity, FocusHandle, Focusable, Keystroke, Modifiers, MouseButton,
        TestAppContext, point, size,
    };
    use std::{cell::Cell, rc::Rc};
    use ui::{ContextMenu, prelude::*};

    fn row(role: ServiceRole, index: Option<usize>, selected: bool) -> Control {
        Control::Service(ServiceRow {
            role,
            depth: 0,
            selected,
            expanded: false,
            index,
            label: "Same label".to_string(),
        })
    }

    #[gpui::test]
    fn structured_services_table_renders_cells_and_sends_only_current_actions(
        cx: &mut TestAppContext,
    ) {
        use super::{ProjectedTable, TableAction, TableSort, render_service_table};
        use crate::tool_window::RenderedWindowControl;
        use gpui::{Size, VisualTestContext};
        use potpourri::bridge::windows::{ProjectedColumn, ProjectedRow};
        use std::cell::RefCell;

        #[derive(Clone, Debug)]
        struct TablePaint {
            theme: SharedString,
            rem_size: Pixels,
            viewport: Size<Pixels>,
        }

        fn projected_bounds(
            cx: &mut VisualTestContext,
            phase: &str,
            paint: &TablePaint,
            selector: &'static str,
        ) -> Bounds<Pixels> {
            cx.debug_bounds(selector).unwrap_or_else(|| {
                panic!("{phase}: missing Services table selector {selector:?}; rendered {paint:?}")
            })
        }

        struct Fixture {
            frame: Rc<Cell<Option<(u64, u64)>>>,
            tab: Rc<Cell<usize>>,
            actions: Rc<RefCell<Vec<TableAction>>>,
            paint: Rc<RefCell<Option<TablePaint>>>,
        }

        impl Render for Fixture {
            fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                theme_settings::setup_ui_font(window, cx);
                *self.paint.borrow_mut() = Some(TablePaint {
                    theme: cx.theme().name.clone(),
                    rem_size: window.rem_size(),
                    viewport: window.viewport_size(),
                });
                let table = ProjectedTable {
                    token: 9,
                    controls: 1..4,
                    columns: vec![
                        ProjectedColumn {
                            label: "Name".into(),
                            sortable: true,
                            sort: TableSort::Ascending,
                        },
                        ProjectedColumn {
                            label: "Value".into(),
                            sortable: false,
                            sort: TableSort::Unsorted,
                        },
                    ],
                    rows: vec![
                        ProjectedRow {
                            cells: vec!["a | b".into(), "🧪".into()],
                            selected: true,
                            control: Some(0),
                        },
                        ProjectedRow {
                            cells: vec!["read only".into(), "value".into()],
                            selected: false,
                            control: None,
                        },
                    ],
                };
                let origin = RenderedWindowControl {
                    frame: (17, 3),
                    tab: 1,
                };
                let frame = self.frame.clone();
                let tab = self.tab.clone();
                let actions = self.actions.clone();
                render_service_table(
                    &table,
                    true,
                    move |action, _| {
                        if origin.accepts(frame.get(), tab.get()) {
                            actions.borrow_mut().push(action);
                        }
                    },
                    |element, _, _| element,
                    window,
                    cx,
                )
            }
        }

        let registry = cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            let registry = theme::ThemeRegistry::global(cx);
            theme_settings::load_user_theme(
                &registry,
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            registry
        });
        let frame = Rc::new(Cell::new(Some((17, 3))));
        let tab = Rc::new(Cell::new(1));
        let actions = Rc::new(RefCell::new(Vec::new()));
        let paint = Rc::new(RefCell::new(None));
        let (_, cx) = cx.add_window_view(|_, _| Fixture {
            frame: frame.clone(),
            tab: tab.clone(),
            actions: actions.clone(),
            paint: paint.clone(),
        });
        cx.run_until_parked();
        let initial_paint = paint
            .borrow()
            .clone()
            .expect("initial Services table render");
        let mut bounds = |name| projected_bounds(cx, "initial table", &initial_paint, name);
        let first = bounds("service-table-cell-0-0");
        let second = bounds("service-table-cell-0-1");
        assert!(first.center().x < second.center().x);
        let row = bounds("service-table-row-0").center();
        let readonly = bounds("service-table-row-1").center();
        let sort = bounds("service-table-sort-button-0").center();
        let unsortable = bounds("service-table-column-1").center();
        cx.simulate_click(row, Modifiers::none());
        cx.simulate_click(readonly, Modifiers::none());
        cx.simulate_click(sort, Modifiers::none());
        cx.simulate_click(unsortable, Modifiers::none());
        assert_eq!(
            actions.borrow().as_slice(),
            &[TableAction::SelectRow(0), TableAction::SortColumn(0)]
        );
        frame.set(Some((17, 4)));
        cx.simulate_click(row, Modifiers::none());
        frame.set(Some((17, 3)));
        tab.set(0);
        cx.simulate_click(sort, Modifiers::none());
        frame.set(Some((18, 3)));
        tab.set(1);
        cx.simulate_click(row, Modifiers::none());
        assert_eq!(actions.borrow().len(), 2);

        let viewport = gpui::size(px(320.), px(300.));
        cx.simulate_resize(viewport);
        for theme_name in ["Islands Light", "Islands Dark"] {
            let theme = registry
                .get(theme_name)
                .unwrap_or_else(|error| panic!("Services table theme {theme_name}: {error}"));
            for (rem, inset, target_height) in [(13., 8., 24.), (19.5, 12., 36.)] {
                let phase = format!("{theme_name}, rem {rem}, 320×300");
                *paint.borrow_mut() = None;
                cx.update(|window, cx| {
                    // JustBase has already chosen a fallback before the Islands themes were
                    // loaded. The settings observer may still see the same configured name.
                    theme::GlobalTheme::update_theme(cx, theme.clone());
                    theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                    window.refresh();
                });
                cx.run_until_parked();
                let rendered = paint
                    .borrow()
                    .clone()
                    .unwrap_or_else(|| panic!("{phase}: Services table was not redrawn"));
                assert_eq!(rendered.theme.as_ref(), theme_name, "{phase}: {rendered:?}");
                assert_eq!(rendered.rem_size, px(rem), "{phase}: {rendered:?}");
                assert_eq!(rendered.viewport, viewport, "{phase}: {rendered:?}");
                let mut bounds = |name| projected_bounds(cx, &phase, &rendered, name);
                let table = bounds("services-native-table");
                let first = bounds("service-table-column-0");
                let second = bounds("service-table-column-1");
                let sorted = bounds("service-table-heading-label-0");
                let static_label = bounds("service-table-heading-label-1");
                let sort_button = bounds("service-table-sort-button-0");
                let second_column_left = second.left() - (first.left() - table.left());

                let tolerance = px(0.5);
                assert!(
                    (sorted.left() - table.left() - px(inset)).abs() <= tolerance,
                    "{phase}: sortable heading inset"
                );
                assert!(
                    (static_label.left() - second_column_left - px(inset)).abs() <= tolerance,
                    "{phase}: static heading inset"
                );
                assert!(
                    (sorted.center().y - static_label.center().y).abs() <= tolerance,
                    "{phase}: heading alignment"
                );
                assert!(
                    (sort_button.size.height - px(target_height)).abs() <= tolerance,
                    "{phase}: sort target height"
                );
                assert!(
                    sort_button.right() < second_column_left,
                    "{phase}: sort target overlaps column 1"
                );
                assert!(
                    static_label.right() <= table.right(),
                    "{phase}: static heading exceeds table"
                );

                for (column, heading, cells) in [
                    (
                        0,
                        first,
                        ["service-table-cell-0-0", "service-table-cell-1-0"],
                    ),
                    (
                        1,
                        second,
                        ["service-table-cell-0-1", "service-table-cell-1-1"],
                    ),
                ] {
                    for selector in cells {
                        let cell = bounds(selector);
                        assert!(
                            (cell.left() - heading.left()).abs() <= tolerance
                                && (cell.right() - heading.right()).abs() <= tolerance
                                && cell.size.width > px(0.)
                                && cell.size.height > px(0.)
                                && cell.top() >= heading.bottom()
                                && cell.bottom() <= table.bottom(),
                            "{phase}: {selector} does not align with column {column}; \
                             heading {heading:?}, cell {cell:?}, table {table:?}"
                        );
                    }
                }

                let selectable_row = bounds("service-table-row-0").center();
                let readonly_row = bounds("service-table-row-1").center();
                frame.set(Some((17, 3)));
                cx.simulate_click(selectable_row, Modifiers::none());
                cx.simulate_click(readonly_row, Modifiers::none());
                cx.simulate_click(sort_button.center(), Modifiers::none());
                cx.simulate_click(second.center(), Modifiers::none());
                assert_eq!(
                    actions.borrow_mut().split_off(2),
                    [TableAction::SelectRow(0), TableAction::SortColumn(0)],
                    "{phase}: unexpected table actions"
                );
            }
        }
    }

    #[test]
    fn services_selection_retains_the_inactive_tree_color() {
        for mut colors in [theme::ThemeColors::light(), theme::ThemeColors::dark()] {
            let surface = colors.panel_background;
            let inactive = gpui::rgb(0x474951).into();
            colors.panel_inactive_selection_background = Some(inactive);
            assert_eq!(service_selection(&colors, false, false), None);
            assert_eq!(
                service_selection(&colors, true, true),
                Some(colors.element_selected)
            );
            assert_eq!(service_selection(&colors, true, false), Some(inactive));
            assert_ne!(inactive, surface);
            assert_ne!(inactive, colors.element_selected);
        }
    }

    #[gpui::test]
    fn services_chrome_keeps_shared_hitboxes_and_disclosure_at_both_zooms(cx: &mut TestAppContext) {
        struct Fixture {
            rem_size: Pixels,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                ui::utils::WithRemSize::new(self.rem_size).child(
                    v_flex()
                        .w(px(235.))
                        .child(
                            service_strip(cx)
                                .debug_selector(|| "services-toolbar".into())
                                .gap(toolbar::button_gap())
                                .child(toolbar::panel_button("add", IconName::Plus))
                                .child(toolbar::panel_button("refresh", IconName::RotateCw)),
                        )
                        .child(
                            h_flex()
                                .h(tree::row_height())
                                .debug_selector(|| "services-branch".into())
                                .child(
                                    service_disclosure_slot().child(toolbar::panel_button(
                                        "expand",
                                        IconName::ChevronRight,
                                    )),
                                )
                                .child(
                                    div()
                                        .size(px(1.))
                                        .debug_selector(|| "services-branch-label".into()),
                                ),
                        )
                        .child(
                            h_flex()
                                .h(tree::row_height())
                                .child(service_disclosure_slot())
                                .child(
                                    div()
                                        .size(px(1.))
                                        .debug_selector(|| "services-leaf-label".into()),
                                ),
                        ),
                )
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, _| Fixture { rem_size: px(13.) });
        for (rem_size, strip_height, hitbox, pitch) in [(13., 34., 24., 26.), (19.5, 51., 36., 39.)]
        {
            fixture.update(cx, |fixture, cx| {
                fixture.rem_size = px(rem_size);
                cx.notify();
            });
            cx.run_until_parked();
            let strip = cx.debug_bounds("services-toolbar").expect("toolbar");
            let add = cx.debug_bounds("ICON-Plus").expect("Add service");
            let refresh = cx.debug_bounds("ICON-RotateCw").expect("Refresh");
            let branch = cx.debug_bounds("services-branch").expect("branch");
            let disclosure = cx.debug_bounds("ICON-ChevronRight").expect("disclosure");
            let branch_label = cx
                .debug_bounds("services-branch-label")
                .expect("branch label");
            let leaf_label = cx.debug_bounds("services-leaf-label").expect("leaf label");
            assert!((strip.size.height - px(strip_height)).abs() <= px(0.5));
            assert!((add.size.width - px(hitbox)).abs() <= px(0.5));
            assert!((add.size.height - px(hitbox)).abs() <= px(0.5));
            assert!((refresh.center().x - add.center().x - px(pitch)).abs() <= px(0.5));
            assert!((branch.size.height - px(hitbox)).abs() <= px(0.5));
            assert!((disclosure.size.width - px(hitbox)).abs() <= px(0.5));
            assert!((disclosure.right() - branch_label.left()).abs() <= px(0.5));
            assert!((branch_label.left() - leaf_label.left()).abs() <= px(0.5));
        }
    }

    #[test]
    fn service_menu_pointer_cancel_requires_matching_button_and_frame() {
        let pending = PointerMenuDismissal {
            frame: (2, 4),
            token: 1,
            button: MouseButton::Left,
        };
        assert!(pending.matches(Some((2, 4)), Some(MouseButton::Left)));
        assert!(pending.matches(Some((2, 4)), None));
        assert!(!pending.matches(Some((2, 4)), Some(MouseButton::Right)));
        assert!(!pending.matches(Some((2, 5)), Some(MouseButton::Left)));
        assert!(!pending.matches(Some((3, 4)), Some(MouseButton::Left)));
        assert!(!pending.matches(None, None));
    }

    #[test]
    fn service_menu_shortcuts_do_not_activate_the_service() {
        for key in ["menu", "shift-f10"] {
            assert!(service_menu_shortcut(&Keystroke::parse(key).unwrap()));
        }
        for key in ["enter", "escape", "f10", "ctrl-shift-f10", "alt-menu"] {
            assert!(!service_menu_shortcut(&Keystroke::parse(key).unwrap()));
        }
    }

    #[test]
    fn service_menu_uses_the_selected_occurrence_and_its_rendered_position() {
        use ServiceRole::*;
        let controls = [
            row(Refresh, Some(11), false),
            row(Branch, Some(12), false),
            row(Notice, None, false),
            row(Error, None, false),
            row(Item, None, true),
            row(Item, Some(13), true),
            row(Details, None, false),
            row(Item, Some(14), true),
        ];
        assert_eq!(selected_service_menu_target(&controls), Some((2, 13)));
        assert_eq!(selected_service_menu_target(&controls[..5]), None);
        assert_eq!(selected_service_menu_target(&controls[6..]), None);
        assert_eq!(
            selected_service_menu_target(&[row(Branch, Some(12), true), row(Item, Some(13), true)]),
            None
        );
    }

    #[test]
    fn service_menu_keyboard_anchor_uses_current_scroll_offset_and_visible_bounds() {
        let tree = Bounds::new(point(px(100.), px(50.)), size(px(180.), px(130.)));
        let row = Bounds::new(point(px(130.), px(228.)), size(px(110.), px(24.)));
        assert_eq!(
            scrolled_service_menu_position(tree, row, point(px(-8.), px(-130.))),
            point(px(122.), px(122.))
        );
        assert_eq!(
            scrolled_service_menu_position(tree, row, point(px(-60.), px(-300.))),
            tree.origin
        );
        assert_eq!(
            scrolled_service_menu_position(tree, row, point(px(300.), px(0.))),
            tree.bottom_right()
        );
    }

    #[test]
    fn native_service_menu_uses_builtin_icons_by_command_and_prioritizes_the_checkmark() {
        use super::{ServiceMenuIcon, native_service_menu_icon};

        let icons = [(2, ServiceMenuIcon::Stop), (3, ServiceMenuIcon::Copy)].into();
        assert_eq!(
            native_service_menu_icon(&icons, 2, None),
            Some(IconName::Stop)
        );
        assert_eq!(
            native_service_menu_icon(&icons, 3, None),
            Some(IconName::Copy)
        );
        assert_eq!(native_service_menu_icon(&icons, 4, None), None);
        assert_eq!(native_service_menu_icon(&icons, 2, Some(true)), None);
        assert_eq!(native_service_menu_icon(&icons, 3, Some(false)), None);
    }

    #[gpui::test]
    fn native_service_menu_keyboard_cancels_submenu_before_returning_focus(
        cx: &mut TestAppContext,
    ) {
        struct Fixture {
            tree: FocusHandle,
            other_focus: FocusHandle,
            popup: Entity<ContextMenu>,
            selected_other_row: Rc<Cell<bool>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                let selected = self.selected_other_row.clone();
                v_flex()
                    .size_full()
                    .track_focus(&self.tree)
                    .child(div().w(px(250.)).child(self.popup.clone()))
                    .child(
                        div()
                            .id("other-service-row")
                            .track_focus(&self.other_focus)
                            .absolute()
                            .right_0()
                            .top_0()
                            .w(px(80.))
                            .h(px(45.))
                            .on_click(move |_, _, _| selected.set(true)),
                    )
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            cx.bind_keys([
                gpui::KeyBinding::new("right", menu::SelectChild, Some("menu")),
                gpui::KeyBinding::new("down", menu::SelectNext, Some("menu")),
                gpui::KeyBinding::new("up", menu::SelectPrevious, Some("menu")),
                gpui::KeyBinding::new("escape", menu::Cancel, Some("menu")),
                gpui::KeyBinding::new("enter", menu::Confirm, Some("menu")),
            ]);
        });
        let last = Rc::new(Cell::new(None));
        let invoke: Rc<dyn Fn(u32, &mut Window, &mut App)> = Rc::new({
            let last = last.clone();
            move |command, _, _| last.set(Some(command))
        });
        let selected_other_row = Rc::new(Cell::new(false));
        let outside_mouse_down = Rc::new(Cell::new(None));
        let dismissals = Rc::new(Cell::new(0));
        let (fixture, cx) = cx.add_window_view(|window, cx| {
            let tree = cx.focus_handle();
            let popup = ContextMenu::build(window, cx, |menu, window, cx| {
                cancel_service_popup_on_deactivation(window, cx);
                append_menu_entries(
                    menu,
                    &[ServiceMenuEntry::Group {
                        label: "Group".into(),
                        enabled: true,
                        entries: vec![ServiceMenuEntry::Group {
                            label: "Child group".into(),
                            enabled: true,
                            entries: vec![
                                ServiceMenuEntry::Action {
                                    id: 2,
                                    label: "Same".into(),
                                    enabled: true,
                                    checked: None,
                                },
                                ServiceMenuEntry::Action {
                                    id: 1,
                                    label: "Same".into(),
                                    enabled: false,
                                    checked: None,
                                },
                                ServiceMenuEntry::Action {
                                    id: 3,
                                    label: "Same".into(),
                                    enabled: true,
                                    checked: None,
                                },
                            ],
                        }],
                    }],
                    &Rc::new(
                        [
                            (2, super::ServiceMenuIcon::Stop),
                            (3, super::ServiceMenuIcon::Copy),
                        ]
                        .into(),
                    ),
                    &invoke,
                )
            });
            let return_focus = tree.clone();
            let outside_mouse_down = outside_mouse_down.clone();
            let dismissals = dismissals.clone();
            window
                .subscribe(&popup, cx, move |popup, _: &DismissEvent, window, cx| {
                    dismissals.set(dismissals.get() + 1);
                    outside_mouse_down
                        .set(popup.read(cx).outside_mouse_down().map(|(point, _)| point));
                    if popup.read(cx).contains_focus(window, cx) {
                        return_focus.focus(window, cx);
                    }
                })
                .detach();
            Fixture {
                tree,
                other_focus: cx.focus_handle(),
                popup,
                selected_other_row: selected_other_row.clone(),
            }
        });
        let (tree, other_focus, popup) = fixture.read_with(cx, |fixture, _| {
            (
                fixture.tree.clone(),
                fixture.other_focus.clone(),
                fixture.popup.clone(),
            )
        });
        let focus = cx.update(|window, cx| {
            // GPUI only reports focus paths for an active window.
            window.activate_window();
            let focus = popup.focus_handle(cx);
            focus.focus(window, cx);
            focus
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(window.is_window_active()));
        cx.simulate_keystrokes("down right");
        let child_focus = cx.update(|window, cx| window.focused(cx).unwrap());
        cx.update(|window, cx| {
            assert!(!tree.is_focused(window) && !focus.is_focused(window));
            assert!(popup.read(cx).contains_focus(window, cx));
        });
        cx.simulate_keystrokes("right");
        cx.update(|window, cx| {
            assert!(!child_focus.is_focused(window));
            assert!(popup.read(cx).contains_focus(window, cx));
        });
        cx.simulate_keystrokes("escape");
        cx.update(|window, _| assert!(child_focus.is_focused(window)));
        assert_eq!(last.get(), None);
        cx.simulate_keystrokes("escape");
        cx.update(|window, _| assert!(focus.is_focused(window)));
        assert_eq!(last.get(), None);
        cx.simulate_keystrokes("escape");
        cx.update(|window, _| assert!(tree.is_focused(window)));
        assert_eq!(last.get(), None);

        cx.update(|window, cx| focus.focus(window, cx));
        popup.update_in(cx, |menu, window, cx| {
            menu.select_first(&menu::SelectFirst, window, cx)
        });
        cx.simulate_keystrokes("right right down enter");
        assert_eq!(last.get(), Some(3));
        assert_eq!(outside_mouse_down.get(), None);

        last.set(None);
        cx.update(|window, cx| focus.focus(window, cx));
        popup.update_in(cx, |menu, window, cx| {
            menu.select_first(&menu::SelectFirst, window, cx)
        });
        cx.simulate_keystrokes("right right up enter");
        assert_eq!(last.get(), Some(3));

        last.set(None);
        cx.update(|window, cx| focus.focus(window, cx));
        popup.update_in(cx, |menu, window, cx| {
            menu.select_first(&menu::SelectFirst, window, cx)
        });
        cx.simulate_keystrokes("right right down up enter");
        assert_eq!(last.get(), Some(2));

        cx.update(|window, cx| focus.focus(window, cx));
        last.set(None);
        let other_row =
            cx.update(|window, _| point(window.viewport_size().width - px(20.), px(20.)));
        cx.simulate_click(other_row, Modifiers::default());
        assert_eq!(outside_mouse_down.get(), Some(other_row));
        assert!(selected_other_row.get());
        assert_eq!(last.get(), None);

        cx.update(|window, cx| focus.focus(window, cx));
        popup.update_in(cx, |menu, window, cx| {
            menu.select_first(&menu::SelectFirst, window, cx)
        });
        cx.simulate_keystrokes("right right");
        cx.update(|window, cx| {
            assert!(popup.read(cx).contains_focus(window, cx));
            assert!(!focus.is_focused(window));
        });
        let before = dismissals.get();
        cx.update(|window, cx| other_focus.focus(window, cx));
        cx.run_until_parked();
        assert_eq!(dismissals.get(), before + 1);
        assert_eq!(last.get(), None);
        cx.update(|window, _| assert!(other_focus.is_focused(window)));
    }
    #[gpui::test]
    async fn service_model_watch_rejects_replaced_popups_and_pointer_dismissals(
        cx: &mut TestAppContext,
    ) {
        use super::super::{WindowInput, WindowWatchTarget, tests::test_panel};
        use super::OpenServiceMenu;
        use project::{Project, trusted_worktrees};
        use std::path::Path;
        use util::path;

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        let root = Path::new(path!("/workspace"));
        fs.insert_tree(root, serde_json::json!({"fixture.txt": ""}))
            .await;
        let project = Project::test(fs, [root], cx).await;
        let panel = cx.update(|cx| test_panel(project, cx));
        let (popup, cx) =
            cx.add_window_view(|window, cx| ContextMenu::new(window, cx, |menu, _, _| menu));

        panel.update(cx, |panel, _| {
            assert!(matches!(
                panel.window_watch_target(),
                Some(WindowWatchTarget::Frame)
            ));
            panel.service_menu = Some(OpenServiceMenu {
                frame: (1, 2),
                token: 17,
                popup,
                position: Some(point(px(12.), px(24.))),
            });
            let captured = panel.window_watch_target().unwrap();
            assert!(matches!(
                captured.refresh(),
                WindowInput::FinishServiceMenu {
                    token: 17,
                    command: None
                }
            ));
            // The release following the outside press gets first use of the frame.
            panel.pointer_menu_dismissal = Some(PointerMenuDismissal {
                frame: (1, 2),
                token: 17,
                button: MouseButton::Left,
            });
            assert!(panel.window_watch_target().is_none());
            panel.pointer_menu_dismissal = None;
            // A response for the old popup may arrive after another row replaces it.
            panel.service_menu.as_mut().unwrap().token = 18;
            assert!(panel.window_watch_target() != Some(captured));
        });
    }

    #[gpui::test]
    fn service_menu_disposes_popup_when_window_deactivates(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let dismissals = Rc::new(Cell::new(0));
        let (popup, cx) = cx.add_window_view(|window, cx| {
            cancel_service_popup_on_deactivation(window, cx);
            ContextMenu::new(window, cx, |menu, _, _| menu)
        });
        cx.update(|window, cx| {
            let dismissals = dismissals.clone();
            window
                .subscribe(&popup, cx, move |_, _: &DismissEvent, _, _| {
                    dismissals.set(dismissals.get() + 1);
                })
                .detach();
            window.activate_window();
            popup.focus_handle(cx).focus(window, cx);
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(window.is_window_active()));
        cx.deactivate_window();
        assert_eq!(dismissals.get(), 1);
    }
}
