use super::{
    popup,
    tokens::{RADIUS_CONTROL, SPACING_MD, SPACING_SM, SPACING_XS, scaled},
};
use crate::prelude::*;

pub const SHORTCUT_GAP: Pixels = px(SPACING_MD + SPACING_SM);

pub fn surface(cx: &App) -> Div {
    popup::surface(v_flex(), cx)
        .rounded(px(RADIUS_CONTROL))
        .font(theme::theme_settings(cx).ui_font(cx).clone())
        .text_ui(cx)
        .text_color(cx.theme().colors().text)
        .gap(scaled(SPACING_XS))
        .py(scaled(SPACING_SM))
        .px(scaled(SPACING_MD))
}

pub fn cursor_offset() -> Div {
    div().pl(px(SPACING_MD)).pt(px(SPACING_MD + SPACING_XS))
}
