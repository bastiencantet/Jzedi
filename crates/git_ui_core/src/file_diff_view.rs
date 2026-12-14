//! FileDiffView provides a UI for displaying differences between two buffers.

use crate::diff_controls::{
    DiffLineNumbers, ResetDiffWhitespaces, ToggleDiffLineNumbers, ToggleDiffWhitespaces,
    diff_action_button, diff_hunk_status, diff_line_numbers_button, diff_read_only_button,
    diff_soft_wrap_button, diff_title_bar, diff_whitespace_dropdown, dispatch_diff_toolbar_action,
    toggled_diff_whitespace,
};
use anyhow::Result;
use buffer_diff::{BufferDiff, BufferDiffEvent};
use editor::{
    DiffStyleControls, Editor, EditorEvent, EditorSettings, HiddenUnstagedDiffHunkRenderer,
    MultiBuffer, SplittableEditor,
    actions::{GoToHunk, GoToPreviousHunk, ToggleSoftWrap},
};
use futures::{FutureExt, select_biased};
use gpui::{Action, AsyncApp, Entity, EventEmitter, FocusHandle, Focusable, Task, WeakEntity};
use language::{Buffer, Point};
use project::{Project, ProjectPath};
use settings::{DiffViewStyle, Settings, ShowWhitespaceSetting};
use std::{
    any::{Any, TypeId},
    path::{Path, PathBuf},
    pin::pin,
    sync::Arc,
    time::Duration,
};
use ui::{
    Icon, IconName, IconSize, Tooltip,
    islands::{tokens::scaled, toolbar},
    prelude::*,
};
use util::paths::PathExt as _;
use workspace::{
    Item, ItemHandle as _, ItemNavHistory, Workspace,
    item::{ItemEvent, SaveOptions},
    searchable::SearchableItemHandle,
};

gpui::actions!(file_diff_view, [ToggleUnchangedDiffContext]);

pub struct FileDiffView {
    editor: Entity<SplittableEditor>,
    line_numbers: DiffLineNumbers,
    workspace: WeakEntity<Workspace>,
    old_buffer: Entity<Buffer>,
    new_buffer: Entity<Buffer>,
    buffer_changes_tx: watch::Sender<()>,
    has_requested_context_folds: bool,
    _recalculate_diff_task: Task<Result<()>>,
}

const RECALCULATE_DIFF_DEBOUNCE: Duration = Duration::from_millis(250);

/// Show just enough of each path to distinguish two files with the same name.
fn comparison_titles(old: &Path, new: &Path) -> (String, String) {
    let shared = if old == new {
        0
    } else {
        old.components()
            .rev()
            .zip(new.components().rev())
            .take_while(|(left, right)| left == right)
            .count()
    };
    let title = |path: &Path| {
        let skip = path.components().count().saturating_sub(shared + 1);
        path.components()
            .skip(skip)
            .collect::<PathBuf>()
            .to_string_lossy()
            .into_owned()
    };
    (title(old), title(new))
}

impl FileDiffView {
    fn titles(&self, cx: &App) -> (String, String) {
        let path = |buffer: &Entity<Buffer>| {
            buffer
                .read(cx)
                .file()
                .map(|file| file.full_path(cx))
                .unwrap_or_else(|| PathBuf::from(MultiBuffer::DEFAULT_TITLE))
        };
        comparison_titles(&path(&self.old_buffer), &path(&self.new_buffer))
    }

    fn is_selected(&self, cx: &Context<Self>) -> bool {
        self.workspace.upgrade().is_some_and(|workspace| {
            let workspace = workspace.read(cx);
            workspace.is_active_in_window()
                && workspace.panes().iter().any(|pane| {
                    pane.read(cx)
                        .active_item()
                        .is_some_and(|item| item.item_id() == cx.entity_id())
                })
        })
    }

    fn dispatch_action(&self, action: &dyn Action, window: &mut Window, cx: &mut Context<Self>) {
        if self.is_selected(cx) {
            dispatch_diff_toolbar_action(self.focus_handle(cx), action, window, cx);
        }
    }

    fn display_options_available(&self, cx: &App) -> bool {
        self.old_buffer.read(cx).snapshot().len() != 0
            || self.new_buffer.read(cx).snapshot().len() != 0
    }

    fn toggle_line_numbers(&self, cx: &mut Context<Self>) {
        if self.display_options_available(cx) && self.is_selected(cx) {
            self.line_numbers.toggle(cx);
            cx.notify();
        }
    }

    fn toggle_soft_wrap(&self, cx: &mut Context<Self>) {
        if self.is_selected(cx) && self.display_options_available(cx) {
            self.editor
                .update(cx, |editor, cx| editor.toggle_diff_soft_wrap(cx));
            cx.notify();
        }
    }

    fn set_whitespace(&self, setting: Option<ShowWhitespaceSetting>, cx: &mut Context<Self>) {
        if self.display_options_available(cx) && self.is_selected(cx) {
            self.editor
                .update(cx, |editor, cx| editor.set_whitespace_override(setting, cx));
            cx.notify();
        }
    }

    #[ztracing::instrument(skip_all)]
    pub fn open(
        old_path: PathBuf,
        new_path: PathBuf,
        target_position: Option<Point>,
        workspace: WeakEntity<Workspace>,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<Entity<Self>>> {
        window.spawn(cx, async move |cx| {
            let project = workspace.update(cx, |workspace, _| workspace.project().clone())?;
            let old_buffer = project
                .update(cx, |project, cx| project.open_local_buffer(&old_path, cx))
                .await?;
            let new_buffer = project
                .update(cx, |project, cx| project.open_local_buffer(&new_path, cx))
                .await?;

            let buffer_diff = build_buffer_diff(&old_buffer, &new_buffer, cx).await?;

            workspace.update_in(cx, |workspace, window, cx| {
                let workspace_entity = cx.entity();
                let diff_view = cx.new(|cx| {
                    FileDiffView::new(
                        old_buffer,
                        new_buffer,
                        buffer_diff,
                        project.clone(),
                        workspace_entity,
                        window,
                        cx,
                    )
                });

                let pane = workspace.active_pane();
                pane.update(cx, |pane, cx| {
                    pane.add_item(Box::new(diff_view.clone()), true, true, None, window, cx);
                });

                if let Some(target_position) = target_position {
                    let (new_buffer, rhs_editor) = {
                        let diff_view = diff_view.read(cx);
                        (
                            diff_view.new_buffer.clone(),
                            diff_view.editor.read(cx).rhs_editor().clone(),
                        )
                    };
                    let point = new_buffer
                        .read(cx)
                        .snapshot()
                        .point_from_external_input(target_position.row, target_position.column);
                    rhs_editor.update(cx, |editor, cx| {
                        editor.go_to_singleton_buffer_point(point, window, cx);
                    });
                }

                diff_view
            })
        })
    }

    pub fn new(
        old_buffer: Entity<Buffer>,
        new_buffer: Entity<Buffer>,
        diff: Entity<BufferDiff>,
        project: Entity<Project>,
        workspace: Entity<Workspace>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Self {
        let multibuffer = cx.new(|cx| {
            let mut multibuffer = MultiBuffer::singleton(new_buffer.clone(), cx);
            multibuffer.add_diff(diff.clone(), cx);
            multibuffer
        });
        let editor = cx.new(|cx| {
            let splittable = SplittableEditor::new(
                EditorSettings::get_global(cx).diff_view_style,
                multibuffer.clone(),
                project.clone(),
                workspace.clone(),
                window,
                cx,
            );
            splittable.set_diff_hunk_renderer(Some(Arc::new(HiddenUnstagedDiffHunkRenderer)), cx);
            splittable
        });

        cx.subscribe(&diff, |_, _, event, cx| {
            if matches!(event, BufferDiffEvent::DiffChanged(_)) {
                cx.notify();
            }
        })
        .detach();

        let (buffer_changes_tx, mut buffer_changes_rx) = watch::channel(());

        // The buffers' languages may load after the diff was built, e.g. when
        // opening the view on startup via `zed --diff`. Propagate them to the
        // base text buffer, which the split view's left-hand side displays.
        cx.subscribe(&new_buffer, {
            let base_text_buffer = diff.read(cx).base_text_buffer().downgrade();
            move |_, buffer, event, cx| match event {
                language::BufferEvent::LanguageChanged(_) => {
                    let language = buffer.read(cx).language().cloned();
                    base_text_buffer
                        .update(cx, |base_text_buffer, cx| {
                            base_text_buffer.set_language_async(language, cx);
                        })
                        .ok();
                }
                language::BufferEvent::CapabilityChanged => cx.notify(),
                _ => {}
            }
        })
        .detach();

        for buffer in [&old_buffer, &new_buffer] {
            cx.subscribe(buffer, |this, _, event, cx| match event {
                language::BufferEvent::Edited { .. } => {
                    this.reveal_unchanged_context(cx);
                    this.buffer_changes_tx.send(()).ok();
                }
                language::BufferEvent::LanguageChanged(_) | language::BufferEvent::Reparsed => {
                    this.buffer_changes_tx.send(()).ok();
                }
                language::BufferEvent::CapabilityChanged => this.reveal_unchanged_context(cx),
                _ => {}
            })
            .detach();
        }

        // Both split panes receive the same wrap override. The right pane also
        // survives a switch to unified view. Only repaint on a change of state.
        let rhs = editor.read(cx).rhs_editor().clone();
        let mut wrapped = editor.read(cx).soft_wrap_enabled(cx);
        let wrap_editor = editor.downgrade();
        cx.observe(&rhs, move |_, _, cx| {
            let next = wrap_editor
                .read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx))
                .unwrap_or_default();
            if next != wrapped {
                wrapped = next;
                cx.notify();
            }
        })
        .detach();
        cx.observe(&editor, |this, _, cx| {
            if !this.supports_unchanged_context(cx) {
                this.reveal_unchanged_context(cx);
            }
        })
        .detach();
        cx.observe_global::<theme::GlobalTheme>(|this, cx| {
            if !this.supports_unchanged_context(cx) {
                this.reveal_unchanged_context(cx);
            }
        })
        .detach();

        Self {
            line_numbers: DiffLineNumbers::new(editor.clone(), cx),
            workspace: workspace.downgrade(),
            editor,
            buffer_changes_tx,
            has_requested_context_folds: false,
            old_buffer,
            new_buffer,
            _recalculate_diff_task: cx.spawn(async move |this, cx| {
                while buffer_changes_rx.recv().await.is_ok() {
                    loop {
                        let mut timer = cx
                            .background_executor()
                            .timer(RECALCULATE_DIFF_DEBOUNCE)
                            .fuse();
                        let mut recv = pin!(buffer_changes_rx.recv().fuse());
                        select_biased! {
                            _ = timer => break,
                            _ = recv => continue,
                        }
                    }

                    log::trace!("start recalculating");
                    let (old_snapshot, new_snapshot) = this.update(cx, |this, cx| {
                        (
                            this.old_buffer.read(cx).snapshot(),
                            this.new_buffer.read(cx).snapshot(),
                        )
                    })?;
                    diff.update(cx, |diff, cx| {
                        diff.set_base_text(
                            Some(old_snapshot.text().as_str().into()),
                            new_snapshot.text.clone(),
                            cx,
                        )
                    })
                    .await;
                    log::trace!("finish recalculating");
                }
                Ok(())
            }),
        }
    }

