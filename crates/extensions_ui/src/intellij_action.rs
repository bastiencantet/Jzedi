use anyhow::{Context as _, Result, ensure};
use editor::{Editor, actions::*};
use futures::{
    StreamExt,
    channel::{mpsc, oneshot},
};
use gpui::*;
use multi_buffer::MultiBufferOffset;
use picker::{Picker, PickerDelegate};
use potpourri::bridge::NativeAction;
use potpourri::bridge::windows::WindowDependencies;
use potpourri::bridge::{
    ActionAnswer, ActionPrompt, FilePrompt, FileSelection, MAX_TEXT, Panel, Plugin, Row, Snapshot,
};
use project::trusted_worktrees::TrustedWorktrees;
use std::{path::PathBuf, sync::Arc};
use ui::{Divider, ListItem, prelude::*};
use workspace::{ModalView, Workspace};

pub(super) fn editor_snapshot(
    snapshot: &language::BufferSnapshot,
    parsed: bool,
    project_name: &str,
    name: &str,
    local_path: Option<&std::path::Path>,
    text: &str,
    selections: Vec<(usize, usize)>,
    primary: usize,
) -> Result<Snapshot> {
    let offset = |byte| snapshot.offset_to_offset_utf16(byte).0;
    let ranges = selections
        .into_iter()
        .map(|(anchor, head)| (offset(anchor), offset(head)))
        .collect::<Vec<_>>();
    let mut input = Snapshot::with_editor(project_name, name, local_path, text, &ranges, primary)?;
    if let Some(layer) = snapshot.syntax_layers().next().filter(|_| parsed) {
        let yaml = name.rsplit_once('.').is_some_and(|(_, extension)| {
            extension.eq_ignore_ascii_case("yaml") || extension.eq_ignore_ascii_case("yml")
        });
        let mut cursor = layer.node().walk();
        let mut parents = vec![0];
        if cursor.goto_first_child() {
            'nodes: loop {
                let node = cursor.node();
                ensure!(
                    node.end_byte() <= snapshot.len(),
                    "Syntax tree is out of date"
                );
                let parent = *parents.last().context("Missing syntax parent")?;
                let kind = if yaml && node.is_missing() {
                    std::borrow::Cow::Owned(format!("MISSING: {}", node.kind()))
                } else {
                    std::borrow::Cow::Borrowed(node.kind())
                };
                let id = input.push(
                    parent,
                    offset(node.start_byte()),
                    offset(node.end_byte()),
                    &kind,
                )?;
                if cursor.goto_first_child() {
                    parents.push(id);
                    continue;
                }
                while !cursor.goto_next_sibling() {
                    if !cursor.goto_parent() || parents.len() == 1 {
                        break 'nodes;
                    }
                    parents.pop();
                }
            }
        }
    }
    Ok(input)
}

pub(super) fn file_selection_roots(workspace: &Workspace, cx: &App) -> Result<Vec<PathBuf>> {
    let project = workspace.project().read(cx);
    ensure!(
        project.is_local()
            && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx),
        "File selection requires a trusted local project"
    );
    let roots = project
        .visible_worktrees(cx)
        .map(|worktree| worktree.read(cx).abs_path().to_path_buf())
        .collect::<Vec<_>>();
    ensure!(
        !roots.is_empty(),
        "File selection requires an open worktree"
    );
    Ok(roots)
}

pub(super) fn approve_file_selection(
    roots: Vec<PathBuf>,
    paths: Vec<PathBuf>,
    files: bool,
    directories: bool,
    multiple: bool,
) -> Result<(Vec<PathBuf>, Vec<PathBuf>)> {
    ensure!(
        !paths.is_empty() && paths.len() <= if multiple { 32 } else { 1 },
        "The plugin chooser received an invalid number of paths"
    );
    let roots = roots
        .into_iter()
        .map(std::fs::canonicalize)
        .collect::<std::io::Result<Vec<_>>>()?;
    let mut approved_roots = Vec::new();
    let paths = paths
        .into_iter()
        .map(|path| {
            ensure!(path.is_absolute(), "The file selection must be absolute");
            let path = path.canonicalize()?;
            let root = roots
                .iter()
                .filter(|root| path.starts_with(root))
                .max_by_key(|root| root.components().count())
                .context("Choose a file or folder in the trusted project")?;
            if !approved_roots.contains(root) {
                approved_roots.push(root.clone());
            }
            ensure!(
                (files && path.is_file()) || (directories && path.is_dir()),
                "The selected path is not a supported file or folder"
            );
            Ok(path)
        })
        .collect::<Result<Vec<_>>>()?;
    Ok((paths, approved_roots))
}

