//! Render the real Search Everywhere picker from two Shift taps using the desktop QA graph.
//! The macOS Metal backend needs the main thread. This is a separate, opt-in example.

#[cfg(not(target_os = "macos"))]
fn main() {
    eprintln!("This example requires macOS and Metal");
    std::process::exit(1);
}

#[cfg(target_os = "macos")]
use {
    anyhow::{Context as _, Result, ensure},
    assets::Assets,
    gpui::{
        AnyWindowHandle, AppContext as _, Bounds, Capslock, Modifiers, ModifiersChangedEvent,
        UpdateGlobal, VisualTestAppContext, WindowBounds, WindowOptions, point, px, size,
    },
    serde_json::json,
    settings::{
        BaseKeymap, DEFAULT_KEYMAP_PATH, KeymapFile, SPECIFIC_OVERRIDES_KEYMAP_PATH, Settings as _,
        SettingsStore,
    },
    std::{path::PathBuf, sync::Arc, time::Duration},
    theme::ActiveTheme as _,
    workspace::{AppState, MultiWorkspace, Workspace},
};

#[cfg(target_os = "macos")]
fn draw(cx: &mut VisualTestAppContext, handle: AnyWindowHandle) -> Result<()> {
    cx.run_until_parked();
    cx.update_window(handle, |_, window, cx| {
        window.refresh();
        window.draw(cx).clear(cx);
    })?;
    cx.run_until_parked();
    Ok(())
}

#[cfg(target_os = "macos")]
fn tap_shift(cx: &mut VisualTestAppContext, handle: AnyWindowHandle) {
    for modifiers in [Modifiers::shift(), Modifiers::none()] {
        cx.simulate_event(
            handle,
            ModifiersChangedEvent {
                modifiers,
                capslock: Capslock { on: false },
            },
        );
    }
}

#[cfg(target_os = "macos")]
fn search_focused(cx: &mut VisualTestAppContext, handle: AnyWindowHandle) -> Result<bool> {
    cx.update_window(handle, |_, window, _| {
        eprintln!("Focused key contexts: {:?}", window.context_stack());
        window
            .context_stack()
            .iter()
            .any(|context| context.contains("SearchEverywhere"))
    })
}

#[cfg(target_os = "macos")]
fn assert_scope(cx: &mut VisualTestAppContext, handle: AnyWindowHandle, scope: &str) -> Result<()> {
    let selector = format!("search-scope-{scope}");
    let tab = cx
        .debug_bounds(handle, &selector)?
        .context("Scope tab was not rendered")?;
    let marker = cx
        .debug_bounds(handle, "popup-selected-tab-marker")?
        .context("Selected scope marker was not rendered")?;
    let surface = cx
        .debug_bounds(handle, "popup-selected-tab-surface")?
        .context("The active Islands tab surface was not rendered")?;
    let field = cx
        .debug_bounds(handle, "search-everywhere-field")?
        .context("Search field was not rendered")?;
    let viewport = cx.update_window(handle, |_, window, _| window.viewport_size())?;
    ensure!(
        (marker.left() - tab.left()).abs() <= px(1.)
            && (marker.right() - tab.right()).abs() <= px(1.)
            && (marker.bottom() - tab.bottom()).abs() <= px(1.),
        "The selected marker {marker:?} is not on the {scope} tab {tab:?}"
    );
    let zoom = cx.update(|cx| theme::theme_settings(cx).ui_font_size(cx) / px(13.));
    ensure!(
        (surface.size.height - px(28. * zoom)).abs() <= px(1.)
            && (surface.left() - tab.left() - px(4. * zoom)).abs() <= px(1.)
            && (tab.right() - surface.right() - px(4. * zoom)).abs() <= px(1.)
            && (surface.center().y - tab.center().y).abs() <= px(1.),
        "Invalid {scope} surface {surface:?} in tab {tab:?} at zoom {zoom}"
    );
    ensure!(
        field.left() >= px(0.)
            && field.right() <= viewport.width
            && field.top() >= tab.bottom()
            && field.bottom() <= viewport.height
            && (field.center().x - viewport.width / 2.).abs() <= px(1.),
        "Picker {field:?} is not anchored under {tab:?} in viewport {viewport:?}"
    );
    Ok(())
}

