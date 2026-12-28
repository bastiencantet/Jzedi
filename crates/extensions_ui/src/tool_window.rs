//! Generic, consent-gated ToolWindowFactory host.
#[cfg(test)]
mod consent_tests;
#[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
mod live_qa;
mod services;
mod settings_files;
#[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
pub use live_qa::{LiveServicesPlan, LiveServicesProbe, LiveServicesProgress};
#[cfg(all(target_os = "macos", debug_assertions))]
pub use services::qa::ServicesCapture;
#[cfg(all(target_os = "macos", target_arch = "aarch64"))]
mod setup;
use anyhow::{Context as _, Result, ensure};
use editor::Editor;
use git::status::FileStatus;
use gpui::*;
use potpourri::{
    bridge::{
        Snapshot,
        windows::{
            Control, ProgressState, ProjectedTable, ServiceRole, Session, SettingsFilePrompt,
            TableAction, ToggleKind, WindowDependencies, WindowMode, WindowPlan, WindowWatcher,
        },
    },
    contributions::WindowSpec,
};
use project::{
    Project,
    git_store::{GitStoreEvent, RepositoryEvent},
    trusted_worktrees::TrustedWorktrees,
};
use std::{
    collections::HashMap,
    path::{Path, PathBuf},
    time::Duration,
};
use ui::{Divider, prelude::*};
use ui_input::InputField;
use workspace::{
    Workspace, WorkspaceStore,
    dock::{DockPosition, Panel, PanelEvent},
};

#[derive(Clone, Debug, PartialEq, Action)]
#[action(namespace=zed,no_json,no_register)]
pub(crate) struct Open {
    pub path: PathBuf,
    pub spec: WindowSpec,
}
pub(crate) fn services_panel(
    workspace: &mut Workspace,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) -> Entity<PluginPanel> {
    if let Some(panel) = workspace.panel::<PluginPanel>(cx) {
        return panel;
    }

    let workspace_owner = cx.entity().downgrade();
    let project = workspace.project().clone();
    let git_store = project.read(cx).git_store().clone();
    let panel = cx.new(|cx| {
        let git_subscription = PluginPanel::observe_git(&git_store, cx);
        PluginPanel {
            project,
            workspace_owner: Some(workspace_owner),
            tree_scroll: ScrollHandle::new(),
            service_row_click: None,
            service_tree_find: None,
            service_detail_scroll: ScrollHandle::new(),
            service_document_scrolls: Default::default(),
            service_menu_anchor: None,
            service_menu: None,
            dismissed_service_menu: None,
            pointer_menu_dismissal: None,
            pending: Vec::new(),
            pending_tables: Vec::new(),
            text_fields: HashMap::new(),
            shared: false,
            others: Vec::new(),
            archives: Vec::new(),
            origin: None,
            project_root: None,
            settings_root: None,
            retiring: false,
            in_flight_window: None,
            window_after_menu: None,
            clipboard_intent: ClipboardIntent::default(),
            progress_context: 0,
            settings_picker: Default::default(),
            focus: cx.focus_handle(),
            dialog_focus: ProjectedDialogFocus::new(cx),
            position: DockPosition::Bottom,
            title: String::new(),
            session: None,
            busy: false,
            closed: true,
            error: None,
            tab: 0,
            suspended_services_tabs: None,
            watch_task: None,
            changed_files: Vec::new(),
            git_status_dirty: false,
            _git_subscription: git_subscription,
        }
    });
    panel.update(cx, |_, cx| {
        cx.observe_window_activation(window, |panel, window, cx| {
            if !window.is_window_active() {
                panel.progress_context = panel.progress_context.wrapping_add(1);
                panel.clipboard_intent.revoke();
                panel.service_document_scrolls.borrow().cancel_drag();
                // An application-modal picker can itself deactivate the window.
                // Only a different GPUI window is evidence of a window switch.
                if cx
                    .active_window()
                    .is_some_and(|active| active.window_id() != window.window_handle().window_id())
                {
                    panel.settings_picker.discard_selection();
                }
                panel.service_menu_anchor = None;
                panel.finish_pointer_menu_dismissal(None, cx);
            }
        })
        .detach();
    });
    workspace.add_panel(panel.clone(), window, cx);
    panel
}

pub(crate) fn open_installed(
    _: &mut Workspace,
    action: &Open,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    launch(
        Some(action.path.clone()),
        Some(action.spec.clone()),
        window,
        cx,
    );
}
pub(crate) fn open_local(
    _: &mut Workspace,
    _: &super::OpenIntelliJToolWindow,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    launch(None, None, window, cx);
}
pub(crate) fn attach_editor(
    workspace: &mut Workspace,
    _: &super::AttachEditorToPluginWindow,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let origin = PluginOrigin::capture(workspace, cx);
    cx.spawn_in(window, async move |owner, cx| {
        let mut preview_window = None;
        let result: Result<()> = async {
            origin.check(&owner, cx)?;
            let (panel, watch, window_id, title, root, target, buffer, path) = owner.update(cx, |workspace, cx| {
                ensure!(trusted(workspace.project().read(cx), cx), "Java windows require a trusted local project");
                let panel = workspace.panel::<PluginPanel>(cx).context("Open a plugin window first")?;
                let plugin = panel.read(cx);
                let session = plugin.session.as_ref().context("Wait for an open plugin window")?;
                let root = plugin.project_root.clone().context("Open the plugin from a single project directory")?;
                ensure!(window_project_root(workspace.project().read(cx), cx).as_ref() == Some(&root), "The project directory changed");
                let target = workspace.active_item_as::<Editor>(cx).context("Open a source file first")?;
                let buffer = target.read(cx).buffer().read(cx).as_singleton()
                    .context("Open a single source file outside the diff viewer")?;
                let path = buffer.read(cx).file().and_then(|file| file.as_local())
                    .map(|file| file.abs_path(cx)).context("Save the file in the project first")?;
                ensure!(path.starts_with(&root), "The file must be inside the plugin's project directory");
                Ok::<_, anyhow::Error>((panel.clone(), session.watcher(), session.control_frame().0,
                    plugin.title.clone(), root, target, buffer, path))
            })??;
            preview_window = Some((panel.entity_id(), window_id));

            let notice = format!(
                "{title} will receive the path, selections and current contents of {} (including unsaved edits). The copy stays in this plugin window until closed or replaced. Plugin actions run with your account permissions.",
                path.display(),
            );
            if cx.prompt(PromptLevel::Warning, "Share this editor with the plugin?", Some(&notice),
                &["Cancel", "Share Read-Only Copy"]).await? != 1 {
                return Ok(());
            }

            origin.check(&owner, cx)?;
            let verify = |workspace: &Workspace, cx: &App| -> Result<()> {
                ensure!(trusted(workspace.project().read(cx), cx), "Project trust changed");
                ensure!(window_project_root(workspace.project().read(cx), cx).as_ref() == Some(&root), "The project directory changed");
                ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                ensure!(target.read(cx).buffer().read(cx).as_singleton().as_ref() == Some(&buffer),
                    "The active buffer changed");
                ensure!(buffer.read(cx).file().and_then(|file| file.as_local())
                    .is_some_and(|file| file.abs_path(cx) == path), "The active file path changed");
                ensure!(workspace.panel::<PluginPanel>(cx).as_ref() == Some(&panel)
                    && panel.read(cx).session.as_ref().is_some_and(|session| watch.is_for(session)),
                    "The plugin window changed");
                ensure_archives_enabled(&panel.read(cx).archives)?;
                Ok(())
            };
            let (snapshot, parsed, project_name, selections, primary) = owner.update(cx, |workspace, cx| {
                verify(workspace, cx)?;
                let display = target.update(cx, |editor, cx| editor.display_snapshot(cx));
                let editor = target.read(cx);
                let newest = editor.selections.newest::<multi_buffer::MultiBufferOffset>(&display);
                let all = editor.selections.all::<multi_buffer::MultiBufferOffset>(&display);
                let primary = all.iter().position(|selection| selection.id == newest.id)
                    .context("Primary selection unavailable")?;
                let selections = all.iter().map(|selection| (selection.tail().0, selection.head().0)).collect();
                let buffer = buffer.read(cx);
                let parsed = *buffer.parse_status().borrow() == language::ParseStatus::Idle;
                let name = workspace.project().read(cx).worktree_root_names(cx).next().unwrap_or("Untitled").to_owned();
                Ok::<_, anyhow::Error>((buffer.snapshot(), parsed, name, selections, primary))
            })??;
            ensure!(snapshot.len() <= 64 * 1024, "Plugin windows support files up to 64 KiB");
            let version = snapshot.version().clone();
            let checked_root = root.clone();
            let checked_path = path.clone();
            let input = cx.background_spawn(async move {
                ensure!(checked_path.canonicalize()?.starts_with(checked_root.canonicalize()?),
                    "The file resolves outside the plugin's project directory");
                let name = checked_path.file_name().and_then(|name| name.to_str()).context("Invalid file name")?;
                super::intellij_action::editor_snapshot(
                    &snapshot, parsed, &project_name, name, Some(&checked_path), &snapshot.text(), selections, primary,
                )
            }).await?;
            origin.check(&owner, cx)?;
            owner.update_in(cx, |workspace, window, cx| {
                verify(workspace, cx)?;
                ensure!(buffer.read(cx).snapshot().version() == &version, "The file changed while preparing the copy");
                panel.update(cx, |panel, cx| panel.send_input(WindowInput::AttachEditor(input), cx));
                workspace.focus_panel::<PluginPanel>(window, cx);
                Ok::<_, anyhow::Error>(())
            })??;
            Ok(())
        }.await;
        if let Err(error) = result
            && origin.check(&owner, cx).is_ok()
            && owner.update(cx, |workspace, cx| {
                preview_window.is_none_or(|(panel_id, window_id)| {
                    workspace.panel::<PluginPanel>(cx).is_some_and(|panel| {
                        panel.entity_id() == panel_id && {
                            let panel = panel.read(cx);
                            panel.session.as_ref().is_some_and(|session| session.control_frame().0 == window_id)
                                && panel.project_access_is_current(cx)
                                && ensure_archives_enabled(&panel.archives).is_ok()
                        }
                    })
                })
            }).unwrap_or(false)
        {
            drop(cx.prompt(PromptLevel::Warning, "Editor unavailable", Some(&format!("{error:#}")), &["OK"]));
        }
    }).detach();
}

fn trusted(project: &Project, cx: &App) -> bool {
    project.is_local() && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx)
}

/// Bind consent to a project and all its visible roots, including multi-root
/// workspaces for which there is no single directory to pass to Java.
#[derive(PartialEq, Eq)]
pub(super) struct PluginOrigin {
    project: EntityId,
    roots: Vec<(EntityId, PathBuf)>,
    editor: Option<(EntityId, EntityId, Option<PathBuf>)>,
}

impl PluginOrigin {
    pub(super) fn capture(workspace: &Workspace, cx: &App) -> Self {
        Self::capture_project(workspace.project(), cx)
    }

    fn capture_project(project: &Entity<Project>, cx: &App) -> Self {
        let roots = project
            .read(cx)
            .worktree_store()
            .read(cx)
            .visible_worktrees_and_single_files(cx)
            .map(|tree| (tree.entity_id(), tree.read(cx).abs_path().to_path_buf()))
            .collect();
        Self {
            project: project.entity_id(),
            roots,
            editor: None,
        }
    }

    fn authorizes_project(&self, project: &Entity<Project>, cx: &App) -> bool {
        trusted(project.read(cx), cx) && {
            let current = Self::capture_project(project, cx);
            current.project == self.project && current.roots == self.roots
        }
    }

    pub(super) fn with_editor(
        mut self,
        editor: EntityId,
        buffer: EntityId,
        path: Option<PathBuf>,
    ) -> Self {
        self.editor = Some((editor, buffer, path));
        self
    }

    pub(super) fn check(
        &self,
        owner: &WeakEntity<Workspace>,
        cx: &mut AsyncWindowContext,
    ) -> Result<()> {
        owner.update(cx, |workspace, cx| {
            if let Some(container) = workspace.multi_workspace() {
                let container = container.upgrade().context("Plugin workspace closed")?;
                ensure!(
                    container.read(cx).workspace().entity_id() == cx.entity_id(),
                    "The visible workspace changed"
                );
            }
            ensure!(
                trusted(workspace.project().read(cx), cx),
                "Java requires a trusted local project"
            );
            let current = Self::capture(workspace, cx);
            ensure!(
                current.project == self.project && current.roots == self.roots,
                "Plugin project or directories changed"
            );
            if let Some((editor_id, buffer_id, path)) = &self.editor {
                let target = workspace
                    .active_item_as::<Editor>(cx)
                    .context("The active editor changed")?;
                ensure!(
                    target.entity_id() == *editor_id,
                    "The active editor changed"
                );
                let buffer = target
                    .read(cx)
                    .buffer()
                    .read(cx)
                    .as_singleton()
                    .context("The active buffer changed")?;
                ensure!(
                    buffer.entity_id() == *buffer_id,
                    "The active buffer changed"
                );
                let local_path = buffer
                    .read(cx)
                    .file()
                    .and_then(|file| file.as_local())
                    .map(|file| file.abs_path(cx));
                ensure!(local_path == *path, "The active file path changed");
            }
            Ok::<_, anyhow::Error>(())
        })?
    }

    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    async fn install(
        &self,
        owner: &WeakEntity<Workspace>,
        archives: &[PathBuf],
        cx: &mut AsyncWindowContext,
        install: impl FnOnce(&dyn Fn() -> Result<()>) -> Result<()> + Send + 'static,
    ) -> Result<()> {
        use futures::{StreamExt, channel::mpsc};
        use std::sync::mpsc::{SyncSender, sync_channel};

        self.check(owner, cx)?;
        ensure_archives_enabled(archives)?;
        let (sender, mut checks) = mpsc::unbounded::<SyncSender<Result<()>>>();
        let worker = cx.background_spawn(async move {
            install(&|| {
                let (reply, approval) = sync_channel(1);
                sender
                    .unbounded_send(reply)
                    .map_err(|_| anyhow::anyhow!("Plugin setup closed"))?;
                approval
                    .recv_timeout(Duration::from_secs(10))
                    .context("Plugin setup authorization expired")?
            })
        });
        while let Some(reply) = checks.next().await {
            let _ = reply.send(
                self.check(owner, cx)
                    .and_then(|_| ensure_archives_enabled(archives)),
            );
        }
        worker.await?;
        self.check(owner, cx)?;
        ensure_archives_enabled(archives)
    }
}

/// Both action and tool-window launches use the same immutable dependency plan.
/// The caller has consent for the archives. Only pinned catalog entries are downloaded.
pub(super) async fn prepare_platform_modules(
    dependencies: &WindowDependencies,
    owner: &WeakEntity<Workspace>,
    origin: &PluginOrigin,
    archives: &[PathBuf],
    cx: &mut AsyncWindowContext,
) -> Result<()> {
    let requested = dependencies.platform_modules().map(str::to_owned).collect();
    install_platform_modules(requested, owner, origin, archives, cx).await?;
    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    {
        let inputs = archives.to_vec();
        let inferred = cx.background_spawn(async move {
            WindowDependencies::inferred_library_modules(&inputs)
        }).await;
        match inferred {
            Ok(modules) => {
                if let Err(error) = install_platform_modules(modules, owner, origin, archives, cx).await {
                    log::warn!("Optional plugin library setup failed: {error:#}");
                }
            }
            Err(error) => log::warn!("Could not infer optional plugin libraries: {error:#}"),
        }
        origin.check(owner, cx)?;
        ensure_archives_enabled(archives)?;
    }
    Ok(())
}

/// Optional features never block a plugin. Without consent or network they stay unavailable.
pub(super) async fn select_optional_dependencies(
    optional: crate::plugin_store::OptionalDependencies,
    owner: &WeakEntity<Workspace>,
    origin: &PluginOrigin,
    archive: &Path,
    cx: &mut AsyncWindowContext,
) -> Vec<String> {
    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    {
        use std::collections::HashSet;
        let requested = optional.downloadable().to_vec();
        if requested.is_empty() {
            return optional.automatic(|_| false);
        }
        if crate::plugin_store::archive_is_accepted(archive)
            && let Err(error) =
                install_platform_modules(requested.clone(), owner, origin, &[archive.to_owned()], cx)
                    .await
        {
            log::warn!("Optional plugin libraries are unavailable: {error:#}");
        }
        let present = cx
            .background_spawn(async move {
                requested
                    .into_iter()
                    .filter(|key| {
                        setup::missing_platform_modules(std::slice::from_ref(key))
                            .is_ok_and(|missing| missing.is_empty())
                    })
                    .collect::<HashSet<_>>()
            })
            .await;
        optional.automatic(|key| present.contains(key))
    }
    #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
    {
        let _ = (owner, origin, archive, cx, optional.downloadable());
        optional.automatic(|_| false)
    }
}

