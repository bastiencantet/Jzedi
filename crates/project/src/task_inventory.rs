//! Project-wide storage of the tasks available, capable of updating itself from the sources set.

use std::{
    borrow::Cow,
    cmp::{self, Reverse},
    collections::hash_map,
    path::PathBuf,
    sync::Arc,
};

use anyhow::Result;
use collections::{HashMap, HashSet, IndexSet, VecDeque};
use dap::DapRegistry;
use gpui::{App, AppContext as _, Context, Entity, SharedString, Task, WeakEntity};
use itertools::Itertools;
use language::{
    Buffer, ContextLocation, ContextProvider, File, Language, LanguageToolchainStore, Location,
    language_settings::LanguageSettings,
};
use lsp::{LanguageServerId, LanguageServerName};
use paths::{debug_task_file_name, task_file_name};
use settings::{InvalidSettingsError, parse_json_with_comments};
use task::{
    DebugScenario, ResolvedTask, SharedTaskContext, TaskContext, TaskHook, TaskId, TaskTemplate,
    TaskTemplates, TaskVariables, VariableName,
};
use text::{BufferId, Point, ToPoint};
use util::{NumericPrefixWithSuffix, ResultExt as _, post_inc, rel_path::RelPath};
use worktree::WorktreeId;

use crate::{git_store::GitStore, task_store::TaskSettingsLocation, worktree_store::WorktreeStore};

pub const GIT_COMMAND_TASK_TAG: &str = "git-command";

#[derive(Clone, Debug, Default)]
pub struct DebugScenarioContext {
    pub task_context: SharedTaskContext,
    pub worktree_id: Option<WorktreeId>,
    pub active_buffer: Option<WeakEntity<Buffer>>,
}

/// Inventory tracks available tasks for a given project.
pub struct Inventory {
    last_scheduled_tasks: VecDeque<(TaskSourceKind, ResolvedTask)>,
    last_scheduled_scenarios: VecDeque<(DebugScenario, DebugScenarioContext)>,
    templates_from_settings: InventoryFor<TaskTemplate>,
    scenarios_from_settings: InventoryFor<DebugScenario>,
}

impl std::fmt::Debug for Inventory {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Inventory")
            .field("last_scheduled_tasks", &self.last_scheduled_tasks)
            .field("last_scheduled_scenarios", &self.last_scheduled_scenarios)
            .field("templates_from_settings", &self.templates_from_settings)
            .field("scenarios_from_settings", &self.scenarios_from_settings)
            .finish()
    }
}

// Helper trait for better error messages in [InventoryFor]
trait InventoryContents: Clone {
    const GLOBAL_SOURCE_FILE: &'static str;
    const LABEL: &'static str;
}

impl InventoryContents for TaskTemplate {
    const GLOBAL_SOURCE_FILE: &'static str = "tasks.json";
    const LABEL: &'static str = "tasks";
}

impl InventoryContents for DebugScenario {
    const GLOBAL_SOURCE_FILE: &'static str = "debug.json";

    const LABEL: &'static str = "debug scenarios";
}

#[derive(Debug)]
struct InventoryFor<T> {
    global: HashMap<PathBuf, Vec<T>>,
    worktree: HashMap<WorktreeId, HashMap<Arc<RelPath>, Vec<T>>>,
}

impl<T: InventoryContents> InventoryFor<T> {
    fn worktree_scenarios(
        &self,
        worktree: WorktreeId,
    ) -> impl '_ + Iterator<Item = (TaskSourceKind, T)> {
        let worktree_dirs = self.worktree.get(&worktree);
        let has_zed_dir = worktree_dirs
            .map(|dirs| {
                dirs.keys()
                    .any(|dir| dir.file_name().is_some_and(|name| name == ".zed"))
            })
            .unwrap_or(false);

        worktree_dirs
            .into_iter()
            .flatten()
            .filter(move |(directory, _)| {
                !(has_zed_dir && directory.file_name().is_some_and(|name| name == ".vscode"))
            })
            .flat_map(|(directory, templates)| {
                templates.iter().map(move |template| (directory, template))
            })
            .map(move |(directory, template)| {
                (
                    TaskSourceKind::Worktree {
                        id: worktree,
                        directory_in_worktree: directory.clone(),
                        id_base: Cow::Owned(format!(
                            "local worktree {} from directory {directory:?}",
                            T::LABEL
                        )),
                    },
                    template.clone(),
                )
            })
    }

    fn global_scenarios(&self) -> impl '_ + Iterator<Item = (TaskSourceKind, T)> {
        self.global.iter().flat_map(|(file_path, templates)| {
            templates.iter().map(|template| {
                (
                    TaskSourceKind::AbsPath {
                        id_base: Cow::Owned(format!("global {}", T::GLOBAL_SOURCE_FILE)),
                        abs_path: file_path.clone(),
                    },
                    template.clone(),
                )
            })
        })
    }
}

impl<T> Default for InventoryFor<T> {
    fn default() -> Self {
        Self {
            global: HashMap::default(),
            worktree: HashMap::default(),
        }
    }
}

/// Kind of a source the tasks are fetched from, used to display more source information in the UI.
#[derive(Debug, Clone, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum TaskSourceKind {
    /// bash-like commands spawned by users, not associated with any path
    UserInput,
    /// Tasks from the worktree's .zed/task.json
    Worktree {
        id: WorktreeId,
        directory_in_worktree: Arc<RelPath>,
        id_base: Cow<'static, str>,
    },
    /// ~/.config/zed/task.json - like global files with task definitions, applicable to any path
    AbsPath {
        id_base: Cow<'static, str>,
        abs_path: PathBuf,
    },
    /// Languages-specific tasks coming from extensions.
    Language { name: SharedString },
    /// Language-specific tasks coming from LSP servers.
    Lsp {
        language_name: SharedString,
        server: LanguageServerId,
    },
}

/// A collection of task contexts, derived from the current state of the workspace.
/// Only contains worktrees that are visible and with their root being a directory.
#[derive(Debug, Default)]
pub struct TaskContexts {
    /// A context, related to the currently opened item.
    /// Item can be opened from an invisible worktree, or any other, not necessarily active worktree.
    pub active_item_context: Option<(Option<WorktreeId>, Option<Location>, TaskContext)>,
    /// A worktree that corresponds to the active item, or the only worktree in the workspace.
    pub active_worktree_context: Option<(WorktreeId, TaskContext)>,
    /// If there are multiple worktrees in the workspace, all non-active ones are included here.
    pub other_worktree_contexts: Vec<(WorktreeId, TaskContext)>,
    pub lsp_task_sources: HashMap<LanguageServerName, Vec<BufferId>>,
    pub latest_selection: Option<text::Anchor>,
}

impl TaskContexts {
    pub fn active_context(&self) -> Option<&TaskContext> {
        self.active_item_context
            .as_ref()
            .map(|(_, _, context)| context)
            .or_else(|| {
                self.active_worktree_context
                    .as_ref()
                    .map(|(_, context)| context)
            })
    }

    pub fn location(&self) -> Option<&Location> {
        self.active_item_context
            .as_ref()
            .and_then(|(_, location, _)| location.as_ref())
    }

    pub fn file(&self, cx: &App) -> Option<Arc<dyn File>> {
        self.active_item_context
            .as_ref()
            .and_then(|(_, location, _)| location.as_ref())
            .and_then(|location| location.buffer.read(cx).file().cloned())
    }

