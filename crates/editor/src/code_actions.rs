use super::*;

impl Editor {
    /// Toggles an action selection menu for the latest selection.
    /// May show LSP code actions, code lens' command, runnables and potentially more entities applicable as actions.
    /// Previous menu toggled with this method will be closed.
    pub fn toggle_code_actions(
        &mut self,
        action: &ToggleCodeActions,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.runnables_for_selection_toggle = Task::ready(());
        let quick_launch = action.quick_launch;
        let mut context_menu = self.context_menu.borrow_mut();
        if let Some(CodeContextMenu::CodeActions(code_actions)) = context_menu.as_ref() {
            if code_actions.deployed_from == action.deployed_from {
                // Toggle if we're selecting the same one
                *context_menu = None;
                cx.notify();
                return;
            } else {
                // Otherwise, clear it and start a new one
                *context_menu = None;
                cx.notify();
            }
        }
        drop(context_menu);
        let snapshot = self.snapshot(window, cx);
        let deployed_from = action.deployed_from.clone();
        let action = action.clone();
        self.completion_tasks.clear();
        self.discard_edit_prediction(EditPredictionDiscardReason::Ignored, cx);

        let multibuffer_point = match &action.deployed_from {
            Some(CodeActionSource::Indicator(row)) | Some(CodeActionSource::RunMenu(row)) => {
                DisplayPoint::new(*row, 0).to_point(&snapshot)
            }
            _ => self
                .selections
                .newest::<Point>(&snapshot.display_snapshot)
                .head(),
        };
        let Some((buffer, buffer_row)) = snapshot
            .buffer_snapshot()
            .buffer_line_for_row(MultiBufferRow(multibuffer_point.row))
            .and_then(|(buffer_snapshot, range)| {
                self.buffer()
                    .read(cx)
                    .buffer(buffer_snapshot.remote_id())
                    .map(|buffer| (buffer, range.start.row))
            })
        else {
            return;
        };
        let buffer_id = buffer.read(cx).remote_id();
        let tasks = self
            .runnables
            .runnables((buffer_id, buffer_row))
            .map(|t| Arc::new(t.to_owned()));

        let project = self.project.clone();
        let runnable_task = match deployed_from {
            Some(CodeActionSource::Indicator(_)) => Task::ready(Ok(Default::default())),
            _ => {
                let mut task_context_task = Task::ready(Ok(None));
                let workspace = self.workspace().map(|w| w.downgrade());
                if let Some(tasks) = &tasks
                    && let Some(project) = project
                {
                    task_context_task =
                        Self::build_tasks_context(&project, &buffer, buffer_row, tasks, cx);
                }

                cx.spawn_in(window, {
                    let buffer = buffer.clone();
                    async move |editor, cx| {
                        let task_context = match workspace {
                            Some(ws) => task_context_task
                                .await
                                .notify_workspace_async_err(ws, cx)
                                .flatten(),
                            None => task_context_task.await.ok().flatten(),
                        };

                        let resolved_tasks =
                            tasks
                                .zip(task_context.clone())
                                .map(|(tasks, task_context)| ResolvedTasks {
                                    templates: tasks.resolve(&task_context).collect(),
                                    position: snapshot.buffer_snapshot().anchor_before(Point::new(
                                        multibuffer_point.row,
                                        tasks.column,
                                    )),
                                });
                        let debug_scenarios = editor
                            .update(cx, |editor, cx| {
                                editor.debug_scenarios(&resolved_tasks, &buffer, cx)
                            })?
                            .await;
                        anyhow::Ok((resolved_tasks, debug_scenarios, task_context))
                    }
                })
            }
        };

        let toggle_menu = async move |editor: WeakEntity<Self>, cx: &mut AsyncWindowContext| {
            let (resolved_tasks, debug_scenarios, task_context) = runnable_task.await?;

            let code_actions = if let Some(CodeActionSource::RunMenu(_)) = &deployed_from {
                None
            } else {
                editor.update(cx, |editor, _cx| match &editor.code_actions_for_selection {
                    CodeActionsForSelection::None => None,
                    CodeActionsForSelection::Fetching(task) => Some(task.clone()),
                    CodeActionsForSelection::Ready(action_fetch_ready) => {
                        Some(Task::ready(Some(action_fetch_ready.clone())).shared())
                    }
                })?
            };
            let code_actions = match code_actions {
                Some(code_actions) => code_actions
                    .await
                    .filter(|ActionFetchReady { location, .. }| {
                        let snapshot = location.buffer.read_with(cx, |buffer, _| buffer.snapshot());
                        let point_range = location.range.to_point(&snapshot);
                        (point_range.start.row..=point_range.end.row).contains(&buffer_row)
                    })
                    .map(|ActionFetchReady { actions, .. }| actions),
                None => None,
            };

            editor
                .update_in(cx, |editor, window, cx| {
                    let spawn_straight_away = quick_launch
                        && resolved_tasks
                            .as_ref()
                            .is_some_and(|tasks| tasks.templates.len() == 1)
                        && code_actions
                            .as_ref()
                            .is_none_or(|actions| actions.is_empty())
                        && debug_scenarios.is_empty();

                    crate::hover_popover::hide_hover(editor, cx);
                    let actions = CodeActionContents::new(
                        resolved_tasks,
                        code_actions,
                        debug_scenarios,
                        task_context.unwrap_or_default(),
                    );

                    // Don't show the menu if there are no actions available
                    if actions.is_empty() {
                        cx.notify();
                        return Task::ready(Ok(()));
                    }

                    *editor.context_menu.borrow_mut() =
                        Some(CodeContextMenu::CodeActions(CodeActionsMenu {
                            buffer,
                            actions,
                            selected_item: Default::default(),
                            scroll_handle: UniformListScrollHandle::default(),
                            deployed_from,
                            refactor_selection: None,
                        }));
                    cx.notify();
                    if spawn_straight_away
                        && let Some(task) = editor.confirm_code_action(
                            &ConfirmCodeAction { item_ix: Some(0) },
                            window,
                            cx,
                        )
                    {
                        return task;
                    }

                    Task::ready(Ok(()))
                })?
                .await
        };
        self.runnables_for_selection_toggle = cx.spawn_in(window, async move |editor, cx| {
            if let Err(error) = toggle_menu(editor, cx).await {
                log::error!("failed to toggle code actions: {error:#}");
            }
        });
    }

