//! Native tree and detail panes for the semantic Services protocol.
use super::*;
mod find;
mod selection;
pub(super) mod tree_find;
#[cfg(all(target_os = "macos", debug_assertions))]
pub(super) mod qa;
use potpourri::bridge::windows::{
    ServiceMenuEntry, ServiceMenuIcon, ServiceRole, ServiceRow, TableSort,
};
use std::collections::BTreeMap;
use ui::{
    ButtonLike, ContextMenu, ContextMenuEntry, IconPosition, Tooltip,
    islands::{
        tokens::{COMPACT_HEIGHT, SPACING_MD, scaled},
        toolbar, tree,
    },
};

fn service_toolbar_members(controls: &[Control]) -> Option<&[Control]> {
    let count = controls
        .iter()
        .take_while(|control| {
            matches!(
                control,
                Control::Button { .. } | Control::Toggle { .. } | Control::Separator
            )
        })
        .count();
    matches!(controls.get(count), Some(Control::ToolbarEnd)).then_some(&controls[..count])
}

pub(super) fn navigate_service_tab(
    event: &KeyDownEvent,
    window: &mut Window,
    cx: &mut App,
) -> bool {
    let modifiers = event.keystroke.modifiers;
    if event.keystroke.key != "tab"
        || (Modifiers {
            shift: false,
            ..modifiers
        })
        .modified()
    {
        return false;
    }
    if modifiers.shift {
        window.focus_prev(cx);
    } else {
        window.focus_next(cx);
    }
    cx.stop_propagation();
    true
}

fn service_detail_toolbar<V: 'static>(
    controls: &[Control],
    scope: (Option<(u64, u64)>, usize, usize),
    scroll: &ScrollHandle,
    mut render_action: impl FnMut(&Control, &FocusHandle, &mut Context<V>) -> AnyElement,
    window: &mut Window,
    cx: &mut Context<V>,
) -> Stateful<Div> {
    let style = toolbar::style(cx);
    h_flex()
        .id(projected_control_id(
            "service-toolbar",
            scope.0,
            scope.1,
            scope.2,
        ))
        .w_full()
        .min_w_0()
        .flex_none()
        .flex_wrap()
        .gap(toolbar::button_gap())
        .debug_selector(|| "services-detail-actions".into())
        .on_key_down(|event, window, cx| {
            navigate_service_tab(event, window, cx);
        })
        .children(controls.iter().map(|control| {
            match control {
                Control::Separator => style
                    .group_separator()
                    .debug_selector(|| "services-detail-action-divider".into())
                    .into_any_element(),
                Control::Button { index, .. } | Control::Toggle { index, .. } => {
                    let state = window.use_keyed_state(
                        projected_control_id("service-toolbar-focus", scope.0, scope.1, *index),
                        cx,
                        |_, cx| {
                            (
                                cx.focus_handle().tab_index(0).tab_stop(true),
                                std::cell::Cell::new(false),
                                std::cell::Cell::new(None),
                            )
                        },
                    );
                    let (focus, was_focused, _) = state.read(cx);
                    let focus = focus.clone();
                    let focused = focus.is_focused(window);
                    let entered = !was_focused.replace(focused) && focused;
                    let keyboard = window.last_input_was_keyboard();
                    let action = render_action(control, &focus, cx);
                    div()
                        .min_w_0()
                        .max_w_full()
                        .flex_none()
                        .child(action)
                        .when(focused, |item| {
                            let scroll = scroll.clone();
                            item.on_children_prepainted(move |children, window, cx| {
                                let Some(bounds) = children.first() else {
                                    return;
                                };
                                let viewport = scroll.bounds();
                                if viewport.size.height <= px(0.) {
                                    return;
                                }
                                let content_top = bounds.top()
                                    - viewport.top()
                                    - window.pixel_snap_point(scroll.offset()).y;
                                let layout = (viewport.size, content_top, bounds.size.height);
                                let (_, _, previous_layout) = state.read(cx);
                                let reflowed = previous_layout
                                    .replace(Some(layout))
                                    .is_some_and(|previous| previous != layout);
                                // Wheel scrolling changes painted bounds but not the content origin.
                                if !(entered && keyboard || reflowed) {
                                    return;
                                }
                                let delta = if bounds.top() < viewport.top()
                                    || bounds.size.height > viewport.size.height
                                {
                                    viewport.top() - bounds.top()
                                } else {
                                    (viewport.bottom() - bounds.bottom()).min(px(0.))
                                };
                                if delta != px(0.) {
                                    let (scroll, focus) = (scroll.clone(), focus.clone());
                                    window.defer(cx, move |window, _| {
                                        if focus.is_focused(window) {
                                            let mut offset = scroll.offset();
                                            offset.y += delta;
                                            scroll.set_offset(offset);
                                            window.refresh();
                                        }
                                    });
                                }
                            })
                        })
                        .into_any_element()
                }
                _ => unreachable!("Expected a Services toolbar action"),
            }
        }))
}

fn service_detail_focus_scope(
    scope: (Option<(u64, u64)>, usize),
    panel_focus: &FocusHandle,
    keep_field_focus: bool,
    window: &mut Window,
    cx: &mut App,
) -> FocusHandle {
    let state = window.use_keyed_state("services-detail-focus-scope", cx, |_, cx| {
        (cx.focus_handle(), std::cell::Cell::new(None))
    });
    let (focus, previous) = state.read(cx);
    let focus = focus.clone();
    if previous
        .replace(Some(scope))
        .is_some_and(|previous| previous != scope)
        && !keep_field_focus
        && window.is_window_active()
        && focus.contains_focused(window, cx)
    {
        panel_focus.focus(window, cx);
    }
    focus
}

fn service_toolbar_button(
    index: usize,
    label: &str,
    enabled: bool,
    pressed: Option<bool>,
    focus_handle: &FocusHandle,
    on_click: impl Fn(&ClickEvent, &mut Window, &mut App) + 'static,
    cx: &App,
) -> AnyElement {
    let colors = cx.theme().colors();
    let selected = pressed == Some(true);
    let background = colors.ghost_element_selected;
    let interaction_color = |color| {
        if selected {
            background.blend(color)
        } else {
            color
        }
    };
    let hover = interaction_color(colors.ghost_element_hover);
    let active = interaction_color(colors.ghost_element_active);
    let focus = colors.border_focused;
    let label = SharedString::from(label.to_owned());
    h_flex()
        .id(("service-toolbar-action", index))
        .debug_selector(|| format!("services-detail-action-{index}"))
        .role(Role::Button)
        .aria_label(label.clone())
        .aria_disabled(!enabled)
        .when_some(pressed, |button, pressed| {
            button.aria_toggled(if pressed {
                Toggled::True
            } else {
                Toggled::False
            })
        })
        .min_h(scaled(COMPACT_HEIGHT))
        .min_w_0()
        .max_w_full()
        .flex_none()
        .px(scaled(SPACING_MD))
        .border_1()
        .border_color(colors.border_transparent)
        .rounded(ui::islands::button::radius(ButtonStyle::Subtle))
        .when(selected, |button| button.bg(background))
        .when(enabled, |button| {
            button
                .track_focus(focus_handle)
                .cursor_pointer()
                .hover(move |style| style.bg(hover))
                .active(move |style| style.bg(active))
                .focus_visible(move |style| style.border_color(focus))
                .on_click(on_click)
        })
        .child(
            div()
                .min_w_0()
                .font_ui(cx)
                .text_ui_sm(cx)
                .text_color(if enabled {
                    colors.text
                } else {
                    colors.text_disabled
                })
                .whitespace_normal()
                .debug_selector(|| format!("services-detail-action-{index}-label"))
                .child(label),
        )
        .into_any_element()
}