    pub fn worktree(&self) -> Option<WorktreeId> {
        self.active_item_context
            .as_ref()
            .and_then(|(worktree_id, _, _)| worktree_id.as_ref())
            .or_else(|| {
                self.active_worktree_context
                    .as_ref()
                    .map(|(worktree_id, _)| worktree_id)
            })
            .copied()
    }

    pub fn task_context_for_worktree_id(&self, worktree_id: WorktreeId) -> Option<&TaskContext> {
        self.active_worktree_context
            .iter()
            .chain(self.other_worktree_contexts.iter())
            .find(|(id, _)| *id == worktree_id)
            .map(|(_, context)| context)
    }

    pub fn debug_scenario_context(
        &self,
        worktree_id: Option<WorktreeId>,
    ) -> Option<DebugScenarioContext> {
        let worktree_id = worktree_id.or_else(|| self.worktree());
        let item_context = self
            .active_item_context
            .as_ref()
            .filter(|(id, _, _)| *id == worktree_id);
        let task_context = item_context
            .map(|(_, _, context)| context)
            .or_else(|| self.task_context_for_worktree_id(worktree_id?));
        if worktree_id.is_some() && task_context.is_none() {
            return None;
        }
        Some(DebugScenarioContext {
            task_context: task_context.cloned().unwrap_or_default().into(),
            worktree_id,
            active_buffer: item_context
                .and_then(|(_, location, _)| location.as_ref())
                .map(|location| location.buffer.downgrade()),
        })
    }

    /// Re-resolves a previously resolved task against the current contexts, so that
    /// any context-dependent variables (e.g. the active file or selection) reflect the
    /// editor's current state rather than the state from when the task was first run.
    ///
    /// For worktree tasks the search is scoped to the task's own worktree; other tasks
    /// fall back through the active item, active worktree, and finally an empty context.
    /// If none of the contexts resolve, the original `resolved_task` is returned unchanged.
    fn reresolve_task(&self, kind: &TaskSourceKind, resolved_task: &ResolvedTask) -> ResolvedTask {
        self.resolve_task(kind, resolved_task.original_task())
            .unwrap_or_else(|| resolved_task.clone())
    }

    pub fn resolve_task(&self, kind: &TaskSourceKind, task: &TaskTemplate) -> Option<ResolvedTask> {
        let id_base = kind.to_id_base();

        let candidate_contexts: Vec<Option<&TaskContext>> = match kind {
            TaskSourceKind::Worktree { id, .. } => vec![
                self.active_item_context
                    .as_ref()
                    .filter(|(worktree_id, _, _)| worktree_id.as_ref() == Some(id))
                    .map(|(_, _, context)| context),
                self.active_worktree_context
                    .as_ref()
                    .filter(|(worktree_id, _)| worktree_id == id)
                    .map(|(_, context)| context),
                self.other_worktree_contexts
                    .iter()
                    .find(|(worktree_id, _)| worktree_id == id)
                    .map(|(_, context)| context),
            ],
            _ => vec![
                self.active_item_context
                    .as_ref()
                    .map(|(_, _, context)| context),
                self.active_worktree_context
                    .as_ref()
                    .map(|(_, context)| context),
            ],
        };

        candidate_contexts
            .into_iter()
            .flatten()
            .find_map(|context| task.resolve_task(&id_base, context))
            .or_else(|| {
                if matches!(kind, TaskSourceKind::Worktree { .. }) {
                    None
                } else {
                    task.resolve_task(&id_base, &TaskContext::default())
                }
            })
    }
}

impl TaskSourceKind {
    pub fn to_id_base(&self) -> String {
        match self {
            Self::UserInput => "oneshot".to_string(),
            Self::AbsPath { id_base, abs_path } => {
                format!("{id_base}_{}", abs_path.display())
            }
            Self::Worktree {
                id,
                id_base,
                directory_in_worktree,
            } => {
                format!("{id_base}_{id}_{}", directory_in_worktree.as_unix_str())
            }
            Self::Language { name } => format!("language_{name}"),
            Self::Lsp {
                server,
                language_name,
            } => format!("lsp_{language_name}_{server}"),
        }
    }
}

impl Inventory {
    pub fn new(cx: &mut App) -> Entity<Self> {
        cx.new(|_| Self {
            last_scheduled_tasks: VecDeque::default(),
            last_scheduled_scenarios: VecDeque::default(),
            templates_from_settings: InventoryFor::default(),
            scenarios_from_settings: InventoryFor::default(),
        })
    }

    pub fn scenario_scheduled(
        &mut self,
        scenario: DebugScenario,
        task_context: SharedTaskContext,
        worktree_id: Option<WorktreeId>,
        active_buffer: Option<WeakEntity<Buffer>>,
    ) {
        self.last_scheduled_scenarios.retain(|(previous, context)| {
            previous != &scenario
                || context.worktree_id != worktree_id
                || *context.task_context != *task_context
        });
        self.last_scheduled_scenarios.push_back((
            scenario,
            DebugScenarioContext {
                task_context,
                worktree_id,
                active_buffer,
            },
        ));
        if self.last_scheduled_scenarios.len() > 5_000 {
            self.last_scheduled_scenarios.pop_front();
        }
    }

    pub fn last_scheduled_scenario(&self) -> Option<&(DebugScenario, DebugScenarioContext)> {
        self.last_scheduled_scenarios.back()
    }

    pub fn list_debug_scenarios(
        &self,
        task_contexts: &TaskContexts,
        lsp_tasks: Vec<(TaskSourceKind, task::ResolvedTask)>,
        current_resolved_tasks: Vec<(TaskSourceKind, task::ResolvedTask)>,
        add_current_language_tasks: bool,
        cx: &mut App,
    ) -> Task<(
        Vec<(DebugScenario, DebugScenarioContext)>,
        Vec<(TaskSourceKind, DebugScenario)>,
    )> {
        let mut scenarios = Vec::new();

        let worktree_ids: IndexSet<_> = task_contexts
            .worktree()
            .into_iter()
            .chain(
                task_contexts
                    .active_worktree_context
                    .iter()
                    .map(|(id, _)| *id),
            )
            .chain(
                task_contexts
                    .other_worktree_contexts
                    .iter()
                    .map(|(id, _)| *id),
            )
            .collect();
        for worktree_id in worktree_ids {
            scenarios.extend(self.worktree_scenarios_from_settings(worktree_id));
        }
        scenarios.extend(self.global_debug_scenarios_from_settings());

        let last_scheduled_scenarios = self.last_scheduled_scenarios.iter().cloned().collect();

        let adapter = task_contexts.location().and_then(|location| {
            let buffer = location.buffer.read(cx);
            let adapter = LanguageSettings::for_buffer(&buffer, cx)
                .debuggers
                .first()
                .map(SharedString::from)
                .or_else(|| {
                    buffer
                        .language()
                        .and_then(|l| l.config().debuggers.first().map(SharedString::from))
                });
            adapter.map(|adapter| (adapter, DapRegistry::global(cx).locators()))
        });
        cx.background_spawn(async move {
            if let Some((adapter, locators)) = adapter {
                for (kind, task) in
                    lsp_tasks
                        .into_iter()
                        .chain(current_resolved_tasks.into_iter().filter(|(kind, _)| {
                            add_current_language_tasks
                                || !matches!(kind, TaskSourceKind::Language { .. })
                        }))
                {
                    let adapter = adapter.clone().into();

                    for locator in locators.values() {
                        if let Some(scenario) = locator
                            .create_scenario(task.original_task(), task.display_label(), &adapter)
                            .await
                        {
                            scenarios.push((kind, scenario));
                            break;
                        }
                    }
                }
            }
            (last_scheduled_scenarios, scenarios)
        })
    }

