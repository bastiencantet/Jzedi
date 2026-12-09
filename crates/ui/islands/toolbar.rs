use gpui::{AnyElement, App, Hsla, IntoElement, Pixels, Rems, Styled, px};
use theme::ActiveTheme;

use super::tokens::scaled;
use super::tokens::{COMPACT_HEIGHT, CONTROL_HEIGHT, ICON_SIZE, SPACING_SM};
use crate::DynamicSpacing;

pub const BUTTON_ICON_SIZE: Pixels = px(ICON_SIZE);
pub const BUTTON_GAP: Pixels = px(SPACING_SM);

pub struct ToolbarStyle {
    pub background: Hsla,
    pub separator: Hsla,
    pub row_height: Rems,
    pub horizontal_padding: Rems,
    pub vertical_padding: Rems,
    pub group_gap: Rems,
}

pub fn style(cx: &App) -> ToolbarStyle {
    let colors = cx.theme().colors();
    ToolbarStyle {
        background: colors.toolbar_background,
        separator: colors.border_variant,
        row_height: scaled(CONTROL_HEIGHT),
        horizontal_padding: DynamicSpacing::Base08.rems(cx),
        vertical_padding: DynamicSpacing::Base04.rems(cx),
        group_gap: DynamicSpacing::Base06.rems(cx),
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
        .size(BUTTON_ICON_SIZE)
        .flex_none()
        .into_any_element()
}
