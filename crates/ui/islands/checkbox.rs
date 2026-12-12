use gpui::{App, Hsla, Rems, black, transparent_black, white};
use theme::ActiveTheme;

use super::tokens;
use crate::{Color, SwitchColor, ToggleState, ToggleStyle, utils::calculate_contrast_ratio};

pub fn container_size() -> Rems {
    tokens::scaled(tokens::ICON_SIZE + 2. * tokens::SPACING_XS)
}

pub(crate) struct Appearance {
    pub background: Hsla,
    pub border: Hsla,
    pub hover_border: Hsla,
    pub mark: Color,
}

pub(crate) fn appearance(
    style: &ToggleStyle,
    state: ToggleState,
    filled: bool,
    disabled: bool,
    placeholder: bool,
    cx: &App,
) -> Appearance {
    let colors = cx.theme().colors();
    if disabled {
        return Appearance {
            background: colors.element_disabled.opacity(0.6),
            border: colors.border_disabled,
            hover_border: colors.border_disabled,
            mark: Color::Disabled,
        };
    }

    let accent = match style {
        ToggleStyle::Custom(color) => *color,
        _ => colors.border_focused,
    };
    if state != ToggleState::Unselected && !placeholder {
        let background = colors.editor_background.blend(accent);
        let mark = if calculate_contrast_ratio(white(), background) >= 3.0 {
            white()
        } else {
            black()
        };
        return Appearance {
            background,
            border: background,
            hover_border: colors.text_accent,
            mark: Color::Custom(mark),
        };
    }

    let background = match (style, filled) {
        (ToggleStyle::Ghost, false) => colors.ghost_element_background,
        (ToggleStyle::Ghost, true) => colors.element_background,
        (ToggleStyle::ElevationBased(elevation), true) => elevation.darker_bg(cx),
        (ToggleStyle::Custom(color), true) => color.opacity(0.2),
        _ => transparent_black(),
    };
    let border = match style {
        ToggleStyle::Custom(color) => color.opacity(0.6),
        _ => colors.border_variant.blend(colors.text_muted.opacity(0.65)),
    };
    Appearance {
        background,
        border,
        hover_border: accent,
        mark: Color::Selected,
    }
}

pub(crate) fn switch_colors(color: SwitchColor, enabled: bool, cx: &App) -> (Hsla, Hsla) {
    let colors = cx.theme().colors();
    if !enabled {
        return (colors.element_disabled, colors.border_variant);
    }
    match color {
        SwitchColor::Accent => (colors.border_focused, colors.border_focused),
        SwitchColor::Custom(color) => (color, color.opacity(0.6)),
    }
}
