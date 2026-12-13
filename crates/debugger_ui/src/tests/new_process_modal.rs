#![expect(clippy::result_large_err)]
use dap::DapRegistry;
use editor::Editor;
use gpui::{BackgroundExecutor, TestAppContext, VisualTestContext};
use project::{FakeFs, Fs as _, Project};
use serde_json::json;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use task::{
    DebugRequest, DebugScenario, LaunchRequest, SharedTaskContext, TaskContext, VariableName,
    ZedDebugConfig,
};
use text::Point;
use util::path;

use crate::NewProcessMode;
use crate::new_process_modal::NewProcessModal;
use crate::tests::{init_test, init_test_workspace};

#[gpui::test]
async fn test_debug_session_substitutes_variables_and_relativizes_paths(
    executor: BackgroundExecutor,
    cx: &mut TestAppContext,
) {
    init_test(cx);

    let fs = FakeFs::new(executor.clone());
    fs.insert_tree(
        path!("/project"),
        json!({
            "main.rs": "fn main() {}"
        }),
    )
    .await;

    let project = Project::test(fs, [path!("/project").as_ref()], cx).await;
    let workspace = init_test_workspace(&project, cx).await;
    let cx = &mut VisualTestContext::from_window(*workspace, cx);

    let test_variables = vec![(
        VariableName::WorktreeRoot,
        path!("/test/worktree/path").to_string(),
    )]
    .into_iter()
    .collect();

    let task_context: SharedTaskContext = TaskContext {
        cwd: None,
        task_variables: test_variables,
        project_env: Default::default(),
    }
    .into();

    let home_dir = paths::home_dir();

    let test_cases: Vec<(&'static str, &'static str)> = vec![
        // Absolute path - should not be relativized
        (
            path!("/absolute/path/to/program"),
            path!("/absolute/path/to/program"),
        ),
        // Relative path - should be prefixed with worktree root
        (
            format!(".{0}src{0}program", std::path::MAIN_SEPARATOR).leak(),
            path!("/test/worktree/path/src/program"),
        ),
        // Home directory path - should be expanded to full home directory path
        (
            format!("~{0}src{0}program", std::path::MAIN_SEPARATOR).leak(),
            home_dir
                .join("src")
                .join("program")
                .to_string_lossy()
                .to_string()
                .leak(),
        ),
        // Path with $ZED_WORKTREE_ROOT - should be substituted without double appending
        (
            format!(
                "$ZED_WORKTREE_ROOT{0}src{0}program",
                std::path::MAIN_SEPARATOR
            )
            .leak(),
            path!("/test/worktree/path/src/program"),
        ),
    ];

    let called_launch = Arc::new(AtomicBool::new(false));

    for (input_path, expected_path) in test_cases {
        let _subscription = project::debugger::test::intercept_debug_sessions(cx, {
            let called_launch = called_launch.clone();
            move |client| {
                client.on_request::<dap::requests::Launch, _>({
                    let called_launch = called_launch.clone();

                    move |_, args| {
                        let config = args.raw.as_object().unwrap();

                        assert_eq!(
                            config["program"].as_str().unwrap(),
                            expected_path,
                            "Program path was not correctly substituted for input: {}",
                            input_path
                        );

                        assert_eq!(
                            config["cwd"].as_str().unwrap(),
                            expected_path,
                            "CWD path was not correctly substituted for input: {}",
                            input_path
                        );

                        let expected_other_field = if input_path.contains("$ZED_WORKTREE_ROOT") {
                            input_path.replace("$ZED_WORKTREE_ROOT", path!("/test/worktree/path"))
                        } else {
                            input_path.to_string()
                        };

                        assert_eq!(
                            config["otherField"].as_str().unwrap(),
                            &expected_other_field,
                            "Other field was incorrectly modified for input: {}",
                            input_path
                        );

                        called_launch.store(true, Ordering::SeqCst);

                        Ok(())
                    }
                });
            }
        });

        let scenario = DebugScenario {
            adapter: "fake-adapter".into(),
            label: "test-debug-session".into(),
            build: None,
            config: json!({
                "request": "launch",
                "program": input_path,
                "cwd": input_path,
                "otherField": input_path
            }),
            tcp_connection: None,
        };

        workspace
            .update(cx, |multi, window, cx| {
                multi.workspace().update(cx, |workspace, cx| {
                    workspace.start_debug_session(
                        scenario,
                        task_context.clone(),
                        None,
                        None,
                        window,
                        cx,
                    );
                })
            })
            .unwrap();

        cx.run_until_parked();

        assert!(called_launch.load(Ordering::SeqCst));
        called_launch.store(false, Ordering::SeqCst);
    }
}