    pub(super) fn refactor_this(
        &mut self,
        _: &RefactorThis,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        if self.read_only(cx) || self.workspace().is_none() {
            return;
        }

        self.runnables_for_selection_toggle = Task::ready(());
        if let Some(CodeContextMenu::CodeActions(menu)) = self.hide_context_menu(window, cx)
            && menu.deployed_from == Some(CodeActionSource::RefactorThis)
        {
            return;
        }
        crate::hover_popover::hide_hover(self, cx);
        self.discard_edit_prediction(EditPredictionDiscardReason::Ignored, cx);

        let selection = *self.selections.newest_anchor();
        let rename_target = self.rename_target_anchor(&selection, cx);
        let multibuffer = self.buffer.read(cx);
        let Some((buffer, start)) = multibuffer.text_anchor_for_position(selection.start, cx)
        else {
            return;
        };
        let Some((end_buffer, end)) = multibuffer.text_anchor_for_position(selection.end, cx)
        else {
            return;
        };
        if buffer != end_buffer {
            return;
        }

        let prepare_rename = self
            .semantics_provider
            .as_ref()
            .zip(multibuffer.text_anchor_for_position(rename_target, cx))
            .filter(|(_, (target_buffer, _))| *target_buffer == buffer)
            .map(|(provider, (_, target))| provider.range_for_rename(&buffer, target, cx));
        let buffer_version = buffer.read(cx).version();
        let buffer_path = buffer.read(cx).project_path(cx);
        let project = self.project.clone();
        let refactorings = project.as_ref().map(|project| {
            project.update(cx, |project, cx| {
                project.code_actions(
                    &buffer,
                    start..end,
                    Some(vec![lsp::CodeActionKind::REFACTOR]),
                    cx,
                )
            })
        });

        self.runnables_for_selection_toggle = cx.spawn_in(window, async move |editor, cx| {
            let (rename, actions) = future::join(
                async {
                    match prepare_rename {
                        Some(task) => task.await.log_err().flatten().is_some(),
                        None => false,
                    }
                },
                async {
                    match refactorings {
                        Some(task) => task.await.log_err().flatten().unwrap_or_default(),
                        None => Vec::new(),
                    }
                },
            )
            .await;

            let available = project
                .map(|project| {
                    let provider: Rc<dyn CodeActionProvider> = Rc::new(project);
                    actions
                        .into_iter()
                        .filter(|action| {
                            let project::LspAction::Action(action) = &action.lsp_action else {
                                return false;
                            };
                            action.disabled.is_none()
                                && action.kind.as_ref().is_some_and(|kind| {
                                    kind.as_str() == "refactor"
                                        || kind.as_str().starts_with("refactor.")
                                })
                        })
                        .map(|action| AvailableCodeAction {
                            action,
                            provider: provider.clone(),
                        })
                        .collect()
                })
                .unwrap_or_default();
            editor
                .update_in(cx, |editor, window, cx| {
                    if *editor.selections.newest_anchor() != selection
                        || buffer.read(cx).version() != buffer_version
                        || buffer.read(cx).project_path(cx) != buffer_path
                        || !editor.focus_handle.is_focused(window)
                        || editor.read_only(cx)
                        || editor.context_menu.borrow().is_some()
                    {
                        return;
                    }

                    let actions = CodeActionContents::for_refactoring(available, rename);
                    if actions.is_empty() {
                        if let Some(workspace) = editor.workspace() {
                            workspace.update(cx, |workspace, cx| {
                                workspace.show_toast(
                                    Toast::new(
                                        NotificationId::unique::<RefactorThis>(),
                                        "No refactorings available here",
                                    ),
                                    cx,
                                );
                            });
                        }
                        return;
                    }

                    *editor.context_menu.borrow_mut() =
                        Some(CodeContextMenu::CodeActions(CodeActionsMenu {
                            buffer,
                            actions,
                            selected_item: 0,
                            scroll_handle: UniformListScrollHandle::default(),
                            deployed_from: Some(CodeActionSource::RefactorThis),
                            refactor_selection: Some((selection, buffer_version, buffer_path)),
                        }));
                    cx.notify();
                })
                .log_err();
        });
    }

