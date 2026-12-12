use gpui::{Pixels, Window, px};

pub const MACOS_SDK_26_OR_LATER: bool = cfg!(macos_sdk_26_or_later);

// Use pixels here instead of a rem-based size because the macOS traffic
// lights are a static size, and don't scale with the rest of the UI.
//
// Magic number: There is one extra pixel of padding on the left side due to
// the 1px border around the window on macOS apps.
pub const MACOS_WINDOW_BUTTON_ORIGIN: gpui::Point<Pixels> = gpui::Point {
    x: px(12.),
    y: px(11.),
};
pub const TRAFFIC_LIGHT_PADDING: f32 = if MACOS_SDK_26_OR_LATER { 82. } else { 76. };

#[cfg(any(target_os = "macos", test))]
fn macos_title_bar_height(rem_size: Pixels) -> Pixels {
    use crate::islands::{tokens::scaled, toolbar::MAIN_BUTTON_SIZE};

    (MAIN_BUTTON_SIZE.to_pixels(rem_size) + scaled(6.).to_pixels(rem_size)).max(px(36.))
}

/// Returns the platform-appropriate title bar height.
///
/// On Windows, this returns a fixed height of 32px.
/// On macOS, the native window controls need at least 36 logical pixels.
#[cfg(not(target_os = "windows"))]
pub fn platform_title_bar_height(window: &Window) -> Pixels {
    #[cfg(target_os = "macos")]
    {
        macos_title_bar_height(window.rem_size())
    }

    #[cfg(not(target_os = "macos"))]
    {
        (1.75 * window.rem_size()).max(px(34.))
    }
}

#[cfg(target_os = "windows")]
pub fn platform_title_bar_height(_window: &Window) -> Pixels {
    // todo(windows) instead of hard coded size report the actual size to the Windows platform API
    px(32.)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::islands::toolbar::MAIN_BUTTON_SIZE;

    #[test]
    fn macos_title_bar_keeps_main_buttons_clear_at_large_zoom() {
        for (ui_font_size, button_width, bar_height) in [(13., 30., 36.), (19.5, 45., 54.)] {
            let rem_size = px(ui_font_size);
            let button = f32::from(MAIN_BUTTON_SIZE.to_pixels(rem_size));
            let bar = f32::from(macos_title_bar_height(rem_size));
            assert!((button - button_width).abs() < 0.001);
            assert!((bar - bar_height).abs() < 0.001);
        }

        assert_eq!(macos_title_bar_height(px(10.)), px(36.));
    }
}