#[cfg(target_os = "macos")]
fn main() -> Result<()> {
    let mut args = std::env::args_os().skip(1);
    let output = PathBuf::from(args.next().context("Expected a new output directory")?);
    let theme_name = match args.next().as_deref().and_then(|v| v.to_str()) {
        Some("dark") => "Islands Dark",
        Some("light") => "Islands Light",
        _ => anyhow::bail!("Expected dark or light"),
    };
    let font_size = match args.next().as_deref().and_then(|v| v.to_str()) {
        Some("100") => 13.0,
        Some("150") => 19.5,
        _ => anyhow::bail!("Expected 100 or 150"),
    };
    ensure!(
        args.next().is_none() && output.is_absolute(),
        "Unexpected arguments"
    );
    ensure!(
        std::env::var("ZED_STATELESS").as_deref() == Ok("1"),
        "A stateless QA profile is required"
    );
    std::fs::create_dir(&output)?;

    let mut cx = VisualTestAppContext::with_asset_source(
        gpui_platform::current_platform(false),
        Arc::new(Assets),
    );
    let result = render_scene(&mut cx, output, theme_name, font_size);
    if let Err(error) = &result {
        eprintln!("Search capture failed before shutdown: {error:#}");
    }
    // Let editor observers release their buffer handles while the workspace
    // and its dispatcher are still live, even when a scene assertion fails.
    for window in cx.read(|app| app.windows()) {
        if let Some(root) = window.downcast::<MultiWorkspace>() {
            let _ = root.update(&mut cx, |root, window, cx| {
                root.workspace().update(cx, |workspace, cx| {
                    workspace.close_all_items_and_panes(&Default::default(), window, cx);
                });
            });
            cx.run_until_parked();
            let _ = draw(&mut cx, window);
        }
        let _ = cx.update_window(window, |_, window, _| window.remove_window());
        cx.run_until_parked();
    }
    cx.update(|app| app.shutdown());
    cx.run_until_parked();
    result
}