fn service_detail_button(
    id: impl Into<ElementId>,
    label: &str,
    enabled: bool,
    focus: &FocusHandle,
    on_click: impl Fn(&ClickEvent, &mut Window, &mut App) + 'static,
) -> Button {
    let button = Button::new(id, label.to_owned())
        .disabled(!enabled)
        .on_click(on_click);
    if enabled {
        button.track_focus(focus)
    } else {
        button
    }
}

fn service_editor_document(id: impl Into<ElementId>, text: &str, cx: &App) -> Stateful<Div> {
    service_document_box(
        id,
        service_document_text(cx)
            .whitespace_nowrap()
            .child(SharedString::from(text.to_owned())),
        false,
    )
}

fn service_document_box(
    id: impl Into<ElementId>,
    content: impl IntoElement,
    wrapped: bool,
) -> Stateful<Div> {
    h_flex()
        .id(id)
        .w_full()
        .min_w_0()
        .flex_none()
        .when(!wrapped, |view| view.overflow_x_scroll())
        .child(content)
}

fn service_document_text(cx: &App) -> Div {
    div()
        .flex_none()
        .font(theme::theme_settings(cx).buffer_font(cx).clone())
        .text_color(Color::Muted.color(cx))
}

#[derive(Clone, Default)]
pub(super) struct DocumentViewport {
    pub(super) scroll: ScrollHandle,
    horizontal: ScrollHandle,
    wrapped: std::rc::Rc<std::cell::Cell<bool>>,
    painted: std::rc::Rc<std::cell::RefCell<Option<find::PaintedDocument>>>,
    find: std::rc::Rc<std::cell::RefCell<Option<find::DocumentFind>>>,
    selection: std::rc::Rc<std::cell::RefCell<selection::DocumentSelection>>,
    // None until this editor has displayed the read-only document projection.
    pinned: std::rc::Rc<std::cell::Cell<Option<bool>>>,
    focus: std::rc::Rc<std::cell::RefCell<Option<FocusHandle>>>,
}

impl DocumentViewport {
    fn focus(&self, cx: &App) -> FocusHandle {
        self.focus
            .borrow_mut()
            .get_or_insert_with(|| cx.focus_handle().tab_index(0).tab_stop(true))
            .clone()
    }

    pub(super) fn clear_find(&self) {
        self.find.borrow_mut().take();
    }

    pub(super) fn park_document(&self) {
        self.clear_find();
        self.painted.borrow_mut().take();
        self.selection.borrow_mut().clear();
    }

    fn show_document(&self) {
        if self.pinned.get().is_none() {
            self.pinned.set(Some(false));
        }
    }

    fn unpin(&self) {
        if self.pinned.get() == Some(true) {
            self.pinned.set(Some(false));
        }
    }

    fn prepare_layout(&self) {
        if self.pinned.get() != Some(true) {
            return;
        }
        // GPUI applies the wheel delta before layout and only clamps it in
        // prepaint. Moving above the previous end cancels the pin.
        if self.scroll.offset().y > -self.scroll.max_offset().y {
            self.unpin();
        } else {
            self.scroll.scroll_to_bottom();
        }
    }

    fn toggle_pin(&self) {
        if let Some(pinned) = self.pinned.get() {
            self.pinned.set(Some(!pinned));
            if !pinned {
                let mut offset = self.scroll.offset();
                offset.y = -self.scroll.max_offset().y;
                self.scroll.set_offset(offset);
            }
        }
    }
}

fn is_service_document(control: &Control) -> bool {
    matches!(control, Control::Label(text) if text.contains('\n'))
}

fn service_document_pin(
    id: impl Into<ElementId>,
    viewport: DocumentViewport,
    enabled: bool,
    is_current: impl Fn(&App) -> bool + 'static,
) -> Button {
    let pinned = viewport.pinned.get() == Some(true);
    Button::new(id, if pinned { "Unpin end" } else { "Pin to end" })
        .style(ButtonStyle::Subtle)
        .tab_index(0isize)
        .disabled(!enabled)
        .on_click(move |_, window, cx| {
            if is_current(cx) {
                viewport.toggle_pin();
                window.refresh();
            }
        })
}

fn service_document_wrap(
    id: impl Into<ElementId>,
    viewport: DocumentViewport,
    enabled: bool,
    is_current: impl Fn(&App) -> bool + 'static,
) -> Button {
    let label = if viewport.wrapped.get() {
        "Unwrap lines"
    } else {
        "Wrap lines"
    };
    Button::new(id, label)
        .style(ButtonStyle::Subtle)
        .tab_index(0isize)
        .disabled(!enabled)
        .on_click(move |_, window, cx| {
            if is_current(cx) {
                viewport.wrapped.set(!viewport.wrapped.get());
                window.refresh();
            }
        })
}

fn service_document_navigation(
    document: Stateful<Div>,
    focus: FocusHandle,
    scroll: ScrollHandle,
    viewport: Option<DocumentViewport>,
    is_current: impl Fn(&App) -> bool + 'static,
    cx: &App,
) -> Stateful<Div> {
    let focus_color = cx.theme().colors().border_focused;
    document
        .track_focus(&focus)
        .role(Role::Group)
        .aria_label("Read-only document")
        .border_1()
        .border_color(gpui::transparent_black())
        .focus_visible(move |style| style.border_color(focus_color))
        .aria_keyshortcuts(if cfg!(target_os = "macos") {
            "Home End Meta+ArrowUp Meta+ArrowDown"
        } else {
            "Home End Control+Home Control+End"
        })
        .on_key_down(move |event, window, cx| {
            let keystroke = &event.keystroke;
            let modifiers = keystroke.modifiers;
            let secondary = modifiers == Modifiers::secondary_key();
            let macos = cfg!(target_os = "macos");
            let end = match keystroke.key.as_str() {
                "home" if !modifiers.modified() || (!macos && secondary) => false,
                "end" if !modifiers.modified() || (!macos && secondary) => true,
                "up" if macos && secondary => false,
                "down" if macos && secondary => true,
                _ => return,
            };
            if !focus.is_focused(window) || !is_current(cx) {
                return;
            }
            if !end && let Some(viewport) = &viewport {
                viewport.unpin();
            }
            // Use the painted extent instead of queuing a scroll on the next projection.
            let mut offset = scroll.offset();
            offset.y = if end { -scroll.max_offset().y } else { px(0.) };
            scroll.set_offset(offset);
            cx.stop_propagation();
            window.refresh();
        })
}

fn service_failure_notice(id: impl Into<ElementId>, message: &str) -> Stateful<Div> {
    let summary = message
        .lines()
        .map(str::trim)
        .find(|line| !line.is_empty())
        .unwrap_or(message)
        .to_owned();
    let message = SharedString::from(message.to_owned());
    div()
        .id(id)
        .role(Role::Alert)
        .aria_label(message.clone())
        .w_full()
        .min_w_0()
        .max_w_full()
        .flex_none()
        .overflow_hidden()
        .child(Label::new(summary).color(Color::Error).truncate())
        .tooltip(Tooltip::element(move |window, _| {
            let margin = scaled(40.).to_pixels(window.rem_size());
            div()
                .max_w((window.viewport_size().width - margin).max(px(0.)))
                .whitespace_normal()
                .child(message.clone())
                .into_any_element()
        }))
}

