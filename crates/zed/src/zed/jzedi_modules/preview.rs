use super::{ModulePanel, OpenModules, catalog::WEB};
use anyhow::{Context as _, Result, ensure};
use gpui::{AsyncApp, WindowHandle};
use std::{
    fs,
    io::Write as _,
    path::PathBuf,
    time::{Duration, Instant},
};
use workspace::MultiWorkspace;

pub(crate) async fn preview_modules(
    handle: WindowHandle<MultiWorkspace>,
    cx: &mut AsyncApp,
) -> Result<()> {
    let Some(directory) = std::env::var_os("JZEDI_MODULES_FIXTURE") else {
        return Ok(());
    };
    let root = PathBuf::from(directory).canonicalize()?;
    let profile = root.join("profile");
    let checkout = root.join("checkout");
    ensure!(
        root.parent() == Some(std::path::Path::new("/private/tmp"))
            && root
                .file_name()
                .and_then(|n| n.to_str())
                .is_some_and(|n| n.starts_with("jzedi-modules-"))
            && paths::data_dir().as_path() == profile
            && profile.canonicalize()? == profile
            && checkout.canonicalize()? == checkout
            && fs::read(checkout.join("apps/site/package.json"))? == b"{}",
        "Expected a temporary module fixture"
    );
    let mode = std::env::var("JZEDI_MODULES_STEP")?;
    let setting = match mode.as_str() {
        "disable" => Some(Some(false)),
        "reset" => Some(None),
        "inspect" | "open" => None,
        _ => anyhow::bail!("Unknown module preview step"),
    };
    let mut opening = None;
    let mut dispatched = false;
    let mut stage = "workspace";
    let mut initial_size = None;
    let mut applied = false;
    let deadline = Instant::now() + Duration::from_secs(30);
    while Instant::now() < deadline {
        cx.background_executor()
            .timer(Duration::from_millis(100))
            .await;
        gpui::AnyWindowHandle::from(handle).update(cx, |_, window, cx| {
            // The desktop compositor may throttle covered windows. Build the
            // dispatch tree before sending input to the editor or modal.
            window.draw(cx).clear(cx);
        })?;
        let result = handle.update(cx, |multi, window, cx| {
            let workspace = multi.workspace().read(cx);
            let mut trees = workspace.visible_worktrees(cx);
            stage = "checkout";
            let tree = trees.next()?;
            if trees.next().is_some()
                || tree.read(cx).abs_path().as_ref() != checkout.as_path()
                || workspace.database_id().is_none()
                || workspace.active_item_as::<editor::Editor>(cx).is_none()
            {
                return None;
            }
            drop(trees);
            if opening.is_some() {
                let active = workspace.active_item(cx)?.project_path(cx)?;
                if workspace.active_modal::<ModulePanel>(cx).is_none()
                    && active.path.as_unix_str() == "apps/site/package.json"
                {
                    return opening.take();
                }
                return None;
            }
            if !dispatched {
                let size = window.viewport_size();
                initial_size = Some(size);
                window.resize(gpui::size(size.width + gpui::px(1.), size.height));
                window.dispatch_action(Box::new(OpenModules), cx);
                dispatched = true;
                return None;
            }
            stage = "dispatch";
            let panel = workspace.active_modal::<ModulePanel>(cx)?;
            let view = panel.read(cx);
            stage = "focus";
            if !view.focus.contains_focused(window, cx) {
                return None;
            }
            let session = view.state.read(cx);
            stage = "detection";
            let marker = session.modules.marker(WEB)?;
            let before = session.modules.preference(WEB);
            if !applied && let Some(value) = setting {
                panel.update(cx, |view, cx| {
                    view.selection = WEB;
                    view.state
                        .update(cx, |session, cx| session.configure(WEB, value, cx));
                    cx.notify();
                });
                applied = true;
                return None;
            }
            let result = serde_json::json!({
                "pid":std::process::id(), "selected":view.selection.id, "marker":marker,
                "preference":before, "enabled":session.modules.enabled(WEB),
                "scope":session.scope, "commands":view.selection.commands.len(),
            });
            if mode == "open" {
                opening = Some(result);
                panel.update(cx, |view, cx| view.open_manifest(window, cx));
                return None;
            }
            if let Some(size) = initial_size.take() {
                window.resize(size);
                window.refresh();
                return None;
            }
            Some(result)
        })?;
        if let Some(result) = result {
            let mut file = fs::File::create_new(profile.join("modules.ready"))
                .context("Creating module receipt")?;
            writeln!(file, "{result}")?;
            return Ok(());
        }
    }
    anyhow::bail!("Module preview timed out during {stage}")
}