async fn install_platform_modules(
    requested: Vec<String>,
    owner: &WeakEntity<Workspace>,
    origin: &PluginOrigin,
    archives: &[PathBuf],
    cx: &mut AsyncWindowContext,
) -> Result<()> {
    #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
    {
        if requested.is_empty() {
            return Ok(());
        }
        let missing = cx
            .background_spawn(async move { setup::missing_platform_modules(&requested) })
            .await?;
        if missing.is_empty() {
            return Ok(());
        }
        setup::ensure_installation_allowed()?;
        origin.check(owner, cx)?;
        ensure_archives_enabled(archives)?;
        use workspace::{Toast, notifications::NotificationId};
        let id = NotificationId::named("plugin-platform-libraries".into());
        owner.update(cx, |workspace, cx| {
            workspace.show_toast(
                Toast::new(id.clone(), "Installing plugin platform libraries…"),
                cx,
            );
        })?;
        let result = origin
            .install(owner, archives, cx, move |authorize| {
                setup::install_platform_modules(&missing, authorize)
            })
            .await;
        owner.update(cx, |workspace, cx| workspace.dismiss_notification(&id, cx))?;
        result?;
    }
    #[cfg(not(all(target_os = "macos", target_arch = "aarch64")))]
    let _ = (requested, owner, origin, archives, cx);
    Ok(())
}

fn all_accepted(archives: &[PathBuf]) -> bool {
    archives
        .iter()
        .all(|archive| crate::plugin_store::archive_is_accepted(archive))
}

/// Keep the answer for installed plugins. A failed write only means asking again.
fn remember_acceptance(archives: &[PathBuf]) {
    for archive in archives {
        if let Err(error) = crate::plugin_store::accept_archive(archive) {
            log::warn!("Could not remember that this plugin is trusted: {error:#}");
        }
    }
}

/// Ask once per plugin. Installation from the store already counts as consent.
pub(super) async fn confirm_archives(
    title: &str,
    detail: &str,
    action: &str,
    archives: &[PathBuf],
    cx: &mut AsyncWindowContext,
) -> Result<bool> {
    if all_accepted(archives) {
        return Ok(true);
    }
    if cx
        .prompt(PromptLevel::Warning, title, Some(detail), &["Cancel", action])
        .await?
        != 1
    {
        return Ok(false);
    }
    remember_acceptance(archives);
    Ok(true)
}

const JAVA_NOTICE: &str = "This plugin runs with your account permissions. It receives the project information shown above and your clicks, can use the network and start local tools. Java is not sandboxed. Jzedi downloads the verified Java components it needs. Only open plugins you trust.";

fn window_project_root(project: &Project, cx: &App) -> Option<PathBuf> {
    let mut directories = project.visible_worktrees(cx).filter_map(|tree| {
        let worktree = tree.read(cx);
        (!worktree.is_single_file()).then(|| worktree.abs_path())
    });
    let directory = directories.next()?;
    directories
        .next()
        .is_none()
        .then(|| directory.to_path_buf())
}

fn changed_tracked_paths(project: &Project, root: &Path, cx: &App) -> Result<Vec<PathBuf>> {
    let entries = project.repositories(cx).values().flat_map(|repository| {
        let repository = repository.read(cx);
        repository.status().map(move |entry| {
            (
                entry.status,
                repository.repo_path_to_abs_path(&entry.repo_path),
            )
        })
    });
    tracked_paths_in_root(root, entries)
}

fn tracked_paths_in_root(
    root: &Path,
    entries: impl Iterator<Item = (FileStatus, PathBuf)>,
) -> Result<Vec<PathBuf>> {
    let mut paths = std::collections::BTreeSet::new();
    for (status, absolute) in entries {
        if status.is_ignored() || status.is_untracked() || status.is_deleted() {
            continue;
        }
        let Ok(relative) = absolute.strip_prefix(root) else {
            continue;
        };
        if relative.as_os_str().is_empty()
            || !relative
                .components()
                .all(|part| matches!(part, std::path::Component::Normal(_)))
        {
            continue;
        }
        paths.insert(relative.to_path_buf());
        ensure!(
            paths.len() <= 1024,
            "Plugin change lists support at most 1,024 tracked paths"
        );
    }
    Ok(paths.into_iter().collect())
}

fn ensure_archives_enabled(archives: &[PathBuf]) -> Result<()> {
    for archive in archives {
        ensure!(
            crate::plugin_store::archive_is_enabled(archive),
            "The Marketplace plugin archive {} is disabled or unavailable",
            archive.display()
        );
    }
    Ok(())
}

pub(crate) fn retire_archive(store: &Entity<WorkspaceStore>, archive: &Path, cx: &mut App) {
    let archive = archive
        .canonicalize()
        .unwrap_or_else(|_| archive.to_owned());
    let panels: Vec<_> = store
        .read(cx)
        .workspaces()
        .filter_map(|workspace| workspace.upgrade()?.read(cx).panel::<PluginPanel>(cx))
        .collect();
    for panel in panels {
        panel.update(cx, |panel, cx| panel.retire(&archive, cx));
    }
}

pub(crate) fn launch(
    source: Option<PathBuf>,
    request: Option<WindowSpec>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let picker = source.is_none().then(|| {
        cx.prompt_for_paths(PathPromptOptions {
            files: true,
            directories: false,
            multiple: false,
            prompt: Some("Open Plugin JAR or ZIP".into()),
        })
    });
    cx.spawn_in(window, async move |owner, cx| {
        let result: Result<()> = async {
            let path=if let Some(picker)=picker{
                let Some(path)=picker.await??.and_then(|mut paths|paths.pop()) else{return Ok(())};
                path
            }else{source.context("Missing archive")?};
            ensure_archives_enabled(std::slice::from_ref(&path))?;
            let (project, project_root, origin) = owner.update(cx, |workspace, cx| {
                ensure!(trusted(workspace.project().read(cx), cx), "Java windows require a trusted local project");
                let name = workspace.project().read(cx).worktree_root_names(cx)
                    .next().unwrap_or("Untitled").to_string();
                Ok::<_, anyhow::Error>((name, window_project_root(workspace.project().read(cx), cx), PluginOrigin::capture(workspace, cx)))
            })??;
            origin.check(&owner, cx)?;
            let source=path.clone();
            let (plan, candidates, optional) = cx.background_spawn(async move {
                let plan = WindowPlan::read(&source, WindowDependencies::default())?;
                let candidates = crate::plugin_store::window_dependency_candidates();
                let optional = crate::plugin_store::OptionalDependencies::for_plugin(plan.manifest(), &candidates);
                Ok::<_, anyhow::Error>((plan, candidates, optional))
            }).await?;
            let selected = select_optional_dependencies(optional, &owner, &origin, &path, cx).await;
            let plan = cx.background_spawn(async move {
                let dependencies = WindowDependencies::resolve_with_optional(plan.manifest(), candidates, &selected)?;
                plan.with_dependencies(dependencies)
            }).await?;
            let dependencies = plan.dependencies();
            let specs = plan.manifest().windows.iter().filter(|spec| !spec.factory.is_empty()).collect::<Vec<_>>();
            ensure!(!specs.is_empty(),"No declarative tool window factory in this archive");
            let spec = if let Some(action) = request {
                specs.iter().copied().find(|candidate| candidate.id == action.id
                    && candidate.factory == action.factory && candidate.anchor == action.anchor)
                    .cloned().context("The installed window changed. Reopen the menu.")?
            }else if specs.len()==1{specs[0].clone()}else{
                let mut choices=vec!["Cancel"];
                choices.extend(specs.iter().map(|s|s.id.as_str()));
                let selected=cx.prompt(PromptLevel::Info,"Open a tool window",None,&choices).await?;
                if selected==0{return Ok(())}
                specs.get(selected-1).copied().cloned().context("Invalid window choice")?
            };
            let entry_points = if spec.services.is_empty() && spec.servers.is_empty() {
                spec.factory.clone()
            } else {
                format!("{} service providers, {} server types. Plugin code may contact servers. Supported connection settings are saved when you apply changes.\n{}",
                    spec.services.len(), spec.servers.len(),
                    spec.services.iter().chain(&spec.servers).cloned().collect::<Vec<_>>().join("\n"))
            };
            let mut dependency_notice = String::new();
            for dependency in dependencies.paths() {
                dependency_notice.push_str(&format!("\nAdditional Java archive: {dependency:?}"));
            }
            for module in dependencies.platform_modules() {
                dependency_notice.push_str(&format!("\nPlatform library: {module}"));
            }
            let unmatched = dependencies.unmatched_requirements();
            if !unmatched.is_empty() {
                let displayed = unmatched.len().min(12);
                dependency_notice.push_str(&format!(
                    "\nSelected dependencies without an installed archive provider: {}",
                    unmatched[..displayed].join(", ")
                ));
                if unmatched.len() > displayed {
                    dependency_notice.push_str(&format!(" (+{} more)", unmatched.len() - displayed));
                }
            }
            let project_notice = project_root.as_ref().map_or_else(String::new, |root| {
                format!("\nProject directory and live list of changed tracked paths: {}", root.display())
            });
            let detail = format!(
                "{}\n{entry_points}{dependency_notice}{project_notice}\n\n{JAVA_NOTICE}",
                path.display()
            );
            let archives: Vec<_> = std::iter::once(path.as_path()).chain(dependencies.paths())
                .map(|archive| archive.canonicalize().unwrap_or_else(|_| archive.to_owned())).collect();
            origin.check(&owner, cx)?;
            ensure_archives_enabled(&archives)?;
            let prompt_name = format!("Open {}?", spec.id);
            #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
            let fixture = cx.update(|window, cx| {
                let mode = live_qa::arm_launch_prompt(window, cx, &spec.id, project_root.as_deref(), &archives)?;
                Ok::<_, anyhow::Error>(mode.map(|mode| {
                    (mode, window.prompt(PromptLevel::Warning, &prompt_name, Some(&detail), &["Cancel", "Open"], cx))
                }))
            })??;
            #[cfg(not(all(target_os = "macos", debug_assertions, feature = "islands-preview")))]
            let fixture: Option<(WindowMode, futures::channel::oneshot::Receiver<usize>)> = None;
            let mode = if let Some((mode, answer)) = fixture {
                if answer.await? != 1 {
                    return Ok(());
                }
                mode
            } else {
                if !confirm_archives(&prompt_name, &detail, "Open", &archives, cx).await? {
                    return Ok(());
                }
                // Installed plugins share one JVM. A file picked by hand stays on its own.
                if archives.iter().all(|archive| crate::plugin_store::archive_is_installed(archive)) {
                    WindowMode::Installed
                } else {
                    WindowMode::DedicatedWithCommands
                }
            };
            origin.check(&owner, cx)?;
            #[cfg(all(target_os = "macos", target_arch = "aarch64"))]
            {
                let services = !spec.services.is_empty() || !spec.servers.is_empty();
                let prerequisites =
                    cx.background_spawn(async move { setup::Requirements::check(services) }).await?;
                if let Some(missing) = prerequisites.missing() {
                    setup::ensure_installation_allowed()?;
                    origin.check(&owner, cx)?;
                    let optional = prerequisites.can_skip_libraries();
                    use workspace::{Toast, notifications::NotificationId};
                    let id = NotificationId::named("tool-window-setup".into());
                    owner.update(cx, |workspace, cx| {
                        workspace.show_toast(Toast::new(id.clone(), format!("Installing {missing}…")), cx);
                    })?;
                    let installation = origin.install(&owner, &archives, cx, move |authorize| prerequisites.install(authorize)).await;
                    owner.update(cx, |workspace, cx| workspace.dismiss_notification(&id, cx))?;
                    match installation {
                        // A running process keeps the class path it started with.
                        Ok(()) => potpourri::bridge::windows::renew_installed_process(),
                        Err(error) if optional => log::warn!("Opening without the desktop plugin libraries: {error:#}"),
                        Err(error) => return Err(error),
                    }
                }
            }
            prepare_platform_modules(dependencies, &owner, &origin, &archives, cx).await?;
            origin.check(&owner, cx)?;
            owner.update(cx, |workspace, cx| {
                ensure!(trusted(workspace.project().read(cx), cx), "Project trust changed");
                ensure!(window_project_root(workspace.project().read(cx), cx) == project_root, "Project directory changed");
                Ok::<_, anyhow::Error>(())
            })??;
            let shared = mode == WindowMode::Installed;
            ensure_archives_enabled(&archives)?;
            let factory = spec.clone();
            let root_for_session = project_root.clone();
            let enable_settings_picker = owner.update(cx, |workspace, cx| {
                root_for_session.as_deref().is_some_and(|root| settings_files::supports(workspace, root, cx))
            })?;
            let (session, settings_root) = cx.background_spawn(async move {
                let settings_root = root_for_session.as_ref().filter(|_| enable_settings_picker)
                    .cloned().and_then(settings_files::Root::capture);
                let mut session = plan.open(&factory, &project, root_for_session.as_deref(), mode)?;
                let settings_root = settings_root.filter(settings_files::Root::is_current);
                if settings_root.is_some() {
                    session.enable_settings_file_chooser()?;
                }
                Ok::<_, anyhow::Error>((session, settings_root))
            }).await?;
            origin.check(&owner, cx)?;
            owner.update_in(cx,|workspace,window,cx|{
                ensure_archives_enabled(&archives)?;
                ensure!(trusted(workspace.project().read(cx), cx),"Project trust changed");
                ensure!(window_project_root(workspace.project().read(cx), cx) == project_root, "Project directory changed");
                let panel = services_panel(workspace, window, cx);
                ensure!(!panel.read(cx).busy, "Wait for the current plugin to finish");
                panel.update(cx, |panel, cx| {
                    panel.push(SavedWindow {
                        title: spec.id,
                        changed_files: Vec::new(),
                        session,
                        archives,
                        origin,
                        project_root,
                        settings_root,
                        shared,
                        tab: 0,
                        suspended_services_tabs: None,
                    }, cx);
                });
                workspace.focus_panel::<PluginPanel>(window,cx);
                Ok::<_,anyhow::Error>(())
            })??;
            Ok(())
        }.await;
        if let Err(e)=result{drop(cx.prompt(PromptLevel::Warning,"Tool window unavailable",Some(&format!("{e:#}")),&["OK"]));}
    }).detach();
}

struct SavedWindow {
    title: String,
    changed_files: Vec<PathBuf>,
    session: Session,
    archives: Vec<PathBuf>,
    origin: PluginOrigin,
    project_root: Option<PathBuf>,
    settings_root: Option<settings_files::Root>,
    shared: bool,
    tab: usize,
    suspended_services_tabs: Option<ServicesTabs>,
}

impl SavedWindow {
    fn is_authorized(&self, project: &Entity<Project>, cx: &App) -> bool {
        self.origin.authorizes_project(project, cx)
            && ensure_archives_enabled(&self.archives).is_ok()
    }
}

enum WindowAfterMenu<W = SavedWindow> {
    New(W),
    Existing(u64),
}

impl<W> WindowAfterMenu<W> {
    fn cancel_new(target: &mut Option<Self>, retired: impl FnOnce(&W) -> bool) {
        if matches!(target.as_ref(), Some(Self::New(window)) if retired(window)) {
            *target = None;
        }
    }
}

/// A button is addressed by index only within the frame and tab that rendered it.
#[derive(Clone, Copy)]
struct RenderedWindowControl {
    frame: (u64, u64),
    tab: usize,
}

impl RenderedWindowControl {
    fn accepts(self, frame: Option<(u64, u64)>, tab: usize) -> bool {
        frame == Some(self.frame) && tab == self.tab
    }
}

struct ProjectedDialogFocus {
    scope: FocusHandle,
    frame: Option<(u64, u64)>,
    opening_focus: Option<FocusHandle>,
}

impl ProjectedDialogFocus {
    fn new(cx: &App) -> Self {
        Self {
            scope: cx.focus_handle(),
            frame: None,
            opening_focus: None,
        }
    }

    fn update(
        &mut self,
        frame: Option<(u64, u64)>,
        busy: bool,
        field_focused: bool,
        panel_focus: &FocusHandle,
        window: &mut Window,
        cx: &mut App,
    ) {
        let current = if busy { self.frame } else { frame };
        let previous = std::mem::replace(&mut self.frame, current);
        let opening_focus = if busy {
            None
        } else {
            self.opening_focus.take()
        };
        if !window.is_window_active() {
            return;
        }

        let inside = self.scope.contains_focused(window, cx);
        match (previous, current) {
            (None, Some(_))
                if panel_focus.contains_focused(window, cx)
                    || opening_focus.is_some_and(|handle| handle.is_focused(window)) =>
            {
                self.scope.focus(window, cx);
            }
            (Some((owner, _)), next)
                if inside && next.is_none_or(|(next_owner, _)| next_owner != owner) =>
            {
                panel_focus.focus(window, cx);
            }
            (Some(_), Some(_)) if inside && !field_focused && (busy || previous != current) => {
                self.scope.focus(window, cx);
            }
            _ => {}
        }
    }
}

struct TextField {
    frame: (u64, u64),
    modal_id: Option<std::num::NonZeroU64>,
    label: String,
    value: String,
    input: Entity<InputField>,
}

impl TextField {
    fn prepare(
        previous: Option<Self>,
        frame: (u64, u64),
        modal_id: Option<std::num::NonZeroU64>,
        label: &str,
        value: &str,
        window: &mut Window,
        cx: &mut App,
    ) -> Self {
        if let Some(mut field) = previous.filter(|field| {
            field.frame == frame
                || (field.frame.0 == frame.0
                    && modal_id.is_some()
                    && field.modal_id == modal_id
                    && field.label == label
                    && field.value == value)
        }) {
            field.frame = frame;
            return field;
        }
        let input = cx.new(|cx| InputField::new(window, cx, "").label(label.to_owned()));
        input.update(cx, |field, cx| field.set_text(value, window, cx));
        Self {
            frame,
            modal_id,
            label: label.to_owned(),
            value: value.to_owned(),
            input,
        }
    }

