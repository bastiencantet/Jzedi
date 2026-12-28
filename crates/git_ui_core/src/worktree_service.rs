use std::error::Error;
use std::fmt;
use std::path::{Path, PathBuf};
use std::sync::Arc;

use anyhow::{Context as _, anyhow};
use askpass::AskPassDelegate;
use collections::HashSet;
use fs::Fs;
use gpui::{
    AsyncWindowContext, DismissEvent, Entity, EventEmitter, FocusHandle, Focusable, SharedString,
    Task, TaskExt, WeakEntity,
};
use project::Project;
use project::git_store::{Repository, resolve_registered_worktree_common_dir};
use project::project_settings::ProjectSettings;
use project::trusted_worktrees::{PathTrust, TrustedWorktrees};
use remote::{RemoteConnectionOptions, same_remote_connection_identity};
use settings::Settings;
use ui::prelude::*;
use workspace::{
    MultiWorkspace, OpenMode, PreviousWorkspaceState, ToastView, Workspace, dock::DockPosition,
};
use zed_actions::NewWorktreeBranchTarget;

use git::repository::{FetchOptions, Remote, Worktree as GitWorktree};

use util::ResultExt as _;

use crate::askpass_modal::AskPassModal;
use crate::notifications::{open_output, show_error_toast};
use crate::worktree_names;

/// A remote-tracking branch reference parsed into its remote and branch parts,
/// e.g. `origin/main` -> remote `origin`, branch `main`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct RemoteBranchName {
    pub remote_name: String,
    pub branch_name: String,
}

impl RemoteBranchName {
    pub fn parse(name: &str) -> Option<Self> {
        let name = name.strip_prefix("refs/remotes/").unwrap_or(name);
        let (remote_name, branch_name) = name.split_once('/')?;
        if remote_name.is_empty() || branch_name.is_empty() {
            return None;
        }
        Some(Self {
            remote_name: remote_name.to_string(),
            branch_name: branch_name.to_string(),
        })
    }

    pub fn display_name(&self) -> String {
        format!("{}/{}", self.remote_name, self.branch_name)
    }
}

/// A "create new worktree" option offered to the user. The set of targets is
/// derived from repository state by [`worktree_create_targets`] so that the
/// worktree picker and the sidebar's new-thread menu stay in sync.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum WorktreeCreateTarget {
    CurrentBranch,
    DefaultBranch(RemoteBranchName),
}

impl WorktreeCreateTarget {
    pub fn branch_target(&self) -> NewWorktreeBranchTarget {
        match self {
            WorktreeCreateTarget::CurrentBranch => NewWorktreeBranchTarget::CurrentBranch,
            WorktreeCreateTarget::DefaultBranch(default_branch) => {
                NewWorktreeBranchTarget::RemoteBranch {
                    remote_name: default_branch.remote_name.clone(),
                    branch_name: default_branch.branch_name.clone(),
                }
            }
        }
    }

    pub fn branch_label(
        &self,
        has_multiple_repositories: bool,
        current_branch_name: Option<&str>,
    ) -> String {
        match self {
            WorktreeCreateTarget::DefaultBranch(default_branch) => default_branch.display_name(),
            WorktreeCreateTarget::CurrentBranch => {
                if has_multiple_repositories {
                    "current branches".to_string()
                } else {
                    current_branch_name.unwrap_or("HEAD").to_string()
                }
            }
        }
    }
}

/// Determines which "create new worktree" options to surface for the given
/// repository state: prefer the remote default branch when it differs from the
/// current branch, and otherwise offer the current branch.
pub fn worktree_create_targets(
    has_multiple_repositories: bool,
    default_branch: Option<RemoteBranchName>,
    current_branch_name: Option<&str>,
) -> Vec<WorktreeCreateTarget> {
    if has_multiple_repositories {
        return vec![WorktreeCreateTarget::CurrentBranch];
    }
    let Some(default_branch) = default_branch else {
        return vec![WorktreeCreateTarget::CurrentBranch];
    };
    let is_different =
        current_branch_name.is_none_or(|current| current != default_branch.branch_name);
    let mut targets = vec![WorktreeCreateTarget::DefaultBranch(default_branch)];
    if is_different {
        targets.push(WorktreeCreateTarget::CurrentBranch);
    }
    targets
}

/// Whether a worktree operation is creating a new one or switching to an
/// existing one. Controls whether the source workspace's state (dock layout,
/// open files, agent panel draft) is inherited by the destination.
enum WorktreeOperation {
    Create,
    Switch,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum RemoteBranchFetchMode {
    Fetch,
    UseLocal,
}

impl RemoteBranchFetchMode {
    fn should_fetch(self) -> bool {
        matches!(self, Self::Fetch)
    }
}

#[derive(Debug)]
struct WorktreeFetchError {
    remote_name: String,
    branch_name: String,
    source: anyhow::Error,
}

impl WorktreeFetchError {
    fn remote_branch_name(&self) -> String {
        format!("{}/{}", self.remote_name, self.branch_name)
    }

    fn output(&self) -> String {
        format!("git fetch {} failed:\n{:#}", self.remote_name, self.source)
    }
}

impl fmt::Display for WorktreeFetchError {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            formatter,
            "git fetch {} failed while creating worktree from {}: {}",
            self.remote_name,
            self.remote_branch_name(),
            self.source
        )
    }
}

impl Error for WorktreeFetchError {
    fn source(&self) -> Option<&(dyn Error + 'static)> {
        Some(self.source.as_ref())
    }
}

struct WorktreeFetchFailedToast {
    workspace: WeakEntity<Workspace>,
    worktree_name: Option<String>,
    branch_target: NewWorktreeBranchTarget,
    focused_dock: Option<DockPosition>,
    remote_branch_name: String,
    operation: SharedString,
    output: String,
    focus_handle: FocusHandle,
}

impl WorktreeFetchFailedToast {
    fn new(
        workspace: WeakEntity<Workspace>,
        worktree_name: Option<String>,
        branch_target: NewWorktreeBranchTarget,
        focused_dock: Option<DockPosition>,
        fetch_error: &WorktreeFetchError,
        cx: &mut gpui::Context<Self>,
    ) -> Self {
        Self {
            workspace,
            worktree_name,
            branch_target,
            focused_dock,
            remote_branch_name: fetch_error.remote_branch_name(),
            operation: format!("fetch {}", fetch_error.remote_name).into(),
            output: fetch_error.output(),
            focus_handle: cx.focus_handle(),
        }
    }
}

impl Focusable for WorktreeFetchFailedToast {
    fn focus_handle(&self, _cx: &gpui::App) -> FocusHandle {
        self.focus_handle.clone()
    }
}

impl EventEmitter<DismissEvent> for WorktreeFetchFailedToast {}

impl ToastView for WorktreeFetchFailedToast {
    fn action(&self) -> Option<workspace::ToastAction> {
        None
    }

    fn auto_dismiss(&self) -> bool {
        false
    }
}

impl Render for WorktreeFetchFailedToast {
    fn render(&mut self, _window: &mut Window, cx: &mut gpui::Context<Self>) -> impl IntoElement {
        let workspace_for_retry = self.workspace.clone();
        let worktree_name = self.worktree_name.clone();
        let branch_target = self.branch_target.clone();
        let focused_dock = self.focused_dock;

        let workspace_for_log = self.workspace.clone();
        let operation = self.operation.clone();
        let output = self.output.clone();

        h_flex()
            .id("worktree-fetch-failed-toast")
            .elevation_3(cx)
            .gap_2()
            .py_1p5()
            .pl_2p5()
            .pr_1p5()
            .flex_none()
            .bg(cx.theme().colors().surface_background)
            .shadow_lg()
            .child(
                Icon::new(IconName::XCircle)
                    .size(IconSize::Small)
                    .color(Color::Error),
            )
            .child(Label::new(format!(
                "git fetch failed for {}",
                self.remote_branch_name
            )))
            .child(
                Button::new(
                    "use-local-worktree-base",
                    format!("Use local {}", self.remote_branch_name),
                )
                .color(Color::Muted)
                .on_click(cx.listener(move |_, _event, window, cx| {
                    cx.emit(DismissEvent);
                    if let Some(workspace) = workspace_for_retry.upgrade() {
                        workspace.update(cx, |workspace, cx| {
                            let task = create_worktree_workspace_inner(
                                workspace,
                                &zed_actions::CreateWorktree {
                                    worktree_name: worktree_name.clone(),
                                    branch_target: branch_target.clone(),
                                },
                                None,
                                window,
                                focused_dock,
                                RemoteBranchFetchMode::UseLocal,
                                // User-initiated retry of a foreground create.
                                true,
                                cx,
                            );
                            task.detach_and_log_err(cx);
                        });
                    }
                })),
            )
            .child(
                Button::new("view-worktree-fetch-log", "Show Error Logs")
                    .color(Color::Muted)
                    .on_click(cx.listener(move |_, _event, window, cx| {
                        cx.emit(DismissEvent);
                        let output = output.clone();
                        let operation = operation.clone();
                        workspace_for_log
                            .update(cx, move |workspace, cx| {
                                open_output(operation, workspace, &output, window, cx)
                            })
                            .ok();
                    })),
            )
            .child(
                IconButton::new("dismiss-worktree-fetch-failed-toast", IconName::Close)
                    .shape(ui::IconButtonShape::Square)
                    .icon_size(IconSize::Small)
                    .icon_color(Color::Muted)
                    .on_click(cx.listener(|_, _event, _window, cx| {
                        cx.emit(DismissEvent);
                    })),
            )
    }
}

/// Classifies the project's visible worktrees into git-managed repositories
/// and non-git paths. Each unique repository is returned only once.
pub fn classify_worktrees(
    project: &Project,
    cx: &gpui::App,
) -> (Vec<Entity<Repository>>, Vec<PathBuf>) {
    let repositories = project.repositories(cx).clone();
    let mut git_repos: Vec<Entity<Repository>> = Vec::new();
    let mut non_git_paths: Vec<PathBuf> = Vec::new();
    let mut seen_repo_ids = HashSet::default();

    for worktree in project.visible_worktrees(cx) {
        let wt_path = worktree.read(cx).abs_path();

        let matching_repo = repositories
            .iter()
            .filter_map(|(id, repo)| {
                let work_dir = repo.read(cx).work_directory_abs_path.clone();
                if wt_path.starts_with(work_dir.as_ref()) {
                    Some((*id, repo.clone(), work_dir.as_ref().components().count()))
                } else {
                    None
                }
            })
            .max_by(
                |(left_id, _left_repo, left_depth), (right_id, _right_repo, right_depth)| {
                    left_depth
                        .cmp(right_depth)
                        .then_with(|| left_id.cmp(right_id))
                },
            );

        if let Some((id, repo, _)) = matching_repo {
            if seen_repo_ids.insert(id) {
                git_repos.push(repo);
            }
        } else {
            non_git_paths.push(wt_path.to_path_buf());
        }
    }

    (git_repos, non_git_paths)
}

