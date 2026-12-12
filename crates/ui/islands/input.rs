use gpui::{App, Div, Hsla, Styled, px};
use theme::ActiveTheme;

use super::tokens;
use crate::h_flex;

pub struct InputFieldStyle {
    text_color: Hsla,
    background_color: Hsla,
    border_color: Hsla,
}

impl InputFieldStyle {
    pub fn new(focused: bool, has_error: bool, cx: &App) -> Self {
        let colors = cx.theme().colors();
        let border_color = if has_error {
            cx.theme().status().error_border
        } else if focused {
            colors.border_focused
        } else {
            colors.border_variant
        };
        Self {
            text_color: colors.text,
            background_color: colors.editor_background,
            border_color,
        }
    }

    pub fn container(&self) -> Div {
        h_flex()
            .min_h(tokens::scaled(tokens::CONTROL_HEIGHT))
            .w_full()
            .px(tokens::scaled(tokens::SPACING_MD))
            .py(tokens::scaled(tokens::SPACING_SM))
            .flex_grow_1()
            .text_color(self.text_color)
            .rounded(tokens::scaled(tokens::RADIUS_CONTROL))
            .bg(self.background_color)
            .border(px(tokens::BORDER_WIDTH))
            .border_color(self.border_color)
    }
}