    pub fn task_template_by_label(
        &self,
        buffer: Option<Entity<Buffer>>,
        worktree_id: Option<WorktreeId>,
        label: &str,
        cx: &App,
    ) -> Task<Option<TaskTemplate>> {
        let (buffer_worktree_id, language) = buffer
            .as_ref()
            .map(|buffer| {
                let buffer = buffer.read(cx);
                (
                    buffer.file().as_ref().map(|file| file.worktree_id(cx)),
                    buffer.language().cloned(),
                )
            })
            .unwrap_or((None, None));

        let tasks = self.list_tasks(buffer, language, worktree_id.or(buffer_worktree_id), cx);
        let label = label.to_owned();
        cx.background_spawn(async move {
            tasks
                .await
                .into_iter()
                .find(|(_, template)| template.label == label)
                .map(|val| val.1)
        })
    }

    /// Pulls its task sources relevant to the worktree and the language given,
    /// returns all task templates with their source kinds, worktree tasks first, language tasks second
    /// and global tasks last. No specific order inside source kinds groups.
    pub fn list_tasks(
        &self,
        buffer: Option<Entity<Buffer>>,
        language: Option<Arc<Language>>,
        worktree: Option<WorktreeId>,
        cx: &App,
    ) -> Task<Vec<(TaskSourceKind, TaskTemplate)>> {
        let global_tasks = self.global_templates_from_settings().collect::<Vec<_>>();
        let mut worktree_tasks = worktree
            .into_iter()
            .flat_map(|worktree| self.worktree_templates_from_settings(worktree))
            .collect::<Vec<_>>();

        let task_source_kind = language.as_ref().map(|language| TaskSourceKind::Language {
            name: language.name().into(),
        });
        let language_tasks = language
            .filter(|language| {
                LanguageSettings::resolve(
                    buffer.as_ref().map(|b| b.read(cx)),
                    Some(&language.name()),
                    cx,
                )
                .tasks
                .enabled
            })
            .and_then(|language| {
                language
                    .context_provider()
                    .map(|provider| provider.associated_tasks(buffer, cx))
            });
        cx.background_spawn(async move {
            if let Some(t) = language_tasks {
                worktree_tasks.extend(t.await.into_iter().flat_map(|tasks| {
                    tasks
                        .0
                        .into_iter()
                        .filter_map(|task| Some((task_source_kind.clone()?, task)))
                }));
            }
            worktree_tasks.extend(global_tasks);
            worktree_tasks
        })
    }

    /// Pulls its task sources relevant to the worktree and the language given and resolves them with the [`TaskContexts`] given.
    /// Joins the new resolutions with the resolved tasks that were used (spawned) before,
    /// orders them so that the most recently used come first, all equally used ones are ordered so that the most specific tasks come first.
    /// Deduplicates the tasks by their labels and context and splits the ordered list into two: used tasks and the rest, newly resolved tasks.
    pub fn used_and_current_resolved_tasks(
        &self,
        task_contexts: Arc<TaskContexts>,
        cx: &mut Context<Self>,
    ) -> Task<(
        Vec<(TaskSourceKind, ResolvedTask)>,
        Vec<(TaskSourceKind, ResolvedTask)>,
    )> {
        let worktree = task_contexts.worktree();
        let location = task_contexts.location();
        let language = location.and_then(|location| location.buffer.read(cx).language());
        let task_source_kind = language.as_ref().map(|language| TaskSourceKind::Language {
            name: language.name().into(),
        });
        let buffer = location.map(|location| location.buffer.clone());

        let worktrees_with_zed_tasks: HashSet<WorktreeId> = self
            .templates_from_settings
            .worktree
            .iter()
            .filter(|(_, dirs)| {
                dirs.keys()
                    .any(|dir| dir.file_name().is_some_and(|name| name == ".zed"))
            })
            .map(|(id, _)| *id)
            .collect();

        let mut task_labels_to_ids = HashMap::<String, HashSet<TaskId>>::default();
        let mut lru_score = 0_u32;
        let previously_spawned_tasks = self
            .last_scheduled_tasks
            .iter()
            .rev()
            .filter(|(task_kind, _)| {
                if matches!(task_kind, TaskSourceKind::Language { .. }) {
                    Some(task_kind) == task_source_kind.as_ref()
                } else if let TaskSourceKind::Worktree {
                    id,
                    directory_in_worktree: dir,
                    ..
                } = task_kind
                {
                    !(worktrees_with_zed_tasks.contains(id)
                        && dir.file_name().is_some_and(|name| name == ".vscode"))
                } else {
                    true
                }
            })
            .map(|(task_source_kind, resolved_task)| {
                let reresolved = task_contexts.reresolve_task(task_source_kind, resolved_task);
                let same_origin = !matches!(task_source_kind, TaskSourceKind::Language { .. }) || {
                    let root = VariableName::WorktreeRoot.to_string();
                    reresolved.resolved.cwd == resolved_task.resolved.cwd
                        && reresolved.resolved.env.get(&root)
                            == resolved_task.resolved.env.get(&root)
                };
                // A language task can have the same label in several packages.
                // Keep the command from the recorded package when another one is active.
                let task =
                    if same_origin && reresolved.resolved_label == resolved_task.resolved_label {
                        reresolved
                    } else {
                        resolved_task.clone()
                    };
                (task_source_kind.clone(), task)
            })
            .filter(|(_, resolved_task)| {
                match task_labels_to_ids.entry(resolved_task.resolved_label.clone()) {
                    hash_map::Entry::Occupied(mut o) => {
                        // Allow distinct re-resolved tasks that share a label but differ by context.
                        o.get_mut().insert(resolved_task.id.clone())
                    }
                    hash_map::Entry::Vacant(v) => {
                        v.insert(HashSet::from_iter(Some(resolved_task.id.clone())));
                        true
                    }
                }
            })
            .map(|(kind, task)| (kind, task, post_inc(&mut lru_score)))
            .sorted_unstable_by(task_lru_comparator)
            .map(|(kind, task, _)| (kind, task))
            .collect::<Vec<_>>();

        let not_used_score = post_inc(&mut lru_score);
        let global_tasks = self.global_templates_from_settings().collect::<Vec<_>>();
        let associated_tasks = language
            .filter(|language| {
                LanguageSettings::resolve(
                    buffer.as_ref().map(|b| b.read(cx)),
                    Some(&language.name()),
                    cx,
                )
                .tasks
                .enabled
            })
            .and_then(|language| {
                language
                    .context_provider()
                    .map(|provider| provider.associated_tasks(buffer, cx))
            });
        let worktree_tasks = worktree
            .into_iter()
            .flat_map(|worktree| self.worktree_templates_from_settings(worktree))
            .collect::<Vec<_>>();
        let task_contexts = task_contexts.clone();
        cx.background_spawn(async move {
            let language_tasks = if let Some(task) = associated_tasks {
                task.await.map(|templates| {
                    templates
                        .0
                        .into_iter()
                        .flat_map(|task| Some((task_source_kind.clone()?, task)))
                })
            } else {
                None
            };

            let worktree_tasks = worktree_tasks
                .into_iter()
                .chain(language_tasks.into_iter().flatten())
                .chain(global_tasks);

            let new_resolved_tasks = worktree_tasks
                .filter_map(|(kind, task)| {
                    let resolved_task = task_contexts.resolve_task(&kind, &task)?;
                    Some((kind, resolved_task, not_used_score))
                })
                .filter(|(_, resolved_task, _)| {
                    match task_labels_to_ids.entry(resolved_task.resolved_label.clone()) {
                        hash_map::Entry::Occupied(mut o) => {
                            // Allow new tasks with the same label, if their context is different
                            o.get_mut().insert(resolved_task.id.clone())
                        }
                        hash_map::Entry::Vacant(v) => {
                            v.insert(HashSet::from_iter(Some(resolved_task.id.clone())));
                            true
                        }
                    }
                })
                .sorted_unstable_by(task_lru_comparator)
                .map(|(kind, task, _)| (kind, task))
                .collect::<Vec<_>>();

            (previously_spawned_tasks, new_resolved_tasks)
        })
    }

