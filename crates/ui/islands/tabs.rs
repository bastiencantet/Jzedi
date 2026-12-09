use gpui::{App, Hsla, Pixels, px};
use theme::ActiveTheme;

use super::tokens::{BORDER_WIDTH, ICON_SIZE, RADIUS_CONTROL, SPACING_MD, SPACING_SM, SPACING_XS};
use crate::DynamicSpacing;

pub const START_SLOT: Pixels = px(ICON_SIZE - SPACING_SM);
pub const END_SLOT: Pixels = px(ICON_SIZE - SPACING_XS);
pub const TAB_INSET: Pixels = px(SPACING_XS);
pub const TAB_RADIUS: Pixels = px(RADIUS_CONTROL);

pub fn strip_height(cx: &App) -> Pixels {
    DynamicSpacing::Base32.px(cx)
}

pub fn content_height(cx: &App, editor_style: bool) -> Pixels {
    let inset = if editor_style {
        SPACING_MD
    } else {
        BORDER_WIDTH
    };
    strip_height(cx) - px(inset)
}

pub struct TabColors {
    pub label: Hsla,
    pub background: Hsla,
    pub border: Hsla,
    pub hover: Hsla,
}

pub fn colors(cx: &App, selected: bool) -> TabColors {
    let colors = cx.theme().colors();
    if selected {
        TabColors {
            label: colors.text,
            background: colors.tab_active_background,
            border: colors.border_selected,
            hover: colors.tab_active_background,
        }
    } else {
        TabColors {
            label: colors.text_muted,
            background: colors.tab_inactive_background,
            border: gpui::transparent_black(),
            hover: colors
                .tab_inactive_background
                .blend(colors.ghost_element_hover),
        }
    }
}

pub fn strip_background(cx: &App) -> Hsla {
    cx.theme().colors().tab_bar_background
}
