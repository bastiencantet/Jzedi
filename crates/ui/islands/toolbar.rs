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

pub fn main_button_size(cx: &App) -> Rems {
    if compact_islands(cx) {
        scaled(28.)
    } else {
        MAIN_BUTTON_SIZE
    }
}

pub fn main_icon_button(id: impl Into<ElementId>, cx: &App) -> ButtonLike {
    let button = icon_button(id);
    if cfg!(target_os = "macos") {
        button
            .width(main_button_size(cx))
            .height(main_button_size(cx).into())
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

pub fn compact_islands(cx: &App) -> bool {
    cfg!(target_os = "macos")
        && matches!(cx.theme().name.as_ref(), "Islands Dark" | "Islands Light")
}

pub fn rail_button(id: impl Into<ElementId>, icon: IconName, cx: &App) -> IconButton {
    let button = panel_button(id, icon);
    if compact_islands(cx) {
        let color = crate::Color::Custom(cx.theme().colors().icon);
        button
            .compact_rail()
            .icon_color(color)
            .selected_icon_color(Some(color))
            .height(scaled(COMPACT_HEIGHT))
    } else {
        button
            .icon_size(IconSize::Custom(tool_window_rail_glyph_size(icon, cx)))
            .width(MAIN_BUTTON_SIZE)
            .height(MAIN_BUTTON_SIZE)
    }
}

fn tool_window_rail_glyph_size(icon: IconName, cx: &App) -> Rems {
    if !compact_islands(cx)
        && matches!(cx.theme().name.as_ref(), "Islands Dark" | "Islands Light")
        && matches!(
            icon,
            IconName::IslandsProject
                | IconName::IslandsCommit
                | IconName::IslandsVcs
                | IconName::IslandsServices
                | IconName::IslandsTerminal
        )
    {
        scaled(20.)
    } else {
        icon_size()
    }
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

#[cfg(test)]
mod rail_tests {
    use super::*;
    use crate::utils::WithRemSize;
    use gpui::{Context, Render, TestAppContext, Window};

    struct RailFixture(gpui::Pixels);

    impl Render for RailFixture {
        fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            WithRemSize::new(self.0).child(
                div()
                    .flex()
                    .child(rail_button("project", IconName::IslandsProject, cx))
                    .child(rail_button("changes", IconName::IslandsCommit, cx))
                    .child(rail_button("git-log", IconName::IslandsVcs, cx)),
            )
        }
    }

    #[gpui::test]
    fn test_rail_artwork_uses_its_grid_without_resizing_buttons(cx: &mut TestAppContext) {
        let base_theme = cx.update(|cx| {
            let store = settings::SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.theme().clone()
        });
        let (fixture, cx) = cx.add_window_view(|_, _| RailFixture(px(13.)));
        for name in [None, Some("Islands Light"), Some("Islands Dark")] {
            for (rem, button, regular, dedicated) in [(13., 30., 16., 20.), (19.5, 45., 24., 30.)] {
                let compact = cfg!(target_os = "macos") && name.is_some();
                let button = if compact {
                    if rem == 13. { 24. } else { 36. }
                } else {
                    button
                };
                let dedicated = if compact { regular } else { dedicated };
                fixture.update(cx, |fixture, cx| {
                    let theme = name.map_or_else(
                        || base_theme.clone(),
                        |name| {
                            theme::ThemeRegistry::global(cx)
                                .get(name)
                                .expect("Islands theme")
                        },
                    );
                    theme::GlobalTheme::update_theme(cx, theme);
                    fixture.0 = px(rem);
                    for (icon, expected) in [
                        (
                            IconName::IslandsProject,
                            if name.is_some() { dedicated } else { regular },
                        ),
                        (
                            IconName::IslandsCommit,
                            if name.is_some() { dedicated } else { regular },
                        ),
                        (
                            IconName::IslandsVcs,
                            if name.is_some() { dedicated } else { regular },
                        ),
                        (
                            IconName::IslandsServices,
                            if name.is_some() { dedicated } else { regular },
                        ),
                        (
                            IconName::IslandsTerminal,
                            if name.is_some() { dedicated } else { regular },
                        ),
                        (IconName::IslandsStructure, regular),
                        (IconName::IslandsAssistant, regular),
                        (IconName::IslandsDebug, regular),
                        (IconName::ListTree, regular),
                        (IconName::TerminalAlt, regular),
                    ] {
                        let glyph = tool_window_rail_glyph_size(icon, cx).to_pixels(px(rem));
                        assert!((glyph - px(expected)).abs() < px(0.01));
                    }
                    cx.notify();
                });
                cx.run_until_parked();
                for selector in ["ICON-IslandsProject", "ICON-IslandsCommit", "ICON-IslandsVcs"] {
                    let bounds = cx.debug_bounds(selector).expect("painted rail button");
                    assert!((bounds.size.width - px(button)).abs() < px(0.5));
                    assert!((bounds.size.height - px(button)).abs() < px(0.5));
                }
            }
        }
    }
}
