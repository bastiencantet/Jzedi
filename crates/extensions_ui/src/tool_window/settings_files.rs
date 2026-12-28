use super::*;
use crate::intellij_action::{approve_file_selection, file_selection_roots};
#[cfg(unix)]
use std::os::unix::fs::MetadataExt as _;
use std::{
    fs,
    path::Component,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    time::SystemTime,
};

const PICKER_TIMEOUT: Duration = Duration::from_secs(120);

pub(super) fn supports(workspace: &Workspace, root: &Path, cx: &App) -> bool {
    // These platforms expose an asynchronous native chooser and use the same
    // canonical path spelling as the worker for local files.
    cfg!(any(target_os = "macos", target_os = "linux"))
        && file_selection_roots(workspace, cx)
            .is_ok_and(|roots| roots.len() == 1 && roots[0].as_os_str() == root.as_os_str())
}

#[derive(Clone, PartialEq, Eq)]
pub(super) struct Root {
    path: PathBuf,
    #[cfg(unix)]
    device: u64,
    #[cfg(unix)]
    inode: u64,
}

impl Root {
    pub(super) fn capture(path: PathBuf) -> Option<Self> {
        if !path.is_absolute() || path.canonicalize().ok()?.as_os_str() != path.as_os_str() {
            return None;
        }
        let entry = fs::symlink_metadata(&path).ok()?;
        entry.is_dir().then_some(Self {
            path,
            #[cfg(unix)]
            device: entry.dev(),
            #[cfg(unix)]
            inode: entry.ino(),
        })
    }

    pub(super) fn is_current(&self) -> bool {
        Self::capture(self.path.clone()).as_ref() == Some(self)
    }
}

pub(super) type Ticket = Arc<AtomicBool>;

pub(super) fn permits_selection(ticket: &Ticket) -> bool {
    ticket.load(Ordering::Acquire)
}

#[derive(Default)]
pub(super) struct Picker {
    ticket: Option<Ticket>,
    responding: bool,
    workspace_activation: Option<Subscription>,
    peer_windows: Vec<Entity<PeerWindow>>,
}

struct PeerWindow {
    _activation: Subscription,
}

impl Drop for Picker {
    fn drop(&mut self) {
        self.discard_selection();
    }
}

impl Picker {
    fn begin(&mut self) -> Option<Ticket> {
        if self.ticket.is_some() {
            return None;
        }
        let ticket = Arc::new(AtomicBool::new(true));
        self.ticket = Some(ticket.clone());
        Some(ticket)
    }

    fn is_current(&self, ticket: &Ticket) -> bool {
        !self.responding
            && self
                .ticket
                .as_ref()
                .is_some_and(|pending| Arc::ptr_eq(pending, ticket))
    }

    pub(super) fn is_pending(&self) -> bool {
        self.ticket.is_some() && !self.responding
    }

    fn finish(&mut self, ticket: &Ticket) -> Option<bool> {
        if !self.is_current(ticket) {
            return None;
        }
        self.responding = true;
        Some(permits_selection(ticket))
    }

    pub(super) fn discard_selection(&mut self) {
        if let Some(ticket) = &self.ticket {
            ticket.store(false, Ordering::Release);
        }
    }

    pub(super) fn revoke(&mut self) {
        self.discard_selection();
        *self = Self::default();
    }
}

#[derive(PartialEq, Eq)]
struct FileStamp {
    size: u64,
    modified: SystemTime,
    #[cfg(unix)]
    device: u64,
    #[cfg(unix)]
    inode: u64,
}

pub(super) struct Selection {
    root: Root,
    path: PathBuf,
    stamp: FileStamp,
}

impl Selection {
    fn from_picker(root: Root, paths: Vec<PathBuf>) -> Result<Self> {
        let [path] = paths.as_slice() else {
            anyhow::bail!("Choose exactly one file inside the trusted project");
        };
        let stamp = Self::stamp(&root, path)?;
        let (approved, _) =
            approve_file_selection(vec![root.path.clone()], paths.clone(), true, false, false)?;
        ensure!(
            approved[0].as_os_str() == path.as_os_str() && Self::stamp(&root, path)? == stamp,
            "The selected file changed"
        );
        Ok(Self {
            root,
            path: path.clone(),
            stamp,
        })
    }

