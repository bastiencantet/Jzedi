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
    let label = label.into();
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
        .hover(|style| style.bg(colors.ghost_element_hover))
        .cursor_pointer()
        .child(Label::new(label).single_line())
        .when(selected, |tab| {
            tab.child(
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .h(scaled(3.))
                    .rounded(scaled(2.))
                    .bg(colors.border_focused)
                    .debug_selector(|| "popup-selected-tab-marker".into()),
            )
        })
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
