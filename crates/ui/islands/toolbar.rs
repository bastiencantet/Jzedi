use gpui::{AnyElement, App, Div, ElementId, Hsla, IntoElement, Rems, Styled, div, px};
use theme::ActiveTheme;

use super::tokens::scaled;
use super::tokens::{BORDER_WIDTH, COMPACT_HEIGHT, ICON_SIZE, SPACING_XS};
use crate::{
    ButtonCommon, ButtonLike, ButtonSize, DynamicSpacing, FixedWidth, IconButton, IconButtonShape,
    IconName, IconSize,
};

pub const MAIN_BUTTON_SIZE: Rems = scaled(30.);

pub fn icon_size() -> Rems {
    scaled(ICON_SIZE)
}

pub fn button_gap() -> Rems {
    scaled(SPACING_XS)
}

pub fn icon_button(id: impl Into<ElementId>) -> ButtonLike {
    ButtonLike::new(id)
        .size(ButtonSize::Default)
        .width(scaled(COMPACT_HEIGHT))
}

pub fn main_icon_button(id: impl Into<ElementId>) -> ButtonLike {
    let button = icon_button(id);
    if cfg!(target_os = "macos") {
        button
            .width(MAIN_BUTTON_SIZE)
            .height(MAIN_BUTTON_SIZE.into())
    } else {
        button
    }
}

pub fn panel_button(id: impl Into<ElementId>, icon: IconName) -> IconButton {
    IconButton::new(id, icon)
        .shape(IconButtonShape::Wide)
        .icon_size(IconSize::Custom(icon_size()))
        .size(ButtonSize::Default)
        .width(scaled(COMPACT_HEIGHT))
}

pub fn rail_button(id: impl Into<ElementId>, icon: IconName) -> IconButton {
    panel_button(id, icon)
        .width(MAIN_BUTTON_SIZE)
        .height(MAIN_BUTTON_SIZE)
}

pub struct ToolbarStyle {
    pub background: Hsla,
    pub separator: Hsla,
    pub row_height: Rems,
    pub horizontal_padding: Rems,
    pub vertical_padding: Rems,
    pub group_gap: Rems,
}

impl ToolbarStyle {
    pub fn group_separator(&self) -> Div {
        div()
            .flex_none()
            .mx(button_gap())
            .w(px(BORDER_WIDTH))
            .h(icon_size())
            .bg(self.separator)
    }
}

pub fn style(cx: &App) -> ToolbarStyle {
    let colors = cx.theme().colors();
    ToolbarStyle {
        background: colors.toolbar_background,
        separator: colors.border_variant,
        row_height: scaled(COMPACT_HEIGHT),
        horizontal_padding: DynamicSpacing::Base08.rems(cx),
        vertical_padding: DynamicSpacing::Base02.rems(cx),
        group_gap: DynamicSpacing::Base04.rems(cx),
    }
}

pub fn footer_min_height() -> Rems {
    scaled(COMPACT_HEIGHT)
}

pub fn icon(name: &str, folder: &str, cx: &App) -> AnyElement {
    let suffix = if cx.theme().appearance().is_light() {
        ""
    } else {
        "_dark"
    };
    gpui::img(format!("icons/{folder}/{name}{suffix}.svg"))
        .size(icon_size())
        .flex_none()
        .into_any_element()
}
