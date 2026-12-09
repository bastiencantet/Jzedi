use super::tokens::{RADIUS_PANEL, SPACING_MD, SPACING_SM, SPACING_XS};
use crate::prelude::*;

pub const MENU_MIN_WIDTH: Pixels = px(200.);
pub const ICON_LABEL_GAP: Pixels = px(SPACING_SM + SPACING_XS);
pub const SURFACE_GAP: Pixels = px(SPACING_SM);
pub const ASIDE_PADDING: Pixels = px(SPACING_MD);
pub const VERTICAL_INSET: f32 = SPACING_SM;

pub fn surface<E: Styled>(element: E, cx: &App) -> E {
    element.elevation_2(cx).rounded(px(RADIUS_PANEL))
}