    pub fn confirm_code_action(
        &mut self,
        action: &ConfirmCodeAction,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Option<Task<Result<()>>> {
        if self.read_only(cx) {
            return None;
        }

        let actions_menu =
            if let CodeContextMenu::CodeActions(menu) = self.hide_context_menu(window, cx)? {
                menu
            } else {
                return None;
            };

        if let Some((selection, version, path)) = &actions_menu.refactor_selection
            && (*self.selections.newest_anchor() != *selection
                || actions_menu.buffer.read(cx).version() != *version
                || actions_menu.buffer.read(cx).project_path(cx) != *path
                || !self.focus_handle.is_focused(window))
        {
            return None;
        }
        let refactor = actions_menu.refactor_selection.is_some();
        let action_ix = action.item_ix.unwrap_or(actions_menu.selected_item);
        let action = actions_menu.actions.get(action_ix)?;
        let title = action.label();
        let runnable_task_key =
            self.runnable_task_key_for_source(&actions_menu.deployed_from, window, cx);
        let buffer = actions_menu.buffer;
        let workspace = self.workspace()?;

        match action {
            CodeActionsItem::Rename => self.rename(&Rename, window, cx),
            CodeActionsItem::Task(task_source_kind, resolved_task) => {
                if let Some(key) = runnable_task_key {
                    self.track_runnable_task(key, &resolved_task, &workspace, cx);
                }
                workspace.update(cx, |workspace, cx| {
                    workspace.schedule_resolved_task(
                        task_source_kind,
                        resolved_task,
                        false,
                        window,
                        cx,
                    );
                    Some(Task::ready(Ok(())))
                })
            }
            CodeActionsItem::CodeAction { action, provider } => {
                if matches!(
                    code_lens::client_command(&action, &workspace, cx),
                    Some(language::ClientCommand::SelectRefactorTarget),
                ) {
                    return Some(Self::confirm_refactor_with_target(
                        buffer,
                        workspace,
                        *self.selections.newest_anchor(),
                        action,
                        provider,
                        window,
                        cx,
                    ));
                }
                if code_lens::try_handle_client_command(&action, self, &workspace, window, cx) {
                    return Some(Task::ready(Ok(())));
                }

                let (apply_code_action, request) = if refactor {
                    let (request, scope) = self.begin_refactor_request(window);
                    (
                        provider.apply_refactoring(buffer, action, scope, window, cx),
                        Some(request),
                    )
                } else {
                    (
                        provider.apply_code_action(buffer, action, true, window, cx),
                        None,
                    )
                };
                let workspace = workspace.downgrade();
                Some(cx.spawn_in(window, async move |editor, cx| {
                    let result = apply_code_action.await;
                    if let Some(request) = request
                        && !editor.update_in(cx, |editor, window, _| {
                            editor.finish_refactor_request(&request)
                                && editor.focus_handle.is_focused(window)
                        })?
                    {
                        return Ok(());
                    }
                    let project_transaction = result?;
                    Self::open_project_transaction(
                        &editor,
                        workspace,
                        project_transaction,
                        title,
                        cx,
                    )
                    .await
                }))
            }
            CodeActionsItem::DebugScenario(scenario) => {
                let context = actions_menu.actions.context.into();

                workspace.update(cx, |workspace, cx| {
                    dap::send_telemetry(&scenario, TelemetrySpawnLocation::Gutter, cx);
                    workspace.start_debug_session(
                        scenario,
                        context,
                        Some(buffer),
                        None,
                        window,
                        cx,
                    );
                });
                Some(Task::ready(Ok(())))
            }
        }
    }

    fn confirm_refactor_with_target(
        buffer: Entity<Buffer>,
        workspace: Entity<Workspace>,
        selection: Selection<Anchor>,
        mut action: CodeAction,
        provider: Rc<dyn CodeActionProvider>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Task<Result<()>> {
        let project = workspace.read(cx).project().clone();
        let source = buffer.read(cx);
        let source_version = source.version();
        let Some((source_path, original)) = source.file().and_then(|file| {
            let path = ProjectPath::from_file(file.as_ref(), cx);
            let original = RefactorFile::for_path(project.read(cx), &path, cx)?;
            Some((path, original))
        }) else {
            return Task::ready(Err(anyhow!("The source file is no longer in the project")));
        };
        if let Err(error) = validate_move_command_source(action.lsp_action.command(), &original) {
            return Task::ready(Err(error));
        }
        let local_fs = project
            .read(cx)
            .is_local()
            .then(|| project.read(cx).fs().clone());
        let destination = workspace.update(cx, |workspace, cx| {
            workspace.prompt_for_open_path(
                gpui::PathPromptOptions {
                    files: true,
                    directories: false,
                    multiple: false,
                    prompt: Some("Select refactoring destination".into()),
                },
                project::DirectoryLister::Project(project.clone()),
                window,
                cx,
            )
        });
        let workspace = workspace.downgrade();
        cx.spawn_in(window, async move |editor, cx| {
            let Ok(Some(paths)) = destination.await else {
                return Ok(());
            };
            let [destination] = paths.as_slice() else {
                return Ok(());
            };
            let active_editor = |window: &Window, cx: &App| {
                let current = window.root::<workspace::MultiWorkspace>().flatten()?;
                let expected = workspace.upgrade()?;
                if current.read(cx).workspace() != &expected {
                    return None;
                }
                let active = expected.read(cx).active_item_as::<Editor>(cx)?;
                (editor.upgrade().as_ref() == Some(&active)).then_some(active)
            };
            let source_is_active = |window: &Window, cx: &App| {
                active_editor(window, cx)
                    .is_some_and(|active| *active.read(cx).selections.newest_anchor() == selection)
            };
            let Some((target_path, target)) = cx.update(|window, cx| {
                if !source_is_active(window, cx) {
                    return Ok(None);
                }
                let project = project.read(cx);
                let destination = util::paths::SanitizedPath::new(destination);
                let path = project
                    .worktrees(cx)
                    .filter_map(|root| {
                        let root = root.read(cx);
                        let absolute = root.abs_path();
                        let relative = root
                            .path_style()
                            .strip_prefix(destination.as_ref(), absolute.as_ref())?;
                        Some((
                            absolute.as_os_str().len(),
                            ProjectPath {
                                worktree_id: root.id(),
                                path: relative.into_arc(),
                            },
                        ))
                    })
                    .max_by_key(|(root_len, _)| *root_len)
                    .map(|(_, path)| path)
                    .context("Choose a destination file in the project")?;
                let target = RefactorFile::for_path(project, &path, cx)
                    .context("Choose an existing destination file")?;
                anyhow::ensure!(
                    target.canonical_path() != original.canonical_path(),
                    "Choose a destination different from the source file"
                );
                Ok::<_, anyhow::Error>(Some((path, target)))
            })??
            else {
                return Ok(());
            };
            if let Some(fs) = local_fs {
                let (source, destination) = futures::try_join!(
                    original.resolve_local(fs.as_ref()),
                    target.resolve_local(fs.as_ref()),
                )?;
                anyhow::ensure!(
                    source != destination,
                    "Choose a destination different from the source file"
                );
            }
            let destination_buffer = cx
                .update(|_, cx| {
                    project.update(cx, |project, cx| {
                        project.open_buffer(target_path.clone(), cx)
                    })
                })?
                .await?;
            let apply_code_action = cx.update(|window, cx| {
                if !source_is_active(window, cx) {
                    return Ok(None);
                }
                let source = buffer.read(cx);
                let project = project.read(cx);
                anyhow::ensure!(
                    editor.upgrade().is_some_and(|editor| {
                        let editor = editor.read(cx);
                        !editor.read_only(cx)
                            && editor.buffer().read(cx).buffer(source.remote_id()).as_ref()
                                == Some(&buffer)
                    }) && source.version() == source_version
                        && source.file().is_some_and(|file| {
                            ProjectPath::from_file(file.as_ref(), cx) == source_path
                        })
                        && RefactorFile::for_path(project, &source_path, cx).as_ref()
                            == Some(&original),
                    "The source file changed or moved while choosing a refactoring destination"
                );
                anyhow::ensure!(
                    RefactorFile::for_path(project, &target_path, cx).as_ref() == Some(&target),
                    "The destination changed while choosing a refactoring destination"
                );
                let command = action
                    .lsp_action
                    .command()
                    .cloned()
                    .context("Missing refactoring command")?;
                let title = action.lsp_action.title().to_owned();
                action.lsp_action = project::LspAction::Command(refactor_command_with_target(
                    command,
                    &target.absolute,
                )?);
                anyhow::ensure!(
                    destination_buffer.read(cx).project_path(cx).as_ref() == Some(&target_path),
                    "The opened refactoring destination is no longer the selected file"
                );
                let Some(editor) = editor.upgrade() else {
                    return Ok(None);
                };
                let (request, scope) =
                    editor.update(cx, |editor, _| editor.begin_refactor_request(window));
                let scope = scope.with_destination(destination_buffer, cx);
                Ok::<_, anyhow::Error>(Some((
                    provider.apply_refactoring(buffer, action, scope, window, cx),
                    title,
                    request,
                )))
            })??;
            let Some((transaction, title, request)) = apply_code_action else {
                return Ok(());
            };
            let transaction = transaction.await;
            if !editor.update_in(cx, |editor, window, _| {
                editor.finish_refactor_request(&request) && editor.focus_handle.is_focused(window)
            })? || !cx.update(|window, cx| active_editor(window, cx).is_some())?
            {
                return Ok(());
            }
            Self::open_project_transaction(&editor, workspace, transaction?, title, cx).await
        })
    }

    fn runnable_task_key_for_source(
        &self,
        source: &Option<CodeActionSource>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Option<(BufferId, BufferRow)> {
        let display_row = match source {
            Some(CodeActionSource::RunMenu(row)) => *row,
            _ => return None,
        };
        let snapshot = self.snapshot(window, cx);
        let multibuffer_row =
            MultiBufferRow(DisplayPoint::new(display_row, 0).to_point(&snapshot).row);
        let (buffer_snapshot, range) = snapshot
            .buffer_snapshot()
            .buffer_line_for_row(multibuffer_row)?;
        Some((buffer_snapshot.remote_id(), range.start.row))
    }

    pub fn code_actions_enabled_for_toolbar(&self, cx: &App) -> bool {
        !self.code_action_providers.is_empty()
            && EditorSettings::get_global(cx).toolbar.code_actions
    }

    pub fn has_available_code_actions_for_selection(&self) -> bool {
        if let CodeActionsForSelection::Ready(ready) = &self.code_actions_for_selection {
            !ready.actions.is_empty()
        } else {
            false
        }
    }

    pub fn context_menu(&self) -> &RefCell<Option<CodeContextMenu>> {
        &self.context_menu
    }

    pub(super) fn render_inline_code_actions(
        &self,
        icon_size: ui::IconSize,
        display_row: DisplayRow,
        is_active: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let show_tooltip = !self.context_menu_visible();
        IconButton::new("inline_code_actions", ui::IconName::BoltFilled)
            .icon_size(icon_size)
            .shape(ui::IconButtonShape::Square)
            .icon_color(ui::Color::Hidden)
            .toggle_state(is_active)
            .when(show_tooltip, |this| {
                this.tooltip({
                    let focus_handle = self.focus_handle.clone();
                    move |_window, cx| {
                        Tooltip::for_action_in(
                            "Toggle Code Actions",
                            &ToggleCodeActions {
                                deployed_from: None,
                                quick_launch: false,
                            },
                            &focus_handle,
                            cx,
                        )
                    }
                })
            })
            .on_click(cx.listener(move |editor, _: &ClickEvent, window, cx| {
                window.focus(&editor.focus_handle(cx), cx);
                editor.toggle_code_actions(
                    &crate::actions::ToggleCodeActions {
                        deployed_from: Some(crate::actions::CodeActionSource::Indicator(
                            display_row,
                        )),
                        quick_launch: false,
                    },
                    window,
                    cx,
                );
            }))
            .into_any_element()
    }

    pub(super) fn refresh_code_actions_for_selection(
        &mut self,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        self.code_actions_for_selection = CodeActionsForSelection::Fetching(
            cx.spawn_in(window, async move |editor, cx| {
                cx.background_executor()
                    .timer(CODE_ACTIONS_DEBOUNCE_TIMEOUT)
                    .await;

                let (start_buffer, start, _, end, _newest_selection) = editor
                    .update(cx, |editor, cx| {
                        let newest_selection = *editor.selections.newest_anchor();
                        if newest_selection.head().diff_base_anchor().is_some() {
                            return None;
                        }
                        let display_snapshot = editor.display_snapshot(cx);
                        let newest_selection_adjusted =
                            editor.selections.newest_adjusted(&display_snapshot);
                        let buffer = editor.buffer.read(cx);

                        let (start_buffer, start) =
                            buffer.text_anchor_for_position(newest_selection_adjusted.start, cx)?;
                        let (end_buffer, end) =
                            buffer.text_anchor_for_position(newest_selection_adjusted.end, cx)?;

                        Some((start_buffer, start, end_buffer, end, newest_selection))
                    })
                    .ok()
                    .flatten()
                    .filter(|(start_buffer, _, end_buffer, _, _)| start_buffer == end_buffer)?;

                let (providers, tasks) = editor
                    .update_in(cx, |editor, window, cx| {
                        let providers = editor.code_action_providers.clone();
                        let tasks = editor
                            .code_action_providers
                            .iter()
                            .map(|provider| {
                                provider.code_actions(&start_buffer, start..end, window, cx)
                            })
                            .collect::<Vec<_>>();
                        (providers, tasks)
                    })
                    .ok()?;

                let mut actions = Vec::new();
                for (provider, provider_actions) in
                    providers.into_iter().zip(future::join_all(tasks).await)
                {
                    if let Some(provider_actions) = provider_actions.log_err() {
                        actions.extend(provider_actions.into_iter().map(|action| {
                            AvailableCodeAction {
                                action,
                                provider: provider.clone(),
                            }
                        }));
                    }
                }

                editor
                    .update(cx, |editor, cx| {
                        let new_actions = if actions.is_empty() {
                            editor.code_actions_for_selection = CodeActionsForSelection::None;
                            None
                        } else {
                            let new_actions = ActionFetchReady {
                                location: Location {
                                    buffer: start_buffer,
                                    range: start..end,
                                },
                                actions: Rc::from(actions),
                            };
                            editor.code_actions_for_selection =
                                CodeActionsForSelection::Ready(new_actions.clone());
                            Some(new_actions)
                        };
                        cx.notify();
                        new_actions
                    })
                    .ok()
                    .flatten()
            })
            .shared(),
        );
    }

    fn debug_scenarios(
        &mut self,
        resolved_tasks: &Option<ResolvedTasks>,
        buffer: &Entity<Buffer>,
        cx: &mut App,
    ) -> Task<Vec<task::DebugScenario>> {
        maybe!({
            let project = self.project()?;
            let dap_store = project.read(cx).dap_store();
            let mut scenarios = vec![];
            let resolved_tasks = resolved_tasks.as_ref()?;
            let buffer = buffer.read(cx);
            let language = buffer.language()?;
            let debug_adapter = LanguageSettings::for_buffer(&buffer, cx)
                .debuggers
                .first()
                .map(SharedString::from)
                .or_else(|| language.config().debuggers.first().map(SharedString::from))?;

            dap_store.update(cx, |dap_store, cx| {
                for (_, task) in &resolved_tasks.templates {
                    let maybe_scenario = dap_store.debug_scenario_for_build_task(
                        task.original_task().clone(),
                        debug_adapter.clone().into(),
                        task.display_label().to_owned().into(),
                        cx,
                    );
                    scenarios.push(maybe_scenario);
                }
            });
            Some(cx.background_spawn(async move {
                futures::future::join_all(scenarios)
                    .await
                    .into_iter()
                    .flatten()
                    .collect::<Vec<_>>()
            }))
        })
        .unwrap_or_else(|| Task::ready(vec![]))
    }
}

#[derive(PartialEq, Eq)]
struct RefactorFile {
    absolute: std::path::PathBuf,
    canonical: Option<Arc<std::path::Path>>,
    entry_id: project::ProjectEntryId,
    inode: u64,
    mtime: Option<fs::MTime>,
}

impl RefactorFile {
    fn for_path(project: &Project, path: &ProjectPath, cx: &App) -> Option<Self> {
        let entry = project
            .entry_for_path(path, cx)
            .filter(|entry| entry.is_file())?;
        Some(Self {
            absolute: project.absolute_path(path, cx)?,
            canonical: entry.canonical_path.clone(),
            entry_id: entry.id,
            inode: entry.inode,
            mtime: entry.mtime,
        })
    }

    fn canonical_path(&self) -> &std::path::Path {
        self.canonical.as_deref().unwrap_or(&self.absolute)
    }

    async fn resolve_local(&self, fs: &dyn fs::Fs) -> Result<std::path::PathBuf> {
        let metadata = fs
            .metadata(&self.absolute)
            .await?
            .context("The refactoring file no longer exists")?;
        anyhow::ensure!(
            !metadata.is_dir && metadata.inode == self.inode && Some(metadata.mtime) == self.mtime,
            "The refactoring file changed while choosing a destination"
        );
        let canonical = fs.canonicalize(&self.absolute).await?;
        if let Some(original) = &self.canonical {
            anyhow::ensure!(
                canonical.as_path() == original.as_ref(),
                "The refactoring file moved while choosing a destination"
            );
        }
        Ok(canonical)
    }
}

fn validate_move_command_source(
    command: Option<&lsp::Command>,
    source: &RefactorFile,
) -> Result<()> {
    let source_uri = command
        .and_then(|command| command.arguments.as_ref())
        .and_then(|arguments| arguments.get(1))
        .and_then(|argument| argument.as_str())
        .context("The move command has no source URI")?;
    let path = source_uri
        .parse::<lsp::Uri>()?
        .to_file_path()
        .map_err(|()| anyhow!("The move command source is not a file URI"))?;
    let path = util::paths::SanitizedPath::new(&path);
    anyhow::ensure!(
        path.as_ref() == util::paths::SanitizedPath::new(&source.absolute).as_ref()
            || path.as_ref() == util::paths::SanitizedPath::new(source.canonical_path()).as_ref(),
        "The move command targets a different source file"
    );
    Ok(())
}

fn refactor_command_with_target(
    mut command: lsp::Command,
    target: &std::path::Path,
) -> Result<lsp::Command> {
    let path = target
        .to_str()
        .context("Unsupported destination file path")?;
    let arguments = command.arguments.get_or_insert_with(Vec::new);
    arguments.push(serde_json::Value::String(path.to_owned()));
    Ok(command)
}

#[cfg(test)]
#[test]
fn test_refactor_command_keeps_arguments_and_appends_destination() {
    let existing_args = vec![
        serde_json::json!({ "name": "Move to file" }),
        serde_json::json!("file:///workspace/packages/first/src/source.ts"),
        serde_json::json!({ "start": { "line": 0, "character": 17 } }),
    ];
    let command = lsp::Command {
        title: "Move to file".to_owned(),
        command: "_typescript.moveToFileRefactoring".to_owned(),
        arguments: Some(existing_args.clone()),
    };
    let destination = "/workspace/packages/second/src/target.ts";
    let command = refactor_command_with_target(command, std::path::Path::new(destination)).unwrap();
    let args = command.arguments.unwrap();
    assert_eq!(&args[..3], &existing_args);
    assert_eq!(args[3], serde_json::json!(destination));
}

#[cfg(test)]
mod refactor_target_tests {
    use super::*;
    use fs::Fs as _;
    use gpui::TestAppContext;
    use serde_json::json;
    use std::path::Path;
    use util::path;
    use workspace::MultiWorkspace;

    #[derive(Default)]
    struct RecordingProvider(RefCell<Vec<lsp::Command>>);

    impl CodeActionProvider for RecordingProvider {
        fn id(&self) -> Arc<str> {
            "record refactoring".into()
        }

        fn code_actions(
            &self,
            _: &Entity<Buffer>,
            _: Range<text::Anchor>,
            _: &mut Window,
            _: &mut App,
        ) -> Task<Result<Vec<CodeAction>>> {
            Task::ready(Ok(Vec::new()))
        }

        fn apply_code_action(
            &self,
            _: Entity<Buffer>,
            action: CodeAction,
            _: bool,
            _: &mut Window,
            _: &mut App,
        ) -> Task<Result<ProjectTransaction>> {
            self.0
                .borrow_mut()
                .push(action.lsp_action.command().unwrap().clone());
            Task::ready(Ok(ProjectTransaction::default()))
        }
    }

    #[gpui::test]
    async fn test_scoped_refactoring_commit_and_independent_server_edit(cx: &mut TestAppContext) {
        use crate::test::editor_lsp_test_context::EditorLspTestContext;
        use futures::{StreamExt, channel::oneshot};

        crate::editor_tests::init_test(cx, |_| {});
        let capabilities = lsp::ServerCapabilities {
            code_action_provider: Some(lsp::CodeActionProviderCapability::Options(
                lsp::CodeActionOptions {
                    resolve_provider: Some(true),
                    ..Default::default()
                },
            )),
            execute_command_provider: Some(lsp::ExecuteCommandOptions {
                commands: vec!["_typescript.moveToFileRefactoring".into()],
                ..Default::default()
            }),
            ..Default::default()
        };
        let mut cx = EditorLspTestContext::new_typescript(capabilities, cx).await;
        cx.set_state("export const vaˇlue = 1;");
        let project = cx.update_workspace(|workspace, _, _| workspace.project().clone());
        let source = cx.editor(|editor, _, cx| editor.buffer().read(cx).as_singleton().unwrap());
        let fs = project.read_with(&cx.cx.cx, |project, _| project.fs().clone());
        let destination_path = EditorLspTestContext::root_path()
            .join("dir")
            .join("target.ts");
        fs.as_fake()
            .insert_file(&destination_path, b"// target".to_vec())
            .await;
        let destination = project
            .update(&mut cx.cx.cx, |project, cx| {
                project.open_local_buffer(&destination_path, cx)
            })
            .await
            .unwrap();
        let dest_uri = lsp::Uri::from_file_path(&destination_path).unwrap();
        let source_uri = cx.buffer_lsp_url.clone();

        let mut requested = cx
            .lsp
            .set_request_handler::<lsp::request::CodeActionRequest, _, _>(|_, _| async {
                Ok(Some(vec![lsp::CodeActionOrCommand::CodeAction(
                    lsp::CodeAction {
                        title: "Move symbol".into(),
                        data: Some(json!({"move": true})),
                        ..Default::default()
                    },
                )]))
            });
        let actions = project.update(&mut cx.cx.cx, |project, cx| {
            project.code_actions(&source, 0..0, None, cx)
        });
        requested.next().await.unwrap();
        let action = actions.await.unwrap().unwrap().remove(0);

        let apply = |action, target: Option<Entity<Buffer>>, cx: &mut EditorLspTestContext| {
            cx.update_editor(|editor, window, cx| {
                let (_, scope) = editor.begin_refactor_request(window);
                let scope = match target {
                    Some(target) => scope.with_destination(target, cx),
                    None => scope,
                };
                project.update(cx, |project, cx| {
                    project.apply_code_action_with_scope(
                        source.clone(),
                        action,
                        true,
                        Some(scope),
                        cx,
                    )
                })
            })
        };
        let at_start = lsp::Range::new(lsp::Position::new(0, 0), lsp::Position::new(0, 0));
        // Exercise both buffers through the associated CodeAction resolve response.
        let workspace_edit = lsp::WorkspaceEdit::new(std::collections::HashMap::from([
            (
                source_uri,
                vec![lsp::TextEdit::new(at_start, "// moved\n".into())],
            ),
            (
                dest_uri.clone(),
                vec![lsp::TextEdit::new(at_start, "// received\n".into())],
            ),
        ]));

        for interruption in ["cancel", "switch", "source", "destination", "none"] {
            let (entered, pending) = oneshot::channel();
            let (reply, resume) = oneshot::channel();
            let mut entered = Some(entered);
            let mut resume = Some(resume);
            let workspace_edit = workspace_edit.clone();
            let _resolved = cx
                .lsp
                .set_request_handler::<lsp::request::CodeActionResolveRequest, _, _>(
                    move |mut action, _| {
                        let resume = resume.take().unwrap();
                        entered.take().unwrap().send(()).unwrap();
                        let workspace_edit = workspace_edit.clone();
                        async move {
                            resume.await.unwrap();
                            action.edit = Some(workspace_edit);
                            Ok(action)
                        }
                    },
                );
            let task = apply(action.clone(), Some(destination.clone()), &mut cx);
            pending.await.unwrap();
            match interruption {
                "cancel" => {
                    cx.update_editor(|editor, window, cx| editor.cancel(&Cancel, window, cx))
                }
                "switch" => cx.update_editor(|_, window, cx| window.blur(cx)),
                "source" => cx.update_buffer(|buffer, cx| {
                    buffer.edit([(0..0, "// typed\n")], None, cx);
                }),
                "destination" => destination.update(&mut cx.cx.cx, |buffer, cx| {
                    buffer.edit([(0..0, "// typed\n")], None, cx);
                }),
                _ => {}
            }
            reply.send(()).unwrap();
            let outcome = task.await;
            if interruption == "none" {
                let transaction = outcome.unwrap();
                assert!(
                    transaction.0.contains_key(&source) && transaction.0.contains_key(&destination)
                );
                assert!(cx.buffer_text().starts_with("// moved\n"));
                for buffer in [&source, &destination] {
                    buffer.update(&mut cx.cx.cx, |buffer, cx| {
                        buffer.undo(cx);
                    });
                }
            } else {
                assert!(outcome.is_err());
                assert!(!cx.buffer_text().starts_with("// moved\n"));
                assert!(
                    !destination
                        .read_with(&cx.cx.cx, |buffer, _| buffer.text())
                        .starts_with("// received\n")
                );
                match interruption {
                    "switch" => cx
                        .update_editor(|editor, window, cx| window.focus(&editor.focus_handle, cx)),
                    "source" => cx.update_buffer(|buffer, cx| {
                        buffer.undo(cx);
                    }),
                    "destination" => destination.update(&mut cx.cx.cx, |buffer, cx| {
                        buffer.undo(cx);
                    }),
                    _ => {}
                }
            }
            assert_eq!(cx.buffer_text(), "export const value = 1;");
            assert_eq!(
                destination.read_with(&cx.cx.cx, |buffer, _| buffer.text()),
                "// target"
            );
        }

        let mut command = action;
        command.resolved = true;
        command.lsp_action = project::LspAction::Command(lsp::Command {
            title: "Move symbol".into(),
            command: "_typescript.moveToFileRefactoring".into(),
            arguments: None,
        });
        let fake_server = cx.lsp.server.clone();
        let mut executed = cx
            .lsp
            .set_request_handler::<lsp::request::ExecuteCommand, _, _>(move |params, _| {
                assert_eq!(params.command, "_typescript.moveToFileRefactoring");
                let fake_server = fake_server.clone();
                let dest_uri = dest_uri.clone();
                async move {
                    let response = fake_server
                        .request::<lsp::request::ApplyWorkspaceEdit>(
                            lsp::ApplyWorkspaceEditParams {
                                label: Some("Independent server change".into()),
                                edit: lsp::WorkspaceEdit::new(std::collections::HashMap::from([(
                                    dest_uri,
                                    vec![lsp::TextEdit::new(at_start, "// independent\n".into())],
                                )])),
                            },
                            lsp::DEFAULT_LSP_REQUEST_TIMEOUT,
                        )
                        .await
                        .into_response()?;
                    assert!(response.applied);
                    Ok(None)
                }
            });
        let task = apply(command, Some(destination.clone()), &mut cx);
        executed.next().await.unwrap();
        assert!(task.await.unwrap().0.is_empty());
        assert_eq!(
            destination.read_with(&cx.cx.cx, |buffer, _| buffer.text()),
            "// independent\n// target"
        );
        destination.update(&mut cx.cx.cx, |buffer, cx| {
            buffer.undo(cx);
            assert_eq!(buffer.text(), "// target");
        });
    }

    #[gpui::test]
    async fn test_refactor_target_keeps_the_selected_worktree_and_rejects_stale_source(
        cx: &mut TestAppContext,
    ) {
        crate::editor_tests::init_test(cx, |_| {});
        cx.update(|cx| {
            cx.update_global::<settings::SettingsStore, _>(|store, cx| {
                store.update_user_settings(cx, |settings| {
                    settings.workspace.use_system_path_prompts = Some(true);
                });
            });
        });
        let fs = project::FakeFs::new(cx.executor());
        let left = Path::new(path!("/first checkout/repo"));
        let right = Path::new(path!("/second checkout/repo"));
        fs.insert_tree(left, json!({".git": {}, "target.ts": "export {};\n"}))
            .await;
        fs.add_linked_worktree_for_repo(
            &left.join(".git"),
            false,
            ::git::repository::Worktree {
                path: right.to_path_buf(),
                ref_name: Some("refs/heads/topic".into()),
                sha: "0123456789012345678901234567890123456789".into(),
                is_main: false,
                is_bare: false,
            },
        )
        .await;
        fs.insert_file(right.join("target.ts"), b"export {};\n".to_vec())
            .await;
        let source = left.join("source.ts");
        fs.insert_file(&source, b"export const value = 42;\n".to_vec())
            .await;
        let alias = right.join("alias.ts");
        fs.insert_symlink(&alias, source.clone()).await;
        let project = Project::test(fs.clone(), [left, right], cx).await;
        let buffer = project
            .update(cx, |project, cx| project.open_local_buffer(&source, cx))
            .await
            .unwrap();
        let (multi, cx) =
            cx.add_window_view(|window, cx| MultiWorkspace::test_new(project.clone(), window, cx));
        let workspace = multi.read_with(cx, |multi, _| multi.workspace().clone());
        let editor = cx.new_window_entity(|window, cx| {
            Editor::for_buffer(buffer.clone(), Some(project.clone()), window, cx)
        });
        workspace.update_in(cx, |workspace, window, cx| {
            workspace.add_item_to_active_pane(Box::new(editor.clone()), None, true, window, cx);
        });
        cx.focus(&editor);
        cx.run_until_parked();

        let provider = Rc::new(RecordingProvider::default());
        let start = |reported_source: &Path, cx: &mut gpui::VisualTestContext| {
            editor.update_in(cx, |editor, window, cx| {
                let buffer_snapshot = buffer.read(cx);
                let start = buffer_snapshot.anchor_before(0);
                let action = CodeAction {
                    server_id: lsp::LanguageServerId(1),
                    range: start..start,
                    lsp_action: project::LspAction::Command(lsp::Command {
                        title: "Move to file".into(),
                        command: "_typescript.moveToFileRefactoring".into(),
                        arguments: Some(vec![
                            json!({"name": "Move to file"}),
                            json!(lsp::Uri::from_file_path(reported_source).unwrap().as_str()),
                            json!({"start": {"line": 0, "character": 0}}),
                        ]),
                    }),
                    resolved: true,
                };
                Editor::confirm_refactor_with_target(
                    buffer.clone(),
                    workspace.clone(),
                    *editor.selections.newest_anchor(),
                    action,
                    provider.clone(),
                    window,
                    cx,
                )
            })
        };
        let target = right.join("target.ts");
        let task = start(&source, cx);
        let source_path = project.read_with(cx, |project, cx| {
            project.project_path_for_absolute_path(&source, cx).unwrap()
        });
        let target_path = project.read_with(cx, |project, cx| {
            project.project_path_for_absolute_path(&target, cx).unwrap()
        });
        project
            .update(cx, |project, cx| {
                project.move_worktree(target_path.worktree_id, source_path.worktree_id, cx)
            })
            .unwrap();
        cx.simulate_path_prompt_response(|_| Some(vec![target.clone()]));
        task.await.unwrap();
        assert_eq!(
            provider.0.borrow()[0].arguments.as_ref().unwrap()[3],
            json!(target)
        );
        cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));

        let task = start(&source, cx);
        cx.simulate_path_prompt_response(|_| None);
        task.await.unwrap();
        assert_eq!(provider.0.borrow().len(), 1);
        cx.update(|window, cx| assert!(editor.focus_handle(cx).is_focused(window)));

        let task = start(&source, cx);
        cx.simulate_path_prompt_response(|_| Some(vec![alias]));
        let error = task.await.unwrap_err();
        assert!(error.to_string().contains("different from the source file"));
        assert_eq!(provider.0.borrow().len(), 1);

        let other_source = right.join("source.ts");
        assert!(
            start(&other_source, cx)
                .await
                .unwrap_err()
                .to_string()
                .contains("different source file")
        );
        assert_eq!(provider.0.borrow().len(), 1);
        fs.insert_file(&other_source, b"export const value = 42;\n".to_vec())
            .await;
        let other_buffer = project
            .update(cx, |project, cx| {
                project.open_local_buffer(&other_source, cx)
            })
            .await
            .unwrap();
        let other_editor = cx.new_window_entity(|window, cx| {
            Editor::for_buffer(other_buffer, Some(project.clone()), window, cx)
        });
        let task = start(&source, cx);
        workspace.update_in(cx, |workspace, window, cx| {
            workspace.add_item_to_active_pane(
                Box::new(other_editor.clone()),
                None,
                true,
                window,
                cx,
            );
        });
        cx.focus(&other_editor);
        cx.simulate_path_prompt_response(|_| Some(vec![target.clone()]));
        task.await.unwrap();
        assert_eq!(provider.0.borrow().len(), 1);
        cx.update(|window, cx| assert!(other_editor.focus_handle(cx).is_focused(window)));
        workspace.update_in(cx, |workspace, window, cx| {
            workspace.activate_item(&editor, true, true, window, cx);
        });

        let task = start(&source, cx);
        let entry = project.read_with(cx, |project, cx| {
            project.entry_for_path(&source_path, cx).unwrap().id
        });
        let renamed = ProjectPath {
            worktree_id: source_path.worktree_id,
            path: util::rel_path::rel_path("renamed.ts").into(),
        };
        project
            .update(cx, |project, cx| {
                project.rename_entry(entry, renamed.clone(), cx)
            })
            .await
            .unwrap();
        cx.run_until_parked();
        cx.simulate_path_prompt_response(|_| Some(vec![target.clone()]));
        assert!(task.await.is_err());
        assert_eq!(provider.0.borrow().len(), 1);

        let task = start(&source, cx);
        let renamed = left.join("renamed.ts");
        fs.remove_file(&renamed, Default::default()).await.unwrap();
        fs.insert_file(renamed, b"export const replacement = true;\n".to_vec())
            .await;
        cx.simulate_path_prompt_response(|_| Some(vec![target]));
        assert!(task.await.is_err());
        assert_eq!(provider.0.borrow().len(), 1);
    }
}

pub trait CodeActionProvider {
    fn id(&self) -> Arc<str>;

