//! Handshake with the window-only capture driver for paired Marketplace states.
use std::{
    fs::{self, OpenOptions},
    io::Write as _,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};

use anyhow::{Context as _, Result, ensure};
use extensions_ui::MarketplaceInstallPreview;
use gpui::{App, AppContext as _, AsyncApp, Global, WindowHandle};
use workspace::MultiWorkspace;

use super::{Args, OpenRequest};

pub(super) struct MarketplacePreviewRequest {
    checkout: PathBuf,
    profile: PathBuf,
}

impl Global for MarketplacePreviewRequest {}

impl MarketplacePreviewRequest {
    pub(super) fn arm(args: &Args, cx: &mut App) -> Result<()> {
        if !matches!(std::env::var("JZEDI_QA_MARKETPLACE").as_deref(), Ok("1")) {
            return Ok(());
        }
        let profile = Path::new(
            args.user_data_dir
                .as_deref()
                .context("Marketplace QA requires a disposable profile")?,
        )
        .canonicalize()?;
        ensure!(
            profile.as_path() == paths::data_dir().as_path(),
            "Marketplace QA profile mismatch"
        );
        ensure!(
            matches!(
                profile.file_name().and_then(|name| name.to_str()),
                Some(
                    "marketplace-install-dark"
                        | "marketplace-install-light"
                        | "marketplace-install-zoom-dark"
                        | "marketplace-install-zoom-light"
                )
            ),
            "Unknown Marketplace QA view"
        );
        let profiles = profile.parent().context("Missing QA profiles directory")?;
        ensure!(
            profiles.file_name().and_then(|name| name.to_str()) == Some("profiles"),
            "Unexpected Marketplace QA profile layout"
        );
        let checkout = profiles
            .parent()
            .context("Missing QA output directory")?
            .join("marketplace-fixture/checkout-ui");
        let request = profile.join("marketplace.request");
        ensure!(
            request.symlink_metadata()?.file_type().is_file()
                && fs::read(&request)? == b"jzedi-islands-marketplace-install-v1\n",
            "Missing Marketplace QA request"
        );
        ensure!(
            checkout.canonicalize()? == checkout
                && checkout.join(".git").is_dir()
                && args.paths_or_urls.len() == 2
                && Path::new(&args.paths_or_urls[0]) == checkout
                && Path::new(&args.paths_or_urls[1]) == checkout.join("src/summary.ts")
                && args.diff.is_empty()
                && !args.dev_container,
            "Marketplace QA requires the generated checkout and editor"
        );
        cx.set_global(Self { checkout, profile });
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
        let mut fixture: Option<MarketplaceInstallPreview> = None;
        let mut deadline = Instant::now() + Duration::from_secs(20);
        let mut focused = false;
        let mut activated = false;
        while Instant::now() < deadline {
            if activated {
                let fixture = fixture
                    .as_ref()
                    .context("Marketplace QA fixture disappeared")?;
                if window.update(cx, |_, _, cx| fixture.pending(cx))?? {
                    self.mark("marketplace-pending.ready")?;
                    return Ok(());
                }
            } else if focused {
                if self.activation_requested()? {
                    let fixture = fixture
                        .as_ref()
                        .context("Marketplace QA fixture disappeared")?;
                    cx.update_window(*window, |_, window, cx| fixture.activate(window, cx))??;
                    activated = true;
                    deadline = Instant::now() + Duration::from_secs(20);
                }
            } else {
                // Key dispatch can redraw the entire window synchronously. Keep
                // the MultiWorkspace lease strictly inside the mounting step.
                let ready = if let Some(fixture) = fixture.as_ref() {
                    cx.update_window(*window, |_, window, cx| {
                        if window.is_window_active() {
                            fixture.focus(window, cx)
                        } else {
                            Ok(false)
                        }
                    })??
                } else {
                    window.update(cx, |multi, window, cx| {
                        if window.is_window_active() {
                            multi.workspace().update(cx, |workspace, cx| {
                                if workspace.active_item_as::<editor::Editor>(cx).is_some() {
                                    fixture =
                                        MarketplaceInstallPreview::mount(workspace, window, cx);
                                }
                            });
                        }
                    })?;
                    false
                };
                if ready {
                    self.mark("marketplace-focused.ready")?;
                    focused = true;
                    deadline = Instant::now() + Duration::from_secs(30);
                }
            }
            cx.background_executor()
                .timer(Duration::from_millis(100))
                .await;
        }
        anyhow::bail!(
            "Marketplace QA did not reach the next capture state (focused={focused}, activated={activated})"
        )
    }

    fn mark(&self, name: &str) -> Result<()> {
        let mut file = OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(self.profile.join(name))?;
        writeln!(file, "{}", std::process::id())?;
        Ok(())
    }

    fn activation_requested(&self) -> Result<bool> {
        let ack = self.profile.join("marketplace.activate");
        match ack.symlink_metadata() {
            Ok(meta) => Ok(meta.file_type().is_file()
                && fs::read_to_string(ack)? == format!("{}\n", std::process::id())),
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(false),
            Err(error) => Err(error.into()),
        }
    }
}