#[gpui::test]
async fn test_save_debug_scenario_to_file(executor: BackgroundExecutor, cx: &mut TestAppContext) {
    init_test(cx);

    let fs = FakeFs::new(executor.clone());
    fs.insert_tree(
        path!("/project"),
        json!({
            "main.rs": "fn main() {}"
        }),
    )
    .await;

    let project = Project::test(fs.clone(), [path!("/project").as_ref()], cx).await;
    let workspace = init_test_workspace(&project, cx).await;
    let cx = &mut VisualTestContext::from_window(*workspace, cx);

    workspace
        .update(cx, |multi, window, cx| {
            multi.workspace().update(cx, |workspace, cx| {
                NewProcessModal::show(workspace, window, NewProcessMode::Debug, None, cx);
            });
        })
        .unwrap();

    cx.run_until_parked();

    let modal = workspace
        .update(cx, |workspace, _, cx| {
            workspace.active_modal::<NewProcessModal>(cx)
        })
        .unwrap()
        .expect("Modal should be active");

    modal.update_in(cx, |modal, window, cx| {
        modal.set_configure("/project/main", "/project", false, window, cx);
        modal.save_debug_scenario(window, cx);
    });

    cx.executor().run_until_parked();

    let editor = workspace
        .update(cx, |workspace, _window, cx| {
            workspace.active_item_as::<Editor>(cx).unwrap()
        })
        .unwrap();

    let debug_json_content = fs
        .load(path!("/project/.zed/debug.json").as_ref())
        .await
        .expect("debug.json should exist")
        .lines()
        .filter(|line| !line.starts_with("//"))
        .collect::<Vec<_>>()
        .join("\n");

    let expected_content = indoc::indoc! {r#"
        [
          {
            "adapter": "fake-adapter",
            "label": "main (fake-adapter)",
            "request": "launch",
            "program": "/project/main",
            "cwd": "/project",
            "args": [],
            "env": {}
          }
        ]"#};

    pretty_assertions::assert_eq!(expected_content, debug_json_content);

    editor.update(cx, |editor, cx| {
        assert_eq!(
            editor
                .selections
                .newest::<Point>(&editor.display_snapshot(cx))
                .head(),
            Point::new(5, 2)
        )
    });

    modal.update_in(cx, |modal, window, cx| {
        modal.set_configure("/project/other", "/project", true, window, cx);
        modal.save_debug_scenario(window, cx);
    });

    cx.executor().run_until_parked();

    let expected_content = indoc::indoc! {r#"
        [
          {
            "adapter": "fake-adapter",
            "label": "main (fake-adapter)",
            "request": "launch",
            "program": "/project/main",
            "cwd": "/project",
            "args": [],
            "env": {}
          },
          {
            "adapter": "fake-adapter",
            "label": "other (fake-adapter)",
            "request": "launch",
            "program": "/project/other",
            "cwd": "/project",
            "args": [],
            "env": {}
          }
        ]"#};

    let debug_json_content = fs
        .load(path!("/project/.zed/debug.json").as_ref())
        .await
        .expect("debug.json should exist")
        .lines()
        .filter(|line| !line.starts_with("//"))
        .collect::<Vec<_>>()
        .join("\n");
    pretty_assertions::assert_eq!(expected_content, debug_json_content);
}

#[gpui::test]
async fn test_debug_modal_subtitles_with_multiple_worktrees(
    executor: BackgroundExecutor,
    cx: &mut TestAppContext,
) {
    init_test(cx);

    let fs = FakeFs::new(executor.clone());

    fs.insert_tree(
        path!("/workspace1"),
        json!({
            ".zed": {
                "debug.json": r#"[
                    {
                        "adapter": "fake-adapter",
                        "label": "Debug App 1",
                        "request": "launch",
                        "program": "./app1",
                        "cwd": "."
                    },
                    {
                        "adapter": "fake-adapter",
                        "label": "Debug Tests 1",
                        "request": "launch",
                        "program": "./test1",
                        "cwd": "."
                    }
                ]"#
            },
            "main.rs": "fn main() {}"
        }),
    )
    .await;

    let project = Project::test(fs.clone(), [path!("/workspace1").as_ref()], cx).await;

    let workspace = init_test_workspace(&project, cx).await;
    let cx = &mut VisualTestContext::from_window(*workspace, cx);

    workspace
        .update(cx, |multi, window, cx| {
            multi.workspace().update(cx, |workspace, cx| {
                NewProcessModal::show(workspace, window, NewProcessMode::Debug, None, cx);
            });
        })
        .unwrap();

    cx.run_until_parked();

    let modal = workspace
        .update(cx, |workspace, _, cx| {
            workspace.active_modal::<NewProcessModal>(cx)
        })
        .unwrap()
        .expect("Modal should be active");

    cx.executor().run_until_parked();

    let subtitles = modal.update_in(cx, |modal, _, cx| {
        modal.debug_picker_candidate_subtitles(cx)
    });

    assert_eq!(
        subtitles.as_slice(),
        [path!(".zed/debug.json"), path!(".zed/debug.json")]
    );
}

fn record_debug_launches(
    cx: &mut TestAppContext,
) -> (gpui::Subscription, Arc<Mutex<Vec<serde_json::Value>>>) {
    let launches = Arc::new(Mutex::new(Vec::new()));
    let intercept = project::debugger::test::intercept_debug_sessions(cx, {
        let launches = launches.clone();
        move |client| {
            let launches = launches.clone();
            client.on_request::<dap::requests::Launch, _>(move |_, args| {
                launches.lock().unwrap().push(args.raw.clone());
                Ok(())
            });
        }
    });
    (intercept, launches)
}

#[gpui::test]
async fn test_debug_picker_reruns_the_named_typescript_checkout(cx: &mut TestAppContext) {
    use std::path::Path;
    use util::rel_path::rel_path;

    init_test(cx);
    let fs = FakeFs::new(cx.executor());
    let first = Path::new(path!("/first checkout/repo"));
    let second = Path::new(path!("/second checkout/repo"));
    for (root, source) in [(first, "first"), (second, "second")] {
        fs.insert_tree(
            root,
            json!({
                ".zed": {
                    "debug.json": json!([{
                        "adapter": "fake-adapter",
                        "label": "Debug TypeScript",
                        "request": "launch",
                        "program": format!("$ZED_WORKTREE_ROOT{0}index.ts", std::path::MAIN_SEPARATOR),
                        "cwd": "$ZED_WORKTREE_ROOT",
                        "fixture": source,
                    }]).to_string(),
                },
                "index.ts": format!("export const checkout = '{source}';"),
            }),
        )
        .await;
    }

    let project = Project::test(fs, [first, second], cx).await;
    let [first_id, second_id] = project.read_with(cx, |project, cx| {
        [first, second].map(|root| {
            project
                .visible_worktrees(cx)
                .find(|worktree| worktree.read(cx).abs_path().as_ref() == root)
                .unwrap()
                .read(cx)
                .id()
        })
    });
    let window = init_test_workspace(&project, cx).await;
    let cx = &mut VisualTestContext::from_window(*window, cx);
    let workspace = window
        .read_with(cx, |multi, _| multi.workspace().clone())
        .unwrap();
    let open_editor = |worktree_id, cx: &mut VisualTestContext| {
        workspace.update_in(cx, |workspace, window, cx| {
            workspace.open_path((worktree_id, rel_path("index.ts")), None, true, window, cx)
        })
    };
    let _first_editor = open_editor(first_id, cx).await.unwrap();
    cx.run_until_parked();

    #[cfg(target_os = "macos")]
    {
        use gpui::Focusable as _;
        use settings::{KeymapFile, KeymapFileLoadResult};

        cx.update(|_, cx| {
            for source in [
                include_str!("../../../../assets/keymaps/default-macos.json"),
                include_str!("../../../../assets/keymaps/macos/jetbrains.json"),
                include_str!("../../../../assets/keymaps/specific-overrides-macos.json"),
            ] {
                match KeymapFile::load(source, cx) {
                    KeymapFileLoadResult::Success { key_bindings }
                    | KeymapFileLoadResult::SomeFailedToLoad { key_bindings, .. } => {
                        cx.bind_keys(key_bindings);
                    }
                    KeymapFileLoadResult::JsonParseFailure { error } => panic!("{error}"),
                }
            }
        });
        let editor_focus = cx.update(|_, cx| _first_editor.item_focus_handle(cx));
        let expect_mode = |cx: &mut VisualTestContext, expected| {
            cx.run_until_parked();
            cx.update(|window, cx| {
                let modal = workspace
                    .read(cx)
                    .active_modal::<NewProcessModal>(cx)
                    .unwrap();
                assert_eq!(modal.read(cx).mode_for_test(), expected);
                assert!(modal.focus_handle(cx).contains_focused(window, cx));
            });
        };
        cx.simulate_keystrokes("alt-shift-f10");
        expect_mode(cx, NewProcessMode::Task);
        cx.simulate_keystrokes("cmd-2");
        expect_mode(cx, NewProcessMode::Debug);
        cx.simulate_keystrokes("cmd-3");
        expect_mode(cx, NewProcessMode::Attach);
        cx.simulate_keystrokes("cmd-4");
        expect_mode(cx, NewProcessMode::Launch);
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        cx.update(|window, _| assert!(editor_focus.is_focused(window)));

        cx.simulate_keystrokes("ctrl-alt-f5");
        expect_mode(cx, NewProcessMode::Attach);
        cx.simulate_keystrokes("escape");
        cx.run_until_parked();
        cx.update(|window, cx| {
            assert!(
                workspace
                    .read(cx)
                    .active_modal::<NewProcessModal>(cx)
                    .is_none()
            );
            assert!(editor_focus.is_focused(window));
        });
    }

    let (_intercept, launches) = record_debug_launches(cx);
    let open_picker = |cx: &mut VisualTestContext| {
        #[cfg(target_os = "macos")]
        cx.simulate_keystrokes("shift-f9");
        #[cfg(not(target_os = "macos"))]
        cx.dispatch_action(crate::Start);
        cx.run_until_parked();
        workspace.read_with(cx, |workspace, cx| {
            workspace
                .active_modal::<NewProcessModal>(cx)
                .expect("Debug configuration picker")
        })
    };
    let folder = path!(".zed/debug.json");
    let [first_config, second_config] =
        [first, second].map(|root| root.join(folder).to_string_lossy().into_owned());
    let picker = open_picker(cx);
    picker.update_in(cx, |picker, window, cx| {
        let subtitles = picker.debug_picker_candidate_subtitles(cx);
        assert!(subtitles.contains(&first_config));
        assert!(subtitles.contains(&second_config));
        picker.select_debug_candidate_with_subtitle(&second_config, window, cx);
    });
    cx.dispatch_action(menu::Confirm);
    cx.run_until_parked();

    open_editor(second_id, cx).await.unwrap();
    open_editor(first_id, cx).await.unwrap();
    cx.run_until_parked();
    let history = open_picker(cx);
    let second_history = format!("in {}", second.display());
    history.update_in(cx, |picker, window, cx| {
        assert!(
            picker
                .debug_picker_candidate_subtitles(cx)
                .contains(&second_history)
        );
        picker.select_debug_candidate_with_subtitle(&second_history, window, cx);
    });
    cx.dispatch_action(menu::Confirm);
    cx.run_until_parked();

    {
        let captured = launches.lock().unwrap();
        assert_eq!(captured.len(), 2);
        for launch in captured.iter() {
            assert_eq!(launch["fixture"], "second");
            assert_eq!(launch["cwd"], second.to_string_lossy().as_ref());
            assert_eq!(
                launch["program"],
                second.join("index.ts").to_string_lossy().as_ref()
            );
        }
    }

    #[cfg(target_os = "macos")]
    {
        open_editor(first_id, cx).await.unwrap();
        cx.run_until_parked();
        let launch = open_picker(cx);
        cx.simulate_keystrokes("cmd-4");
        cx.run_until_parked();
        launch.update_in(cx, |launch, window, cx| {
            assert_eq!(launch.mode_for_test(), NewProcessMode::Launch);
            launch.set_configure("./index.ts", first.to_str().unwrap(), false, window, cx);
        });
        cx.simulate_keystrokes("enter");
        cx.run_until_parked();
        let captured = launches.lock().unwrap();
        assert_eq!(captured.len(), 3);
        assert_eq!(captured[2]["cwd"], first.to_string_lossy().as_ref());
        assert_eq!(
            captured[2]["program"],
            first.join("index.ts").to_string_lossy().as_ref()
        );
    }
}

#[gpui::test]
async fn reopened_debug_picker_selects_the_latest_available_homonym(cx: &mut TestAppContext) {
    use std::path::Path;

    init_test(cx);
    let fs = FakeFs::new(cx.executor());
    let first = Path::new(path!("/first checkout/repo"));
    let second = Path::new(path!("/second checkout/repo"));
    for root in [first, second] {
        fs.insert_tree(
            root,
            json!({
                ".zed": {
                    "debug.json": r#"[{
                        "adapter": "fake-adapter", "label": "Debug App",
                        "request": "launch", "program": "./app"
                    }]"#
                },
                "fixture.txt": "fixture"
            }),
        )
        .await;
    }

    let project = Project::test(fs, [first, second], cx).await;
    let (inventory, [first_id, second_id]) = project.read_with(cx, |project, cx| {
        let inventory = project
            .task_store()
            .read(cx)
            .task_inventory()
            .unwrap()
            .clone();
        let ids = [first, second].map(|root| {
            project
                .visible_worktrees(cx)
                .find(|worktree| worktree.read(cx).abs_path().as_ref() == root)
                .unwrap()
                .read(cx)
                .id()
        });
        (inventory, ids)
    });
    let missing_root = Path::new(path!("/unavailable checkout/repo"));
    inventory.update(cx, |inventory, _| {
        for (root, id, adapter) in [
            (first, Some(first_id), "fake-adapter"),
            (second, Some(second_id), "fake-adapter"),
            (missing_root, None, "unregistered-fixture-adapter"),
        ] {
            inventory.scenario_scheduled(
                DebugScenario {
                    adapter: adapter.into(),
                    label: "Debug App".into(),
                    build: None,
                    config: json!({"request": "launch", "program": root.join("app")}),
                    tcp_connection: None,
                },
                TaskContext {
                    task_variables: [(
                        VariableName::WorktreeRoot,
                        root.to_string_lossy().into_owned(),
                    )]
                    .into_iter()
                    .collect(),
                    ..Default::default()
                }
                .into(),
                id,
                None,
            );
        }
    });

    let window = init_test_workspace(&project, cx).await;
    let cx = &mut VisualTestContext::from_window(*window, cx);
    let workspace = window
        .read_with(cx, |multi, _| multi.workspace().clone())
        .unwrap();
    let (_intercept, launches) = record_debug_launches(cx);
    let open_picker = |cx: &mut VisualTestContext| {
        cx.dispatch_action(crate::Start);
        cx.run_until_parked();
        workspace
            .read_with(cx, |workspace, cx| {
                workspace.active_modal::<NewProcessModal>(cx)
            })
            .expect("Debug configuration picker")
    };
    let [first_history, second_history, unavailable_history] =
        [first, second, missing_root].map(|root| format!("in {}", root.display()));
    let picker = open_picker(cx);
    picker.update_in(cx, |picker, window, cx| {
        let subtitles = picker.debug_picker_candidate_subtitles(cx);
        assert!(subtitles.contains(&first_history));
        assert!(subtitles.contains(&second_history));
        assert!(!subtitles.contains(&unavailable_history));
        assert_eq!(
            picker.selected_debug_candidate_subtitle(cx).as_deref(),
            Some(second_history.as_str())
        );
        picker.select_debug_candidate_with_subtitle(&first_history, window, cx);
    });

    cx.dispatch_action(menu::Cancel);
    cx.run_until_parked();
    assert!(
        workspace
            .read_with(cx, |workspace, cx| workspace
                .active_modal::<NewProcessModal>(cx))
            .is_none()
    );
    let reopened = open_picker(cx);
    reopened.update_in(cx, |picker, _, cx| {
        assert_eq!(
            picker.selected_debug_candidate_subtitle(cx).as_deref(),
            Some(second_history.as_str())
        );
    });

    project.update(cx, |project, cx| project.remove_worktree(second_id, cx));
    cx.dispatch_action(menu::Confirm);
    cx.run_until_parked();
    assert_eq!(
        workspace.read_with(cx, |workspace, cx| workspace
            .active_modal::<NewProcessModal>(cx)),
        Some(reopened.clone())
    );
    assert!(launches.lock().unwrap().is_empty());
    reopened.update_in(cx, |picker, window, cx| {
        picker.select_debug_candidate_with_subtitle(&first_history, window, cx);
    });
    cx.dispatch_action(menu::Confirm);
    cx.run_until_parked();
    let captured = launches.lock().unwrap();
    assert_eq!(captured.len(), 1);
    assert_eq!(
        captured[0]["program"],
        first.join("app").to_string_lossy().as_ref()
    );
    inventory.read_with(cx, |inventory, _| {
        assert_eq!(
            inventory.last_scheduled_scenario().unwrap().1.worktree_id,
            Some(first_id)
        );
    });
}