async fn pick_action_choice(
    title: &str,
    labels: &[String],
    cx: &mut AsyncWindowContext,
) -> Option<usize> {
    const PAGE_SIZE: usize = 4;
    let mut start = 0;
    while start < labels.len() {
        let end = (start + PAGE_SIZE).min(labels.len());
        let mut choices = vec![PromptButton::cancel("Cancel")];
        choices.extend(
            labels[start..end].iter().enumerate().map(|(i, label)| {
                PromptButton::explicit_choice(format!("{}. {}", start + i + 1, label))
            }),
        );
        let previous = (start > 0).then_some(choices.len());
        if previous.is_some() {
            choices.push(PromptButton::explicit_choice("Previous choices"));
        }
        let next = (end < labels.len()).then_some(choices.len());
        if next.is_some() {
            choices.push(PromptButton::explicit_choice("More choices"));
        }

        let answer = cx.prompt(PromptLevel::Info, title, None, &choices).await.ok()?;
        if Some(answer) == previous {
            start -= PAGE_SIZE;
        } else if Some(answer) == next {
            start = end;
        } else {
            return answer.checked_sub(1)
                .filter(|index| *index < end - start)
                .map(|index| start + index);
        }
    }
    None
}

async fn pick_action_files(
    prompt: FilePrompt,
    roots: Vec<PathBuf>,
    cx: &mut AsyncWindowContext,
) -> Result<Option<FileSelection>> {
    let Some(paths) = cx
        .update(|_, cx| {
            cx.prompt_for_paths(PathPromptOptions {
                files: prompt.files,
                directories: prompt.directories,
                multiple: prompt.multiple,
                prompt: Some(prompt.title.into()),
            })
        })?
        .await??
    else {
        return Ok(None);
    };
    let (files, directories, multiple) = (prompt.files, prompt.directories, prompt.multiple);
    let (paths, roots) = cx
        .background_spawn(async move {
            approve_file_selection(roots, paths, files, directories, multiple)
        })
        .await?;
    let mut options = Vec::with_capacity(prompt.options.len());
    for option in prompt.options {
        let detail = if option.checked {
            "Initial setting: enabled"
        } else {
            "Initial setting: disabled"
        };
        let choice = cx
            .prompt(
                PromptLevel::Info,
                &option.label,
                Some(detail),
                &["Cancel", "Enable", "Disable"],
            )
            .await?;
        match choice {
            1 => options.push(true),
            2 => options.push(false),
            _ => return Ok(None),
        }
    }
    Ok(Some(FileSelection {
        paths,
        options,
        roots,
    }))
}

pub fn run(
    workspace: &mut Workspace,
    external: bool,
    installed: Option<(std::path::PathBuf, bool)>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    run_selected(workspace, external, installed, None, window, cx)
}
fn selected_action_index<'a>(
    mut candidates: impl Iterator<Item = (usize, &'a str, &'a str)>,
    id: &str,
    class: &str,
) -> Option<usize> {
    candidates.find_map(|(index, candidate_id, candidate_class)| {
        (candidate_id == id && candidate_class == class).then_some(index)
    })
}