    fn revert(&self, window: &mut Window, cx: &mut App) {
        self.input
            .update(cx, |field, cx| field.set_text(&self.value, window, cx));
    }
}

#[derive(Default)]
struct ClipboardIntent(Option<u64>);

impl ClipboardIntent {
    fn on_input(&mut self, input: &WindowInput, session_id: u64) {
        match input {
            WindowInput::FinishServiceMenu {
                command: Some(_), ..
            } => self.0 = Some(session_id),
            WindowInput::Snapshot => {}
            _ => self.revoke(),
        }
    }

    fn revoke(&mut self) {
        self.0 = None;
    }

    fn claim(&mut self, session_id: u64) -> bool {
        self.0.take() == Some(session_id)
    }
}

enum WindowInput {
    Snapshot,
    RestoreProjection,
    FinishSettingsFilePrompt {
        prompt: SettingsFilePrompt,
        selection: Option<(settings_files::Selection, settings_files::Ticket)>,
        notice: Option<&'static str>,
    },
    AttachEditor(Snapshot),
    RefreshChangedFiles,
    EditText {
        index: usize,
        value: String,
    },
    Click {
        index: usize,
        activate: Option<bool>,
    },
    Table {
        frame: (u64, u64),
        token: u64,
        action: TableAction,
    },
    ServiceMenu(usize),
    FinishServiceMenu {
        token: u64,
        command: Option<u32>,
    },
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum WindowWatchTarget {
    Frame,
    ServiceMenu(u64),
}

impl WindowWatchTarget {
    fn refresh(self) -> WindowInput {
        match self {
            Self::Frame => WindowInput::Snapshot,
            Self::ServiceMenu(token) => WindowInput::FinishServiceMenu {
                token,
                command: None,
            },
        }
    }
}

#[derive(Clone, Copy)]
enum WindowInputFeedback {
    Ordinary,
    ServicesRefresh,
    ServicesAction,
}

impl WindowInputFeedback {
    fn start(self, error: &mut Option<String>) {
        if matches!(self, Self::Ordinary) {
            *error = None;
        }
    }

    fn complete(self, error: &mut Option<String>, notice: Option<&str>) {
        if notice.is_some() || !matches!(self, Self::ServicesRefresh) {
            *error = notice.map(str::to_owned);
        }
    }
}

impl WindowInput {
    fn feedback(&self, services: bool) -> WindowInputFeedback {
        if !services {
            return WindowInputFeedback::Ordinary;
        }
        match self {
            Self::Snapshot
            | Self::RestoreProjection
            | Self::RefreshChangedFiles
            | Self::ServiceMenu(_)
            | Self::FinishServiceMenu { command: None, .. } => {
                WindowInputFeedback::ServicesRefresh
            }
            _ => WindowInputFeedback::ServicesAction,
        }
    }

    fn defers_changed_files(&self, services_editor_or_dialog: bool) -> bool {
        matches!(
            self,
            Self::FinishServiceMenu { .. } | Self::FinishSettingsFilePrompt { .. }
        ) || (services_editor_or_dialog
            && matches!(self, Self::Click { .. } | Self::EditText { .. }))
    }

    fn target<'a>(&self, controls: &'a [Control]) -> Option<&'a Control> {
        let index = match self {
            Self::Click { index, .. } | Self::EditText { index, .. } | Self::ServiceMenu(index) => {
                *index
            }
            _ => return None,
        };
        controls.iter().find(|control| match control {
            Control::Button { index: current, .. }
            | Control::Toggle { index: current, .. }
            | Control::TextField { index: current, .. } => *current == index,
            Control::Service(row) => row.index == Some(index),
            Control::Progress(row) => row
                .cancel
                .as_ref()
                .is_some_and(|cancel| cancel.index == index),
            _ => false,
        })
    }

    fn target_survives_file_refresh(
        &self,
        old_target: Option<&Control>,
        old_targets_are_frame_local: bool,
        controls: &[Control],
    ) -> bool {
        if matches!(self, Self::Table { .. }) {
            return false;
        }
        // Indices on Services and forms only identify controls in the frame that
        // supplied them. Two forms can project identical button labels and indices.
        let frame_local = old_targets_are_frame_local
            || has_frame_local_targets(controls)
            || matches!(old_target, Some(Control::Progress(_)))
            || matches!(self, Self::EditText { .. });
        (!frame_local || old_target.is_none()) && old_target == self.target(controls)
    }

    fn perform(
        self,
        session: &mut Session,
        git_snapshot_sent: bool,
        settings_notice: &mut Option<&'static str>,
    ) -> Result<()> {
        match self {
            Self::RestoreProjection if git_snapshot_sent => Ok(()),
            Self::Snapshot | Self::RestoreProjection => session.snapshot(),
            Self::FinishSettingsFilePrompt {
                prompt, selection, ..
            } => {
                let path = selection.as_ref().and_then(|(file, ticket)| {
                    if !settings_files::permits_selection(ticket) {
                        return None;
                    }
                    file.current_path()
                        .filter(|_| settings_files::permits_selection(ticket))
                });
                if selection.is_some() && path.is_none() {
                    *settings_notice = Some("The selected file or project directory changed.");
                }
                session.finish_settings_file_prompt(&prompt, path)
            }
            Self::AttachEditor(snapshot) => session.attach_editor(&snapshot),
            Self::RefreshChangedFiles => Ok(()),
            Self::Table {
                frame,
                token,
                action,
            } => session.table_action(frame, token, action),
            Self::ServiceMenu(index) => session.service_menu(index),
            Self::FinishServiceMenu { token, command } => {
                session.finish_service_menu(token, command)
            }
            Self::EditText { index, value } => session.set_text(index, &value),
            Self::Click {
                index,
                activate: Some(activate),
            } => session.service_action(index, activate),
            Self::Click {
                index,
                activate: None,
            } => session.click(index),
        }
    }
}

fn is_services_frame(controls: &[Control]) -> bool {
    controls
        .iter()
        .any(|control| matches!(control, Control::Service(row) if row.role == ServiceRole::Details))
}

fn has_frame_local_targets(controls: &[Control]) -> bool {
    is_services_frame(controls)
        || controls
            .iter()
            .any(|control| matches!(control, Control::TextField { .. }))
}

fn abandoned_service_menu_token(
    menu: Option<&potpourri::bridge::windows::ServiceMenu>,
    has_anchor: bool,
) -> Option<u64> {
    menu.filter(|menu| !has_anchor || menu.entries.is_empty())
        .map(|menu| menu.token)
}

fn last_window_tab(controls: &[Control]) -> usize {
    let details = controls.iter().position(
        |control| matches!(control, Control::Service(row) if row.role == ServiceRole::Details),
    );
    let tab_controls = details.map_or(controls, |position| &controls[position + 1..]);
    let count = tab_controls
        .iter()
        .filter(|control| matches!(control, Control::Tab(_)))
        .count();
    if details.is_some() {
        count
    } else {
        count.saturating_sub(1)
    }
}

fn projected_editor_tab(controls: &[Control], index: usize) -> Option<usize> {
    let details = controls.iter().position(
        |control| matches!(control, Control::Service(row) if row.role == ServiceRole::Details),
    );
    let Some(details) = details else {
        return (index <= last_window_tab(controls)).then_some(index);
    };
    let preceding_tabs = controls[..details]
        .iter()
        .filter(|control| matches!(control, Control::Tab(_)))
        .count();
    let tab = index.checked_sub(preceding_tabs)? + 1;
    (tab <= last_window_tab(controls)).then_some(tab)
}

#[derive(Clone, Copy)]
struct ServicesTabs {
    selected: usize,
    last: usize,
}

fn window_tab_after_frame(
    previous: &[Control],
    current: &[Control],
    selected: usize,
    selects_editor: bool,
    suspended_services_tabs: &mut Option<ServicesTabs>,
) -> usize {
    let previous_tabs = ServicesTabs {
        selected,
        last: last_window_tab(previous),
    };
    let previous_tabs = if is_services_frame(current) {
        suspended_services_tabs.take().unwrap_or(previous_tabs)
    } else {
        if is_services_frame(previous) {
            // Dialog and progress frames temporarily replace the Services projection.
            // Their tab indices are unrelated to the editors in the underlying window.
            *suspended_services_tabs = Some(previous_tabs);
        }
        previous_tabs
    };
    let last = last_window_tab(current);
    if selects_editor || last > previous_tabs.last {
        last
    } else {
        previous_tabs.selected.min(last)
    }
}

#[derive(Default)]
struct ServicesDocumentScrolls {
    window: Option<u64>,
    editors: HashMap<std::num::NonZeroU64, services::DocumentViewport>,
    active: Option<(usize, std::num::NonZeroU64)>,
}

impl ServicesDocumentScrolls {
    fn prepare(
        &mut self,
        window: u64,
        selected: usize,
        header: Option<usize>,
        ids: &std::collections::BTreeMap<usize, std::num::NonZeroU64>,
    ) {
        if self.window != Some(window) {
            for viewport in self.editors.values() {
                viewport.park_document();
            }
            self.editors.clear();
            self.window = Some(window);
        }
        let next = header.and_then(|header| ids.get(&header)).copied();
        if let Some((_, previous)) = self.active
            && next != Some(previous)
            && let Some(viewport) = self.editors.get(&previous)
        {
            viewport.park_document();
        }
        // Older hosts and full frames can omit the entire map. No ordinal can
        // stand in for the missing identity, even if the editor names agree.
        if !ids.is_empty() {
            self.editors
                .retain(|editor, _| ids.values().any(|id| id == editor));
        }
        self.active = header
            .and_then(|header| ids.get(&header))
            .map(|&id| {
                self.editors.entry(id).or_default();
                (selected, id)
            });
    }

    fn cancel_drag(&self) {
        if let Some((_, id)) = self.active
            && let Some(viewport) = self.editors.get(&id)
        {
            viewport.cancel_selection_drag();
        }
    }

    fn active(&self, selected: usize) -> Option<(SharedString, services::DocumentViewport)> {
        let (tab, id) = self.active?;
        if tab != selected {
            return None;
        }
        let window = self.window?;
        let viewport = self.editors.get(&id)?.clone();
        Some((format!("service-document-pin-{window}-{id}").into(), viewport))
    }

    fn tab_after_refresh(
        &self,
        shown: usize,
        window: u64,
        controls: &[Control],
        ids: &std::collections::BTreeMap<usize, std::num::NonZeroU64>,
    ) -> Option<usize> {
        let (tab, id) = self.active?;
        if tab != shown || self.window != Some(window) {
            return None;
        }
        let Some((&header, _)) = ids.iter().find(|(_, value)| **value == id) else {
            // A missing editor identity cannot authorize another tab at its former position.
            return Some(0);
        };
        let index = controls
            .get(..header)?
            .iter()
            .filter(|control| matches!(control, Control::Tab(_)))
            .count();
        projected_editor_tab(controls, index)
    }
}

pub(crate) struct PluginPanel {
    workspace_owner: Option<WeakEntity<Workspace>>,
    settings_picker: settings_files::Picker,
    project: Entity<Project>,
    tree_scroll: ScrollHandle,
    service_row_click: Option<services::ServiceRowClick>,
    service_tree_find: Option<services::tree_find::TreeFind>,
    service_detail_scroll: ScrollHandle,
    service_document_scrolls: std::cell::RefCell<ServicesDocumentScrolls>,
    service_menu_anchor: Option<services::ServiceMenuAnchor>,
    service_menu: Option<services::OpenServiceMenu>,
    dismissed_service_menu: Option<services::OpenServiceMenu>,
    pointer_menu_dismissal: Option<services::PointerMenuDismissal>,
    pending: Vec<Control>,
    pending_tables: Vec<ProjectedTable>,
    text_fields: HashMap<usize, TextField>,
    shared: bool,
    others: Vec<SavedWindow>,
    archives: Vec<PathBuf>,
    origin: Option<PluginOrigin>,
    project_root: Option<PathBuf>,
    settings_root: Option<settings_files::Root>,
    retiring: bool,
    in_flight_window: Option<WindowWatcher>,
    window_after_menu: Option<WindowAfterMenu>,
    clipboard_intent: ClipboardIntent,
    progress_context: u64,
    focus: FocusHandle,
    dialog_focus: ProjectedDialogFocus,
    position: DockPosition,
    title: String,
    session: Option<Session>,
    busy: bool,
    closed: bool,
    error: Option<String>,
    tab: usize,
    suspended_services_tabs: Option<ServicesTabs>,
    watch_task: Option<Task<()>>,
    changed_files: Vec<PathBuf>,
    git_status_dirty: bool,
    _git_subscription: Subscription,
}
impl PluginPanel {
    fn observe_git(
        git_store: &Entity<project::git_store::GitStore>,
        cx: &mut Context<Self>,
    ) -> Subscription {
        cx.subscribe(git_store, |this: &mut PluginPanel, _, event, _| {
            if matches!(
                event,
                GitStoreEvent::RepositoryAdded
                    | GitStoreEvent::RepositoryRemoved(_)
                    | GitStoreEvent::RepositoryUpdated(_, RepositoryEvent::StatusesChanged, _)
            ) {
                this.git_status_dirty = true;
            }
        })
    }

    fn pending_change_list(&mut self, cx: &App) -> Option<Result<Vec<PathBuf>>> {
        if !std::mem::take(&mut self.git_status_dirty) {
            return None;
        }
        let root = self.project_root.as_deref()?;
        let paths = changed_tracked_paths(self.project.read(cx), root, cx);
        if paths
            .as_ref()
            .is_ok_and(|paths| *paths == self.changed_files)
        {
            return None;
        }
        Some(paths)
    }

    fn render_window_url(&self, controls: &[Control], cx: &Context<Self>) -> Option<AnyElement> {
        let (frame, url) = self.session.as_ref().and_then(|session| {
            let Control::ExternalUrl(target) = controls
                .iter()
                .find(|row| matches!(row, Control::ExternalUrl(_)))?
            else {
                return None;
            };
            Some((session.control_frame(), window_web_destination(target)?))
        })?;
        let label = format!("Open {}", url.as_str());
        Some(
            Button::new(("plugin-external-url", frame.1), label)
                .style(ButtonStyle::Subtle)
                .on_click(cx.listener(move |panel, _, _, cx| {
                    if panel.control_frame_is_current(Some(frame))
                        && panel.project_access_is_current(cx)
                        && ensure_archives_enabled(&panel.archives).is_ok()
                    {
                        cx.open_url(url.as_str());
                    }
                }))
                .into_any_element(),
        )
    }

    fn control_frame_is_current(&self, frame: Option<(u64, u64)>) -> bool {
        !self.busy
            && !self.closed
            && self
                .session
                .as_ref()
                .is_some_and(|session| Some(session.control_frame()) == frame)
    }

    fn project_access_is_current(&self, cx: &App) -> bool {
        self.origin
            .as_ref()
            .is_some_and(|origin| origin.authorizes_project(&self.project, cx))
    }

    fn accept_project_result(&mut self, cx: &mut Context<Self>) -> bool {
        if self.closed {
            return false;
        }
        if !self.project_access_is_current(cx) {
            self.stop(cx);
            cx.emit(PanelEvent::Close);
            return false;
        }
        true
    }

    fn push(&mut self, saved: SavedWindow, cx: &mut Context<Self>) {
        if let Some(token) = self.current_service_menu_token() {
            self.cancel_menu_before_switch(token, WindowAfterMenu::New(saved), cx);
        } else {
            self.show_new_window(saved, cx);
        }
    }

