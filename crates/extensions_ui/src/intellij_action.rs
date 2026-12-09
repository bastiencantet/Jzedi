use anyhow::{Context as _, Result, ensure};
use editor::{Editor, actions::*};
use futures::channel::oneshot;
use gpui::*;
use picker::{Picker, PickerDelegate};
use potpourri::bridge::NativeAction;
use potpourri::bridge::{MAX_TEXT, Panel, Plugin, Row, Snapshot};
use project::trusted_worktrees::TrustedWorktrees;
use std::sync::Arc;
use ui::{Divider, ListItem, prelude::*};
use workspace::{ModalView, Workspace};

pub fn run(
    workspace: &mut Workspace,
    external: bool,
    installed: Option<(std::path::PathBuf, bool)>,
    window: &mut Window,
    cx: &mut Context<Workspace>,
) {
    run_selected(workspace, external, installed, None, window, cx)
}
pub(super) fn run_selected(
    workspace: &mut Workspace,
    external: bool,
    installed: Option<(std::path::PathBuf, bool)>,
    selected: Option<String>,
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
                let location = path.as_ref().map(|p| p.display().to_string());
                let plugin = cx.background_spawn(async move { Plugin::load(path.as_deref()) }).await?;
                let mut index = 0;
                if let Some(location) = location {
                    if let Some(selected)=selected {
                        index=plugin.actions.iter().position(|class|class==&selected).context("This plugin action is no longer available")?;
                    }else{
                    let (send, receive) = oneshot::channel();
                    let choices = plugin.labels.iter().zip(&plugin.native).enumerate().filter(|(_, (_, kind))| !native_only || kind.is_some()).map(|(i, (name, kind))| (i, (name.clone(), kind.is_some())));
                    let (indices, entries): (Vec<_>, Vec<_>) = choices.unzip();
                    ensure!(!entries.is_empty(), "No native actions found. Reinstall this plugin.");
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
                            ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                            ensure!(!target.read(cx).read_only(cx), "This file is read-only");
                            target.update(cx, |editor, cx| apply_native(kind, editor, window, cx));
                            Ok(())
                        })?;
                    }
                    ensure!(!native_only, "Only native actions can run from this package");
                    workspace.update_in(cx, |workspace, _, cx| {
                        let project = workspace.project().read(cx);
                        ensure!(project.is_local() && !TrustedWorktrees::has_restricted_worktrees(&project.worktree_store(), cx), "Java execution is disabled in restricted or remote projects");
                        Ok::<_, anyhow::Error>(())
                    })??;
                    let class = plugin.actions.get(index).context("No action selected")?;
                    let detail = format!("{location}\n{class}\n\nThis runs unsandboxed Java code with your account permissions. It receives the project name and a read-only snapshot of {title}, including the local path if available, unsaved edits, carets and selections. Run only plugins you trust.");
                    if cx.prompt(PromptLevel::Warning, "Run this Java action once?", Some(&detail), &["Cancel", "Run Once"]).await? != 1 {
                        return Ok(());
                    }
                }
                // Resolve positions and document from the same buffer after the picker and consent dialog.
                let (snapshot, parsed, project_name, selections, primary) = workspace.update_in(cx, |workspace, _, cx| {
                    ensure!(workspace.active_item_as::<Editor>(cx).as_ref() == Some(&target), "The active editor changed");
                    let display = target.update(cx, |editor, cx| editor.display_snapshot(cx));
                    let editor = target.read(cx);
                    ensure!(editor.buffer().read(cx).as_singleton().as_ref() == Some(&buffer), "The active buffer changed");
                    let project = workspace.project().read(cx);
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
                let panel = cx
                    .background_spawn(async move {
                        let offset = |byte| snapshot.offset_to_offset_utf16(byte).0;
                        let ranges = selections.into_iter().map(|(anchor, head)| (offset(anchor), offset(head))).collect::<Vec<_>>();
                        let name = local_path.as_deref().and_then(|p| p.file_name()).and_then(|n| n.to_str()).unwrap_or(&title);
                        let mut input = Snapshot::with_editor(&project_name, name, local_path.as_deref(), &snapshot.text(), &ranges, primary)?;
                        let Some(layer) = snapshot.syntax_layers().next().filter(|_| parsed) else {
                            return plugin.run(index, input);
                        };
                        let mut cursor = layer.node().walk();
                        let mut parents = vec![0];
                        if cursor.goto_first_child() {
                            'nodes: loop {
                                let node = cursor.node();
                                ensure!(node.end_byte() <= snapshot.len(), "Syntax tree is out of date");
                                let parent = *parents.last().context("Missing syntax parent")?;
                                let id = input.push(parent, offset(node.start_byte()), offset(node.end_byte()), node.kind())?;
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
                        plugin.run(index, input)
                    })
                    .await?;
                workspace.update_in(cx, |workspace, window, cx| {
                    workspace.toggle_modal(window, cx, move |_, cx| ActionPanel { panel, focus: cx.focus_handle() });
                })?;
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
                    Label::new("IntelliJ bridge  ·  Read-only snapshot  ·  Java process stopped")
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