    fn code_actions(
        &self,
        buffer: &Entity<Buffer>,
        range: Range<text::Anchor>,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<Vec<CodeAction>>>;

    fn apply_code_action(
        &self,
        buffer_handle: Entity<Buffer>,
        action: CodeAction,
        push_to_history: bool,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<ProjectTransaction>>;

    fn apply_refactoring(
        &self,
        buffer: Entity<Buffer>,
        action: CodeAction,
        _scope: project::lsp_command::RefactorScope,
        window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<ProjectTransaction>> {
        self.apply_code_action(buffer, action, true, window, cx)
    }
}

impl CodeActionProvider for Entity<Project> {
    fn id(&self) -> Arc<str> {
        "project".into()
    }

    fn code_actions(
        &self,
        buffer: &Entity<Buffer>,
        range: Range<text::Anchor>,
        _window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<Vec<CodeAction>>> {
        self.update(cx, |project, cx| {
            let code_lens_actions = if EditorSettings::get_global(cx).code_lens.show_in_menu() {
                Some(project.code_lens_actions(buffer, range.clone(), cx))
            } else {
                None
            };
            let code_actions = project.code_actions(buffer, range, None, cx);
            cx.background_spawn(async move {
                let code_lens_actions = match code_lens_actions {
                    Some(task) => task.await.context("code lens fetch")?.unwrap_or_default(),
                    None => Vec::new(),
                };
                let code_actions = code_actions
                    .await
                    .context("code action fetch")?
                    .unwrap_or_default();
                Ok(code_lens_actions.into_iter().chain(code_actions).collect())
            })
        })
    }

    fn apply_code_action(
        &self,
        buffer_handle: Entity<Buffer>,
        action: CodeAction,
        push_to_history: bool,
        _window: &mut Window,
        cx: &mut App,
    ) -> Task<Result<ProjectTransaction>> {
        self.update(cx, |project, cx| {
            project.apply_code_action(buffer_handle, action, push_to_history, cx)
        })
    }

    fn apply_refactoring(
        &self,
        buffer: Entity<Buffer>,
        action: CodeAction,
        scope: project::lsp_command::RefactorScope,
        _: &mut Window,
        cx: &mut App,
    ) -> Task<Result<ProjectTransaction>> {
        self.update(cx, |project, cx| {
            project.apply_code_action_with_scope(buffer, action, true, Some(scope), cx)
        })
    }
}
