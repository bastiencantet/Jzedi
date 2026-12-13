//! Opt-in screenshot preparation for the macOS debug desktop QA graph.

use std::{
    fs::{self, OpenOptions},
    io::Write as _,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};

use anyhow::{Context as _, Result, ensure};
use gpui::{App, AsyncApp, Global, WindowHandle};
use workspace::MultiWorkspace;

use super::{Args, OpenRequest};

pub(super) struct BranchPopupCapture {
    checkout: PathBuf,
    ready: PathBuf,
}

impl Global for BranchPopupCapture {}

impl BranchPopupCapture {
    pub(super) fn arm(args: &Args, cx: &mut App) -> Result<()> {
        if !matches!(std::env::var("JZEDI_QA_GIT_POPUP").as_deref(), Ok("1")) {
            return Ok(());
        }
        let profile = Path::new(
            args.user_data_dir
                .as_deref()
                .context("Git popup QA needs an explicit disposable profile")?,
        )
        .canonicalize()?;
        ensure!(
            profile.as_path() == paths::data_dir().as_path(),
            "Git popup QA profile mismatch"
        );
        ensure!(
            matches!(
                profile.file_name().and_then(|name| name.to_str()),
                Some(
                    "branch-popup-dark"
                        | "branch-popup-light"
                        | "branch-popup-zoom-dark"
                        | "branch-popup-zoom-light"
                )
            ),
            "Unknown Git popup QA view"
        );
        let profiles = profile.parent().context("Missing QA profiles directory")?;
        ensure!(
            profiles.file_name().and_then(|name| name.to_str()) == Some("profiles"),
            "Git popup QA profile has an unexpected layout"
        );
        let checkout = profiles
            .parent()
            .context("Missing QA output directory")?
            .join("branch-fixture/checkout-ui");
        let marker = profile.join("git-popup.request");
        ensure!(
            checkout.canonicalize()? == checkout && checkout.join(".git").is_dir(),
            "Git popup QA repository is not the generated local checkout"
        );
        ensure!(
            marker.symlink_metadata()?.file_type().is_file()
                && fs::read(&marker)? == b"jzedi-islands-git-popup-v1\n",
            "Missing Git popup QA request"
        );
        ensure!(
            args.paths_or_urls.len() == 2
                && Path::new(&args.paths_or_urls[0]) == checkout
                && Path::new(&args.paths_or_urls[1]) == checkout.join("src/summary.ts")
                && args.diff.is_empty()
                && !args.dev_container,
            "Git popup QA needs the generated checkout and editor in the initial request"
        );
        cx.set_global(Self {
            checkout,
            ready: profile.join("git-popup.ready"),
        });
        Ok(())
    }

    pub(super) fn take(request: &OpenRequest, cx: &mut App) -> Option<Self> {
        let capture = cx.try_global::<Self>()?;
        let [checkout, file] = request.open_paths.as_slice() else {
            return None;
        };
        (Path::new(checkout) == capture.checkout
            && Path::new(file) == capture.checkout.join("src/summary.ts"))
        .then(|| cx.remove_global::<Self>())
    }

    pub(super) async fn open(
        self,
        window: WindowHandle<MultiWorkspace>,
        cx: &mut AsyncApp,
    ) -> Result<()> {
        let deadline = Instant::now() + Duration::from_secs(15);
        let mut menu: Option<ui::PopoverMenuHandle<git_ui_core::GitPickerPopover>> = None;
        while Instant::now() < deadline {
            let ready = window.update(cx, |multi, window, cx| {
                if let Some(menu) = menu.as_ref() {
                    return menu.is_focused(window, cx)
                        && window
                            .context_stack()
                            .iter()
                            .any(|context| context.contains("GitBranchSelector"));
                }
                let workspace = multi.workspace().read(cx);
                if workspace.active_item_as::<editor::Editor>(cx).is_none() {
                    return false;
                }
                let Some(repo) = workspace.project().read(cx).active_repository(cx) else {
                    return false;
                };
                let repo = repo.read(cx);
                if repo.work_directory_abs_path.as_ref() != self.checkout.as_path()
                    || !repo
                        .branch
                        .as_ref()
                        .is_some_and(|branch| branch.name() == "ui-fixture")
                {
                    return false;
                }
                let Some(titlebar) = workspace
                    .titlebar_item()
                    .and_then(|item| item.downcast::<title_bar::TitleBar>().ok())
                else {
                    return false;
                };
                let handle = titlebar.read(cx).git_branch_popup_handle_for_qa();
                handle.show(window, cx);
                if handle.is_deployed() {
                    menu = Some(handle);
                }
                false
            })?;
            if ready {
                let mut marker = OpenOptions::new()
                    .write(true)
                    .create_new(true)
                    .open(&self.ready)?;
                writeln!(marker, "{}", std::process::id())?;
                return Ok(());
            }
            cx.background_executor()
                .timer(Duration::from_millis(100))
                .await;
        }
        anyhow::bail!("The title-bar branch popup did not acquire GitBranchSelector focus")
    }
}