pub(super) fn run_selected(
    workspace: &mut Workspace,
    external: bool,
    installed: Option<(std::path::PathBuf, bool)>,
    selected: Option<(String, String)>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    let Some(editor) = workspace.active_item_as::<Editor>(cx) else {
        drop(window.prompt(
            PromptLevel::Info,
            "Open a source file first",
            None,
            &["OK"],
            cx,
        ));
        return;
    };
    let target = editor.clone();
    let editor = editor.read(cx);
    let Some(buffer) = editor.buffer().read(cx).as_singleton() else {
        drop(window.prompt(
            PromptLevel::Info,
            "Open a single source file outside the diff viewer",
            None,
            &["OK"],
            cx,
        ));
        return;
    };
    let title = editor.title(cx).into_owned();
    let local_path = buffer
        .read(cx)
        .file()
        .and_then(|f| f.as_local())
        .map(|file| file.abs_path(cx));
    let origin = crate::tool_window::PluginOrigin::capture(workspace, cx).with_editor(
        target.entity_id(),
        buffer.entity_id(),
        local_path.clone(),
    );
    let workspace = cx.weak_entity();
    let native_only = installed.as_ref().is_some_and(|(_, native)| *native);
    let picker = (external && installed.is_none()).then(|| {
        cx.prompt_for_paths(PathPromptOptions {
            files: true,
            directories: false,
            multiple: false,
            prompt: Some("Select Plugin ZIP or JAR".into()),
        })
    });
    window
        .spawn(cx, async move |cx| {
            let result: Result<()> = async {
                let path = if let Some(picker) = picker {
                    let Some(path) = picker.await??.and_then(|mut paths| paths.pop()) else { return Ok(()) };
                    Some(path)
                } else {
                    installed.map(|(path, _)| path)
                };
                let guard_archive = path.clone();
                if let Some(archive) = &guard_archive {
                    ensure!(crate::plugin_store::archive_is_enabled(archive), "The Marketplace plugin is disabled or unavailable");
                }
                let location = path.as_ref().map(|path| path.display().to_string());
                let (plan, unavailable_optional) = if let Some(path) = path.filter(|_| !native_only) {
                    let (snapshot, manifest, candidates, optional) = cx.background_spawn(async move {
                        use std::io::Read;
                        const MAX_ARCHIVE_BYTES: u64 = 128 * 1024 * 1024;
                        let file = std::fs::File::open(path)?;
                        ensure!(file.metadata()?.is_file(), "Select a plugin ZIP or JAR");
                        let mut snapshot = tempfile::NamedTempFile::new()?;
                        let size = std::io::copy(&mut file.take(MAX_ARCHIVE_BYTES + 1), &mut snapshot)?;
                        ensure!(size <= MAX_ARCHIVE_BYTES, "Plugin archive exceeds 128 MiB");
                        let manifest = (size <= potpourri::contributions::MAX_ARCHIVE_BYTES)
                            .then(|| potpourri::contributions::inspect(snapshot.path())).transpose()?;
                        let candidates = if manifest.is_some() { crate::plugin_store::window_dependency_candidates() } else { Vec::new() };
                        let optional = manifest.as_ref().map_or_else(Default::default,
                            |manifest| crate::plugin_store::OptionalDependencies::for_plugin(manifest, &candidates));
                        Ok::<_, anyhow::Error>((snapshot, manifest, candidates, optional))
                    }).await?;
                    let unavailable = optional.unavailable.clone();
                    let Some(optional) = crate::plugin_store::choose_optional_dependencies(optional, cx).await? else {
                        return Ok(());
                    };
                    let plan = cx.background_spawn(async move {
                        let dependencies = match manifest {
                            Some(manifest) => WindowDependencies::resolve_with_optional(&manifest, candidates, &optional)?,
                            None => WindowDependencies::default(),
                        };
                        Plugin::plan_actions(Some(snapshot.path()), dependencies)
                    }).await?;
                    (plan, unavailable)
                } else {
                    let archive = guard_archive.clone();
                    let plan = cx.background_spawn(async move {
                        Plugin::plan_actions(archive.as_deref(), WindowDependencies::default())
                    }).await?;
                    (plan, Vec::new())
                };
                let plugin = plan.plugin();
                let dependencies = plan.dependencies();
                let dependency_paths = dependencies.paths().map(|path| path.to_owned()).collect::<Vec<_>>();
                let missing_dependencies = dependencies.unmatched_requirements();
                let check_enabled = || -> Result<()> {
                    for archive in guard_archive.iter().chain(&dependency_paths) {
                        ensure!(crate::plugin_store::archive_is_enabled(archive), "The Marketplace archive {} is disabled or unavailable", archive.display());
                    }
                    Ok(())
                };
                check_enabled()?;
                let mut index = 0;
                let mut writable = false;
                let requires_trust = location.is_some();
                if let Some(location) = location {
                    if let Some((id, class)) = selected {
                        let candidates = plugin.actions.iter().enumerate().filter_map(|(index, class)| {
                            let (id, _) = plugin.action_metadata(index)?;
                            Some((index, id, class.as_str()))
                        });
                        index = selected_action_index(candidates, &id, &class)
                            .context("This plugin action is no longer available")?;
                    }else{
                    let (send, receive) = oneshot::channel();
                    let choices = plugin.labels.iter().zip(&plugin.native).enumerate().filter(|(_, (_, kind))| !native_only || kind.is_some()).map(|(i, (name, kind))| (i, (name.clone(), kind.is_some())));
                    let (indices, entries): (Vec<_>, Vec<_>) = choices.unzip();
                    ensure!(
                        !entries.is_empty(),
                        if native_only { "No native action candidates found" }
                        else { "No action candidates for the selected dependencies" }
                    );
                    workspace.update_in(cx, |workspace, window, cx| {
                        workspace.toggle_modal(window, cx, move |window, cx| {
                            Picker::uniform_list(
                                ActionPicker {
                                    matches: (0..entries.len()).collect(),
                                    entries,
                                    selected: 0,
                                    send: Some(send),
                                },
                                window,
                                cx,
                            )
                        });
                    })?;
                    let Ok(choice) = receive.await else { return Ok(()) };
                    index = *indices.get(choice).context("Invalid action selection")?;
                    }
                    if let Some(kind) = plugin.native.get(index).copied().flatten() {
                        return workspace.update_in(cx, |workspace, window, cx| {
                            check_enabled()?;
                            ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                            ensure!(!target.read(cx).read_only(cx), "This file is read-only");
                            target.update(cx, |editor, cx| apply_native(kind, editor, window, cx));
                            Ok(())
                        })?;
                    }
                    ensure!(!native_only, "Only native actions can run from this package");
                    origin.check(&workspace, cx)?;
                    check_enabled()?;
                    let class = plugin.actions.get(index).context("No action selected")?;
                    let mut dependency_notice: String = dependency_paths.iter().map(|path| format!("\nAdditional Java archive: {path:?}")).collect();
                    for module in dependencies.platform_modules() {
                        dependency_notice.push_str(&format!("\nPlatform library: {module}"));
                    }
                    for (label, unavailable) in [
                        ("Selected dependencies without an installed archive provider", missing_dependencies),
                        ("Optional dependencies without an installed or catalog provider", unavailable_optional.as_slice()),
                    ] {
                        if unavailable.is_empty() {
                            continue;
                        }
                        let displayed = unavailable.len().min(12);
                        dependency_notice.push_str(&format!("\n{label}: {}", unavailable[..displayed].join(", ")));
                        if unavailable.len() > displayed {
                            dependency_notice.push_str(&format!(" (+{} more)", unavailable.len() - displayed));
                        }
                    }
                    let detail = format!("{location}\n{class}{dependency_notice}\n\nThis runs unsandboxed Java code with your account permissions in either mode. It receives a copy of {title}, including unsaved edits, local path, project name and selections. Apply Edits allows one undoable change to the active editor. Only run plugins you trust.");
                    let can_edit = workspace.update_in(cx, |_, _, cx| !target.read(cx).read_only(cx))?;
                    let choices: &[&str] = if can_edit { &["Cancel", "Run Read-Only", "Run and Apply Edits"] } else { &["Cancel", "Run Read-Only"] };
                    match cx.prompt(PromptLevel::Warning, "Run this Java action once?", Some(&detail), choices).await? {
                        1 => (),
                        2 if can_edit => writable = true,
                        _ => return Ok(()),
                    }
                    origin.check(&workspace, cx)?;
                    let archives = guard_archive.iter().chain(&dependency_paths).cloned().collect::<Vec<_>>();
                    if !crate::tool_window::prepare_platform_modules(dependencies, &workspace, &origin, &archives, cx).await? {
                        return Ok(());
                    }
                }
                check_enabled()?;
                let plugin = cx.background_spawn(async move { plan.stage() }).await?;
                if requires_trust {
                    origin.check(&workspace, cx)?;
                }
                // Resolve positions and document from the same buffer after the picker and consent dialog.
                let (snapshot, parsed, project_name, selections, primary) = workspace.update_in(cx, |workspace, _, cx| {
                    ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                    let display = target.update(cx, |editor, cx| editor.display_snapshot(cx));
                    let editor = target.read(cx);
                    ensure!(editor.buffer().read(cx).as_singleton().as_ref() == Some(&buffer), "The active buffer changed");
                    let project = workspace.project().read(cx);
                    if requires_trust {
                        ensure!(project.is_local() && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx), "Java execution is disabled in restricted or remote projects");
                    }
                    ensure!(!writable || !editor.read_only(cx), "This file is read-only");
                    let buffer = buffer.read(cx);
                    let file = buffer.file();
                    ensure!(file.and_then(|f| f.as_local()).map(|f| f.abs_path(cx)) == local_path, "The active file path changed");
                    let name = file.and_then(|f| project.worktree_for_id(f.worktree_id(cx), cx))
                        .map(|tree| tree.read(cx).root_name().as_unix_str().to_owned())
                        .unwrap_or_else(|| project.worktree_root_names(cx).next().unwrap_or("Untitled").to_owned());
                    let newest = editor.selections.newest::<multi_buffer::MultiBufferOffset>(&display);
                    let all = editor.selections.all::<multi_buffer::MultiBufferOffset>(&display);
                    let primary = all.iter().position(|s| s.id == newest.id).context("Primary selection unavailable")?;
                    let selections = all.iter().map(|s| (s.tail().0, s.head().0)).collect::<Vec<_>>();
                    let parsed = *buffer.parse_status().borrow() == language::ParseStatus::Idle;
                    Ok::<_, anyhow::Error>((buffer.snapshot(), parsed, name, selections, primary))
                })??;
                ensure!(snapshot.len() <= MAX_TEXT, "Java actions support files up to 1 MiB");
                check_enabled()?;
                let version = snapshot.version().clone();
                let expected_path = local_path.clone();
                let expected_selections = selections.clone();
                let (prompt_tx, mut prompt_rx) = mpsc::unbounded::<(ActionPrompt, std::sync::mpsc::Sender<ActionAnswer>)>();
                let processing = cx
                    .background_spawn(async move {
                        let name = local_path.as_deref().and_then(|p| p.file_name()).and_then(|n| n.to_str()).unwrap_or(&title);
                        let text = snapshot.text();
                        let input = editor_snapshot(&snapshot, parsed, &project_name, name, local_path.as_deref(), &text, selections, primary)?;
                        let result = plugin.execute_with_prompts(index, input, writable, |prompt| {
                            let (answer, response) = std::sync::mpsc::channel();
                            prompt_tx.unbounded_send((prompt.clone(), answer))
                                .map_err(|_| anyhow::anyhow!("Plugin dialog closed"))?;
                            response.recv_timeout(std::time::Duration::from_secs(120))
                                .context("Plugin dialog expired or closed")
                        })?;
                        let pending = result.edit.map(|mut edit| {
                            let changes = language::text_diff(&text, &edit.text);
                            // Zed assigns the newest selection ID to the last range.
                            let newest = edit.selections.remove(edit.primary);
                            edit.selections.push(newest);
                            (changes, edit.selections)
                        });
                        Ok::<_, anyhow::Error>((result.panel, pending))
                    });
                let mut choice_roots = None;
                while let Some((prompt, answer)) = prompt_rx.next().await {
                    if requires_trust {
                        origin.check(&workspace, cx)?;
                    }
                    let response = match prompt {
                        ActionPrompt::Confirm(preview) => {
                            let choice = cx.prompt(PromptLevel::Info, "Use these plugin settings?", Some(&preview),
                                &["Cancel", "Use Shown Settings"]).await?;
                            let approve = choice == 1 && check_enabled().is_ok()
                                && (!requires_trust || origin.check(&workspace, cx).is_ok());
                            ActionAnswer::Confirm(approve)
                        }
                        ActionPrompt::Choice(prompt) => {
                            let index = pick_action_choice(&prompt.title, &prompt.options, cx).await;
                            let current_target = workspace.update_in(cx, |workspace, _, cx| {
                                workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target)
                                    && choice_roots.as_ref().is_none_or(|approved| {
                                        file_selection_roots(workspace, cx)
                                            .is_ok_and(|current| &current == approved)
                                    })
                            })?;
                            let index = index.filter(|_| current_target && check_enabled().is_ok()
                                && (!requires_trust || origin.check(&workspace, cx).is_ok()));
                            ActionAnswer::Choice { ticket: prompt.ticket, index }
                        }
                        ActionPrompt::Files(prompt) => {
                            check_enabled()?;
                            let roots = workspace.update_in(cx, |workspace, _, cx| {
                                ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target),
                                    "The active editor changed");
                                file_selection_roots(workspace, cx)
                            })??;
                            let kind = (prompt.files, prompt.directories, prompt.multiple);
                            let selected = pick_action_files(prompt, roots.clone(), cx).await?;
                            if let Some(selected) = &selected {
                                origin.check(&workspace, cx)?;
                                check_enabled()?;
                                let current = workspace.update_in(cx, |workspace, _, cx| {
                                    ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target),
                                        "The active editor changed");
                                    file_selection_roots(workspace, cx)
                                })??;
                                ensure!(current == roots, "The project changed while selecting files");
                                let paths = selected.paths.clone();
                                let (files, directories, multiple) = kind;
                                let (paths, approved_roots) = cx.background_spawn(async move {
                                    approve_file_selection(current, paths, files, directories, multiple)
                                }).await?;
                                ensure!(paths == selected.paths && approved_roots == selected.roots,
                                    "The authorized file selection changed");
                                origin.check(&workspace, cx)?;
                                check_enabled()?;
                                ensure!(workspace.update_in(cx, |workspace, _, cx| file_selection_roots(workspace, cx))?? == roots,
                                    "The project changed while validating file selection");
                                choice_roots = Some(roots);
                            }
                            ActionAnswer::Files(selected)
                        }
                    };
                    answer.send(response).map_err(|_| anyhow::anyhow!("Plugin dialog has expired"))?;
                }
                let (panel, pending) = processing.await?;
                if requires_trust {
                    origin.check(&workspace, cx)?;
                }
                workspace.update_in(cx, |workspace, window, cx| {
                    check_enabled()?;
                    if let Some((changes, ranges)) = pending {
                        let project = workspace.project().read(cx);
                        ensure!(project.is_local() && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx), "Project trust changed");
                        ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                        target.update(cx, |editor, cx| {
                            ensure!(!editor.read_only(cx), "This file is read-only");
                            ensure!(editor.buffer().read(cx).as_singleton().as_ref() == Some(&buffer), "The active buffer changed");
                            let source = buffer.read(cx);
                            ensure!(source.file().and_then(|f| f.as_local()).map(|f| f.abs_path(cx)) == expected_path, "The active file path changed");
                            ensure!(!source.version().changed_since(&version), "Document changed while the plugin was running. Edits discarded.");
                            let display = editor.display_snapshot(cx);
                            let newest = editor.selections.newest::<MultiBufferOffset>(&display);
                            let all = editor.selections.all::<MultiBufferOffset>(&display);
                            ensure!(all.get(primary).is_some_and(|s| s.id == newest.id) && all.iter().map(|s| (s.tail().0, s.head().0)).eq(expected_selections), "Selection changed while the plugin was running. Edits discarded.");
                            let select = |editor: &mut Editor, window: &mut Window, cx: &mut Context<Editor>| {
                                editor.change_selections(Default::default(), window, cx, |selections| {
                                    selections.select_ranges(ranges.into_iter().map(|(a,h)| MultiBufferOffset(a)..MultiBufferOffset(h)));
                                });
                            };
                            if changes.is_empty() {
                                select(editor, window, cx);
                            } else {
                                editor.finalize_last_transaction(cx);
                                editor.transact(window, cx, |editor, window, cx| {
                                    editor.edit(changes.into_iter().map(|(r,t)| (MultiBufferOffset(r.start)..MultiBufferOffset(r.end), t)), cx);
                                    select(editor, window, cx);
                                });
                                editor.finalize_last_transaction(cx);
                            }
                            Ok::<_, anyhow::Error>(())
                        })?;
                    }
                    if let Some(panel) = panel {
                        workspace.toggle_modal(window, cx, move |_, cx| ActionPanel { panel, focus: cx.focus_handle() });
                    }
                    Ok::<_, anyhow::Error>(())
                })??;
                Ok(())
            }
            .await;
            if let Err(error) = result {
                drop(cx.prompt(PromptLevel::Warning, "IntelliJ action unavailable", Some(&format!("{error:#}")), &["OK"]));
            }
        })
        .detach();
}