    fn show_new_window(&mut self, saved: SavedWindow, cx: &mut Context<Self>) {
        if !saved.is_authorized(&self.project, cx) {
            return;
        }
        if let Some(previous) = self.session.take() {
            previous.set_projected(false);
            self.others.push(SavedWindow {
                title: self.title.clone(),
                changed_files: std::mem::take(&mut self.changed_files),
                session: previous,
                archives: std::mem::take(&mut self.archives),
                origin: self.origin.take().expect("a running window has an origin"),
                project_root: self.project_root.take(),
                settings_root: self.settings_root.take(),
                shared: self.shared,
                tab: self.tab,
                suspended_services_tabs: self.suspended_services_tabs.take(),
            });
        }
        self.show(saved, false, cx);
    }
    fn show(&mut self, saved: SavedWindow, restoring: bool, cx: &mut Context<Self>) {
        // The new window may have no changed files to send. Retire the old input
        // before installing the new session, even if no replacement request is sent.
        self.retire_in_flight_input();
        self.progress_context = self.progress_context.wrapping_add(1);
        self.service_menu_anchor = None;
        self.pointer_menu_dismissal = None;
        self.dismiss_service_menu();
        self.service_tree_find = None;
        self.service_row_click = None;
        self.tree_scroll = ScrollHandle::new();
        self.service_detail_scroll = ScrollHandle::new();
        *self.service_document_scrolls.get_mut() = ServicesDocumentScrolls::default();
        self.text_fields.clear();
        self.title = saved.title;
        self.changed_files = saved.changed_files;
        self.archives = saved.archives;
        self.origin = Some(saved.origin);
        self.project_root = saved.project_root;
        self.settings_root = saved.settings_root;
        self.shared = saved.shared;
        self.tab = saved.tab;
        self.suspended_services_tabs = saved.suspended_services_tabs;
        self.session = Some(saved.session);
        self.closed = false;
        self.git_status_dirty = true;
        if self.watch_task.is_none() {
            self.watch_task = Some(Self::watch_window(cx));
        }
        self.error = None;
        let input = if restoring {
            WindowInput::RestoreProjection
        } else {
            WindowInput::RefreshChangedFiles
        };
        self.send_input(input, cx);
        cx.notify();
    }
    fn select(&mut self, window_id: u64, cx: &mut Context<Self>) {
        if self.busy {
            return;
        }
        let Some(i) = self
            .others
            .iter()
            .position(|saved| saved.session.control_frame().0 == window_id)
        else {
            return;
        };
        if let Some(token) = self.current_service_menu_token() {
            self.cancel_menu_before_switch(token, WindowAfterMenu::Existing(window_id), cx);
            return;
        }
        let saved = self.others.remove(i);
        if !saved.is_authorized(&self.project, cx) {
            cx.notify();
            return;
        }
        if let Some(previous) = self.session.take() {
            previous.set_projected(false);
            self.others.insert(
                i,
                SavedWindow {
                    title: self.title.clone(),
                    changed_files: std::mem::take(&mut self.changed_files),
                    session: previous,
                    archives: std::mem::take(&mut self.archives),
                    origin: self.origin.take().expect("a running window has an origin"),
                    project_root: self.project_root.take(),
                    settings_root: self.settings_root.take(),
                    shared: self.shared,
                    tab: self.tab,
                    suspended_services_tabs: self.suspended_services_tabs.take(),
                },
            );
        }
        self.show(saved, true, cx);
    }
    fn retire(&mut self, archive: &Path, cx: &mut Context<Self>) {
        WindowAfterMenu::cancel_new(&mut self.window_after_menu, |saved| {
            saved.archives.iter().any(|source| source == archive)
        });
        self.others
            .retain(|saved| !saved.archives.iter().any(|source| source == archive));
        if self.archives.iter().any(|source| source == archive) {
            self.clipboard_intent.revoke();
            self.settings_picker.revoke();
            if self.busy {
                if let Some(window) = &self.in_flight_window {
                    window.mark_closing();
                }
                self.pending.clear();
                self.pending_tables.clear();
                self.window_after_menu = None;
                self.retiring = true;
            } else {
                self.close_current(cx);
            }
        }
        cx.notify();
    }

    fn close_current(&mut self, cx: &mut Context<Self>) {
        if self.busy {
            return;
        }
        drop(self.session.take());
        while let Some(previous) = self.others.pop() {
            if previous.is_authorized(&self.project, cx) {
                self.show(previous, true, cx);
                return;
            }
        }
        self.stop(cx);
    }
    fn retire_in_flight_input(&mut self) {
        self.settings_picker.revoke();
        if let Some(window) = self.in_flight_window.take() {
            window.mark_closing();
        }
        self.clipboard_intent.revoke();
        self.busy = false;
        self.retiring = false;
        self.window_after_menu = None;
        self.pending.clear();
        self.pending_tables.clear();
    }

    fn stop(&mut self, cx: &mut Context<Self>) {
        self.retire_in_flight_input();
        self.service_menu_anchor = None;
        self.pointer_menu_dismissal = None;
        self.dismiss_service_menu();
        self.closed = true;
        self.service_row_click = None;
        self.service_tree_find = None;
        *self.service_document_scrolls.get_mut() = ServicesDocumentScrolls::default();
        self.error = None;
        self.archives.clear();
        self.origin = None;
        self.project_root = None;
        self.settings_root = None;
        self.changed_files.clear();
        self.watch_task = None;
        self.text_fields.clear();
        self.others.clear();
        // Session drop only marks retirement and enqueues the close. Java runs it on the manager.
        drop(self.session.take());
        cx.notify();
    }
    fn click(&mut self, index: usize, cx: &mut Context<Self>) {
        self.dispatch_control(index, None, cx);
    }
    fn watch_window(cx: &mut Context<Self>) -> Task<()> {
        cx.spawn(async move |panel, cx| {
            loop {
                cx.background_executor()
                    .timer(Duration::from_millis(500))
                    .await;
                let Ok(watch) = panel.update(cx, |panel, cx| {
                    if !panel.accept_project_result(cx) {
                        return None;
                    }
                    if panel.settings_picker.is_pending() {
                        if ensure_archives_enabled(&panel.archives).is_err() {
                            panel.close_current(cx);
                        }
                        return None;
                    }
                    let target = panel.window_watch_target()?;
                    if target == WindowWatchTarget::Frame
                        && panel.session.is_some()
                        && panel.git_status_dirty
                    {
                        panel.send_input(WindowInput::RefreshChangedFiles, cx);
                    }
                    panel
                        .session
                        .as_ref()
                        .map(|session| (session.control_frame(), session.watcher(), target))
                }) else {
                    return;
                };
                let Some((frame, watch, target)) = watch else {
                    continue;
                };
                let (watch, changes) = cx
                    .background_spawn(async move {
                        let changes = match target {
                            WindowWatchTarget::Frame => watch.changes_pending(),
                            WindowWatchTarget::ServiceMenu(_) => {
                                watch.service_menu_changes_pending()
                            }
                        };
                        (watch, changes)
                    })
                    .await;
                if panel
                    .update(cx, |panel, cx| {
                        if panel.window_watch_target() != Some(target)
                            || !panel.session.as_ref().is_some_and(|session| {
                                watch.is_for(session) && session.control_frame() == frame
                            })
                        {
                            return;
                        }
                        if !panel.accept_project_result(cx) {
                            return;
                        }
                        if ensure_archives_enabled(&panel.archives).is_err() {
                            panel.close_current(cx);
                            return;
                        }
                        match changes {
                            Ok(true) => panel.send_input(target.refresh(), cx),
                            Ok(false) => {}
                            Err(error) => {
                                panel.service_menu_anchor = None;
                                panel.dismiss_service_menu();
                                panel.settings_picker.revoke();
                                panel.session = None;
                                panel.error = Some(format!("{error:#}"));
                                cx.notify();
                            }
                        }
                    })
                    .is_err()
                {
                    return;
                }
            }
        })
    }

    fn dispatch_control(&mut self, index: usize, activate: Option<bool>, cx: &mut Context<Self>) {
        self.send_input(WindowInput::Click { index, activate }, cx);
    }

    fn activate_rendered_control(
        &mut self,
        origin: RenderedWindowControl,
        index: usize,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let frame = Some(origin.frame);
        if !self.control_frame_is_current(frame) || !origin.accepts(frame, self.tab) {
            return;
        }
        if self
            .session
            .as_ref()
            .is_some_and(|session| is_services_frame(&session.controls))
            && self.focus.contains_focused(window, cx)
        {
            self.dialog_focus.opening_focus = window.focused(cx);
        }
        self.click(index, cx);
    }

    fn prepare_text_fields(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(session) = self.session.as_ref() else {
            return;
        };
        let frame = session.control_frame();
        let mut previous = std::mem::take(&mut self.text_fields);
        for control in &session.controls {
            let Control::TextField {
                index,
                label,
                value,
                enabled: true,
            } = control
            else {
                continue;
            };
            let field = TextField::prepare(
                previous.remove(index),
                frame,
                session.modal_field_id(*index),
                label,
                value,
                window,
                cx,
            );
            self.text_fields.insert(*index, field);
        }
    }

    fn current_text_field(
        &self,
        origin: RenderedWindowControl,
        index: usize,
    ) -> Option<&TextField> {
        let frame = Some(origin.frame);
        if !self.control_frame_is_current(frame) || !origin.accepts(frame, self.tab) {
            return None;
        }
        self.text_fields
            .get(&index)
            .filter(|field| field.frame == origin.frame)
    }

    fn commit_text_field(
        &mut self,
        origin: RenderedWindowControl,
        index: usize,
        cx: &mut Context<Self>,
    ) {
        let Some(field) = self.current_text_field(origin, index) else {
            return;
        };
        let value = field.input.read(cx).text(cx);
        if value != field.value {
            self.send_input(WindowInput::EditText { index, value }, cx);
        }
    }

    fn render_text_field(
        &self,
        index: usize,
        label: &str,
        value: &str,
        enabled: bool,
        cx: &Context<Self>,
    ) -> AnyElement {
        let origin = self.session.as_ref().map(|session| RenderedWindowControl {
            frame: session.control_frame(),
            tab: self.tab,
        });
        let Some((origin, field)) = origin
            .filter(|_| enabled)
            .and_then(|origin| Some((origin, self.current_text_field(origin, index)?)))
        else {
            return Label::new(format!("{label} · {value}"))
                .color(Color::Muted)
                .into_any_element();
        };
        let confirm_focus = field.input.focus_handle(cx);
        let cancel_focus = confirm_focus.clone();
        h_flex()
            .gap_2()
            .items_end()
            .on_action(cx.listener(move |panel, _: &menu::Confirm, window, cx| {
                if confirm_focus.is_focused(window) {
                    cx.stop_propagation();
                    panel.commit_text_field(origin, index, cx);
                }
            }))
            .on_action(cx.listener(move |panel, _: &menu::Cancel, window, cx| {
                if cancel_focus.is_focused(window) {
                    cx.stop_propagation();
                    if let Some(field) = panel.current_text_field(origin, index) {
                        field.revert(window, cx);
                    }
                }
            }))
            .child(div().min_w_0().flex_1().child(field.input.clone()))
            .child(
                Button::new(("plugin-field", index), "Set")
                    .aria_label(format!("Set {label}"))
                    .on_click(cx.listener(move |panel, _, _, cx| {
                        panel.commit_text_field(origin, index, cx);
                    })),
            )
            .into_any_element()
    }

    fn render_window_toggle(
        &self,
        control: &Control,
        focus: Option<&FocusHandle>,
        cx: &Context<Self>,
    ) -> AnyElement {
        let Control::Toggle {
            index,
            label,
            enabled,
            checked,
            kind,
        } = control
        else {
            unreachable!("Expected a toggle control");
        };
        let index = *index;
        let origin = self.session.as_ref().map(|session| RenderedWindowControl {
            frame: session.control_frame(),
            tab: self.tab,
        });
        let id = projected_control_id(
            "window-toggle",
            origin.map(|origin| origin.frame),
            self.tab,
            index,
        );
        window_toggle(
            (id, focus),
            label.clone().into(),
            *kind,
            *checked,
            *enabled && !self.busy,
            cx.listener(move |panel, _, window, cx| {
                if let Some(origin) = origin {
                    panel.activate_rendered_control(origin, index, window, cx);
                }
            }),
            cx,
        )
    }

    fn cancel_menu_before_switch(
        &mut self,
        token: u64,
        target: WindowAfterMenu,
        cx: &mut Context<Self>,
    ) {
        self.send_input_then(
            WindowInput::FinishServiceMenu {
                token,
                command: None,
            },
            Some(target),
            cx,
        );
    }

    fn send_input(&mut self, input: WindowInput, cx: &mut Context<Self>) {
        self.send_input_then(input, None, cx);
    }

    fn send_input_then(
        &mut self,
        input: WindowInput,
        after_menu: Option<WindowAfterMenu>,
        cx: &mut Context<Self>,
    ) {
        // Keep the worker frame stable until delivery or cancellation. Closing,
        // switching sessions and revoking project access still retire the prompt.
        if self.settings_picker.is_pending() {
            return;
        }
        if !matches!(&input, WindowInput::ServiceMenu(_)) {
            self.service_menu_anchor = None;
        }
        self.pointer_menu_dismissal = None;
        self.dismiss_service_menu();
        if !self.accept_project_result(cx) {
            return;
        }
        if let Err(error) = ensure_archives_enabled(&self.archives) {
            self.error = Some(format!("{error:#}"));
            cx.notify();
            return;
        }
        if self.session.is_none() {
            return;
        }
        // Updating Git status replaces the host frame and expires its menu token.
        // Leave the dirty bit set until the host has consumed this selection or cancellation.
        // A button-only chooser or a close button belongs to its projection.
        // Refreshing Git first can replace the frame while reusing its indices.
        let services_frame = self
            .session
            .as_ref()
            .is_some_and(|session| is_services_frame(&session.controls));
        let services_dialog = self.suspended_services_tabs.is_some();
        let feedback = input.feedback(services_frame || services_dialog);
        let services_editor_or_dialog = services_dialog || (self.tab > 0 && services_frame);
        let change_list = if input.defers_changed_files(services_editor_or_dialog) {
            None
        } else {
            self.pending_change_list(cx)
        };
        if change_list.is_none() && matches!(input, WindowInput::RefreshChangedFiles) {
            return;
        }
        let Some(mut session) = self.session.take() else {
            return;
        };
        if matches!(&input, WindowInput::RestoreProjection) {
            // The manager applies this event before the background task requests a fresh frame.
            session.set_projected(true);
        }
        self.service_row_click = None;
        self.in_flight_window = Some(session.watcher());
        self.pending = session.controls.clone();
        self.pending_tables = session.projected_tables().to_vec();
        self.window_after_menu = after_menu;
        self.clipboard_intent
            .on_input(&input, session.control_frame().0);
        feedback.start(&mut self.error);
        self.busy = true;
        cx.notify();
        cx.spawn(async move |this, cx| {
            let settings_answer = matches!(&input, WindowInput::FinishSettingsFilePrompt { .. });
            let mut settings_notice = match &input {
                WindowInput::FinishSettingsFilePrompt { notice, .. } => *notice,
                _ => None,
            };
            let mut recoverable = !matches!(&input, WindowInput::Snapshot);
            let mut sent_changes = None;
            let selects_editor = matches!(&input, WindowInput::AttachEditor(_));
            let opens_service_menu = matches!(&input, WindowInput::ServiceMenu(_));
            let (mut session, outcome, recoverable, sent_changes, settings_notice) = cx
                .background_spawn(async move {
                    let result = (|| -> Result<()> {
                        if let Some(paths) = change_list {
                            // A click can arrive before the next polling tick. Synchronize its
                            // context first and never dispatch a reused index to a different row.
                            let target = input.target(&session.controls).cloned();
                            let old_targets_are_frame_local =
                                has_frame_local_targets(&session.controls);
                            let update = paths.and_then(|paths| {
                                session.set_changed_files(&paths)?;
                                Ok(paths)
                            });
                            match update {
                                Ok(paths) => sent_changes = Some(paths),
                                Err(error) => {
                                    if let Err(clear_error) = session.set_changed_files(&[]) {
                                        recoverable = false;
                                        return Err(error.context(format!(
                                            "Could not clear previous changes: {clear_error:#}"
                                        )));
                                    }
                                    sent_changes = Some(Vec::new());
                                    return Err(error);
                                }
                            }
                            ensure!(
                                input.target_survives_file_refresh(
                                    target.as_ref(),
                                    old_targets_are_frame_local,
                                    &session.controls,
                                ),
                                "The plugin controls changed. Select the action again."
                            );
                        }
                        let outcome = input.perform(
                            &mut session,
                            sent_changes.is_some(),
                            &mut settings_notice,
                        );
                        if settings_answer && outcome.is_err() {
                            // The exchange may have reached Java and staged a file.
                            // Retire that session instead of retrying an ambiguous grant.
                            recoverable = false;
                        }
                        outcome
                    })();
                    (session, result, recoverable, sent_changes, settings_notice)
                })
                .await;
            if this
                .update(cx, |this, cx| {
                    if !this
                        .in_flight_window
                        .as_ref()
                        .is_some_and(|watch| watch.is_for(&session))
                    {
                        return;
                    }
                    this.busy = false;
                    this.in_flight_window = None;
                    if settings_answer {
                        this.settings_picker.revoke();
                    }
                    let after_menu = this.window_after_menu.take();
                    let retiring = std::mem::take(&mut this.retiring);
                    if !this.accept_project_result(cx) {
                        cx.notify();
                        return;
                    }
                    if retiring || ensure_archives_enabled(&this.archives).is_err() {
                        this.pending.clear();
                        this.pending_tables.clear();
                        drop(session);
                        this.close_current(cx);
                        return;
                    }
                    if let Some(changes) = sent_changes {
                        this.changed_files = changes;
                    }
                    match outcome {
                        Ok(()) => {
                            let canceled_menu = if opens_service_menu {
                                abandoned_service_menu_token(
                                    session.service_menu_snapshot.as_ref(),
                                    this.service_menu_anchor.is_some(),
                                )
                            } else {
                                None
                            };
                            let editor_selection = session.take_editor_selection();
                            let clipboard_text = session.take_clipboard_text();
                            let clipboard_owner = session.control_frame().0;
                            let retained_editor = this.retained_services_editor(
                                session.control_frame().0,
                                &session.controls,
                                session.editor_tab_ids(),
                                selects_editor,
                                editor_selection,
                            );
                            this.update_window_tab(
                                &session.controls,
                                selects_editor,
                                editor_selection,
                                retained_editor,
                            );
                            this.session = Some(session);
                            feedback.complete(&mut this.error, settings_notice);
                            if let Some(target) = after_menu {
                                this.pending.clear();
                                this.pending_tables.clear();
                                this.show_window_after_menu(target, cx);
                                return;
                            }
                            if let Some(text) = clipboard_text
                                && this.clipboard_intent.claim(clipboard_owner)
                                && !this.closed
                            {
                                deliver_service_clipboard(clipboard_owner, text, cx);
                            }
                            if let Some(token) = canceled_menu {
                                this.send_input(
                                    WindowInput::FinishServiceMenu {
                                        token,
                                        command: None,
                                    },
                                    cx,
                                );
                                return;
                            }
                        }
                        Err(error) => {
                            this.clipboard_intent.revoke();
                            if opens_service_menu {
                                this.service_menu_anchor = None;
                            }
                            if recoverable {
                                this.session = Some(session);
                            }
                            this.error = Some(format!("{error:#}"));
                        }
                    }
                    this.pending.clear();
                    this.pending_tables.clear();
                    cx.notify();
                })
                .is_err()
            {
                log::debug!("Plugin panel closed while processing input");
            }
        })
        .detach();
    }

