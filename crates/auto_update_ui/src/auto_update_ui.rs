use std::sync::Arc;

use agent_skills::GLOBAL_SKILLS_DIR_DISPLAY;
use auto_update::{AutoUpdater, release_notes_url};
use client::zed_urls;
use db::kvp::Dismissable;
use editor::{Editor, MultiBuffer};
use gpui::{
    AnyWindowHandle, App, AsyncApp, DismissEvent, Entity, EventEmitter, FocusHandle, Focusable,
    TaskExt, WeakEntity, Window, WindowHandle, actions, prelude::*,
};
use language::Buffer;
use markdown_preview::markdown_preview_view::{MarkdownPreviewMode, MarkdownPreviewView};
use prompt_store::rules_to_skills_migration;
use release_channel::ReleaseChannel;
use semver::Version;
use ui::{AnnouncementToast, ListBulletItem, SkillsIllustration, prelude::*};
use util::{ResultExt as _, maybe};
use workspace::{
    MultiWorkspace, Workspace,
    item::ItemHandle,
    notifications::{
        Notification, NotificationId, SuppressEvent, show_app_notification,
        simple_message_notification::MessageNotification,
    },
    workspace_error::{ErrorAction, ErrorSeverity, WorkspaceError},
};
use zed_actions::ShowUpdateNotification;

actions!(
    auto_update,
    [
        /// Opens or focuses the release notes for the current version.
        ViewReleaseNotesLocally
    ]
);

pub fn init(cx: &mut App) {
    notify_if_app_was_updated(cx);
    cx.observe_new(|workspace: &mut Workspace, _window, cx| {
        workspace.register_action(|_, _: &ViewReleaseNotesLocally, window, cx| {
            let workspace = cx.entity().downgrade();
            let origin = window.window_handle();
            cx.defer(move |cx| {
                view_release_notes_locally(workspace, origin, cx);
            });
        });

        if matches!(
            ReleaseChannel::global(cx),
            ReleaseChannel::Nightly | ReleaseChannel::Dev
        ) {
            workspace.register_action(|_workspace, _: &ShowUpdateNotification, _window, cx| {
                show_update_notification(cx);
            });
        }
    })
    .detach();
}

fn notify_release_notes_failed_to_show(
    workspace: &mut Workspace,
    _window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let url = release_notes_url();

    struct ReleaseNotesError {
        url: String,
    }

    impl WorkspaceError for ReleaseNotesError {
        fn primary_message(&self) -> SharedString {
            "Couldn't load release notes".into()
        }
        fn severity(&self) -> ErrorSeverity {
            ErrorSeverity::Error
        }
        fn primary_action(&self) -> ErrorAction {
            ErrorAction::link("Open Jzedi Changelog", self.url.clone())
        }
    }

    workspace.show_error(ReleaseNotesError { url }, cx);
}

fn view_release_notes_locally(
    workspace: WeakEntity<Workspace>,
    origin: AnyWindowHandle,
    cx: &mut App,
) {
    let title = format!("Jzedi {} Changelog", auto_update::release_version());
    let preview_title = format!("Preview {title}");
    if let Some((target, owner, preview)) = find_open_release_notes(origin, &preview_title, cx) {
        target
            .update(cx, |multi_workspace, window, cx| {
                if multi_workspace.workspace() != &owner {
                    multi_workspace.activate(owner.clone(), None, window, cx);
                }
                owner.update(cx, |workspace, cx| {
                    workspace.activate_item(&preview, true, true, window, cx);
                });
                if AnyWindowHandle::from(target) != origin {
                    window.activate_window();
                }
            })
            .log_err();
        return;
    }

    let Some(workspace) = workspace.upgrade() else {
        recover_release_notes_from_closed_window(origin, &preview_title, cx);
        return;
    };
    let result = origin.update(cx, |_, window, cx| {
        workspace.update(cx, |workspace, cx| {
            load_release_notes_in_workspace(
                workspace,
                origin,
                title,
                preview_title.clone(),
                window,
                cx,
            )
        })
    });
    if result.is_err() && !recover_release_notes_from_closed_window(origin, &preview_title, cx) {
        result.log_err();
    }
}