#[cfg(target_os = "macos")]
fn render_scene(
    cx: &mut VisualTestAppContext,
    output: PathBuf,
    theme_name: &'static str,
    font_size: f32,
) -> Result<()> {
    let state = cx.update(|cx| -> Result<_> {
        Assets.load_fonts(cx)?;
        settings::init(cx);
        gpui_tokio::init(cx);
        release_channel::init(semver::Version::new(0, 0, 0), cx);
        let state = AppState::test(cx);
        AppState::set_global(state.clone(), cx);
        SettingsStore::update_global(cx, |store, cx| {
            store
                .set_user_settings(
                    &json!({
                        "theme": theme_name,
                        "base_keymap": "JetBrains",
                        "disable_ai": true,
                        "auto_update": false,
                        "enable_language_server": false,
                        "ui_font_size": font_size,
                        "buffer_font_size": font_size,
                    })
                    .to_string(),
                    cx,
                )
                .result()
        })?;
        theme_settings::init(theme::LoadThemes::All(Box::new(Assets)), cx);
        ensure!(
            cx.theme().name.as_ref() == theme_name,
            "The requested Islands theme did not load"
        );
        let fonts = theme::theme_settings(cx);
        ensure!(
            fonts.ui_font(cx).family.as_ref() == "Inter"
                && fonts.buffer_font(cx).family.as_ref() == "JetBrains Mono"
                && fonts.ui_font_size(cx) == px(font_size)
                && fonts.buffer_font_size(cx) == px(font_size),
            "Unexpected UI or buffer typography"
        );
        workspace::init(state.clone(), cx);
        command_palette::init(cx);
        editor::init(cx);
        project_symbols::init(cx);
        ensure!(
            *BaseKeymap::get_global(cx) == BaseKeymap::JetBrains,
            "Unexpected keymap"
        );
        // This small scene registers only a subset of the full application's actions.
        // Load their real bindings and reject a missing or overridden search binding below.
        for path in [
            Some(DEFAULT_KEYMAP_PATH),
            BaseKeymap::get_global(cx).asset_path(),
            Some(SPECIFIC_OVERRIDES_KEYMAP_PATH),
        ]
        .into_iter()
        .flatten()
        {
            cx.bind_keys(KeymapFile::load_asset_allow_partial_failure(path, cx)?);
        }
        Ok(state)
    })?;
    let fs = state.fs.as_fake();
    cx.foreground_executor.block_test(fs.insert_tree(
        "/checkout-ui",
        json!({
            "src": {
                "summary.ts": include_str!("../../../script/islands-fixture/summary.ts"),
                "order.ts": include_str!("../../../script/islands-fixture/order.ts"),
                "summary.test.ts": "export const total = 19;\n",
            },
            "README.md": "# Checkout UI\n",
        }),
    ));
    let project = cx.update(|cx| {
        project::Project::local(
            state.client.clone(),
            state.node_runtime.clone(),
            state.user_store.clone(),
            state.languages.clone(),
            state.fs.clone(),
            None,
            project::LocalProjectFlags {
                init_worktree_trust: false,
                ..Default::default()
            },
            cx,
        )
    });
    let handle = cx.update(|cx| {
        cx.open_window(
            WindowOptions {
                window_bounds: Some(WindowBounds::Windowed(Bounds {
                    origin: point(px(0.), px(0.)),
                    size: size(px(1280.), px(800.)),
                })),
                show: false,
                focus: false,
                ..Default::default()
            },
            |window, cx| {
                // MultiWorkspace installs the real Workspace key context and action listeners.
                // A standalone pane only exposes Pane and Editor in the dispatch path.
                let workspace =
                    cx.new(|cx| Workspace::new(None, project.clone(), state, window, cx));
                cx.new(|cx| MultiWorkspace::new(workspace, window, cx))
            },
        )
    })?;
    let add_tree = cx.update(|cx| {
        project.update(cx, |project, cx| {
            project.find_or_create_worktree(std::path::Path::new("/checkout-ui"), true, cx)
        })
    });
    cx.foreground_executor.block_test(add_tree)?;
    cx.run_until_parked();
    for file in ["order.ts", "summary.ts"] {
        let open = handle.update(cx, |root, window, cx| {
            root.workspace().update(cx, |workspace, cx| {
                workspace.open_abs_path(
                    PathBuf::from("/checkout-ui/src").join(file),
                    workspace::OpenOptions::default(),
                    window,
                    cx,
                )
            })
        })?;
        cx.foreground_executor.block_test(open)?;
        draw(cx, *handle)?;
    }
    let focus = handle.update(cx, |root, window, cx| -> Result<_> {
        let editor = root
            .workspace()
            .read(cx)
            .active_item_as::<editor::Editor>(cx)
            .context("No active editor")?;
        use gpui::Focusable as _;
        let focus = editor.focus_handle(cx);
        window.focus(&focus, cx);
        Ok(focus)
    })??;
    draw(cx, *handle)?;
    eprintln!("The fixture editor has rendered. Checking the active key binding.");
    let binding = cx.update_window(*handle, |_, window, _| -> Result<_> {
        ensure!(focus.is_focused(window), "The fixture editor lost focus");
        // Outside a key dispatch the transient context stack is empty. Resolve
        // the binding along the actual focused editor's rendered path.
        window
            .highest_precedence_binding_for_action_in(
                &project_symbols::search_everywhere::Toggle,
                &focus,
            )
            .with_context(|| format!("No search binding for {:?}", window.context_stack()))
    })??;
    ensure!(
        binding.keystrokes().len() == 2
            && binding
                .keystrokes()
                .iter()
                .all(|key| { key.key() == "shift" && *key.modifiers() == Modifiers::none() }),
        "Unexpected binding for Search Everywhere: {:?}",
        binding.keystrokes()
    );
    ensure!(!search_focused(cx, *handle)?, "Search opened without input");
    tap_shift(cx, *handle);
    draw(cx, *handle)?;
    ensure!(
        !search_focused(cx, *handle)?,
        "A single tap opened Search Everywhere"
    );
    cx.advance_clock(Duration::from_millis(80));
    tap_shift(cx, *handle);
    draw(cx, *handle)?;
    if !search_focused(cx, *handle)? {
        // Never include a diagnostic frame among the verified picker images.
        if let Ok(frame) = cx.capture_screenshot(*handle) {
            frame.save(output.join("unverified-focus.png"))?;
        }
        anyhow::bail!("Double Shift did not focus Search Everywhere");
    }
    cx.capture_screenshot(*handle)
        .context("Rendering the recent results on Metal")?
        .save(output.join("recent.png"))?;
    assert_scope(cx, *handle, "All")?;
    for (key, scope) in [
        ("tab", "Classes"),
        ("shift-tab", "All"),
        ("tab", "Classes"),
        ("tab", "Files"),
    ] {
        cx.simulate_keystrokes(*handle, key);
        draw(cx, *handle)?;
        assert_scope(cx, *handle, scope)?;
    }
    const TARGET: &str = "/checkout-ui/src/summary.test.ts";
    const QUERY: &str = "summary.test.ts";
    cx.simulate_input(*handle, QUERY);
    cx.advance_clock(Duration::from_millis(300));
    draw(cx, *handle)?;
    ensure!(search_focused(cx, *handle)?, "Typing lost the search field");
    cx.capture_screenshot(*handle)?
        .save(output.join("query.png"))?;
    cx.simulate_keystrokes(*handle, "escape");
    draw(cx, *handle)?;
    ensure!(
        !search_focused(cx, *handle)?,
        "Escape did not dismiss Search Everywhere"
    );
    ensure!(
        cx.update_window(*handle, |_, window, _| focus.is_focused(window))?,
        "Escape failed to return focus to the editor"
    );
    tap_shift(cx, *handle);
    draw(cx, *handle)?;
    cx.advance_clock(Duration::from_millis(80));
    tap_shift(cx, *handle);
    draw(cx, *handle)?;
    assert_scope(cx, *handle, "All")?;
    for scope in ["Classes", "Files"] {
        cx.simulate_keystrokes(*handle, "tab");
        draw(cx, *handle)?;
        assert_scope(cx, *handle, scope)?;
    }
    cx.simulate_input(*handle, QUERY);
    cx.advance_clock(Duration::from_millis(300));
    draw(cx, *handle)?;
    cx.simulate_keystrokes(*handle, "enter");
    draw(cx, *handle)?;
    ensure!(
        !search_focused(cx, *handle)?,
        "Enter did not confirm the search result"
    );
    handle.update(cx, |root, _, cx| -> Result<()> {
        let expected = project
            .read(cx)
            .project_path_for_absolute_path(std::path::Path::new(TARGET), cx)
            .context("Fixture search target is missing")?;
        ensure!(
            root.workspace()
                .read(cx)
                .active_item(cx)
                .and_then(|item| item.project_path(cx))
                == Some(expected),
            "Search did not open the matching, previously unopened file"
        );
        Ok(())
    })??;
    std::fs::write(
        output.join("result.json"),
        serde_json::to_vec_pretty(&json!({
            "theme": theme_name, "font_size": font_size, "keymap": "JetBrains",
            "binding": "shift shift", "single_tap_opens": false, "double_tap_opens": true,
            "query_input": QUERY, "escape_restores_focus": true,
            "scopes": ["All", "Classes", "All", "Classes", "Files"],
            "opened_fixture": "src/summary.test.ts",
        }))?,
    )?;
    Ok(())
}
