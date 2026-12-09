//! Shared Islands components and visual metrics for the native interface.

#[path = "../islands/button.rs"]
pub mod button;
#[path = "../islands/checkbox.rs"]
pub mod checkbox;
#[path = "../islands/dropdown.rs"]
pub mod dropdown;
#[path = "../islands/input.rs"]
pub mod input;
#[path = "../islands/popup.rs"]
pub mod popup;
#[path = "../islands/tabs.rs"]
pub mod tabs;
#[path = "../islands/tokens.rs"]
pub mod tokens;
#[path = "../islands/toolbar.rs"]
pub mod toolbar;
#[path = "../islands/tooltip.rs"]
pub mod tooltip;
#[path = "../islands/tree.rs"]
pub mod tree;
#[path = "../islands/typography.rs"]
pub mod typography;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{ButtonSize, ButtonStyle, Color, TextSize, ToggleState, ToggleStyle};
    use gpui::{TestAppContext, black, px, white};

    #[test]
    fn button_sizes_keep_their_order_at_every_zoom() {
        for base in [11., 13., 18., 24.] {
            let heights = [
                ButtonSize::None,
                ButtonSize::Compact,
                ButtonSize::Default,
                ButtonSize::Medium,
                ButtonSize::Large,
            ]
            .map(|size| size.rems().to_pixels(px(base)));
            assert!(heights.windows(2).all(|pair| pair[0] < pair[1]));
        }
    }

    #[gpui::test]
    fn component_states_follow_the_theme(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            let settings = theme::theme_settings(cx);
            assert_eq!(TextSize::Default.pixels(cx), settings.ui_font_size(cx));
            assert!(TextSize::Small.pixels(cx) < TextSize::Default.pixels(cx));
            let disabled = button::appearance(ButtonStyle::Filled, None, false, true, cx);
            assert_eq!(disabled.background, disabled.hover);
            assert_eq!(disabled.background, disabled.active);
            for color in [black(), white()] {
                for state in [ToggleState::Selected, ToggleState::Indeterminate] {
                    let check = checkbox::appearance(
                        &ToggleStyle::Custom(color),
                        state,
                        true,
                        false,
                        false,
                        cx,
                    );
                    let Color::Custom(mark) = check.mark else {
                        panic!("Checked controls must resolve their own contrast color");
                    };
                    assert!(crate::utils::calculate_contrast_ratio(mark, check.background) >= 3.);
                }
            }
        });
    }
}