    fn stamp(root: &Root, path: &Path) -> Result<FileStamp> {
        let relative = path
            .strip_prefix(&root.path)
            .context("Choose a file inside the trusted project")?;
        ensure!(
            !relative.as_os_str().is_empty()
                && path.to_str().is_some_and(|value| {
                    value.len() <= 4096
                        && !value.contains(['\0', '\r', '\n'])
                        && value.ends_with(".dic")
                })
                && root.is_current(),
            "Choose an exact local file inside the trusted project"
        );
        let mut current = root.path.clone();
        let mut parts = relative.components().peekable();
        while let Some(Component::Normal(part)) = parts.next() {
            current.push(part);
            let entry = fs::symlink_metadata(&current)?;
            if parts.peek().is_none() {
                ensure!(
                    entry.is_file()
                        && current.as_os_str() == path.as_os_str()
                        && current.canonicalize()?.as_os_str() == path.as_os_str()
                        && root.is_current(),
                    "Choose an exact regular file inside the trusted project"
                );
                return Self::file_stamp(entry);
            }
            ensure!(entry.is_dir(), "Choose a file inside the trusted project");
        }
        anyhow::bail!("Choose an exact regular file inside the trusted project")
    }

    fn file_stamp(entry: fs::Metadata) -> Result<FileStamp> {
        Ok(FileStamp {
            size: entry.len(),
            modified: entry.modified()?,
            #[cfg(unix)]
            device: entry.dev(),
            #[cfg(unix)]
            inode: entry.ino(),
        })
    }

    pub(super) fn current_path(&self) -> Option<&Path> {
        (Self::stamp(&self.root, &self.path).ok().as_ref() == Some(&self.stamp))
            .then_some(self.path.as_path())
    }
}

impl PluginPanel {
    fn settings_owner_is_current(&self, root: &Root, cx: &Context<Self>) -> bool {
        let Some(owner) = self.workspace_owner.as_ref().and_then(WeakEntity::upgrade) else {
            return false;
        };
        let workspace = owner.read(cx);
        workspace.project().entity_id() == self.project.entity_id()
            && workspace
                .panel::<PluginPanel>(cx)
                .is_some_and(|panel| panel.entity_id() == cx.entity_id())
            && workspace.multi_workspace().is_none_or(|container| {
                container.upgrade().is_some_and(|container| {
                    container.read(cx).workspace().entity_id() == owner.entity_id()
                })
            })
            && self.settings_root.as_ref() == Some(root)
            && self.project_root.as_deref() == Some(root.path.as_path())
            && self.project_access_is_current(cx)
            && supports(workspace, &root.path, cx)
            && ensure_archives_enabled(&self.archives).is_ok()
    }

    fn holds_settings_prompt(&self, prompt: &SettingsFilePrompt) -> bool {
        !self.closed
            && !self.busy
            && self
                .session
                .as_ref()
                .and_then(Session::settings_file_prompt)
                == Some(prompt)
    }

    pub(super) fn render_settings_file_offer(&self, cx: &Context<Self>) -> Option<AnyElement> {
        let session = self.session.as_ref()?;
        let prompt = session.settings_file_prompt()?;
        let origin = RenderedWindowControl {
            frame: session.control_frame(),
            tab: self.tab,
        };
        let waiting = self.settings_picker.is_pending();
        Some(
            h_flex()
                .p_2()
                .gap_2()
                .child(Label::new(prompt.title.clone()))
                .child(
                    Button::new("settings-choose-file", "Choose File…")
                        .disabled(waiting)
                        .on_click(cx.listener(move |panel, _, window, cx| {
                            panel.select_settings_file(origin, true, window, cx);
                        })),
                )
                .child(
                    Button::new("settings-cancel-file", "Cancel Selection")
                        .disabled(waiting)
                        .on_click(cx.listener(move |panel, _, window, cx| {
                            panel.select_settings_file(origin, false, window, cx);
                        })),
                )
                .into_any_element(),
        )
    }

