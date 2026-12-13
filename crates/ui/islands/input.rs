use super::tokens;
use crate::prelude::*;
use gpui::{BoxShadow, Hsla};

pub fn validation_message(error: impl Into<SharedString>, cx: &App) -> Div {
    let status = cx.theme().status();
    h_flex()
        .w_full()
        // 384-point content limit, eight-point side insets and a one-point outline.
        .max_w(tokens::scaled(402.))
        .px(tokens::scaled(8.))
        .py(tokens::scaled(4.))
        .gap(tokens::scaled(6.))
        .items_start()
        .rounded(tokens::scaled(tokens::RADIUS_SMALL))
        .border_1()
        .border_color(status.error_border)
        .bg(status.error_background)
        .child(
            div().flex_none().child(
                Icon::new(IconName::XCircle)
                    .size(IconSize::Small)
                    .color(Color::Error),
            ),
        )
        .child(
            div()
                .min_w_0()
                .flex_1()
                .child(Label::new(error).size(LabelSize::Small)),
        )
}

pub struct InputFieldStyle {
    text_color: Hsla,
    background_color: Hsla,
    border_color: Hsla,
    emphasize_outline: bool,
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Button, ButtonCommon, ButtonSize, utils::WithRemSize, v_flex};
    use gpui::{
        Context, InteractiveElement, IntoElement, ParentElement, Render, TestAppContext, Window,
    };

    struct ControlFixture;

    impl Render for ControlFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            v_flex().w(px(300.)).children(
                [
                    (13., "normal-field", "normal-button"),
                    (19.5, "zoomed-field", "zoomed-button"),
                ]
                .map(|(rem, field, button)| {
                    WithRemSize::new(px(rem)).child(
                        v_flex()
                            .items_start()
                            .child(
                                InputFieldStyle::new(true, false, cx)
                                    .container()
                                    .debug_selector(move || field.into()),
                            )
                            .child(
                                h_flex()
                                    .debug_selector(move || button.into())
                                    .child(Button::new(button, "Open").size(ButtonSize::Default)),
                            ),
                    )
                }),
            )
        }
    }

    #[gpui::test]
    fn test_islands_search_border_preserves_error_indication_while_focused(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);

            let theme = cx.theme();
            assert_eq!(
                InputFieldStyle::new(false, false, cx).border_color,
                theme.colors().border_variant
            );
            assert_eq!(
                InputFieldStyle::new(true, false, cx).border_color,
                theme.colors().border_focused
            );
            assert_eq!(
                InputFieldStyle::new(true, true, cx).border_color,
                theme.status().error_border
            );
        });
    }

    #[gpui::test]
    fn test_islands_text_field_emphasis_follows_zoom_and_validation(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            let registry = theme::ThemeRegistry::global(cx);
            let base = cx.theme().clone();
            theme_settings::load_user_theme(
                &registry,
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");

            assert!(
                InputFieldStyle::new(true, false, cx)
                    .emphasis_shadow(px(13.))
                    .is_none()
            );
            for name in ["Islands Dark", "Islands Light"] {
                theme::GlobalTheme::update_theme(cx, registry.get(name).expect("Islands theme"));
                for (rem, width) in [(13., 2.), (19.5, 3.)] {
                    assert!(
                        InputFieldStyle::new(false, false, cx)
                            .emphasis_shadow(px(rem))
                            .is_none()
                    );
                    for (focused, error) in [(true, false), (true, true), (false, true)] {
                        let shadow = InputFieldStyle::new(focused, error, cx)
                            .emphasis_shadow(px(rem))
                            .expect("emphasized outline");
                        assert!(shadow.inset);
                        assert_eq!(shadow.spread_radius, px(width));
                        assert_eq!(
                            shadow.color,
                            if error {
                                cx.theme().status().error_border
                            } else {
                                cx.theme().colors().border_focused
                            }
                        );
                    }
                }
            }
            theme::GlobalTheme::update_theme(cx, base);
        });
    }

    #[gpui::test]
    fn test_islands_field_and_button_keep_scaled_minimum_heights(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (_, cx) = cx.add_window_view(|_, _| ControlFixture);
        cx.run_until_parked();
        for (selector, height) in [
            ("normal-field", 28.),
            ("zoomed-field", 42.),
            ("normal-button", 24.),
            ("zoomed-button", 36.),
        ] {
            let bounds = cx.debug_bounds(selector).expect("control bounds");
            assert!((f32::from(bounds.size.height) - height).abs() < 0.1);
        }
    }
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
            emphasize_outline: (focused || has_error)
                && matches!(cx.theme().name.as_ref(), "Islands Dark" | "Islands Light"),
        }
    }

    fn emphasis_shadow(&self, rem_size: Pixels) -> Option<BoxShadow> {
        self.emphasize_outline.then(|| {
            BoxShadow::new(px(0.), px(0.), self.border_color)
                .spread_radius(
                    tokens::scaled(2.)
                        .to_pixels(rem_size)
                        .max(px(tokens::BORDER_WIDTH)),
                )
                .inset()
        })
    }

    /// Paint the stronger outline inside the existing border so text and icons
    /// retain their layout in all field states.
    pub fn container_with_focus_outline(&self, window: &Window) -> Div {
        self.container()
            .when_some(self.emphasis_shadow(window.rem_size()), |field, shadow| {
                field.shadow(vec![shadow])
            })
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