    pub(crate) fn remove_worktree_history(&mut self, worktree_id: WorktreeId) {
        self.last_scheduled_tasks.retain(|(source, _)| {
            !matches!(source, TaskSourceKind::Worktree { id, .. } if *id == worktree_id)
        });
        self.last_scheduled_scenarios
            .retain(|(_, context)| context.worktree_id != Some(worktree_id));
    }

    /// Returns the last scheduled task by task_id if provided.
    /// Otherwise, returns the last scheduled task.
    pub fn last_scheduled_task(
        &self,
        task_id: Option<&TaskId>,
    ) -> Option<(TaskSourceKind, ResolvedTask)> {
        if let Some(task_id) = task_id {
            self.last_scheduled_tasks
                .iter()
                .rev()
                .find(|(_, task)| &task.id == task_id)
                .cloned()
        } else {
            self.last_scheduled_tasks.back().cloned()
        }
    }

    /// Registers task "usage" as being scheduled – to be used for LRU sorting when listing all tasks.
    pub fn task_scheduled(
        &mut self,
        task_source_kind: TaskSourceKind,
        resolved_task: ResolvedTask,
    ) {
        self.last_scheduled_tasks
            .push_back((task_source_kind, resolved_task));
        if self.last_scheduled_tasks.len() > 5_000 {
            self.last_scheduled_tasks.pop_front();
        }
    }

    /// Deletes a resolved task from history, using its id.
    /// A similar may still resurface in `used_and_current_resolved_tasks` when its [`TaskTemplate`] is resolved again.
    pub fn delete_previously_used(&mut self, id: &TaskId) {
        self.last_scheduled_tasks.retain(|(_, task)| &task.id != id);
    }

    /// Returns global task templates with the provided tag.
    pub fn global_templates_with_tag(&self, tag: &str) -> Vec<(TaskSourceKind, TaskTemplate)> {
        self.global_templates_from_settings()
            .filter(|(_, template)| template.tags.iter().any(|template_tag| template_tag == tag))
            .collect()
    }

    /// Resolves global task templates with the provided tag against the provided task context.
    pub fn resolve_global_tasks_with_tag(
        &self,
        tag: &str,
        task_context: &TaskContext,
    ) -> Vec<(TaskSourceKind, ResolvedTask)> {
        self.global_templates_with_tag(tag)
            .into_iter()
            .filter_map(|(task_source_kind, task_template)| {
                let id_base = task_source_kind.to_id_base();
                task_template
                    .resolve_task(&id_base, task_context)
                    .map(|resolved_task| (task_source_kind, resolved_task))
            })
            .collect()
    }

    /// Returns all task templates (worktree and global) that have at least one
    /// hook in the provided set.
    pub fn templates_with_hooks(
        &self,
        hooks: &HashSet<TaskHook>,
        worktree: WorktreeId,
    ) -> Vec<(TaskSourceKind, TaskTemplate)> {
        self.worktree_templates_from_settings(worktree)
            .chain(self.global_templates_from_settings())
            .filter(|(_, template)| !template.hooks.is_disjoint(hooks))
            .collect()
    }