/// Resolves a branch target into the ref the new worktree should be based on.
/// Returns `None` for `CurrentBranch`, meaning "use the current HEAD".
pub fn resolve_worktree_branch_target(branch_target: &NewWorktreeBranchTarget) -> Option<String> {
    match branch_target {
        NewWorktreeBranchTarget::CurrentBranch => None,
        NewWorktreeBranchTarget::ExistingBranch { name } => Some(name.clone()),
        NewWorktreeBranchTarget::RemoteBranch {
            remote_name,
            branch_name,
        } => Some(format!("refs/remotes/{remote_name}/{branch_name}")),
    }
}

fn remote_branch_to_fetch(branch_target: &NewWorktreeBranchTarget) -> Option<(&str, &str)> {
    match branch_target {
        NewWorktreeBranchTarget::RemoteBranch {
            remote_name,
            branch_name,
        } => Some((remote_name, branch_name)),
        NewWorktreeBranchTarget::CurrentBranch | NewWorktreeBranchTarget::ExistingBranch { .. } => {
            None
        }
    }
}

fn create_worktree_askpass_delegate(
    workspace: WeakEntity<Workspace>,
    operation: impl Into<SharedString>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) -> AskPassDelegate {
    let operation = operation.into();
    let window = window.window_handle();
    AskPassDelegate::new_with_cancellation(
        &mut cx.to_async(),
        move |prompt, tx, cancellation, cx| {
            window
                .update(cx, |_, window, cx| {
                    workspace.update(cx, |workspace, cx| {
                        workspace.toggle_modal(window, cx, |window, cx| {
                            AskPassModal::new(
                                operation.clone(),
                                prompt.into(),
                                tx,
                                cancellation,
                                window,
                                cx,
                            )
                        });
                    })
                })
                .ok();
        },
    )
}