fn recover_release_notes_from_closed_window(
    origin: AnyWindowHandle,
    preview_title: &str,
    cx: &mut App,
) -> bool {
    let windows = cx.windows();
    if windows.contains(&origin) {
        return false;
    }
    if find_open_release_notes(origin, preview_title, cx).is_none() {
        let survivor = cx
            .active_window()
            .into_iter()
            .chain(cx.window_stack().into_iter().flatten())
            .chain(windows)
            .filter(|handle| *handle != origin)
            .find_map(|handle| {
                let window = handle.downcast::<MultiWorkspace>()?.read(cx).ok()?;
                Some((handle, window.workspace().downgrade()))
            });
        if let Some((window, workspace)) = survivor {
            view_release_notes_locally(workspace, window, cx);
        } else {
            cx.open_url(&release_notes_url());
        }
    }
    true
}

fn load_release_notes_in_workspace(
    workspace: &mut Workspace,
    origin: AnyWindowHandle,
    title: String,
    preview_title: String,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    if !is_workspace_attached(window, cx) {
        return;
    }
    if let Some(preview) = release_notes_preview(workspace, &preview_title, cx) {
        if workspace.is_active_in_window() {
            workspace.activate_item(&preview, true, true, window, cx);
        }
        return;
    }
    let notes_request =
        auto_update::load_release_notes_for_preview(workspace.client().http_client(), cx);
    let markdown = workspace
        .app_state()
        .languages
        .language_for_name("Markdown");

    cx.spawn_in(window, async move |workspace, cx| {
        let markdown = markdown.await.log_err();
        let res: Option<bool> = maybe!(async {
            let notes = notes_request.clone().await.log_err()?;
            let language_registry = workspace
                .read_with(cx, |workspace, cx| {
                    workspace.project().read(cx).languages().clone()
                })
                .ok()?;
            // Release notes belong to this client even when its workspace
            // uses a disconnected or shared project.
            let buffer = cx.new(|cx| {
                let mut buffer = Buffer::local(notes.body.clone(), cx);
                if let Some(markdown) = markdown {
                    buffer.set_language(Some(markdown), cx);
                }
                buffer
            });

            let buffer = cx.new(|cx| MultiBuffer::singleton(buffer, cx).with_title(title));

            if AsyncApp::update(cx, |cx| {
                find_open_release_notes(origin, &preview_title, cx).is_some()
            }) {
                return Some(true);
            }

            let ws_handle = workspace.clone();
            workspace
                .update_in(cx, |workspace, window, cx| {
                    if !is_workspace_attached(window, cx)
                        || release_notes_preview(workspace, &preview_title, cx).is_some()
                    {
                        return false;
                    }
                    let editor = cx.new(|cx| Editor::for_multibuffer(buffer, None, window, cx));
                    let markdown_preview: Entity<MarkdownPreviewView> = MarkdownPreviewView::new(
                        MarkdownPreviewMode::Default,
                        editor,
                        ws_handle,
                        language_registry,
                        window,
                        cx,
                    );
                    // The click belongs to its original workspace, even if the
                    // user has moved to another project while the notes loaded.
                    let focus =
                        workspace.is_active_in_window() && !workspace.has_active_modal(window, cx);
                    workspace.add_item_to_active_pane(
                        Box::new(markdown_preview),
                        None,
                        focus,
                        window,
                        cx,
                    );
                    cx.notify();
                    true
                })
                .ok()
        })
        .await;
        if res != Some(true)
            && !AsyncApp::update(cx, |cx| {
                // Keep notes_request alive during the handoff so the surviving
                // workspace reuses the result, including a transport failure.
                find_open_release_notes(origin, &preview_title, cx).is_some()
                    || recover_release_notes_from_closed_window(origin, &preview_title, cx)
            })
            && res.is_none()
        {
            workspace
                .update_in(cx, |workspace, window, cx| {
                    if is_workspace_attached(window, cx) {
                        notify_release_notes_failed_to_show(workspace, window, cx);
                    }
                })
                .log_err();
        }
        drop(notes_request);
    })
    .detach();
}

fn is_workspace_attached(window: &Window, cx: &Context<Workspace>) -> bool {
    window
        .root::<MultiWorkspace>()
        .flatten()
        .is_none_or(|root| {
            root.read(cx)
                .workspaces()
                .any(|workspace| workspace.entity_id() == cx.entity_id())
        })
}