    fn global_templates_from_settings(
        &self,
    ) -> impl '_ + Iterator<Item = (TaskSourceKind, TaskTemplate)> {
        self.templates_from_settings.global_scenarios()
    }

    fn global_debug_scenarios_from_settings(
        &self,
    ) -> impl '_ + Iterator<Item = (TaskSourceKind, DebugScenario)> {
        self.scenarios_from_settings.global_scenarios()
    }

    fn worktree_scenarios_from_settings(
        &self,
        worktree: WorktreeId,
    ) -> impl '_ + Iterator<Item = (TaskSourceKind, DebugScenario)> {
        self.scenarios_from_settings.worktree_scenarios(worktree)
    }

    fn worktree_templates_from_settings(
        &self,
        worktree: WorktreeId,
    ) -> impl '_ + Iterator<Item = (TaskSourceKind, TaskTemplate)> {
        self.templates_from_settings.worktree_scenarios(worktree)
    }

    /// Updates in-memory task metadata from the JSON string given.
    /// Will fail if the JSON is not a valid array of objects, but will continue if any object will not parse into a [`TaskTemplate`].
    ///
    /// Global tasks are updated for no worktree provided, otherwise the worktree metadata for a given path will be updated.
    pub fn update_file_based_tasks(
        &mut self,
        location: TaskSettingsLocation<'_>,
        raw_tasks_json: Option<&str>,
    ) -> Result<(), InvalidSettingsError> {
        let raw_tasks = match parse_json_with_comments::<Vec<serde_json::Value>>(
            raw_tasks_json.unwrap_or("[]"),
        ) {
            Ok(tasks) => tasks,
            Err(e) => {
                return Err(InvalidSettingsError::Tasks {
                    path: match location {
                        TaskSettingsLocation::Global(path) => path.to_owned(),
                        TaskSettingsLocation::Worktree(settings_location) => {
                            settings_location.path.as_std_path().join(task_file_name())
                        }
                    },
                    message: format!("Failed to parse tasks file content as a JSON array: {e}"),
                });
            }
        };

        let mut validation_errors = Vec::new();
        let new_templates = raw_tasks.into_iter().filter_map(|raw_template| {
            let template = serde_json::from_value::<TaskTemplate>(raw_template).log_err()?;

            // Validate the variable names used in the `TaskTemplate`.
            let unknown_variables = template.unknown_variables();
            if !unknown_variables.is_empty() {
                let variables_list = unknown_variables
                    .iter()
                    .map(|variable| format!("${variable}"))
                    .collect::<Vec<_>>()
                    .join(", ");

                validation_errors.push(format!(
                    "Task '{}' uses unknown variables: {}",
                    template.label, variables_list
                ));

                // Skip this template, since it uses unknown variable names, but
                // continue processing others.
                return None;
            }

            Some(template)
        });

        let parsed_templates = &mut self.templates_from_settings;
        match location {
            TaskSettingsLocation::Global(path) => {
                parsed_templates
                    .global
                    .entry(path.to_owned())
                    .insert_entry(new_templates.collect());
                self.last_scheduled_tasks.retain(|(kind, _)| {
                    if let TaskSourceKind::AbsPath { abs_path, .. } = kind {
                        abs_path != path
                    } else {
                        true
                    }
                });
            }
            TaskSettingsLocation::Worktree(location) => {
                let new_templates = new_templates.collect::<Vec<_>>();
                if new_templates.is_empty() {
                    if let Some(worktree_tasks) =
                        parsed_templates.worktree.get_mut(&location.worktree_id)
                    {
                        worktree_tasks.remove(location.path);
                    }
                } else {
                    parsed_templates
                        .worktree
                        .entry(location.worktree_id)
                        .or_default()
                        .insert(Arc::from(location.path), new_templates);
                }
                self.last_scheduled_tasks.retain(|(kind, _)| {
                    if let TaskSourceKind::Worktree {
                        directory_in_worktree,
                        id,
                        ..
                    } = kind
                    {
                        *id != location.worktree_id
                            || directory_in_worktree.as_ref() != location.path
                    } else {
                        true
                    }
                });
            }
        }

        if !validation_errors.is_empty() {
            return Err(InvalidSettingsError::Tasks {
                path: match &location {
                    TaskSettingsLocation::Global(path) => path.to_path_buf(),
                    TaskSettingsLocation::Worktree(location) => {
                        location.path.as_std_path().join(task_file_name())
                    }
                },
                message: validation_errors.join("\n"),
            });
        }

        Ok(())
    }

    /// Updates in-memory task metadata from the JSON string given.
    /// Will fail if the JSON is not a valid array of objects, but will continue if any object will not parse into a [`TaskTemplate`].
    ///
    /// Global tasks are updated for no worktree provided, otherwise the worktree metadata for a given path will be updated.
    pub fn update_file_based_scenarios(
        &mut self,
        location: TaskSettingsLocation<'_>,
        raw_tasks_json: Option<&str>,
    ) -> Result<(), InvalidSettingsError> {
        let raw_tasks = match parse_json_with_comments::<Vec<serde_json::Value>>(
            raw_tasks_json.unwrap_or("[]"),
        ) {
            Ok(tasks) => tasks,
            Err(e) => {
                return Err(InvalidSettingsError::Debug {
                    path: match location {
                        TaskSettingsLocation::Global(path) => path.to_owned(),
                        TaskSettingsLocation::Worktree(settings_location) => settings_location
                            .path
                            .as_std_path()
                            .join(debug_task_file_name()),
                    },
                    message: format!("Failed to parse tasks file content as a JSON array: {e}"),
                });
            }
        };

        let new_templates = raw_tasks
            .into_iter()
            .filter_map(|raw_template| {
                serde_json::from_value::<DebugScenario>(raw_template).log_err()
            })
            .collect::<Vec<_>>();

        let parsed_scenarios = &mut self.scenarios_from_settings;
        let mut new_definitions = HashMap::<_, Vec<_>>::default();
        for template in &new_templates {
            new_definitions
                .entry(template.label.clone())
                .or_default()
                .push(template.clone());
        }
        let (source_worktree, previously_existing_scenarios);

        match location {
            TaskSettingsLocation::Global(path) => {
                source_worktree = None;
                previously_existing_scenarios = parsed_scenarios
                    .global
                    .get(path)
                    .cloned()
                    .unwrap_or_default();
                parsed_scenarios
                    .global
                    .entry(path.to_owned())
                    .insert_entry(new_templates);
            }
            TaskSettingsLocation::Worktree(location) => {
                source_worktree = Some(location.worktree_id);
                previously_existing_scenarios = parsed_scenarios
                    .worktree
                    .get(&location.worktree_id)
                    .and_then(|dirs| dirs.get(location.path))
                    .cloned()
                    .unwrap_or_default();

                if new_templates.is_empty() {
                    if let Some(worktree_tasks) =
                        parsed_scenarios.worktree.get_mut(&location.worktree_id)
                    {
                        worktree_tasks.remove(location.path);
                    }
                } else {
                    parsed_scenarios
                        .worktree
                        .entry(location.worktree_id)
                        .or_default()
                        .insert(Arc::from(location.path), new_templates);
                }
            }
        }
        self.last_scheduled_scenarios
            .retain_mut(|(scenario, context)| {
                if source_worktree.is_some_and(|id| context.worktree_id != Some(id))
                    || !previously_existing_scenarios.contains(scenario)
                {
                    return true;
                }
                let Some(definitions) = new_definitions.get(&scenario.label) else {
                    return false;
                };
                if definitions.contains(scenario) {
                    return true;
                }
                // A label identifies an edited definition only when it was
                // unique in both versions of this file.
                let [definition] = definitions.as_slice() else {
                    return false;
                };
                if previously_existing_scenarios
                    .iter()
                    .filter(|previous| previous.label == scenario.label)
                    .count()
                    != 1
                {
                    return false;
                }
                *scenario = definition.clone();
                true
            });

        Ok(())
    }
}

fn task_lru_comparator(
    (kind_a, task_a, lru_score_a): &(TaskSourceKind, ResolvedTask, u32),
    (kind_b, task_b, lru_score_b): &(TaskSourceKind, ResolvedTask, u32),
) -> cmp::Ordering {
    lru_score_a
        // First, display recently used templates above all.
        .cmp(lru_score_b)
        // Then, ensure more specific sources are displayed first.
        .then(task_source_kind_preference(kind_a).cmp(&task_source_kind_preference(kind_b)))
        // After that, display first more specific tasks, using more template variables.
        // Bonus points for tasks with symbol variables.
        .then(task_variables_preference(task_a).cmp(&task_variables_preference(task_b)))
        // Finally, sort by the resolved label, but a bit more specifically, to avoid mixing letters and digits.
        .then({
            NumericPrefixWithSuffix::from_numeric_prefixed_str(&task_a.resolved_label)
                .cmp(&NumericPrefixWithSuffix::from_numeric_prefixed_str(
                    &task_b.resolved_label,
                ))
                .then(task_a.resolved_label.cmp(&task_b.resolved_label))
                .then(kind_a.cmp(kind_b))
        })
}

pub fn task_source_kind_preference(kind: &TaskSourceKind) -> u32 {
    match kind {
        TaskSourceKind::Lsp { .. } => 0,
        TaskSourceKind::Language { .. } => 1,
        TaskSourceKind::UserInput => 2,
        TaskSourceKind::Worktree { .. } => 3,
        TaskSourceKind::AbsPath { .. } => 4,
    }
}

fn task_variables_preference(task: &ResolvedTask) -> Reverse<usize> {
    let task_variables = task.substituted_variables();
    Reverse(if task_variables.contains(&VariableName::Symbol) {
        task_variables.len() + 1
    } else {
        task_variables.len()
    })
}

/// A context provided that tries to provide values for all non-custom [`VariableName`] variants for a currently opened file.
/// Applied as a base for every custom [`ContextProvider`] unless explicitly oped out.
pub struct BasicContextProvider {
    worktree_store: Entity<WorktreeStore>,
    git_store: Entity<GitStore>,
}

impl BasicContextProvider {
    pub fn new(worktree_store: Entity<WorktreeStore>, git_store: Entity<GitStore>) -> Self {
        Self {
            worktree_store,
            git_store,
        }
    }
}

