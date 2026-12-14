use std::collections::VecDeque;

use gpui::{Action, EntityId, EventEmitter, FocusHandle, Focusable, WeakEntity};
use ui::{
    Tooltip,
    islands::{tokens, toolbar},
    prelude::*,
};

use super::{NotificationHistoryLink, NotificationSummary};
use crate::{
    ClearAllNotifications, ToggleNotifications, Workspace,
    dock::{DockPosition, Panel, PanelEvent},
};

const HISTORY_LIMIT: usize = 100;

struct HistoryEntry {
    entity: EntityId,
    message: SharedString,
    time: SharedString,
    link: Option<NotificationHistoryLink>,
}

pub(crate) struct NotificationCenter {
    workspace: WeakEntity<Workspace>,
    focus: FocusHandle,
    history: VecDeque<HistoryEntry>,
    unread: bool,
}

impl NotificationCenter {
    pub(crate) fn new(workspace: WeakEntity<Workspace>, cx: &mut App) -> Self {
        Self {
            workspace,
            focus: cx.focus_handle(),
            history: VecDeque::new(),
            unread: false,
        }
    }

    pub(super) fn record(
        &mut self,
        entity: EntityId,
        summary: Option<NotificationSummary>,
        cx: &mut Context<Self>,
    ) {
        if let Some(NotificationSummary { message, link }) = summary {
            self.history.retain(|entry| entry.entity != entity);
            self.history.push_front(HistoryEntry {
                entity,
                message,
                time: chrono::Local::now().format("%H:%M").to_string().into(),
                link,
            });
            self.history.truncate(HISTORY_LIMIT);
        }
        self.unread = true;
        cx.notify();
    }

    pub(crate) fn mark_read(&mut self, cx: &mut Context<Self>) {
        if self.unread {
            self.unread = false;
            cx.notify();
        }
    }

    pub(super) fn clear(&mut self, cx: &mut Context<Self>) {
        self.history.clear();
        self.unread = false;
        cx.notify();
    }
}

impl EventEmitter<PanelEvent> for NotificationCenter {}

impl Focusable for NotificationCenter {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}

impl Panel for NotificationCenter {
    fn persistent_name() -> &'static str {
        "Notifications"
    }
    fn panel_key() -> &'static str {
        "NotificationCenter"
    }
    fn activation_priority(&self) -> u32 {
        76
    }
    fn position(&self, _: &Window, _: &App) -> DockPosition {
        DockPosition::Right
    }
    fn position_is_valid(&self, position: DockPosition) -> bool {
        position == DockPosition::Right
    }
    fn set_position(&mut self, _: DockPosition, _: &mut Window, _: &mut Context<Self>) {}
    fn default_size(&self, _: &Window, _: &App) -> Pixels {
        px(360.)
    }
    fn icon(&self, _: &Window, _: &App) -> Option<IconName> {
        Some(if self.unread {
            IconName::BellDot
        } else {
            IconName::Bell
        })
    }
    fn icon_tooltip(&self, _: &Window, _: &App) -> Option<&'static str> {
        Some("Notifications")
    }
    fn toggle_action(&self) -> Box<dyn Action> {
        Box::new(ToggleNotifications)
    }
}

impl Render for NotificationCenter {
    fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        self.mark_read(cx);
        let live = self
            .workspace
            .upgrade()
            .map(|workspace| {
                workspace
                    .read(cx)
                    .notifications
                    .iter()
                    .rev()
                    .map(|(_, view)| view.clone())
                    .collect::<Vec<_>>()
            })
            .unwrap_or_default();
        let empty = live.is_empty() && self.history.is_empty();
        let archived = self
            .history
            .iter()
            .filter(|entry| !live.iter().any(|view| view.entity_id() == entry.entity))
            .map(|entry| {
                v_flex()
                    .debug_selector(|| "notification-history-row".into())
                    .p(tokens::scaled(tokens::SPACING_MD))
                    .gap(toolbar::button_gap())
                    .border_b_1()
                    .border_color(cx.theme().colors().border_variant)
                    .child(
                        Label::new(entry.time.clone())
                            .color(Color::Muted)
                            .size(LabelSize::Small),
                    )
                    .child(Label::new(entry.message.clone()))
                    .when_some(entry.link.clone(), |row, link| {
                        row.child(
                            h_flex().child(
                                Button::new(
                                    ("notification-link", entry.entity),
                                    link.label.clone(),
                                )
                                .debug_selector(|| format!("notification-history-{}", link.label))
                                .style(ButtonStyle::Subtle)
                                .size(ButtonSize::Compact)
                                .label_size(LabelSize::Small)
                                .color(Color::Accent)
                                .aria_role(gpui::Role::Link)
                                .tab_index(0isize)
                                .on_click(move |_, window, cx| {
                                    if let Some(action) = &link.action {
                                        action(window, cx);
                                    } else {
                                        cx.open_url(&link.url);
                                    }
                                }),
                            ),
                        )
                    })
            })
            .collect::<Vec<_>>();
        v_flex()
            .id("notification-center")
            .track_focus(&self.focus)
            .tab_group()
            .size_full()
            .child(
                h_flex()
                    .debug_selector(|| "notification-center-header".into())
                    .px_2()
                    .py_1()
                    .justify_between()
                    .child(Label::new("Notifications"))
                    .child(
                        IconButton::new("clear-notifications", IconName::Trash)
                            .aria_label("Clear All Notifications")
                            .tooltip(Tooltip::text("Clear All Notifications"))
                            .disabled(empty)
                            .when(!empty, |button| button.tab_index(1isize))
                            .on_click(|_, window, cx| {
                                window.dispatch_action(Box::new(ClearAllNotifications), cx)
                            }),
                    ),
            )
            .child(
                v_flex()
                    .id("notification-timeline")
                    .flex_1()
                    .min_h_0()
                    .overflow_y_scroll()
                    .p_2()
                    .gap_1()
                    .when(empty, |timeline| {
                        timeline.child(Label::new("No notifications").color(Color::Muted))
                    })
                    .children(live)
                    .children(archived),
            )
    }
}

