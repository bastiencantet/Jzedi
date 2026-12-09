use super::tokens::{ICON_SIZE, SPACING_SM, SPACING_XS, scaled};
use crate::{DropdownStyle, prelude::*};

pub fn trigger_style(style: DropdownStyle) -> ButtonStyle {
    match style {
        DropdownStyle::Solid => ButtonStyle::Filled,
        DropdownStyle::Subtle => ButtonStyle::Subtle,
        DropdownStyle::Outlined => ButtonStyle::Outlined,
        DropdownStyle::Ghost => ButtonStyle::Transparent,
    }
}

pub fn indicator(icon: IconName, size: ButtonSize, disabled: bool) -> Icon {
    let size = match size {
        ButtonSize::Compact | ButtonSize::None => ICON_SIZE - SPACING_SM,
        ButtonSize::Default | ButtonSize::Medium | ButtonSize::Large => ICON_SIZE - SPACING_XS,
    };
    Icon::new(icon)
        .size(IconSize::Custom(scaled(size)))
        .color(if disabled {
            Color::Disabled
        } else {
            Color::Muted
        })
}

pub const DEFAULT_INDICATOR: IconName = IconName::ChevronDown;