    fn supports_unchanged_context(&self, cx: &App) -> bool {
        let diff = self.editor.read(cx);
        matches!(cx.theme().name.as_ref(), "Islands Light" | "Islands Dark")
            && diff.rhs_editor().read(cx).read_only(cx)
            && match diff.diff_view_style() {
                DiffViewStyle::Unified => !diff.is_split(),
                DiffViewStyle::Split => diff.supports_split_context_folds(cx),
            }
    }

    fn toggle_unchanged_context(
        &mut self,
        _: &ToggleUnchangedDiffContext,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if !self.supports_unchanged_context(cx) {
            return;
        }
        self.has_requested_context_folds = self.editor.update(cx, |diff, cx| {
            if diff.is_split() {
                diff.toggle_split_context_folds(cx)
            } else {
                diff.rhs_editor().update(cx, |editor, cx| {
                    editor.toggle_unchanged_diff_context(window, cx)
                })
            }
        });
    }

    fn reveal_unchanged_context(&mut self, cx: &mut Context<Self>) {
        if std::mem::take(&mut self.has_requested_context_folds) {
            self.editor.update(cx, |diff, cx| {
                diff.reveal_split_context_folds(cx);
                diff.rhs_editor()
                    .update(cx, |editor, cx| editor.reveal_unchanged_diff_context(cx));
            });
        }
    }
}

#[ztracing::instrument(skip_all)]
pub async fn build_buffer_diff(
    old_buffer: &Entity<Buffer>,
    new_buffer: &Entity<Buffer>,
    cx: &mut AsyncApp,
) -> Result<Entity<BufferDiff>> {
    let old_buffer_snapshot = old_buffer.read_with(cx, |buffer, _| buffer.snapshot());
    let new_buffer_snapshot = new_buffer.read_with(cx, |buffer, _| buffer.snapshot());
    let language_registry = new_buffer.read_with(cx, |buffer, _| buffer.language_registry());

    let diff = cx.new(|cx| {
        let mut diff = BufferDiff::new(
            &new_buffer_snapshot.text,
            new_buffer_snapshot.language().cloned(),
            language_registry,
            cx,
        );
        diff.set_operations(Arc::new(buffer_diff::RestoreDiffOperations));
        diff
    });

    diff.update(cx, |diff, cx| {
        diff.set_base_text(
            Some(old_buffer_snapshot.text().into()),
            new_buffer_snapshot.text.clone(),
            cx,
        )
    })
    .await;

    Ok(diff)
}

impl EventEmitter<EditorEvent> for FileDiffView {}

impl Focusable for FileDiffView {
    fn focus_handle(&self, cx: &App) -> FocusHandle {
        self.editor.focus_handle(cx)
    }
}

impl Item for FileDiffView {
    type Event = EditorEvent;

    fn tab_icon(&self, _window: &Window, _cx: &App) -> Option<Icon> {
        Some(Icon::new(IconName::Diff).color(Color::Muted))
    }

    fn tab_content_text(&self, _detail: usize, cx: &App) -> SharedString {
        let (old_filename, new_filename) = self.titles(cx);
        format!("{old_filename} ↔ {new_filename}").into()
    }

    fn tab_tooltip_text(&self, cx: &App) -> Option<ui::SharedString> {
        let path = |buffer: &Entity<Buffer>| {
            buffer
                .read(cx)
                .file()
                .map(|file| file.full_path(cx).compact().to_string_lossy().into_owned())
                .unwrap_or_else(|| MultiBuffer::DEFAULT_TITLE.into())
        };
        let old_path = path(&self.old_buffer);
        let new_path = path(&self.new_buffer);

        Some(format!("{old_path} ↔ {new_path}").into())
    }

    fn to_item_events(event: &EditorEvent, f: &mut dyn FnMut(ItemEvent)) {
        Editor::to_item_events(event, f)
    }

    fn telemetry_event_text(&self) -> Option<&'static str> {
        Some("Diff View Opened")
    }

    fn deactivated(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        self.editor.deactivated(window, cx);
    }

    fn act_as_type<'a>(
        &'a self,
        type_id: TypeId,
        self_handle: &'a Entity<Self>,
        cx: &'a App,
    ) -> Option<gpui::AnyEntity> {
        if type_id == TypeId::of::<Self>() {
            Some(self_handle.clone().into())
        } else {
            self.editor.act_as_type(type_id, cx)
        }
    }

    fn as_searchable(&self, _: &Entity<Self>, _: &App) -> Option<Box<dyn SearchableItemHandle>> {
        Some(Box::new(self.editor.clone()))
    }

    fn for_each_project_item(
        &self,
        cx: &App,
        f: &mut dyn FnMut(gpui::EntityId, &dyn project::ProjectItem),
    ) {
        self.editor.for_each_project_item(cx, f)
    }

    fn active_project_path(&self, cx: &App) -> Option<ProjectPath> {
        self.editor.read(cx).active_project_path(cx)
    }

    fn set_nav_history(
        &mut self,
        nav_history: ItemNavHistory,
        _: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, _| {
                editor.set_nav_history(Some(nav_history));
            })
        });
    }

    fn navigate(
        &mut self,
        data: Arc<dyn Any + Send>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> bool {
        self.editor.update(cx, |editor, cx| {
            editor
                .rhs_editor()
                .update(cx, |editor, cx| editor.navigate(data, window, cx))
        })
    }

    fn added_to_workspace(
        &mut self,
        workspace: &mut Workspace,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.editor.update(cx, |editor, cx| {
            editor.rhs_editor().update(cx, |editor, cx| {
                editor.added_to_workspace(workspace, window, cx)
            })
        });
    }

    fn can_save(&self, cx: &App) -> bool {
        self.editor.read(cx).rhs_editor().read(cx).can_save(cx)
    }

    fn save(
        &mut self,
        options: SaveOptions,
        project: Entity<Project>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        self.editor.save(options, project, window, cx)
    }
}