struct ActionPanel {
    panel: Panel,
    focus: FocusHandle,
}

impl ModalView for ActionPanel {}
impl EventEmitter<DismissEvent> for ActionPanel {}
impl Focusable for ActionPanel {
    fn focus_handle(&self, _: &App) -> FocusHandle {
        self.focus.clone()
    }
}

impl Render for ActionPanel {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let width = (window.viewport_size().width - px(32.)).min(px(680.));
        v_flex()
            .track_focus(&self.focus)
            .on_action(cx.listener(|_, _: &menu::Cancel, _, cx| cx.emit(DismissEvent)))
            .on_mouse_down_out(cx.listener(|_, _, _, cx| cx.emit(DismissEvent)))
            .w(width)
            .elevation_3(cx)
            .rounded_lg()
            .overflow_hidden()
            .child(
                h_flex()
                    .p_3()
                    .justify_between()
                    .child(Headline::new(self.panel.title.clone()).size(HeadlineSize::Small))
                    .child(
                        IconButton::new("dismiss-intellij-result", IconName::Close)
                            .on_click(cx.listener(|_, _, _, cx| cx.emit(DismissEvent))),
                    ),
            )
            .child(Divider::horizontal())
            .child(
                v_flex()
                    .id("intellij-result")
                    .max_h(window.viewport_size().height * 0.52)
                    .overflow_y_scroll()
                    .p_2()
                    .gap_1()
                    .children(self.panel.rows.iter().enumerate().map(|(index, row)| {
                        match row {
                            Row::Separator => Divider::horizontal().into_any_element(),
                            Row::Label(text) => div()
                                .px_2()
                                .py_1()
                                .child(Label::new(text.clone()).color(Color::Muted))
                                .into_any_element(),
                            Row::Item(text) => h_flex()
                                .w_full()
                                .rounded_md()
                                .px_2()
                                .py_1()
                                .when(index % 2 == 1, |el| {
                                    el.bg(cx.theme().colors().element_background)
                                })
                                .child(Label::new(text.clone()).truncate())
                                .into_any_element(),
                        }
                    })),
            )
            .child(Divider::horizontal())
            .child(
                h_flex().px_3().py_2().child(
                    Label::new("IntelliJ bridge  ·  Java process stopped")
                        .size(LabelSize::Small)
                        .color(Color::Muted),
                ),
            )
    }
}