#[cfg(test)]
mod tests {
    use fs::FakeFs;
    use gpui::{AppContext as _, TestAppContext};
    use project::Project;

    use super::*;
    use crate::{
        notifications::{NotificationId, simple_message_notification::MessageNotification},
        tests::init_test,
    };

    #[gpui::test]
    async fn dismissed_notice_keeps_its_changelog_until_the_history_is_cleared(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        cx.update(|cx| {
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
        });
        let project = Project::test(FakeFs::new(cx.executor()), [], cx).await;
        let (workspace, cx) =
            cx.add_window_view(|window, cx| Workspace::test_new(project, window, cx));
        let invoked = std::rc::Rc::new(std::cell::Cell::new(0));
        workspace.update(cx, |workspace, cx| {
            workspace.clear_all_notifications(cx);
            let id = NotificationId::named("update".into());
            workspace.show_notification(id.clone(), cx, |cx| {
                cx.new(|cx| {
                    let invoked = invoked.clone();
                    MessageNotification::new("Updated Jzedi", cx).history_link_with_action(
                        "View Changelog",
                        "https://example.com/releases/v1",
                        move |_, _| invoked.set(invoked.get() + 1),
                    )
                })
            });
            assert!(workspace.notification_center.read(cx).unread);
            workspace.dismiss_notification(&id, cx);
            assert!(workspace.notifications.is_empty());
            let center = workspace.notification_center.read(cx);
            assert_eq!(center.history.len(), 1);
            let entry = center.history.front().unwrap();
            assert_eq!(entry.message.as_ref(), "Updated Jzedi");
            assert_eq!(
                entry.link.as_ref().unwrap().url.as_ref(),
                "https://example.com/releases/v1"
            );
            workspace
                .notification_center
                .update(cx, |center, cx| center.mark_read(cx));
            assert!(!workspace.notification_center.read(cx).unread);
            assert_eq!(workspace.notification_center.read(cx).history.len(), 1);
        });
        cx.simulate_resize(gpui::size(gpui::px(520.), gpui::px(600.)));
        cx.dispatch_action(ToggleNotifications);
        cx.run_until_parked();
        for (theme, rem) in [("Islands Light", 13.), ("Islands Dark", 19.5)] {
            cx.update(|_, cx| {
                use gpui::UpdateGlobal as _;
                cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                    });
                });
                theme_settings::adjust_ui_font_size(cx, |_| gpui::px(rem));
            });
            cx.run_until_parked();
            cx.update(|_, cx| assert_eq!(cx.theme().name.as_ref(), theme));
            let header = cx.debug_bounds("notification-center-header").unwrap();
            let clear = cx.debug_bounds("ICON-Trash").unwrap();
            assert!(header.contains(&clear.origin));
            assert!(clear.right() <= header.right());
            assert!(clear.bottom() <= header.bottom());
            let row = cx.debug_bounds("notification-history-row").unwrap();
            let link = cx
                .debug_bounds("notification-history-View Changelog")
                .unwrap();
            let inset = gpui::px(8. * rem / 13.);
            assert!((link.left() - row.left() - inset).abs() <= gpui::px(0.5));
            assert!((link.size.height - gpui::px(20. * rem / 13.)).abs() <= gpui::px(0.5));
            assert!(link.right() < row.right() - inset);
            assert!(link.bottom() <= row.bottom());
        }
        let center = workspace.read_with(cx, |workspace, _| workspace.notification_center.clone());
        cx.update(|window, cx| {
            assert!(center.focus_handle(cx).is_focused(window));
            window.focus_next(cx);
        });
        cx.run_until_parked();
        cx.update(|window, cx| {
            assert!(center.focus_handle(cx).contains_focused(window, cx));
        });
        cx.simulate_keystrokes("enter enter");
        assert_eq!(invoked.get(), 2);

        cx.update(|window, cx| window.focus_next(cx));
        cx.run_until_parked();
        cx.update(|window, cx| {
            let focus = center.focus_handle(cx);
            assert!(focus.contains_focused(window, cx));
            assert!(!focus.is_focused(window));
        });
        cx.simulate_keystrokes("enter");
        cx.run_until_parked();
        assert_eq!(
            invoked.get(),
            2,
            "Clear All must not invoke the history link"
        );
        assert!(cx.debug_bounds("notification-history-row").is_none());
        cx.update(|window, cx| {
            assert!(center.read(cx).history.is_empty());
            assert!(center.focus_handle(cx).is_focused(window));
        });
    }
}
