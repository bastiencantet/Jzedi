use super::input::InputFieldStyle;
use super::tokens::{
    COMPACT_HEIGHT, RADIUS_CONTROL, RADIUS_PANEL, SPACING_MD, SPACING_SM, SPACING_XS, scaled,
};
use crate::{ListItem, prelude::*};
use gpui::{Role, Stateful};

pub const MENU_MIN_WIDTH: Pixels = px(200.);
pub const ICON_LABEL_GAP: Rems = scaled(SPACING_SM + SPACING_XS);
pub const SURFACE_GAP: Rems = scaled(SPACING_SM);
pub const ASIDE_PADDING: Rems = scaled(SPACING_MD);
pub const VERTICAL_INSET: f32 = SPACING_SM;

pub fn result_row(id: impl Into<ElementId>) -> ListItem {
    ListItem::new(id).inset(true).height(scaled(COMPACT_HEIGHT))
}

pub fn scope_tab(
    id: impl Into<ElementId>,
    label: impl Into<SharedString>,
    selected: bool,
    cx: &App,
) -> Stateful<Div> {
    render_scope_tab(id, label.into(), selected, None, cx)
}

/// Scope tabs with the filled selection of the Islands popup header.
/// The ordinary underline remains available for themes without the paired colors.
pub fn scope_tab_with_selected_surface(
    id: impl Into<ElementId>,
    label: impl Into<SharedString>,
    selected: bool,
    cx: &App,
) -> Stateful<Div> {
    let colors = cx.theme().colors();
    let surface = colors
        .tab_scope_selected_background
        .zip(colors.tab_scope_selected_border);
    render_scope_tab(id, label.into(), selected, surface, cx)
}

fn render_scope_tab(
    id: impl Into<ElementId>,
    label: SharedString,
    selected: bool,
    surface: Option<(gpui::Hsla, gpui::Hsla)>,
    cx: &App,
) -> Stateful<Div> {
    let colors = cx.theme().colors();
    h_flex()
        .id(id)
        .role(Role::Tab)
        .aria_label(label.clone())
        .aria_selected(selected)
        .relative()
        .flex_none()
        .min_h(scaled(40.))
        .px(scaled(12.))
        .when(!selected || surface.is_none(), |tab| {
            tab.hover(|style| style.bg(colors.ghost_element_hover))
        })
        .cursor_pointer()
        .when(selected, |tab| {
            let marker = div()
                .absolute()
                .left_0()
                .right_0()
                .bottom_0()
                .debug_selector(|| "popup-selected-tab-marker".into());
            tab.child(match surface {
                Some((fill, outline)) => marker.top_0().child(
                    div()
                        .absolute()
                        .left(scaled(SPACING_SM))
                        .right(scaled(SPACING_SM))
                        .top(scaled(RADIUS_CONTROL))
                        .bottom(scaled(RADIUS_CONTROL))
                        .rounded(scaled(RADIUS_CONTROL))
                        .border_1()
                        .border_color(outline)
                        .bg(fill)
                        .debug_selector(|| "popup-selected-tab-surface".into()),
                ),
                None => marker
                    .h(scaled(3.))
                    .rounded(scaled(2.))
                    .bg(colors.border_focused),
            })
        })
        .child(Label::new(label).single_line())
}

pub fn search_field(focused: bool, cx: &App) -> Div {
    InputFieldStyle::new(focused, false, cx)
        .container()
        .gap(scaled(SPACING_MD))
        .child(
            Icon::new(IconName::MagnifyingGlass)
                .size(IconSize::Small)
                .color(Color::Muted),
        )
}

pub fn footer(cx: &App) -> Div {
    h_flex()
        .w_full()
        .px(scaled(SPACING_MD))
        .py(scaled(SPACING_SM))
        .gap(scaled(SPACING_SM))
        .flex_wrap()
        .border_t_1()
        .border_color(cx.theme().colors().border_variant)
}

pub fn surface<E: Styled>(element: E, cx: &App) -> E {
    element.elevation_2(cx).rounded(scaled(RADIUS_PANEL))
}

pub fn notification_surface<E: Styled>(element: E, cx: &App) -> E {
    element.elevation_2(cx).rounded(scaled(RADIUS_CONTROL))
}