fn apply_native(
    kind: NativeAction,
    editor: &mut Editor,
    window: &mut Window,
    cx: &mut Context<Editor>,
) {
    match kind {
        NativeAction::Upper => editor.convert_to_upper_case(&ConvertToUpperCase, window, cx),
        NativeAction::Lower => editor.convert_to_lower_case(&ConvertToLowerCase, window, cx),
        NativeAction::Invert => editor.convert_to_opposite_case(&ConvertToOppositeCase, window, cx),
        NativeAction::Snake => editor.convert_to_snake_case(&ConvertToSnakeCase, window, cx),
        NativeAction::Kebab => editor.convert_to_kebab_case(&ConvertToKebabCase, window, cx),
        NativeAction::Pascal => {
            editor.convert_to_upper_camel_case(&ConvertToUpperCamelCase, window, cx)
        }
        NativeAction::Camel => {
            editor.convert_to_lower_camel_case(&ConvertToLowerCamelCase, window, cx)
        }
        NativeAction::ReverseLines => editor.reverse_lines(&ReverseLines, window, cx),
        NativeAction::UniqueLines => {
            editor.unique_lines_case_sensitive(&UniqueLinesCaseSensitive, window, cx)
        }
    }
}

struct ActionPicker {
    entries: Vec<(String, bool)>,
    matches: Vec<usize>,
    selected: usize,
    send: Option<oneshot::Sender<usize>>,
}