    fn track_settings_owner_switches(&mut self, window: &Window, cx: &mut Context<Self>) {
        if let Some((owner, container)) = self
            .workspace_owner
            .as_ref()
            .and_then(WeakEntity::upgrade)
            .and_then(|owner| {
                Some((
                    owner.entity_id(),
                    owner.read(cx).multi_workspace()?.upgrade()?,
                ))
            })
        {
            self.settings_picker.workspace_activation = Some(cx.subscribe(
                &container,
                move |panel, container, _: &workspace::MultiWorkspaceEvent, cx| {
                    if container.read(cx).workspace().entity_id() != owner {
                        panel.settings_picker.discard_selection();
                    }
                },
            ));
        }

        // Register with existing peer windows as well as observing the issuer:
        // the native sheet can temporarily hold focus, and peer activation can
        // arrive after the issuer's initial deactivation notification.
        let issuer = window.window_handle().window_id();
        self.settings_picker.peer_windows = cx
            .windows()
            .into_iter()
            .filter(|handle| handle.window_id() != issuer)
            .filter_map(|handle| {
                let panel = cx.weak_entity();
                handle
                    .update(cx, |_, window, cx| {
                        cx.new(|cx: &mut Context<PeerWindow>| PeerWindow {
                            _activation: cx.observe_window_activation(
                                window,
                                move |_, window, cx| {
                                    if window.is_window_active() {
                                        let _ = panel.update(cx, |panel, _| {
                                            panel.settings_picker.discard_selection();
                                        });
                                    }
                                },
                            ),
                        })
                    })
                    .ok()
            })
            .collect();
    }

    fn select_settings_file(
        &mut self,
        origin: RenderedWindowControl,
        open_picker: bool,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let frame = self.session.as_ref().map(Session::control_frame);
        if !origin.accepts(frame, self.tab)
            || !self.control_frame_is_current(frame)
            || !window.is_window_active()
            || self.settings_picker.is_pending()
        {
            return;
        }
        let Some(prompt) = self
            .session
            .as_ref()
            .and_then(Session::settings_file_prompt)
            .cloned()
        else {
            return;
        };
        let Some(root) = self.settings_root.clone() else {
            return;
        };
        if !self.settings_owner_is_current(&root, cx) {
            self.close_current(cx);
            return;
        }
        if !open_picker {
            self.send_input(
                WindowInput::FinishSettingsFilePrompt {
                    prompt,
                    selection: None,
                    notice: None,
                },
                cx,
            );
            return;
        }
        let Some(ticket) = self.settings_picker.begin() else {
            return;
        };
        self.track_settings_owner_switches(window, cx);
        let picker = cx.prompt_for_paths(PathPromptOptions {
            files: true,
            directories: false,
            multiple: false,
            prompt: Some("Choose".into()),
        });
        cx.notify();
        cx.spawn_in(window, async move |panel, cx| {
            let response = picker
                .with_timeout(PICKER_TIMEOUT, cx.background_executor())
                .await;
            let may_inspect = cx
                .update(|window, cx| {
                    panel.upgrade().is_some_and(|panel| {
                        panel.update(cx, |panel, cx| {
                            window.is_window_active()
                                && panel.settings_picker.is_current(&ticket)
                                && permits_selection(&ticket)
                                && panel.holds_settings_prompt(&prompt)
                                && panel.settings_owner_is_current(&root, cx)
                        })
                    })
                })
                .unwrap_or(false);
            let (selection, notice) = match response {
                Ok(Ok(Ok(Some(paths)))) if may_inspect => {
                    let root = root.clone();
                    let check =
                        cx.background_spawn(async move { Selection::from_picker(root, paths) });
                    match check
                        .with_timeout(PICKER_TIMEOUT, cx.background_executor())
                        .await
                    {
                        Ok(Ok(selection)) => (Some(selection), None),
                        Ok(Err(_)) => (
                            None,
                            Some("Choose a regular .dic file within the trusted project."),
                        ),
                        Err(_) => (
                            None,
                            Some("The file selection expired. Choose the file again."),
                        ),
                    }
                }
                Ok(Ok(Ok(_))) => (None, None),
                Ok(_) => (
                    None,
                    Some("The native file picker could not return a selection."),
                ),
                Err(_) => (
                    None,
                    Some("The file selection expired. Choose the file again."),
                ),
            };
            let _ = cx.update(|window, cx| {
                if let Some(panel) = panel.upgrade() {
                    panel.update(cx, |panel, cx| {
                        let Some(allowed) = panel.settings_picker.finish(&ticket) else {
                            return;
                        };
                        if !panel.holds_settings_prompt(&prompt) {
                            panel.settings_picker.revoke();
                            cx.notify();
                            return;
                        }
                        if !panel.settings_owner_is_current(&root, cx) {
                            panel.close_current(cx);
                            return;
                        }
                        let selection = selection.filter(|_| {
                            allowed && window.is_window_active() && origin.tab == panel.tab
                        });
                        panel.send_input(
                            WindowInput::FinishSettingsFilePrompt {
                                prompt,
                                selection: selection.map(|selection| (selection, ticket)),
                                notice,
                            },
                            cx,
                        );
                    });
                }
            });
        })
        .detach();
    }
}

