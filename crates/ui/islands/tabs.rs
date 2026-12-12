use gpui::{App, Hsla, Pixels, Rems};
use theme::{ActiveTheme, ThemeColors};

use super::tokens::{
    BORDER_WIDTH, ICON_SIZE, RADIUS_SMALL, SPACING_MD, SPACING_SM, SPACING_XS, scaled,
};
use crate::{
    ButtonCommon, ButtonSize, DynamicSpacing, FixedWidth, IconButton, IconButtonShape, IconSize,
};

pub const START_SLOT: Rems = scaled(ICON_SIZE);
pub const END_SLOT: Rems = scaled(ICON_SIZE - SPACING_XS);
pub const EDITOR_ACTION_SIZE: Rems = scaled(ICON_SIZE);
pub const EDITOR_FILE_ICON_SIZE: Rems = scaled(ICON_SIZE);
pub const EDITOR_DIRTY_DOT_SIZE: Rems = scaled(6.);
pub const TAB_INSET: Rems = scaled(SPACING_SM);
pub const EDITOR_TAB_PADDING: Rems = scaled(SPACING_MD - SPACING_SM);
pub const EDITOR_STRIP_HEIGHT: Rems = scaled(36.);
pub const EDITOR_CONTENT_HEIGHT: Rems = scaled(28.);
pub const TAB_RADIUS: Rems = scaled(RADIUS_SMALL);

/// Fits a file-tab button to its reserved slot while keeping a full-size glyph.
pub fn fit_editor_action(button: IconButton) -> IconButton {
    button
        .shape(IconButtonShape::Wide)
        .size(ButtonSize::None)
        .width(EDITOR_ACTION_SIZE)
        .height(EDITOR_ACTION_SIZE)
        .icon_size(IconSize::Custom(EDITOR_ACTION_SIZE))
}

pub fn strip_height(cx: &App) -> Pixels {
    DynamicSpacing::Base32.px(cx)
}

pub fn content_height(cx: &App) -> Pixels {
    strip_height(cx) - scaled(BORDER_WIDTH).to_pixels(theme::theme_settings(cx).ui_font_size(cx))
}

pub(crate) fn strip_border(cx: &App) -> Hsla {
    let colors = cx.theme().colors();
    colors.tab_bar_border.unwrap_or(colors.border)
}

pub struct TabColors {
    pub label: Hsla,
    pub background: Hsla,
    pub border: Hsla,
    pub hover: Hsla,
}

pub fn colors(cx: &App, selected: bool) -> TabColors {
    palette(cx.theme().colors(), selected, false)
}

pub fn editor_colors(cx: &App, selected: bool, deemphasized: bool) -> TabColors {
    palette(cx.theme().colors(), selected, deemphasized)
}

fn palette(colors: &ThemeColors, selected: bool, deemphasized: bool) -> TabColors {
    if selected && deemphasized {
        let background = colors.tab_unfocused_background.unwrap_or_else(|| {
            colors
                .tab_inactive_background
                .blend(colors.text.opacity(0.10))
        });
        TabColors {
            label: colors.text,
            background,
            border: colors.tab_unfocused_border.unwrap_or(colors.border_variant),
            hover: background.blend(colors.ghost_element_hover),
        }
    } else if selected {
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

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::px;

    #[test]
    fn editor_tab_horizontal_inset_scales_to_eight_points_at_default_size() {
        for (ui_font_size, expected) in [(13., 8.), (19.5, 12.), (26., 16.)] {
            let rem_size = px(ui_font_size);
            let inset = TAB_INSET.to_pixels(rem_size) + EDITOR_TAB_PADDING.to_pixels(rem_size);
            assert!((f32::from(inset) - expected).abs() < 0.001);
        }
    }

    #[test]
    fn selected_editor_tab_remains_visible_without_pane_focus() {
        for colors in [ThemeColors::light(), ThemeColors::dark()] {
            let focused = palette(&colors, true, false);
            let unfocused = palette(&colors, true, true);
            let unselected = palette(&colors, false, true);
            assert_ne!(unfocused.background, focused.background);
            assert_eq!(focused.hover, focused.background);
            assert_ne!(unfocused.background, unselected.background);
            assert_eq!(unfocused.label, focused.label);
            assert_eq!(unfocused.border, colors.border_variant);

            let mut custom_colors = colors;
            let background = gpui::rgb(0x9da0a8).into();
            let border = gpui::rgb(0x393b40).into();
            custom_colors.tab_unfocused_background = Some(background);
            custom_colors.tab_unfocused_border = Some(border);

            let unfocused = palette(&custom_colors, true, true);
            assert_eq!(unfocused.background, background);
            assert_eq!(unfocused.border, border);
            assert_eq!(
                palette(&custom_colors, true, false).background,
                focused.background
            );
        }
    }
}
