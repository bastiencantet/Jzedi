//! Shared controls for comparing files and reviewing local Git changes.

use editor::{DiffHighlightMode, SplittableEditor, actions::ToggleSoftWrap};
use gpui::{Action, Context, Entity, FocusHandle, Subscription};
use settings::ShowWhitespaceSetting;
use std::{cell::Cell, rc::Rc};
use ui::{
    ButtonLike, ContextMenu, IconPosition, PopoverMenu, Tooltip,
    islands::{
        tokens::{ICON_SIZE, scaled},
        toolbar,
    },
    prelude::*,
};

gpui::actions!(
    diff,
    [
        /// Toggle the line numbers of the current diff without changing editor preferences.
        ToggleDiffLineNumbers,
        /// Toggle whitespace markers in the current comparison.
        ToggleDiffWhitespaces,
        /// Restore the configured whitespace policy in the current comparison.
        ResetDiffWhitespaces,
    ]
);

/// Owns the display override for one comparison. A newly split base editor
/// inherits the override without writing the shared settings store.
pub struct DiffLineNumbers {
    editor: Entity<SplittableEditor>,
    override_value: Rc<Cell<Option<bool>>>,
    _split_observation: Subscription,
}

impl DiffLineNumbers {
    pub fn new<T: 'static>(editor: Entity<SplittableEditor>, cx: &mut Context<T>) -> Self {
        let override_value = Rc::new(Cell::new(None));
        let split_observation = cx.observe(&editor, {
            let override_value = override_value.clone();
            let mut last_lhs = None;
            move |_, editor, cx| {
                let lhs = editor.read(cx).lhs_editor().cloned();
                let lhs_id = lhs.as_ref().map(Entity::entity_id);
                if last_lhs != lhs_id {
                    last_lhs = lhs_id;
                    if let (Some(visible), Some(lhs)) = (override_value.get(), lhs) {
                        lhs.update(cx, |lhs, cx| lhs.set_show_line_numbers(visible, cx));
                    }
                }
            }
        });
        Self {
            editor,
            override_value,
            _split_observation: split_observation,
        }
    }

    pub fn visible(&self, cx: &App) -> bool {
        self.editor
            .read(cx)
            .rhs_editor()
            .read(cx)
            .line_numbers_enabled(cx)
    }

    pub fn toggle(&self, cx: &mut App) {
        let visible = !self.visible(cx);
        self.override_value.set(Some(visible));
        self.editor.update(cx, |editor, cx| {
            editor.update_editors(cx, |pane, cx| pane.set_show_line_numbers(visible, cx));
            cx.notify();
        });
    }
}

pub fn diff_line_numbers_button(
    id: &'static str,
    available: bool,
    visible: bool,
    focus: &FocusHandle,
) -> ButtonLike {
    toolbar::icon_button(id)
        .debug_selector(move || id.into())
        .disabled(!available)
        .toggle_state(available && visible)
        .aria_label("Show Line Numbers")
        .when(available, |button| button.tab_index(0isize))
        .tooltip(Tooltip::for_action_title_in(
            "Show Line Numbers",
            &ToggleDiffLineNumbers,
            focus,
        ))
        .child(Icon::new(IconName::Hash).size(IconSize::Custom(toolbar::icon_size())))
}

pub fn diff_soft_wrap_button(
    id: &'static str,
    available: bool,
    enabled: bool,
    focus: &FocusHandle,
    cx: &App,
) -> ButtonLike {
    diff_tool_button_with_id(id, "softWrap", "Toggle Soft Wraps", !available, cx)
        .debug_selector(move || id.into())
        .toggle_state(available && enabled)
        .when(available, |button| button.tab_index(0isize))
        .tooltip(Tooltip::for_action_title_in(
            "Toggle Soft Wraps",
            &ToggleSoftWrap,
            focus,
        ))
}

/// Choose an explicit policy independently of the editor's configured default.
pub fn toggled_diff_whitespace(editor: &SplittableEditor, cx: &App) -> ShowWhitespaceSetting {
    match editor.rhs_editor().read(cx).whitespace_setting(cx) {
        ShowWhitespaceSetting::All => ShowWhitespaceSetting::None,
        _ => ShowWhitespaceSetting::All,
    }
}