fn service_table_cell(column: usize, value: &str) -> Stateful<Div> {
    let value = SharedString::from(value.to_owned());
    div()
        .id(("service-table-cell", column))
        .role(Role::Cell)
        .aria_label(value.clone())
        .min_w_0()
        .when(!value.trim().is_empty(), |cell| {
            cell.tooltip(Tooltip::element(move |window, _| {
                // Leave room for the tooltip's padding and cursor offset in a narrow window.
                let margin = scaled(40.).to_pixels(window.rem_size());
                div()
                    .max_w((window.viewport_size().width - margin).max(px(0.)))
                    .whitespace_normal()
                    .child(value.clone())
                    .into_any_element()
            }))
        })
}

fn render_service_table(
    table: &ProjectedTable,
    scope: (Option<(u64, u64)>, usize),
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
                .when(!column.sortable, |header| {
                    header.aria_label(column.label.clone())
                })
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
                    service_table_cell(column, value)
                        .debug_selector(move || format!("service-table-cell-{row_index}-{column}"))
                        .child(observe_cell(
                            Label::new(value.clone()).truncate().into_any_element(),
                            row_index,
                            column,
                        ))
                })
                .collect(),
        );
    }
    div()
        .id(projected_control_id(
            "service-table",
            scope.0,
            scope.1,
            table.controls.start,
        ))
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
                    item = item.icon(icon).disabled_icon_color(Color::Disabled);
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

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) struct ServiceRowClick {
    frame: (u64, u64),
    index: usize,
}

fn rendered_tree_navigation(
    rendered: Option<(u64, u64)>,
    current: Option<(u64, u64)>,
    controls: &[Control],
    event: &KeyDownEvent,
) -> Option<(usize, usize, Option<bool>)> {
    if rendered.is_none() || rendered != current {
        return None;
    }
    service_tree_navigation(controls, event)
}

fn service_row_click(
    armed: &mut Option<ServiceRowClick>,
    target: ServiceRowClick,
    selected: bool,
    clicks: usize,
) -> Option<bool> {
    if clicks == 1 {
        *armed = selected.then_some(target);
        // Keep a selected occurrence on the painted frame for a second press.
        // Selecting another row requires a new projection from the provider.
        return (!selected).then_some(false);
    }
    let previous = armed.take();
    (clicks == 2 && selected && previous == Some(target)).then_some(true)
}

fn service_tree_navigation(
    controls: &[Control],
    event: &KeyDownEvent,
) -> Option<(usize, usize, Option<bool>)> {
    use ServiceRole::*;
    let nodes: Vec<_> = service_tree_rows(controls)
        .enumerate()
        .filter(|(_, row)| matches!(row.role, Branch | Item))
        .collect();
    if nodes.is_empty() {
        return None;
    }
    let mut selections = nodes
        .iter()
        .enumerate()
        .filter(|(_, (_, row))| row.selected);
    let selected = selections.next().map(|(position, _)| position);
    let unique = selected.is_some() && selections.next().is_none();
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
        "enter" if unique && !event.is_held => (pos, Some(true)),
        _ => return None,
    };
    let (visible, row) = nodes[target];
    row.index.map(|index| (visible, index, action))
}

