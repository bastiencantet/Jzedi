//! Logical pixels at the default UI scale. Colors come from the active theme.
use gpui::{Rems, rems};

pub const BASE_FONT_SIZE: f32 = 13.;
pub const SPACING_XS: f32 = 2.;
pub const SPACING_SM: f32 = 4.;
pub const SPACING_MD: f32 = 8.;
pub const SPACING_LG: f32 = 12.;
pub const RADIUS_SMALL: f32 = 4.;
pub const RADIUS_CONTROL: f32 = 6.;
pub const RADIUS_PANEL: f32 = 8.;
pub const BORDER_WIDTH: f32 = 1.;
pub const ICON_SIZE: f32 = 16.;
pub const COMPACT_HEIGHT: f32 = 24.;
pub const CONTROL_HEIGHT: f32 = 28.;
pub const TOOL_WINDOW_RAIL_WIDTH: f32 = 36.;
pub const WORKSPACE_SURFACE_GAP: f32 = 6.;
pub const WORKSPACE_SURFACE_RADIUS: f32 = 10.;

/// GPUI sets one rem to the user's UI font size. Convert only once so that
/// a 24 px control stays 24 px at the default size and scales with the font.
pub const fn scaled(value: f32) -> Rems {
    rems(value / BASE_FONT_SIZE)
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::px;

    #[test]
    fn metrics_follow_the_ui_zoom() {
        for value in [SPACING_MD, ICON_SIZE, COMPACT_HEIGHT, CONTROL_HEIGHT] {
            for zoom in [0.8, 1., 1.5, 2.] {
                let actual = scaled(value).to_pixels(px(BASE_FONT_SIZE * zoom));
                assert!((f32::from(actual) - value * zoom).abs() < 0.001);
            }
        }
    }
}
