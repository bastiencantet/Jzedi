use std::{collections::HashMap, rc::Rc, sync::Arc};

use agent_skills::GLOBAL_SKILLS_DIR_DISPLAY;
use auto_update::{AutoUpdater, release_notes_url};
use client::zed_urls;
use db::kvp::Dismissable;
use editor::{Editor, MultiBuffer};
use gpui::{
    AnyWindowHandle, App, AsyncApp, DismissEvent, Entity, EntityId, EventEmitter, FocusHandle,
    Focusable, Global, TaskExt, WeakEntity, WeakFocusHandle, Window, actions, prelude::*,
};
use language::Buffer;
use markdown_preview::markdown_preview_view::{MarkdownPreviewMode, MarkdownPreviewView};
use prompt_store::rules_to_skills_migration;
use release_channel::ReleaseChannel;
use semver::Version;
use ui::{AnnouncementToast, ListBulletItem, SkillsIllustration, prelude::*};
use util::ResultExt as _;
use workspace::{
    MultiWorkspace, Workspace,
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
                view_release_notes_locally(workspace, origin, true, cx);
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
    fn secondary_action(&self) -> Option<ErrorAction> {
        Some(ErrorAction::new("Retry Changelog", ViewReleaseNotesLocally))
    }
}

#[derive(Default)]
struct ReleaseNotesPreviews(HashMap<EntityId, ReleaseNotesPreview>);

impl Global for ReleaseNotesPreviews {}

struct ReleaseNotesPreview {
    owner: WeakEntity<Workspace>,
    version: &'static str,
    state: PreviewState,
}

#[derive(Clone)]
struct ReleaseNotesTarget {
    pane: EntityId,
    focus: Option<WeakFocusHandle>,
    active_item: Option<EntityId>,
}

enum PreviewState {
    Loading {
        token: Rc<()>,
        target: ReleaseNotesTarget,
    },
    Open(WeakEntity<MarkdownPreviewView>),
}

fn view_release_notes_locally(
    workspace: WeakEntity<Workspace>,
    origin: AnyWindowHandle,
    retarget_pending: bool,
    cx: &mut App,
) {
    if recover_release_notes_from_closed_workspace(origin, &workspace, cx) {
        return;
    }
    let Some(source) = workspace.upgrade() else {
        return;
    };
    origin
        .update(cx, |_, window, cx| {
            source.update(cx, |workspace, cx| {
                load_release_notes_in_workspace(workspace, window, retarget_pending, cx);
            });
        })
        .log_err();
}

fn recover_release_notes_from_closed_workspace(
    origin: AnyWindowHandle,
    source: &WeakEntity<Workspace>,
    cx: &mut App,
) -> bool {
    let windows = cx.windows();
    let survivor = if windows.contains(&origin) {
        let Some(multi) = origin
            .downcast::<MultiWorkspace>()
            .and_then(|handle| handle.read(cx).ok())
        else {
            return false;
        };
        if multi.workspaces().any(|workspace| workspace == source) {
            return false;
        }
        Some((origin, multi.workspace().downgrade()))
    } else {
        cx.active_window()
            .into_iter()
            .chain(cx.window_stack().into_iter().flatten())
            .chain(windows)
            .filter(|handle| *handle != origin)
            .find_map(|handle| {
                let window = handle.downcast::<MultiWorkspace>()?.read(cx).ok()?;
                Some((handle, window.workspace().downgrade()))
            })
    };

    if let Some((window, workspace)) = survivor {
        let version = auto_update::release_version();
        let has_preview = workspace.upgrade().is_some_and(|workspace| {
            registered_preview(workspace.read(cx), workspace.entity_id(), version, cx).is_some()
        });
        if !has_preview {
            view_release_notes_locally(workspace, window, false, cx);
        }
    } else {
        cx.open_url(&release_notes_url());
    }
    true
}

fn registered_preview(
    workspace: &Workspace,
    id: EntityId,
    version: &str,
    cx: &App,
) -> Option<Entity<MarkdownPreviewView>> {
    let entry = cx.try_global::<ReleaseNotesPreviews>()?.0.get(&id)?;
    let PreviewState::Open(preview) = &entry.state else {
        return None;
    };
    let preview = preview.upgrade()?;
    (entry.version == version
        && workspace
            .items_of_type::<MarkdownPreviewView>(cx)
            .any(|item| item == preview))
    .then_some(preview)
}