fn service_tree_node_id(frame: Option<(u64, u64)>, index: usize) -> SharedString {
    projected_control_id("service-node", frame, 0, index)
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
    fn service_detail_click(
        index: usize,
        frame: Option<(u64, u64)>,
        tab: usize,
        cx: &Context<Self>,
    ) -> impl Fn(&ClickEvent, &mut Window, &mut App) + 'static {
        let origin = frame.map(|frame| super::RenderedWindowControl { frame, tab });
        cx.listener(move |panel, _, window, cx| {
            if let Some(origin) = origin {
                panel.activate_rendered_control(origin, index, window, cx);
            }
        })
    }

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
        #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
        let command = if super::live_qa::pointer_menu_finish(
            frame,
            token,
            command,
            window.last_input_was_keyboard(),
            cx,
        ) {
            command
        } else {
            None
        };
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
        #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
        if let Some(frame) = frame
            && !super::live_qa::pointer_menu_open(index, frame, position.is_some(), cx)
        {
            return;
        }
        self.progress_context = self.progress_context.wrapping_add(1);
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

    fn open_service_tree_find(
        &mut self,
        frame: Option<(u64, u64)>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> bool {
        let Some(frame) = frame else { return false };
        if !self.control_frame_is_current(Some(frame))
            || !self.project_access_is_current(cx)
            || self.service_menu.is_some()
            || self.service_menu_anchor.is_some()
            || self.pointer_menu_dismissal.is_some()
            || !self.session.as_ref().is_some_and(|session| is_services_frame(&session.controls))
        {
            return false;
        }
        let find = self.service_tree_find.get_or_insert_with(|| tree_find::TreeFind::new(frame, window, cx));
        find.focus(window, cx);
        cx.notify();
        true
    }

    fn tree_find_is_current(&self, frame: Option<(u64, u64)>, input: EntityId, cx: &App) -> bool {
        self.control_frame_is_current(frame)
            && self.project_access_is_current(cx)
            && self.service_menu.is_none()
            && self.service_tree_find.as_ref().is_some_and(|find| find.id() == input)
    }

    fn navigate_services(
        &mut self,
        rendered: Option<(u64, u64)>,
        event: &KeyDownEvent,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if !self.focus.is_focused(window) {
            return;
        }
        if navigate_service_tab(event, window, cx) {
            return;
        }
        if !self.control_frame_is_current(rendered) {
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
        if tree_find::tree_find_shortcut(event)
            && !event.is_held
            && self.open_service_tree_find(self.session.as_ref().map(Session::control_frame), window, cx)
        {
            cx.stop_propagation();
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
        if let Some((visible, index, action)) =
            rendered_tree_navigation(rendered, Some(session.control_frame()), &session.controls, event)
        {
            cx.stop_propagation();
            self.tree_scroll.scroll_to_item(visible);
            self.dispatch_control(index, action, cx);
        }
    }

    fn service_node(
        &self,
        row: &ServiceRow,
        tree_focused: bool,
        found: bool,
        cx: &Context<Self>,
    ) -> AnyElement {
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
                    projected_control_id("service-expand", frame, 0, index),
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
            .id(service_tree_node_id(frame, index))
            .debug_selector(|| format!("service-node-{index}"))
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
                    .child(
                        div()
                            .min_w_0()
                            .when(found, |name| {
                                name.bg(cx.theme().colors().search_match_background)
                                    .debug_selector(|| format!("services-tree-found-{index}"))
                            })
                            .child(Label::new(title.clone()).truncate()),
                    ),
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
                } else if let Some(frame) = frame.filter(|_| this.control_frame_is_current(frame)) {
                    this.focus.focus(window, cx);
                    if matches!(event, ClickEvent::Keyboard(_)) {
                        this.dispatch_control(index, Some(false), cx);
                        return;
                    }
                    let selected = this.session.as_ref().is_some_and(|session| {
                        selected_service_menu_target(&session.controls)
                            .is_some_and(|(_, selected)| selected == index)
                    });
                    if let Some(activate) = service_row_click(
                        &mut this.service_row_click,
                        ServiceRowClick { frame, index },
                        selected,
                        event.click_count(),
                    ) {
                        this.dispatch_control(index, Some(activate), cx);
                    }
                }
            }))
            .into_any_element()
    }

    pub(super) fn services_view(
        &self,
        controls: &[Control],
        window: &mut Window,
        cx: &mut Context<Self>,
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
                toolbar::panel_button(
                    projected_control_id("close-services", frame, 0, 0),
                    IconName::Close,
                )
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
                toolbar::panel_button(
                    projected_control_id("service-action", frame, 0, index),
                    icon,
                )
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
        tools = tools.child(
            toolbar::panel_button("find-services-tree", IconName::MagnifyingGlass)
                .aria_label("Find in Services tree")
                .tooltip(|_, cx| Tooltip::simple(
                    if cfg!(target_os = "macos") { "Find in Services tree (⌘F)" }
                    else { "Find in Services tree (Ctrl+F)" },
                    cx,
                ))
                .tab_index(0isize)
                .disabled(self.busy || frame.is_none())
                .on_click(cx.listener(move |panel, _, window, cx| {
                    panel.open_service_tree_find(frame, window, cx);
                })),
        );
        let find = self.service_tree_find.as_ref().map(|find| {
            find.prepare(frame, controls, cx);
            let input = find.id();
            let panel = cx.weak_entity();
            let is_current = move |cx: &App| {
                panel.upgrade().is_some_and(|panel| panel.read(cx).tree_find_is_current(frame, input, cx))
            };
            let close = cx.weak_entity();
            let close = move |window: &mut Window, cx: &mut App| {
                close.upgrade().is_some_and(|panel| {
                    panel.update(cx, |panel, cx| {
                        if panel.closed || !panel.project_access_is_current(cx)
                            || panel.service_menu.is_some()
                            || !panel.service_tree_find.as_ref().is_some_and(|find| find.id() == input)
                        {
                            return false;
                        }
                        panel.service_tree_find = None;
                        panel.focus.focus(window, cx);
                        cx.notify();
                        true
                    })
                })
            };
            (find, is_current, close)
        });
        let mut nodes = v_flex()
            .when_some(find.as_ref(), |tree, (find, is_current, _)| {
                find.reveal(tree, self.tree_scroll.clone(), frame, is_current.clone())
            })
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
                Branch | Item => {
                    let found = row.index.is_some_and(|index| {
                        self.service_tree_find.as_ref().is_some_and(|find| find.highlights(frame, position, index))
                    });
                    nodes = nodes.child(self.service_node(row, tree_focused, found, cx));
                }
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
            .children(find.map(|(find, is_current, close)| {
                let enabled = !self.busy && frame.is_some() && self.project_access_is_current(cx);
                find.bar(enabled, is_current, close)
            }))
            .child(nodes);

        let mut tabs = h_flex()
            .id("service-tabs")
            .tab_group()
            .on_key_down(|event, window, cx| {
                navigate_service_tab(event, window, cx);
            })
            .flex_wrap()
            .gap_1()
            .px_2()
            .py_1();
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
        let tab_header = selected_tab.checked_sub(1).and_then(|tab| {
            body.clone()
                .filter(|(_, control)| matches!(control, Control::Tab(_)))
                .nth(tab)
                .map(|(index, _)| index)
        });
        let document_viewport = {
            let mut scrolls = self.service_document_scrolls.borrow_mut();
            if let Some(session) = self.session.as_ref() {
                scrolls.prepare(
                    session.control_frame().0,
                    selected_tab,
                    tab_header,
                    session.editor_tab_ids(),
                );
            }
            scrolls.active(selected_tab)
        };
        let documents = tab_header.map_or(0, |index| {
            controls[index + 1..]
                .iter()
                .take_while(|control| !matches!(control, Control::Tab(_)))
                .filter(|control| is_service_document(control))
                .count()
        });
        let document_focus = document_viewport.as_ref().and_then(|(_, viewport)| {
            if documents > 0 {
                viewport.show_document();
            }
            viewport.prepare_layout();
            if documents == 1 {
                Some(viewport.focus(cx))
            } else {
                viewport.park_document();
                None
            }
        });
        let detail_scroll = document_viewport
            .as_ref()
            .map_or_else(
                || self.service_detail_scroll.clone(),
                |(_, view)| view.scroll.clone(),
            );
        let owner = frame.map(|frame| RenderedWindowControl {
            frame,
            tab: selected_tab,
        });
        let panel = cx.weak_entity();
        let is_current_editor = move |cx: &App| {
            owner.is_some_and(|owner| {
                panel.upgrade().is_some_and(|panel| {
                    let panel = panel.read(cx);
                    panel.control_frame_is_current(Some(owner.frame))
                        && panel.tab == owner.tab
                        && panel.project_access_is_current(cx)
                })
            })
        };
        let keep_field_focus = self
            .text_fields
            .values()
            .any(|field| field.input.focus_handle(cx).contains_focused(window, cx));
        let detail_focus = service_detail_focus_scope(
            (frame, selected_tab),
            &self.focus,
            keep_field_focus
                || document_focus
                    .as_ref()
                    .is_some_and(|focus| focus.is_focused(window)),
            window,
            cx,
        );
        let mut detail = v_flex()
            .id("service-content")
            .track_focus(&detail_focus)
            .tab_group()
            .on_key_down(|event, window, cx| {
                navigate_service_tab(event, window, cx);
            })
            .track_scroll(&detail_scroll)
            .min_h_0()
            .flex_1()
            .p_3()
            .gap_2()
            .overflow_y_scroll();
        if let Some(error) = &self.error {
            detail = detail.child(
                service_failure_notice("services-action-error", error)
                    .debug_selector(|| "services-action-error".into()),
            );
        }
        for (index, name) in titles.iter().enumerate() {
            tabs = tabs.child(
                projected_window_button(
                    projected_control_id("service-tab", frame, index, index),
                    (*name).to_owned(),
                    !self.busy && frame.is_some(),
                )
                .style(if index == selected_tab {
                    ButtonStyle::Filled
                } else {
                    ButtonStyle::Subtle
                })
                .on_click(cx.listener(move |panel, _, _, cx| {
                    if panel.control_frame_is_current(frame) {
                        panel.set_tab(index);
                        cx.notify();
                    }
                })),
            );
        }
        let progress = self.render_task_progress(controls, frame, cx);
        let mut has_content = progress.is_some();
        #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
        let mut detail_child = usize::from(self.error.is_some()) + usize::from(progress.is_some());
        detail = detail.children(progress);
        let mut section = 0;
        let tables = self
            .session
            .as_ref()
            .map_or(self.pending_tables.as_slice(), Session::projected_tables);
        let mut body = body;
        while let Some((position, control)) = body.next() {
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
                        (frame, selected_tab),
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
                    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
                    {
                        detail_child += 1;
                    }
                    has_content = true;
                }
                continue;
            }
            if matches!(control, Control::ToolbarStart) {
                if let Some(members) = service_toolbar_members(&controls[position + 1..]) {
                    // Advance over the members and closing marker, retaining the original
                    // ordinals for tables and the command indices carried by the controls.
                    let _ = body.nth(members.len());
                    if !members.is_empty() {
                        detail = detail.child(service_detail_toolbar(
                            members,
                            (frame, selected_tab, position),
                            &detail_scroll,
                            |control, focus, cx| match control {
                                Control::Button {
                                    index,
                                    label,
                                    enabled,
                                } => service_toolbar_button(
                                    *index,
                                    label,
                                    *enabled && !self.busy,
                                    None,
                                    focus,
                                    Self::service_detail_click(*index, frame, selected_tab, cx),
                                    cx,
                                ),
                                Control::Toggle {
                                    index,
                                    label,
                                    enabled,
                                    checked,
                                    kind: ToggleKind::Button,
                                } => service_toolbar_button(
                                    *index,
                                    label,
                                    *enabled && !self.busy,
                                    Some(*checked),
                                    focus,
                                    Self::service_detail_click(*index, frame, selected_tab, cx),
                                    cx,
                                ),
                                Control::Toggle { .. } => {
                                    self.render_window_toggle(control, Some(focus), cx)
                                }
                                _ => unreachable!("Expected a Services toolbar action"),
                            },
                            window,
                            cx,
                        ));
                        #[cfg(all(
                            target_os = "macos",
                            debug_assertions,
                            feature = "islands-preview"
                        ))]
                        {
                            detail_child += 1;
                        }
                        has_content = true;
                    }
                }
                continue;
            }
            let element = match control {
                Control::Service(row) if row.role == Error => {
                    service_failure_notice(("services-provider-error", position), &row.label)
                        .into_any_element()
                }
                Control::Label(text) | Control::Item(text) if !text.is_empty() => {
                    // The legacy protocol also uses labels for read-only editor text.
                    // Keep the hard line breaks and columns in multiline editor labels.
                    let label = if selected_tab > 0 && is_service_document(control) {
                        let session = frame.map_or(0, |(session, _)| session);
                        let id = SharedString::from(format!(
                            "service-document-{session}-{selected_tab}-{position}"
                        ));
                        let document = if let Some((_, viewport)) =
                            document_viewport.as_ref().filter(|_| documents == 1)
                        {
                            viewport.searchable_document(id, text, is_current_editor.clone(), cx)
                        } else {
                            service_editor_document(id, text, cx)
                        };
                        let focus = document_focus.clone().or_else(|| {
                            frame.map(|frame| {
                                window
                                    .use_keyed_state(
                                        projected_control_id(
                                            "service-document-focus",
                                            Some(frame),
                                            selected_tab,
                                            position,
                                        ),
                                        cx,
                                        |_, cx| cx.focus_handle().tab_index(0).tab_stop(true),
                                    )
                                    .read(cx)
                                    .clone()
                            })
                        });
                        if let Some(focus) = focus {
                            service_document_navigation(
                                document,
                                focus,
                                detail_scroll.clone(),
                                document_viewport.as_ref().map(|(_, view)| view.clone()),
                                is_current_editor.clone(),
                                cx,
                            )
                            .into_any_element()
                        } else {
                            document.into_any_element()
                        }
                    } else {
                        Label::new(text.clone())
                            .color(Color::Muted)
                            .into_any_element()
                    };
                    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
                    let label =
                        super::live_qa::observe_label(label, text, frame, selected_tab, window, cx);
                    label
                }
                Control::Separator => Divider::horizontal().into_any_element(),
                Control::Button { index, .. } | Control::Toggle { index, .. } => {
                    let key =
                        projected_control_id("service-detail-focus", frame, selected_tab, *index);
                    let focus = window
                        .use_keyed_state(key, cx, |_, cx| {
                            cx.focus_handle().tab_index(0).tab_stop(true)
                        })
                        .read(cx)
                        .clone();
                    match control {
                        Control::Button { label, enabled, .. } => service_detail_button(
                            projected_control_id("service-detail", frame, selected_tab, *index),
                            label,
                            *enabled && !self.busy,
                            &focus,
                            Self::service_detail_click(*index, frame, selected_tab, cx),
                        )
                        .into_any_element(),
                        Control::Toggle { enabled, .. } => self.render_window_toggle(
                            control,
                            (*enabled && !self.busy).then_some(&focus),
                            cx,
                        ),
                        _ => unreachable!("Expected a Services detail action"),
                    }
                }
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
            #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
            let element = {
                let child = detail_child;
                detail_child += 1;
                super::live_qa::observe_detail_row(
                    element,
                    (frame, selected_tab, position, child),
                    window,
                    cx,
                )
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
        let can_find = !self.busy && frame.is_some() && self.project_access_is_current(cx);
        let find_bar = document_viewport
            .as_ref()
            .filter(|_| documents == 1)
            .and_then(|(id, viewport)| {
                viewport.find_bar(
                    format!("{id}-find").into(),
                    can_find,
                    is_current_editor.clone(),
                )
            });
        let find_key = document_viewport
            .as_ref()
            .filter(|_| documents == 1)
            .map(|(_, viewport)| (viewport.clone(), is_current_editor.clone()));
        let info = v_flex()
            .when_some(find_key, |info, (viewport, is_current)| {
                info.on_key_down(move |event, window, cx| {
                    viewport.find_key(event, window, cx, &is_current);
                })
            })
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
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .child(Label::new(heading).weight(FontWeight::MEDIUM).truncate()),
                    )
                    .when_some(
                        document_viewport.filter(|(_, view)| view.pinned.get().is_some()),
                        |strip, (id, viewport)| {
                            strip
                                .when(documents == 1, |strip| {
                                    strip.child(service_document_wrap(
                                        format!("{id}-wrap"),
                                        viewport.clone(),
                                        can_find,
                                        is_current_editor.clone(),
                                    ))
                                    .child(viewport.copy_selection_button(
                                        format!("{id}-copy"),
                                        can_find,
                                        is_current_editor.clone(),
                                    ))
                                })
                                .child(service_document_pin(
                                    id,
                                    viewport,
                                    can_find,
                                    is_current_editor,
                                ))
                        },
                    ),
            )
            .children(self.render_window_url(controls, cx))
            .when(titles.len() > 1, |pane| pane.child(tabs))
            .children(find_bar)
            .child(if !has_content && self.error.is_none() {
                detail.items_center().justify_center()
            } else {
                detail
            });
        let panel = cx.weak_entity();
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .on_key_down(cx.listener(move |panel, event, window, cx| {
                panel.navigate_services(frame, event, window, cx);
            }))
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
mod interaction_tests;

