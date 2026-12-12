use super::{
    popup,
    tokens::{RADIUS_CONTROL, SPACING_LG, SPACING_MD, SPACING_SM, SPACING_XS, scaled},
};
use crate::prelude::*;

pub const SHORTCUT_GAP: Rems = scaled(SPACING_LG);

pub fn surface(cx: &App) -> Div {
    popup::surface(v_flex(), cx)
        .rounded(scaled(RADIUS_CONTROL))
        .font(theme::theme_settings(cx).ui_font(cx).clone())
        .text_ui(cx)
        .text_color(cx.theme().colors().text)
        .gap(scaled(6.))
        .pt(scaled(SPACING_MD))
        .pb(scaled(9.))
        .px(scaled(SPACING_LG))
}

pub fn cursor_offset() -> Div {
    div().pl(px(SPACING_MD)).pt(px(SPACING_MD + SPACING_XS))
}
