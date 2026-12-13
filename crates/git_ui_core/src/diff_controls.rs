//! Shared controls for comparing files and reviewing local Git changes.

use gpui::{Action, FocusHandle};
use ui::{
    ButtonLike, Tooltip,
    islands::{tokens::scaled, toolbar},
    prelude::*,
};

pub fn diff_tool_button(
    name: &'static str,
    label: &'static str,
    disabled: bool,
    cx: &App,
) -> ButtonLike {
    diff_tool_button_with_id(name, name, label, disabled, cx)
        .tab_index(0isize)
        .when(name != "settings", |button| {
            button.tooltip(Tooltip::text(label))
        })
}

pub fn diff_action_button(
    name: &'static str,
    label: &'static str,
    disabled: bool,
    action: &dyn Action,
    editor_focus: &FocusHandle,
    cx: &App,
) -> ButtonLike {
    diff_tool_button_with_id(name, name, label, disabled, cx)
        .when(!disabled, |button| button.tab_index(0isize))
        .tooltip(Tooltip::for_action_title_in(label, action, editor_focus))
}

fn islands_diff_layout(cx: &App) -> bool {
    matches!(cx.theme().name.as_ref(), "Islands Light" | "Islands Dark")
}

/// Keep the same focusable element while switching the lock glyph and its label.
pub fn diff_read_only_button(locked: bool, immutable: bool, cx: &App) -> Option<ButtonLike> {
    if immutable && islands_diff_layout(cx) {
        return None;
    }
    let (icon, label) = if locked {
        ("locked", "Enable Editing")
    } else {
        ("unlocked", "Disable Editing")
    };
    Some(
        diff_tool_button_with_id("diff-read-only", icon, label, immutable, cx)
            .tooltip(Tooltip::text(label))
            .when(!immutable, |button| {
                button.tab_index(0isize).toggle_state(locked)
            }),
    )
}

fn diff_tool_button_with_id(
    id: &'static str,
    name: &'static str,
    label: &'static str,
    disabled: bool,
    cx: &App,
) -> ButtonLike {
    let folder = if name == "settings" {
        "jzedi_changes"
    } else {
        "jzedi_diff"
    };
    toolbar::asset_button(id, name, folder, disabled, cx).aria_label(label)
}

/// Keep both headings aligned with the actual split, including narrow windows
/// where the requested side-by-side presentation temporarily becomes unified.
pub fn diff_title_bar(
    base: String,
    local: String,
    path: Option<String>,
    locked: bool,
    split: Option<(f32, Pixels)>,
    cx: &App,
) -> Div {
    let colors = cx.theme().colors();
    let style = toolbar::style(cx);
    // DiffUtil.createTitle uses a four-point inset on each side.
    let title_inset = scaled(4.);
    let title_row = || {
        h_flex()
            .w_full()
            .min_w_0()
            .px(title_inset)
            .gap(style.group_gap)
            .overflow_hidden()
    };
    let lock = || {
        Icon::new(IconName::Lock)
            .size(IconSize::XSmall)
            .color(Color::Muted)
    };
    let local_lock = || {
        div()
            .flex_none()
            .debug_selector(|| "diff-file-local-lock".into())
            .child(lock())
    };
    let base_title = title_row()
        .child(
            div()
                .flex_none()
                .debug_selector(|| "diff-file-base-lock".into())
                .child(lock()),
        )
        .child(Label::new(base).size(LabelSize::Small).truncate())
        .when(split.is_none(), |row| {
            row.child(Label::new("→").size(LabelSize::Small).color(Color::Muted))
                .when(locked && islands_diff_layout(cx), |row| {
                    row.child(local_lock())
                })
                .child(Label::new(local.clone()).size(LabelSize::Small).truncate())
        })
        .when_some(path, |row, path| {
            row.child(
                Label::new(path)
                    .size(LabelSize::Small)
                    .color(Color::Muted)
                    .truncate(),
            )
        });

    let heading = h_flex()
        .debug_selector(|| "diff-file-titles".into())
        .h(style.row_height)
        .flex_none()
        .w_full()
        .overflow_hidden()
        .bg(colors.editor_background)
        .border_b_1()
        .border_color(colors.border_variant);

    if let Some((ratio, gutter_width)) = split {
        let pane = |fraction| {
            div()
                .min_w_0()
                .flex_shrink_1()
                .flex_basis(gpui::DefiniteLength::Fraction(fraction))
        };
        heading
            .child(pane(ratio).child(base_title))
            .child(div().w(gutter_width).flex_none())
            .child(
                pane(1.0 - ratio).child(
                    title_row()
                        .debug_selector(|| "diff-file-local-title".into())
                        .when(locked, |row| row.child(local_lock()))
                        .child(Label::new(local).size(LabelSize::Small).truncate()),
                ),
            )
    } else {
        heading.child(base_title)
    }
}