#[cfg(test)]
mod menu_pointer_tests;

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
        use super::{
            ProjectedTable, TableAction, TableSort, render_service_table, service_table_cell,
        };
        use crate::tool_window::RenderedWindowControl;
        use gpui::{Element as _, Role, Size, TextRun, VisualTestContext, accesskit};
        use potpourri::bridge::windows::{ProjectedColumn, ProjectedRow};
        use std::{cell::RefCell, time::Duration};

        const BLUE: &str = "checkout-worker-reconciliation-canary-production-us-east-blue";
        const GREEN: &str = "checkout-worker-reconciliation-canary-production-us-east-green";
        const NAMESPACE: &str = "checkout-platform-production-reconciliation-us-east";
        const STATUS: &str = "Running";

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
                            label: "Namespace".into(),
                            sortable: false,
                            sort: TableSort::Unsorted,
                        },
                        ProjectedColumn {
                            label: "Status".into(),
                            sortable: false,
                            sort: TableSort::Unsorted,
                        },
                    ],
                    rows: vec![
                        ProjectedRow {
                            cells: vec![BLUE.into(), NAMESPACE.into(), STATUS.into()],
                            selected: true,
                            control: Some(0),
                        },
                        ProjectedRow {
                            cells: vec![GREEN.into(), NAMESPACE.into(), "Ready".into()],
                            selected: false,
                            control: None,
                        },
                        ProjectedRow {
                            cells: vec!["a | b".into(), "🧪".into(), "Ready".into()],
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
                    (Some(origin.frame), origin.tab),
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
                let third = bounds("service-table-column-2");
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
                        [
                            "service-table-cell-0-0",
                            "service-table-cell-1-0",
                            "service-table-cell-2-0",
                        ],
                    ),
                    (
                        1,
                        second,
                        [
                            "service-table-cell-0-1",
                            "service-table-cell-1-1",
                            "service-table-cell-2-1",
                        ],
                    ),
                    (
                        2,
                        third,
                        [
                            "service-table-cell-0-2",
                            "service-table-cell-1-2",
                            "service-table-cell-2-2",
                        ],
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
                let blue_cell = bounds("service-table-cell-0-0");
                let green_cell = bounds("service-table-cell-1-0");
                let namespace = bounds("service-table-cell-0-1");
                let status = bounds("service-table-cell-0-2");
                let mut measure = |text: &'static str| {
                    cx.update(|window, cx| {
                        window
                            .text_system()
                            .shape_line(
                                text.into(),
                                rendered.rem_size,
                                &[TextRun {
                                    len: text.len(),
                                    font: theme::theme_settings(cx).ui_font(cx).clone(),
                                    ..Default::default()
                                }],
                                None,
                            )
                            .width()
                    })
                };
                for (value, cell) in [
                    (BLUE, blue_cell),
                    (GREEN, green_cell),
                    (NAMESPACE, namespace),
                ] {
                    assert!(
                        measure(value) > cell.size.width,
                        "{phase}: {value:?} must overflow"
                    );
                }
                assert!(
                    measure(STATUS) <= status.size.width
                        && namespace.right() < status.left()
                        && status.right() <= table.right(),
                    "{phase}: the long values leave no room for the status"
                );

                for (column, value) in [
                    (0, BLUE),
                    (0, GREEN),
                    (1, NAMESPACE),
                    (2, STATUS),
                    (0, "a | b"),
                    (1, "🧪"),
                ] {
                    let cell = service_table_cell(column, value);
                    assert_eq!(cell.a11y_role(), Some(Role::Cell));
                    let mut node = accesskit::Node::new(Role::Cell);
                    cell.write_a11y_info(&mut node);
                    assert_eq!(node.label(), Some(value), "{phase}: incomplete cell name");
                }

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

                for cell in [blue_cell, green_cell] {
                    cx.simulate_mouse_move(cell.center(), None, Modifiers::none());
                    cx.run_until_parked();
                    // Move within the cell after GPUI has installed the hover hitbox.
                    cx.simulate_mouse_move(
                        cell.center() + point(px(1.), px(0.)),
                        None,
                        Modifiers::none(),
                    );
                    cx.run_until_parked();
                    cx.executor().advance_clock(Duration::from_millis(600));
                    cx.run_until_parked();
                    let tooltip = cx
                        .debug_bounds("tooltip-header")
                        .unwrap_or_else(|| panic!("{phase}: the long name has no tooltip"));
                    assert!(
                        tooltip.left() >= px(0.)
                            && tooltip.right() <= viewport.width
                            && tooltip.size.height > rendered.rem_size,
                        "{phase}: the long-name tooltip must wrap inside the viewport"
                    );
                    cx.simulate_mouse_move(
                        point(px(1.), viewport.height - px(2.)),
                        None,
                        Modifiers::none(),
                    );
                    cx.run_until_parked();
                    assert!(cx.debug_bounds("tooltip-header").is_none());
                }
                assert_eq!(
                    actions.borrow().len(),
                    2,
                    "{phase}: reading the tooltip must not dispatch an action"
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
    fn read_only_service_document_keeps_columns_scrollable_in_a_narrow_pane(
        cx: &mut TestAppContext,
    ) {
        use super::service_editor_document;
        use gpui::ScrollHandle;

        struct Fixture {
            scroll: ScrollHandle,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                let text = format!("Name: sample\n  Column: {}  End: ready", "x".repeat(120));
                v_flex()
                    .w(px(180.))
                    .child(
                        service_editor_document("document", &text, cx).track_scroll(&self.scroll),
                    )
                    .child(Label::new("Close sample"))
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let scroll = ScrollHandle::new();
        let (_, cx) = cx.add_window_view(|_, _| Fixture {
            scroll: scroll.clone(),
        });
        cx.run_until_parked();
        let end = scroll.max_offset();
        assert!(
            end.x > px(100.),
            "the tail of a wide line must be reachable"
        );
        assert_eq!(
            end.y,
            px(0.),
            "the document must grow to fit its hard lines"
        );
    }

    #[gpui::test]
    fn standalone_service_detail_close_is_keyboard_reachable(cx: &mut TestAppContext) {
        use super::{navigate_service_tab, service_detail_button};

        struct Fixture {
            start: FocusHandle,
            disabled: FocusHandle,
            close: FocusHandle,
            calls: Rc<Cell<usize>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                let calls = self.calls.clone();
                v_flex()
                    .size_full()
                    .tab_group()
                    .on_key_down(|event, window, cx| {
                        navigate_service_tab(event, window, cx);
                    })
                    .child(div().id("start").track_focus(&self.start))
                    .child(service_detail_button(
                        ("service-detail", 4),
                        "Close inspection",
                        false,
                        &self.disabled,
                        |_, _, _| panic!("The disabled close action received input"),
                    ))
                    .child(service_detail_button(
                        ("service-detail", 9),
                        "Close inspection",
                        true,
                        &self.close,
                        move |_, _, _| calls.set(calls.get() + 1),
                    ))
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|_, cx| Fixture {
            start: cx.focus_handle().tab_index(0).tab_stop(true),
            disabled: cx.focus_handle().tab_index(0).tab_stop(true),
            close: cx.focus_handle().tab_index(0).tab_stop(true),
            calls: Rc::new(Cell::new(0)),
        });
        let (start, close, calls) = fixture.read_with(cx, |fixture, _| {
            (
                fixture.start.clone(),
                fixture.close.clone(),
                fixture.calls.clone(),
            )
        });
        cx.update(|window, cx| {
            window.activate_window();
            start.focus(window, cx);
        });
        cx.run_until_parked();
        cx.simulate_keystrokes("tab");
        cx.update(|window, _| assert!(close.is_focused(window)));
        cx.simulate_keystrokes("enter");
        assert_eq!(calls.get(), 0, "activation occurs on key release");
        cx.simulate_event(gpui::KeyUpEvent {
            keystroke: Keystroke::parse("enter").unwrap(),
        });
        assert_eq!(calls.get(), 1);
    }

    #[gpui::test]
    fn native_menu_opens_the_read_only_document_and_its_close_retires_it(cx: &mut TestAppContext) {
        use super::service_editor_document;
        use gpui::ScrollHandle;

        const OPEN: u32 = 17;

        struct Fixture {
            menu: Entity<ContextMenu>,
            commands: Rc<Cell<Option<u32>>>,
            document: Option<String>,
            scroll: ScrollHandle,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                v_flex()
                    .w(px(180.))
                    .child(v_flex().h(px(100.)).overflow_hidden().when_some(
                        self.document.as_deref(),
                        |pane, text| {
                            pane.child(
                                service_editor_document("document", text, cx)
                                    .track_scroll(&self.scroll)
                                    .debug_selector(|| "services-review-document".into()),
                            )
                        },
                    ))
                    .when(self.commands.get().is_none(), |root| {
                        root.child(self.menu.clone())
                    })
                    .when(self.document.is_some(), |root| {
                        root.child(
                            Button::new("close-document", "Close sample")
                                .debug_selector(|| "services-review-close".into())
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.document = None;
                                    cx.notify();
                                })),
                        )
                    })
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (fixture, cx) = cx.add_window_view(|window, cx| {
            let weak = cx.weak_entity();
            let commands = Rc::new(Cell::new(None));
            let invoke: Rc<dyn Fn(u32, &mut Window, &mut App)> = Rc::new({
                let commands = commands.clone();
                move |id, _, cx| {
                    commands.set(Some(id));
                    weak.update(cx, |fixture: &mut Fixture, cx| {
                        if id == OPEN {
                            fixture.document = Some(format!(
                                "Name: sample\n  Column: {}  End: ready",
                                "x".repeat(120),
                            ));
                        }
                        cx.notify();
                    })
                    .ok();
                }
            });
            let menu = ContextMenu::build(window, cx, move |menu, _, _| {
                append_menu_entries(
                    menu,
                    &[
                        ServiceMenuEntry::Action {
                            id: 8,
                            label: "Describe Resource".into(),
                            enabled: false,
                            checked: None,
                        },
                        ServiceMenuEntry::Action {
                            id: OPEN,
                            label: "Describe Resource".into(),
                            enabled: true,
                            checked: None,
                        },
                    ],
                    &Rc::new(Default::default()),
                    &invoke,
                )
            });
            Fixture {
                menu,
                commands,
                document: None,
                scroll: ScrollHandle::new(),
            }
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("services-review-document").is_none());
        let menu = fixture.read_with(cx, |fixture, _| fixture.menu.clone());
        menu.update_in(cx, |menu, window, cx| {
            menu.select_first(&menu::SelectFirst, window, cx);
            menu.confirm(&menu::Confirm, window, cx);
        });
        cx.run_until_parked();

        let (command, scroll) = fixture.read_with(cx, |fixture, _| {
            (fixture.commands.get(), fixture.scroll.clone())
        });
        assert_eq!(command, Some(OPEN));
        let document = cx
            .debug_bounds("services-review-document")
            .expect("the opened document");
        assert!(
            scroll.max_offset().x > px(100.),
            "the tail of a wide line must be reachable"
        );
        assert_eq!(
            scroll.max_offset().y,
            px(0.),
            "the document must grow to fit its hard lines"
        );
        fixture.update(cx, |fixture, cx| {
            fixture.document = Some("Name: sample\n  Column: x".into());
            cx.notify();
        });
        cx.run_until_parked();
        let short = cx
            .debug_bounds("services-review-document")
            .expect("the shortened document");
        assert_eq!(
            document.size.height, short.size.height,
            "wide text reflowed"
        );

        let close = cx
            .debug_bounds("services-review-close")
            .expect("the editor close button");
        cx.simulate_click(close.center(), Modifiers::none());
        cx.run_until_parked();
        assert!(cx.debug_bounds("services-review-document").is_none());
        assert!(cx.debug_bounds("services-review-close").is_none());
    }

    #[gpui::test]
    fn marked_services_detail_toolbar_wraps_and_keeps_data_visible_at_both_zooms(
        cx: &mut TestAppContext,
    ) {
        use super::{
            ProjectedTable, TableSort, ToggleKind, render_service_table, service_detail_toolbar,
            service_toolbar_button, service_toolbar_members,
        };
        use potpourri::bridge::windows::{ProjectedColumn, ProjectedRow};
        use std::cell::RefCell;

        struct Fixture {
            activations: Rc<RefCell<Vec<usize>>>,
            scroll: gpui::ScrollHandle,
        }

        impl Render for Fixture {
            fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                theme_settings::setup_ui_font(window, cx);
                let controls = [
                    Control::ToolbarStart,
                    Control::Button {
                        index: 4,
                        label: "Restart".into(),
                        enabled: true,
                    },
                    Control::Button {
                        index: 7,
                        label: "Pause".into(),
                        enabled: false,
                    },
                    Control::Separator,
                    Control::Toggle {
                        index: 11,
                        label: "Follow Output".into(),
                        checked: true,
                        enabled: true,
                        kind: ToggleKind::Button,
                    },
                    Control::Button {
                        index: 14,
                        label: concat!(
                            "Download the complete log and open the matching resource ",
                            "description in the local preview without closing this panel",
                        )
                        .into(),
                        enabled: true,
                    },
                    Control::ToolbarEnd,
                    Control::Button {
                        index: 20,
                        label: "Apply Form".into(),
                        enabled: true,
                    },
                ];
                let members = service_toolbar_members(&controls[1..]).expect("marked toolbar");
                assert!(service_toolbar_members(&controls[1..5]).is_none());
                assert_eq!(members.len(), 5);
                let Control::Button { index, label, .. } = &controls[members.len() + 2] else {
                    panic!("expected the form action after the toolbar");
                };
                let form_index = *index;
                let form_activations = self.activations.clone();
                let table = ProjectedTable {
                    token: 9,
                    controls: 9..11,
                    columns: vec![ProjectedColumn {
                        label: "Name".into(),
                        sortable: false,
                        sort: TableSort::Unsorted,
                    }],
                    rows: vec![ProjectedRow {
                        cells: vec!["First service property".into()],
                        selected: false,
                        control: None,
                    }],
                };
                v_flex().size_full().child(service_strip(cx)).child(
                    v_flex()
                        .id("services-toolbar-fixture-content")
                        .tab_group()
                        .track_scroll(&self.scroll)
                        .min_h_0()
                        .flex_1()
                        .overflow_y_scroll()
                        .p_3()
                        .gap_2()
                        .debug_selector(|| "services-toolbar-fixture-content".into())
                        .child(service_detail_toolbar(
                            members,
                            (None, 0, 0),
                            &self.scroll,
                            |control, focus, cx| {
                                let (index, label, enabled, pressed) = match control {
                                    Control::Button {
                                        index,
                                        label,
                                        enabled,
                                    } => (*index, label, *enabled, None),
                                    Control::Toggle {
                                        index,
                                        label,
                                        enabled,
                                        checked,
                                        kind: ToggleKind::Button,
                                    } => (*index, label, *enabled, Some(*checked)),
                                    _ => unreachable!("unexpected fixture action"),
                                };
                                let activations = self.activations.clone();
                                service_toolbar_button(
                                    index,
                                    label,
                                    enabled,
                                    pressed,
                                    focus,
                                    move |_, _, _| activations.borrow_mut().push(index),
                                    cx,
                                )
                            },
                            window,
                            cx,
                        ))
                        .child(
                            div()
                                .debug_selector(|| "services-toolbar-fixture-form".into())
                                .child(
                                    Button::new(("service-detail", form_index), label.clone())
                                        .full_width()
                                        .on_click(move |_, _, _| {
                                            form_activations.borrow_mut().push(form_index);
                                        }),
                                ),
                        )
                        .child(render_service_table(
                            &table,
                            (None, 0),
                            false,
                            |_, _| {},
                            |element, _, _| element,
                            window,
                            cx,
                        )),
                )
            }
        }

        let registry = cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            cx.bind_keys([
                gpui::KeyBinding::new("tab", menu::SelectNext, None),
                gpui::KeyBinding::new("shift-tab", menu::SelectPrevious, None),
            ]);
            let registry = theme::ThemeRegistry::global(cx);
            theme_settings::load_user_theme(
                &registry,
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            registry
        });
        let activations = Rc::new(RefCell::new(Vec::new()));
        let scroll = gpui::ScrollHandle::new();
        let (_, cx) = cx.add_window_view(|_, _| Fixture {
            activations: activations.clone(),
            scroll: scroll.clone(),
        });
        for theme_name in ["Islands Light", "Islands Dark"] {
            let theme = registry.get(theme_name).expect("fixture theme");
            for (rem, min_height) in [(13., 24.), (19.5, 36.)] {
                let phase = format!("{theme_name}, rem {rem}, 420×420");
                cx.simulate_resize(size(px(420.), px(420.)));
                cx.update(|window, cx| {
                    theme::GlobalTheme::update_theme(cx, theme.clone());
                    theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                    window.refresh();
                });
                cx.run_until_parked();
                let mut bounds = |selector| {
                    cx.debug_bounds(selector)
                        .unwrap_or_else(|| panic!("{phase}: missing {selector}"))
                };
                let toolbar = bounds("services-detail-actions");
                let restart = bounds("services-detail-action-4");
                let pause = bounds("services-detail-action-7");
                let divider = bounds("services-detail-action-divider");
                let toggle = bounds("services-detail-action-11");
                let long = bounds("services-detail-action-14");
                let long_label = bounds("services-detail-action-14-label");
                let form = bounds("services-toolbar-fixture-form");
                let content = bounds("services-toolbar-fixture-content");
                let first_row = bounds("service-table-row-0");
                let tolerance = px(0.5);
                assert!(
                    restart.right() <= pause.left()
                        && (restart.center().y - pause.center().y).abs() <= tolerance
                        && pause.right() <= divider.left()
                        && divider.right() <= toggle.left()
                        && (divider.center().y - toggle.center().y).abs() <= tolerance,
                    "{phase}: first actions not aligned: {restart:?}, {pause:?}, {divider:?}, {toggle:?}",
                );
                assert_eq!(divider.size.width, px(1.), "{phase}: group separator");
                assert!(
                    (restart.size.height - px(min_height)).abs() <= tolerance
                        && long.top() >= restart.bottom()
                        && long_label.size.height > px(min_height)
                        && long_label.left() >= long.left()
                        && long_label.right() <= long.right() + tolerance
                        && long_label.bottom() <= long.bottom() + tolerance
                        && long.right() <= toolbar.right() + tolerance,
                    "{phase}: wrapped action is clipped or misaligned: {long:?}, {long_label:?}, {toolbar:?}",
                );
                assert!(
                    toolbar.bottom() <= form.top()
                        && form.bottom() <= first_row.top()
                        && first_row.bottom() <= content.bottom(),
                    "{phase}: form or first data row outside the visible detail: {toolbar:?}, {form:?}, {first_row:?}, {content:?}",
                );

                activations.borrow_mut().clear();
                cx.simulate_click(restart.center(), Modifiers::none());
                cx.simulate_click(pause.center(), Modifiers::none());
                cx.simulate_click(toggle.center(), Modifiers::none());
                cx.simulate_click(form.center(), Modifiers::none());
                assert_eq!(*activations.borrow(), [4, 11, 20], "{phase}: mouse routing");

                activations.borrow_mut().clear();
                cx.update(|window, cx| {
                    window.blur(cx);
                    window.draw(cx).clear(cx);
                    window.focus_next(cx);
                });
                for key in ["space", "enter"] {
                    cx.simulate_keystrokes(key);
                    cx.simulate_event(gpui::KeyUpEvent {
                        keystroke: Keystroke::parse(key).unwrap(),
                    });
                    cx.update(|window, cx| window.focus_next(cx));
                }
                assert_eq!(*activations.borrow(), [4, 11], "{phase}: keyboard routing");
                cx.run_until_parked();

                // Keep enough height to reveal the wrapped action in full.
                let short_height = content.top() + long.size.height + px(6.);
                assert!(
                    long.bottom() > short_height,
                    "{phase}: fixture must clip the wrapped row"
                );
                cx.simulate_resize(size(px(420.), short_height));
                cx.run_until_parked();
                let visible = |cx: &mut gpui::VisualTestContext, selector| {
                    let bounds = cx.debug_bounds(selector).expect("focused toolbar action");
                    let viewport = scroll.bounds();
                    assert!(
                        bounds.top() >= viewport.top() - tolerance
                            && bounds.bottom() <= viewport.bottom() + tolerance,
                        "{phase}: {selector} {bounds:?} is clipped by {viewport:?}",
                    );
                };
                visible(cx, "services-detail-action-14");
                assert!(
                    scroll.offset().y < px(0.),
                    "{phase}: toolbar did not scroll"
                );
                cx.simulate_keystrokes("shift-tab");
                cx.run_until_parked();
                visible(cx, "services-detail-action-11");
                cx.simulate_keystrokes("tab");
                cx.run_until_parked();
                visible(cx, "services-detail-action-14");
                cx.simulate_keystrokes("enter");
                cx.simulate_event(gpui::KeyUpEvent {
                    keystroke: Keystroke::parse("enter").unwrap(),
                });
                assert_eq!(
                    *activations.borrow(),
                    [4, 11, 14],
                    "{phase}: wrapped action"
                );
                cx.update(|window, cx| window.blur(cx));
                scroll.set_offset(point(px(0.), px(0.)));
            }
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
    async fn retired_service_popup_restores_tree_focus_without_selecting_its_namesake(
        cx: &mut TestAppContext,
    ) {
        use super::super::{PluginPanel, tests::test_panel};
        use super::OpenServiceMenu;
        use project::{Project, trusted_worktrees};
        use std::path::Path;
        use util::path;

        struct Fixture(Entity<PluginPanel>);

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                v_flex().size_full().child(self.0.clone())
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        let root = Path::new(path!("/workspace"));
        fs.insert_tree(root, serde_json::json!({"fixture.txt": ""})).await;
        let project = Project::test(fs, [root], cx).await;
        let panel = cx.update(|cx| test_panel(project, cx));
        let hosted = panel.clone();
        let (_, cx) = cx.add_window_view(move |_, _| Fixture(hosted));
        let (tree_focus, menu_focus) = cx.update(|window, cx| {
            window.activate_window();
            let invoke: Rc<dyn Fn(u32, &mut Window, &mut App)> = Rc::new(|_, _, _| {});
            let popup = ContextMenu::build(window, cx, |menu, _, _| {
                append_menu_entries(
                    menu,
                    &[ServiceMenuEntry::Action {
                        id: 1,
                        label: "Inspect before refresh".into(),
                        enabled: true,
                        checked: None,
                    }],
                    &Rc::new(Default::default()),
                    &invoke,
                )
            });
            let menu_focus = popup.focus_handle(cx);
            let tree_focus = panel.update(cx, |panel, cx| {
                panel.pending = vec![
                    row(ServiceRole::Item, Some(4), true),
                    row(ServiceRole::Item, Some(8), false),
                    row(ServiceRole::Details, None, false),
                ];
                panel.service_menu = Some(OpenServiceMenu {
                    frame: (1, 2),
                    token: 17,
                    position: Some(point(px(12.), px(24.))),
                    popup,
                });
                cx.notify();
                panel.focus.clone()
            });
            (tree_focus, menu_focus)
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("MENU_ITEM-Inspect before refresh").is_some());
        cx.update(|window, cx| menu_focus.focus(window, cx));
        cx.run_until_parked();
        cx.update(|window, _| assert!(menu_focus.is_focused(window)));

        panel.update(cx, |panel, cx| {
            assert_eq!(selected_service_menu_target(&panel.pending), Some((0, 4)));
            panel.dismiss_service_menu();
            panel.pending = vec![
                row(ServiceRole::Item, Some(8), false),
                row(ServiceRole::Details, None, false),
            ];
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, _| {
            assert!(tree_focus.is_focused(window));
            assert!(!menu_focus.is_focused(window));
        });
        assert!(cx.debug_bounds("MENU_ITEM-Inspect before refresh").is_none());
        panel.read_with(cx, |panel, _| {
            assert_eq!(selected_service_menu_target(&panel.pending), None);
            assert!(panel.service_menu.is_none() && panel.dismissed_service_menu.is_none());
        });

        panel.update(cx, |panel, cx| {
            panel.pending.insert(0, row(ServiceRole::Item, Some(13), true));
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(tree_focus.is_focused(window)));
        panel.read_with(cx, |panel, _| {
            assert_eq!(selected_service_menu_target(&panel.pending), Some((0, 13)));
            assert!(panel.service_menu.is_none());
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