#[cfg(test)]
mod tests {
    use core::prelude::v1::test;
    use super::*;

    #[gpui::test]
    async fn retired_picker_cannot_answer_a_new_owner(cx: &mut TestAppContext) {
        use ::fs::FakeFs;
        use serde_json::json;
        use util::path;

        cx.update(|cx| {
            settings::init(cx);
            project::trusted_worktrees::init(Default::default(), cx);
        });
        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(path!("/first"), json!({})).await;
        fs.insert_tree(path!("/peer"), json!({})).await;
        let first = Project::test(fs.clone(), [path!("/first").as_ref()], cx).await;
        let peer = Project::test(fs, [path!("/peer").as_ref()], cx).await;
        cx.update(|cx| {
            let first = super::super::tests::test_panel(first, cx);
            let peer = super::super::tests::test_panel(peer, cx);
            let old = first.update(cx, |panel, _| panel.settings_picker.begin().unwrap());
            let other = peer.update(cx, |panel, _| panel.settings_picker.begin().unwrap());
            first.update(cx, |panel, cx| {
                assert!(panel.settings_picker.begin().is_none());
                panel.stop(cx);
                let reopened = panel.settings_picker.begin().unwrap();
                assert_eq!(panel.settings_picker.finish(&old), None);
                assert_eq!(panel.settings_picker.finish(&other), None);
                panel.set_tab(1);
                panel.set_tab(0);
                assert_eq!(panel.settings_picker.finish(&reopened), Some(false));
                assert_eq!(panel.settings_picker.finish(&reopened), None);
                assert!(!permits_selection(&reopened));
                panel.settings_picker.revoke();
                let after_cancel = panel.settings_picker.begin().unwrap();
                assert_eq!(panel.settings_picker.finish(&after_cancel), Some(true));
                panel.settings_picker.discard_selection();
                assert!(!permits_selection(&after_cancel));
                panel.settings_picker.revoke();
                let disposed = {
                    let mut picker = Picker::default();
                    let ticket = picker.begin().unwrap();
                    assert!(permits_selection(&ticket));
                    ticket
                };
                assert!(!permits_selection(&disposed));
            });
            peer.update(cx, |panel, _| {
                assert_eq!(panel.settings_picker.finish(&old), None);
                assert_eq!(panel.settings_picker.finish(&other), Some(true));
                assert_eq!(panel.settings_picker.finish(&other), None);
                assert!(permits_selection(&other));
                panel.settings_picker.revoke();
                assert!(!permits_selection(&other));
            });
        });
    }

    #[cfg(unix)]
    #[test]
    fn exact_selection_rejects_aliases_siblings_and_replacement() {
        let fixture = tempfile::tempdir().unwrap();
        let base = fixture.path().canonicalize().unwrap();
        let root = base.join("project");
        fs::create_dir(&root).unwrap();
        let file = root.join("local.dic");
        let peer = base.join("peer.dic");
        fs::write(&file, "alpha").unwrap();
        fs::write(&peer, "beta").unwrap();
        let wrong_type = root.join("notes.txt");
        fs::write(&wrong_type, "gamma").unwrap();
        let alias = root.join("alias.dic");
        std::os::unix::fs::symlink(&file, &alias).unwrap();
        let owner = Root::capture(root.clone()).unwrap();
        let traversal = root.join("../peer.dic");
        for wrong in [
            peer.as_path(),
            alias.as_path(),
            root.as_path(),
            traversal.as_path(),
            wrong_type.as_path(),
        ] {
            assert!(Selection::from_picker(owner.clone(), vec![wrong.to_path_buf()]).is_err());
        }
        assert!(Selection::from_picker(owner.clone(), vec![file.clone(), file.clone()]).is_err());
        let approved = Selection::from_picker(owner.clone(), vec![file.clone()]).unwrap();
        assert_eq!(approved.current_path(), Some(file.as_path()));
        fs::rename(&peer, &file).unwrap();
        assert_eq!(approved.current_path(), None);
        let approved = Selection::from_picker(owner, vec![file.clone()]).unwrap();
        let former = base.join("former");
        fs::rename(&root, &former).unwrap();
        fs::create_dir(root).unwrap();
        fs::rename(former.join("local.dic"), file).unwrap();
        assert_eq!(approved.current_path(), None);
    }
}
