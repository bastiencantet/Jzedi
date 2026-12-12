//! Shared controls for comparing files and reviewing local Git changes.

use ui::{
    ButtonLike, Tooltip,
    islands::{tokens::scaled, toolbar},
    prelude::*,
};

pub fn diff_tool_button(name: &'static str, label: &'static str, cx: &App) -> ButtonLike {
    let folder = if name == "settings" {
        "jzedi_changes"
    } else {
        "jzedi_diff"
    };
    toolbar::icon_button(name)
        .aria_label(label)
        .tab_index(0isize)
        .child(toolbar::icon(name, folder, cx))
        .when(name != "settings", |button| {
            button.tooltip(Tooltip::text(label))
        })
}

/// Keep both headings aligned with the actual split, including narrow windows
/// where the requested side-by-side presentation temporarily becomes unified.
pub fn diff_title_bar(
    base: String,
    local: String,
    path: Option<String>,
    locked: bool,
    ratio: Option<f32>,
    cx: &App,
) -> Div {
    let colors = cx.theme().colors();
    let style = toolbar::style(cx);
    // DiffUtil.createTitle uses a four-point inset on each side.
    let title_inset = scaled(4.);
    h_flex()
        .debug_selector(|| "diff-file-titles".into())
        .h(style.row_height)
        .flex_none()
        .w_full()
        .overflow_hidden()
        .bg(colors.editor_background)
        .border_b_1()
        .border_color(colors.border_variant)
        .child(
            h_flex()
                .min_w_0()
                .px(title_inset)
                .gap(style.group_gap)
                .overflow_hidden()
                .flex_basis(gpui::DefiniteLength::Fraction(ratio.unwrap_or(1.0)))
                .child(
                    div()
                        .flex_none()
                        .debug_selector(|| "diff-file-base-lock".into())
                        .child(
                            Icon::new(IconName::Lock)
                                .size(IconSize::XSmall)
                                .color(Color::Muted),
                        ),
                )
                .child(Label::new(base).size(LabelSize::Small).truncate())
                .when(ratio.is_none(), |row| {
                    row.child(Label::new("→").size(LabelSize::Small).color(Color::Muted))
                        .child(Label::new(local.clone()).size(LabelSize::Small).truncate())
                })
                .when_some(path, |row, path| {
                    row.child(
                        Label::new(path)
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .truncate(),
                    )
                }),
        )
        .when(ratio.is_some(), |row| {
            row.child(
                h_flex()
                    .flex_1()
                    .min_w_0()
                    .px(title_inset)
                    .gap(style.group_gap)
                    .when(locked, |row| {
                        row.child(
                            Icon::new(IconName::Lock)
                                .size(IconSize::XSmall)
                                .color(Color::Muted),
                        )
                    })
                    .child(Label::new(local).size(LabelSize::Small).truncate()),
            )
        })
}