impl Render for FileDiffView {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let (old, new) = self.titles(cx);
        let supports_context = self.supports_unchanged_context(cx);
        let editor = self.editor.read(cx);
        let rhs = editor.rhs_editor().clone();
        let locked = rhs.read(cx).read_only(cx);
        let buffer = rhs.read(cx).buffer().read(cx);
        let immutable = buffer.read_only();
        let hunk_count = buffer.snapshot(cx).total_diff_hunks();
        let (can_go_previous, can_go_next) = editor.diff_hunk_navigation(cx);
        let editor_focus = editor.focus_handle(cx);
        let heading = diff_title_bar(
            old,
            new,
            None,
            locked,
            editor.split_title_layout(window, cx),
            cx,
        );
        let style = toolbar::style(cx);
        let navigation = h_flex()
            .flex_none()
            .gap(toolbar::button_gap())
            .debug_selector(|| "file-diff-navigation".into())
            .child(
                diff_action_button(
                    "up",
                    "Previous Difference",
                    !can_go_previous,
                    &GoToPreviousHunk,
                    &editor_focus,
                    cx,
                )
                .on_click(cx.listener(|this, _, window, cx| {
                    this.dispatch_action(&GoToPreviousHunk, window, cx)
                })),
            )
            .child(
                diff_action_button(
                    "down",
                    "Next Difference",
                    !can_go_next,
                    &GoToHunk,
                    &editor_focus,
                    cx,
                )
                .on_click(
                    cx.listener(|this, _, window, cx| this.dispatch_action(&GoToHunk, window, cx)),
                ),
            )
            .child(style.group_separator())
            .child(
                diff_soft_wrap_button(
                    "file-diff-soft-wrap",
                    self.display_options_available(cx) && editor.can_toggle_diff_soft_wrap(cx),
                    editor.soft_wrap_enabled(cx),
                    &editor_focus,
                    cx,
                )
                .on_click(cx.listener(|this, _, _, cx| this.toggle_soft_wrap(cx))),
            )
            .children(diff_read_only_button(locked, immutable, cx).map(|button| {
                h_flex()
                    .flex_none()
                    .debug_selector(move || {
                        if locked {
                            "file-diff-locked"
                        } else {
                            "file-diff-unlocked"
                        }
                        .into()
                    })
                    .child(button.on_click(cx.listener(move |this, _, _, cx| {
                        this.reveal_unchanged_context(cx);
                        rhs.update(cx, |editor, cx| {
                            if !editor.buffer().read(cx).read_only() {
                                editor.set_read_only(!editor.read_only(cx));
                                cx.notify();
                            }
                        });
                        cx.notify();
                    })))
            }));
        let navigation = if supports_context {
            let label = "Toggle Unchanged Context";
            h_flex()
                .min_w_0()
                .flex_wrap()
                .gap(toolbar::button_gap())
                .child(navigation)
                .child(
                    toolbar::icon_button("file-diff-toggle-context")
                        .debug_selector(|| "file-diff-toggle-context".into())
                        .aria_label(label)
                        .tab_index(0isize)
                        .tooltip(Tooltip::for_action_title_in(
                            label,
                            &ToggleUnchangedDiffContext,
                            &editor_focus,
                        ))
                        .child(
                            Icon::new(IconName::FoldVertical)
                                .size(IconSize::Custom(toolbar::icon_size())),
                        )
                        .on_click(cx.listener(|this, _, window, cx| {
                            this.toggle_unchanged_context(&ToggleUnchangedDiffContext, window, cx);
                        })),
                )
                .into_any_element()
        } else {
            navigation.into_any_element()
        };
        let whitespace_view = cx.weak_entity();
        let whitespace = diff_whitespace_dropdown(
            "file-diff-whitespace",
            self.display_options_available(cx),
            self.editor.read(cx).whitespace_override(cx),
            move |setting, cx| {
                whitespace_view
                    .update(cx, |view, cx| view.set_whitespace(setting, cx))
                    .ok();
            },
        );
        let actions = h_flex()
            .debug_selector(|| "file-diff-toolbar".into())
            .w_full()
            .flex_none()
            .flex_wrap()
            .justify_between()
            .bg(style.background)
            .border_b_1()
            .border_color(style.separator)
            // Default New UI insets of the horizontal DiffToolbar.
            .px(scaled(7.))
            .py(scaled(5.))
            .gap(toolbar::button_gap())
            .child(navigation)
            .child(
                diff_line_numbers_button(
                    "file-diff-line-numbers",
                    self.display_options_available(cx),
                    self.line_numbers.visible(cx),
                    &editor_focus,
                )
                .on_click(cx.listener(|this, _, _, cx| this.toggle_line_numbers(cx))),
            )
            .child(whitespace)
            .child(DiffStyleControls::new(self.editor.clone()))
            .child(diff_hunk_status(hunk_count));
        v_flex()
            .size_full()
            .overflow_hidden()
            .on_action(cx.listener(|this, _: &ToggleSoftWrap, _, cx| {
                this.toggle_soft_wrap(cx);
            }))
            .on_action(cx.listener(|this, _: &ToggleDiffLineNumbers, _, cx| {
                this.toggle_line_numbers(cx);
            }))
            .on_action(cx.listener(|this, _: &ToggleDiffWhitespaces, _, cx| {
                let setting = toggled_diff_whitespace(this.editor.read(cx), cx);
                this.set_whitespace(Some(setting), cx);
            }))
            .on_action(cx.listener(|this, _: &ResetDiffWhitespaces, _, cx| {
                this.set_whitespace(None, cx);
            }))
            .when(supports_context, |diff| {
                diff.on_action(cx.listener(Self::toggle_unchanged_context))
            })
            .child(actions)
            .child(heading)
            .child(div().flex_1().min_h_0().w_full().child(self.editor.clone()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use editor::test::editor_test_context::assert_state_with_diff;
    use gpui::BorrowAppContext;
    use gpui::TestAppContext;
    use language::{Language, LanguageConfig};
    use project::{FakeFs, Fs, Project};
    use settings::{DiffViewStyle, SettingsStore};
    use std::path::PathBuf;
    use unindent::unindent;
    use util::path;
    use workspace::MultiWorkspace;

    #[test]
    fn test_comparison_titles() {
        for (old, new, left, right) in [
            (
                "project/before.ts",
                "project/after.ts",
                "before.ts",
                "after.ts",
            ),
            (
                "core/a/src/lib.rs",
                "core/b/src/lib.rs",
                "a/src/lib.rs",
                "b/src/lib.rs",
            ),
            ("app/file.rs", "app/file.rs", "file.rs", "file.rs"),
            (
                "src/lib.rs",
                "vendor/src/lib.rs",
                "src/lib.rs",
                "vendor/src/lib.rs",
            ),
        ] {
            let (base, local) = comparison_titles(Path::new(old), Path::new(new));
            assert_eq!(Path::new(&base), Path::new(left));
            assert_eq!(Path::new(&local), Path::new(right));
        }
    }

    fn init_test(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let settings_store = SettingsStore::test(cx);
            cx.set_global(settings_store);
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(DiffViewStyle::Unified);
                });
            });
            theme_settings::init(theme::LoadThemes::JustBase, cx);
        });
    }

    #[gpui::test]
    async fn test_diff_view(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({
                "old_file.txt": "old line 1\nline 2\nold line 3\nline 4\n",
                "new_file.txt": "new line 1\nline 2\nnew line 3\nline 4\n"
            }),
        )
        .await;

        let project = Project::test(fs.clone(), [path!("/test").as_ref()], cx).await;

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());

        let diff_view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/old_file.txt").into(),
                    path!("/test/new_file.txt").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();

        diff_view.read_with(cx, |view, cx| {
            assert!(view.breadcrumbs(cx).is_none());
            assert_eq!(
                view.tab_content_text(0, cx).as_ref(),
                "old_file.txt ↔ new_file.txt"
            );
        });

        // Verify initial diff
        assert_state_with_diff(
            &diff_view.read_with(cx, |diff_view, cx| {
                diff_view.editor.read(cx).rhs_editor().clone()
            }),
            cx,
            &unindent(
                "
                - old line 1
                + ˇnew line 1
                  line 2
                - old line 3
                + new line 3
                  line 4
                ",
            ),
        );

        // Modify the new file on disk
        fs.save(
            path!("/test/new_file.txt").as_ref(),
            &unindent(
                "
                new line 1
                line 2
                new line 3
                line 4
                new line 5
                ",
            )
            .into(),
            Default::default(),
        )
        .await
        .unwrap();

        // The diff now reflects the changes to the new file
        cx.executor().advance_clock(RECALCULATE_DIFF_DEBOUNCE);
        assert_state_with_diff(
            &diff_view.read_with(cx, |diff_view, cx| {
                diff_view.editor.read(cx).rhs_editor().clone()
            }),
            cx,
            &unindent(
                "
                - old line 1
                + ˇnew line 1
                  line 2
                - old line 3
                + new line 3
                  line 4
                + new line 5
                ",
            ),
        );

        // Modify the old file on disk
        fs.save(
            path!("/test/old_file.txt").as_ref(),
            &unindent(
                "
                new line 1
                line 2
                old line 3
                line 4
                ",
            )
            .into(),
            Default::default(),
        )
        .await
        .unwrap();

        // The diff now reflects the changes to the new file
        cx.executor().advance_clock(RECALCULATE_DIFF_DEBOUNCE);
        assert_state_with_diff(
            &diff_view.read_with(cx, |diff_view, cx| {
                diff_view.editor.read(cx).rhs_editor().clone()
            }),
            cx,
            &unindent(
                "
                  ˇnew line 1
                  line 2
                - old line 3
                + new line 3
                  line 4
                + new line 5
                ",
            ),
        );

        diff_view.read_with(cx, |diff_view, cx| {
            assert_eq!(
                diff_view.tab_content_text(0, cx),
                "old_file.txt ↔ new_file.txt"
            );
            assert_eq!(
                diff_view.tab_tooltip_text(cx).unwrap(),
                format!(
                    "{} ↔ {}",
                    path!("test/old_file.txt"),
                    path!("test/new_file.txt")
                )
            );
        })
    }

    #[gpui::test]
    async fn test_split_diff_view_highlights_base_text_after_language_load(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        cx.update(|cx| {
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(DiffViewStyle::Split);
                });
            });
        });

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({
                "old_file.rs": "fn main() {}\n",
                "new_file.rs": "fn main() { unimplemented!() }\n",
            }),
        )
        .await;

        let project = Project::test(fs.clone(), [path!("/test").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());

        let diff_view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/old_file.rs").into(),
                    path!("/test/new_file.rs").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.run_until_parked();

        // Language detection completes only after the diff view was created,
        // as happens on startup with `zed -n --diff old new`.
        let language = Arc::new(Language::new(
            LanguageConfig {
                name: "Rust".into(),
                ..LanguageConfig::default()
            },
            None,
        ));
        diff_view.update(cx, |diff_view, cx| {
            diff_view.new_buffer.update(cx, |buffer, cx| {
                buffer.set_language(Some(language.clone()), cx);
            });
        });
        cx.run_until_parked();

        let lhs_language = diff_view.read_with(cx, |diff_view, cx| {
            let lhs_editor = diff_view
                .editor
                .read(cx)
                .lhs_editor()
                .expect("diff view should be split")
                .clone();
            let buffer = lhs_editor
                .read(cx)
                .buffer()
                .read(cx)
                .all_buffers()
                .into_iter()
                .next()
                .expect("lhs multibuffer should have a buffer");
            buffer.read(cx).language().map(|language| language.name())
        });
        assert_eq!(lhs_language, Some("Rust".into()));
    }

    #[gpui::test]
    fn test_diff_read_only_button_retains_keyboard_focus_between_states(cx: &mut TestAppContext) {
        struct LockFixture {
            locked: bool,
            immutable: bool,
        }

        impl Render for LockFixture {
            fn render(&mut self, _: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
                div().children(diff_read_only_button(self.locked, self.immutable, cx).map(
                    |button| {
                        button.on_click(cx.listener(|fixture, _, _, cx| {
                            fixture.locked = !fixture.locked;
                            cx.notify();
                        }))
                    },
                ))
            }
        }

        init_test(cx);
        let (view, cx) = cx.add_window_view(|_, _| LockFixture {
            locked: false,
            immutable: false,
        });

        for rem in [13., 19.5] {
            view.update_in(cx, |_, window, cx| {
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                window.blur(cx);
            });
            cx.run_until_parked();

            let focus = view.update_in(cx, |_, window, cx| {
                window.focus_next(cx);
                window.focused(cx).expect("diff lock gets keyboard focus")
            });
            for locked in [true, false] {
                cx.simulate_keystrokes("enter");
                cx.simulate_event(gpui::KeyUpEvent {
                    keystroke: gpui::Keystroke::parse("enter").expect("enter keystroke"),
                });
                cx.run_until_parked();
                view.update_in(cx, |fixture, window, _| {
                    assert_eq!(fixture.locked, locked);
                    assert!(focus.is_focused(window));
                });
            }
        }

        view.update_in(cx, |fixture, window, cx| {
            fixture.immutable = true;
            window.blur(cx);
            cx.notify();
        });
        cx.run_until_parked();
        view.update_in(cx, |_, window, cx| {
            window.focus_next(cx);
            assert!(window.focused(cx).is_none());
        });
    }

    #[gpui::test]
    async fn test_file_diff_toolbar_and_titles_scale_and_keep_lock_reachable(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        let gap = "unchanged context\n".repeat(12);
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({
                "old.txt": format!("old first\n{gap}old last\n"),
                "new.txt": format!("new first\n{gap}new last\n"),
            }),
        )
        .await;
        let project = Project::test(fs, [path!("/test").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/old.txt").into(),
                    path!("/test/new.txt").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.simulate_resize(gpui::size(px(960.), px(640.)));

        for rem in [13., 19.5] {
            workspace.update_in(cx, |_, _, cx| {
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();

            let toolbar = cx.debug_bounds("file-diff-toolbar").expect("diff toolbar");
            let titles = cx.debug_bounds("diff-file-titles").expect("file titles");
            let base_lock = cx
                .debug_bounds("diff-file-base-lock")
                .expect("base file lock");
            assert!((toolbar.size.height - scaled(34.).to_pixels(px(rem))).abs() <= px(1.1));
            assert!(
                (base_lock.left() - titles.left() - scaled(4.).to_pixels(px(rem))).abs() < px(0.1)
            );
            assert_eq!(toolbar.bottom(), titles.top());

            let unlocked = cx
                .debug_bounds("file-diff-unlocked")
                .expect("editing enabled");
            cx.simulate_click(unlocked.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            let locked = cx.debug_bounds("file-diff-locked").expect("editing locked");
            assert_eq!(unlocked, locked);
            assert!(view.read_with(cx, |view, cx| {
                view.editor.read(cx).rhs_editor().read(cx).read_only(cx)
            }));

            cx.simulate_click(locked.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert!(cx.debug_bounds("file-diff-unlocked").is_some());
        }

        cx.simulate_resize(gpui::size(px(290.), px(640.)));
        cx.run_until_parked();
        let toolbar = cx.debug_bounds("file-diff-toolbar").expect("diff toolbar");
        let navigation = cx
            .debug_bounds("file-diff-navigation")
            .expect("diff navigation");
        let split = cx
            .debug_bounds("diff-style-split")
            .expect("side-by-side button");
        let unified = cx
            .debug_bounds("diff-style-unified")
            .expect("unified button");
        assert!(split.top() >= navigation.bottom());
        assert!(navigation.right() <= toolbar.right());
        assert!(unified.right() <= toolbar.right());
        assert!(unified.bottom() <= toolbar.bottom());
        assert!((split.size.width - px(57.)).abs() <= px(0.1));
        assert_eq!(split.size, unified.size);

        cx.simulate_click(split.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        view.read_with(cx, |view, cx| {
            let editor = view.editor.read(cx);
            assert_eq!(editor.diff_view_style(), DiffViewStyle::Split);
            assert!(!editor.is_split());
        });
        view.update_in(cx, |_, window, cx| window.focus_next(cx));
        cx.run_until_parked();
        cx.simulate_keystrokes("enter");
        cx.simulate_event(gpui::KeyUpEvent {
            keystroke: gpui::Keystroke::parse("enter").expect("enter keystroke"),
        });
        cx.run_until_parked();
        assert_eq!(
            view.read_with(cx, |view, cx| view.editor.read(cx).diff_view_style()),
            DiffViewStyle::Unified,
        );

        cx.simulate_resize(gpui::size(px(1800.), px(720.)));
        cx.run_until_parked();
        let split = cx
            .debug_bounds("diff-style-split")
            .expect("side-by-side button");
        cx.simulate_click(split.center(), gpui::Modifiers::none());
        for (rem, width) in [(19.5, 36.), (13., 24.)] {
            workspace.update_in(cx, |_, _, cx| {
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            let divider = cx
                .debug_bounds("split-diff-resize-handle")
                .expect("split resize handle");
            assert!((divider.size.width - px(width)).abs() <= px(0.1));
            let right_title = cx
                .debug_bounds("diff-file-local-title")
                .expect("right file title");
            assert!((right_title.left() - divider.right()).abs() <= px(1.));
        }

        cx.update(|_, cx| {
            theme_settings::load_user_theme(
                &theme::ThemeRegistry::global(cx),
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([gpui::KeyBinding::new(
                "ctrl-alt-w",
                ToggleSoftWrap,
                Some("Editor && DiffEditor"),
            )]);
        });
        let set_capability = |capability, cx: &mut gpui::VisualTestContext| {
            view.update_in(cx, |view, _, cx| {
                view.new_buffer.update(cx, |buffer, cx| {
                    buffer.set_capability(capability, cx);
                });
            });
            cx.run_until_parked();
            view.read_with(cx, |view, cx| {
                assert_eq!(
                    view.editor
                        .read(cx)
                        .rhs_editor()
                        .read(cx)
                        .buffer()
                        .read(cx)
                        .capability(),
                    capability
                );
            });
        };
        let measure = |cx: &mut gpui::VisualTestContext, selector: &'static str| {
            cx.update(|window, _| window.refresh());
            cx.debug_bounds(selector)
        };
        for (rem, theme) in [(13., "Islands Dark"), (19.5, "Islands Light")] {
            // The style switch persists and reloads the whole settings file.
            // Keep the theme in that same fake file across both transitions.
            cx.update(|_, cx| {
                settings::update_settings_file_with_completion(
                    <dyn Fs>::global(cx),
                    cx,
                    move |settings, _| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                        settings.project.all_languages.defaults.soft_wrap =
                            Some(language::language_settings::SoftWrap::None);
                    },
                )
            })
            .await
            .expect("settings writer is active")
            .expect("save Islands to the fake settings file");
            cx.update(|_, cx| {
                assert_eq!(cx.theme().name.as_ref(), theme);
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
            });
            cx.run_until_parked();
            assert!(measure(cx, "file-diff-unlocked").is_some());
            assert!(measure(cx, "diff-file-local-lock").is_none());
            let editable_navigation =
                measure(cx, "file-diff-navigation").expect("editable navigation");

            set_capability(language::Capability::ReadOnly, cx);
            assert!(measure(cx, "file-diff-locked").is_none());
            assert!(measure(cx, "file-diff-unlocked").is_none());
            assert!(measure(cx, "diff-file-base-lock").is_some());
            let local_title = measure(cx, "diff-file-local-title").expect("split local title");
            let local_lock = measure(cx, "diff-file-local-lock").expect("read-only local title");
            assert!(local_title.left() <= local_lock.left());
            assert!(
                measure(cx, "file-diff-navigation")
                    .expect("immutable navigation")
                    .size
                    .width
                    < editable_navigation.size.width
            );

            let unified = measure(cx, "diff-style-unified").expect("unified control");
            cx.simulate_click(unified.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert_eq!(
                view.read_with(cx, |view, cx| view.editor.read(cx).diff_view_style()),
                DiffViewStyle::Unified,
            );
            cx.update(|_, cx| assert_eq!(cx.theme().name.as_ref(), theme));
            assert!(view.read_with(cx, |view, cx| {
                view.editor.read(cx).rhs_editor().read(cx).read_only(cx)
            }));
            assert!(measure(cx, "diff-file-local-title").is_none());
            assert!(measure(cx, "diff-file-title-divider").is_none());
            assert!(measure(cx, "diff-file-local-lock").is_some());
            assert!(measure(cx, "file-diff-locked").is_none());
            assert!(measure(cx, "file-diff-toggle-context").is_some());

            set_capability(language::Capability::ReadWrite, cx);
            assert!(measure(cx, "file-diff-unlocked").is_some());
            assert!(measure(cx, "file-diff-toggle-context").is_none());
            assert!(measure(cx, "diff-file-local-lock").is_none());
            let split = measure(cx, "diff-style-split").expect("split control");
            cx.simulate_click(split.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            cx.update(|_, cx| assert_eq!(cx.theme().name.as_ref(), theme));
            let divider = measure(cx, "split-diff-resize-handle").expect("split divider");
            let title_divider =
                measure(cx, "diff-file-title-divider").expect("continuation above the divider");
            let local_title = measure(cx, "diff-file-local-title").expect("right file title");
            assert!((title_divider.right() - divider.right()).abs() <= px(1.));
            assert!((title_divider.right() - local_title.left()).abs() <= px(0.5));
            assert!(title_divider.size.width >= divider.size.width);
            let gutter = cx.update(|_, cx| cx.theme().colors().editor_gutter_background);
            assert!(
                cx.painted_quads("diff-file-title-divider")
                    .iter()
                    .any(|quad| quad.background.as_solid() == Some(gutter))
            );
            assert!(measure(cx, "diff-file-local-lock").is_none());

            let phase = format!("{theme}, rem {rem}");
            let wrap = cx
                .debug_bounds("file-diff-soft-wrap")
                .expect("soft wrap toolbar button");
            let selected_fill = cx.update(|_, cx| cx.theme().colors().ghost_element_selected);
            let assert_wrap = |cx: &mut gpui::VisualTestContext, enabled: bool| {
                // The toolbar is a sibling of the editor. Deliver its queued
                // frame before inspecting the painted state after an action.
                cx.update(|window, cx| {
                    window.simulate_next_frame(cx);
                    window.draw(cx).clear(cx);
                });
                view.read_with(cx, |view, cx| {
                    let diff = view.editor.read(cx);
                    let left = diff.lhs_editor().expect("split base editor");
                    for pane in [left, diff.rhs_editor()] {
                        assert!(
                            matches!(
                                (pane.read(cx).soft_wrap_mode(cx), enabled),
                                (editor::SoftWrap::EditorWidth, true)
                                    | (editor::SoftWrap::None, false)
                            ),
                            "{phase}: pane does not match the requested wrap state",
                        );
                    }
                });
                assert_eq!(
                    cx.debug_bounds("file-diff-soft-wrap"),
                    Some(wrap),
                    "{phase}: wrap selection moved the toolbar button",
                );
                let fills = cx
                    .painted_quads("file-diff-soft-wrap")
                    .iter()
                    .filter_map(|quad| quad.background.as_solid())
                    .collect::<Vec<_>>();
                assert_eq!(
                    fills.contains(&selected_fill),
                    enabled,
                    "{phase}: expected selected fill {selected_fill:?} at {wrap:?}, painted {fills:?}",
                );
            };
            let left = view.read_with(cx, |view, cx| {
                view.editor.read(cx).lhs_editor().unwrap().clone()
            });
            let cursor = left.read_with(cx, |pane, _| pane.selections.newest_anchor().head());
            cx.update(|window, cx| left.focus_handle(cx).focus(window, cx));
            assert_wrap(cx, false);
            cx.simulate_click(wrap.center(), gpui::Modifiers::none());
            cx.simulate_mouse_move(gpui::point(px(1.), px(1.)), None, gpui::Modifiers::none());
            cx.run_until_parked();
            assert_wrap(cx, true);
            cx.update(|window, cx| assert!(left.focus_handle(cx).is_focused(window)));
            assert_eq!(
                left.read_with(cx, |pane, _| pane.selections.newest_anchor().head()),
                cursor
            );

            // The configured policy has changed to wrapping while the view is
            // already wrapped. Toggle must turn it off, even in this case.
            cx.update(|_, cx| {
                settings::update_settings_file_with_completion(
                    <dyn Fs>::global(cx),
                    cx,
                    |settings, _| {
                        settings.project.all_languages.defaults.soft_wrap =
                            Some(language::language_settings::SoftWrap::Bounded);
                    },
                )
            })
            .await
            .expect("settings writer is active")
            .expect("change the configured wrap mode");
            cx.run_until_parked();
            cx.simulate_keystrokes("ctrl-alt-w");
            cx.run_until_parked();
            assert_wrap(cx, false);

            // Keep the explicit off choice through the narrow presentation.
            cx.simulate_resize(gpui::size(px(390.), px(650.)));
            cx.run_until_parked();
            let wrap = cx
                .debug_bounds("file-diff-soft-wrap")
                .expect("narrow wrap control");
            let toolbar = cx.debug_bounds("file-diff-toolbar").unwrap();
            assert!(wrap.left() >= toolbar.left() && wrap.right() <= toolbar.right());
            assert!(wrap.top() >= toolbar.top() && wrap.bottom() <= toolbar.bottom());
            assert!(!view.read_with(cx, |view, cx| view.editor.read(cx).soft_wrap_enabled(cx)));
            if !view.read_with(cx, |view, cx| view.editor.read(cx).is_split()) {
                assert!(measure(cx, "diff-file-title-divider").is_none());
            }
            cx.simulate_resize(gpui::size(px(1800.), px(720.)));
            cx.run_until_parked();
        }
    }

    #[gpui::test]
    async fn test_split_file_diff_context_folds_reopen_both_panes_from_the_real_action(
        cx: &mut TestAppContext,
    ) {
        use editor::{
            RowExt,
            display_map::{BlockId, DisplayRow},
        };
        use language::language_settings::SoftWrap;

        init_test(cx);
        let fs = FakeFs::new(cx.executor());
        let registry = cx.update(|cx| {
            <dyn Fs>::set_global(fs.clone(), cx);
            let registry = theme::ThemeRegistry::global(cx);
            theme_settings::load_user_theme(
                &registry,
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([
                gpui::KeyBinding::new(
                    "ctrl-alt-u",
                    ToggleUnchangedDiffContext,
                    Some("Editor && DiffEditor"),
                ),
                gpui::KeyBinding::new(
                    "ctrl-alt-l",
                    ToggleDiffLineNumbers,
                    Some("Editor && DiffEditor"),
                ),
                gpui::KeyBinding::new(
                    "ctrl-alt-w",
                    ToggleDiffWhitespaces,
                    Some("Editor && DiffEditor"),
                ),
                gpui::KeyBinding::new(
                    "ctrl-alt-shift-w",
                    ResetDiffWhitespaces,
                    Some("Editor && DiffEditor"),
                ),
            ]);
            cx.update_global::<SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.editor.diff_view_style = Some(DiffViewStyle::Split);
                    settings.editor.minimum_split_diff_width = Some(0.);
                });
            });
            registry
        });
        let context: String = (1..=16).map(|row| format!("context {row:02}\n")).collect();
        let long_base = "source text ".repeat(45);
        let long_target = "working text ".repeat(65);
        let base = format!("start\nremoved A {long_base}\nremoved B\n{context}shared tail\nend\n");
        let target = format!(
            "start\n{context}inserted A {long_target}\ninserted B\ninserted C\nshared tail\nend\n"
        );
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({"old.txt": base.as_str(), "new.txt": target.as_str()}),
        )
        .await;
        let project = Project::test(fs, [path!("/test").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        cx.simulate_resize(gpui::size(px(1280.), px(850.)));
        cx.update(|window, _| window.activate_window());
        let view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/old.txt").into(),
                    path!("/test/new.txt").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.run_until_parked();
        let (lhs, rhs) = view.read_with(cx, |view, cx| {
            let diff = view.editor.read(cx);
            (
                diff.lhs_editor().unwrap().clone(),
                diff.rhs_editor().clone(),
            )
        });
        let displayed_row = |editor: &Entity<Editor>, row, cx: &mut gpui::VisualTestContext| {
            let snapshot = editor.update(cx, |editor, cx| editor.display_snapshot(cx));
            // A replacement block retains its first source row for the gutter.
            snapshot.row_infos(DisplayRow(0)).position(|info| {
                info.buffer_row == Some(row)
                    && info
                        .multibuffer_row
                        .is_some_and(|row| !snapshot.is_line_folded(row))
            })
        };
        let visible_context = |editor: &Entity<Editor>, cx: &mut gpui::VisualTestContext| {
            let snapshot = editor.update(cx, |editor, cx| editor.display_snapshot(cx));
            snapshot
                .text()
                .lines()
                .filter(|line| line.starts_with("context "))
                .map(str::to_owned)
                .collect::<Vec<_>>()
        };
        let all_lines: Vec<_> = context.lines().collect();
        let folded_lines: Vec<_> = all_lines[..4]
            .iter()
            .chain(&all_lines[12..])
            .copied()
            .collect();

        let shared_rows = |cx: &mut gpui::VisualTestContext| {
            [
                (6, 4, "context 04"),
                (15, 13, "context 13"),
                (19, 20, "shared tail"),
                (20, 21, "end"),
            ]
            .map(|(left_number, right_number, text)| {
                let rows = [(&lhs, left_number), (&rhs, right_number)].map(|(editor, number)| {
                    let row = displayed_row(editor, number, cx)
                        .unwrap_or_else(|| panic!("missing source row {number}: {text}"));
                    let display_row = DisplayRow(row as u32);
                    let snapshot = editor.update(cx, |editor, cx| editor.display_snapshot(cx));
                    assert!(
                        !snapshot.is_block_line(display_row),
                        "{text} maps to a block"
                    );
                    assert_eq!(snapshot.line(display_row), text);
                    display_row
                });
                assert_eq!(rows[0], rows[1], "unaligned shared text: {text}");
                rows[0]
            })
        };

        for (ui_font, buffer_font, theme, reveal_left) in [
            (13., 13., "Islands Light", false),
            (19.5, 19.5, "Islands Dark", true),
            (19.5, 11., "Islands Dark", false),
        ] {
            cx.update(|_, cx| {
                cx.update_global::<SettingsStore, _>(|store, cx| {
                    store.update_user_settings(cx, |settings| {
                        settings.theme.theme = Some(settings::ThemeSelection::Static(
                            settings::ThemeName(theme.into()),
                        ));
                        settings.theme.ui_font_size = Some(ui_font.into());
                        settings.theme.buffer_font_size = Some(buffer_font.into());
                    });
                });
                theme::GlobalTheme::update_theme(cx, registry.get(theme).unwrap());
            });
            view.update_in(cx, |view, window, cx| {
                view.editor.update(cx, |diff, cx| {
                    diff.update_editors(cx, |editor, cx| {
                        editor.set_soft_wrap_mode(SoftWrap::None, cx);
                    });
                    diff.rhs_editor()
                        .update(cx, |editor, _| editor.set_read_only(true));
                });
                rhs.focus_handle(cx).focus(window, cx);
            });
            cx.run_until_parked();

            let before = shared_rows(cx);
            for editor in [&lhs, &rhs] {
                assert_eq!(visible_context(editor, cx), all_lines);
            }
            cx.simulate_keystrokes("ctrl-alt-u");
            cx.run_until_parked();

            let left_fold = cx
                .debug_bounds("split-context-fold-left")
                .expect("left fold");
            let right_fold = cx
                .debug_bounds("split-context-fold-right")
                .expect("right fold");
            assert!(
                (left_fold.top() - right_fold.top()).abs() <= px(0.5)
                    && (left_fold.bottom() - right_fold.bottom()).abs() <= px(0.5),
                "{theme}, UI {ui_font} pt, buffer {buffer_font} pt: left {left_fold:?}, right {right_fold:?}",
            );
            for (editor, visible_before, hidden_start, hidden_end, visible_after) in
                [(&lhs, 6, 7, 15, 15), (&rhs, 4, 5, 13, 13)]
            {
                assert_eq!(visible_context(editor, cx), folded_lines);
                assert!(displayed_row(editor, visible_before, cx).is_some());
                for hidden in hidden_start..hidden_end {
                    assert!(displayed_row(editor, hidden, cx).is_none());
                }
                assert!(displayed_row(editor, visible_after, cx).is_some());
            }
            let [preceding, following, tail, end] = shared_rows(cx);
            let block_row = preceding.next_row();
            for editor in [&lhs, &rhs] {
                let snapshot = editor.update(cx, |editor, cx| editor.display_snapshot(cx));
                let gap: Vec<_> = snapshot
                    .blocks_in_range(block_row..following)
                    .map(|(row, block)| (row, block.id(), block.height()))
                    .collect();
                assert!(
                    matches!(gap.as_slice(), [(row, BlockId::Custom(_), 1)] if *row == block_row),
                    "{theme}, UI {ui_font} pt, buffer {buffer_font} pt: expected one one-row fold, got {gap:?}",
                );
            }
            assert_eq!(preceding, before[0]);
            assert_eq!(following, block_row.next_row());
            assert_eq!(
                [following.0, tail.0, end.0],
                [before[1].0 - 7, before[2].0 - 7, before[3].0 - 7],
                "{theme}, UI {ui_font} pt, buffer {buffer_font} pt: eight text rows become one marker",
            );

            let reveal = if reveal_left { left_fold } else { right_fold };
            cx.simulate_click(reveal.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert!(cx.debug_bounds("split-context-fold-left").is_none());
            assert!(cx.debug_bounds("split-context-fold-right").is_none());
            assert_eq!(shared_rows(cx), before);
            for editor in [&lhs, &rhs] {
                assert_eq!(visible_context(editor, cx), all_lines);
            }

            cx.simulate_resize(gpui::size(px(290.), px(850.)));
            cx.run_until_parked();
            let toolbar = cx.debug_bounds("file-diff-toolbar").expect("diff toolbar");
            let context_button = cx
                .debug_bounds("file-diff-toggle-context")
                .expect("context button in the narrow toolbar");
            let unified_button = cx
                .debug_bounds("diff-style-unified")
                .expect("unified control");
            let numbers_button = cx
                .debug_bounds("file-diff-line-numbers")
                .expect("line numbers control");
            let whitespace_button = cx
                .debug_bounds("file-diff-whitespace")
                .expect("whitespace control in narrow toolbar");
            for control in [
                context_button,
                unified_button,
                numbers_button,
                whitespace_button,
            ] {
                assert!(
                    control.left() >= toolbar.left()
                        && control.right() <= toolbar.right()
                        && control.top() >= toolbar.top()
                        && control.bottom() <= toolbar.bottom(),
                    "{theme} ({ui_font} pt): control {control:?} clipped by {toolbar:?}",
                );
            }
            for expected in [&folded_lines, &all_lines] {
                cx.simulate_click(context_button.center(), gpui::Modifiers::none());
                cx.run_until_parked();
                for editor in [&lhs, &rhs] {
                    assert_eq!(&visible_context(editor, cx), expected);
                }
            }
            let inherited =
                [&lhs, &rhs].map(|pane| pane.read_with(cx, |pane, cx| pane.whitespace_setting(cx)));
            let cursor = rhs.read_with(cx, |editor, _| editor.selections.newest_anchor().head());
            cx.simulate_click(whitespace_button.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            let show = cx
                .debug_bounds("MENU_ITEM-Show Whitespaces")
                .expect("whitespace menu entry");
            cx.simulate_click(show.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            for pane in [&lhs, &rhs] {
                assert_eq!(
                    pane.read_with(cx, |pane, cx| pane.whitespace_setting(cx)),
                    ShowWhitespaceSetting::All
                );
            }
            cx.update(|window, cx| rhs.focus_handle(cx).focus(window, cx));
            cx.simulate_keystrokes("ctrl-alt-w");
            for pane in [&lhs, &rhs] {
                assert_eq!(
                    pane.read_with(cx, |pane, cx| pane.whitespace_setting(cx)),
                    ShowWhitespaceSetting::None
                );
            }
            cx.simulate_keystrokes("ctrl-alt-shift-w");
            assert_eq!(
                [&lhs, &rhs].map(|pane| pane.read_with(cx, |pane, cx| pane.whitespace_setting(cx))),
                inherited
            );
            assert_eq!(
                rhs.read_with(cx, |editor, _| editor.selections.newest_anchor().head()),
                cursor
            );
            cx.update(|window, cx| assert!(rhs.focus_handle(cx).is_focused(window)));

            let default = cx.update(|_, cx| EditorSettings::get_global(cx).gutter.line_numbers);
            let caret = rhs.read_with(cx, |editor, _| editor.selections.newest_anchor().head());
            cx.simulate_click(numbers_button.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            for editor in [&lhs, &rhs] {
                assert_eq!(
                    editor.read_with(cx, |editor, cx| editor.line_numbers_enabled(cx)),
                    !default
                );
            }
            assert_eq!(
                rhs.read_with(cx, |editor, _| editor.selections.newest_anchor().head()),
                caret
            );
            cx.update(|window, cx| rhs.focus_handle(cx).focus(window, cx));
            cx.simulate_keystrokes("ctrl-alt-l");
            for editor in [&lhs, &rhs] {
                assert_eq!(
                    editor.read_with(cx, |editor, cx| editor.line_numbers_enabled(cx)),
                    default
                );
            }
            cx.update(|window, cx| {
                assert!(rhs.focus_handle(cx).is_focused(window));
                assert_eq!(EditorSettings::get_global(cx).gutter.line_numbers, default);
            });
            cx.simulate_resize(gpui::size(px(1280.), px(850.)));
            cx.run_until_parked();

            view.read_with(cx, |view, cx| {
                assert_eq!(view.old_buffer.read(cx).snapshot().text(), base);
                assert_eq!(view.new_buffer.read(cx).snapshot().text(), target);
            });
        }

        let editor = view.read_with(cx, |view, _| view.editor.clone());
        let default = rhs.read_with(cx, |editor, cx| editor.line_numbers_enabled(cx));
        cx.simulate_keystrokes("ctrl-alt-l");
        cx.simulate_keystrokes("ctrl-alt-w");
        let whitespace = editor
            .read_with(cx, |editor, cx| editor.whitespace_override(cx))
            .unwrap();
        for expected_split in [false, true] {
            editor.update_in(cx, |editor, window, cx| {
                editor.toggle_split(&editor::ToggleSplitDiff, window, cx);
            });
            cx.run_until_parked();
            editor.read_with(cx, |editor, cx| {
                assert_eq!(editor.is_split(), expected_split);
                assert_eq!(
                    editor.rhs_editor().read(cx).whitespace_setting(cx),
                    whitespace
                );
                if let Some(lhs) = editor.lhs_editor() {
                    assert_eq!(lhs.read(cx).whitespace_setting(cx), whitespace);
                }
                assert_eq!(
                    editor.rhs_editor().read(cx).line_numbers_enabled(cx),
                    !default
                );
                if let Some(lhs) = editor.lhs_editor() {
                    assert_eq!(lhs.read(cx).line_numbers_enabled(cx), !default);
                }
            });
        }
        let rebuilt_lhs = editor.read_with(cx, |editor, _| editor.lhs_editor().unwrap().clone());
        let prior_wrap = editor.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx));
        let inherited_wrap = rhs.read_with(cx, |editor, cx| {
            matches!(
                editor.buffer().read(cx).language_settings(cx).soft_wrap,
                SoftWrap::EditorWidth | SoftWrap::Bounded
            )
        });
        let tail_before = displayed_row(&rebuilt_lhs, 19, cx).unwrap();
        assert_eq!(displayed_row(&rhs, 20, cx), Some(tail_before));
        view.update(cx, |view, cx| view.toggle_soft_wrap(cx));
        cx.run_until_parked();
        assert_eq!(
            editor.read_with(cx, |editor, cx| editor.soft_wrap_enabled(cx)),
            !prior_wrap
        );
        let tail_after = displayed_row(&rebuilt_lhs, 19, cx).unwrap();
        assert!(
            tail_after > tail_before,
            "the long change must actually wrap"
        );
        assert_eq!(
            displayed_row(&rhs, 20, cx),
            Some(tail_after),
            "the shared tail stays aligned"
        );

        let other_diff = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/new.txt").into(),
                    path!("/test/old.txt").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.run_until_parked();
        assert_ne!(other_diff, view);
        assert_eq!(
            other_diff.read_with(cx, |view, cx| view.editor.read(cx).soft_wrap_enabled(cx)),
            inherited_wrap
        );
        assert_eq!(
            other_diff.read_with(cx, |view, cx| view.editor.read(cx).whitespace_override(cx)),
            None
        );
        assert_eq!(
            other_diff.read_with(cx, |view, cx| view.line_numbers.visible(cx)),
            default
        );
        // A retired tab's control must not change its display or the current tab.
        let peer_focus = other_diff.read_with(cx, |view, cx| view.focus_handle(cx));
        view.update_in(cx, |view, window, cx| {
            view.toggle_line_numbers(cx);
            view.toggle_soft_wrap(cx);
            view.set_whitespace(None, cx);
            view.dispatch_action(&GoToHunk, window, cx);
        });
        cx.run_until_parked();
        cx.update(|window, _| assert!(peer_focus.is_focused(window)));
        assert_eq!(
            view.read_with(cx, |view, cx| view.editor.read(cx).soft_wrap_enabled(cx)),
            !prior_wrap
        );
        assert_eq!(
            other_diff.read_with(cx, |view, cx| view.editor.read(cx).soft_wrap_enabled(cx)),
            inherited_wrap
        );
        assert_eq!(
            view.read_with(cx, |view, cx| view.editor.read(cx).whitespace_override(cx)),
            Some(whitespace)
        );
        assert_eq!(
            view.read_with(cx, |view, cx| view.line_numbers.visible(cx)),
            !default
        );
        assert_eq!(
            other_diff.read_with(cx, |view, cx| view.line_numbers.visible(cx)),
            default
        );
    }

    #[gpui::test]
    async fn test_file_diff_navigation_renders_bounds_and_contextual_shortcut(
        cx: &mut TestAppContext,
    ) {
        init_test(cx);
        editor::test::use_production_assets(cx);
        let fs = FakeFs::new(cx.executor());
        cx.update(|cx| <dyn Fs>::set_global(fs.clone(), cx));
        let context: String = (0..20).map(|row| format!("context {row}\n")).collect();
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({
                "old.txt": format!("start\nold first\n{context}old last\nend\n"),
                "new.txt": format!("start\nnew first\n{context}new last\nend\n"),
                "other": {
                    "old.txt": "start\nold peer\nend\n",
                    "new.txt": "start\nnew peer\nend\n",
                },
            }),
        )
        .await;
        let project = Project::test(fs, [path!("/test").as_ref()], cx).await;
        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project, window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());
        let view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/old.txt").into(),
                    path!("/test/new.txt").into(),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.simulate_resize(gpui::size(px(340.), px(640.)));
        let registry = cx.update(|_, cx| {
            let registry = theme::ThemeRegistry::global(cx);
            theme_settings::load_user_theme(
                &registry,
                include_bytes!("../../../assets/themes/islands/islands.json"),
            )
            .expect("bundled Islands themes");
            cx.bind_keys([gpui::KeyBinding::new(
                "f7",
                GoToHunk,
                Some("Editor && DiffEditor"),
            )]);
            registry
        });
        let availability = |cx: &gpui::VisualTestContext| {
            view.read_with(cx, |view, cx| view.editor.read(cx).diff_hunk_navigation(cx))
        };

        for (theme, rem, glyph_size, pitch) in [
            ("Islands Light", 13., 16., 26.),
            ("Islands Dark", 19.5, 24., 39.),
        ] {
            view.update_in(cx, |view, window, cx| {
                theme::GlobalTheme::update_theme(cx, registry.get(theme).unwrap());
                theme_settings::adjust_ui_font_size(cx, |_| px(rem));
                let editor = view.editor.read(cx).rhs_editor().clone();
                editor.update(cx, |editor, cx| {
                    editor.focus_handle(cx).focus(window, cx);
                    editor.go_to_singleton_buffer_point(Point::zero(), window, cx);
                });
            });
            cx.run_until_parked();
            assert_eq!(availability(cx), (false, true));

            let toolbar = cx.debug_bounds("file-diff-toolbar").unwrap();
            let status = cx.debug_bounds("diff-hunk-status").unwrap();
            let label = cx
                .debug_bounds("diff-hunk-status-2")
                .expect("two differences");
            let titles = cx.debug_bounds("diff-file-titles").unwrap();
            assert!(status.left() >= toolbar.left() && status.right() <= toolbar.right());
            assert!(status.bottom() <= titles.top());
            let inset = scaled(2.).to_pixels(px(rem));
            assert!((label.left() - status.left() - inset).abs() <= px(0.5));
            assert!((status.right() - label.right() - inset).abs() <= px(0.5));

            let previous = cx
                .debug_bounds("up-disabled-icon")
                .expect("unavailable previous");
            let next = cx.debug_bounds("down-icon").expect("available next");
            assert!((next.size.width - px(glyph_size)).abs() <= px(0.5));
            assert!((next.center().x - previous.center().x - px(pitch)).abs() <= px(0.5));

            cx.simulate_mouse_move(next.center(), None, gpui::Modifiers::none());
            cx.executor().advance_clock(Duration::from_secs(1));
            cx.run_until_parked();
            assert!(cx.debug_bounds("tooltip-header").is_some());
            assert!(cx.debug_bounds("KEY_BINDING-f7").is_some());

            cx.simulate_click(previous.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert_eq!(availability(cx), (false, true));
            cx.simulate_click(next.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert_eq!(availability(cx), (false, true), "first hunk");
            cx.simulate_keystrokes("f7");
            cx.run_until_parked();
            assert_eq!(availability(cx), (true, false), "last hunk");
            assert_eq!(cx.debug_bounds("up-icon"), Some(previous));
            assert_eq!(cx.debug_bounds("down-disabled-icon"), Some(next));
            cx.simulate_click(next.center(), gpui::Modifiers::none());
            cx.run_until_parked();
            assert_eq!(availability(cx), (true, false));
        }

        let original_cursor = view.read_with(cx, |view, cx| {
            view.editor
                .read(cx)
                .rhs_editor()
                .read(cx)
                .selections
                .newest_anchor()
                .head()
        });
        let peer = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    path!("/test/other/old.txt").into(),
                    path!("/test/other/new.txt").into(),
                    Some(Point::zero()),
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();
        cx.run_until_parked();
        assert!(cx.debug_bounds("diff-hunk-status-1").is_some());
        assert!(cx.debug_bounds("diff-hunk-status-2").is_none());
        let next = cx.debug_bounds("down-diff-action").unwrap();
        cx.simulate_click(next.center(), gpui::Modifiers::none());
        cx.run_until_parked();
        assert!(cx.debug_bounds("down-disabled-icon").is_some());
        peer.read_with(cx, |peer, cx| {
            assert_eq!(
                peer.editor.read(cx).diff_hunk_navigation(cx),
                (false, false)
            );
        });
        view.read_with(cx, |view, cx| {
            let editor = view.editor.read(cx).rhs_editor().read(cx);
            assert_eq!(editor.selections.newest_anchor().head(), original_cursor);
        });
    }

    #[gpui::test]
    async fn test_save_changes_in_diff_view(cx: &mut TestAppContext) {
        init_test(cx);

        let fs = FakeFs::new(cx.executor());
        fs.insert_tree(
            path!("/test"),
            serde_json::json!({
                "old_file.txt": "old line 1\nline 2\nold line 3\nline 4\n",
                "new_file.txt": "new line 1\nline 2\nnew line 3\nline 4\n"
            }),
        )
        .await;

        let project = Project::test(fs.clone(), ["/test".as_ref()], cx).await;

        let (multi_workspace, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi_workspace.read_with(cx, |mw, _| mw.workspace().clone());

        let diff_view = workspace
            .update_in(cx, |workspace, window, cx| {
                FileDiffView::open(
                    PathBuf::from(path!("/test/old_file.txt")),
                    PathBuf::from(path!("/test/new_file.txt")),
                    None,
                    workspace.weak_handle(),
                    window,
                    cx,
                )
            })
            .await
            .unwrap();

        diff_view.update_in(cx, |diff_view, window, cx| {
            diff_view.editor.update(cx, |splittable, cx| {
                splittable.rhs_editor().update(cx, |editor, cx| {
                    editor.insert("modified ", window, cx);
                });
            });
        });

        diff_view.update_in(cx, |diff_view, _, cx| {
            let buffer = diff_view.new_buffer.read(cx);
            assert!(buffer.is_dirty(), "Buffer should be dirty after edits");
        });

        let save_task = diff_view.update_in(cx, |diff_view, window, cx| {
            workspace::Item::save(
                diff_view,
                workspace::item::SaveOptions::default(),
                project.clone(),
                window,
                cx,
            )
        });

        save_task.await.expect("Save should succeed");

        let saved_content = fs.load(path!("/test/new_file.txt").as_ref()).await.unwrap();
        assert_eq!(
            saved_content,
            "modified new line 1\nline 2\nnew line 3\nline 4\n"
        );

        diff_view.update_in(cx, |diff_view, _, cx| {
            let buffer = diff_view.new_buffer.read(cx);
            assert!(!buffer.is_dirty(), "Buffer should not be dirty after save");
        });
    }
}