#[gpui::test]
async fn test_dap_adapter_config_conversion_and_validation(cx: &mut TestAppContext) {
    init_test(cx);

    let mut expected_adapters = vec![
        "CodeLLDB",
        "Debugpy",
        "JavaScript",
        "Delve",
        "GDB",
        "fake-adapter",
    ];

    let adapter_names = cx.update(|cx| {
        let registry = DapRegistry::global(cx);
        registry.enumerate_adapters::<Vec<_>>()
    });

    let zed_config = ZedDebugConfig {
        label: "test_debug_session".into(),
        adapter: "test_adapter".into(),
        request: DebugRequest::Launch(LaunchRequest {
            program: "test_program".into(),
            cwd: None,
            args: vec![],
            env: Default::default(),
        }),
        stop_on_entry: Some(true),
    };

    for adapter_name in adapter_names {
        let adapter_str = adapter_name.to_string();
        if let Some(pos) = expected_adapters.iter().position(|&x| x == adapter_str) {
            expected_adapters.remove(pos);
        }

        let adapter = cx
            .update(|cx| {
                let registry = DapRegistry::global(cx);
                registry.adapter(adapter_name.as_ref())
            })
            .unwrap_or_else(|| panic!("Adapter {} should exist", adapter_name));

        let mut adapter_specific_config = zed_config.clone();
        adapter_specific_config.adapter = adapter_name.to_string().into();

        let debug_scenario = adapter
            .config_from_zed_format(adapter_specific_config)
            .await
            .unwrap_or_else(|_| {
                panic!(
                    "Adapter {} should successfully convert from Zed format",
                    adapter_name
                )
            });

        assert!(
            debug_scenario.config.is_object(),
            "Adapter {} should produce a JSON object for config",
            adapter_name
        );

        let request_type = adapter
            .request_kind(&debug_scenario.config)
            .await
            .unwrap_or_else(|_| {
                panic!(
                    "Adapter {} should validate the config successfully",
                    adapter_name
                )
            });

        match request_type {
            dap::StartDebuggingRequestArgumentsRequest::Launch => {}
            dap::StartDebuggingRequestArgumentsRequest::Attach => {
                panic!(
                    "Expected Launch request but got Attach for adapter {}",
                    adapter_name
                );
            }
        }
    }

    assert!(
        expected_adapters.is_empty(),
        "The following expected adapters were not found in the registry: {:?}",
        expected_adapters
    );
}