    fn show_window_after_menu(&mut self, target: WindowAfterMenu, cx: &mut Context<Self>) {
        match target {
            WindowAfterMenu::New(saved) => {
                self.show_new_window(saved, cx);
            }
            WindowAfterMenu::Existing(id) => {
                self.select(id, cx);
            }
        }
        cx.notify();
    }

    fn retained_services_editor(
        &self,
        window: u64,
        controls: &[Control],
        ids: &std::collections::BTreeMap<usize, std::num::NonZeroU64>,
        selects_editor: bool,
        editor_selection: Option<usize>,
    ) -> Option<usize> {
        if selects_editor || editor_selection.is_some() || !is_services_frame(controls) {
            return None;
        }
        let shown = self.suspended_services_tabs.map_or(self.tab, |tabs| tabs.selected);
        self.service_document_scrolls.borrow().tab_after_refresh(shown, window, controls, ids)
    }

    fn update_window_tab(
        &mut self,
        controls: &[Control],
        selects_editor: bool,
        editor_selection: Option<usize>,
        retained_editor: Option<usize>,
    ) {
        let tab = window_tab_after_frame(
            &self.pending,
            controls,
            self.tab,
            selects_editor,
            &mut self.suspended_services_tabs,
        );
        self.set_tab(
            editor_selection
                .and_then(|index| projected_editor_tab(controls, index))
                .or(retained_editor)
                .unwrap_or(tab),
        );
    }

    fn set_tab(&mut self, tab: usize) {
        if self.tab != tab {
            self.progress_context = self.progress_context.wrapping_add(1);
            self.clipboard_intent.revoke();
            self.settings_picker.discard_selection();
            self.service_row_click = None;
            self.tab = tab;
            self.service_detail_scroll = ScrollHandle::new();
        }
    }

    fn progress_control_origin(&self, frame: Option<(u64, u64)>) -> Option<((u64, u64), u64)> {
        if self.busy
            || self.closed
            || self.service_menu_anchor.is_some()
            || self.service_menu.is_some()
            || self.pointer_menu_dismissal.is_some()
            || self.settings_picker.is_pending()
        {
            return None;
        }
        frame.map(|frame| (frame, self.progress_context))
    }

    fn render_task_progress(
        &self,
        controls: &[Control],
        frame: Option<(u64, u64)>,
        cx: &mut Context<Self>,
    ) -> Option<AnyElement> {
        let origin = self.progress_control_origin(frame);
        let mut rows = controls.iter().enumerate().filter_map(|(position, control)| {
            let Control::Progress(progress) = control else {
                return None;
            };
            let status = match progress.state {
                ProgressState::Running(None) => "Running".to_owned(),
                ProgressState::Running(Some(percent)) => format!("{percent}%"),
                ProgressState::Cancelling => "Cancelling…".to_owned(),
            };
            let mut row = v_flex()
                .id(projected_control_id("task-progress", frame, 0, position))
                .min_w_0()
                .gap_1()
                .child(Label::new(progress.title.clone()).weight(FontWeight::MEDIUM))
                .child(Label::new(status).size(LabelSize::Small).color(Color::Muted));
            for text in [&progress.text, &progress.detail] {
                if !text.is_empty() {
                    row = row.child(Label::new(text.clone()).size(LabelSize::Small));
                }
            }
            if let Some(cancel) = &progress.cancel {
                let index = cancel.index;
                row = row.child(
                    projected_window_button(
                        projected_control_id("task-progress-cancel", frame, 0, index),
                        cancel.label.clone(),
                        origin.is_some(),
                    )
                    .style(ButtonStyle::Outlined)
                    .on_click(cx.listener(move |panel, _, window, cx| {
                        let current = panel.session.as_ref().map(Session::control_frame);
                        if window.is_window_active()
                            && origin.is_some()
                            && origin == panel.progress_control_origin(current)
                        {
                            panel.click(index, cx);
                        }
                    })),
                );
            } else if matches!(progress.state, ProgressState::Running(_)) {
                row = row.child(
                    Label::new("Not cancellable")
                        .size(LabelSize::Small)
                        .color(Color::Muted),
                );
            }
            Some(row)
        });
        let first = rows.next()?;
        Some(
            v_flex()
                .gap_2()
                .child(first)
                .children(rows)
                .into_any_element(),
        )
    }

    fn dismiss_service_menu(&mut self) {
        if let Some(menu) = self.service_menu.take() {
            self.dismissed_service_menu = Some(menu);
        }
    }
}
fn deliver_service_clipboard(_session_id: u64, text: String, cx: &mut Context<PluginPanel>) {
    #[cfg(all(target_os = "macos", debug_assertions, feature = "islands-preview"))]
    if live_qa::observe_clipboard(_session_id, &text, cx) {
        return;
    }
    cx.write_to_clipboard(ClipboardItem::new_string(text));
}

impl EventEmitter<PanelEvent> for PluginPanel {}
impl Focusable for PluginPanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}
impl Panel for PluginPanel {
    fn persistent_name() -> &'static str {
        "PluginToolWindow"
    }
    fn panel_key() -> &'static str {
        "PluginToolWindow"
    }
    fn position(&self, _: &Window, _: &App) -> DockPosition {
        self.position
    }
    fn position_is_valid(&self, p: DockPosition) -> bool {
        self.position == p
    }
    fn set_position(&mut self, _: DockPosition, _: &mut Window, _: &mut Context<Self>) {}
    fn default_size(&self, _: &Window, _: &App) -> Pixels {
        px(350.)
    }
    fn icon(&self, _: &Window, _: &App) -> Option<IconName> {
        Some(IconName::ListTree)
    }
    fn icon_tooltip(&self, _: &Window, _: &App) -> Option<&'static str> {
        Some("Services")
    }
    fn toggle_action(&self) -> Box<dyn Action> {
        Box::new(super::ToggleServices)
    }
    fn activation_priority(&self) -> u32 {
        75
    }
    fn set_active(&mut self, active: bool, _: &mut Window, cx: &mut Context<Self>) {
        if !active {
            self.stop(cx)
        }
    }
}
fn window_web_destination(target: &str) -> Option<http_client::Url> {
    if target.contains('\\') || target.chars().any(|c| c.is_control() || c.is_whitespace()) {
        return None;
    }
    let (_, authority_and_path) = target.split_once("://")?;
    // Check the original authority before URL parsing can normalize it.
    let authority = authority_and_path.split(['/', '?', '#']).next()?;
    if authority.is_empty() || authority.contains(['@', '%']) || authority.ends_with(':') {
        return None;
    }
    let url = http_client::Url::parse(target).ok()?;
    if !matches!(url.scheme(), "http" | "https") {
        return None;
    }
    if let http_client::Host::Ipv4(address) = url.host()?
        && authority.split(':').next()? != address.to_string()
    {
        return None;
    }
    Some(url)
}

impl Render for PluginPanel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if self
            .dismissed_service_menu
            .take()
            .is_some_and(|menu| menu.contains_focus(window, cx))
            && window.is_window_active()
        {
            self.focus.focus(window, cx);
        }
        let dialog_frame = self
            .suspended_services_tabs
            .and_then(|_| self.session.as_ref().map(Session::control_frame));
        let field_focused = self
            .text_fields
            .values()
            .any(|field| field.input.focus_handle(cx).contains_focused(window, cx));
        self.dialog_focus.update(
            dialog_frame,
            self.busy,
            field_focused,
            &self.focus,
            window,
            cx,
        );
        if self.closed {
            let providers = super::plugin_store::plugin_menus::service_windows(cx)
                .enumerate()
                .map(|(index, action)| {
                    let name = action.spec.id.trim_start_matches("Services · ").to_owned();
                    Button::new(("open-service-provider", index), name)
                        .style(ButtonStyle::Outlined)
                        .disabled(self.busy)
                        .on_click(move |_, window, cx| {
                            window.dispatch_action(Box::new(action.clone()), cx);
                        })
                })
                .collect::<Vec<_>>();
            return v_flex()
                .id("services-launcher")
                .size_full()
                .track_focus(&self.focus)
                .overflow_y_scroll()
                .p_3()
                .gap_2()
                .child(Label::new("Services").weight(FontWeight::SEMIBOLD))
                .when(providers.is_empty(), |panel| {
                    panel
                        .child(
                            Label::new("Install a plugin that provides Services.")
                                .color(Color::Muted),
                        )
                        .child(
                            Button::new("browse-services-plugins", "Plugin Marketplace")
                                .style(ButtonStyle::Outlined)
                                .on_click(|_, window, cx| {
                                    window.dispatch_action(Box::new(super::OpenPluginStore), cx);
                                }),
                        )
                })
                .children(providers)
                .into_any_element();
        }
        self.prepare_text_fields(window, cx);
        self.prepare_service_menu(window, cx);
        let controls = self
            .session
            .as_ref()
            .map_or(self.pending.as_slice(), |session| {
                session.controls.as_slice()
            });
        let settings_offer = self.render_settings_file_offer(cx);
        if is_services_frame(controls) {
            let services = self.services_view(controls, window, cx);
            return match settings_offer {
                Some(offer) => v_flex()
                    .size_full()
                    .child(offer)
                    .child(services)
                    .into_any_element(),
                None => services,
            };
        }
        let web_destination = self.render_window_url(controls, cx);
        let close_frame = self.session.as_ref().map(Session::control_frame);
        let mut tabs = h_flex()
            .id("plugin-tabs")
            .tab_group()
            .on_key_down(|event, window, cx| {
                services::navigate_service_tab(event, window, cx);
            })
            .gap_1()
            .flex_wrap();
        let mut content = v_flex()
            .id("plugin-controls")
            .tab_group()
            .when(self.dialog_focus.frame.is_some(), |content| {
                content.track_focus(&self.dialog_focus.scope)
            })
            .on_key_down(|event, window, cx| {
                services::navigate_service_tab(event, window, cx);
            })
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .p_3()
            .gap_2();
        if let Some(session) = &self.session {
            if let Some(error) = &self.error {
                content = content.child(Label::new(error.clone()).color(Color::Error));
            }
            let mut section = 0;
            let count = session
                .controls
                .iter()
                .filter(|c| matches!(c, Control::Tab(_)))
                .count();
            let visible_tab = self.tab.min(count.saturating_sub(1));
            if visible_tab != self.tab {
                self.progress_context = self.progress_context.wrapping_add(1);
                self.clipboard_intent.revoke();
                self.settings_picker.discard_selection();
                self.tab = visible_tab;
            }
            let origin = RenderedWindowControl {
                frame: session.control_frame(),
                tab: self.tab,
            };
            content = content.children(self.render_task_progress(
                &session.controls,
                Some(origin.frame),
                cx,
            ));
            for control in &session.controls {
                if let Control::Tab(name) = control {
                    let i = section;
                    section += 1;
                    if count > 1 || !name.is_empty() {
                        let title = if name.is_empty() {
                            format!("Tab {}", i + 1)
                        } else {
                            name.clone()
                        };
                        tabs = tabs.child(
                            projected_window_button(
                                projected_control_id("plugin-tab", Some(origin.frame), i, i),
                                title,
                                !self.busy,
                            )
                            .style(if i == self.tab {
                                ButtonStyle::Filled
                            } else {
                                ButtonStyle::Subtle
                            })
                            .on_click(cx.listener(
                                move |this, _, _, cx| {
                                    if this.control_frame_is_current(Some(origin.frame)) {
                                        this.set_tab(i);
                                        cx.notify();
                                    }
                                },
                            )),
                        );
                    }
                    continue;
                }
                if section != self.tab + 1 {
                    continue;
                }
                let child = match control {
                    Control::Button {
                        index,
                        label,
                        enabled,
                    } => {
                        let i = *index;
                        projected_window_button(
                            projected_control_id(
                                "plugin-button",
                                Some(origin.frame),
                                origin.tab,
                                i,
                            ),
                            label.clone(),
                            !self.busy && *enabled,
                        )
                        .style(ButtonStyle::Outlined)
                        .on_click(cx.listener(move |this, _, window, cx| {
                            this.activate_rendered_control(origin, i, window, cx);
                        }))
                        .into_any_element()
                    }
                    Control::Toggle { .. } => self.render_window_toggle(control, None, cx),
                    Control::Label(text) => Label::new(text.clone()).into_any_element(),
                    Control::Item(text) => div()
                        .px_2()
                        .py_1()
                        .child(Label::new(text.clone()).truncate())
                        .into_any_element(),
                    Control::Separator => Divider::horizontal().into_any_element(),
                    Control::TextField {
                        index,
                        label,
                        value,
                        enabled,
                    } => self.render_text_field(*index, label, value, *enabled, cx),
                    Control::Unsupported(kind) => {
                        Label::new(format!("Unsupported control · {kind}"))
                            .color(Color::Muted)
                            .into_any_element()
                    }
                    Control::Service(row) => Label::new(row.label.clone())
                        .color(Color::Error)
                        .into_any_element(),
                    Control::Tab(_) => unreachable!("Tabs are handled above"),
                    Control::Progress(_)
                    | Control::ExternalUrl(_)
                    | Control::ToolbarStart
                    | Control::ToolbarEnd => {
                        continue;
                    }
                };
                content = content.child(child);
            }
        } else {
            if self.busy {
                content = content.children(self.render_task_progress(&self.pending, None, cx));
            }
            content = content.child(Label::new(self.error.clone().unwrap_or_else(|| {
                if self.busy {
                    "Updating…".into()
                } else {
                    "Session closed".into()
                }
            })));
        }
        v_flex()
            .size_full()
            .track_focus(&self.focus)
            .child(
                h_flex()
                    .p_2()
                    .gap_1()
                    .child(
                        div().flex_1().min_w_0().child(
                            Label::new(self.title.clone())
                                .weight(FontWeight::SEMIBOLD)
                                .truncate(),
                        ),
                    )
                    .child(
                        IconButton::new("close-plugin-window", IconName::Close)
                            .disabled(self.busy)
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if this.control_frame_is_current(close_frame)
                                    || (close_frame.is_none()
                                        && this.session.is_none()
                                        && !this.busy)
                                {
                                    this.close_current(cx);
                                }
                            })),
                    ),
            )
            .when(!self.others.is_empty(), |panel| {
                panel.child(
                    h_flex()
                        .flex_wrap()
                        .px_2()
                        .gap_1()
                        .children(self.others.iter().map(|saved| {
                            let window_id = saved.session.control_frame().0;
                            Button::new(("switch-plugin", window_id), saved.title.clone())
                                .style(ButtonStyle::Outlined)
                                .disabled(self.busy)
                                .on_click(
                                    cx.listener(move |this, _, _, cx| this.select(window_id, cx)),
                                )
                        })),
                )
            })
            .child(tabs)
            .child(Divider::horizontal())
            .children(web_destination)
            .children(settings_offer)
            .child(content)
            .into_any_element()
    }
}

fn projected_control_id(
    kind: &str,
    frame: Option<(u64, u64)>,
    tab: usize,
    index: usize,
) -> SharedString {
    let (owner, revision) = frame.unwrap_or_default();
    format!("{kind}-{owner}-{revision}-{tab}-{index}").into()
}

fn projected_window_button(
    id: impl Into<ElementId>,
    label: impl Into<SharedString>,
    enabled: bool,
) -> Button {
    Button::new(id, label)
        .disabled(!enabled)
        .when(enabled, |button| button.tab_index(0isize))
}

fn window_toggle(
    (id, focus): (impl Into<ElementId>, Option<&FocusHandle>),
    label: SharedString,
    kind: ToggleKind,
    checked: bool,
    enabled: bool,
    on_click: impl Fn(&ClickEvent, &mut Window, &mut App) + 'static,
    cx: &App,
) -> AnyElement {
    let colors = cx.theme().colors();
    let (role, mark) = match kind {
        ToggleKind::Button => {
            return Button::new(id, label)
                .style(ButtonStyle::Subtle)
                .toggle_state(checked)
                .disabled(!enabled)
                .when(enabled, |button| {
                    button
                        .tab_index(0isize)
                        .when_some(focus, |button, focus| button.track_focus(focus))
                })
                .on_click(on_click)
                .into_any_element();
        }
        ToggleKind::CheckBox => (
            Role::CheckBox,
            ui::Checkbox::new("mark", checked.into())
                .visualization_only(true)
                .disabled(!enabled)
                .into_any_element(),
        ),
        ToggleKind::RadioButton => (
            Role::RadioButton,
            h_flex()
                .size(ui::Checkbox::container_size())
                .justify_center()
                .child(
                    h_flex()
                        .size(px(14.))
                        .justify_center()
                        .rounded_full()
                        .border_1()
                        .border_color(colors.border)
                        .when(checked, |radio| {
                            radio.child(div().size(px(6.)).rounded_full().bg(if enabled {
                                colors.text
                            } else {
                                colors.text_disabled
                            }))
                        }),
                )
                .into_any_element(),
        ),
    };
    let focus_color = colors.border_focused;
    h_flex()
        .id(id)
        .role(role)
        .aria_label(label.clone())
        .aria_disabled(!enabled)
        .aria_toggled(if checked {
            Toggled::True
        } else {
            Toggled::False
        })
        .gap_2()
        .px_1()
        .rounded_sm()
        .border_1()
        .border_color(colors.border_transparent)
        .child(mark)
        .child(Label::new(label).color(if enabled {
            Color::Default
        } else {
            Color::Disabled
        }))
        .when(enabled, |row| {
            row.tab_index(0)
                .when_some(focus, |row, focus| row.track_focus(focus))
                .cursor_pointer()
                .focus_visible(move |style| style.border_color(focus_color))
                .on_click(on_click)
        })
        .into_any_element()
}