fn find_open_release_notes(
    origin: AnyWindowHandle,
    preview_title: &str,
    cx: &App,
) -> Option<(
    WindowHandle<MultiWorkspace>,
    Entity<Workspace>,
    Entity<MarkdownPreviewView>,
)> {
    let other_windows = cx.windows().into_iter().filter(|handle| *handle != origin);
    std::iter::once(origin)
        .chain(other_windows)
        .filter_map(|handle| handle.downcast::<MultiWorkspace>())
        .find_map(|handle| {
            let multi_workspace = handle.read(cx).ok()?;
            std::iter::once(multi_workspace.workspace())
                .chain(multi_workspace.workspaces())
                .find_map(|workspace| {
                    let preview = release_notes_preview(workspace.read(cx), preview_title, cx)?;
                    Some((handle, workspace.clone(), preview))
                })
        })
}

fn release_notes_preview(
    workspace: &Workspace,
    preview_title: &str,
    cx: &App,
) -> Option<Entity<MarkdownPreviewView>> {
    workspace
        .items_of_type::<MarkdownPreviewView>(cx)
        .find(|preview| {
            preview.project_path(cx).is_none()
                && preview.tab_content_text(0, cx).as_ref() == preview_title
        })
}

#[derive(Clone)]
struct AnnouncementContent {
    heading: SharedString,
    description: SharedString,
    bullet_items: Vec<SharedString>,
    primary_action_label: SharedString,
    secondary_action_label: SharedString,
    primary_action_url: Option<SharedString>,
    primary_action_callback: Option<Arc<dyn Fn(&mut Window, &mut App) + Send + Sync>>,
    secondary_action_url: Option<SharedString>,
    on_dismiss: Option<Arc<dyn Fn(&mut App) + Send + Sync>>,
}

struct SkillsAnnouncement;

impl Dismissable for SkillsAnnouncement {
    const KEY: &'static str = "skills_announcement_dismissed";
}

fn announcement_for_version(version: &Version, cx: &App) -> Option<AnnouncementContent> {
    let version_with_skills = match ReleaseChannel::global(cx) {
        ReleaseChannel::Stable => Version::new(1, 4, 0),
        ReleaseChannel::Dev | ReleaseChannel::Nightly | ReleaseChannel::Preview => {
            Version::new(1, 4, 0)
        }
    };

    if *version >= version_with_skills && !SkillsAnnouncement::dismissed(cx) {
        // Only mention the Rules → Skills migration if the user actually
        // had Rules that got migrated. New users (and existing users who
        // never created a Rule) would otherwise be confused by a bullet
        // referring to "your rules" that don't exist.
        let migrated_anything =
            rules_to_skills_migration::migration_result().is_some_and(|result| !result.is_empty());

        let mut bullet_items: Vec<SharedString> = Vec::with_capacity(3);
        bullet_items
            .push(format!("Skills live in {GLOBAL_SKILLS_DIR_DISPLAY}/<name>/SKILL.md").into());
        bullet_items.push("Type / to manually invoke a skill".into());
        if migrated_anything {
            bullet_items.push(
                "The Rules Library is making way for skills: your default rules are now in a global AGENTS.md, and your other rules have been converted to skills".into(),
            );
        }

        Some(AnnouncementContent {
            heading: "Introducing Skills Support".into(),
            description: "Extend the agent with focused instructions and domain knowledge.".into(),
            bullet_items,
            primary_action_label: "Try Now".into(),
            secondary_action_label: "Read Documentation".into(),
            primary_action_url: None,
            primary_action_callback: Some(Arc::new(move |window, cx| {
                window.dispatch_action(Box::new(zed_actions::assistant::FocusAgent), cx);
            })),
            on_dismiss: Some(Arc::new(|cx| SkillsAnnouncement::set_dismissed(true, cx))),
            secondary_action_url: Some(zed_urls::skills_docs(cx).into()),
        })
    } else {
        None
    }
}

struct AnnouncementToastNotification {
    focus_handle: FocusHandle,
    content: AnnouncementContent,
}

impl AnnouncementToastNotification {
    fn new(content: AnnouncementContent, cx: &mut App) -> Self {
        Self {
            focus_handle: cx.focus_handle(),
            content,
        }
    }