impl ContextProvider for BasicContextProvider {
    fn build_context(
        &self,
        _: &TaskVariables,
        location: ContextLocation<'_>,
        _: Option<HashMap<String, String>>,
        _: Arc<dyn LanguageToolchainStore>,
        cx: &mut App,
    ) -> Task<Result<TaskVariables>> {
        let location = location.file_location;
        let buffer = location.buffer.read(cx);
        let buffer_snapshot = buffer.snapshot();
        let symbols = buffer_snapshot.symbols_containing(location.range.start, None);
        let symbol = symbols.last().map(|symbol| {
            let range = symbol
                .name_ranges
                .last()
                .cloned()
                .unwrap_or(0..symbol.text.len());
            symbol.text[range].to_string()
        });

        let current_file = buffer.file().and_then(|file| file.as_local());
        let Point { row, column } = location.range.start.to_point(&buffer_snapshot);
        let row = row + 1;
        let column = column + 1;
        let selected_text = buffer
            .chars_for_range(location.range.clone())
            .collect::<String>();

        let mut task_variables = TaskVariables::from_iter([
            (VariableName::Row, row.to_string()),
            (VariableName::Column, column.to_string()),
        ]);

        if let Some(symbol) = symbol {
            task_variables.insert(VariableName::Symbol, symbol);
        }
        if !selected_text.trim().is_empty() {
            task_variables.insert(VariableName::SelectedText, selected_text);
        }
        let worktree = buffer
            .file()
            .map(|file| file.worktree_id(cx))
            .and_then(|worktree_id| {
                self.worktree_store
                    .read(cx)
                    .worktree_for_id(worktree_id, cx)
            });

        if let Some(worktree) = worktree {
            let worktree = worktree.read(cx);
            let path_style = worktree.path_style();
            task_variables.insert(
                VariableName::WorktreeRoot,
                worktree.abs_path().to_string_lossy().into_owned(),
            );
            if let Some(current_file) = current_file.as_ref() {
                let relative_path = current_file.path();
                task_variables.insert(
                    VariableName::RelativeFile,
                    relative_path.display(path_style).to_string(),
                );
                if let Some(relative_dir) = relative_path.parent() {
                    task_variables.insert(
                        VariableName::RelativeDir,
                        if relative_dir.is_empty() {
                            String::from(".")
                        } else {
                            relative_dir.display(path_style).to_string()
                        },
                    );
                }
            }
        }

        if let Some(worktree_id) = location.buffer.read(cx).file().map(|f| f.worktree_id(cx)) {
            if let Some(path) = self
                .git_store
                .read(cx)
                .original_repo_path_for_worktree(worktree_id, cx)
            {
                task_variables.insert(
                    VariableName::MainGitWorktree,
                    path.to_string_lossy().into_owned(),
                );
            }
        }

        if let Some(current_file) = current_file {
            let path = current_file.abs_path(cx);
            if let Some(filename) = path.file_name().and_then(|f| f.to_str()) {
                task_variables.insert(VariableName::Filename, String::from(filename));
            }

            if let Some(stem) = path.file_stem().and_then(|s| s.to_str()) {
                task_variables.insert(VariableName::Stem, stem.into());
            }

            if let Some(dirname) = path.parent().and_then(|s| s.to_str()) {
                task_variables.insert(VariableName::Dirname, dirname.into());
            }

            task_variables.insert(VariableName::File, path.to_string_lossy().into_owned());
        }

        if let Some(language) = buffer.language() {
            task_variables.insert(VariableName::Language, language.name().to_string());
        }

        Task::ready(Ok(task_variables))
    }
}

/// A ContextProvider that doesn't provide any task variables on it's own, though it has some associated tasks.
pub struct ContextProviderWithTasks {
    templates: TaskTemplates,
}

impl ContextProviderWithTasks {
    pub fn new(definitions: TaskTemplates) -> Self {
        Self {
            templates: definitions,
        }
    }
}