#[cfg(test)]
mod tests {
    use super::{
        ClipboardIntent, PluginOrigin, PluginPanel, RenderedWindowControl, WindowAfterMenu,
        WindowInput, trusted, window_project_root, window_tab_after_frame,
    };
    use gpui::{App, AppContext as _, Entity, Focusable as _, ScrollHandle, TestAppContext};
    use potpourri::bridge::windows::{Control, ServiceRole, ServiceRow};
    use project::{
        Project,
        trusted_worktrees::{self, PathTrust, TrustedWorktrees},
    };
    use serde_json::json;
    use std::collections::HashMap;
    use std::path::{Path, PathBuf};
    use util::path;
    use workspace::dock::DockPosition;

    #[test]
    fn confirmation_button_cannot_follow_a_reused_index_to_another_frame_or_tab() {
        let yes = RenderedWindowControl {
            frame: (3, 5),
            tab: 0,
        };
        assert!(yes.accepts(Some((3, 5)), 0));
        assert!(!yes.accepts(Some((3, 6)), 0));
        assert!(!yes.accepts(Some((4, 5)), 0));
        assert!(!yes.accepts(Some((3, 5)), 1));
        assert!(!yes.accepts(None, 0));
    }

    #[gpui::test]
    fn window_toggles_activate_by_keyboard_and_skip_disabled_controls(cx: &mut TestAppContext) {
        use super::{ToggleKind, window_toggle};
        use gpui::{IntoElement, ParentElement, Render, Window};
        use std::{cell::RefCell, rc::Rc};
        use ui::prelude::*;

        struct Fixture(Rc<RefCell<Vec<usize>>>);
        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                v_flex().tab_group().children(
                    [
                        (ToggleKind::CheckBox, false, true),
                        (ToggleKind::RadioButton, true, false),
                        (ToggleKind::RadioButton, false, true),
                        (ToggleKind::Button, true, true),
                        (ToggleKind::Button, true, false),
                        (ToggleKind::Button, false, true),
                    ]
                    .into_iter()
                    .enumerate()
                    .map(|(index, (kind, checked, enabled))| {
                        let activations = self.0.clone();
                        div()
                            .debug_selector(|| format!("test-toggle-row-{index}"))
                            .child(window_toggle(
                                (("test-toggle", index), None),
                                index.to_string().into(),
                                kind,
                                checked,
                                enabled,
                                move |_, _, _| activations.borrow_mut().push(index),
                                cx,
                            ))
                    }),
                )
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let activations = Rc::new(RefCell::new(Vec::new()));
        let (_, cx) = cx.add_window_view(|_, _| Fixture(activations.clone()));
        cx.run_until_parked();
        let selected_fill = cx.update(|_, cx| cx.theme().colors().ghost_element_selected);
        for (selector, checked) in [("test-toggle-row-3", true), ("test-toggle-row-5", false)] {
            let bounds = cx.debug_bounds(selector).expect("toggle button bounds");
            // Sample near the label, within the intrinsic button width.
            let point = gpui::point(bounds.left() + px(8.), bounds.center().y);
            assert_eq!(
                cx.painted_quads_at(point)
                    .iter()
                    .any(|quad| quad.background.as_solid() == Some(selected_fill)),
                checked,
                "{selector}: selected fill",
            );
        }

        cx.update(|window, cx| {
            window.blur(cx);
            window.draw(cx).clear(cx);
        });
        for (key, index) in [("space", 0), ("enter", 2), ("enter", 3), ("space", 5)] {
            cx.update(|window, cx| window.focus_next(cx));
            let count = activations.borrow().len();
            cx.simulate_keystrokes(key);
            assert_eq!(activations.borrow().len(), count);
            cx.simulate_event(gpui::KeyUpEvent {
                keystroke: gpui::Keystroke::parse(key).unwrap(),
            });
            assert_eq!(activations.borrow().get(count), Some(&index));
        }
        assert_eq!(*activations.borrow(), [0, 2, 3, 5]);
    }

    #[test]
    fn service_menu_cancels_empty_or_abandoned_snapshots() {
        use super::abandoned_service_menu_token;
        use potpourri::bridge::windows::{ServiceMenu, ServiceMenuEntry};

        let mut menu = ServiceMenu {
            token: 17,
            entries: Vec::new(),
            icons: Default::default(),
        };
        assert_eq!(abandoned_service_menu_token(None, false), None);
        assert_eq!(abandoned_service_menu_token(Some(&menu), true), Some(17));

        menu.entries.push(ServiceMenuEntry::Action {
            id: 1,
            label: "Inspect".into(),
            enabled: true,
            checked: None,
        });
        assert_eq!(abandoned_service_menu_token(Some(&menu), true), None);
        assert_eq!(abandoned_service_menu_token(Some(&menu), false), Some(17));
    }

    #[test]
    fn service_menu_defers_git_refresh_until_the_host_consumes_the_token() {
        for command in [None, Some(11)] {
            let input = WindowInput::FinishServiceMenu { token: 4, command };
            assert!(input.defers_changed_files(false));
        }
        assert!(!WindowInput::ServiceMenu(7).defers_changed_files(false));
        assert!(!WindowInput::RefreshChangedFiles.defers_changed_files(false));
        assert!(!WindowInput::Snapshot.defers_changed_files(false));
    }

    #[test]
    fn projected_editor_and_button_only_chooser_inputs_defer_git_refresh() {
        for input in [
            WindowInput::Click {
                index: 4,
                activate: None,
            },
            WindowInput::Click {
                index: 6,
                activate: Some(false),
            },
            WindowInput::EditText {
                index: 5,
                value: "draft".into(),
            },
        ] {
            assert!(input.defers_changed_files(true));
            assert!(!input.defers_changed_files(false));
        }
        assert!(!WindowInput::Snapshot.defers_changed_files(true));
    }

    #[gpui::test]
    fn projected_log_chooser_keeps_tab_ownership_and_returns_keyboard_focus(
        cx: &mut TestAppContext,
    ) {
        use super::{
            ProjectedDialogFocus, ServicesTabs, ToggleKind, is_services_frame,
            projected_control_id, projected_editor_tab, projected_window_button, services,
            window_tab_after_frame, window_toggle,
        };
        use gpui::{FocusHandle, KeyUpEvent, Keystroke, Modifiers, Render, Window};
        use ui::prelude::*;

        struct Fixture {
            frame: (u64, u64),
            controls: Vec<Control>,
            tab: usize,
            suspended: Option<ServicesTabs>,
            panel: FocusHandle,
            dialog: ProjectedDialogFocus,
            clicks: Vec<((u64, u64), usize, usize)>,
        }

        impl Fixture {
            fn replace(
                &mut self,
                frame: (u64, u64),
                controls: Vec<Control>,
                selected: Option<usize>,
            ) {
                let restored = window_tab_after_frame(
                    &self.controls,
                    &controls,
                    self.tab,
                    false,
                    &mut self.suspended,
                );
                self.tab = selected
                    .and_then(|index| projected_editor_tab(&controls, index))
                    .unwrap_or(restored);
                self.controls = controls;
                self.frame = frame;
            }
        }

        impl Render for Fixture {
            fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                let chooser = !is_services_frame(&self.controls);
                self.dialog.update(
                    chooser.then_some(self.frame),
                    false,
                    false,
                    &self.panel,
                    window,
                    cx,
                );
                let origin = RenderedWindowControl {
                    frame: self.frame,
                    tab: self.tab,
                };
                let mut pane = v_flex()
                    .id("test-projected-logs")
                    .tab_group()
                    .when(chooser, |pane| pane.track_focus(&self.dialog.scope))
                    .on_key_down(|event, window, cx| {
                        services::navigate_service_tab(event, window, cx);
                    });
                let mut section = 0;
                for control in &self.controls {
                    if let Control::Tab(title) = control {
                        let tab = section;
                        section += 1;
                        if !chooser {
                            pane = pane.child(
                                projected_window_button(
                                    projected_control_id(
                                        "test-log-tab",
                                        Some(origin.frame),
                                        tab,
                                        tab,
                                    ),
                                    title.clone(),
                                    true,
                                )
                                .debug_selector(|| format!("test-log-tab-{tab}"))
                                .on_click(cx.listener(
                                    move |view, _, _, cx| {
                                        if view.frame == origin.frame {
                                            view.tab = tab;
                                            cx.notify();
                                        }
                                    },
                                )),
                            );
                        }
                        continue;
                    }
                    if section != self.tab + 1 {
                        continue;
                    }
                    match control {
                        Control::Label(label) => {
                            pane = pane.child(
                                div()
                                    .debug_selector(|| format!("test-log-{label}"))
                                    .child(label.clone()),
                            );
                        }
                        Control::Button {
                            index,
                            label,
                            enabled,
                        } => {
                            let index = *index;
                            pane = pane.child(
                                projected_window_button(
                                    projected_control_id(
                                        "test-log-command",
                                        Some(origin.frame),
                                        origin.tab,
                                        index,
                                    ),
                                    label.clone(),
                                    *enabled,
                                )
                                .debug_selector(|| format!("test-log-command-{index}"))
                                .on_click(cx.listener(
                                    move |view, _, _, _| {
                                        if origin.accepts(Some(view.frame), view.tab) {
                                            view.clicks.push((view.frame, view.tab, index));
                                        }
                                    },
                                )),
                            );
                        }
                        Control::Toggle {
                            index,
                            label,
                            enabled,
                            checked,
                            kind,
                        } => {
                            let index = *index;
                            pane = pane.child(window_toggle(
                                (
                                    projected_control_id(
                                        "test-source",
                                        Some(origin.frame),
                                        origin.tab,
                                        index,
                                    ),
                                    None,
                                ),
                                label.clone().into(),
                                *kind,
                                *checked,
                                *enabled,
                                cx.listener(move |view, _, _, _| {
                                    if origin.accepts(Some(view.frame), view.tab) {
                                        view.clicks.push((view.frame, view.tab, index));
                                    }
                                }),
                                cx,
                            ));
                        }
                        _ => {}
                    }
                }
                v_flex().size_full().track_focus(&self.panel).child(pane)
            }
        }

        fn logs(editors: &[(&str, usize)]) -> Vec<Control> {
            let mut controls = vec![
                Control::Tab("Services".into()),
                Control::Service(ServiceRow {
                    role: ServiceRole::Details,
                    depth: 0,
                    selected: false,
                    expanded: false,
                    index: None,
                    label: String::new(),
                }),
            ];
            for &(body, index) in editors {
                controls.extend([
                    Control::Tab("Workload log".into()),
                    Control::Label(body.into()),
                    Control::Button {
                        index,
                        label: "Close Workload log".into(),
                        enabled: true,
                    },
                ]);
            }
            controls
        }