pub fn diff_whitespace_entries(
    menu: ContextMenu,
    available: bool,
    current: Option<ShowWhitespaceSetting>,
    change: impl Fn(Option<ShowWhitespaceSetting>, &mut App) + 'static,
) -> ContextMenu {
    let change = Rc::new(change);
    [
        ("Show Whitespaces", Some(ShowWhitespaceSetting::All)),
        ("Hide Whitespaces", Some(ShowWhitespaceSetting::None)),
        ("Use Editor Whitespace Setting", None),
    ]
    .into_iter()
    .fold(menu, |menu, (label, setting)| {
        let change = change.clone();
        menu.toggleable_entry_disabled_when(
            label,
            available && current == setting,
            !available,
            IconPosition::Start,
            None,
            move |_, cx| change(setting, cx),
        )
    })
}

pub fn diff_highlight_entries(
    menu: ContextMenu,
    available: bool,
    current: DiffHighlightMode,
    change: impl Fn(DiffHighlightMode, &mut App) + 'static,
) -> ContextMenu {
    let change = Rc::new(change);
    [
        ("Highlight lines", DiffHighlightMode::Lines),
        ("Highlight words", DiffHighlightMode::Words),
    ]
    .into_iter()
    .fold(menu, |menu, (label, mode)| {
        let change = change.clone();
        menu.toggleable_entry_disabled_when(
            label,
            available && current == mode,
            !available,
            IconPosition::Start,
            None,
            move |_, cx| change(mode, cx),
        )
    })
}

pub fn diff_whitespace_dropdown(
    id: &'static str,
    available: bool,
    current: Option<ShowWhitespaceSetting>,
    change: impl Fn(Option<ShowWhitespaceSetting>, &mut App) + 'static,
) -> PopoverMenu<ContextMenu> {
    let change = Rc::new(change);
    diff_display_dropdown(id, available, "Whitespace Display", move |menu| {
        let change = change.clone();
        diff_whitespace_entries(menu, true, current, move |setting, cx| change(setting, cx))
    })
}

pub fn diff_display_dropdown(
    id: &'static str,
    available: bool,
    label: &'static str,
    build_entries: impl Fn(ContextMenu) -> ContextMenu + 'static,
) -> PopoverMenu<ContextMenu> {
    PopoverMenu::new(id)
        .trigger_with_tooltip(
            toolbar::icon_button((gpui::ElementId::from(id), "trigger"))
                .debug_selector(move || id.into())
                .disabled(!available)
                .aria_label(label)
                .when(available, |button| button.tab_index(0isize))
                .child(Icon::new(IconName::Space).size(IconSize::Custom(toolbar::icon_size()))),
            Tooltip::text(label),
        )
        .anchor(gpui::Anchor::TopRight)
        .menu(move |window, cx| {
            available.then(|| ContextMenu::build(window, cx, |menu, _, _| build_entries(menu)))
        })
}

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
        .debug_selector(|| format!("{name}-diff-action"))
        .when(!disabled, |button| button.tab_index(0isize))
        .tooltip(Tooltip::for_action_title_in(label, action, editor_focus))
}

/// Comparison status shares the toolbar row when space permits.
pub fn diff_hunk_status(count: usize) -> Div {
    let label = match count {
        0 => "No differences".to_owned(),
        1 => "1 difference".to_owned(),
        _ => format!("{count} differences"),
    };
    h_flex()
        .debug_selector(|| "diff-hunk-status".into())
        .flex_none()
        .px(scaled(2.))
        .child(
            div()
                .debug_selector(move || format!("diff-hunk-status-{count}"))
                .child(
                    Label::new(label)
                        .size(LabelSize::Small)
                        .color(Color::Muted)
                        .single_line(),
                ),
        )
}