    fn dismiss(&mut self, cx: &mut Context<Self>) {
        cx.emit(DismissEvent);
        if let Some(on_dismiss) = &self.content.on_dismiss {
            on_dismiss(cx);
        }
    }
}

impl Focusable for AnnouncementToastNotification {
    fn focus_handle(&self, _cx: &App) -> FocusHandle {
        self.focus_handle.clone()
    }
}

impl EventEmitter<DismissEvent> for AnnouncementToastNotification {}
impl EventEmitter<SuppressEvent> for AnnouncementToastNotification {}
impl Notification for AnnouncementToastNotification {}

impl Render for AnnouncementToastNotification {
    fn render(&mut self, _window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        AnnouncementToast::new()
            .illustration(SkillsIllustration::new())
            .heading(self.content.heading.clone())
            .description(self.content.description.clone())
            .bullet_items(
                self.content
                    .bullet_items
                    .iter()
                    .map(|item| ListBulletItem::new(item.clone())),
            )
            .primary_action_label(self.content.primary_action_label.clone())
            .secondary_action_label(self.content.secondary_action_label.clone())
            .primary_on_click(cx.listener({
                let url = self.content.primary_action_url.clone();
                let callback = self.content.primary_action_callback.clone();
                move |this, _, window, cx| {
                    telemetry::event!("Skills Announcement Main Click");
                    if let Some(callback) = &callback {
                        callback(window, cx);
                    }
                    if let Some(url) = &url {
                        cx.open_url(url);
                    }
                    this.dismiss(cx);
                }
            }))
            .secondary_on_click(cx.listener({
                let url = self.content.secondary_action_url.clone();
                move |_, _, _window, cx| {
                    telemetry::event!("Skills Announcement Secondary Click");
                    if let Some(url) = &url {
                        cx.open_url(url);
                    }
                }
            }))
            .dismiss_on_click(cx.listener(|this, _, _window, cx| {
                telemetry::event!("Skills Announcement Dismiss");
                this.dismiss(cx);
            }))
    }
}

struct UpdateNotification;

fn show_update_notification(cx: &mut App) {
    let Some(updater) = AutoUpdater::get(cx) else {
        return;
    };

    let mut version = updater.read(cx).current_version();
    version.pre = semver::Prerelease::EMPTY;
    version.build = semver::BuildMetadata::EMPTY;
    let url = release_notes_url();

    if let Some(content) = announcement_for_version(&version, cx) {
        show_app_notification(
            NotificationId::unique::<SkillsAnnouncement>(),
            cx,
            move |cx| cx.new(|cx| AnnouncementToastNotification::new(content.clone(), cx)),
        );
    }
    show_app_notification(
        NotificationId::unique::<UpdateNotification>(),
        cx,
        move |cx| {
            let url = url.clone();
            let workspace = cx.entity().downgrade();
            cx.new(|cx| {
                MessageNotification::new(format!("Jzedi updated to {version}"), cx)
                    .primary_message("View Changelog")
                    .history_link("View Changelog", url.clone())
                    .primary_on_click(move |window, cx| {
                        let source = window.window_handle();
                        let workspace = workspace.clone();
                        cx.defer(move |cx| {
                            if workspace.upgrade().is_some() {
                                view_release_notes_locally(workspace, source, cx);
                            } else {
                                let preview_title = format!(
                                    "Preview Jzedi {} Changelog",
                                    auto_update::release_version()
                                );
                                if !recover_release_notes_from_closed_window(
                                    source,
                                    &preview_title,
                                    cx,
                                ) {
                                    cx.open_url(&release_notes_url());
                                }
                            }
                        });
                    })
                    .show_suppress_button(false)
            })
        },
    );
}

/// Announces a packaged update in every workspace once for the current profile.
pub fn notify_if_app_was_updated(cx: &mut App) {
    let Some(updater) = AutoUpdater::get(cx) else {
        return;
    };
    let pending = updater.read(cx).take_update_notification(cx);
    cx.spawn(async move |cx| {
        if pending.await? {
            cx.update(show_update_notification);
        }
        anyhow::Ok(())
    })
    .detach_and_log_err(cx);
}