        fn chooser(sidecar: bool) -> Vec<Control> {
            vec![
                Control::Tab("Select Log Sources".into()),
                Control::Button {
                    index: 41,
                    label: "Cancel".into(),
                    enabled: true,
                },
                Control::Button {
                    index: 42,
                    label: "Apply".into(),
                    enabled: true,
                },
                Control::Toggle {
                    index: 43,
                    label: "Sidecar".into(),
                    enabled: true,
                    checked: sidecar,
                    kind: ToggleKind::CheckBox,
                },
            ]
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let (view, cx) = cx.add_window_view(|_, cx| Fixture {
            frame: (7, 1),
            controls: logs(&[("original", 10), ("peer", 11)]),
            tab: 1,
            suspended: None,
            panel: cx.focus_handle(),
            dialog: ProjectedDialogFocus::new(cx),
            clicks: Vec::new(),
        });
        let (panel, dialog) = view.read_with(cx, |view, _| {
            (view.panel.clone(), view.dialog.scope.clone())
        });
        cx.update(|window, cx| {
            window.activate_window();
            panel.focus(window, cx);
        });
        cx.run_until_parked();
        let peer = cx.debug_bounds("test-log-tab-2").unwrap().center();
        cx.simulate_click(peer, Modifiers::none());
        cx.run_until_parked();
        assert!(cx.debug_bounds("test-log-peer").is_some());
        assert!(cx.debug_bounds("test-log-original").is_none());
        let original = cx.debug_bounds("test-log-tab-1").unwrap().center();
        cx.simulate_click(original, Modifiers::none());

        view.update(cx, |view, cx| {
            view.replace((7, 2), chooser(false), None);
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, cx| {
            assert!(dialog.is_focused(window));
            window.focus_next(cx);
        });
        cx.simulate_keystrokes("enter");
        view.update(cx, |view, cx| {
            view.replace((7, 3), chooser(true), None);
            cx.notify();
        });
        cx.run_until_parked();
        cx.simulate_event(KeyUpEvent {
            keystroke: Keystroke::parse("enter").unwrap(),
        });
        assert!(view.read_with(cx, |view, _| view.clicks.is_empty()));
        let cancel = cx.debug_bounds("test-log-command-41").unwrap().center();
        cx.simulate_click(cancel, Modifiers::none());
        view.update(cx, |view, cx| {
            assert_eq!(view.clicks, [((7, 3), 0, 41)]);
            view.replace((7, 4), logs(&[("original", 10), ("peer", 11)]), None);
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(panel.is_focused(window)));
        assert!(cx.debug_bounds("test-log-original").is_some());

        view.update(cx, |view, cx| {
            view.replace((7, 5), chooser(true), None);
            cx.notify();
        });
        cx.run_until_parked();
        cx.update(|window, cx| {
            window.focus_next(cx);
            window.focus_next(cx);
        });
        cx.simulate_keystrokes("enter");
        cx.simulate_event(KeyUpEvent {
            keystroke: Keystroke::parse("enter").unwrap(),
        });
        view.update(cx, |view, cx| {
            assert_eq!(view.clicks.last(), Some(&((7, 5), 0, 42)));
            view.replace(
                (7, 6),
                logs(&[("original", 10), ("peer", 11), ("applied", 12)]),
                None,
            );
            cx.notify();
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("test-log-applied").is_some());
        let original = cx.debug_bounds("test-log-tab-1").unwrap().center();
        cx.simulate_click(original, Modifiers::none());
        cx.run_until_parked();
        let close = cx.debug_bounds("test-log-command-10").unwrap().center();
        cx.simulate_click(close, Modifiers::none());
        view.update(cx, |view, cx| {
            assert_eq!(view.clicks.last(), Some(&((7, 6), 1, 10)));
            view.replace((7, 7), logs(&[("peer", 11), ("applied", 12)]), None);
            cx.notify();
        });
        cx.run_until_parked();
        assert!(cx.debug_bounds("test-log-peer").is_some());
        let peer_close = cx.debug_bounds("test-log-command-11").unwrap().center();
        cx.simulate_mouse_down(peer_close, gpui::MouseButton::Left, Modifiers::none());
        view.update(cx, |view, cx| {
            view.replace(
                (7, 8),
                logs(&[("replacement", 10), ("peer", 11), ("applied", 12)]),
                Some(1),
            );
            cx.notify();
        });
        cx.run_until_parked();
        cx.simulate_mouse_up(peer_close, gpui::MouseButton::Left, Modifiers::none());
        assert!(cx.debug_bounds("test-log-replacement").is_some());
        assert!(cx.debug_bounds("test-log-peer").is_none());
        assert_eq!(view.read_with(cx, |view, _| view.clicks.len()), 3);

        let replacement_close = cx.debug_bounds("test-log-command-10").unwrap().center();
        cx.simulate_mouse_down(
            replacement_close,
            gpui::MouseButton::Left,
            Modifiers::none(),
        );
        view.update(cx, |view, cx| {
            view.replace((8, 8), logs(&[("other-window", 10)]), Some(1));
            cx.notify();
        });
        cx.run_until_parked();
        cx.simulate_mouse_up(
            replacement_close,
            gpui::MouseButton::Left,
            Modifiers::none(),
        );
        assert!(cx.debug_bounds("test-log-other-window").is_some());
        assert_eq!(view.read_with(cx, |view, _| view.clicks.len()), 3);
    }

    #[gpui::test]
    fn repeated_services_actions_keep_their_indices_and_expire_with_the_frame(
        cx: &mut TestAppContext,
    ) {
        use gpui::{Modifiers, Render, Window};
        use std::{
            cell::{Cell, RefCell},
            rc::Rc,
        };
        use ui::prelude::*;

        struct Fixture {
            frame: Rc<Cell<Option<(u64, u64)>>>,
            tab: Rc<Cell<usize>>,
            clicks: Rc<RefCell<Vec<usize>>>,
        }

        impl Render for Fixture {
            fn render(&mut self, _: &mut Window, _: &mut Context<Self>) -> impl IntoElement {
                let origin = RenderedWindowControl {
                    frame: (3, 5),
                    tab: 0,
                };
                v_flex().items_start().children(
                    [("fixture-toolbar", 25), ("fixture-detail", 54)].map(|(id, index)| {
                        let frame = self.frame.clone();
                        let tab = self.tab.clone();
                        let clicks = self.clicks.clone();
                        h_flex().debug_selector(|| id.to_owned()).child(
                            Button::new(id, "Forward Ports…").on_click(move |_, _, _| {
                                if origin.accepts(frame.get(), tab.get()) {
                                    clicks.borrow_mut().push(index);
                                }
                            }),
                        )
                    }),
                )
            }
        }

        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
        let frame = Rc::new(Cell::new(Some((3, 5))));
        let tab = Rc::new(Cell::new(0));
        let clicks = Rc::new(RefCell::new(Vec::new()));
        let (_, cx) = cx.add_window_view(|_, _| Fixture {
            frame: frame.clone(),
            tab: tab.clone(),
            clicks: clicks.clone(),
        });
        cx.run_until_parked();
        let toolbar = cx
            .debug_bounds("fixture-toolbar")
            .expect("toolbar action bounds")
            .center();
        let details = cx
            .debug_bounds("fixture-detail")
            .expect("detail action bounds")
            .center();
        assert!(toolbar.y < details.y);
        cx.simulate_click(toolbar, Modifiers::none());
        cx.simulate_click(details, Modifiers::none());
        assert_eq!(*clicks.borrow(), [25, 54]);

        for replacement in [Some((3, 6)), Some((4, 5)), None] {
            frame.set(replacement);
            cx.simulate_click(toolbar, Modifiers::none());
            cx.simulate_click(details, Modifiers::none());
        }
        frame.set(Some((3, 5)));
        tab.set(1);
        cx.simulate_click(details, Modifiers::none());
        assert_eq!(*clicks.borrow(), [25, 54]);

        tab.set(0);
        cx.simulate_click(details, Modifiers::none());
        cx.simulate_click(toolbar, Modifiers::none());
        assert_eq!(*clicks.borrow(), [25, 54, 54, 25]);

        let services = [
            Control::Service(ServiceRow {
                role: ServiceRole::Details,
                depth: 0,
                selected: false,
                expanded: false,
                index: None,
                label: String::new(),
            }),
            Control::Button {
                index: 25,
                label: "Forward Ports…".into(),
                enabled: true,
            },
            Control::Button {
                index: 54,
                label: "Forward Ports…".into(),
                enabled: true,
            },
        ];
        for (index, expected) in [(25, &services[1]), (54, &services[2])] {
            let click = WindowInput::Click {
                index,
                activate: None,
            };
            let target = click.target(&services);
            assert!(std::ptr::eq(
                target.expect("action at its transport index"),
                expected,
            ));
            assert!(!click.target_survives_file_refresh(target, true, &services));
        }
    }

    #[test]
    fn plugin_window_web_destinations_require_http_and_a_host() {
        for target in [
            "https://127.0.0.1:18080/",
            "https://[::1]:18081/",
            "http://localhost:90/",
            "https://[::1]:18081/path@tag?escaped=%20#fragment",
        ] {
            assert_eq!(
                super::window_web_destination(target).unwrap().as_str(),
                target
            );
        }
        for target in [
            "file:///tmp/fixture",
            "javascript:alert(1)",
            "https://::1:18081/",
            "https:localhost",
            "https:///localhost",
            "https://user@localhost/",
            "https://@localhost/",
            "https://:@localhost/",
            "https://%6cocalhost/",
            "https://127.1:18080/",
            "https://010.0.0.1:18080/",
            "https://localhost:/",
            "https://localhost:65536/",
            "https://loca
lhost/",
        ] {
            assert!(super::window_web_destination(target).is_none(), "{target}");
        }
    }

    #[test]
    fn refresh_must_not_reuse_a_button_index_for_another_action() {
        use potpourri::bridge::windows::Control;
        let click = WindowInput::Click {
            index: 1,
            activate: None,
        };
        let button = |label: &str| Control::Button {
            index: 1,
            label: label.to_owned(),
            enabled: true,
        };
        let original = [button("Scan")];
        let unrelated = [Control::Label("Ready".to_owned()), button("Scan")];
        let replaced = [button("Delete")];
        assert_eq!(click.target(&original), click.target(&unrelated));
        assert_ne!(click.target(&original), click.target(&replaced));
        assert_ne!(click.target(&original), click.target(&[]));
    }

    #[test]
    fn refresh_must_not_reuse_the_same_button_in_a_replaced_form() {
        for label in ["Cancel", "Forward"] {
            let click = WindowInput::Click {
                index: 1,
                activate: None,
            };
            let button = Control::Button {
                index: 1,
                label: label.into(),
                enabled: true,
            };
            let form = |value: &str| {
                [
                    Control::Tab("Port mapping".into()),
                    Control::TextField {
                        index: 0,
                        label: "Ports".into(),
                        value: value.into(),
                        enabled: true,
                    },
                    button.clone(),
                ]
            };
            let original = form("65536:8080");
            let successor = form("18080:8080");
            let toolbar = [button.clone()];
            assert_eq!(click.target(&original), click.target(&successor));
            assert!(!click.target_survives_file_refresh(
                click.target(&original),
                super::has_frame_local_targets(&original),
                &successor,
            ));
            // Neither disappearance nor creation of the form can let the index through.
            assert!(!click.target_survives_file_refresh(
                click.target(&original),
                super::has_frame_local_targets(&original),
                &toolbar,
            ));
            assert!(!click.target_survives_file_refresh(
                click.target(&toolbar),
                super::has_frame_local_targets(&toolbar),
                &successor,
            ));
            assert!(click.target_survives_file_refresh(
                click.target(&toolbar),
                super::has_frame_local_targets(&toolbar),
                &toolbar,
            ));
        }
    }

    #[test]
    fn refresh_must_not_reuse_an_identical_text_field_index_in_another_frame() {
        let edit = WindowInput::EditText {
            index: 1,
            value: "4100".into(),
        };
        // A standalone plugin dialog has no Services details row to force expiry.
        let controls = [Control::TextField {
            index: 1,
            label: "Port".into(),
            value: "3000".into(),
            enabled: true,
        }];
        let successor = controls.clone();
        assert_eq!(edit.target(&controls), edit.target(&successor));
        assert!(!edit.target_survives_file_refresh(edit.target(&controls), false, &successor));
    }

    #[gpui::test]
    fn text_field_draft_and_focus_are_local_to_the_projected_frame(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
        });
        let window = cx.add_window(|_, _| gpui::Empty);
        let mut view = gpui::VisualTestContext::from_window(window.into(), cx);
        view.update(|window, cx| {
            let field = super::TextField::prepare(None, (8, 1), None, "Port", "3000", window, cx);
            field.input.focus_handle(cx).focus(window, cx);
            field
                .input
                .update(cx, |input, cx| input.set_text("4100", window, cx));
            let editor = field.input.clone();

            let field =
                super::TextField::prepare(Some(field), (8, 1), None, "Port", "3000", window, cx);
            assert_eq!(field.input, editor);
            assert_eq!(field.input.read(cx).text(cx), "4100");
            assert!(field.input.focus_handle(cx).is_focused(window));
            field.revert(window, cx);
            assert_eq!(field.input.read(cx).text(cx), "3000");
            field
                .input
                .update(cx, |input, cx| input.set_text("4101", window, cx));

            let successor =
                super::TextField::prepare(Some(field), (8, 2), None, "Port", "3000", window, cx);
            assert_ne!(successor.input, editor);
            assert_eq!(successor.input.read(cx).text(cx), "3000");
            assert!(!successor.input.focus_handle(cx).is_focused(window));

            let successor = super::TextField::prepare(
                Some(successor),
                (8, 3),
                None,
                "Port",
                "5200",
                window,
                cx,
            );
            assert_eq!(successor.input.read(cx).text(cx), "5200");
            assert!(!successor.input.focus_handle(cx).is_focused(window));
        });
    }

    #[gpui::test]
    fn modal_text_draft_survives_refresh_only_for_its_current_field(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            theme_settings::init(theme::LoadThemes::JustBase, cx);
            editor::init(cx);
        });
        let window = cx.add_window(|_, _| gpui::Empty);
        let mut view = gpui::VisualTestContext::from_window(window.into(), cx);
        view.update(|window, cx| {
            let id = std::num::NonZeroU64::new(1);
            let field = super::TextField::prepare(None, (8, 1), id, "Port", "3000", window, cx);
            let editor = field.input.clone();
            editor.focus_handle(cx).focus(window, cx);
            editor.update(cx, |input, cx| input.set_text("4100", window, cx));

            let field =
                super::TextField::prepare(Some(field), (8, 2), id, "Port", "3000", window, cx);
            assert_eq!(field.input, editor);
            assert_eq!(field.frame, (8, 2));
            assert_eq!(field.input.read(cx).text(cx), "4100");
            assert!(field.input.focus_handle(cx).is_focused(window));

            let field =
                super::TextField::prepare(Some(field), (8, 3), id, "Port", "5200", window, cx);
            assert_ne!(field.input, editor);
            assert_eq!(field.input.read(cx).text(cx), "5200");
            field
                .input
                .update(cx, |input, cx| input.set_text("6100", window, cx));
            let editor = field.input.clone();
            let field = super::TextField::prepare(
                Some(field),
                (8, 4),
                std::num::NonZeroU64::new(2),
                "Port",
                "5200",
                window,
                cx,
            );
            assert_ne!(field.input, editor);
            assert_eq!(field.input.read(cx).text(cx), "5200");

            field
                .input
                .update(cx, |input, cx| input.set_text("7100", window, cx));
            let editor = field.input.clone();
            let field = super::TextField::prepare(
                Some(field),
                (9, 1),
                std::num::NonZeroU64::new(2),
                "Port",
                "5200",
                window,
                cx,
            );
            assert_ne!(field.input, editor);
            assert_eq!(field.input.read(cx).text(cx), "5200");
        });
    }

    #[test]
    fn change_list_filters_untracked_deleted_and_external_paths() -> anyhow::Result<()> {
        use git::status::{FileStatus, StatusCode};
        use std::path::Path;
        let root = Path::new("workspace");
        let edited = FileStatus::worktree(StatusCode::Modified);
        let entries = [
            (edited, root.join("src/z.java")),
            (edited, root.join("src/z.java")),
            (FileStatus::index(StatusCode::Added), root.join("a.java")),
            (FileStatus::Ignored, root.join("ignored")),
            (FileStatus::Untracked, root.join("private")),
            (
                FileStatus::worktree(StatusCode::Deleted),
                root.join("removed"),
            ),
            (edited, root.join("../outside")),
            (edited, root.to_owned()),
            (edited, Path::new("workspace-old/file").to_owned()),
        ];
        let changes = super::tracked_paths_in_root(root, entries.into_iter())?;
        assert_eq!(changes, [Path::new("a.java"), Path::new("src/z.java")]);
        let many = (0..1025).map(|i| (edited, root.join(i.to_string())));
        assert!(super::tracked_paths_in_root(root, many).is_err());
        Ok(())
    }

    #[test]
    fn services_details_tab_survives_frames_and_selects_new_plugin_tabs() {
        let details = Control::Service(ServiceRow {
            role: ServiceRole::Details,
            depth: 0,
            selected: false,
            expanded: false,
            index: None,
            label: String::new(),
        });
        let without_tabs = [details.clone()];
        let first = Control::Tab("Log".into());
        let with_log = [details, first.clone()];
        let mut suspended = None;
        assert_eq!(
            window_tab_after_frame(&without_tabs, &with_log, 0, false, &mut suspended),
            1
        );
        assert_eq!(
            window_tab_after_frame(&with_log, &with_log, 1, false, &mut suspended),
            1
        );
        assert_eq!(
            window_tab_after_frame(&with_log, &with_log, 0, false, &mut suspended),
            0
        );
        assert_eq!(
            window_tab_after_frame(&with_log, &without_tabs, 1, false, &mut suspended),
            0
        );
        assert_eq!(
            window_tab_after_frame(&[], &[first], 0, false, &mut suspended),
            0
        );
    }

    #[test]
    fn retirement_releases_a_window_waiting_for_menu_cancellation() {
        use std::{cell::Cell, rc::Rc};

        struct Window {
            archives: Vec<PathBuf>,
            released: Rc<Cell<usize>>,
        }

        impl Drop for Window {
            fn drop(&mut self) {
                self.released.set(self.released.get() + 1);
            }
        }

        let released = Rc::new(Cell::new(0));
        let source = PathBuf::from("source.jar");
        let dependency = PathBuf::from("dependency.jar");
        let peer = PathBuf::from("peer.jar");
        let new = || Window {
            archives: vec![source.clone(), dependency.clone()],
            released: released.clone(),
        };
        let retire = |target: &mut Option<WindowAfterMenu<Window>>, archive: &Path| {
            WindowAfterMenu::cancel_new(target, |window| {
                window.archives.iter().any(|source| source == archive)
            });
        };

        let mut pending = Some(WindowAfterMenu::New(new()));
        retire(&mut pending, &peer);
        assert_eq!(released.get(), 0);
        retire(&mut pending, &dependency);
        assert_eq!(released.get(), 1);
        // A late menu reply can no longer consume or display this window.
        assert!(pending.take().is_none());

        let mut reopened = Some(WindowAfterMenu::New(new()));
        retire(&mut reopened, &source);
        assert!(reopened.is_none());
        assert_eq!(released.get(), 2);

        let mut replacement = Some(WindowAfterMenu::New(new()));
        retire(&mut replacement, &peer);
        assert_eq!(released.get(), 2);
        let shown = replacement
            .take()
            .expect("an unrelated retirement leaves this window ready");
        assert!(replacement.take().is_none());
        drop(shown);
        assert_eq!(released.get(), 3);

        let mut selected_peer = Some(WindowAfterMenu::Existing(17));
        retire(&mut selected_peer, &source);
        assert!(matches!(selected_peer, Some(WindowAfterMenu::Existing(17))));
    }

    pub(super) fn test_panel(project: Entity<Project>, cx: &mut App) -> Entity<PluginPanel> {
        let project_root = window_project_root(project.read(cx), cx);
        let origin = PluginOrigin::capture_project(&project, cx);
        let git_store = project.read(cx).git_store().clone();
        cx.new(|cx| PluginPanel {
            project,
            workspace_owner: None,
            origin: Some(origin),
            project_root,
            settings_root: None,
            tree_scroll: ScrollHandle::new(),
            service_row_click: None,
            service_tree_find: None,
            service_detail_scroll: ScrollHandle::new(),
            service_document_scrolls: Default::default(),
            service_menu_anchor: None,
            service_menu: None,
            dismissed_service_menu: None,
            pointer_menu_dismissal: None,
            pending: Vec::new(),
            pending_tables: Vec::new(),
            text_fields: HashMap::new(),
            shared: false,
            others: Vec::new(),
            archives: Vec::new(),
            retiring: false,
            in_flight_window: None,
            window_after_menu: None,
            clipboard_intent: ClipboardIntent::default(),
            progress_context: 0,
            settings_picker: Default::default(),
            focus: cx.focus_handle(),
            dialog_focus: super::ProjectedDialogFocus::new(cx),
            position: DockPosition::Bottom,
            title: "Fixture".into(),
            session: None,
            busy: false,
            closed: false,
            error: None,
            tab: 0,
            suspended_services_tabs: None,
            watch_task: None,
            changed_files: Vec::new(),
            git_status_dirty: false,
            _git_subscription: PluginPanel::observe_git(&git_store, cx),
        })
    }

    #[gpui::test]
    async fn task_progress_cancel_origin_rejects_tab_aba_menu_and_peer(cx: &mut TestAppContext) {
        use super::services::ServiceMenuAnchor;

        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/first"), json!({"file.txt": "fixture"})).await;
        let project = Project::test(fs, [path!("/first").as_ref()], cx).await;
        cx.update(|cx| {
            let panel = test_panel(project, cx);
            panel.update(cx, |panel, _| {
                let frame = Some((11, 3));
                let painted = panel.progress_control_origin(frame);
                assert!(painted.is_some());
                assert_ne!(painted, panel.progress_control_origin(Some((12, 3))));
                assert_ne!(painted, panel.progress_control_origin(Some((11, 4))));
                panel.set_tab(1);
                panel.set_tab(0);
                assert_ne!(painted, panel.progress_control_origin(frame));
                panel.service_menu_anchor = Some(ServiceMenuAnchor::SelectedRow);
                assert_eq!(panel.progress_control_origin(frame), None);
                panel.service_menu_anchor = None;
                panel.busy = true;
                assert_eq!(panel.progress_control_origin(frame), None);
                panel.busy = false;
                panel.closed = true;
                assert_eq!(panel.progress_control_origin(frame), None);
            });
        });
    }

    #[test]
    fn task_progress_cancel_does_not_survive_refresh_with_same_label_and_index() {
        use potpourri::bridge::windows::{ProgressCancel, ProgressState, WindowProgress};

        let controls = [Control::Progress(WindowProgress {
            title: "Deploy".into(),
            text: String::new(),
            detail: String::new(),
            state: ProgressState::Running(None),
            cancel: Some(ProgressCancel {
                index: 0,
                label: "Cancel Deploy".into(),
            }),
        })];
        let input = WindowInput::Click {
            index: 0,
            activate: None,
        };
        let target = input.target(&controls);
        assert!(target.is_some());
        assert!(!input.target_survives_file_refresh(target, false, &controls));
    }

    #[test]
    fn clipboard_intent_survives_only_a_snapshot_and_is_never_restored() {
        let activate = WindowInput::FinishServiceMenu {
            token: 5,
            command: Some(9),
        };
        let mut intent = ClipboardIntent::default();
        for input in [
            WindowInput::Snapshot,
            WindowInput::Click {
                index: 0,
                activate: None,
            },
            WindowInput::ServiceMenu(0),
            WindowInput::FinishServiceMenu {
                token: 5,
                command: None,
            },
        ] {
            intent.on_input(&input, 12);
            assert!(!intent.claim(12));
        }
        intent.on_input(&activate, 12);
        intent.revoke();
        intent.on_input(&WindowInput::Snapshot, 12);
        assert!(!intent.claim(12));
        intent.on_input(&activate, 12);
        assert!(!intent.claim(13));
        assert!(!intent.claim(12));
        intent.on_input(&activate, 12);
        intent.on_input(&WindowInput::Snapshot, 12);
        assert!(intent.claim(12));
        assert!(!intent.claim(12));
    }

    #[gpui::test]
    async fn replacing_a_services_window_clears_the_pending_input_state(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/workspace"), json!({"fixture.txt": "fixture"}))
            .await;
        let project = Project::test(fs, [path!("/workspace").as_ref()], cx).await;
        let panel = cx.update(|cx| test_panel(project, cx));
        panel.update(cx, |panel, _| {
            panel.busy = true;
            panel.retiring = true;
            panel.window_after_menu = Some(WindowAfterMenu::Existing(12));
            panel.pending.push(Control::Tab("Old document".into()));
            panel.clipboard_intent.on_input(
                &WindowInput::FinishServiceMenu {
                    token: 5,
                    command: Some(9),
                },
                12,
            );

            panel.retire_in_flight_input();

            assert!(!panel.busy && !panel.retiring);
            assert!(panel.pending.is_empty() && panel.pending_tables.is_empty());
            assert!(panel.window_after_menu.is_none());
            panel.clipboard_intent.on_input(&WindowInput::Snapshot, 12);
            assert!(!panel.clipboard_intent.claim(12));
        });
    }

    #[gpui::test]
    async fn changed_paths_follow_git_events_and_clear_on_revert(cx: &mut TestAppContext) {
        use git::status::StatusCode;
        use std::path::{Path, PathBuf};
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        let root = Path::new(path!("/workspace"));
        let git_directory = root.join(".git");
        fs.insert_tree(
            root,
            json!({".git": {}, "Modified.java": "class Modified {}", "local.txt": "private"}),
        )
        .await;
        fs.set_status_for_repo(&git_directory, &[]);
        let project = Project::test(fs.clone(), [root], cx).await;
        let panel = cx.update(|cx| test_panel(project, cx));
        cx.run_until_parked();
        panel.update(cx, |panel, _| panel.git_status_dirty = false);
        fs.set_status_for_repo(
            &git_directory,
            &[
                ("Modified.java", StatusCode::Modified.worktree()),
                ("local.txt", git::status::FileStatus::Untracked),
            ],
        );
        cx.run_until_parked();
        panel.update(cx, |panel, cx| {
            let paths = panel.pending_change_list(cx);
            assert!(
                matches!(&paths, Some(Ok(paths)) if *paths == [PathBuf::from("Modified.java")]),
                "{paths:?}"
            );
            panel.changed_files = vec![PathBuf::from("Modified.java")];
            panel.git_status_dirty = true;
            assert!(panel.pending_change_list(cx).is_none());
        });
        fs.set_status_for_repo(&git_directory, &[]);
        cx.run_until_parked();
        panel.update(cx, |panel, cx| {
            let paths = panel.pending_change_list(cx);
            assert!(
                matches!(&paths, Some(Ok(paths)) if paths.is_empty()),
                "{paths:?}"
            );
        });
    }

    #[test]
    fn services_document_viewport_keeps_each_open_editor_scroll() {
        let id = |id| std::num::NonZeroU64::new(id).unwrap();
        let mut scrolls = super::ServicesDocumentScrolls::default();
        let editors = [(2, id(1)), (7, id(2))].into();
        scrolls.prepare(17, 1, Some(2), &editors);
        let first = gpui::point(gpui::px(0.), gpui::px(-240.));
        scrolls.active(1).unwrap().1.scroll.set_offset(first);
        scrolls.prepare(17, 2, Some(7), &editors);
        let origin = gpui::point(gpui::px(0.), gpui::px(0.));
        assert_eq!(scrolls.active(2).unwrap().1.scroll.offset(), origin);
        assert!(scrolls.active(1).is_none());
        let peer = gpui::point(gpui::px(0.), gpui::px(-80.));
        scrolls.active(2).unwrap().1.scroll.set_offset(peer);
        scrolls.prepare(17, 1, Some(2), &editors);
        assert_eq!(scrolls.active(1).unwrap().1.scroll.offset(), first);

        let headers = [
            Control::Tab("Services".into()),
            Control::Service(ServiceRow {
                role: ServiceRole::Details,
                depth: 0,
                selected: false,
                expanded: false,
                index: None,
                label: String::new(),
            }),
            Control::Tab("Same editor".into()),
            Control::Label("peer log".into()),
            Control::Tab("Same editor".into()),
        ];
        let swapped = [(2, id(2)), (4, id(1))].into();
        assert_eq!(scrolls.tab_after_refresh(1, 17, &headers, &swapped), Some(2));
        assert_eq!(scrolls.tab_after_refresh(1, 18, &headers, &swapped), None);
        let reordered = [(2, id(2)), (7, id(3))].into();
        assert_eq!(scrolls.tab_after_refresh(1, 17, &headers, &reordered), Some(0));
        scrolls.prepare(17, 1, Some(2), &reordered);
        assert_eq!(scrolls.active(1).unwrap().1.scroll.offset(), peer);
        assert!(!scrolls.editors.contains_key(&id(1)));
        scrolls.prepare(17, 2, Some(7), &reordered);
        assert_eq!(scrolls.active(2).unwrap().1.scroll.offset(), origin);

        scrolls.prepare(17, 2, Some(7), &Default::default());
        assert!(scrolls.active(2).is_none());
        scrolls.prepare(18, 1, Some(2), &reordered);
        assert_eq!(scrolls.active(1).unwrap().1.scroll.offset(), origin);
    }

    #[gpui::test]
    async fn services_detail_scroll_resets_only_when_changing_tabs(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/project"), json!({"fixture.txt": "fixture"}))
            .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        cx.update(|cx| {
            let panel = test_panel(project, cx);
            panel.update(cx, |panel, _| {
                panel.set_tab(1);
                let offset = gpui::point(gpui::px(0.), gpui::px(-240.));
                let origin = gpui::point(gpui::px(0.), gpui::px(0.));
                panel.service_detail_scroll.set_offset(offset);

                panel.set_tab(1);
                assert_eq!(panel.service_detail_scroll.offset(), offset);

                panel.set_tab(0);
                assert_eq!(panel.service_detail_scroll.offset(), origin);
                panel.set_tab(1);
                assert_eq!(panel.service_detail_scroll.offset(), origin);
            });
        });
    }

    #[gpui::test]
    async fn services_log_tab_returns_after_dialog_and_selects_new_editor_on_confirmation(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/project"), json!({"fixture.txt": "fixture"}))
            .await;
        let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
        cx.update(|cx| {
            let panel = test_panel(project, cx);
            panel.update(cx, |panel, _| {
                let mut services = vec![
                    Control::Service(ServiceRow {
                        role: ServiceRole::Details,
                        depth: 0,
                        selected: false,
                        expanded: false,
                        index: None,
                        label: String::new(),
                    }),
                    Control::Tab("Pod log".into()),
                    Control::Tab("Pod log".into()),
                ];
                let chooser = [Control::Tab("Select Log Sources".into())];
                let progress = [Control::Tab("Progress".into())];

                // Identical titles still represent separate tabs. Use the first log, not the last.
                panel.set_tab(1);
                panel.pending = services.clone();
                panel.update_window_tab(&chooser, false, None, None);
                assert_eq!(panel.tab, 0);
                panel.pending = chooser.to_vec();
                panel.update_window_tab(&progress, false, None, None);
                assert_eq!(panel.tab, 0);
                panel.pending = progress.to_vec();
                panel.update_window_tab(&services, false, None, None);
                assert_eq!(panel.tab, 1);
                assert!(panel.suspended_services_tabs.is_none());

                panel.pending = services.clone();
                panel.update_window_tab(&chooser, false, None, None);
                panel.pending = chooser.to_vec();
                services.push(Control::Tab("Filtered pod log".into()));
                panel.update_window_tab(&services, false, None, None);
                assert_eq!(panel.tab, 3);

                // A later dialog over Details also returns to its own origin.
                panel.set_tab(0);
                panel.pending = services.clone();
                panel.update_window_tab(&chooser, false, None, None);
                panel.pending = chooser.to_vec();
                panel.update_window_tab(&services, false, None, None);
                assert_eq!(panel.tab, 0);
            });
        });
    }

    #[gpui::test]
    async fn reopening_a_log_selects_its_occurrence_without_switching_a_peer(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/first"), json!({"fixture.txt": "fixture"}))
            .await;
        fs.insert_tree(path!("/peer"), json!({"fixture.txt": "fixture"}))
            .await;
        let first = Project::test(fs.clone(), [path!("/first").as_ref()], cx).await;
        let peer = Project::test(fs, [path!("/peer").as_ref()], cx).await;
        cx.update(|cx| {
            let first = test_panel(first, cx);
            let peer = test_panel(peer, cx);
            let controls = vec![
                Control::Tab("Services".into()),
                Control::Service(ServiceRow {
                    role: ServiceRole::Details,
                    depth: 0,
                    selected: false,
                    expanded: false,
                    index: None,
                    label: String::new(),
                }),
                Control::Tab("Pod log".into()),
                Control::Label("First source".into()),
                Control::Tab("Pod log".into()),
                Control::Label("Second source".into()),
            ];
            peer.update(cx, |panel, _| {
                panel.pending = controls.clone();
                panel.set_tab(2);
            });
            first.update(cx, |panel, _| {
                panel.pending = controls.clone();
                panel.set_tab(0);
                panel.update_window_tab(&controls, false, Some(1), None);
                assert_eq!(panel.tab, 1);
                panel.update_window_tab(&controls, false, Some(2), None);
                assert_eq!(panel.tab, 2);

                let ids = [(2, 1), (4, 2)].map(|(header, id)| {
                    (header, std::num::NonZeroU64::new(id).unwrap())
                }).into();
                panel.service_document_scrolls.get_mut().prepare(7, 2, Some(4), &ids);
                let chooser = [Control::Tab("Select Log Sources".into())];
                panel.update_window_tab(&chooser, false, None, None);
                panel.pending = chooser.to_vec();
                assert_eq!(panel.tab, 0);
                let swapped = [(2, ids[&4]), (4, ids[&2])].into();
                let retained = panel.retained_services_editor(7, &controls, &swapped, false, None);
                assert_eq!(retained, Some(1));
                panel.update_window_tab(&controls, false, None, retained);
                assert_eq!(panel.tab, 1);
                panel.pending = controls.clone();
                panel.service_document_scrolls.get_mut().prepare(7, 1, Some(2), &swapped);
                let peer_only = [(2, ids[&2])].into();
                let retained = panel.retained_services_editor(7, &controls[..4], &peer_only, false, None);
                assert_eq!(retained, Some(0));
                panel.update_window_tab(&controls[..4], false, None, retained);
                assert_eq!(panel.tab, 0);

                // An ordinary snapshot must keep the user's navigation to Details.
                panel.set_tab(0);
                panel.update_window_tab(&controls, false, None, None);
                assert_eq!(panel.tab, 0);
                panel.update_window_tab(&controls, false, Some(0), None);
                assert_eq!(panel.tab, 0);
            });
            assert_eq!(peer.read(cx).tab, 2);
        });
    }

    #[gpui::test]
    async fn late_services_result_rejects_replaced_roots_without_touching_the_peer(
        cx: &mut TestAppContext,
    ) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        for root in [
            path!("/first"),
            path!("/old"),
            path!("/replacement"),
            path!("/peer"),
        ] {
            fs.insert_tree(root, json!({"fixture.txt": "fixture"}))
                .await;
        }
        let first = Project::test(
            fs.clone(),
            [path!("/first").as_ref(), path!("/old").as_ref()],
            cx,
        )
        .await;
        let peer = Project::test(fs, [path!("/peer").as_ref()], cx).await;
        let trust_roots = |project: &Entity<Project>, cx: &mut App| {
            let project = project.read(cx);
            let store = project.worktree_store();
            let roots = project
                .visible_worktrees(cx)
                .map(|worktree| PathTrust::Worktree(worktree.read(cx).id()))
                .collect();
            TrustedWorktrees::try_get_global(cx)
                .unwrap()
                .update(cx, |trust, cx| {
                    trust.trust(&store, roots, cx);
                });
        };
        let (first_panel, peer_panel) = cx.update(|cx| {
            trust_roots(&first, cx);
            trust_roots(&peer, cx);
            assert!(window_project_root(first.read(cx), cx).is_none());
            (test_panel(first.clone(), cx), test_panel(peer.clone(), cx))
        });
        first_panel.update(cx, |panel, cx| {
            assert!(panel.accept_project_result(cx));
            panel.error = Some("The service refused the request".into());
            panel.set_tab(1);
            assert_eq!(
                panel.error.as_deref(),
                Some("The service refused the request")
            );
            panel
                .pending
                .push(Control::Label("Old project data".into()));
        });
        let replacement = first
            .update(cx, |project, cx| {
                project.create_worktree(path!("/replacement"), true, cx)
            })
            .await
            .unwrap();
        cx.update(|cx| {
            let old = first
                .read(cx)
                .visible_worktrees(cx)
                .find(|tree| tree.read(cx).abs_path().as_ref() == Path::new(path!("/old")))
                .unwrap();
            let old_id = old.read(cx).id();
            first.update(cx, |project, cx| project.remove_worktree(old_id, cx));
            trust_roots(&first, cx);
            assert!(trusted(first.read(cx), cx));
            assert!(window_project_root(first.read(cx), cx).is_none());
            assert!(
                first
                    .read(cx)
                    .visible_worktrees(cx)
                    .any(|tree| tree == replacement)
            );

            first_panel.update(cx, |panel, cx| {
                assert!(
                    !panel.accept_project_result(cx),
                    "A late result retained the old project origin"
                );
                assert!(panel.closed);
                assert!(panel.pending.is_empty() && panel.error.is_none());
            });
            peer_panel.update(cx, |panel, cx| {
                assert!(panel.accept_project_result(cx));
                assert!(!panel.closed && panel.error.is_none());
            });
        });
    }

    #[gpui::test]
    async fn revoked_project_access_closes_only_the_affected_panel(cx: &mut TestAppContext) {
        cx.update(|cx| {
            settings::init(cx);
            trusted_worktrees::init(Default::default(), cx);
        });
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(path!("/first"), json!({"fixture.txt": "first"}))
            .await;
        fs.insert_tree(path!("/second"), json!({"fixture.txt": "second"}))
            .await;
        let first = Project::test(fs.clone(), [path!("/first").as_ref()], cx).await;
        let second = Project::test(fs, [path!("/second").as_ref()], cx).await;
        let (first_panel, second_panel) = cx.update(|cx| {
            let trust = TrustedWorktrees::try_get_global(cx).unwrap();
            for handle in [&first, &second] {
                let project = handle.read(cx);
                let store = project.worktree_store();
                let worktree = project.visible_worktrees(cx).next().unwrap();
                let trusted_root = PathTrust::Worktree(worktree.read(cx).id());
                trust.update(cx, |trust, cx| {
                    trust.trust(&store, [trusted_root].into_iter().collect(), cx);
                });
            }
            assert!(trusted(first.read(cx), cx));
            assert!(trusted(second.read(cx), cx));
            (
                test_panel(first.clone(), cx),
                test_panel(second.clone(), cx),
            )
        });
        cx.update(|cx| {
            let first_project = first.read(cx);
            let worktree = first_project.visible_worktrees(cx).next().unwrap();
            let restricted = PathTrust::Worktree(worktree.read(cx).id());
            let store = first_project.worktree_store().downgrade();
            TrustedWorktrees::try_get_global(cx)
                .unwrap()
                .update(cx, |trust, cx| {
                    trust.restrict(store, [restricted].into_iter().collect(), cx);
                });
            first_panel.update(cx, |panel, cx| panel.send_input(WindowInput::Snapshot, cx));
            second_panel.update(cx, |panel, cx| panel.send_input(WindowInput::Snapshot, cx));
            assert!(first_panel.read(cx).closed);
            assert!(!second_panel.read(cx).closed);
        });
    }
}
