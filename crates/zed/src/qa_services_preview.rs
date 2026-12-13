//! Drive the real Services panel with bounded, local data for desktop QA.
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

pub(super) struct ServicesPreview {
    checkout: PathBuf,
    ready: PathBuf,
    submenu: bool,
}

impl Global for ServicesPreview {}

impl ServicesPreview {
    pub(super) fn arm(args: &Args, cx: &mut App) -> Result<()> {
        if !matches!(std::env::var("JZEDI_QA_SERVICES").as_deref(), Ok("1")) {
            return Ok(());
        }
        let profile = Path::new(
            args.user_data_dir
                .as_deref()
                .context("Services QA requires an explicit disposable profile")?,
        )
        .canonicalize()?;
        ensure!(
            profile.as_path() == paths::data_dir().as_path(),
            "Services QA profile mismatch"
        );
        let profiles = profile.parent().context("Missing QA profiles directory")?;
        ensure!(
            profiles.file_name().and_then(|name| name.to_str()) == Some("profiles"),
            "Unexpected Services QA profile layout"
        );
        let name = profile
            .file_name()
            .and_then(|name| name.to_str())
            .unwrap_or_default();
        let submenu = match name {
            "services-dark" | "services-light" | "services-zoom-dark" | "services-zoom-light" => {
                false
            }
            "services-menu-dark"
            | "services-menu-light"
            | "services-menu-zoom-dark"
            | "services-menu-zoom-light" => true,
            _ => anyhow::bail!("Unknown Services QA view"),
        };
        let checkout = profiles
            .parent()
            .context("Missing QA output directory")?
            .join("services-fixture/checkout-ui");
        let marker = profile.join("services.request");
        ensure!(
            marker.symlink_metadata()?.file_type().is_file()
                && fs::read(&marker)? == b"jzedi-islands-services-v1\n",
            "Missing Services QA request"
        );
        ensure!(
            checkout.canonicalize()? == checkout
                && checkout.join(".git").is_dir()
                && args.paths_or_urls.len() == 2
                && Path::new(&args.paths_or_urls[0]) == checkout
                && Path::new(&args.paths_or_urls[1]) == checkout.join("src/summary.ts")
                && args.diff.is_empty()
                && !args.dev_container,
            "Services QA requires the generated checkout and editor"
        );
        cx.set_global(Self {
            checkout,
            ready: profile.join("services.ready"),
            submenu,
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
        let deadline = Instant::now() + Duration::from_secs(12);
        let mut fixture: Option<extensions_ui::ServicesCapture> = None;
        while Instant::now() < deadline {
            let ready = window.update(cx, |multi, window, cx| -> Result<bool> {
                if let Some(fixture) = fixture.as_ref() {
                    return fixture.ready(self.submenu, window, cx);
                }
                if !window.is_window_active() {
                    return Ok(false);
                }
                multi.workspace().update(cx, |workspace, cx| {
                    if workspace.active_item_as::<editor::Editor>(cx).is_some() {
                        fixture =
                            Some(extensions_ui::ServicesCapture::mount(workspace, window, cx));
                    }
                });
                Ok(false)
            })??;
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
        anyhow::bail!("The Services fixture did not lay out and focus the requested view")
    }
}
