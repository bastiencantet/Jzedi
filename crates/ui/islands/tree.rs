use gpui::{App, Hsla, Pixels, Rems, px};
use theme::ActiveTheme;

use super::tokens::scaled;
use super::tokens::{COMPACT_HEIGHT, ICON_SIZE, RADIUS_SMALL, SPACING_SM, SPACING_XS};

pub const ROW_RADIUS: Pixels = px(RADIUS_SMALL);
pub const DISCLOSURE_WIDTH: Pixels = px(ICON_SIZE + SPACING_SM + SPACING_XS);
pub const ROW_GAP: Pixels = px(SPACING_SM);

pub fn row_height() -> Rems {
    scaled(COMPACT_HEIGHT)
}

pub fn compact_row_height() -> Rems {
    scaled(COMPACT_HEIGHT - SPACING_XS)
}

#[derive(Clone, Copy)]
pub struct RowColors {
    pub selected: Hsla,
    pub hover: Hsla,
    pub pressed: Hsla,
    pub focus: Hsla,
}

pub fn row_colors(cx: &App, selected: bool) -> RowColors {
    let colors = cx.theme().colors();
    let interaction_color = |overlay| {
        if selected {
            colors.ghost_element_selected.blend(overlay)
        } else {
            overlay
        }
    };
    RowColors {
        selected: colors.ghost_element_selected,
        hover: interaction_color(colors.ghost_element_hover),
        pressed: interaction_color(colors.ghost_element_active),
        focus: colors.border_focused,
    }
}
