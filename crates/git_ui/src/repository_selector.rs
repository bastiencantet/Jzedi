use crate::git_status_icon;
use git::status::{FileStatus, StatusCode, TrackedStatus, UnmergedStatus, UnmergedStatusCode};
use gpui::{
    App, DismissEvent, Entity, EventEmitter, FocusHandle, Focusable, Subscription, Task, WeakEntity,
};
use picker::{Picker, PickerDelegate, PickerEditorPosition};
use project::{
    Project,
    git_store::{GitStore, GitStoreEvent, Repository},
};
use std::sync::Arc;
use ui::{ListItem, ListItemSpacing, prelude::*};
use workspace::{ModalView, Workspace};

pub fn register(workspace: &mut Workspace) {
    workspace.register_action(open);
}

pub fn open(
    workspace: &mut Workspace,
    _: &zed_actions::git::SelectRepo,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    open_for_repository(workspace, None, window, cx);
}

pub(crate) fn open_for_repository(
    workspace: &mut Workspace,
    repository: Option<Entity<Repository>>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let project = workspace.project().clone();
    workspace.toggle_modal(window, cx, |window, cx| {
        RepositorySelector::new_with_selection(project, repository, rems(34.), window, cx)
    })
}

pub struct RepositorySelector {
    picker: Entity<Picker<RepositorySelectorDelegate>>,
    _subscriptions: [Subscription; 2],
}

impl RepositorySelector {
    pub fn new(
        project_handle: Entity<Project>,
        width: Rems,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        Self::new_with_selection(project_handle, None, width, window, cx)
    }

    fn new_with_selection(
        project_handle: Entity<Project>,
        preferred_repository: Option<Entity<Repository>>,
        width: Rems,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let git_store = project_handle.read(cx).git_store().clone();
        let repositories = matching_repositories(git_store.read(cx), "", cx);
        let selected_index = preferred_repository
            .or_else(|| git_store.read(cx).active_repository())
            .and_then(|preferred| repositories.iter().position(|repo| repo == &preferred))
            .unwrap_or(0);
        let delegate = RepositorySelectorDelegate {
            repository_selector: cx.entity().downgrade(),
            git_store: git_store.clone(),
            repositories,
            selected_index,
            selection_invalidated: false,
            query: String::new(),
        };

        let picker = cx.new(|cx| {
            Picker::uniform_list(delegate, window, cx)
                .initial_width(width)
                .show_scrollbar(true)
        });
        let subscriptions = [
            cx.subscribe_in(&git_store, window, |this, _, event, window, cx| {
                if matches!(
                    event,
                    GitStoreEvent::RepositoryAdded
                        | GitStoreEvent::RepositoryRemoved(_)
                        | GitStoreEvent::ActiveRepositoryChanged(_)
                ) {
                    this.picker
                        .update(cx, |picker, cx| picker.refresh(window, cx));
                }
            }),
            cx.subscribe_in(&project_handle, window, |this, _, event, window, cx| {
                if matches!(event, project::Event::WorktreeRemoved(_)) {
                    this.picker
                        .update(cx, |picker, cx| picker.refresh(window, cx));
                }
            }),
        ];

        RepositorySelector {
            picker,
            _subscriptions: subscriptions,
        }
    }
}

fn matching_repositories(git_store: &GitStore, query: &str, cx: &App) -> Vec<Entity<Repository>> {
    let mut repositories: Vec<_> = git_store
        .repositories()
        .values()
        .filter(|repo| {
            repo.read(cx)
                .work_directory_abs_path
                .to_string_lossy()
                .to_lowercase()
                .contains(query)
        })
        .cloned()
        .collect();
    repositories.sort_by_cached_key(|repo| {
        let repo = repo.read(cx);
        (
            repo.display_name().to_lowercase(),
            repo.work_directory_abs_path.clone(),
        )
    });
    repositories
}

//pub(crate) fn filtered_repository_entries(
//    git_store: &GitStore,
//    cx: &App,
//) -> Vec<Entity<Repository>> {
//    let repositories = git_store
//        .repositories()
//        .values()
//        .sorted_by_key(|repo| {
//            let repo = repo.read(cx);
//            (
//                repo.dot_git_abs_path.clone(),
//                repo.worktree_abs_path.clone(),
//            )
//        })
//        .collect::<Vec<&Entity<Repository>>>();
//
//    repositories
//        .chunk_by(|a, b| a.read(cx).dot_git_abs_path == b.read(cx).dot_git_abs_path)
//        .flat_map(|chunk| {
//            let has_non_single_file_worktree = chunk
//                .iter()
//                .any(|repo| !repo.read(cx).is_from_single_file_worktree);
//            chunk.iter().filter(move |repo| {
//                // Remove any entry that comes from a single file worktree and represents a repository that is also represented by a non-single-file worktree.
//                !repo.read(cx).is_from_single_file_worktree || !has_non_single_file_worktree
//            })
//        })
//        .map(|&repo| repo.clone())
//        .collect()
//}

impl EventEmitter<DismissEvent> for RepositorySelector {}

impl Focusable for RepositorySelector {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.picker.focus_handle(cx)
    }
}

impl Render for RepositorySelector {
    fn render(&mut self, _window: &mut Window, _cx: &mut Context<Self>) -> impl IntoElement {
        div()
            .key_context("GitRepositorySelector")
            .child(self.picker.clone())
    }
}