impl PickerDelegate for ActionPicker {
    type ListItem = ListItem;
    fn name() -> &'static str {
        "intellij-actions"
    }
    fn placeholder_text(&self, _: &mut Window, _: &mut App) -> Arc<str> {
        "Search IntelliJ actions…".into()
    }
    fn match_count(&self) -> usize {
        self.matches.len()
    }
    fn selected_index(&self) -> usize {
        self.selected
    }
    fn set_selected_index(&mut self, ix: usize, _: &mut Window, _: &mut Context<Picker<Self>>) {
        self.selected = ix;
    }
    fn update_matches(
        &mut self,
        query: String,
        _: &mut Window,
        _: &mut Context<Picker<Self>>,
    ) -> Task<()> {
        let query = query.to_lowercase();
        self.matches = self
            .entries
            .iter()
            .enumerate()
            .filter(|(_, (name, native))| {
                let text = format!(
                    "{} {}",
                    name.to_lowercase(),
                    if *native {
                        "native"
                    } else {
                        "java experimental"
                    }
                );
                query.split_whitespace().all(|word| text.contains(word))
            })
            .map(|(index, _)| index)
            .collect();
        self.selected = 0;
        Task::ready(())
    }
    fn confirm(&mut self, _: bool, _: &mut Window, cx: &mut Context<Picker<Self>>) {
        let Some(&index) = self.matches.get(self.selected) else {
            return;
        };
        if let Some(send) = self.send.take() {
            send.send(index).ok();
        }
        cx.emit(DismissEvent);
    }
    fn dismissed(&mut self, _: &mut Window, _: &mut Context<Picker<Self>>) {
        self.send.take();
    }
    fn render_match(
        &self,
        ix: usize,
        selected: bool,
        _: &mut Window,
        _: &mut Context<Picker<Self>>,
    ) -> Option<ListItem> {
        let index = *self.matches.get(ix)?;
        let (name, native) = self.entries.get(index)?;
        Some(
            ListItem::new(("intellij-action", index))
                .inset(true)
                .toggle_state(selected)
                .child(
                    h_flex()
                        .w_full()
                        .justify_between()
                        .gap_2()
                        .child(Label::new(name.clone()).truncate())
                        .child(
                            Label::new(if *native {
                                "Native"
                            } else {
                                "Java · Experimental"
                            })
                            .size(LabelSize::Small)
                            .color(if *native {
                                Color::Success
                            } else {
                                Color::Muted
                            }),
                        ),
                ),
        )
    }
}