async fn fetch_remote_for_worktree_base(
    git_repos: &[Entity<Repository>],
    remote_name: String,
    askpass_delegates: Vec<AskPassDelegate>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<()> {
    if askpass_delegates.len() != git_repos.len() {
        return Err(anyhow!(
            "Unable to fetch {remote_name}: missing credential prompt delegate"
        ));
    }

    let fetches = cx.update(|_, cx| {
        git_repos
            .iter()
            .cloned()
            .zip(askpass_delegates)
            .map(|(repo, askpass)| {
                repo.update(cx, |repo, cx| {
                    repo.fetch(
                        FetchOptions::Remote(Remote {
                            name: remote_name.clone().into(),
                        }),
                        askpass,
                        cx,
                    )
                })
            })
            .collect::<Vec<_>>()
    })?;

    for fetch in futures::future::join_all(fetches).await {
        fetch??;
    }

    Ok(())
}

/// Kicks off an async git-worktree creation for each repository. Returns:
///
/// - `creation_infos`: a vec of `(repo, new_path, receiver)` tuples.
/// - `path_remapping`: `(old_work_dir, new_worktree_path)` pairs for remapping editor tabs.
///
/// Multiple entries in `git_repos` can be linked worktrees of the *same*
/// underlying repository (e.g. a project that has both the main checkout and
/// one of its linked worktrees open as separate Zed worktrees). Those entries
/// resolve to the same target path via [`Repository::path_for_new_linked_worktree`],
/// so we create the new worktree only once and remap every contributing
/// work directory onto it. Without this dedup, the second `git worktree add`
/// fails with "already exists".
fn start_worktree_creations(
    git_repos: &[Entity<Repository>],
    worktree_name: Option<String>,
    existing_worktree_names: &[String],
    existing_worktree_paths: &HashSet<PathBuf>,
    base_ref: Option<String>,
    worktree_directory_setting: &str,
    rng: &mut impl rand::Rng,
    cx: &mut gpui::App,
) -> anyhow::Result<(
    Vec<(
        Entity<Repository>,
        PathBuf,
        futures::channel::oneshot::Receiver<anyhow::Result<()>>,
    )>,
    Vec<(PathBuf, PathBuf)>,
)> {
    let mut creation_infos = Vec::new();
    let mut path_remapping = Vec::new();
    let mut scheduled_paths: HashSet<PathBuf> = HashSet::default();

    let worktree_name = worktree_name.unwrap_or_else(|| {
        let existing_refs: Vec<&str> = existing_worktree_names.iter().map(|s| s.as_str()).collect();
        worktree_names::generate_worktree_name(&existing_refs, rng)
            .unwrap_or_else(|| "worktree".to_string())
    });

    for repo in git_repos {
        let (work_dir, new_path, receiver) = repo.update(cx, |repo, _cx| {
            let new_path =
                repo.path_for_new_linked_worktree(&worktree_name, worktree_directory_setting)?;
            if existing_worktree_paths.contains(&new_path) {
                anyhow::bail!("A worktree already exists at {}", new_path.display());
            }
            let work_dir = repo.work_directory_abs_path.clone();
            // Only the first repo that resolves to a given target path
            // actually creates the worktree; subsequent linked worktrees of
            // the same repository just contribute a path remapping.
            let receiver = if scheduled_paths.contains(&new_path) {
                None
            } else {
                let target = git::repository::CreateWorktreeTarget::Detached {
                    base_sha: base_ref.clone(),
                };
                Some(repo.create_worktree(target, new_path.clone()))
            };
            anyhow::Ok((work_dir, new_path, receiver))
        })?;
        path_remapping.push((work_dir.to_path_buf(), new_path.clone()));
        if let Some(receiver) = receiver {
            scheduled_paths.insert(new_path.clone());
            creation_infos.push((repo.clone(), new_path, receiver));
        }
    }

    Ok((creation_infos, path_remapping))
}

/// Waits for every in-flight worktree creation to complete. If any
/// creation fails, all successfully-created worktrees are rolled back
/// (removed) so the project isn't left in a half-migrated state.
pub async fn await_and_rollback_on_failure(
    creation_infos: Vec<(
        Entity<Repository>,
        PathBuf,
        futures::channel::oneshot::Receiver<anyhow::Result<()>>,
    )>,
    fs: Arc<dyn Fs>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Vec<PathBuf>> {
    let mut created_paths: Vec<PathBuf> = Vec::new();
    let mut repos_and_paths: Vec<(Entity<Repository>, PathBuf)> = Vec::new();
    let mut first_error: Option<anyhow::Error> = None;

    for (repo, new_path, receiver) in creation_infos {
        repos_and_paths.push((repo.clone(), new_path.clone()));
        match receiver.await {
            Ok(Ok(())) => {
                created_paths.push(new_path);
            }
            Ok(Err(err)) => {
                if first_error.is_none() {
                    first_error = Some(err);
                }
            }
            Err(_canceled) => {
                if first_error.is_none() {
                    first_error = Some(anyhow!("Worktree creation was canceled"));
                }
            }
        }
    }

    let Some(err) = first_error else {
        return Ok(created_paths);
    };

    // Rollback all attempted worktrees
    let mut rollback_futures = Vec::new();
    for (rollback_repo, rollback_path) in &repos_and_paths {
        let receiver = cx
            .update(|_, cx| {
                rollback_repo.update(cx, |repo, _cx| {
                    repo.remove_worktree(rollback_path.clone(), true)
                })
            })
            .ok();

        rollback_futures.push((rollback_path.clone(), receiver));
    }

    let mut rollback_failures: Vec<String> = Vec::new();
    for (path, receiver_opt) in rollback_futures {
        let mut git_remove_failed = false;

        if let Some(receiver) = receiver_opt {
            match receiver.await {
                Ok(Ok(())) => {}
                Ok(Err(rollback_err)) => {
                    log::error!(
                        "git worktree remove failed for {}: {rollback_err}",
                        path.display()
                    );
                    git_remove_failed = true;
                }
                Err(canceled) => {
                    log::error!(
                        "git worktree remove failed for {}: {canceled}",
                        path.display()
                    );
                    git_remove_failed = true;
                }
            }
        } else {
            log::error!(
                "failed to dispatch git worktree remove for {}",
                path.display()
            );
            git_remove_failed = true;
        }

        if git_remove_failed {
            if let Err(fs_err) = fs
                .remove_dir(
                    &path,
                    fs::RemoveOptions {
                        recursive: true,
                        ignore_if_not_exists: true,
                    },
                )
                .await
            {
                let msg = format!("{}: failed to remove directory: {fs_err}", path.display());
                log::error!("{}", msg);
                rollback_failures.push(msg);
            }
        }
    }
    let mut error_message = format!("Failed to create worktree: {err}");
    if !rollback_failures.is_empty() {
        error_message.push_str("\n\nFailed to clean up: ");
        error_message.push_str(&rollback_failures.join(", "));
    }
    Err(anyhow!(error_message))
}

/// Propagates worktree trust from the source workspace to the new workspace.
/// If the source project's worktrees are all trusted, the new worktree paths
/// will also be trusted automatically.
fn maybe_propagate_worktree_trust(
    source_workspace: &WeakEntity<Workspace>,
    new_workspace: &Entity<Workspace>,
    paths: &[PathBuf],
    cx: &mut AsyncWindowContext,
) {
    cx.update(|_, cx| {
        if ProjectSettings::get_global(cx).session.trust_all_worktrees {
            return;
        }
        let source_is_trusted = source_workspace
            .upgrade()
            .map(|workspace| {
                let source_worktree_store = workspace.read(cx).project().read(cx).worktree_store();
                !TrustedWorktrees::has_restricted_worktrees(&source_worktree_store, cx)
            })
            .unwrap_or(false);

        if !source_is_trusted {
            return;
        }

        let worktree_store = new_workspace.read(cx).project().read(cx).worktree_store();
        let paths_to_trust: HashSet<_> = paths
            .iter()
            .filter_map(|path| {
                let (worktree, _) = worktree_store.read(cx).find_worktree(path, cx)?;
                Some(PathTrust::Worktree(worktree.read(cx).id()))
            })
            .collect();

        if !paths_to_trust.is_empty() {
            if let Some(trusted_store) = TrustedWorktrees::try_get_global(cx) {
                trusted_store.update(cx, |store, cx| {
                    store.trust(&worktree_store, paths_to_trust, cx);
                });
            }
        }
    })
    .ok();

    // After trust propagation, refresh the security modal on the new workspace
    // so it dismisses itself if there are no more restricted worktrees.
    cx.update(|window, cx| {
        new_workspace.update(cx, |workspace, cx| {
            workspace.show_worktree_trust_security_modal(false, window, cx);
        });
    })
    .ok();
}

/// Handles the `CreateWorktree` action generically, without any agent panel involvement.
/// Creates a new git worktree, opens the workspace, restores layout and files.
/// Errors are surfaced to the user via toasts; the new workspace handle is
/// discarded. Use [`create_worktree_workspace`] when you need the resulting
/// workspace (e.g., the `create_thread` agent tool spawns a thread in it).
pub fn handle_create_worktree(
    workspace: &mut Workspace,
    action: &zed_actions::CreateWorktree,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    cx: &mut gpui::Context<Workspace>,
) {
    handle_create_worktree_for_repository(
        workspace,
        action,
        None,
        window,
        fallback_focused_dock,
        cx,
    );
}

pub(crate) fn handle_create_worktree_for_repository(
    workspace: &mut Workspace,
    action: &zed_actions::CreateWorktree,
    repository: Option<Entity<Repository>>,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    cx: &mut gpui::Context<Workspace>,
) {
    let task = create_worktree_workspace_inner(
        workspace,
        action,
        repository,
        window,
        fallback_focused_dock,
        RemoteBranchFetchMode::Fetch,
        // The user explicitly asked to create a worktree, so foreground it.
        true,
        cx,
    );
    task.detach_and_log_err(cx);
}

pub fn create_worktree_from_branch(
    workspace: &mut Workspace,
    repository: Entity<Repository>,
    branch_ref: String,
    window: &mut gpui::Window,
    cx: &mut gpui::Context<Workspace>,
) -> Task<anyhow::Result<CreatedWorktreeWorkspace>> {
    let action = zed_actions::CreateWorktree {
        worktree_name: None,
        branch_target: NewWorktreeBranchTarget::ExistingBranch { name: branch_ref },
    };
    create_worktree_workspace_inner(
        workspace,
        &action,
        Some(repository),
        window,
        None,
        RemoteBranchFetchMode::UseLocal,
        true,
        cx,
    )
}

/// Outcome of [`create_worktree_workspace`].
pub struct CreatedWorktreeWorkspace {
    /// The newly opened workspace.
    pub workspace: Entity<Workspace>,
    /// True when the project contained more than one Zed worktree backed by
    /// the same underlying git repository, so they were consolidated into a
    /// single new worktree (they resolve to the same target path). Callers
    /// that care — like the `create_thread` agent tool — can use this to warn
    /// that the result may not reflect every source worktree's state.
    pub consolidated_worktrees: bool,
}

/// Same as [`handle_create_worktree`], but returns a `Task` that resolves to
/// the new workspace once worktree creation and post-open setup are
/// complete. The caller receives errors as `Result`s and is expected to
/// handle them. Note that a small set of early failures (no git repositories,
/// disconnected remote, mid-creation `git fetch` failure) still surface a
/// toast on the source workspace so the user understands why the action
/// didn't take effect; the same error is also returned to the caller.
///
/// Used by the `create_thread` agent tool to spawn a sibling thread inside
/// the newly-opened workspace.
///
/// The new workspace is opened in the **background** (added as a retained
/// tab without switching to it or moving focus), and it's a clean checkout
/// rather than inheriting the source workspace's open files and dock layout.
/// This mirrors how the agent's non-worktree threads are created in the
/// background rather than yanking the user away from what they're doing.
pub fn create_worktree_workspace(
    workspace: &mut Workspace,
    action: &zed_actions::CreateWorktree,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    cx: &mut gpui::Context<Workspace>,
) -> Task<anyhow::Result<CreatedWorktreeWorkspace>> {
    create_worktree_workspace_inner(
        workspace,
        action,
        None,
        window,
        fallback_focused_dock,
        RemoteBranchFetchMode::Fetch,
        // Agent-created worktree workspaces open in the background.
        false,
        cx,
    )
}

fn create_worktree_workspace_inner(
    workspace: &mut Workspace,
    action: &zed_actions::CreateWorktree,
    repository: Option<Entity<Repository>>,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    remote_branch_fetch_mode: RemoteBranchFetchMode,
    activate: bool,
    cx: &mut gpui::Context<Workspace>,
) -> Task<anyhow::Result<CreatedWorktreeWorkspace>> {
    let reuse_branch_checkout = repository.is_some();
    let project = workspace.project().clone();

    if project.read(cx).repositories(cx).is_empty() {
        return Task::ready(Err(anyhow!(
            "create_worktree: no git repository in the project"
        )));
    }
    if project.read(cx).is_via_collab() {
        return Task::ready(Err(anyhow!(
            "create_worktree: not supported in collab projects"
        )));
    }

    // Guard against concurrent creation. We treat a concurrent creation as
    // a hard error here so the caller can surface it; the user-facing
    // wrapper [`handle_create_worktree`] swallows the error via
    // `detach_and_log_err`, matching the pre-existing silent return.
    if workspace.active_worktree_creation().label.is_some() {
        return Task::ready(Err(anyhow!("A worktree creation is already in progress")));
    }

    let previous_state =
        workspace.capture_state_for_worktree_switch(window, fallback_focused_dock, cx);
    let workspace_handle = workspace.weak_handle();
    let window_handle = window.window_handle().downcast::<MultiWorkspace>();
    let remote_connection_options = project.read(cx).remote_connection_options(cx);

    let (git_repos, non_git_paths) = match repository {
        Some(repository) => {
            if !project
                .read(cx)
                .repositories(cx)
                .values()
                .any(|entry| entry == &repository)
            {
                show_error_toast(
                    cx.entity(),
                    "worktree create",
                    anyhow!("The selected Git repository is no longer open"),
                    cx,
                );
                return Task::ready(Err(anyhow!(
                    "The selected Git repository is no longer open"
                )));
            }
            (vec![repository], Vec::new())
        }
        None => classify_worktrees(project.read(cx), cx),
    };

    if git_repos.is_empty() {
        let toast_workspace = cx.entity();
        show_error_toast(
            toast_workspace,
            "worktree create",
            anyhow!("No git repositories found in the project"),
            cx,
        );
        return Task::ready(Err(anyhow!("No git repositories found in the project")));
    }

    if remote_connection_options.is_some() {
        let is_disconnected = project
            .read(cx)
            .remote_client()
            .is_some_and(|client| client.read(cx).is_disconnected());
        if is_disconnected {
            let toast_workspace = cx.entity();
            show_error_toast(
                toast_workspace,
                "worktree create",
                anyhow!("Cannot create worktree: remote connection is not active"),
                cx,
            );
            return Task::ready(Err(anyhow!(
                "Cannot create worktree: remote connection is not active"
            )));
        }
    }

    let worktree_name = action.worktree_name.clone();
    let branch_target = action.branch_target.clone();
    let fetch_askpass_delegates = if remote_branch_fetch_mode.should_fetch() {
        remote_branch_to_fetch(&branch_target)
            .map(|(remote_name, _branch_name)| {
                git_repos
                    .iter()
                    .map(|_| {
                        create_worktree_askpass_delegate(
                            workspace_handle.clone(),
                            format!("git fetch {remote_name}"),
                            window,
                            cx,
                        )
                    })
                    .collect()
            })
            .unwrap_or_default()
    } else {
        Vec::new()
    };
    let display_name: SharedString = worktree_name
        .as_deref()
        .unwrap_or("worktree")
        .to_string()
        .into();

    workspace.set_active_worktree_creation(Some(display_name), false, cx);

    cx.spawn_in(window, async move |_workspace_entity, mut cx| {
        let result = do_create_worktree(
            git_repos,
            non_git_paths,
            worktree_name.clone(),
            branch_target.clone(),
            reuse_branch_checkout,
            fetch_askpass_delegates,
            remote_branch_fetch_mode,
            previous_state,
            workspace_handle.clone(),
            window_handle,
            remote_connection_options,
            activate,
            &mut cx,
        )
        .await;

        if let Err(err) = &result {
            log::error!("Failed to create worktree: {err}");
            workspace_handle
                .update(cx, |workspace, cx| {
                    workspace.set_active_worktree_creation(None, false, cx);
                    if let Some(fetch_error) = err.downcast_ref::<WorktreeFetchError>() {
                        let toast = cx.new(|cx| {
                            WorktreeFetchFailedToast::new(
                                workspace.weak_handle(),
                                worktree_name,
                                branch_target,
                                fallback_focused_dock,
                                fetch_error,
                                cx,
                            )
                        });
                        workspace.toggle_status_toast(toast, cx);
                    } else {
                        show_error_toast(cx.entity(), "worktree create", anyhow!("{err:#}"), cx);
                    }
                })
                .ok();
        }

        result
    })
}

pub fn handle_switch_worktree(
    workspace: &mut Workspace,
    action: &zed_actions::SwitchWorktree,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    cx: &mut gpui::Context<Workspace>,
) {
    handle_switch_worktree_for_repository(
        workspace,
        action,
        None,
        window,
        fallback_focused_dock,
        cx,
    );
}

pub(crate) fn handle_switch_worktree_for_repository(
    workspace: &mut Workspace,
    action: &zed_actions::SwitchWorktree,
    repository: Option<Entity<Repository>>,
    window: &mut gpui::Window,
    fallback_focused_dock: Option<DockPosition>,
    cx: &mut gpui::Context<Workspace>,
) {
    let project = workspace.project().clone();

    if project.read(cx).repositories(cx).is_empty() {
        log::error!("switch_to_worktree: no git repository in the project");
        return;
    }
    if project.read(cx).is_via_collab() {
        log::error!("switch_to_worktree: not supported in collab projects");
        return;
    }

    // Guard against concurrent creation
    if workspace.active_worktree_creation().label.is_some() {
        return;
    }

    let previous_state =
        workspace.capture_state_for_worktree_switch(window, fallback_focused_dock, cx);
    let workspace_handle = workspace.weak_handle();
    let window_handle = window.window_handle().downcast::<MultiWorkspace>();
    let was_foreground = window.is_window_active();
    let remote_connection_options = project.read(cx).remote_connection_options(cx);

    let display_name: SharedString = action.display_name.clone().into();

    workspace.set_active_worktree_creation(Some(display_name), true, cx);

    let worktree_path = action.path.clone();

    cx.spawn_in(window, async move |_workspace_entity, mut cx| {
        let result = do_switch_worktree(
            worktree_path,
            project,
            repository,
            previous_state,
            workspace_handle.clone(),
            window_handle,
            was_foreground,
            remote_connection_options,
            &mut cx,
        )
        .await;

        if let Err(err) = &result {
            log::error!("Failed to switch worktree: {err}");
            workspace_handle
                .update(cx, |workspace, cx| {
                    workspace.set_active_worktree_creation(None, false, cx);
                    show_error_toast(cx.entity(), "worktree switch", anyhow!("{err:#}"), cx);
                })
                .ok();
        }

        result
    })
    .detach_and_log_err(cx);
}

async fn do_create_worktree(
    git_repos: Vec<Entity<Repository>>,
    non_git_paths: Vec<PathBuf>,
    worktree_name: Option<String>,
    branch_target: NewWorktreeBranchTarget,
    reuse_branch_checkout: bool,
    fetch_askpass_delegates: Vec<AskPassDelegate>,
    remote_branch_fetch_mode: RemoteBranchFetchMode,
    previous_state: PreviousWorkspaceState,
    workspace: WeakEntity<Workspace>,
    window_handle: Option<gpui::WindowHandle<MultiWorkspace>>,
    remote_connection_options: Option<RemoteConnectionOptions>,
    activate: bool,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<CreatedWorktreeWorkspace> {
    // List existing worktrees from all repos to detect name collisions
    let worktree_receivers: Vec<_> = cx.update(|_, cx| {
        git_repos
            .iter()
            .map(|repo| repo.update(cx, |repo, _cx| repo.worktrees()))
            .collect()
    })?;
    let worktree_directory_setting = cx.update(|_, cx| {
        ProjectSettings::get_global(cx)
            .git
            .worktree_directory
            .clone()
    })?;

    let mut existing_worktree_names = Vec::new();
    let mut existing_worktree_paths = HashSet::default();
    let mut branch_checkouts = HashSet::default();
    let requested_local_branch = match &branch_target {
        NewWorktreeBranchTarget::ExistingBranch { name }
            if reuse_branch_checkout && name.starts_with("refs/heads/") =>
        {
            Some(name.as_str())
        }
        _ => None,
    };
    for result in futures::future::join_all(worktree_receivers).await {
        match result {
            Ok(Ok(worktrees)) => {
                for worktree in worktrees {
                    if !worktree.is_main
                        && !worktree.is_bare
                        && requested_local_branch
                            .is_some_and(|name| worktree.ref_name.as_deref() == Some(name))
                    {
                        branch_checkouts.insert(worktree.path.clone());
                    }
                    if let Some(name) = worktree
                        .path
                        .parent()
                        .and_then(|p| p.file_name())
                        .and_then(|n| n.to_str())
                    {
                        existing_worktree_names.push(name.to_string());
                    }
                    existing_worktree_paths.insert(worktree.path.clone());
                }
            }
            Ok(Err(err)) => {
                if requested_local_branch.is_some() {
                    return Err(err);
                }
                Err::<(), _>(err).log_err();
            }
            Err(err) if requested_local_branch.is_some() => return Err(err.into()),
            Err(_) => {}
        }
    }

    if branch_checkouts.len() > 1 {
        anyhow::bail!("The selected branch is checked out in more than one linked worktree");
    }
    if let Some(path) = branch_checkouts.into_iter().next() {
        let path = resolve_local_checkout(
            &path,
            remote_connection_options.as_ref(),
            git_repos
                .first()
                .context("The worktree repository is unavailable")?,
            false,
            cx,
        )
        .await?;
        let opened = activate_workspace_with_worktree(
            &path,
            window_handle,
            remote_connection_options.as_ref(),
            cx,
        )?;
        let opened = if let Some(opened) = opened {
            workspace
                .update(cx, |workspace, cx| {
                    workspace.set_active_worktree_creation(None, false, cx)
                })
                .ok();
            opened
        } else {
            open_worktree_workspace(
                vec![path.clone()],
                Vec::new(),
                Vec::new(),
                false,
                previous_state,
                workspace,
                window_handle,
                remote_connection_options,
                WorktreeOperation::Switch,
                true,
                cx,
            )
            .await?
        };
        opened.update(cx, |workspace, cx| {
            activate_repository_for_checkout(workspace, &path, cx)
        });
        return Ok(CreatedWorktreeWorkspace {
            workspace: opened,
            consolidated_worktrees: false,
        });
    }

    if remote_branch_fetch_mode.should_fetch()
        && let Some((remote_name, branch_name)) = remote_branch_to_fetch(&branch_target)
    {
        let remote_name = remote_name.to_string();
        let branch_name = branch_name.to_string();
        if let Err(error) = fetch_remote_for_worktree_base(
            &git_repos,
            remote_name.clone(),
            fetch_askpass_delegates,
            cx,
        )
        .await
        {
            return Err(WorktreeFetchError {
                remote_name,
                branch_name,
                source: error,
            }
            .into());
        }
    }

    let mut rng = rand::rng();

    let base_ref = resolve_worktree_branch_target(&branch_target);

    let (creation_infos, path_remapping) = cx.update(|_, cx| {
        start_worktree_creations(
            &git_repos,
            worktree_name,
            &existing_worktree_names,
            &existing_worktree_paths,
            base_ref,
            &worktree_directory_setting,
            &mut rng,
            cx,
        )
    })??;

    let fs = cx.update(|_, cx| <dyn Fs>::global(cx))?;

    let creation_pairs: Vec<(Entity<Repository>, PathBuf)> = creation_infos
        .iter()
        .map(|(repo, path, _)| (repo.clone(), path.clone()))
        .collect();

    let created_paths = await_and_rollback_on_failure(creation_infos, fs, cx).await?;

    // Record each created worktree so thread archival can later verify that
    // Zed created it before deleting it from disk. Failures are non-fatal:
    // the worktree just won't be eligible for automatic archival.
    for (repo, path) in creation_pairs {
        crate::created_worktrees::record_created_worktree_for_repo(
            &repo,
            &path,
            remote_connection_options.as_ref(),
            cx,
        )
        .await;
    }

    // `path_remapping` has one entry per source git repo, while `created_paths`
    // has one per *unique* target worktree. When the former is larger, two or
    // more source repos were linked worktrees of the same underlying
    // repository and `start_worktree_creations` consolidated them.
    let consolidated_worktrees = path_remapping.len() > created_paths.len();

    let mut all_paths = created_paths;
    let has_non_git = !non_git_paths.is_empty();
    all_paths.extend(non_git_paths.iter().cloned());

    let workspace = open_worktree_workspace(
        all_paths,
        path_remapping,
        non_git_paths,
        has_non_git,
        previous_state,
        workspace,
        window_handle,
        remote_connection_options,
        WorktreeOperation::Create,
        activate,
        cx,
    )
    .await?;

    Ok(CreatedWorktreeWorkspace {
        workspace,
        consolidated_worktrees,
    })
}

async fn registered_worktree(
    project: &Entity<Project>,
    worktree_path: &Path,
    expected: Option<&Entity<Repository>>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<(Entity<Repository>, GitWorktree)> {
    let repositories = project.read_with(cx, |project, cx| {
        project
            .repositories(cx)
            .values()
            .filter(|repo| expected.is_none_or(|expected| *repo == expected))
            .cloned()
            .collect::<Vec<_>>()
    });
    let worktree_requests: Vec<_> = repositories
        .iter()
        .map(|repo| (repo, repo.update(cx, |repo, _| repo.worktrees())))
        .collect();
    for (repository, request) in worktree_requests {
        if let Ok(Ok(worktrees)) = request.await
            && let Some(worktree) = worktrees
                .into_iter()
                .find(|worktree| worktree.path.as_path() == worktree_path && !worktree.is_bare)
            && project.read_with(cx, |project, cx| {
                project
                    .repositories(cx)
                    .values()
                    .any(|repo| repo == repository)
            })
        {
            return Ok((repository.clone(), worktree));
        }
    }
    anyhow::bail!("The requested worktree no longer belongs to this project");
}

/// Opens the selected registered checkout in its own local window.
pub fn open_local_worktree_in_new_window(
    workspace: &mut Workspace,
    path: PathBuf,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) -> Task<anyhow::Result<Entity<Workspace>>> {
    let project = workspace.project().clone();
    cx.spawn_in(window, async move |workspace, cx| {
        let (owner, registration) = registered_worktree(&project, &path, None, cx).await?;
        let path = resolve_local_checkout(&path, None, &owner, registration.is_main, cx).await?;
        open_local_worktree_path_in_new_window(&workspace, path, cx).await
    })
}

pub(crate) fn open_selected_worktree_in_new_window(
    workspace: &mut Workspace,
    path: PathBuf,
    repository: Entity<Repository>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) -> Task<anyhow::Result<()>> {
    let project = workspace.project().clone();
    let connection = project.read(cx).remote_connection_options(cx);
    let is_local = project.read(cx).is_local();
    let app_state = workspace.app_state().clone();
    let was_foreground = window.is_window_active();
    cx.spawn_in(window, async move |workspace, cx| {
        let (owner, registration) =
            registered_worktree(&project, &path, Some(&repository), cx).await?;
        let path = if is_local {
            resolve_local_checkout(&path, None, &owner, registration.is_main, cx).await?
        } else {
            path
        };
        let source_is_current = workspace.update_in(cx, |workspace, window, _| {
            workspace.is_active_in_window() && (!was_foreground || window.is_window_active())
        })?;
        anyhow::ensure!(
            source_is_current,
            "The requesting workspace changed before opening the worktree"
        );
        if is_local {
            open_local_worktree_path_in_new_window(&workspace, path, cx).await?;
        } else if let Some(connection) = connection {
            crate::worktree_picker::open_remote_worktree(
                connection,
                vec![path],
                app_state,
                workspace,
                cx,
            )
            .await?;
        }
        Ok(())
    })
}

async fn open_local_worktree_path_in_new_window(
    workspace: &WeakEntity<Workspace>,
    path: PathBuf,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Entity<Workspace>> {
    workspace
        .update_in(cx, |workspace, window, cx| {
            workspace.open_workspace_for_paths(OpenMode::NewWindow, vec![path], window, cx)
        })?
        .await
}

async fn do_switch_worktree(
    worktree_path: PathBuf,
    project: Entity<Project>,
    repository: Option<Entity<Repository>>,
    previous_state: PreviousWorkspaceState,
    workspace: WeakEntity<Workspace>,
    window_handle: Option<gpui::WindowHandle<MultiWorkspace>>,
    was_foreground: bool,
    remote_connection_options: Option<RemoteConnectionOptions>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Entity<Workspace>> {
    let (owner, registration) =
        registered_worktree(&project, &worktree_path, repository.as_ref(), cx).await?;
    let worktree_path = resolve_local_checkout(
        &worktree_path,
        remote_connection_options.as_ref(),
        &owner,
        registration.is_main,
        cx,
    )
    .await?;
    let all_paths = project.read_with(cx, |project, cx| {
        switch_worktree_paths(project, &owner, &worktree_path, cx)
    });
    if let Some(opened) = activate_existing_switch_workspace(
        &util::path_list::PathList::new(&all_paths),
        &workspace,
        window_handle,
        was_foreground,
        remote_connection_options.as_ref(),
        cx,
    )? {
        workspace
            .update(cx, |workspace, cx| {
                workspace.set_active_worktree_creation(None, false, cx);
            })
            .ok();
        opened.update(cx, |workspace, cx| {
            activate_repository_for_checkout(workspace, &worktree_path, cx)
        });
        return Ok(opened);
    }

    let opened = open_worktree_workspace(
        all_paths,
        Vec::new(),
        Vec::new(),
        false,
        previous_state,
        workspace,
        window_handle,
        remote_connection_options,
        WorktreeOperation::Switch,
        // Switching is always an explicit, foreground user action.
        true,
        cx,
    )
    .await?;
    opened.update(cx, |workspace, cx| {
        activate_repository_for_checkout(workspace, &worktree_path, cx)
    });
    Ok(opened)
}

fn activate_existing_switch_workspace(
    paths: &util::path_list::PathList,
    source: &WeakEntity<Workspace>,
    source_window: Option<gpui::WindowHandle<MultiWorkspace>>,
    was_foreground: bool,
    host: Option<&RemoteConnectionOptions>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Option<Entity<Workspace>>> {
    let source_window = source_window.context("The requesting worktree window was closed")?;
    let source_is_current = source_window.update(cx, |multi, window, _| {
        multi.workspace() == source && (!was_foreground || window.is_window_active())
    })?;
    anyhow::ensure!(
        source_is_current,
        "The requesting workspace changed before switching worktrees"
    );

    let peers = cx.update(|_, cx| {
        cx.active_window()
            .into_iter()
            .chain(cx.window_stack().into_iter().flatten())
            .chain(cx.windows())
            .filter_map(|window| window.downcast::<MultiWorkspace>())
            .filter(|window| *window != source_window)
            .collect::<Vec<_>>()
    })?;
    for candidate in std::iter::once(source_window).chain(peers) {
        let found = candidate.update(cx, |multi, window, cx| {
            let workspace = multi
                .workspace_for_paths(paths, host, cx)
                .filter(|workspace| {
                    let project = workspace.read(cx).project().read(cx);
                    host.is_some() || project.is_local()
                })?;
            multi.activate(workspace.clone(), None, window, cx);
            if candidate != source_window {
                window.activate_window();
            }
            Some(workspace)
        });
        if let Ok(Some(workspace)) = found {
            return Ok(Some(workspace));
        }
    }
    Ok(None)
}

async fn resolve_local_checkout(
    path: &Path,
    host: Option<&RemoteConnectionOptions>,
    owner: &Entity<Repository>,
    is_main: bool,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<PathBuf> {
    if host.is_none() {
        let fs = cx.update(|_, cx| <dyn Fs>::global(cx))?;
        let metadata = fs.metadata(path).await?;
        anyhow::ensure!(
            metadata.as_ref().is_some_and(|metadata| metadata.is_dir),
            "The worktree directory is unavailable: {}",
            path.display()
        );
        // A registered worktree can outlive its directory. An alias in its
        // place is not the checkout recorded by Git.
        anyhow::ensure!(
            metadata.is_some_and(|metadata| !metadata.is_symlink),
            "The registered worktree was replaced with a symbolic link: {}",
            path.display()
        );
        let canonical = fs.canonicalize(path).await?;
        let common_dir = owner.read_with(cx, |repo, _| repo.common_dir_abs_path.clone());
        let expected = fs.canonicalize(&common_dir).await?;
        let actual = resolve_registered_worktree_common_dir(fs.as_ref(), &canonical, is_main).await;
        anyhow::ensure!(
            actual.as_ref() == Some(&expected),
            "The registered worktree no longer points to its Git repository or checkout: {}",
            path.display()
        );
        return Ok(canonical);
    }
    Ok(path.to_path_buf())
}

fn switch_worktree_paths(
    project: &Project,
    owner: &Entity<Repository>,
    target: &Path,
    cx: &gpui::App,
) -> Vec<PathBuf> {
    let style = project.path_style(cx);
    let roots: Vec<_> = project
        .visible_worktrees(cx)
        .map(|worktree| worktree.read(cx).abs_path())
        .collect();
    if roots.iter().any(|root| same_checkout(style, root, target)) {
        return roots.iter().map(|root| root.to_path_buf()).collect();
    }

    let common_dir = &owner.read(cx).common_dir_abs_path;
    let repositories = project.repositories(cx);
    let mut paths = vec![target.to_path_buf()];
    paths.extend(
        roots
            .iter()
            .filter(|root| {
                let closest_repo = repositories
                    .values()
                    .map(|repo| repo.read(cx))
                    .filter_map(|repo| {
                        let relative = style.strip_prefix(root, &repo.work_directory_abs_path)?;
                        Some((relative.components().count(), repo))
                    })
                    .min_by_key(|(depth, _)| *depth)
                    .map(|(_, repo)| repo);
                closest_repo.is_none_or(|repo| repo.common_dir_abs_path != *common_dir)
            })
            .map(|root| root.to_path_buf()),
    );
    paths
}

fn same_checkout(style: util::paths::PathStyle, left: &Path, right: &Path) -> bool {
    style
        .strip_prefix(left, right)
        .is_some_and(|relative| relative.is_empty())
}

fn activate_workspace_with_worktree(
    target: &Path,
    window_handle: Option<gpui::WindowHandle<MultiWorkspace>>,
    host: Option<&RemoteConnectionOptions>,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Option<Entity<Workspace>>> {
    let Some(source_window) = window_handle else {
        return Ok(None);
    };
    let other_windows = cx.update(|_, cx| {
        cx.windows()
            .into_iter()
            .filter_map(|window| window.downcast::<MultiWorkspace>())
            .filter(|window| *window != source_window)
            .collect::<Vec<_>>()
    })?;
    for window_handle in std::iter::once(source_window).chain(other_windows) {
        let workspace = window_handle.update(cx, |multi_workspace, window, cx| {
            let workspace = std::iter::once(multi_workspace.workspace())
                .chain(multi_workspace.workspaces())
                .find(|workspace| {
                    let workspace = workspace.read(cx);
                    let project = workspace.project().read(cx);
                    (host.is_some() || project.is_local())
                        && same_remote_connection_identity(
                            host,
                            project.remote_connection_options(cx).as_ref(),
                        )
                        && workspace
                            .root_paths(cx)
                            .iter()
                            .any(|root| same_checkout(project.path_style(cx), root, target))
                })
                .cloned();
            if let Some(workspace) = &workspace {
                multi_workspace.activate(workspace.clone(), None, window, cx);
                if window_handle != source_window {
                    window.activate_window();
                }
            }
            workspace
        })?;
        if workspace.is_some() {
            return Ok(workspace);
        }
    }
    Ok(None)
}

fn activate_repository_for_checkout(workspace: &Workspace, target: &Path, cx: &mut gpui::App) {
    let project = workspace.project().read(cx);
    let style = project.path_style(cx);
    let repository = project
        .repositories(cx)
        .values()
        .find(|repo| same_checkout(style, &repo.read(cx).work_directory_abs_path, target))
        .cloned();
    if let Some(repository) = repository {
        repository.update(cx, |repo, cx| repo.set_as_active_repository(cx));
    }
}

/// Core workspace opening logic shared by both create and switch flows.
/// Returns the newly opened workspace entity so callers can do post-open
/// work (e.g., the `create_thread` agent tool spawns a thread inside it).
async fn open_worktree_workspace(
    all_paths: Vec<PathBuf>,
    path_remapping: Vec<(PathBuf, PathBuf)>,
    non_git_paths: Vec<PathBuf>,
    has_non_git: bool,
    previous_state: PreviousWorkspaceState,
    workspace: WeakEntity<Workspace>,
    window_handle: Option<gpui::WindowHandle<MultiWorkspace>>,
    remote_connection_options: Option<RemoteConnectionOptions>,
    operation: WorktreeOperation,
    activate: bool,
    cx: &mut AsyncWindowContext,
) -> anyhow::Result<Entity<Workspace>> {
    let window_handle = window_handle
        .ok_or_else(|| anyhow!("No window handle available for workspace creation"))?;

    let focused_dock = previous_state.focused_dock;

    let is_creating_new_worktree = matches!(operation, WorktreeOperation::Create);

    // When `activate` is false the new workspace is opened in the background
    // (e.g. the agent's `create_thread` tool), so it should be a clean
    // checkout rather than inheriting the source workspace's open files and
    // dock layout. The state transfer only applies when we're foregrounding
    // a freshly-created worktree for the user.
    let transfer_state = is_creating_new_worktree && activate;

    let source_for_transfer = if transfer_state {
        Some(workspace.clone())
    } else {
        None
    };

    let (workspace_task, modal_workspace) =
        window_handle.update(cx, |multi_workspace, window, cx| {
            let path_list = util::path_list::PathList::new(&all_paths);
            let active_workspace = multi_workspace.workspace().clone();
            let modal_workspace = active_workspace.clone();

            let init: Option<
                Box<
                    dyn FnOnce(&mut Workspace, &mut gpui::Window, &mut gpui::Context<Workspace>)
                        + Send,
                >,
            > = if transfer_state {
                let dock_structure = previous_state.dock_structure;
                Some(Box::new(
                    move |workspace: &mut Workspace,
                          window: &mut gpui::Window,
                          cx: &mut gpui::Context<Workspace>| {
                        workspace.set_dock_structure(dock_structure, window, cx);
                    },
                ))
            } else {
                None
            };

            let task = multi_workspace.find_or_create_workspace(
                path_list,
                remote_connection_options,
                None,
                move |connection_options, window, cx| {
                    remote_connection::connect_with_modal(
                        &active_workspace,
                        connection_options,
                        window,
                        cx,
                    )
                },
                init,
                OpenMode::Add,
                source_for_transfer.clone(),
                window,
                cx,
            );
            (task, modal_workspace)
        })?;

    let result = workspace_task.await;
    remote_connection::dismiss_connection_modal(&modal_workspace, cx);
    let new_workspace = result?;

    let panels_task = new_workspace.update(cx, |workspace, _cx| workspace.take_panels_task());

    if let Some(task) = panels_task {
        task.await.log_err();
    }

    new_workspace
        .update(cx, |workspace, cx| {
            workspace.project().read(cx).wait_for_initial_scan(cx)
        })
        .await;

    new_workspace
        .update(cx, |workspace, cx| {
            let repos = workspace
                .project()
                .read(cx)
                .repositories(cx)
                .values()
                .cloned()
                .collect::<Vec<_>>();

            let tasks = repos
                .into_iter()
                .map(|repo| repo.update(cx, |repo, _| repo.barrier()));
            futures::future::join_all(tasks)
        })
        .await;

    maybe_propagate_worktree_trust(&workspace, &new_workspace, &all_paths, cx);

    if transfer_state {
        window_handle.update(cx, |_multi_workspace, window, cx| {
            new_workspace.update(cx, |workspace, cx| {
                if has_non_git {
                    struct WorktreeCreationToast;
                    let toast_id =
                        workspace::notifications::NotificationId::unique::<WorktreeCreationToast>();
                    workspace.show_toast(
                        workspace::Toast::new(
                            toast_id,
                            "Some project folders are not git repositories. \
                             They were included as-is without creating a worktree.",
                        ),
                        cx,
                    );
                }

                // Remap every previously-open file path into the new worktree.
                let remap_path = |original_path: PathBuf| -> Option<PathBuf> {
                    let best_match = path_remapping
                        .iter()
                        .filter_map(|(old_root, new_root)| {
                            original_path.strip_prefix(old_root).ok().map(|relative| {
                                (old_root.components().count(), new_root.join(relative))
                            })
                        })
                        .max_by_key(|(depth, _)| *depth);

                    if let Some((_, remapped_path)) = best_match {
                        return Some(remapped_path);
                    }

                    for non_git in &non_git_paths {
                        if original_path.starts_with(non_git) {
                            return Some(original_path);
                        }
                    }
                    None
                };

                let remapped_active_path =
                    previous_state.active_file_path.and_then(|p| remap_path(p));

                let mut paths_to_open: Vec<PathBuf> = Vec::new();
                let mut seen = HashSet::default();
                for path in previous_state.open_file_paths {
                    if let Some(remapped) = remap_path(path) {
                        if remapped_active_path.as_ref() != Some(&remapped)
                            && seen.insert(remapped.clone())
                        {
                            paths_to_open.push(remapped);
                        }
                    }
                }

                if let Some(active) = &remapped_active_path {
                    if seen.insert(active.clone()) {
                        paths_to_open.push(active.clone());
                    }
                }

                if !paths_to_open.is_empty() {
                    let should_focus_center = focused_dock.is_none();
                    let open_task = workspace.open_paths(
                        paths_to_open,
                        workspace::OpenOptions {
                            focus: Some(false),
                            ..Default::default()
                        },
                        None,
                        window,
                        cx,
                    );
                    cx.spawn_in(window, async move |workspace, cx| {
                        for item in open_task.await.into_iter().flatten() {
                            item.log_err();
                        }
                        if should_focus_center {
                            workspace.update_in(cx, |workspace, window, cx| {
                                workspace.focus_center_pane(window, cx);
                            })?;
                        }
                        anyhow::Ok(())
                    })
                    .detach_and_log_err(cx);
                }
            });
        })?;
    }

    // Clear the creation status on the SOURCE workspace so its title bar
    // stops showing the loading indicator immediately.
    workspace
        .update(cx, |ws, cx| {
            ws.set_active_worktree_creation(None, false, cx);
        })
        .ok();

    window_handle.update(cx, |multi_workspace, window, cx| {
        if activate {
            multi_workspace.activate(new_workspace.clone(), source_for_transfer, window, cx);
        } else {
            // Background open: register the new workspace as a retained tab
            // but leave the user where they are.
            multi_workspace.add(new_workspace.clone(), window, cx);
        }

        if is_creating_new_worktree {
            new_workspace.update(cx, |workspace, cx| {
                // Run create-worktree setup hooks regardless of foreground vs
                // background — the worktree was created either way.
                workspace.run_create_worktree_tasks(window, cx);

                if activate && let Some(dock_position) = focused_dock {
                    let dock = workspace.dock_at_position(dock_position);
                    if let Some(panel) = dock.read(cx).active_panel() {
                        panel.activation_focus_handle(cx).focus(window, cx);
                    }
                }
            });
        }
    })?;

    Ok(new_workspace)
}

#[cfg(test)]
mod tests {
    use super::*;
    use fs::Fs;
    use gpui::{App, Task, TestAppContext};
    use language::language_settings::AllLanguageSettings;
    use project::project_settings::ProjectSettings;
    use project::task_store::{TaskSettingsLocation, TaskStore};
    use project::{FakeFs, WorktreeSettings};
    use serde_json::json;
    use settings::{SettingsLocation, SettingsStore};
    use std::path::{Path, PathBuf};
    use std::process::ExitStatus;
    use std::sync::Mutex;
    use task::SpawnInTerminal;
    use theme::LoadThemes;
    use util::path;
    use util::rel_path::rel_path;
    use workspace::{TerminalProvider, WorkspaceSettings};

    struct CountingTerminalProvider {
        spawned_task_labels: Arc<Mutex<Vec<String>>>,
    }

    impl TerminalProvider for CountingTerminalProvider {
        fn spawn(
            &self,
            task: SpawnInTerminal,
            _window: &mut ui::Window,
            _cx: &mut App,
        ) -> Task<Option<anyhow::Result<ExitStatus>>> {
            self.spawned_task_labels
                .lock()
                .expect("terminal spawn mutex should not be poisoned")
                .push(task.label);
            Task::ready(Some(Ok(ExitStatus::default())))
        }
    }

    fn init_test(cx: &mut TestAppContext) {
        zlog::init_test();
        cx.update(|cx| {
            let settings_store = SettingsStore::test(cx);
            cx.set_global(settings_store);
            theme_settings::init(LoadThemes::JustBase, cx);
            AllLanguageSettings::register(cx);
            editor::init(cx);
            ProjectSettings::register(cx);
            WorktreeSettings::register(cx);
            WorkspaceSettings::register(cx);
            TaskStore::init(None);
        });
    }

    fn install_counting_provider_and_worktree_hook(
        workspace: &Entity<Workspace>,
        spawned_task_labels: &Arc<Mutex<Vec<String>>>,
        main_project_root: &Path,
        hook_tasks_json: &str,
        cx: &mut App,
    ) {
        workspace.update(cx, |workspace, cx| {
            workspace.set_terminal_provider(CountingTerminalProvider {
                spawned_task_labels: spawned_task_labels.clone(),
            });

            let project = workspace.project().clone();
            let Some(worktree) = project.read(cx).worktrees(cx).next() else {
                return;
            };
            let worktree = worktree.read(cx);
            let worktree_id = worktree.id();
            let worktree_root = worktree.abs_path().to_path_buf();
            if worktree_root == main_project_root {
                return;
            }

            let Some(task_inventory) = project
                .read(cx)
                .task_store()
                .read(cx)
                .task_inventory()
                .cloned()
            else {
                return;
            };
            task_inventory.update(cx, |inventory, _| {
                inventory
                    .update_file_based_tasks(
                        TaskSettingsLocation::Worktree(SettingsLocation {
                            worktree_id,
                            path: rel_path(".zed"),
                        }),
                        Some(hook_tasks_json),
                    )
                    .expect("should inject create_worktree hook tasks for linked worktree");
            });
        });
    }

    #[gpui::test]
    async fn test_create_worktree_hook_does_not_run_when_switching_back_to_main_worktree(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);

        let hook_tasks_json = r#"[{"label":"setup worktree","command":"echo","hide":"never","hooks":["create_worktree"]}]"#;
        let fs = FakeFs::new(cx.background_executor.clone());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        fs.insert_tree(
            "/root",
            json!({
                "project": {
                    ".git": {},
                    ".zed": {
                        "tasks.json": hook_tasks_json,
                    },
                    "src": {
                        "main.rs": "fn main() {}",
                    },
                },
            }),
        )
        .await;

        let main_project_root = PathBuf::from(path!("/root/project"));
        let project = Project::test(fs.clone(), [main_project_root.as_path()], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));

        let spawned_task_labels = Arc::new(Mutex::new(Vec::new()));
        multi_workspace.update(cx, |multi_workspace, cx| {
            multi_workspace.retain_active_workspace(cx);
            let active_workspace = multi_workspace.workspace().clone();
            install_counting_provider_and_worktree_hook(
                &active_workspace,
                &spawned_task_labels,
                &main_project_root,
                hook_tasks_json,
                cx,
            );
        });

        let main_workspace =
            multi_workspace.read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone());
        main_workspace.update_in(cx, |workspace, window, cx| {
            handle_create_worktree(
                workspace,
                &zed_actions::CreateWorktree {
                    worktree_name: Some("feature".to_string()),
                    branch_target: NewWorktreeBranchTarget::CurrentBranch,
                },
                window,
                None,
                cx,
            );
        });
        cx.run_until_parked();

        let active_workspace =
            multi_workspace.read_with(cx, |multi_workspace, _| multi_workspace.workspace().clone());
        cx.update(|_, cx| {
            install_counting_provider_and_worktree_hook(
                &active_workspace,
                &spawned_task_labels,
                &main_project_root,
                hook_tasks_json,
                cx,
            );
        });
        active_workspace.update_in(cx, |workspace, window, cx| {
            workspace.run_create_worktree_tasks(window, cx);
        });
        cx.run_until_parked();

        assert_eq!(
            spawned_task_labels
                .lock()
                .expect("terminal spawn mutex should not be poisoned")
                .as_slice(),
            ["setup worktree"],
            "create_worktree hook should run once for the created linked worktree"
        );

        active_workspace.update_in(cx, |workspace, window, cx| {
            handle_switch_worktree(
                workspace,
                &zed_actions::SwitchWorktree {
                    path: main_project_root.clone(),
                    display_name: "project".to_string(),
                },
                window,
                None,
                cx,
            );
        });
        cx.run_until_parked();

        assert_eq!(
            spawned_task_labels
                .lock()
                .expect("terminal spawn mutex should not be poisoned")
                .as_slice(),
            ["setup worktree"],
            "switching back to the main worktree should not rerun create_worktree hooks"
        );
    }

    #[gpui::test]
    async fn test_worktree_from_selected_branch_stays_in_its_repository(cx: &mut TestAppContext) {
        init_test(cx);
        let fs = FakeFs::new(cx.background_executor.clone());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        fs.insert_tree(
            "/root",
            json!({
                "first": { ".git": {}, "first.txt": "first" },
                "second": { ".git": {}, "second.txt": "second" },
            }),
        )
        .await;
        let first = PathBuf::from(path!("/root/first"));
        let second = PathBuf::from(path!("/root/second"));
        fs.set_head_for_repo(&first.join(".git"), &[], "first-head");
        fs.set_head_for_repo(&second.join(".git"), &[], "second-head");
        let branch_ref = "refs/heads/topic";
        fs.with_git_state(&second.join(".git"), true, |state| {
            state.branches.insert("topic".into());
            state.refs.insert(branch_ref.into(), "selected-tip".into());
        })
        .expect("seed branch fixture");
        let project = Project::test(fs, [first.as_path(), second.as_path()], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let (first_repo, second_repo) = project.read_with(cx, |project, cx| {
            let repository_at = |path: &Path| {
                project
                    .repositories(cx)
                    .values()
                    .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == path)
                    .expect("repository should be indexed")
                    .clone()
            };
            (repository_at(&first), repository_at(&second))
        });
        first_repo.update(cx, |repo, cx| repo.set_as_active_repository(cx));
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        multi_workspace.update(cx, |multi_workspace, cx| {
            multi_workspace.retain_active_workspace(cx);
        });
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let task = workspace.update_in(cx, |workspace, window, cx| {
            create_worktree_from_branch(
                workspace,
                second_repo.clone(),
                branch_ref.into(),
                window,
                cx,
            )
        });
        cx.run_until_parked();
        let created = task.await.expect("worktree should open");
        assert_eq!(
            created.workspace.read_with(cx, |workspace, cx| {
                workspace.project().read(cx).visible_worktrees(cx).count()
            }),
            1
        );
        let first_worktrees = first_repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        assert!(first_worktrees.iter().all(|worktree| worktree.is_main));
        let second_worktrees = second_repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        let linked = second_worktrees
            .iter()
            .find(|worktree| !worktree.is_main)
            .expect("linked worktree");
        assert_eq!(linked.ref_name, None);
        // The fake Git backend records the passed detached start point verbatim.
        assert_eq!(linked.sha.as_ref(), branch_ref);
    }

    #[gpui::test]
    async fn test_branch_popup_opens_exact_linked_checkout_and_switch_keeps_other_roots(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        let fs = FakeFs::new(cx.background_executor.clone());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        fs.insert_tree(
            "/root",
            json!({
                "main": { ".git": {}, "main.txt": "main" },
                "other": { ".git": {}, "other.txt": "other" },
            }),
        )
        .await;
        let main = PathBuf::from(path!("/root/main"));
        let other = PathBuf::from(path!("/root/other"));
        let linked = main.join("linked");
        let branch = "refs/heads/topic";
        fs.set_head_for_repo(&main.join(".git"), &[], "main-head");
        fs.set_head_for_repo(&other.join(".git"), &[], "other-head");
        fs.with_git_state(&main.join(".git"), true, |state| {
            state.branches.insert("topic".into());
            state.refs.insert(branch.into(), "topic-head".into());
        })
        .unwrap();
        let project = Project::test(fs.clone(), [main.as_path(), other.as_path()], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;
        let repo = project.read_with(cx, |project, cx| {
            project
                .repositories(cx)
                .values()
                .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == main)
                .unwrap()
                .clone()
        });
        repo.update(cx, |repo, _| {
            repo.create_worktree(
                git::repository::CreateWorktreeTarget::ExistingBranch {
                    branch_name: "topic".into(),
                },
                linked.clone(),
            )
        })
        .await
        .unwrap()
        .unwrap();

        // A relative backlink still identifies this exact checkout. Restore the
        // spelling understood by FakeGitRepository's registration listing.
        let backlink = main
            .join(".git")
            .join("worktrees")
            .join("topic")
            .join("gitdir");
        let absolute_backlink = fs.load(&backlink).await.unwrap();
        fs.insert_file(&backlink, b"../../../linked/.git\n".to_vec())
            .await;
        assert_eq!(
            resolve_registered_worktree_common_dir(fs.as_ref(), &linked, false).await,
            Some(main.join(".git")),
        );
        fs.insert_file(&backlink, absolute_backlink.into_bytes())
            .await;
        assert_eq!(
            resolve_registered_worktree_common_dir(fs.as_ref(), &main, true).await,
            Some(main.join(".git")),
        );

        let other_window =
            cx.add_window(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        // The two windows share a client, so register its workspace handlers only once.
        let app_state = other_window
            .read_with(cx, |multi, cx| {
                multi.workspace().read(cx).app_state().clone()
            })
            .unwrap();
        let (multi_workspace, cx) = cx.add_window_view(|window, cx| {
            let workspace =
                cx.new(|cx| Workspace::new(None, project.clone(), app_state, window, cx));
            window.activate_window();
            MultiWorkspace::new(workspace, window, cx)
        });
        multi_workspace.update(cx, |multi_workspace, cx| {
            multi_workspace.retain_active_workspace(cx);
        });
        let source = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let open_branch = |cx: &mut gpui::VisualTestContext| {
            source.update_in(cx, |workspace, window, cx| {
                create_worktree_from_branch(workspace, repo.clone(), branch.into(), window, cx)
            })
        };
        let open_secondary = |cx: &mut gpui::VisualTestContext| {
            source.update_in(cx, |workspace, window, cx| {
                open_local_worktree_in_new_window(workspace, linked.clone(), window, cx)
            })
        };
        let open_windows = cx.update(|_, cx| cx.windows().len());
        let peer = project.read_with(cx, |project, cx| {
            project
                .repositories(cx)
                .values()
                .find(|repo| repo.read(cx).work_directory_abs_path.as_ref() == other)
                .unwrap()
                .clone()
        });
        let error = source
            .update_in(cx, |workspace, window, cx| {
                open_selected_worktree_in_new_window(workspace, linked.clone(), peer, window, cx)
            })
            .await
            .unwrap_err();
        assert!(error.to_string().contains("no longer belongs"));
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows);
        let detached = open_secondary(cx).await.unwrap();
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows + 1);
        assert_eq!(
            detached.read_with(cx, |workspace, cx| workspace.root_paths(cx)),
            [Arc::<Path>::from(linked.clone())]
        );
        let detached_window = cx.update(|_, cx| {
            cx.windows()
                .into_iter()
                .filter_map(|window| window.downcast::<MultiWorkspace>())
                .find(|window| {
                    window
                        .read(cx)
                        .is_ok_and(|multi| multi.workspace() == &detached)
                })
                .unwrap()
        });
        detached_window
            .update(cx, |_, window, _| window.remove_window())
            .unwrap();
        cx.run_until_parked();

        let first = open_branch(cx).await.unwrap();
        assert_ne!(first.workspace, source);
        assert_eq!(
            first
                .workspace
                .read_with(cx, |workspace, cx| workspace.root_paths(cx)),
            [Arc::<Path>::from(linked.clone())]
        );
        let second = open_branch(cx).await.unwrap();
        assert_eq!(first.workspace, second.workspace);
        let opened_from_other_window = other_window
            .update(cx, |multi, window, cx| {
                multi.workspace().clone().update(cx, |workspace, cx| {
                    create_worktree_from_branch(workspace, repo.clone(), branch.into(), window, cx)
                })
            })
            .unwrap()
            .await
            .unwrap();
        assert_eq!(opened_from_other_window.workspace, first.workspace);

        let worktrees = repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        assert_eq!(
            worktrees
                .iter()
                .filter(|worktree| !worktree.is_main)
                .count(),
            1
        );

        multi_workspace.update_in(cx, |multi, window, cx| {
            multi.activate(source.clone(), None, window, cx);
        });
        source.update_in(cx, |workspace, window, cx| {
            handle_switch_worktree(
                workspace,
                &zed_actions::SwitchWorktree {
                    path: linked.clone(),
                    display_name: "topic".into(),
                },
                window,
                None,
                cx,
            );
        });
        cx.run_until_parked();
        let active = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        active.read_with(cx, |workspace, cx| {
            let roots = workspace.root_paths(cx);
            assert_eq!(roots.len(), 2);
            assert!(roots.iter().any(|root| root.as_ref() == linked));
            assert!(roots.iter().any(|root| root.as_ref() == other));
            let project = workspace.project().read(cx);
            let active_repo = project
                .active_repository(cx)
                .expect("linked worktree is active");
            assert_eq!(
                active_repo.read(cx).work_directory_abs_path.as_ref(),
                linked
            );
        });

        let peer_base = other_window
            .update(cx, |multi, _, cx| {
                multi.retain_active_workspace(cx);
                multi.workspace().clone()
            })
            .unwrap();
        let peer_target = other_window
            .update(cx, |multi, window, cx| {
                multi.find_or_create_local_workspace(
                    util::path_list::PathList::new(&[linked.clone(), other.clone()]),
                    None,
                    None,
                    OpenMode::Add,
                    None,
                    window,
                    cx,
                )
            })
            .unwrap()
            .await
            .unwrap();
        other_window
            .update(cx, |multi, window, cx| {
                multi.retain_active_workspace(cx);
                multi.activate(peer_base.clone(), None, window, cx);
            })
            .unwrap();

        let removing = multi_workspace.update_in(cx, |multi, window, cx| {
            multi.activate(source.clone(), None, window, cx);
            multi.remove(
                [active.clone()],
                workspace::RemovalIntent::CloseProject,
                window,
                cx,
            )
        });
        assert!(removing.await.unwrap());

        let nested = linked.join("nested");
        fs.insert_tree(&nested, json!({"view.txt": "nested only"}))
            .await;
        let nested_project = Project::test(fs.clone(), [nested.as_path()], &mut cx.cx).await;
        let nested_workspace = multi_workspace.update_in(cx, |multi, window, cx| {
            multi.test_add_workspace(nested_project, window, cx)
        });
        let switch = |workspace: &mut Workspace,
                      window: &mut gpui::Window,
                      cx: &mut gpui::Context<Workspace>| {
            handle_switch_worktree_for_repository(
                workspace,
                &zed_actions::SwitchWorktree {
                    path: linked.clone(),
                    display_name: "topic".into(),
                },
                Some(repo.clone()),
                window,
                None,
                cx,
            )
        };

        // Open a different workspace before the registered checkout can be resolved.
        multi_workspace.update_in(cx, |multi, window, cx| {
            multi.activate(source.clone(), None, window, cx);
            window.activate_window();
            source.update(cx, |workspace, cx| switch(workspace, window, cx));
            multi.activate(nested_workspace.clone(), None, window, cx);
        });
        cx.run_until_parked();
        assert_eq!(
            multi_workspace.read_with(cx, |multi, _| multi.workspace().clone()),
            nested_workspace,
        );
        assert_eq!(
            other_window
                .read_with(cx, |multi, _| multi.workspace().clone())
                .unwrap(),
            peer_base,
        );

        let windows = cx.update(|_, cx| cx.windows().len());
        let stale_open = multi_workspace.update_in(cx, |multi, window, cx| {
            multi.activate(source.clone(), None, window, cx);
            window.activate_window();
            let open = source.update(cx, |workspace, cx| {
                open_selected_worktree_in_new_window(
                    workspace,
                    linked.clone(),
                    repo.clone(),
                    window,
                    cx,
                )
            });
            multi.activate(nested_workspace.clone(), None, window, cx);
            open
        });
        let error = stale_open.await.unwrap_err();
        assert_eq!(
            error.to_string(),
            "The requesting workspace changed before opening the worktree"
        );
        assert_eq!(cx.update(|_, cx| cx.windows().len()), windows);
        assert_eq!(
            multi_workspace.read_with(cx, |multi, _| multi.workspace().clone()),
            nested_workspace,
        );

        // A fresh selection reuses the exact root set in the other window.
        multi_workspace.update_in(cx, |multi, window, cx| {
            multi.activate(source.clone(), None, window, cx);
            window.activate_window();
            source.update(cx, |workspace, cx| switch(workspace, window, cx));
        });
        cx.run_until_parked();
        assert_eq!(
            other_window
                .read_with(cx, |multi, _| multi.workspace().clone())
                .unwrap(),
            peer_target,
        );
        assert_eq!(
            multi_workspace.read_with(cx, |multi, _| multi.workspace().clone()),
            source,
        );
        assert_eq!(
            cx.update(|_, cx| cx.active_window()),
            Some(other_window.into()),
        );

        fs.remove_dir(
            &linked,
            fs::RemoveOptions {
                recursive: true,
                ..Default::default()
            },
        )
        .await
        .unwrap();
        let registered = repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        assert!(registered.iter().any(|worktree| worktree.path == linked));
        multi_workspace.update_in(cx, |mw, window, cx| {
            mw.activate(source.clone(), None, window, cx);
        });
        let result = open_branch(cx).await;
        assert!(
            result
                .err()
                .unwrap()
                .to_string()
                .contains("worktree directory is unavailable")
        );
        assert_eq!(
            multi_workspace.read_with(cx, |mw, _| mw.workspace().clone()),
            source
        );

        let open_windows = cx.update(|_, cx| cx.windows().len());
        let err = open_secondary(cx).await.err().unwrap();
        assert!(
            err.to_string()
                .contains("worktree directory is unavailable")
        );
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows);

        fs.create_symlink(&linked, other.clone()).await.unwrap();
        let err = open_secondary(cx).await.err().unwrap();
        assert!(err.to_string().contains("replaced with a symbolic link"));
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows);

        let err = open_branch(cx).await.err().unwrap();
        assert!(err.to_string().contains("replaced with a symbolic link"));
        assert_eq!(
            multi_workspace.read_with(cx, |mw, _| mw.workspace().clone()),
            source
        );

        fs.rename(
            &linked,
            &linked.with_file_name("previous-alias"),
            Default::default(),
        )
        .await
        .unwrap();
        fs.insert_tree(&linked, json!({".git": {}, "other.txt": "replacement"}))
            .await;
        let registered = repo
            .update(cx, |repo, _| repo.worktrees())
            .await
            .unwrap()
            .unwrap();
        assert!(registered.iter().any(|worktree| worktree.path == linked));
        let error = open_secondary(cx).await.err().unwrap();
        assert!(
            error
                .to_string()
                .contains("no longer points to its Git repository")
        );
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows);

        let error = open_branch(cx).await.err().unwrap();
        assert!(
            error
                .to_string()
                .contains("no longer points to its Git repository")
        );
        assert_eq!(
            multi_workspace.read_with(cx, |mw, _| mw.workspace().clone()),
            source
        );

        // The replacement can even use a real sibling's marker and shared Git directory.
        // Its backlink still names the sibling, never the stale checkout.
        let sibling = other.join("linked");
        fs.add_linked_worktree_for_repo(
            &main.join(".git"),
            false,
            GitWorktree {
                path: sibling.clone(),
                ref_name: Some("refs/heads/sibling".into()),
                sha: "sibling-head".into(),
                is_main: false,
                is_bare: false,
            },
        )
        .await;
        fs.remove_dir(&linked.join(".git"), Default::default())
            .await
            .unwrap();
        let marker = fs.load(&sibling.join(".git")).await.unwrap();
        fs.insert_file(linked.join(".git"), marker.into_bytes())
            .await;
        assert_eq!(
            project::git_store::resolve_git_worktree_common_dir(fs.as_ref(), &linked).await,
            Some(main.join(".git")),
        );
        assert_eq!(
            resolve_registered_worktree_common_dir(fs.as_ref(), &sibling, false).await,
            Some(main.join(".git")),
        );
        assert_eq!(
            resolve_registered_worktree_common_dir(fs.as_ref(), &linked, true).await,
            None,
        );
        let error = open_secondary(cx).await.err().unwrap();
        assert!(
            error
                .to_string()
                .contains("no longer points to its Git repository or checkout")
        );
        let error = open_branch(cx).await.err().unwrap();
        assert!(
            error
                .to_string()
                .contains("no longer points to its Git repository or checkout")
        );
        assert_eq!(cx.update(|_, cx| cx.windows().len()), open_windows);
        assert_eq!(
            multi_workspace.read_with(cx, |mw, _| mw.workspace().clone()),
            source
        );
    }

    #[gpui::test]
    async fn test_linked_worktree_inherits_trust_from_main_worktree(cx: &mut TestAppContext) {
        init_test(cx);
        cx.update(|cx| {
            project::trusted_worktrees::init(collections::HashMap::default(), cx);
        });

        let fs = FakeFs::new(cx.background_executor.clone());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        fs.insert_tree(
            "/root",
            json!({
                "project": {
                    ".git": {},
                    "src": {
                        "main.rs": "fn main() {}",
                    },
                },
            }),
        )
        .await;

        let main_project_root = PathBuf::from(path!("/root/project"));
        let project =
            Project::test_with_worktree_trust(fs.clone(), [main_project_root.as_path()], cx).await;
        project
            .update(cx, |project, cx| project.git_scans_complete(cx))
            .await;

        // The main worktree starts restricted; trust it explicitly
        let worktree_store = project.read_with(cx, |project, _| project.worktree_store());
        let main_worktree_id = worktree_store.read_with(cx, |store, cx| {
            store
                .worktrees()
                .next()
                .map(|wt| wt.read(cx).id())
                .expect("should have a worktree")
        });
        let trusted_store = cx
            .read(|cx| project::trusted_worktrees::TrustedWorktrees::try_get_global(cx))
            .expect("trust store should exist");
        trusted_store.update(cx, |store, cx| {
            store.trust(
                &worktree_store,
                collections::HashSet::from_iter([project::trusted_worktrees::PathTrust::Worktree(
                    main_worktree_id,
                )]),
                cx,
            );
        });

        // Verify main worktree is now trusted
        let has_restricted = cx.read(|cx| {
            project::trusted_worktrees::TrustedWorktrees::has_restricted_worktrees(
                &worktree_store,
                cx,
            )
        });
        assert!(
            !has_restricted,
            "main worktree should be trusted after explicit trust"
        );

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        multi_workspace.update(cx, |multi_workspace, cx| {
            multi_workspace.retain_active_workspace(cx);
        });

        // Create a linked worktree from the trusted main worktree
        let main_workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        main_workspace.update_in(cx, |workspace, window, cx| {
            handle_create_worktree(
                workspace,
                &zed_actions::CreateWorktree {
                    worktree_name: Some("feature".to_string()),
                    branch_target: NewWorktreeBranchTarget::CurrentBranch,
                },
                window,
                None,
                cx,
            );
        });
        cx.run_until_parked();

        // The new workspace (linked worktree) should inherit trust
        let new_workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let new_worktree_store =
            new_workspace.read_with(cx, |ws, cx| ws.project().read(cx).worktree_store());
        let new_has_restricted = cx.read(|cx| {
            project::trusted_worktrees::TrustedWorktrees::has_restricted_worktrees(
                &new_worktree_store,
                cx,
            )
        });
        assert!(
            !new_has_restricted,
            "linked worktree should inherit trust from the main worktree"
        );

        // The security modal should not be showing
        let has_modal = new_workspace.read_with(cx, |ws, cx| {
            ws.active_modal::<workspace::security_modal::SecurityModal>(cx)
                .is_some()
        });
        assert!(
            !has_modal,
            "security modal should not show for a linked worktree created from a trusted main worktree"
        );
    }

    #[test]
    fn test_remote_branch_name_parse() {
        assert_eq!(
            RemoteBranchName::parse("refs/remotes/origin/main"),
            Some(RemoteBranchName {
                remote_name: "origin".to_string(),
                branch_name: "main".to_string(),
            })
        );
        assert_eq!(
            RemoteBranchName::parse("upstream/feature/foo"),
            Some(RemoteBranchName {
                remote_name: "upstream".to_string(),
                branch_name: "feature/foo".to_string(),
            })
        );
        assert_eq!(RemoteBranchName::parse("main"), None);
        assert_eq!(RemoteBranchName::parse("origin/"), None);
    }

    #[test]
    fn test_worktree_create_targets() {
        let origin_main = RemoteBranchName {
            remote_name: "origin".to_string(),
            branch_name: "main".to_string(),
        };

        // Multiple repositories: only the current branch, regardless of default.
        assert_eq!(
            worktree_create_targets(true, Some(origin_main.clone()), Some("feature")),
            vec![WorktreeCreateTarget::CurrentBranch]
        );

        // Default branch differs from current: offer both, default first.
        assert_eq!(
            worktree_create_targets(false, Some(origin_main.clone()), Some("feature")),
            vec![
                WorktreeCreateTarget::DefaultBranch(origin_main.clone()),
                WorktreeCreateTarget::CurrentBranch,
            ]
        );

        // Current branch matches the default: only the default branch entry.
        assert_eq!(
            worktree_create_targets(false, Some(origin_main.clone()), Some("main")),
            vec![WorktreeCreateTarget::DefaultBranch(origin_main)]
        );

        // No default branch resolved: fall back to the current branch.
        assert_eq!(
            worktree_create_targets(false, None, Some("feature")),
            vec![WorktreeCreateTarget::CurrentBranch]
        );
    }

    #[test]
    fn test_worktree_create_target_branch_label() {
        let origin_main = RemoteBranchName {
            remote_name: "origin".to_string(),
            branch_name: "main".to_string(),
        };
        assert_eq!(
            WorktreeCreateTarget::DefaultBranch(origin_main).branch_label(false, Some("feature")),
            "origin/main"
        );
        assert_eq!(
            WorktreeCreateTarget::CurrentBranch.branch_label(false, Some("feature")),
            "feature"
        );
        // Detached HEAD falls back to "HEAD".
        assert_eq!(
            WorktreeCreateTarget::CurrentBranch.branch_label(false, None),
            "HEAD"
        );
        // Multiple repositories pluralize the current branch.
        assert_eq!(
            WorktreeCreateTarget::CurrentBranch.branch_label(true, Some("feature")),
            "current branches"
        );
    }
}