impl ModalView for RepositorySelector {}

pub struct RepositorySelectorDelegate {
    repository_selector: WeakEntity<RepositorySelector>,
    git_store: Entity<GitStore>,
    repositories: Vec<Entity<Repository>>,
    selected_index: usize,
    selection_invalidated: bool,
    query: String,
}

impl RepositorySelectorDelegate {
    fn refilter(&mut self, query: String, cx: &App) {
        let git_store = self.git_store.read(cx);
        let selected = self.repositories.get(self.selected_index);
        let query = query.to_lowercase();
        // Removing the selected repository must not select the row that replaces it.
        if query != self.query {
            self.selection_invalidated = false;
        } else if selected.is_some_and(|selected| {
            !git_store
                .repositories()
                .values()
                .any(|repo| repo == selected)
        }) {
            self.selection_invalidated = true;
        }
        let repositories = matching_repositories(git_store, &query, cx);
        self.selected_index = selected
            .and_then(|selected| repositories.iter().position(|repo| repo == selected))
            .or_else(|| {
                let active = git_store.active_repository()?;
                repositories.iter().position(|repo| repo == &active)
            })
            .unwrap_or(0);
        self.query = query;
        self.repositories = repositories;
    }
}

impl PickerDelegate for RepositorySelectorDelegate {
    type ListItem = ListItem;

    fn name() -> &'static str {
        "repository selector"
    }

    fn match_count(&self) -> usize {
        self.repositories.len()
    }

    fn selected_index(&self) -> usize {
        self.selected_index
    }

    fn set_selected_index(
        &mut self,
        ix: usize,
        _window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) {
        self.selection_invalidated = false;
        self.selected_index = ix.min(self.repositories.len().saturating_sub(1));
        cx.notify();
    }

    fn placeholder_text(&self, _window: &mut Window, _cx: &mut App) -> Arc<str> {
        "Select a repository...".into()
    }

    fn editor_position(&self) -> PickerEditorPosition {
        PickerEditorPosition::End
    }

    fn update_matches(
        &mut self,
        query: String,
        _window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Task<()> {
        self.refilter(query, cx);
        Task::ready(())
    }

    fn confirm(&mut self, _secondary: bool, window: &mut Window, cx: &mut Context<Picker<Self>>) {
        if self.selection_invalidated {
            return;
        }
        let Some(selected_repo) = self.repositories.get(self.selected_index) else {
            return;
        };
        if !self
            .git_store
            .read(cx)
            .repositories()
            .values()
            .any(|repo| repo == selected_repo)
        {
            // Confirmation can race the notification that rebuilds the list.
            self.refilter(self.query.clone(), cx);
            cx.notify();
            return;
        }
        selected_repo.update(cx, |selected_repo, cx| {
            selected_repo.set_as_active_repository(cx)
        });
        self.dismissed(window, cx);
    }

    fn dismissed(&mut self, _window: &mut Window, cx: &mut Context<Picker<Self>>) {
        self.repository_selector
            .update(cx, |_this, cx| cx.emit(DismissEvent))
            .ok();
    }

    fn render_match(
        &self,
        ix: usize,
        selected: bool,
        _window: &mut Window,
        cx: &mut Context<Picker<Self>>,
    ) -> Option<Self::ListItem> {
        let repo_info = self.repositories.get(ix)?;
        let repo = repo_info.read(cx);
        let display_name = repo.display_name();
        let summary = repo.status_summary();
        let is_active = self
            .git_store
            .read(cx)
            .active_repository()
            .as_ref()
            .is_some_and(|active| active == repo_info);

        let mut item = ListItem::new(ix)
            .inset(true)
            .spacing(ListItemSpacing::Sparse)
            .toggle_state(selected && !self.selection_invalidated)
            .child(
                h_flex()
                    .gap_1()
                    .min_w_0()
                    .child(Label::new(display_name))
                    .child(
                        Label::new(repo.work_directory_abs_path.to_string_lossy().into_owned())
                            .size(LabelSize::Small)
                            .color(Color::Muted)
                            .truncate(),
                    )
                    .when(is_active, |this| {
                        this.child(
                            Icon::new(IconName::Check)
                                .size(IconSize::Small)
                                .color(Color::Accent),
                        )
                    }),
            );

        if summary.count > 0 {
            let status = if summary.conflict > 0 {
                FileStatus::Unmerged(UnmergedStatus {
                    first_head: UnmergedStatusCode::Updated,
                    second_head: UnmergedStatusCode::Updated,
                })
            } else if summary.worktree.deleted > 0 || summary.index.deleted > 0 {
                FileStatus::Tracked(TrackedStatus {
                    index_status: StatusCode::Deleted,
                    worktree_status: StatusCode::Unmodified,
                })
            } else if summary.worktree.modified > 0 || summary.index.modified > 0 {
                FileStatus::Tracked(TrackedStatus {
                    index_status: StatusCode::Modified,
                    worktree_status: StatusCode::Unmodified,
                })
            } else {
                FileStatus::Tracked(TrackedStatus {
                    index_status: StatusCode::Added,
                    worktree_status: StatusCode::Unmodified,
                })
            };
            item = item.end_slot(div().pr_2().child(git_status_icon(status)));
        }

        Some(item)
    }
}
