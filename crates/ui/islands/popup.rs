use super::tokens::{RADIUS_CONTROL, RADIUS_PANEL, SPACING_MD, SPACING_SM, SPACING_XS, scaled};
use crate::prelude::*;

pub const MENU_MIN_WIDTH: Pixels = px(200.);
pub const ICON_LABEL_GAP: Rems = scaled(SPACING_SM + SPACING_XS);
pub const SURFACE_GAP: Rems = scaled(SPACING_SM);
pub const ASIDE_PADDING: Rems = scaled(SPACING_MD);
pub const VERTICAL_INSET: f32 = SPACING_SM;

pub fn surface<E: Styled>(element: E, cx: &App) -> E {
    element.elevation_2(cx).rounded(scaled(RADIUS_PANEL))
}

pub fn notification_surface<E: Styled>(element: E, cx: &App) -> E {
    element.elevation_2(cx).rounded(scaled(RADIUS_CONTROL))
}