impl ContextProvider for ContextProviderWithTasks {
    fn associated_tasks(&self, _: Option<Entity<Buffer>>, _: &App) -> Task<Option<TaskTemplates>> {
        Task::ready(Some(self.templates.clone()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use settings::SettingsLocation;

    fn context_with_greeting(value: &str) -> TaskContext {
        TaskContext {
            task_variables: TaskVariables::from_iter([(
                VariableName::Custom(Cow::Owned("GREETING".to_string())),
                value.to_string(),
            )]),
            ..TaskContext::default()
        }
    }

    fn greeting_template() -> TaskTemplate {
        TaskTemplate {
            label: "echo $ZED_CUSTOM_GREETING".to_string(),
            command: "echo".to_string(),
            args: vec!["$ZED_CUSTOM_GREETING".to_string()],
            ..TaskTemplate::default()
        }
    }

    #[test]
    fn reresolve_task_uses_current_active_item_context() {
        let template = greeting_template();
        let stale = template
            .resolve_task("oneshot", &context_with_greeting("stale"))
            .expect("template should resolve against the stale context");
        assert_eq!(stale.resolved_label, "echo stale");

        let task_contexts = TaskContexts {
            active_item_context: Some((None, None, context_with_greeting("fresh"))),
            ..TaskContexts::default()
        };

        let reresolved = task_contexts.reresolve_task(&TaskSourceKind::UserInput, &stale);
        assert_eq!(
            reresolved.resolved_label, "echo fresh",
            "re-resolution should pick up the current active item context"
        );
    }

    #[test]
    fn reresolve_task_scopes_worktree_tasks_to_their_worktree() {
        let template = greeting_template();
        let stale = template
            .resolve_task("worktree", &context_with_greeting("stale"))
            .expect("template should resolve against the stale context");

        let task_worktree = WorktreeId::from_usize(1);
        let other_worktree = WorktreeId::from_usize(2);
        let kind = TaskSourceKind::Worktree {
            id: task_worktree,
            directory_in_worktree: RelPath::empty_arc(),
            id_base: Cow::Borrowed("worktree"),
        };

        // The active item belongs to a different worktree, so it must not be used; the
        // task's own worktree context should win instead.
        let task_contexts = TaskContexts {
            active_item_context: Some((Some(other_worktree), None, context_with_greeting("other"))),
            active_worktree_context: Some((task_worktree, context_with_greeting("fresh"))),
            ..TaskContexts::default()
        };

        let reresolved = task_contexts.reresolve_task(&kind, &stale);
        assert_eq!(
            reresolved.resolved_label, "echo fresh",
            "worktree tasks should only re-resolve against their own worktree's context"
        );
    }

    #[test]
    fn reresolve_task_prefers_active_item_over_worktree_context() {
        let template = greeting_template();
        let stale = template
            .resolve_task("oneshot", &context_with_greeting("stale"))
            .expect("template should resolve against the stale context");

        // Both contexts can resolve the task; the active item context is more specific
        // and must take precedence over the active worktree context.
        let task_contexts = TaskContexts {
            active_item_context: Some((None, None, context_with_greeting("item"))),
            active_worktree_context: Some((
                WorktreeId::from_usize(1),
                context_with_greeting("worktree"),
            )),
            ..TaskContexts::default()
        };

        let reresolved = task_contexts.reresolve_task(&TaskSourceKind::UserInput, &stale);
        assert_eq!(
            reresolved.resolved_label, "echo item",
            "the active item context should take precedence over the worktree context"
        );
    }

    #[test]
    fn reresolve_task_falls_back_to_original_when_no_context_resolves() {
        let template = greeting_template();
        let stale = template
            .resolve_task("oneshot", &context_with_greeting("stale"))
            .expect("template should resolve against the stale context");

        // No contexts provide the variable, and the empty default context cannot resolve
        // a template that requires it, so the original resolved task is returned unchanged.
        let task_contexts = TaskContexts::default();
        let reresolved = task_contexts.reresolve_task(&TaskSourceKind::UserInput, &stale);
        assert_eq!(reresolved, stale);
    }

    #[test]
    fn reresolve_vitest_keeps_source_worktree_cwd() {
        let template = TaskTemplate {
            label: "Vitest".into(),
            command: "npm".into(),
            args: vec!["test".into()],
            ..TaskTemplate::default()
        };
        let source_root = WorktreeId::from_usize(1);
        let other_root = WorktreeId::from_usize(2);
        let source = TaskSourceKind::Worktree {
            id: source_root,
            directory_in_worktree: RelPath::empty_arc(),
            id_base: Cow::Borrowed("tasks"),
        };
        let context = |name: &str| TaskContext {
            cwd: Some(PathBuf::from("qa/worktrees").join(name)),
            project_env: [("VITEST_WORKTREE_TAG".to_string(), name.to_string())]
                .into_iter()
                .collect(),
            ..TaskContext::default()
        };
        let recorded = template
            .resolve_task(&source.to_id_base(), &context("original"))
            .unwrap();
        let mut contexts = TaskContexts {
            active_item_context: Some((Some(other_root), None, context("other"))),
            active_worktree_context: Some((other_root, context("other"))),
            other_worktree_contexts: vec![(source_root, context("source"))],
            ..TaskContexts::default()
        };

        let resolved = contexts.resolve_task(&source, &template).unwrap();
        assert_eq!(resolved.resolved.cwd, context("source").cwd);
        assert_eq!(resolved.resolved.env["VITEST_WORKTREE_TAG"], "source");
        assert_ne!(resolved.id, recorded.id);

        contexts.other_worktree_contexts.clear();
        assert_eq!(contexts.reresolve_task(&source, &recorded), recorded);
    }

    #[gpui::test]
    async fn test_vitest_history_keeps_both_packages_when_only_the_nested_checkout_is_active(
        cx: &mut gpui::TestAppContext,
    ) {
        use language::LanguageConfig;
        use util::path;

        cx.update(settings::init);
        let fs = fs::FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/scratch"),
            serde_json::json!({
                "package.json": "{\"name\":\"basket\"}",
                "src": { "calc.test.ts": "" },
                "linked": {
                    "package.json": "{\"name\":\"basket\"}",
                    "src": { "calc.test.ts": "" }
                }
            }),
        )
        .await;
        let root = std::path::Path::new(path!("/scratch"));
        let linked = root.join("linked");
        let project = crate::Project::test(fs, [root], cx).await;
        let base_tree = project.read_with(cx, |project, cx| {
            project.visible_worktrees(cx).next().unwrap()
        });
        let linked_tree = project
            .update(cx, |project, cx| project.create_worktree(&linked, true, cx))
            .await
            .unwrap();
        linked_tree
            .read_with(cx, |tree, _| tree.as_local().unwrap().scan_complete())
            .await;
        let base_id = base_tree.read_with(cx, |tree, _| tree.id());
        let linked_id = linked_tree.read_with(cx, |tree, _| tree.id());
        assert_ne!(base_id, linked_id);
        let buffer = project
            .update(cx, |project, cx| {
                project.open_buffer(
                    (linked_id, util::rel_path::rel_path("src/calc.test.ts")),
                    cx,
                )
            })
            .await
            .unwrap();
        let package_variable =
            VariableName::Custom(Cow::Borrowed("TYPESCRIPT_VITEST_PACKAGE_PATH"));
        let kind = TaskSourceKind::Language {
            name: "TypeScript".into(),
        };
        let template = TaskTemplate {
            label: "vitest test computes total".into(),
            command: "npm".into(),
            args: [
                "exec".into(),
                "--".into(),
                "vitest".into(),
                "run".into(),
                VariableName::File.template_value(),
            ]
            .into(),
            cwd: Some(package_variable.template_value()),
            ..Default::default()
        };
        let language = Arc::new(
            Language::new(
                LanguageConfig {
                    name: "TypeScript".into(),
                    ..Default::default()
                },
                None,
            )
            .with_context_provider(Some(Arc::new(ContextProviderWithTasks::new(
                TaskTemplates(vec![template.clone()]),
            )))),
        );
        let range = buffer.update(cx, |buffer, cx| {
            buffer.set_language(Some(language), cx);
            text::Anchor::min_for_buffer(buffer.remote_id())
                ..text::Anchor::max_for_buffer(buffer.remote_id())
        });
        let context = |directory: &std::path::Path| {
            let path = directory.to_string_lossy().into_owned();
            TaskContext {
                cwd: Some(directory.to_path_buf()),
                task_variables: TaskVariables::from_iter([
                    (VariableName::WorktreeRoot, path.clone()),
                    (package_variable.clone(), path),
                    (
                        VariableName::File,
                        directory
                            .join("src/calc.test.ts")
                            .to_string_lossy()
                            .into_owned(),
                    ),
                ]),
                ..Default::default()
            }
        };
        let base_context = context(root);
        let linked_context = context(&linked);
        let base_run = template
            .resolve_task(&kind.to_id_base(), &base_context)
            .unwrap();
        let linked_run = template
            .resolve_task(&kind.to_id_base(), &linked_context)
            .unwrap();
        let inventory = cx.update(Inventory::new);
        inventory.update(cx, |inventory, _| {
            inventory.task_scheduled(kind.clone(), base_run.clone());
            inventory.task_scheduled(kind.clone(), linked_run.clone());
        });

        let contexts = Arc::new(TaskContexts {
            active_item_context: Some((
                Some(linked_id),
                Some(Location { buffer, range }),
                linked_context.clone(),
            )),
            active_worktree_context: Some((linked_id, linked_context)),
            other_worktree_contexts: vec![(base_id, base_context)],
            ..Default::default()
        });
        let (used, current) = inventory
            .update(cx, |inventory, cx| {
                inventory.used_and_current_resolved_tasks(contexts, cx)
            })
            .await;

        assert_eq!(used.len(), 2);
        for (recorded, expected_cwd) in [(base_run, root), (linked_run, linked.as_path())] {
            let (_, listed) = used
                .iter()
                .find(|(_, task)| task.id == recorded.id)
                .unwrap();
            assert_eq!(listed.resolved.cwd.as_deref(), Some(expected_cwd));
            assert_eq!(listed.resolved.args, recorded.resolved.args);
        }
        assert!(current.iter().all(|(source, _)| source != &kind));
    }

    #[gpui::test]
    fn test_rerun_history_prefers_latest_execution_for_the_same_task_id(
        cx: &mut gpui::TestAppContext,
    ) {
        cx.update(|cx| {
            let inventory = Inventory::new(cx);
            let initial = greeting_template()
                .resolve_task("oneshot", &context_with_greeting("vitest"))
                .unwrap();
            let id = initial.id.clone();
            let mut latest = initial.clone();
            latest.resolved.use_new_terminal = !initial.resolved.use_new_terminal;

            inventory.update(cx, |inventory, _| {
                inventory.task_scheduled(TaskSourceKind::UserInput, initial);
                inventory.task_scheduled(TaskSourceKind::UserInput, latest.clone());
                assert_eq!(inventory.last_scheduled_task(Some(&id)).unwrap().1, latest);
            });
        });
    }

    #[gpui::test]
    async fn test_same_named_vitest_debug_history_stays_bound_to_its_configuration(
        cx: &mut gpui::TestAppContext,
    ) {
        let worktree_id = WorktreeId::from_usize(1);
        let source = || {
            TaskSettingsLocation::Worktree(SettingsLocation {
                worktree_id,
                path: RelPath::from_unix_str(".zed").unwrap(),
            })
        };
        let config = |cwd: &str, profile: &str| DebugScenario {
            label: "Vitest".into(),
            adapter: "JavaScript".into(),
            build: None,
            config: serde_json::json!({
                "request": "launch",
                "runtimeExecutable": "node",
                "cwd": cwd,
                "env": { "VITEST_PROFILE": profile },
            }),
            tcp_connection: None,
        };
        let unit = config("/repo/packages/unit", "unit");
        let integration = config("/repo/packages/integration", "integration");
        let original_file = serde_json::to_string(&[&unit, &integration]).unwrap();
        let reordered_file = serde_json::to_string(&[&integration, &unit]).unwrap();
        let integration_only = serde_json::to_string(&[&integration]).unwrap();
        let inventory = cx.update(Inventory::new);
        let contexts = TaskContexts::default();
        inventory.update(cx, |inventory, _| {
            inventory
                .update_file_based_scenarios(source(), Some(&original_file))
                .unwrap();
            for scenario in [&unit, &integration, &unit] {
                inventory.scenario_scheduled(
                    scenario.clone(),
                    SharedTaskContext::default(),
                    Some(worktree_id),
                    None,
                );
            }
            inventory
                .update_file_based_scenarios(source(), Some(&reordered_file))
                .unwrap();
        });

        let list = |cx: &mut gpui::TestAppContext| {
            inventory.update(cx, |inventory, cx| {
                inventory.list_debug_scenarios(&contexts, vec![], vec![], false, cx)
            })
        };
        let (recent, _) = list(cx).await;
        assert_eq!(
            recent
                .iter()
                .map(|(scenario, _)| scenario)
                .collect::<Vec<_>>(),
            [&integration, &unit],
        );

        inventory.update(cx, |inventory, _| {
            inventory
                .update_file_based_scenarios(source(), Some(&integration_only))
                .unwrap();
            assert_eq!(inventory.last_scheduled_scenario().unwrap().0, integration);
        });
        let edited = config("/repo/packages/integration", "integration-next");
        let edited_file = serde_json::to_string(&[&edited]).unwrap();
        inventory.update(cx, |inventory, _| {
            inventory
                .update_file_based_scenarios(source(), Some(&edited_file))
                .unwrap();
        });
        let (recent, _) = list(cx).await;
        assert_eq!(recent.len(), 1);
        assert_eq!(recent[0].0, edited);
    }

    #[gpui::test]
    async fn test_run_and_debug_history_keep_context_for_same_named_generic_configurations(
        cx: &mut gpui::TestAppContext,
    ) {
        let worktree_id = WorktreeId::from_usize(1);
        let task_source = TaskSourceKind::Worktree {
            id: worktree_id,
            id_base: Cow::Borrowed("tasks"),
            directory_in_worktree: RelPath::empty_arc(),
        };
        let template = TaskTemplate {
            label: "Verify".into(),
            command: "node".into(),
            args: vec!["check.js".into()],
            ..Default::default()
        };
        let context = |cwd: &str, profile: &str| TaskContext {
            cwd: Some(PathBuf::from(cwd)),
            project_env: [("PROFILE".to_owned(), profile.to_owned())]
                .into_iter()
                .collect(),
            ..Default::default()
        };
        let a = context("/repo/a", "a");
        let b = context("/repo/b", "b");
        let run_a = template
            .resolve_task(&task_source.to_id_base(), &a)
            .unwrap();
        let run_b = template
            .resolve_task(&task_source.to_id_base(), &b)
            .unwrap();
        assert_ne!(run_a.id, run_b.id);
        let debug = DebugScenario {
            label: "Verify".into(),
            adapter: "JavaScript".into(),
            build: None,
            config: serde_json::json!({"request": "launch", "program": "check.js"}),
            tcp_connection: None,
        };

        let inventory = cx.update(Inventory::new);
        let (recent, _) = inventory
            .update(cx, |inventory, cx| {
                inventory.task_scheduled(task_source.clone(), run_a.clone());
                inventory.task_scheduled(task_source, run_b.clone());
                for ctx in [&a, &b] {
                    inventory.scenario_scheduled(
                        debug.clone(),
                        (*ctx).clone().into(),
                        Some(worktree_id),
                        None,
                    );
                }

                // The window-level and terminal-level relaunch resolve by this ID.
                let (_, selected) = inventory.last_scheduled_task(Some(&run_a.id)).unwrap();
                assert_eq!(selected.resolved.cwd, a.cwd);
                assert_eq!(selected.resolved.env["PROFILE"], "a");
                let (_, latest) = inventory.last_scheduled_task(None).unwrap();
                assert_eq!(latest.id, run_b.id);
                assert_eq!(latest.resolved.env["PROFILE"], "b");
                inventory.list_debug_scenarios(&TaskContexts::default(), vec![], vec![], false, cx)
            })
            .await;
        assert_eq!(recent.len(), 2);
        for ((scenario, stored), expected) in recent.iter().zip([a, b]) {
            assert_eq!(scenario, &debug);
            assert_eq!(stored.worktree_id, Some(worktree_id));
            assert_eq!(*stored.task_context, expected);
        }
    }

    #[gpui::test]
    async fn test_shared_debug_scenarios_follow_their_own_worktree(cx: &mut gpui::TestAppContext) {
        let main = WorktreeId::from_usize(1);
        let linked = WorktreeId::from_usize(2);
        let inventory = cx.update(Inventory::new);
        let worktree_context = |name: &str| TaskContext {
            cwd: Some(PathBuf::from("qa/worktrees").join(name)),
            ..TaskContext::default()
        };
        let contexts = TaskContexts {
            active_item_context: Some((Some(main), None, worktree_context("main/editor"))),
            active_worktree_context: Some((main, worktree_context("main"))),
            other_worktree_contexts: vec![(linked, worktree_context("linked"))],
            ..TaskContexts::default()
        };
        let config = r#"[{"label":"Vitest","adapter":"JavaScript","request":"launch"}]"#;
        let source = |id, directory: &'static str| {
            TaskSettingsLocation::Worktree(SettingsLocation {
                worktree_id: id,
                path: RelPath::from_unix_str(directory).unwrap(),
            })
        };
        inventory.update(cx, |inventory, _| {
            inventory
                .update_file_based_scenarios(source(main, ".zed"), Some(config))
                .unwrap();
            inventory
                .update_file_based_scenarios(source(linked, ".vscode"), Some(config))
                .unwrap();
        });
        let (_, scenarios) = inventory
            .update(cx, |inventory, cx| {
                inventory.list_debug_scenarios(&contexts, Vec::new(), Vec::new(), false, cx)
            })
            .await;
        assert_eq!(scenarios.len(), 2);
        assert_eq!(
            contexts
                .debug_scenario_context(Some(linked))
                .unwrap()
                .task_context
                .cwd,
            worktree_context("linked").cwd
        );
        assert!(
            contexts
                .debug_scenario_context(Some(WorktreeId::from_usize(3)))
                .is_none()
        );

        inventory.update(cx, |inventory, _| {
            for (kind, scenario) in scenarios {
                let TaskSourceKind::Worktree { id, .. } = kind else {
                    panic!("expected a worktree scenario");
                };
                let context = contexts.debug_scenario_context(Some(id)).unwrap();
                inventory.scenario_scheduled(scenario, context.task_context, Some(id), None);
            }
            assert_eq!(inventory.last_scheduled_scenarios.len(), 2);
            assert_eq!(
                inventory.last_scheduled_scenario().unwrap().1.worktree_id,
                Some(linked)
            );
            inventory
                .update_file_based_scenarios(source(main, ".zed"), None)
                .unwrap();
            assert_eq!(inventory.last_scheduled_scenarios.len(), 1);
            assert_eq!(
                inventory.last_scheduled_scenario().unwrap().1.worktree_id,
                Some(linked)
            );
        });
    }
}
