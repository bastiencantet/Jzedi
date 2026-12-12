use gpui::{App, Hsla, Rems, transparent_black};
use theme::ActiveTheme;

use super::tokens;
use crate::{ButtonSize, ButtonStyle, ElevationIndex, TintColor};

pub fn height(size: ButtonSize) -> Rems {
    tokens::scaled(match size {
        ButtonSize::Large => tokens::CONTROL_HEIGHT + tokens::SPACING_SM,
        ButtonSize::Medium => tokens::CONTROL_HEIGHT,
        ButtonSize::Default => tokens::COMPACT_HEIGHT,
        ButtonSize::Compact => tokens::COMPACT_HEIGHT - tokens::SPACING_SM,
        ButtonSize::None => tokens::ICON_SIZE,
    })
}

pub fn radius(style: ButtonStyle) -> Rems {
    tokens::scaled(match style {
        ButtonStyle::Subtle | ButtonStyle::Transparent => tokens::RADIUS_SMALL,
        _ => tokens::RADIUS_CONTROL,
    })
}

pub(crate) struct Appearance {
    pub background: Hsla,
    pub border: Hsla,
    pub hover: Hsla,
    pub active: Hsla,
}

pub(crate) fn appearance(
    style: ButtonStyle,
    layer: Option<ElevationIndex>,
    selected: bool,
    disabled: bool,
    cx: &App,
) -> Appearance {
    let theme = cx.theme();
    let colors = theme.colors();
    let clear = transparent_black();
    let surface = match layer {
        Some(ElevationIndex::ElevatedSurface) => colors.elevated_surface_background,
        Some(ElevationIndex::Surface) => colors.surface_background,
        Some(ElevationIndex::ModalSurface) => colors.background,
        _ => colors.element_background,
    };

    let (background, border) = match style {
        ButtonStyle::Filled => (surface, clear),
        ButtonStyle::Outlined => (surface, colors.border_variant),
        ButtonStyle::OutlinedGhost => (clear, colors.border_variant),
        ButtonStyle::OutlinedCustom(border) => (clear, border),
        ButtonStyle::Transparent => (clear, clear),
        ButtonStyle::Subtle if selected => (colors.ghost_element_selected, clear),
        ButtonStyle::Subtle => (colors.ghost_element_background, clear),
        ButtonStyle::Tinted(tint) => {
            let status = theme.status();
            match tint {
                TintColor::Accent => (colors.border_focused, colors.border_focused),
                TintColor::Error => (status.error_background, status.error_border),
                TintColor::Warning => (status.warning_background, status.warning_border),
                TintColor::Success => (status.success_background, status.success_border),
            }
        }
    };
    if disabled {
        let background = match style {
            ButtonStyle::Transparent | ButtonStyle::OutlinedGhost => clear,
            ButtonStyle::Subtle => colors.ghost_element_disabled,
            _ => colors.element_disabled,
        };
        return Appearance {
            background,
            border: colors.border_disabled,
            hover: background,
            active: background,
        };
    }

    let (hover, active) = match style {
        ButtonStyle::Transparent => (clear, clear),
        ButtonStyle::Tinted(_) => (theme.darken(background, 0.05, 0.05), background),
        ButtonStyle::Filled | ButtonStyle::Outlined => (
            background.blend(colors.element_hover),
            background.blend(colors.element_active),
        ),
        ButtonStyle::Subtle if selected => (
            background.blend(colors.ghost_element_hover),
            background.blend(colors.ghost_element_active),
        ),
        _ => (colors.ghost_element_hover, colors.ghost_element_active),
    };

    Appearance {
        background,
        border,
        hover,
        active,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::TestAppContext;

    #[gpui::test]
    fn test_subtle_button_selection_and_disabled_appearance(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);

            let colors = cx.theme().colors();
            let selected = appearance(ButtonStyle::Subtle, None, true, false, cx);
            assert_eq!(selected.background, colors.ghost_element_selected);
            assert_eq!(
                selected.hover,
                selected.background.blend(colors.ghost_element_hover),
            );
            assert_eq!(
                selected.active,
                selected.background.blend(colors.ghost_element_active),
            );

            let disabled = appearance(ButtonStyle::Subtle, None, true, true, cx);
            assert_eq!(disabled.background, colors.ghost_element_disabled);
            assert_eq!(disabled.hover, disabled.background);
            assert_eq!(disabled.active, disabled.background);
        });
    }
}

/// Keep explicit colors intact, and choose readable defaults for solid actions.
pub(crate) fn foreground(style: ButtonStyle, fallback: crate::Color, cx: &App) -> crate::Color {
    if style != ButtonStyle::Tinted(TintColor::Accent) {
        return fallback;
    }
    let colors = cx.theme().colors();
    let background = colors.editor_background.blend(colors.border_focused);
    let light = gpui::white();
    let dark = gpui::black();
    let contrast = crate::utils::calculate_contrast_ratio;
    crate::Color::Custom(
        if contrast(light, background) >= contrast(dark, background) {
            light
        } else {
            dark
        },
    )
}
