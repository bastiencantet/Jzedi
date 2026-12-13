//! Opt-in Git graph rendering for the disposable macOS debug desktop preview.

use std::{
    fs::{self, OpenOptions},
    io::Write as _,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};

use anyhow::{Context as _, Result, ensure};
use git::{Oid, repository::LogSource};
use git_ui::git_graph::{GitGraph, open_or_reuse_graph};
use gpui::{App, AsyncApp, Focusable as _, Global, WindowHandle};
use workspace::MultiWorkspace;

use super::{Args, OpenRequest};

const REQUEST: &str = "jzedi-islands-git-history-v1\n";
const CHANGED_PATHS: [&str; 2] = ["README.md", "src/summary.ts"];

pub(super) struct GitHistoryCapture {
    checkout: PathBuf,
    ready: PathBuf,
    sha: Oid,
}

impl Global for GitHistoryCapture {}

impl GitHistoryCapture {
    pub(super) fn arm(args: &Args, cx: &mut App) -> Result<()> {
        if !matches!(std::env::var("JZEDI_QA_GIT_HISTORY").as_deref(), Ok("1")) {
            return Ok(());
        }
        let profile = Path::new(
            args.user_data_dir
                .as_deref()
                .context("Git history QA needs an explicit disposable profile")?,
        )
        .canonicalize()?;
        ensure!(
            profile.as_path() == paths::data_dir().as_path(),
            "Git history QA profile mismatch"
        );
        ensure!(
            matches!(
                profile.file_name().and_then(|name| name.to_str()),
                Some(
                    "git-history-dark"
                        | "git-history-light"
                        | "git-history-zoom-dark"
                        | "git-history-zoom-light"
                )
            ),
            "Unknown Git history QA view"
        );
        let profiles = profile.parent().context("Missing QA profiles directory")?;
        ensure!(
            profiles.file_name().and_then(|name| name.to_str()) == Some("profiles"),
            "Git history QA profile has an unexpected layout"
        );
        let checkout = profiles
            .parent()
            .context("Missing QA output directory")?
            .join("history-fixture/checkout-ui");
        ensure!(
            checkout.canonicalize()? == checkout
                && checkout
                    .join(".git")
                    .symlink_metadata()?
                    .file_type()
                    .is_dir(),
            "Git history QA requires its fixture checkout"
        );
        ensure!(
            args.paths_or_urls.len() == 2
                && Path::new(&args.paths_or_urls[0]) == checkout
                && Path::new(&args.paths_or_urls[1]) == checkout.join("src/summary.ts")
                && args.diff.is_empty()
                && !args.dev_container,
            "Git history QA needs the fixture checkout and editor in the initial request"
        );
        let marker = profile.join("git-history.request");
        ensure!(
            marker.symlink_metadata()?.file_type().is_file(),
            "Expected a regular Git history QA request"
        );
        let request = fs::read_to_string(marker)?;
        let sha = request
            .strip_prefix(REQUEST)
            .and_then(|value| value.strip_suffix('\n'))
            .context("Invalid Git history QA request")?;
        ensure!(
            sha.len() == 40
                && sha
                    .bytes()
                    .all(|digit| digit.is_ascii_digit() || (b'a'..=b'f').contains(&digit)),
            "Git history QA requires a full fixture OID"
        );
        cx.set_global(Self {
            checkout,
            ready: profile.join("git-history.ready.json"),
            sha: Oid::try_from(sha).context("Invalid fixture OID")?,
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
        let mut opened = false;
        while Instant::now() < deadline {
            let state = window.update(cx, |multi, window, cx| {
                let workspace = multi.workspace().clone();
                if !opened {
                    let current = workspace.read(cx);
                    let project = current.project().read(cx);
                    let repository = project.active_repository(cx)?;
                    let repo = repository.read(cx);
                    if current.active_item_as::<editor::Editor>(cx).is_none()
                        || repo.work_directory_abs_path.as_ref() != self.checkout.as_path()
                        || !repo
                            .branch
                            .as_ref()
                            .is_some_and(|branch| branch.name() == "ui-fixture")
                    {
                        return None;
                    }
                    let (repo_id, git_store) = (repo.id, project.git_store().clone());
                    workspace.update(cx, |workspace, cx| {
                        open_or_reuse_graph(
                            workspace,
                            repo_id,
                            git_store,
                            LogSource::All,
                            Some(self.sha.to_string()),
                            window,
                            cx,
                        );
                    });
                    opened = true;
                    return None;
                }

                let graph = workspace.read(cx).active_item_as::<GitGraph>(cx)?;
                let graph = graph.read(cx);
                let focused = graph.focus_handle(cx).contains_focused(window, cx);
                let (commit_count, selected_row, sha, paths) = graph.selected_commit_for_qa()?;
                if !focused
                    || commit_count != 3
                    || selected_row != 1
                    || sha != self.sha
                    || !paths.iter().map(String::as_str).eq(CHANGED_PATHS)
                {
                    return None;
                }
                Some(serde_json::json!({
                    "pid": std::process::id(),
                    "commit_count": commit_count,
                    "selected_row": selected_row,
                    "selected_sha": sha.to_string(),
                    "changed_paths": paths,
                    "focused": focused,
                }))
            })?;
            if let Some(state) = state {
                let mut marker = OpenOptions::new()
                    .write(true)
                    .create_new(true)
                    .open(&self.ready)?;
                writeln!(marker, "{state}")?;
                return Ok(());
            }
            cx.background_executor()
                .timer(Duration::from_millis(100))
                .await;
        }
        anyhow::bail!(
            "Git history QA did not render the focused second commit with both fixture paths"
        )
    }
}