#[cfg(test)]
mod action_file_selection_tests {
    use super::approve_file_selection;
    use anyhow::Result;

    #[test]
    fn selected_action_uses_both_the_id_and_the_implementation() {
        let entries = [
            (0, "plugin.first", "demo.Shared"),
            (3, "plugin.second", "demo.Shared"),
            (4, "plugin.other", "demo.Other"),
        ];
        let locate = |id, class| super::selected_action_index(entries.into_iter(), id, class);
        assert_eq!(locate("plugin.second", "demo.Shared"), Some(3));
        assert_eq!(locate("plugin.first", "demo.Shared"), Some(0));
        assert_eq!(locate("plugin.second", "demo.Other"), None);
        assert_eq!(locate("plugin.missing", "demo.Shared"), None);
    }

    #[test]
    fn chooser_returns_only_the_requested_kind_inside_the_project() -> Result<()> {
        let disposable = tempfile::tempdir()?;
        let root = disposable.path().join("project");
        std::fs::create_dir(&root)?;
        let inside = root.join("profile.log");
        let outside = disposable.path().join("other.log");
        std::fs::write(&inside, "")?;
        std::fs::write(&outside, "")?;
        assert_eq!(
            approve_file_selection(vec![root.clone()], vec![inside.clone()], true, false, false)?,
            (vec![inside.canonicalize()?], vec![root.canonicalize()?])
        );
        let nested = root.join("nested");
        std::fs::create_dir(&nested)?;
        let nested_file = nested.join("profile.log");
        std::fs::write(&nested_file, "")?;
        assert_eq!(
            approve_file_selection(
                vec![
                    root.clone(),
                    nested.clone(),
                    disposable.path().to_path_buf()
                ],
                vec![nested_file.clone()],
                true,
                false,
                false
            )?,
            (
                vec![nested_file.canonicalize()?],
                vec![nested.canonicalize()?]
            )
        );
        assert!(
            approve_file_selection(
                vec![root.clone()],
                vec![outside.clone()],
                true,
                false,
                false
            )
            .is_err()
        );
        assert!(
            approve_file_selection(vec![root.clone()], vec![root.clone()], true, false, false)
                .is_err()
        );
        assert!(
            approve_file_selection(
                vec![root.clone()],
                vec![inside.clone(), inside],
                true,
                false,
                false
            )
            .is_err()
        );
        let peer = disposable.path().join("peer");
        let unused = disposable.path().join("unused");
        std::fs::create_dir(&peer)?;
        std::fs::create_dir(&unused)?;
        let peer_file = peer.join("profile.log");
        std::fs::write(&peer_file, "")?;
        let root_file = root.join("profile.log");
        let worktrees = vec![unused, peer.clone(), root.clone(), nested.clone()];
        let selected = vec![nested_file.clone(), peer_file.clone(), root_file.clone()];
        let (paths, grants) =
            approve_file_selection(worktrees.clone(), selected.clone(), true, false, true)?;
        assert_eq!(
            paths,
            [
                nested_file.canonicalize()?,
                peer_file.canonicalize()?,
                root_file.canonicalize()?
            ]
        );
        assert_eq!(
            grants,
            [
                nested.canonicalize()?,
                peer.canonicalize()?,
                root.canonicalize()?
            ]
        );
        let (_, new_grants) = approve_file_selection(
            worktrees
                .into_iter()
                .filter(|worktree| worktree != &nested)
                .collect(),
            selected,
            true,
            false,
            true,
        )?;
        assert_ne!(grants, new_grants);
        #[cfg(unix)]
        {
            let link = root.join("outside.log");
            std::os::unix::fs::symlink(outside, &link)?;
            assert!(approve_file_selection(vec![root], vec![link], true, false, false).is_err());
        }
        Ok(())
    }
}
