use gpui::{
    AnyElement, App, Div, ElementId, Hsla, InteractiveElement, IntoElement, ParentElement, Rems,
    Styled, div, px, rgb, svg,
};
use theme::ActiveTheme;

use super::tokens::scaled;
use super::tokens::{BORDER_WIDTH, COMPACT_HEIGHT, ICON_SIZE, SPACING_XS};
use crate::{
    ButtonCommon, ButtonLike, ButtonSize, Disableable, DynamicSpacing, FixedWidth, IconButton,
    IconButtonShape, IconName, IconSize,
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

fn icon_path(name: &str, folder: &str, cx: &App) -> String {
    let suffix = if cx.theme().appearance().is_light() {
        ""
    } else {
        "_dark"
    };
    format!("icons/{folder}/{name}{suffix}.svg")
}

pub fn icon(name: &str, folder: &str, cx: &App) -> AnyElement {
    gpui::img(icon_path(name, folder, cx))
        .size(icon_size())
        .flex_none()
        .into_any_element()
}

/// Panel actions use the original light/dark artwork when enabled. The
/// disabled state keeps the alpha mask and applies the platform gray to it.
pub fn asset_button(
    id: &'static str,
    name: &str,
    folder: &str,
    disabled: bool,
    cx: &App,
) -> ButtonLike {
    let path = icon_path(name, folder, cx);
    let glyph = if disabled {
        // GrayFilter on the standard #6C707E and #CED0D6 toolbar strokes.
        let gray = if cx.theme().appearance().is_light() {
            0xbdbdbd
        } else {
            0x5a5a5a
        };
        svg()
            .path(path)
            .text_color(rgb(gray))
            .debug_selector(|| format!("{id}-disabled-icon"))
            .size(icon_size())
            .flex_none()
            .into_any_element()
    } else {
        gpui::img(path)
            .debug_selector(|| format!("{id}-icon"))
            .size(icon_size())
            .flex_none()
            .into_any_element()
    };
    icon_button(id).disabled(disabled).child(glyph)
}