/// Keep deferred toolbar actions on the diff and window that received the click.
pub fn dispatch_diff_toolbar_action(
    focus: FocusHandle,
    action: &dyn Action,
    window: &mut Window,
    cx: &mut App,
) {
    focus.focus(window, cx);
    let action = action.boxed_clone();
    window.defer(cx, move |window, cx| {
        if focus.is_focused(window) {
            focus.dispatch_action(action.as_ref(), window, cx);
        }
    });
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
    let islands = islands_diff_layout(cx);
    let filename_size = if islands {
        LabelSize::Default
    } else {
        LabelSize::Small
    };
    let lock_size = if islands {
        IconSize::Custom(scaled(ICON_SIZE))
    } else {
        IconSize::XSmall
    };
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
            .size(lock_size)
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
        .child(Label::new(base).size(filename_size).truncate())
        .when(split.is_none(), |row| {
            row.child(Label::new("→").size(LabelSize::Small).color(Color::Muted))
                .when(locked && islands, |row| row.child(local_lock()))
                .child(Label::new(local.clone()).size(filename_size).truncate())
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
            .child(
                div()
                    .debug_selector(|| "diff-file-title-divider".into())
                    .w(gutter_width)
                    .h_full()
                    .flex_none()
                    .bg(colors.editor_gutter_background),
            )
            .child(
                pane(1.0 - ratio).child(
                    title_row()
                        .debug_selector(|| "diff-file-local-title".into())
                        .when(locked, |row| row.child(local_lock()))
                        .child(Label::new(local).size(filename_size).truncate()),
                ),
            )
    } else {
        heading.child(base_title)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gpui::TestAppContext;
    use settings::SettingsStore;

    struct DiffTitles;

    impl Render for DiffTitles {
        fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
            theme_settings::setup_ui_font(window, cx);
            diff_title_bar(
                "baseline.ts".into(),
                "summary.ts".into(),
                None,
                true,
                Some((0.5, px(48.))),
                cx,
            )
        }
    }

    #[gpui::test]
    fn test_diff_title_lock_size_preserves_header_and_split_at_both_zooms(cx: &mut TestAppContext) {
        let default_theme = cx.update(|cx| {
            let store = SettingsStore::test(cx);
            cx.set_global(store);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.theme().name.clone()
        });
        let (view, cx) = cx.add_window_view(|_, _| DiffTitles);
        cx.simulate_resize(gpui::size(px(390.), px(420.)));

        for (theme, islands) in [
            ("Islands Light", true),
            ("Islands Dark", true),
            (default_theme.as_ref(), false),
        ] {
            for rem in [13., 19.5] {
                view.update_in(cx, |_, _, cx| {
                    cx.update_global::<SettingsStore, _>(|store, cx| {
                        store.update_user_settings(cx, |settings| {
                            settings.theme.theme = Some(settings::ThemeSelection::Static(
                                settings::ThemeName(theme.into()),
                            ));
                        });
                    });
                    theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                });
                cx.run_until_parked();
                let header = cx.debug_bounds("diff-file-titles").expect("heading");
                let local = cx
                    .debug_bounds("diff-file-local-title")
                    .expect("local title");
                let expected_icon = if islands {
                    scaled(16.)
                } else {
                    IconSize::XSmall.rems()
                }
                .to_pixels(px(rem));
                for (id, left) in [
                    ("diff-file-base-lock", header.left()),
                    ("diff-file-local-lock", local.left()),
                ] {
                    let lock = cx.debug_bounds(id).expect("read-only marker");
                    assert!(
                        (lock.size.width - expected_icon).abs() <= px(0.5),
                        "{id}: {lock:?}"
                    );
                    assert!(
                        (lock.size.height - expected_icon).abs() <= px(0.5),
                        "{id}: {lock:?}"
                    );
                    assert!((lock.left() - left - scaled(4.).to_pixels(px(rem))).abs() <= px(0.5));
                    assert!(lock.top() >= header.top() && lock.bottom() <= header.bottom());
                }
                assert!((local.left() - header.center().x - px(24.)).abs() <= px(0.5));
                assert!(local.right() <= header.right());
            }
        }
    }
}