fn load_release_notes_in_workspace(
    workspace: &mut Workspace,
    window: &mut Window,
    retarget_pending: bool,
    cx: &mut Context<Workspace>,
) {
    let owner = cx.entity_id();
    let version = auto_update::release_version();
    if let Some(preview) = registered_preview(workspace, owner, version, cx) {
        if workspace.is_active_in_window()
            && window.is_window_active()
            && !workspace.has_active_modal(window, cx)
        {
            workspace.activate_item(&preview, true, true, window, cx);
        }
        return;
    }

    let target = ReleaseNotesTarget {
        pane: workspace.active_pane().entity_id(),
        focus: window.focused(cx).map(|handle| handle.downgrade()),
        active_item: workspace.active_item(cx).map(|item| item.item_id()),
    };
    let retarget_pending = retarget_pending
        && workspace.is_active_in_window()
        && window.is_window_active()
        && !workspace.has_active_modal(window, cx);
    let owner_handle = cx.entity().downgrade();
    let previews = &mut cx.default_global::<ReleaseNotesPreviews>().0;
    previews.retain(|_, entry| entry.owner.upgrade().is_some());
    if let Some(entry) = previews.get_mut(&owner)
        && entry.version == version
        && let PreviewState::Loading {
            target: pending, ..
        } = &mut entry.state
    {
        if retarget_pending {
            *pending = target;
        }
        return;
    }

    let token = Rc::new(());
    previews.insert(
        owner,
        ReleaseNotesPreview {
            owner: owner_handle.clone(),
            version,
            state: PreviewState::Loading {
                token: token.clone(),
                target,
            },
        },
    );

    let origin = window.window_handle();
    let notes_request =
        auto_update::load_release_notes_for_preview(workspace.client().http_client(), cx);
    let markdown = workspace
        .app_state()
        .languages
        .language_for_name("Markdown");

    cx.spawn_in(window, async move |workspace, cx| {
        let notes = notes_request.clone().await.log_err();
        let markdown = if notes.is_some() {
            markdown.await.log_err()
        } else {
            None
        };
        AsyncApp::update(cx, |cx| {
            let previews = &mut cx.default_global::<ReleaseNotesPreviews>().0;
            let Some(entry) = previews.get(&owner) else {
                return;
            };
            let PreviewState::Loading {
                token: current,
                target,
            } = &entry.state
            else {
                return;
            };
            if entry.version != version || !Rc::ptr_eq(current, &token) {
                return;
            }
            let target = target.clone();
            previews.remove(&owner);
            if version != auto_update::release_version()
                || recover_release_notes_from_closed_workspace(origin, &workspace, cx)
            {
                return;
            }
            let Some(workspace) = workspace.upgrade() else {
                return;
            };
            let opened = origin.update(cx, |_, window, cx| {
                workspace.update(cx, |workspace, cx| {
                    let Some(notes) = notes else {
                        workspace.show_error(
                            ReleaseNotesError {
                                url: release_notes_url(),
                            },
                            cx,
                        );
                        return;
                    };
                    workspace
                        .dismiss_notification(&NotificationId::unique::<ReleaseNotesError>(), cx);
                    let selected_pane = workspace.pane_for_entity_id(target.pane);
                    let should_focus = selected_pane.as_ref() == Some(workspace.active_pane())
                        && workspace.is_active_in_window()
                        && window.is_window_active()
                        && !workspace.has_active_modal(window, cx)
                        && window.focused(cx).map(|handle| handle.downgrade()) == target.focus
                        && workspace.active_item(cx).map(|item| item.item_id())
                            == target.active_item;
                    let pane = selected_pane.unwrap_or_else(|| workspace.active_pane().clone());
                    let languages = workspace.project().read(cx).languages().clone();
                    let buffer = cx.new(|cx| {
                        let mut buffer = Buffer::local(notes.body.clone(), cx);
                        if let Some(markdown) = markdown {
                            buffer.set_language(Some(markdown), cx);
                        }
                        buffer
                    });
                    let buffer = cx.new(|cx| {
                        MultiBuffer::singleton(buffer, cx)
                            .with_title(format!("Jzedi {version} Changelog"))
                    });
                    let editor = cx.new(|cx| Editor::for_multibuffer(buffer, None, window, cx));
                    let preview = MarkdownPreviewView::new(
                        MarkdownPreviewMode::Default,
                        editor,
                        owner_handle.clone(),
                        languages,
                        window,
                        cx,
                    );
                    cx.default_global::<ReleaseNotesPreviews>().0.insert(
                        owner,
                        ReleaseNotesPreview {
                            owner: owner_handle,
                            version,
                            state: PreviewState::Open(preview.downgrade()),
                        },
                    );
                    pane.update(cx, |pane, cx| {
                        pane.add_item_preserving_tabs(Box::new(preview), should_focus, window, cx);
                    });
                });
            });
            opened.log_err();
        });
        // A recovery request can still join the same result, including a failure.
        drop(notes_request);
    })
    .detach();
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
            let open_notes = {
                let workspace = workspace.clone();
                move |window: &mut Window, cx: &mut App| {
                    let source = window.window_handle();
                    let workspace = workspace.clone();
                    cx.defer(move |cx| {
                        view_release_notes_locally(workspace, source, false, cx);
                    });
                }
            };
            cx.new(|cx| {
                let notice = MessageNotification::new(format!("Jzedi updated to {version}"), cx);
                let notice_focus = notice.focus_handle(cx);
                notice
                    .primary_message("View Changelog")
                    .history_link_with_action("View Changelog", url, open_notes.clone())
                    .primary_on_click(move |window, cx| {
                        if window.is_window_active()
                            && notice_focus.contains_focused(window, cx)
                            && let Some(workspace) = workspace.upgrade()
                        {
                            let workspace = workspace.read(cx);
                            if workspace.is_active_in_window() {
                                // The live action is about to dismiss its own focus target.
                                let focus = workspace.active_item(cx).map_or_else(
                                    || workspace.active_pane().focus_handle(cx),
                                    |item| item.item_focus_handle(cx),
                                );
                                focus.focus(window, cx);
                            }
                        }
                        open_notes(window, cx);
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
