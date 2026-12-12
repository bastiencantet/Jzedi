use gpui::{App, Hsla, Rems};
use theme::{ActiveTheme, ThemeColors};

use super::tokens::scaled;
use super::tokens::{COMPACT_HEIGHT, ICON_SIZE, RADIUS_SMALL, SPACING_SM, SPACING_XS};

pub const ROW_RADIUS: Rems = scaled(RADIUS_SMALL);
pub const DISCLOSURE_WIDTH: Rems = scaled(ICON_SIZE + SPACING_SM + SPACING_XS);
pub const ROW_GAP: Rems = scaled(SPACING_SM);

pub fn row_height() -> Rems {
    scaled(COMPACT_HEIGHT)
}

pub fn compact_row_height() -> Rems {
    scaled(COMPACT_HEIGHT - SPACING_XS)
}

pub fn selection_background(colors: &ThemeColors, surface: Hsla, focused: bool) -> Hsla {
    if focused {
        colors
            .panel_active_selection_background
            .unwrap_or(colors.element_selected)
    } else {
        colors
            .panel_inactive_selection_background
            .unwrap_or_else(|| surface.blend(colors.text.opacity(0.10)))
    }
}

#[derive(Clone, Copy)]
pub struct RowColors {
    pub selected: Hsla,
    pub hover: Hsla,
    pub pressed: Hsla,
    pub focus: Hsla,
}

pub fn row_colors(cx: &App, selected: bool) -> RowColors {
    row_colors_for_focus(cx, selected, false)
}

pub(crate) fn row_colors_for_focus(cx: &App, selected: bool, focused: bool) -> RowColors {
    let colors = cx.theme().colors();
    let selection = if focused {
        colors
            .panel_active_selection_background
            .unwrap_or(colors.ghost_element_selected)
    } else {
        colors.ghost_element_selected
    };
    let interaction_color = |overlay| {
        if selected {
            selection.blend(overlay)
        } else {
            overlay
        }
    };
    RowColors {
        selected: selection,
        hover: interaction_color(colors.ghost_element_hover),
        pressed: interaction_color(colors.ghost_element_active),
        focus: colors.border_focused,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tree_selection_remains_visible_after_focus_moves() {
        for colors in [ThemeColors::light(), ThemeColors::dark()] {
            for surface in [colors.panel_background, colors.panel_overlay_background] {
                let active = selection_background(&colors, surface, true);
                let inactive = selection_background(&colors, surface, false);
                assert_eq!(active, colors.element_selected);
                assert_ne!(inactive, active);
                assert_ne!(inactive, surface);

                let mut themed = colors.clone();
                let selected = gpui::rgb(0x393b40).into();
                themed.panel_inactive_selection_background = Some(selected);
                assert_eq!(selection_background(&themed, surface, false), selected);
                assert_eq!(selection_background(&themed, surface, true), active);

                let focused = gpui::rgb(0xd4e2ff).into();
                themed.panel_active_selection_background = Some(focused);
                assert_eq!(selection_background(&themed, surface, true), focused);
                assert_eq!(selection_background(&themed, surface, false), selected);
                assert_eq!(themed.element_selected, active);
            }
        }
    }
}
