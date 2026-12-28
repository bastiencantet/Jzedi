mod jzedi;
use anyhow::{Context as _, Result};
use client::Client;
use db::kvp::KeyValueStore;
use futures::future::{FutureExt as _, Shared, WeakShared};
use futures_lite::StreamExt;
use gpui::{App, AppContext as _, AsyncApp, Context, Entity, Global, Task, Window, actions};
use http_client::{HttpClient, HttpClientWithUrl};
use paths::remote_servers_dir;
use release_channel::ReleaseChannel;
use semver::Version;
use serde::{Deserialize, Serialize};
use settings::{RegisterSetting, Settings, SettingsStore};
use sha2::{Digest, Sha256};
use smol::fs::File;
use smol::{
    fs,
    io::{AsyncReadExt, AsyncWriteExt},
};

use std::{
    env::{self, consts::OS},
    ffi::OsStr,
    path::{Path, PathBuf},
    sync::Arc,
    time::{Duration, SystemTime},
};
use util::{ResultExt as _, command::new_command};
use workspace::Workspace;

const SHOULD_SHOW_UPDATE_NOTIFICATION_KEY: &str = "auto-updater-should-show-updated-notification";

#[derive(Debug)]
struct MissingDependencyError(String);

impl std::fmt::Display for MissingDependencyError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}", self.0)
    }
}

impl std::error::Error for MissingDependencyError {}
const POLL_INTERVAL: Duration = Duration::from_secs(60 * 60);
const NIGHTLY_POLL_INTERVAL: Duration = Duration::from_secs(15 * 60);
const REMOTE_SERVER_CACHE_LIMIT: usize = 5;

#[cfg(target_os = "linux")]
fn linux_rsync_install_hint() -> &'static str {
    let os_release = match std::fs::read_to_string("/etc/os-release") {
        Ok(os_release) => os_release,
        Err(_) => return "Please install rsync using your package manager",
    };

    let mut distribution_ids = Vec::new();
    for line in os_release.lines() {
        let trimmed = line.trim();
        if let Some(value) = trimmed.strip_prefix("ID=") {
            distribution_ids.push(value.trim_matches('"').to_ascii_lowercase());
        } else if let Some(value) = trimmed.strip_prefix("ID_LIKE=") {
            for id in value.trim_matches('"').split_whitespace() {
                distribution_ids.push(id.to_ascii_lowercase());
            }
        }
    }

    let package_manager_hint = if distribution_ids
        .iter()
        .any(|distribution_id| distribution_id == "arch")
    {
        Some("Install it with: sudo pacman -S rsync")
    } else if distribution_ids
        .iter()
        .any(|distribution_id| distribution_id == "debian" || distribution_id == "ubuntu")
    {
        Some("Install it with: sudo apt install rsync")
    } else if distribution_ids.iter().any(|distribution_id| {
        distribution_id == "fedora"
            || distribution_id == "rhel"
            || distribution_id == "centos"
            || distribution_id == "rocky"
            || distribution_id == "almalinux"
    }) {
        Some("Install it with: sudo dnf install rsync")
    } else if distribution_ids
        .iter()
        .any(|distribution_id| distribution_id == "nixos")
    {
        Some("Install pkgs.rsync from nixpkgs")
    } else {
        None
    };

    package_manager_hint.unwrap_or("Please install rsync using your package manager")
}

actions!(
    auto_update,
    [
        /// Checks for available updates.
        Check,
        /// Dismisses the update error message.
        DismissMessage,
        /// Opens the release notes for the current version in a browser.
        ViewReleaseNotes,
    ]
);

#[derive(Serialize, Debug)]
pub struct AssetQuery<'a> {
    asset: &'a str,
    os: &'a str,
    arch: &'a str,
    metrics_id: Option<&'a str>,
    system_id: Option<&'a str>,
    is_staff: Option<bool>,
}

#[derive(Clone, Debug)]
pub enum AutoUpdateStatus {
    Idle,
    Checking,
    Downloading {
        version: Version,
        /// Download progress as a fraction in the range `0.0..=1.0`, or `None`
        /// when the total download size is not yet known.
        progress: Option<f32>,
    },
    Installing {
        version: Version,
    },
    Updated {
        version: Version,
    },
    Errored {
        error: Arc<anyhow::Error>,
    },
}

impl PartialEq for AutoUpdateStatus {
    // `progress` is deliberately not compared: two `Downloading` statuses for
    // the same version are equal regardless of how far the download is.
    fn eq(&self, other: &Self) -> bool {
        match (self, other) {
            (AutoUpdateStatus::Idle, AutoUpdateStatus::Idle) => true,
            (AutoUpdateStatus::Checking, AutoUpdateStatus::Checking) => true,
            (
                AutoUpdateStatus::Downloading { version: v1, .. },
                AutoUpdateStatus::Downloading { version: v2, .. },
            ) => v1 == v2,
            (
                AutoUpdateStatus::Installing { version: v1 },
                AutoUpdateStatus::Installing { version: v2 },
            ) => v1 == v2,
            (
                AutoUpdateStatus::Updated { version: v1 },
                AutoUpdateStatus::Updated { version: v2 },
            ) => v1 == v2,
            (AutoUpdateStatus::Errored { error: e1 }, AutoUpdateStatus::Errored { error: e2 }) => {
                e1.to_string() == e2.to_string()
            }
            _ => false,
        }
    }
}

impl AutoUpdateStatus {
    pub fn is_updated(&self) -> bool {
        matches!(self, Self::Updated { .. })
    }
}

pub struct AutoUpdater {
    status: AutoUpdateStatus,
    current_version: Version,
    client: Arc<Client>,
    pending_poll: Option<Task<Option<()>>>,
    quit_subscription: Option<gpui::Subscription>,
    update_check_type: UpdateCheckType,
    _wake_subscription: gpui::Subscription,
    dismissed_status: Option<AutoUpdateStatus>,
}

#[derive(Deserialize, Serialize, Clone, Debug)]
pub struct ReleaseAsset {
    pub version: String,
    pub url: String,
}

#[derive(Clone, Copy, Debug, RegisterSetting)]
struct AutoUpdateSetting(bool, settings::UpdateChannel);

/// Whether or not to automatically check for updates.
///
/// Default: true
impl Settings for AutoUpdateSetting {
    fn from_settings(content: &settings::SettingsContent) -> Self {
        Self(
            content.auto_update.unwrap(),
            content.update_channel.unwrap_or_default(),
        )
    }
}

#[derive(Default)]
struct GlobalAutoUpdate(Option<Entity<AutoUpdater>>);

impl Global for GlobalAutoUpdate {}

#[cfg(feature = "test-support")]
struct TestBundleLaunch(plist::Value);

#[cfg(feature = "test-support")]
impl Global for TestBundleLaunch {}

#[cfg(feature = "test-support")]
pub fn set_bundle_launch_for_test(version: &Version, build: u64, cx: &mut App) {
    let mut fields = plist::Dictionary::new();
    fields.insert(
        "CFBundleShortVersionString".into(),
        plist::Value::String(version.to_string()),
    );
    fields.insert(
        "CFBundleVersion".into(),
        plist::Value::String(build.to_string()),
    );
    cx.set_global(TestBundleLaunch(plist::Value::Dictionary(fields)));
}

pub fn init(client: Arc<Client>, cx: &mut App) {
    cx.observe_new(|workspace: &mut Workspace, _window, _cx| {
        workspace.register_action(|_, action, window, cx| check(action, window, cx));

        workspace.register_action(|_, action, _, cx| {
            view_release_notes(action, cx);
        });
    })
    .detach();

    #[cfg(test)]
    let version = release_channel::AppVersion::global(cx);
    #[cfg(not(test))]
    let version = Version::parse(release_version()).expect("Invalid JZEDI_VERSION");
    let auto_updater = cx.new(|cx| {
        let updater = AutoUpdater::new(version, client, cx);

        let poll_for_updates = cfg!(test) || jzedi::bundled();
        if option_env!("ZED_UPDATE_EXPLANATION").is_none()
            && env::var("ZED_UPDATE_EXPLANATION").is_err()
            && poll_for_updates
        {
            let mut update_subscription = AutoUpdateSetting::get_global(cx)
                .0
                .then(|| updater.start_polling(cx));

            let mut channel = AutoUpdateSetting::get_global(cx).1;
            cx.observe_global::<SettingsStore>(move |updater: &mut AutoUpdater, cx| {
                let AutoUpdateSetting(enabled, next_channel) = *AutoUpdateSetting::get_global(cx);
                if channel != next_channel {
                    channel = next_channel;
                    updater.cancel_network_poll(cx);
                    update_subscription.take();
                }
                if enabled {
                    if update_subscription.is_none() {
                        update_subscription = Some(updater.start_polling(cx))
                    }
                } else {
                    update_subscription.take();
                    if updater.update_check_type == UpdateCheckType::Automatic {
                        updater.cancel_network_poll(cx);
                    }
                }
            })
            .detach();
        }

        updater
    });
    cx.set_global(GlobalAutoUpdate(Some(auto_updater)));
}

pub fn check(_: &Check, window: &mut Window, cx: &mut App) {
    if let Some(message) = option_env!("ZED_UPDATE_EXPLANATION")
        .map(ToOwned::to_owned)
        .or_else(|| env::var("ZED_UPDATE_EXPLANATION").ok())
    {
        drop(window.prompt(
            gpui::PromptLevel::Info,
            "Jzedi was installed via a package manager.",
            Some(&message),
            &["OK"],
            cx,
        ));
        return;
    }

    if !jzedi::bundled() {
        cx.open_url(jzedi::RELEASES);
        return;
    }

    if let Some(updater) = AutoUpdater::get(cx) {
        updater.update(cx, |updater, cx| updater.poll(UpdateCheckType::Manual, cx));
    } else {
        drop(window.prompt(
            gpui::PromptLevel::Info,
            "Could not check for updates",
            Some("Auto-updates disabled for non-bundled app."),
            &["OK"],
            cx,
        ));
    }
}

pub fn release_version() -> &'static str {
    include_str!("../../../JZEDI_VERSION").trim()
}

pub fn release_notes_url() -> String {
    format!("{}/tag/v{}", jzedi::RELEASES, release_version())
}

pub use jzedi::{ReleaseNotes, load_release_notes};

type ReleaseNotesTask = Task<Result<Arc<ReleaseNotes>, Arc<anyhow::Error>>>;

#[derive(Default)]
struct PendingReleaseNotes(Option<WeakShared<ReleaseNotesTask>>);

impl Global for PendingReleaseNotes {}

pub fn load_release_notes_for_preview(
    client: Arc<HttpClientWithUrl>,
    cx: &mut App,
) -> Shared<ReleaseNotesTask> {
    if let Some(task) = cx
        .try_global::<PendingReleaseNotes>()
        .and_then(|pending| pending.0.as_ref()?.upgrade())
    {
        return task;
    }
    let kvp = KeyValueStore::global(cx);
    let task = cx
        .background_spawn(async move {
            jzedi::load_release_notes_for_version(&client, release_version(), Some(&kvp))
                .await
                .map(Arc::new)
                .map_err(Arc::new)
        })
        .shared();
    cx.set_global(PendingReleaseNotes(task.downgrade()));
    task
}

pub fn view_release_notes(_: &ViewReleaseNotes, cx: &mut App) -> Option<()> {
    let url = release_notes_url();
    cx.open_url(&url);
    None
}

#[cfg(not(target_os = "windows"))]
const INSTALLER_DIR_PREFIX: &str = "zed-auto-update";

#[cfg(not(target_os = "windows"))]
struct InstallerDir(tempfile::TempDir);

#[cfg(not(target_os = "windows"))]
impl InstallerDir {
    async fn new() -> Result<Self> {
        Ok(Self(
            tempfile::Builder::new()
                .prefix(INSTALLER_DIR_PREFIX)
                .tempdir()?,
        ))
    }

    fn path(&self) -> &Path {
        self.0.path()
    }
}

#[cfg(target_os = "windows")]
struct InstallerDir(PathBuf);

#[cfg(target_os = "windows")]
impl InstallerDir {
    async fn new() -> Result<Self> {
        let installer_dir = std::env::current_exe()?
            .parent()
            .context("No parent dir for Zed.exe")?
            .join("updates");
        if smol::fs::metadata(&installer_dir).await.is_ok() {
            smol::fs::remove_dir_all(&installer_dir).await?;
        }
        smol::fs::create_dir(&installer_dir).await?;
        Ok(Self(installer_dir))
    }

    fn path(&self) -> &Path {
        self.0.as_path()
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum UpdateCheckType {
    Automatic,
    Manual,
}

impl UpdateCheckType {
    pub fn is_manual(self) -> bool {
        self == Self::Manual
    }
}

impl AutoUpdater {
    pub fn get(cx: &mut App) -> Option<Entity<Self>> {
        cx.default_global::<GlobalAutoUpdate>().0.clone()
    }

    fn new(current_version: Version, client: Arc<Client>, cx: &mut Context<Self>) -> Self {
        // On windows, executable files cannot be overwritten while they are
        // running, so we must wait to overwrite the application until quitting
        // or restarting. When quitting the app, we spawn the auto update helper
        // to finish the auto update process after Zed exits. When restarting
        // the app after an update, we use `set_restart_path` to run the auto
        // update helper instead of the app, so that it can overwrite the app
        // and then spawn the new binary.
        #[cfg(target_os = "windows")]
        let quit_subscription = Some(cx.on_app_quit(|_, _| finalize_auto_update_on_quit()));
        #[cfg(not(target_os = "windows"))]
        let quit_subscription = None;

        cx.on_app_restart(|this, _| {
            this.quit_subscription.take();
        })
        .detach();

        // A download or check that was in flight when the machine went to sleep
        // is almost certainly riding a TCP connection that silently died during
        // suspend, so it would otherwise appear to stall indefinitely.
        let wake_subscription = cx.on_system_wake({
            let this = cx.entity().downgrade();
            move |cx| {
                this.update(cx, |this, cx| this.restart_after_wake(cx)).ok();
            }
        });

        Self {
            status: AutoUpdateStatus::Idle,
            current_version,
            client,
            pending_poll: None,
            quit_subscription,
            update_check_type: UpdateCheckType::Automatic,
            _wake_subscription: wake_subscription,
            dismissed_status: None,
        }
    }

    fn cancel_network_poll(&mut self, cx: &mut Context<Self>) -> bool {
        // Once installation starts, it must finish even if updates are disabled.
        if matches!(
            self.status,
            AutoUpdateStatus::Installing { .. } | AutoUpdateStatus::Updated { .. }
        ) {
            return false;
        }
        if self.pending_poll.take().is_none() {
            return false;
        }
        self.status = AutoUpdateStatus::Idle;
        cx.notify();
        true
    }

    fn restart_after_wake(&mut self, cx: &mut Context<Self>) {
        if self.cancel_network_poll(cx) {
            self.poll(self.update_check_type, cx);
        }
    }

    pub fn start_polling(&self, cx: &mut Context<Self>) -> Task<Result<()>> {
        let poll_interval =
            ReleaseChannel::try_global(cx).map_or(POLL_INTERVAL, |channel| match channel {
                ReleaseChannel::Nightly => NIGHTLY_POLL_INTERVAL,
                _ => POLL_INTERVAL,
            });

        cx.spawn(async move |this, cx| {
            if cfg!(target_os = "windows") {
                use util::ResultExt;

                cleanup_windows()
                    .await
                    .context("failed to cleanup old directories")
                    .log_err();
            }

            #[cfg(all(not(target_os = "windows"), not(test)))]
            cx.background_spawn(cleanup_stale_installer_dirs()).detach();

            loop {
                this.update(cx, |this, cx| this.poll(UpdateCheckType::Automatic, cx))?;
                cx.background_executor().timer(poll_interval).await;
            }
        })
    }

    pub fn update_check_type(&self) -> UpdateCheckType {
        self.update_check_type
    }

    pub fn poll(&mut self, check_type: UpdateCheckType, cx: &mut Context<Self>) {
        if check_type == UpdateCheckType::Automatic && !AutoUpdateSetting::get_global(cx).0 {
            return;
        }
        if check_type.is_manual() {
            self.dismissed_status = None;
        }
        if self.status.is_updated() {
            cx.notify();
            return;
        }
        if self.pending_poll.is_some() {
            if self.update_check_type == UpdateCheckType::Automatic {
                self.update_check_type = check_type;
                cx.notify();
            }
            return;
        }
        self.update_check_type = check_type;
        let previous_status = std::mem::replace(&mut self.status, AutoUpdateStatus::Checking);

        cx.notify();

        self.pending_poll = Some(cx.spawn(async move |this, cx| {
            let result = Self::update(this.upgrade()?, previous_status, cx).await;
            this.update(cx, |this, cx| {
                this.pending_poll = None;
                if let Err(error) = result {
                    let is_missing_dependency =
                        error.downcast_ref::<MissingDependencyError>().is_some();
                    this.status = match this.update_check_type {
                        UpdateCheckType::Automatic if is_missing_dependency => {
                            log::warn!("auto-update: {}", error);
                            AutoUpdateStatus::Errored {
                                error: Arc::new(error),
                            }
                        }
                        // Be quiet if the check was automated (e.g. when offline)
                        UpdateCheckType::Automatic => {
                            log::info!("auto-update check failed: error:{:?}", error);
                            AutoUpdateStatus::Idle
                        }
                        UpdateCheckType::Manual => {
                            log::error!("auto-update failed: error:{:?}", error);
                            AutoUpdateStatus::Errored {
                                error: Arc::new(error),
                            }
                        }
                    };

                    cx.notify();
                }
            })
            .ok()
        }));
    }

    pub fn current_version(&self) -> Version {
        self.current_version.clone()
    }

    pub fn status(&self) -> AutoUpdateStatus {
        self.status.clone()
    }

    pub fn dismissed_status(&self) -> Option<AutoUpdateStatus> {
        self.dismissed_status.clone()
    }

    pub fn dismiss_status(&mut self, status: AutoUpdateStatus, cx: &mut Context<Self>) {
        self.dismissed_status = Some(status);
        cx.notify();
    }

    pub fn dismiss(&mut self, cx: &mut Context<Self>) -> bool {
        if let AutoUpdateStatus::Idle = self.status {
            return false;
        }
        self.status = AutoUpdateStatus::Idle;
        cx.notify();
        true
    }

    // If you are packaging Zed and need to override the place it downloads SSH remotes from,
    // you can override this function. You should also update get_remote_server_release_url to return
    // Ok(None).
    pub async fn download_remote_server_release(
        release_channel: ReleaseChannel,
        version: Option<Version>,
        os: &str,
        arch: &str,
        set_status: impl Fn(&str, &mut AsyncApp) + Send + 'static,
        cx: &mut AsyncApp,
    ) -> Result<PathBuf> {
        let this = cx.update(|cx| {
            cx.default_global::<GlobalAutoUpdate>()
                .0
                .clone()
                .context("auto-update not initialized")
        })?;

        set_status("Fetching remote server release", cx);
        let release = Self::get_release_asset(
            &this,
            release_channel,
            version,
            "zed-remote-server",
            os,
            arch,
            cx,
        )
        .await?;

        let servers_dir = paths::remote_servers_dir();
        let channel_dir = servers_dir.join(release_channel.dev_name());
        let platform_dir = channel_dir.join(format!("{}-{}", os, arch));
        let version_path = platform_dir.join(format!("{}.gz", release.version));
        smol::fs::create_dir_all(&platform_dir).await.ok();

        let client = this.read_with(cx, |this, _| this.client.http_client());

        if smol::fs::metadata(&version_path).await.is_err() {
            log::info!(
                "downloading zed-remote-server {os} {arch} version {}",
                release.version
            );
            set_status("Downloading remote server", cx);
            download_remote_server_binary(&version_path, release, client).await?;
        }

        if let Err(error) =
            cleanup_remote_server_cache(&platform_dir, &version_path, REMOTE_SERVER_CACHE_LIMIT)
                .await
        {
            log::warn!(
                "Failed to clean up remote server cache in {:?}: {error:#}",
                platform_dir
            );
        }

        Ok(version_path)
    }

    pub async fn get_remote_server_release_url(
        channel: ReleaseChannel,
        version: Option<Version>,
        os: &str,
        arch: &str,
        cx: &mut AsyncApp,
    ) -> Result<Option<String>> {
        let this = cx.update(|cx| {
            cx.default_global::<GlobalAutoUpdate>()
                .0
                .clone()
                .context("auto-update not initialized")
        })?;

        let release =
            Self::get_release_asset(&this, channel, version, "zed-remote-server", os, arch, cx)
                .await?;

        Ok(Some(release.url))
    }

    async fn get_release_asset(
        this: &Entity<Self>,
        release_channel: ReleaseChannel,
        version: Option<Version>,
        asset: &str,
        os: &str,
        arch: &str,
        cx: &mut AsyncApp,
    ) -> Result<ReleaseAsset> {
        let client = this.read_with(cx, |this, _| this.client.clone());

        let (system_id, metrics_id, is_staff) = if client.telemetry().metrics_enabled() {
            (
                client.telemetry().system_id(),
                client.telemetry().metrics_id(),
                client.telemetry().is_staff(),
            )
        } else {
            (None, None, None)
        };

        let version = if let Some(mut version) = version {
            version.pre = semver::Prerelease::EMPTY;
            version.build = semver::BuildMetadata::EMPTY;
            version.to_string()
        } else {
            "latest".to_string()
        };
        let http_client = client.http_client();

        let path = format!("/releases/{}/{}/asset", release_channel.dev_name(), version,);
        let url = http_client.build_zed_cloud_url_with_query(
            &path,
            AssetQuery {
                os,
                arch,
                asset,
                metrics_id: metrics_id.as_deref(),
                system_id: system_id.as_deref(),
                is_staff,
            },
        )?;

        let mut response = http_client
            .get(url.as_str(), Default::default(), true)
            .await?;
        let mut body = Vec::new();
        response.body_mut().read_to_end(&mut body).await?;

        anyhow::ensure!(
            response.status().is_success(),
            "failed to fetch release: {:?}",
            String::from_utf8_lossy(&body),
        );

        serde_json::from_slice(body.as_slice()).with_context(|| {
            format!(
                "error deserializing release {:?}",
                String::from_utf8_lossy(&body),
            )
        })
    }

    async fn update(
        this: Entity<Self>,
        previous_status: AutoUpdateStatus,
        cx: &mut AsyncApp,
    ) -> Result<()> {
        anyhow::ensure!(
            cfg!(test) || jzedi::bundled(),
            "Updates require the packaged Jzedi app"
        );
        let (client, installed_version) = this.read_with(cx, |this, _| {
            (this.client.http_client(), this.current_version.clone())
        });

        Self::check_dependencies()?;
        log::info!("Auto Update: checking for updates");

        // A different instance can replace the bundle while this executable is
        // still running. In that case the next action is Restart, even offline.
        #[cfg(all(not(test), target_os = "macos"))]
        let installed_update = {
            let app = cx.update(|cx| cx.app_path())?;
            let running_version = installed_version.clone();
            cx.background_spawn(async move { jzedi::installed_update(&app, &running_version) })
                .await?
        };
        #[cfg(all(not(test), not(target_os = "macos")))]
        let installed_update: Option<(Version, PathBuf)> = None;
        #[cfg(test)]
        let installed_update =
            cx.try_read_global::<tests::InstalledUpdateOverride, _>(|fixture, _| fixture.0.clone());

        if let Some((version, verified_bundle)) = installed_update {
            cx.update(|cx| cx.set_restart_path(verified_bundle));
            Self::mark_ready_to_restart(&this, version, cx).await;
            return Ok(());
        }

        let channel = cx.update(|cx| AutoUpdateSetting::get_global(cx).1);
        let release = jzedi::latest(&client, channel).await?;
        let fetched_version = release.version(channel)?.to_string();
        let newer_version = Self::check_if_fetched_version_is_newer(
            ReleaseChannel::Stable,
            Ok(None),
            installed_version,
            fetched_version,
            previous_status.clone(),
        )?;

        let Some(newer_version) = newer_version else {
            this.update(cx, |this, cx| {
                let status = match previous_status {
                    AutoUpdateStatus::Updated { .. } => previous_status,
                    _ => AutoUpdateStatus::Idle,
                };
                this.status = status;
                cx.notify();
            });
            return Ok(());
        };

        let package = release.package(channel)?;
        this.update(cx, |this, cx| {
            this.status = AutoUpdateStatus::Downloading {
                version: newer_version.clone(),
                progress: None,
            };
            cx.notify();
        });

        let installer_dir = InstallerDir::new()
            .await
            .context("Failed to create installer dir")?;
        let target_path = Self::target_path(&installer_dir).await?;
        let progress_entity = this.clone();
        let mut progress_cx = cx.clone();
        download_release(
            &target_path,
            package.asset,
            Some((package.size, &package.digest)),
            client,
            move |progress| {
                progress_entity.update(&mut progress_cx, |this, cx| {
                    if let AutoUpdateStatus::Downloading {
                        progress: current_progress,
                        ..
                    } = &mut this.status
                    {
                        *current_progress = progress;
                        cx.notify();
                    }
                });
            },
        )
        .await
        .with_context(|| format!("Failed to download update to {}", target_path.display()))?;

        this.update(cx, |this, cx| {
            this.status = AutoUpdateStatus::Installing {
                version: newer_version.clone(),
            };
            cx.notify();
        });

        #[cfg(test)]
        let install_result = match cx
            .try_read_global::<tests::InstallOverride, _>(|g, _| g.0.clone())
            .map(|test_install| test_install(&target_path, cx))
        {
            Some(result) => result,
            None => return Ok(()),
        };

        #[cfg(not(test))]
        let install_result = {
            let running_app_path = cx.update(|cx| cx.app_path())?;

            let channel = cx.update(|cx| ReleaseChannel::global(cx).dev_name());
            cx.background_spawn(Self::install_release(
                installer_dir,
                target_path.clone(),
                running_app_path,
                channel,
                newer_version.clone(),
            ))
            .await
        };
        let new_binary_path = install_result
            .with_context(|| format!("Failed to install update at: {}", target_path.display()))?;
        if let Some(new_binary_path) = new_binary_path {
            cx.update(|cx| cx.set_restart_path(new_binary_path));
        }

        Self::mark_ready_to_restart(&this, newer_version, cx).await;
        Ok(())
    }

    async fn mark_ready_to_restart(this: &Entity<Self>, version: Version, cx: &mut AsyncApp) {
        let kvp = cx.update(|cx| KeyValueStore::global(cx));
        kvp.write_kvp(
            SHOULD_SHOW_UPDATE_NOTIFICATION_KEY.into(),
            version.to_string(),
        )
        .await
        .log_err();
        this.update(cx, |this, cx| {
            this.status = AutoUpdateStatus::Updated { version };
            cx.notify();
        });
    }

    fn check_if_fetched_version_is_newer(
        release_channel: ReleaseChannel,
        app_commit_sha: Result<Option<String>>,
        installed_version: Version,
        fetched_version: String,
        status: AutoUpdateStatus,
    ) -> Result<Option<Version>> {
        let fetched_version = fetched_version.parse::<Version>()?;

        match release_channel {
            ReleaseChannel::Nightly => {
                let should_download = if let AutoUpdateStatus::Updated { version } = status {
                    fetched_version != version
                } else {
                    let fetched_sha = fetched_version.build.as_str().rsplit('.').next();
                    app_commit_sha
                        .ok()
                        .flatten()
                        .is_none_or(|sha| fetched_sha != Some(sha.as_str()))
                };
                Ok(should_download.then_some(fetched_version))
            }
            _ => {
                let current_version = if let AutoUpdateStatus::Updated { version } = status {
                    version
                } else {
                    installed_version
                };
                Ok(Self::check_if_fetched_version_is_newer_non_nightly(
                    current_version,
                    fetched_version,
                ))
            }
        }
    }

    fn check_dependencies() -> Result<()> {
        #[cfg(target_os = "linux")]
        if which::which("rsync").is_err() {
            let install_hint = linux_rsync_install_hint();
            return Err(MissingDependencyError(format!(
                "rsync is required for auto-updates but is not installed. {install_hint}"
            ))
            .into());
        }

        Ok(())
    }

    async fn target_path(installer_dir: &InstallerDir) -> Result<PathBuf> {
        let filename = match OS {
            "macos" => anyhow::Ok("Jzedi.zip"),
            "linux" => Ok("zed.tar.gz"),
            "windows" => Ok("Zed.exe"),
            unsupported_os => anyhow::bail!("not supported: {unsupported_os}"),
        }?;

        Ok(installer_dir.path().join(filename))
    }

    #[cfg_attr(test, allow(dead_code))]
    async fn install_release(
        installer_dir: InstallerDir,
        target_path: PathBuf,
        running_app_path: PathBuf,
        channel: &str,
        version: Version,
    ) -> Result<Option<PathBuf>> {
        match OS {
            #[cfg(target_os = "macos")]
            "macos" => {
                let _installer_dir = installer_dir;
                jzedi::install(&target_path, &running_app_path, &version).map(Some)
            }
            "linux" => {
                install_release_linux(&installer_dir, &target_path, channel, running_app_path).await
            }
            "windows" => install_release_windows(&target_path).await,
            unsupported_os => anyhow::bail!("not supported: {unsupported_os}"),
        }
    }

    fn check_if_fetched_version_is_newer_non_nightly(
        mut installed_version: Version,
        fetched_version: Version,
    ) -> Option<Version> {
        // For non-nightly releases, ignore build and pre-release fields as they're not provided by our endpoints right now.
        installed_version.pre = semver::Prerelease::EMPTY;
        installed_version.build = semver::BuildMetadata::EMPTY;
        (fetched_version > installed_version).then_some(fetched_version)
    }

    pub fn take_update_notification(&self, cx: &App) -> Task<Result<bool>> {
        let kvp = KeyValueStore::global(cx);
        let version = self.current_version.clone();
        let existing_profile = workspace::AppState::try_global(cx)
            .is_some_and(|state| state.session.read(cx).last_session_id().is_some());
        #[cfg(feature = "test-support")]
        let test_info = cx
            .try_global::<TestBundleLaunch>()
            .map(|fixture| fixture.0.clone());
        #[cfg(not(feature = "test-support"))]
        let test_info: Option<plist::Value> = None;

        cx.background_spawn(async move {
            let info = if let Some(info) = test_info {
                info
            } else if jzedi::bundled() {
                jzedi::bundle_info()?
            } else {
                return Ok(false);
            };
            jzedi::record_bundle_launch(&kvp, &info, &version, existing_profile).await
        })
    }
}

async fn download_remote_server_binary(
    target_path: &PathBuf,
    release: ReleaseAsset,
    client: Arc<HttpClientWithUrl>,
) -> Result<()> {
    let temp = tempfile::Builder::new().tempfile_in(remote_servers_dir())?;
    let mut temp_file = File::create(&temp).await?;

    let mut response = client.get(&release.url, Default::default(), true).await?;
    anyhow::ensure!(
        response.status().is_success(),
        "failed to download remote server release: {:?}",
        response.status()
    );
    smol::io::copy(response.body_mut(), &mut temp_file).await?;
    smol::fs::rename(&temp, &target_path).await?;

    Ok(())
}

async fn cleanup_remote_server_cache(
    platform_dir: &Path,
    keep_path: &Path,
    limit: usize,
) -> Result<()> {
    if limit == 0 {
        return Ok(());
    }

    let mut entries = smol::fs::read_dir(platform_dir).await?;
    let now = SystemTime::now();
    let mut candidates = Vec::new();

    while let Some(entry) = entries.next().await {
        let entry = entry?;
        let path = entry.path();
        if path.extension() != Some(OsStr::new("gz")) {
            continue;
        }

        let mtime = if path == keep_path {
            now
        } else {
            smol::fs::metadata(&path)
                .await
                .and_then(|metadata| metadata.modified())
                .unwrap_or(SystemTime::UNIX_EPOCH)
        };

        candidates.push((path, mtime));
    }

    if candidates.len() <= limit {
        return Ok(());
    }

    candidates.sort_by(|(path_a, time_a), (path_b, time_b)| {
        time_b.cmp(time_a).then_with(|| path_a.cmp(path_b))
    });

    for (index, (path, _)) in candidates.into_iter().enumerate() {
        if index < limit || path == keep_path {
            continue;
        }

        if let Err(error) = smol::fs::remove_file(&path).await {
            log::warn!(
                "Failed to remove old remote server archive {:?}: {}",
                path,
                error
            );
        }
    }

    Ok(())
}

async fn download_release(
    target_path: &Path,
    release: ReleaseAsset,
    integrity: Option<(u64, &str)>,
    client: Arc<HttpClientWithUrl>,
    mut on_progress: impl FnMut(Option<f32>),
) -> Result<()> {
    let mut target_file = File::create(&target_path).await?;

    let mut response = client.get(&release.url, Default::default(), true).await?;
    anyhow::ensure!(
        response.status().is_success(),
        "failed to download update: {:?}",
        response.status()
    );

    let total_bytes = integrity.map(|(size, _)| size).or_else(|| {
        response
            .headers()
            .get(http_client::http::header::CONTENT_LENGTH)
            .and_then(|value| value.to_str().ok())
            .and_then(|value| value.parse::<u64>().ok())
    });
    let total_bytes = total_bytes.filter(|size| *size > 0);

    let mut hash = Sha256::new();
    let mut downloaded_bytes: u64 = 0;
    let mut last_reported_percent: Option<u8> = None;
    let mut buffer = [0u8; 8192];
    let body = response.body_mut();
    loop {
        let bytes_read = body.read(&mut buffer).await?;
        if bytes_read == 0 {
            break;
        }
        downloaded_bytes += bytes_read as u64;
        if let Some((size, _)) = integrity {
            anyhow::ensure!(downloaded_bytes <= size, "Oversized Jzedi download");
            hash.update(&buffer[..bytes_read]);
        }
        target_file.write_all(&buffer[..bytes_read]).await?;

        if let Some(total_bytes) = total_bytes {
            // Reserve 100% in the rounded UI label until the checksum is verified.
            let maximum = if integrity.is_some() { 0.99 } else { 1.0 };
            let fraction = (downloaded_bytes as f32 / total_bytes as f32).clamp(0.0, maximum);
            // Only report when the whole-number percentage changes to avoid notifying the UI on every chunk.
            let percent = (fraction * 100.0) as u8;
            if last_reported_percent != Some(percent) {
                last_reported_percent = Some(percent);
                on_progress(Some(fraction));
            }
        }
    }
    target_file.flush().await?;
    if let Some((size, digest)) = integrity {
        jzedi::verify(hash, downloaded_bytes, size, digest)?;
    }
    if total_bytes.is_some() && last_reported_percent != Some(100) {
        on_progress(Some(1.0));
    }
    log::info!("downloaded update. path:{:?}", target_path);

    Ok(())
}

async fn install_release_linux(
    temp_dir: &InstallerDir,
    downloaded_tar_gz: &Path,
    channel: &str,
    running_app_path: PathBuf,
) -> Result<Option<PathBuf>> {
    let home_dir = PathBuf::from(env::var("HOME").context("no HOME env var set")?);

    let extracted = temp_dir.path().join("zed");
    fs::create_dir_all(&extracted)
        .await
        .context("failed to create directory into which to extract update")?;

    let mut cmd = new_command("tar");
    cmd.arg("-xzf")
        .arg(&downloaded_tar_gz)
        .arg("-C")
        .arg(&extracted);
    let output = cmd
        .output()
        .await
        .with_context(|| "failed to extract: {cmd}")?;

    anyhow::ensure!(
        output.status.success(),
        "failed to extract {:?} to {:?}: {:?}",
        downloaded_tar_gz,
        extracted,
        String::from_utf8_lossy(&output.stderr)
    );

    let suffix = if channel != "stable" {
        format!("-{}", channel)
    } else {
        String::default()
    };
    let app_folder_name = format!("zed{}.app", suffix);

    let from = extracted.join(&app_folder_name);
    let mut to = home_dir.join(".local");

    let expected_suffix = format!("{}/libexec/zed-editor", app_folder_name);

    if let Some(prefix) = running_app_path
        .to_str()
        .and_then(|str| str.strip_suffix(&expected_suffix))
    {
        to = PathBuf::from(prefix);
    }

    let mut cmd = new_command("rsync");
    cmd.args(["-av", "--delete"]).arg(&from).arg(&to);
    let output = cmd
        .output()
        .await
        .with_context(|| "failed to rsync: {cmd}")?;

    anyhow::ensure!(
        output.status.success(),
        "failed to copy Zed update from {:?} to {:?}: {:?}",
        from,
        to,
        String::from_utf8_lossy(&output.stderr)
    );

    Ok(Some(to.join(expected_suffix)))
}

/// Removes stale installer dirs from the system temp dir. Older Zed versions
/// leaked one per update by deleting the dir while the downloaded disk image
/// was still mounted inside it, which made the deletion fail silently.
#[cfg(any(rust_analyzer, all(not(target_os = "windows"), not(test))))]
async fn cleanup_stale_installer_dirs() {
    const STALE_INSTALLER_DIR_AGE: Duration = Duration::from_secs(24 * 60 * 60);

    let temp_dir = std::env::temp_dir();
    let Ok(mut entries) = fs::read_dir(&temp_dir).await else {
        log::warn!("failed to read temp dir {temp_dir:?} while cleaning up installer dirs");
        return;
    };
    while let Some(entry) = entries.next().await {
        let Ok(entry) = entry else {
            continue;
        };
        if !entry
            .file_name()
            .to_string_lossy()
            .starts_with(INSTALLER_DIR_PREFIX)
        {
            continue;
        }
        // Leave recent dirs alone, as they may belong to an update currently
        // in progress in another Zed instance.
        let is_stale = entry.metadata().await.ok().is_some_and(|metadata| {
            metadata.is_dir()
                && metadata.modified().ok().is_some_and(|modified| {
                    SystemTime::now()
                        .duration_since(modified)
                        .is_ok_and(|age| age > STALE_INSTALLER_DIR_AGE)
                })
        });
        if is_stale {
            if let Err(error) = fs::remove_dir_all(entry.path()).await {
                log::warn!(
                    "failed to remove stale installer dir {:?}: {error}",
                    entry.path()
                );
            } else {
                log::info!("removed stale installer dir {:?}", entry.path());
            }
        }
    }
}

async fn cleanup_windows() -> Result<()> {
    let parent = std::env::current_exe()?
        .parent()
        .context("No parent dir for Zed.exe")?
        .to_owned();

    // keep in sync with crates/auto_update_helper/src/updater.rs
    _ = smol::fs::remove_dir(parent.join("updates")).await;
    _ = smol::fs::remove_dir(parent.join("install")).await;
    _ = smol::fs::remove_dir(parent.join("old")).await;

    Ok(())
}

async fn install_release_windows(downloaded_installer: &Path) -> Result<Option<PathBuf>> {
    let mut cmd = new_command(downloaded_installer);
    cmd.arg("/verysilent")
        .arg("/update=true")
        .arg("/MERGETASKS=!desktopicon");
    let output = cmd.output().await?;
    anyhow::ensure!(
        output.status.success(),
        "failed to start installer: {:?}",
        String::from_utf8_lossy(&output.stderr)
    );
    // We return the path to the update helper program, because it will
    // perform the final steps of the update process, copying the new binary,
    // deleting the old one, and launching the new binary.
    let helper_path = std::env::current_exe()?
        .parent()
        .context("No parent dir for Zed.exe")?
        .join("tools")
        .join("auto_update_helper.exe");
    Ok(Some(helper_path))
}

pub async fn finalize_auto_update_on_quit() {
    let Some(installer_path) = std::env::current_exe()
        .ok()
        .and_then(|p| p.parent().map(|p| p.join("updates")))
    else {
        return;
    };

    // The installer will create a flag file after it finishes updating
    let flag_file = installer_path.join("versions.txt");
    if flag_file.exists()
        && let Some(helper) = installer_path
            .parent()
            .map(|p| p.join("tools").join("auto_update_helper.exe"))
    {
        let mut command = util::command::new_command(helper);
        command.arg("--launch");
        command.arg("false");
        if let Ok(mut cmd) = command.spawn() {
            _ = cmd.status().await;
        }
    }
}

#[cfg(test)]
mod tests {
    use client::Client;
    use clock::FakeSystemClock;
    use futures::channel::oneshot;
    use gpui::{TestAppContext, UpdateGlobal};
    use http_client::{FakeHttpClient, Response};
    use settings::default_settings;
    use std::{
        rc::Rc,
        sync::{
            Arc,
            atomic::{self, AtomicBool},
        },
    };
    use tempfile::tempdir;

    #[ctor::ctor(unsafe)]
    fn init_logger() {
        zlog::init_test();
    }

    use super::*;

    pub(super) struct InstallOverride(pub Rc<dyn Fn(&Path, &AsyncApp) -> Result<Option<PathBuf>>>);
    impl Global for InstallOverride {}

    pub(super) struct InstalledUpdateOverride(pub (Version, PathBuf));
    impl Global for InstalledUpdateOverride {}

    #[gpui::test]
    fn test_auto_update_defaults_to_true(cx: &mut TestAppContext) {
        cx.update(|cx| {
            let mut store = SettingsStore::new(cx, &settings::default_settings());
            store
                .set_default_settings(&default_settings(), cx)
                .expect("Unable to set default settings");
            store
                .set_user_settings("{}", cx)
                .expect("Unable to set user settings");
            cx.set_global(store);
            assert!(AutoUpdateSetting::get_global(cx).0);
            assert_eq!(
                AutoUpdateSetting::get_global(cx).1,
                settings::UpdateChannel::Stable
            );
        });
    }

    #[cfg(target_os = "macos")]
    #[gpui::test]
    async fn test_jzedi_update_requires_a_package_only_for_a_newer_release(
        cx: &mut TestAppContext,
    ) {
        cx.update(settings::init);
        for (remote_tag, missing_package) in [("v0.100.0", false), ("v0.100.1", true)] {
            let client = FakeHttpClient::create(move |request| async move {
                assert_eq!(
                    request.uri().path(),
                    "/repos/bastiencantet/Jzedi/releases/latest"
                );
                let body = format!(
                    r#"{{"tag_name":"{remote_tag}","prerelease":false,"draft":false,"assets":[]}}"#
                );
                Ok(Response::new(body.into()))
            });
            let updater = cx.update(|cx| {
                let client = Client::new(Arc::new(FakeSystemClock::new()), client, cx);
                cx.new(|cx| AutoUpdater::new(Version::new(0, 100, 0), client, cx))
            });
            let result = cx
                .spawn({
                    let updater = updater.clone();
                    |mut cx| async move {
                        AutoUpdater::update(updater, AutoUpdateStatus::Idle, &mut cx).await
                    }
                })
                .await;
            if missing_package {
                assert_eq!(
                    result.unwrap_err().to_string(),
                    "Missing Jzedi Apple Silicon package"
                );
            } else {
                result.unwrap();
                assert_eq!(
                    updater.read_with(cx, |updater, _| updater.status()),
                    AutoUpdateStatus::Idle
                );
            }
        }
    }

    #[gpui::test]
    async fn test_jzedi_changelog_requests_the_installed_tag() {
        let client = FakeHttpClient::create(|request| async move {
            assert_eq!(request.uri().host(), Some("api.github.com"));
            assert_eq!(
                request.uri().path(),
                format!(
                    "/repos/bastiencantet/Jzedi/releases/tags/v{}",
                    release_version()
                )
            );
            Ok(Response::builder()
                .status(404)
                .body(r#"{"body":"not the installed release"}"#.into())
                .unwrap())
        });
        assert_eq!(
            load_release_notes(&client).await.err().unwrap().to_string(),
            "GitHub changelog request failed (404 Not Found)"
        );
        assert_eq!(
            release_notes_url(),
            format!(
                "https://github.com/bastiencantet/Jzedi/releases/tag/v{}",
                release_version()
            )
        );
    }

    #[gpui::test]
    async fn test_jzedi_empty_changelog_retains_the_installed_version_link() {
        for body in [None, Some("   ")] {
            let client = FakeHttpClient::create(move |_| async move {
                let payload = serde_json::json!({
                    "tag_name": format!("v{}", release_version()),
                    "body": body,
                })
                .to_string();
                Ok(Response::new(payload.into()))
            });
            let notes = load_release_notes(&client).await.unwrap();
            assert!(
                notes
                    .body
                    .contains(&format!("[Open Jzedi Changelog]({})", release_notes_url()))
            );
        }
    }

    #[gpui::test]
    async fn test_jzedi_changelog_rejects_successful_response_for_another_tag() {
        let client = FakeHttpClient::create(|request| async move {
            assert_eq!(request.uri().scheme_str(), Some("https"));
            assert!(
                !request
                    .headers()
                    .contains_key(http_client::http::header::AUTHORIZATION)
            );
            let payload = r#"{"tag_name":"v0.0.1","body":"Wrong changelog"}"#;
            Ok(Response::new(payload.into()))
        });
        let error = load_release_notes(&client).await.err().unwrap();
        assert_eq!(
            error.to_string(),
            format!(
                "GitHub returned changelog for v0.0.1, expected v{}",
                release_version()
            )
        );
    }

    #[gpui::test]
    async fn test_jzedi_offline_changelog_reuses_only_verified_notes_for_its_tag() {
        let cache = KeyValueStore::open_test_db("jzedi_offline_notes").await;
        let version = "0.1.29";
        let online = FakeHttpClient::create(|request| async move {
            assert_eq!(
                request.uri().path(),
                "/repos/bastiencantet/Jzedi/releases/tags/v0.1.29"
            );
            Ok(Response::new(
                r##"{"tag_name":"v0.1.29","body":"# Jzedi 0.1.29"}"##.into(),
            ))
        });
        let offline = FakeHttpClient::create(|_| async move { anyhow::bail!("offline") });
        let wrong_tag = FakeHttpClient::create(|_| async move {
            Ok(Response::new(
                r##"{"tag_name":"v0.1.27","body":"# Another build"}"##.into(),
            ))
        });
        assert!(
            jzedi::load_release_notes_for_version(&offline, version, Some(&cache))
                .await
                .is_err()
        );
        let shown = jzedi::load_release_notes_for_version(&online, version, Some(&cache))
            .await
            .unwrap();
        assert_eq!(shown.body, "# Jzedi 0.1.29");
        assert!(
            jzedi::load_release_notes_for_version(&wrong_tag, version, Some(&cache))
                .await
                .is_err()
        );
        let cached = jzedi::load_release_notes_for_version(&offline, version, Some(&cache))
            .await
            .unwrap();
        assert_eq!(cached.body, shown.body);
        assert!(
            jzedi::load_release_notes_for_version(&offline, "0.1.31", Some(&cache))
                .await
                .is_err()
        );
        for status in [503u16, 429, 408, 404] {
            let client = FakeHttpClient::create(move |_| async move {
                Ok(Response::builder().status(status).body("".into()).unwrap())
            });
            let notes = jzedi::load_release_notes_for_version(&client, version, Some(&cache)).await;
            if status == 404 {
                assert!(notes.is_err());
            } else {
                assert_eq!(notes.unwrap().body, shown.body);
                assert!(
                    jzedi::load_release_notes_for_version(&client, "0.1.31", Some(&cache))
                        .await
                        .is_err()
                );
            }
        }
    }

    #[gpui::test]
    async fn test_jzedi_interrupted_changelog_body_uses_only_cached_notes_for_its_tag() {
        use futures::TryStreamExt;
        use http_client::AsyncBody;
        use std::io::{Error, ErrorKind};

        let cache = KeyValueStore::open_test_db("jzedi_interrupted_release_notes").await;
        let version = "0.1.27";
        let online = FakeHttpClient::create(|_| async {
            Ok(Response::new(
                r##"{"tag_name":"v0.1.27","body":"# Verified 0.1.27 notes"}"##.into(),
            ))
        });
        let interrupted = FakeHttpClient::create(|_| async {
            let fragments = futures::stream::iter([
                Ok(r#"{"tag_name":"v0.1.27","body":"partial notes"#.as_bytes()),
                Err(Error::new(ErrorKind::ConnectionReset, "connection reset")),
            ]);
            Ok(Response::new(AsyncBody::from_reader(
                fragments.into_async_read(),
            )))
        });

        let error = jzedi::load_release_notes_for_version(&interrupted, version, Some(&cache))
            .await
            .err()
            .expect("a partial response is not a cache entry");
        assert_eq!(
            error.downcast_ref::<Error>().unwrap().kind(),
            ErrorKind::ConnectionReset
        );

        jzedi::load_release_notes_for_version(&online, version, Some(&cache))
            .await
            .unwrap();
        let fallback = jzedi::load_release_notes_for_version(&interrupted, version, Some(&cache))
            .await
            .unwrap();
        assert_eq!(fallback.body, "# Verified 0.1.27 notes");
        assert!(
            jzedi::load_release_notes_for_version(&interrupted, "0.1.26", Some(&cache))
                .await
                .is_err()
        );
    }

    #[gpui::test]
    async fn test_jzedi_update_channel_restarts_checks_and_never_downgrades(
        cx: &mut TestAppContext,
    ) {
        use std::sync::atomic::AtomicUsize;
        let requests = Arc::new(AtomicUsize::new(0));
        let http = FakeHttpClient::create({
            let requests = requests.clone();
            move |request| {
                let index = requests.fetch_add(1, atomic::Ordering::SeqCst);
                async move {
                    if index == 1 {
                        assert_eq!(request.uri().path(), "/repos/bastiencantet/Jzedi/releases");
                        assert_eq!(request.uri().query(), Some("per_page=30"));
                        let body = serde_json::json!([{
                            "tag_name":"v0.1.32", "draft":false,"prerelease":true,
                            "assets":[{"name":"Jzedi-macOS-arm64-0.1.32.zip","size":10,"digest": format!("sha256:{}", "a".repeat(64))}]
                        }]);
                        Ok(Response::new(body.to_string().into()))
                    } else {
                        assert_eq!(
                            request.uri().path(),
                            "/repos/bastiencantet/Jzedi/releases/latest"
                        );
                        if index == 0 {
                            return std::future::pending().await;
                        }
                        Ok(Response::new(r#"{"tag_name":"v0.1.30","draft":false,"prerelease":false,"assets":[]}"#.into()))
                    }
                }
            }
        });
        let updater = cx.update(|cx| {
            settings::init(cx);
            cx.set_global(db::AppDatabase::test_new());
            release_channel::init_test(Version::new(0, 1, 32), ReleaseChannel::Stable, cx);
            let client = Client::new(Arc::new(FakeSystemClock::new()), http, cx);
            crate::init(client, cx);
            AutoUpdater::get(cx).unwrap()
        });
        cx.run_until_parked();
        for (index, channel) in ["beta", "stable"].into_iter().enumerate() {
            cx.update(|cx| {
                cx.update_global::<SettingsStore, _>(|store, cx| {
                    store
                        .set_user_settings(
                            &serde_json::json!({"update_channel":channel}).to_string(),
                            cx,
                        )
                        .expect("valid update channel");
                })
            });
            cx.run_until_parked();
            assert_eq!(requests.load(atomic::Ordering::SeqCst), index + 2);
            assert_eq!(
                updater.read_with(cx, |updater, _| updater.status()),
                AutoUpdateStatus::Idle
            );
        }
    }

    #[gpui::test]
    async fn test_disabling_automatic_updates_cancels_the_check_but_allows_manual_retry(
        cx: &mut TestAppContext,
    ) {
        use std::sync::atomic::AtomicUsize;

        let requests = Arc::new(AtomicUsize::new(0));
        let fake_client_http = FakeHttpClient::create({
            let requests = requests.clone();
            move |request| {
                assert_eq!(
                    request.uri().path(),
                    "/repos/bastiencantet/Jzedi/releases/latest"
                );
                let attempt = requests.fetch_add(1, atomic::Ordering::SeqCst);
                async move {
                    match attempt {
                        // The first connection stalls until Auto Update is disabled.
                        // The manual retry also stalls, this time until system wake.
                        0 | 2 => std::future::pending().await,
                        1 => Ok(Response::builder().status(503).body("".into()).unwrap()),
                        3 => Ok(Response::new(
                            r#"{"tag_name":"v0.100.0","prerelease":false,"draft":false,"assets":[]}"#
                                .into(),
                        )),
                        _ => panic!("unexpected update request"),
                    }
                }
            }
        });
        let updater = cx.update(|cx| {
            settings::init(cx);
            cx.set_global(db::AppDatabase::test_new());
            let current_version = Version::new(0, 100, 0);
            release_channel::init_test(current_version, ReleaseChannel::Stable, cx);
            let client = Client::new(Arc::new(FakeSystemClock::new()), fake_client_http, cx);
            crate::init(client, cx);
            AutoUpdater::get(cx).unwrap()
        });
        cx.run_until_parked();
        assert_eq!(requests.load(atomic::Ordering::SeqCst), 1);
        assert_eq!(
            updater.read_with(cx, |updater, _| updater.status()),
            AutoUpdateStatus::Checking
        );

        cx.update(|cx| {
            SettingsStore::update_global(cx, |store, cx| {
                store
                    .set_user_settings(r#"{ "auto_update": false }"#, cx)
                    .unwrap();
            });
        });
        updater.update(cx, |updater, cx| {
            assert!(updater.pending_poll.is_none());
            assert_eq!(updater.status(), AutoUpdateStatus::Idle);
            updater.restart_after_wake(cx);
        });
        cx.run_until_parked();
        assert_eq!(requests.load(atomic::Ordering::SeqCst), 1);

        updater.update(cx, |updater, cx| {
            updater.poll(UpdateCheckType::Manual, cx);
            // Observers run before the HTTP task reaches its first await.
            assert_eq!(updater.status(), AutoUpdateStatus::Checking);
        });
        cx.run_until_parked();
        updater.update(cx, |updater, cx| {
            let error = updater.status();
            assert!(matches!(error, AutoUpdateStatus::Errored { .. }));
            assert!(!AutoUpdateSetting::get_global(cx).0);
            updater.dismiss_status(error, cx);

            updater.poll(UpdateCheckType::Manual, cx);
            assert_eq!(updater.status(), AutoUpdateStatus::Checking);
            assert!(updater.dismissed_status().is_none());
        });
        cx.run_until_parked();
        assert_eq!(requests.load(atomic::Ordering::SeqCst), 3);
        updater.update(cx, |updater, cx| {
            assert_eq!(updater.status(), AutoUpdateStatus::Checking);
            updater.restart_after_wake(cx);
        });
        cx.run_until_parked();
        assert_eq!(requests.load(atomic::Ordering::SeqCst), 4);
        assert_eq!(
            updater.read_with(cx, |updater, _| updater.status()),
            AutoUpdateStatus::Idle
        );
    }

    #[cfg(target_os = "macos")]
    async fn run_manual_update(
        updater: &Entity<AutoUpdater>,
        cx: &mut TestAppContext,
    ) -> AutoUpdateStatus {
        let (sender, receiver) = oneshot::channel();
        let mut sender = Some(sender);
        let mut checked = false;
        let _subscription = cx.update(|cx| {
            cx.observe(updater, move |updater, cx| {
                let status = updater.read(cx).status();
                checked |= matches!(status, AutoUpdateStatus::Checking);
                if checked
                    && matches!(
                        status,
                        AutoUpdateStatus::Errored { .. } | AutoUpdateStatus::Updated { .. }
                    )
                    && let Some(sender) = sender.take()
                {
                    sender.send(status).ok();
                }
            })
        });
        updater.update(cx, |updater, cx| updater.poll(UpdateCheckType::Manual, cx));
        receiver.await.expect("manual update did not finish")
    }

    #[cfg(target_os = "macos")]
    #[gpui::test]
    async fn test_manual_update_recovers_an_installed_upgrade_without_http(
        cx: &mut TestAppContext,
    ) {
        let current = Version::new(0, 1, 26);
        let installed = Version::new(0, 1, 27);
        let fixture = tempfile::tempdir().unwrap();
        let verified_bundle = fixture.path().join("Verified Jzedi.app");
        let updater = cx.update(|cx| {
            cx.set_global(db::AppDatabase::test_new());
            settings::init(cx);
            let http = FakeHttpClient::create(|_| async {
                panic!("an already installed upgrade must be recoverable offline");
            });
            let client = Client::new(Arc::new(FakeSystemClock::new()), http, cx);
            cx.set_global(InstalledUpdateOverride((
                installed.clone(),
                verified_bundle.clone(),
            )));
            cx.new(|cx| AutoUpdater::new(current, client, cx))
        });

        assert_eq!(
            run_manual_update(&updater, cx).await,
            AutoUpdateStatus::Updated {
                version: installed.clone()
            }
        );
        let restart = cx.expect_restart();
        cx.update(|cx| cx.restart_with_result()).await.unwrap();
        assert_eq!(restart.await.unwrap(), (Some(verified_bundle), Vec::new()));
        let kvp = cx.read(KeyValueStore::global);
        assert!(
            jzedi::record_launch(&kvp, &installed, 61, false)
                .await
                .unwrap()
        );
        assert!(
            !jzedi::record_launch(&kvp, &installed, 61, false)
                .await
                .unwrap()
        );
    }

    #[cfg(target_os = "macos")]
    #[gpui::test]
    async fn test_manual_update_retries_failed_download_and_failed_install(
        cx: &mut TestAppContext,
    ) {
        use std::{cell::RefCell, sync::atomic::AtomicUsize};

        cx.background_executor.allow_parking();
        let archive = b"fixture package";
        let download_count = Arc::new(AtomicUsize::new(0));
        let installs = Rc::new(RefCell::new(Vec::new()));
        let fixture = tempfile::tempdir().unwrap();
        let verified_bundle = fixture.path().join("Updated Jzedi.app");
        let version = Version::new(0, 1, 27);
        let metadata = serde_json::json!({
            "tag_name": format!("v{version}"),
            "draft": false,
            "prerelease": false,
            "assets": [{
                "name": format!("Jzedi-macOS-arm64-{version}.zip"),
                "size": archive.len(),
                "digest": format!("sha256:{:x}", Sha256::digest(archive)),
            }],
        })
        .to_string();

        let updater = cx.update(|cx| {
            settings::init(cx);
            cx.set_global(db::AppDatabase::test_new());
            cx.set_global(InstallOverride(Rc::new({
                let installs = installs.clone();
                let verified_bundle = verified_bundle.clone();
                move |archive_path, _| {
                    assert_eq!(std::fs::read(&archive_path)?.as_slice(), archive.as_slice());
                    let mut installs = installs.borrow_mut();
                    installs.push(archive_path.to_path_buf());
                    if installs.len() == 1 {
                        anyhow::bail!("simulated install failure");
                    }
                    Ok(Some(verified_bundle.clone()))
                }
            })));
            let fake = FakeHttpClient::create({
                let download_count = download_count.clone();
                move |request| {
                    let metadata = metadata.clone();
                    let download_count = download_count.clone();
                    let authority = request.uri().host().unwrap();
                    assert!(!request.headers().contains_key(http_client::http::header::AUTHORIZATION));
                    let body = match (authority, request.uri().path()) {
                        ("api.github.com", "/repos/bastiencantet/Jzedi/releases/latest") => metadata,
                        ("github.com", "/bastiencantet/Jzedi/releases/download/v0.1.27/Jzedi-macOS-arm64-0.1.27.zip") => {
                            let attempt = download_count.fetch_add(1, atomic::Ordering::SeqCst);
                            let length = if attempt == 0 { archive.len() - 1 } else { archive.len() };
                            String::from_utf8(archive[..length].to_vec()).unwrap()
                        }
                        _ => panic!("unexpected update URL: {}", request.uri()),
                    };
                    async move { Ok(Response::new(body.into())) }
                }
            });
            let client = Client::new(Arc::new(FakeSystemClock::new()), fake, cx);
            cx.new(|cx| AutoUpdater::new(Version::new(0, 1, 26), client, cx))
        });

        let kvp = cx.read(KeyValueStore::global);
        for expected in ["failed integrity verification", "simulated install failure"] {
            let AutoUpdateStatus::Errored { error } = run_manual_update(&updater, cx).await else {
                panic!("a failed update must provide an error");
            };
            assert!(format!("{error:#}").contains(expected));
            assert!(
                kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)
                    .unwrap()
                    .is_none()
            );
        }
        assert_eq!(
            run_manual_update(&updater, cx).await,
            AutoUpdateStatus::Updated {
                version: version.clone()
            }
        );
        assert_eq!(download_count.load(atomic::Ordering::SeqCst), 3);
        let installs = installs.borrow();
        assert_eq!(installs.len(), 2);
        assert_ne!(installs[0], installs[1]);
        assert_eq!(
            kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY).unwrap(),
            Some(version.to_string()),
        );
        drop(installs);

        let restart = cx.expect_restart();
        cx.update(|cx| cx.restart_with_result()).await.unwrap();
        assert_eq!(restart.await.unwrap(), (Some(verified_bundle), Vec::new()));
    }

    #[gpui::test]
    async fn test_auto_update_downloads(cx: &mut TestAppContext) {
        cx.background_executor.allow_parking();
        zlog::init_test();
        let release_available = Arc::new(AtomicBool::new(false));

        let (dmg_tx, dmg_rx) = oneshot::channel::<String>();

        cx.update(|cx| {
            settings::init(cx);
            cx.set_global(db::AppDatabase::test_new());

            let current_version = semver::Version::new(0, 100, 0);
            release_channel::init_test(current_version, ReleaseChannel::Stable, cx);

            let clock = Arc::new(FakeSystemClock::new());
            let release_available = Arc::clone(&release_available);
            let dmg_rx = Arc::new(parking_lot::Mutex::new(Some(dmg_rx)));
            let fake_client_http = FakeHttpClient::create(move |req| {
                let release_available = release_available.load(atomic::Ordering::Relaxed);
                let dmg_rx = dmg_rx.clone();
                async move {
                if req.uri().path() == "/repos/bastiencantet/Jzedi/releases/latest" {
                    if release_available {
                        return Ok(Response::builder().status(200).body(
                            r#"{"tag_name":"v0.100.1","prerelease":false,"draft":false,"assets":[{"name":"Jzedi-macOS-arm64-0.100.1.zip","size":17,"digest":"sha256:8db332cc94a1b4c638f6a6a30296ed6481ad6f0f187158e23127a27e7807e96c"}]}"#.into()
                        ).unwrap());
                    } else {
                        return Ok(Response::builder().status(200).body(
                            r#"{"tag_name":"v0.100.0","prerelease":false,"draft":false,"assets":[{"name":"Jzedi-macOS-arm64-0.100.0.zip","size":17,"digest":"sha256:8db332cc94a1b4c638f6a6a30296ed6481ad6f0f187158e23127a27e7807e96c"}]}"#.into()
                        ).unwrap());
                    }
                } else if req.uri().path() == "/bastiencantet/Jzedi/releases/download/v0.100.1/Jzedi-macOS-arm64-0.100.1.zip" {
                    return Ok(Response::builder().status(200).body({
                        let dmg_rx = dmg_rx.lock().take().unwrap();
                        dmg_rx.await.unwrap().into()
                    }).unwrap());
                }
                Ok(Response::builder().status(404).body("".into()).unwrap())
                }
            });
            let client = Client::new(clock, fake_client_http, cx);
            crate::init(client, cx);
        });

        let auto_updater = cx.update(|cx| AutoUpdater::get(cx).expect("auto updater should exist"));

        cx.background_executor.run_until_parked();

        auto_updater.read_with(cx, |updater, _| {
            assert_eq!(updater.status(), AutoUpdateStatus::Idle);
            assert_eq!(updater.current_version(), semver::Version::new(0, 100, 0));
        });

        release_available.store(true, atomic::Ordering::SeqCst);
        cx.background_executor.advance_clock(POLL_INTERVAL);
        cx.background_executor.run_until_parked();

        loop {
            cx.background_executor.timer(Duration::from_millis(0)).await;
            cx.run_until_parked();
            let status = auto_updater.read_with(cx, |updater, _| updater.status());
            if !matches!(status, AutoUpdateStatus::Idle) {
                break;
            }
        }
        let status = auto_updater.read_with(cx, |updater, _| updater.status());
        assert_eq!(
            status,
            AutoUpdateStatus::Downloading {
                version: semver::Version::new(0, 100, 1),
                progress: None,
            }
        );

        // A manual check joins an active download. Disabling scheduled
        // checks afterwards must leave this user-initiated update running.
        auto_updater.update(cx, |updater, cx| updater.poll(UpdateCheckType::Manual, cx));
        cx.update(|cx| {
            SettingsStore::update_global(cx, |store, cx| {
                store
                    .set_user_settings(r#"{ "auto_update": false }"#, cx)
                    .unwrap();
            });
        });
        auto_updater.read_with(cx, |updater, _| {
            assert_eq!(updater.update_check_type(), UpdateCheckType::Manual);
            assert!(updater.pending_poll.is_some());
            assert!(matches!(
                updater.status(),
                AutoUpdateStatus::Downloading { .. }
            ));
        });

        dmg_tx.send("<fake-zed-update>".to_owned()).unwrap();

        let tmp_dir = Arc::new(tempdir().unwrap());

        cx.update(|cx| {
            let tmp_dir = tmp_dir.clone();
            cx.set_global(InstallOverride(Rc::new(move |target_path, _cx| {
                let tmp_dir = tmp_dir.clone();
                let dest_path = tmp_dir.path().join("zed");
                std::fs::copy(&target_path, &dest_path)?;
                Ok(Some(dest_path))
            })));
        });

        loop {
            cx.background_executor.timer(Duration::from_millis(0)).await;
            cx.run_until_parked();
            let status = auto_updater.read_with(cx, |updater, _| updater.status());
            if !matches!(status, AutoUpdateStatus::Downloading { .. }) {
                break;
            }
        }
        let status = auto_updater.read_with(cx, |updater, _| updater.status());
        assert_eq!(
            status,
            AutoUpdateStatus::Updated {
                version: semver::Version::new(0, 100, 1)
            }
        );
        let will_restart = cx.expect_restart();
        cx.update(|cx| cx.restart_with_result()).await.unwrap();
        let (path, arguments) = will_restart.await.unwrap();
        assert!(arguments.is_empty());
        let path = path.unwrap();
        assert_eq!(path, tmp_dir.path().join("zed"));
        assert_eq!(std::fs::read_to_string(path).unwrap(), "<fake-zed-update>");
    }

    #[gpui::test]
    async fn test_download_release_reports_progress(cx: &mut TestAppContext) {
        cx.background_executor.allow_parking();

        let body = vec![0u8; 20_000];
        let content_length = body.len();

        let client = FakeHttpClient::create(move |_req| {
            let body = body.clone();
            async move {
                Ok(Response::builder()
                    .status(200)
                    .header(
                        http_client::http::header::CONTENT_LENGTH,
                        body.len().to_string(),
                    )
                    .body(body.into())
                    .unwrap())
            }
        });

        let temp_dir = tempdir().unwrap();
        let target_path = temp_dir.path().join("zed-download");
        let release = ReleaseAsset {
            version: "1.0.0".to_string(),
            url: "https://test.example/download".to_string(),
        };

        let reported = Rc::new(std::cell::RefCell::new(Vec::<f32>::new()));
        download_release(&target_path, release, None, client, {
            let reported = reported.clone();
            move |fraction| {
                if let Some(fraction) = fraction {
                    reported.borrow_mut().push(fraction);
                }
            }
        })
        .await
        .unwrap();

        let reported = reported.borrow();
        assert!(
            reported.len() >= 2,
            "expected progress to be reported across multiple reads, got {reported:?}"
        );
        assert_eq!(
            reported.last().copied(),
            Some(1.0),
            "download should finish at 100%"
        );
        for fraction in reported.iter() {
            assert!(
                (0.0..=1.0).contains(fraction),
                "progress {fraction} out of range"
            );
        }
        for pair in reported.windows(2) {
            assert!(
                pair[0] <= pair[1],
                "progress must not decrease: {reported:?}"
            );
        }

        let downloaded_len = std::fs::metadata(&target_path).unwrap().len();
        assert_eq!(downloaded_len, content_length as u64);
    }

    #[gpui::test]
    async fn test_download_release_without_content_length_reports_no_progress(
        cx: &mut TestAppContext,
    ) {
        cx.background_executor.allow_parking();

        let body = vec![0u8; 20_000];
        let content_length = body.len();

        let client = FakeHttpClient::create(move |_req| {
            let body = body.clone();
            async move { Ok(Response::builder().status(200).body(body.into()).unwrap()) }
        });

        let temp_dir = tempdir().unwrap();
        let target_path = temp_dir.path().join("zed-download");
        let release = ReleaseAsset {
            version: "1.0.0".to_string(),
            url: "https://test.example/download".to_string(),
        };

        let reported = Rc::new(std::cell::RefCell::new(Vec::<Option<f32>>::new()));
        download_release(&target_path, release, None, client, {
            let reported = reported.clone();
            move |fraction| {
                reported.borrow_mut().push(fraction);
            }
        })
        .await
        .unwrap();

        assert!(
            reported.borrow().is_empty(),
            "progress should not be reported when the total size is unknown, got {:?}",
            reported.borrow()
        );

        let downloaded_len = std::fs::metadata(&target_path).unwrap().len();
        assert_eq!(downloaded_len, content_length as u64);
    }

    #[gpui::test]
    async fn test_jzedi_download_completes_only_after_verification(cx: &mut TestAppContext) {
        cx.background_executor.allow_parking();

        let temp_dir = tempdir().unwrap();
        let package = vec![0u8; 20_000];
        let size = package.len() as u64;
        let digest = format!("{:x}", Sha256::digest(&package));
        let cases = [
            ("valid", package.clone(), None, None),
            (
                "truncated",
                package[..package.len() - 1].to_vec(),
                Some(size - 1),
                Some("failed integrity verification"),
            ),
            (
                "corrupt",
                vec![1u8; package.len()],
                Some(size),
                Some("failed integrity verification"),
            ),
            (
                "oversized",
                vec![0u8; package.len() + 1],
                None,
                Some("Oversized Jzedi download"),
            ),
        ];

        for (name, body, content_length, error_message) in cases {
            let client = FakeHttpClient::create(move |_request| {
                let body = body.clone();
                async move {
                    let mut response = Response::builder().status(200);
                    if let Some(content_length) = content_length {
                        response = response
                            .header(http_client::http::header::CONTENT_LENGTH, content_length);
                    }
                    Ok(response.body(body.into()).unwrap())
                }
            });
            let target_path = temp_dir.path().join(name);
            let release = ReleaseAsset {
                version: "1.0.0".to_string(),
                url: "https://test.example/download".to_string(),
            };
            let mut reported = Vec::new();
            let result = download_release(
                &target_path,
                release,
                Some((size, &digest)),
                client,
                |fraction| {
                    if let Some(fraction) = fraction {
                        reported.push(fraction);
                    }
                },
            )
            .await;

            assert!(
                !reported.is_empty(),
                "{name} should report intermediate progress"
            );
            match error_message {
                Some(message) => {
                    let error = result.unwrap_err();
                    assert!(error.to_string().contains(message), "{name}: {error}");
                    assert!(
                        reported.iter().all(|&fraction| fraction <= 0.99),
                        "{name}: {reported:?}"
                    );
                }
                None => {
                    result.unwrap();
                    assert_eq!(reported.last(), Some(&1.0));
                    assert_eq!(std::fs::read(target_path).unwrap(), package);
                }
            }
        }
    }

    #[test]
    fn test_stable_does_not_update_when_fetched_version_is_not_higher() {
        let release_channel = ReleaseChannel::Stable;
        let app_commit_sha = Ok(Some("a".to_string()));
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Idle;
        let fetched_version = semver::Version::new(1, 0, 0);

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.to_string(),
            status,
        );

        assert_eq!(newer_version.unwrap(), None);
    }

    #[test]
    fn test_stable_does_update_when_fetched_version_is_higher() {
        let release_channel = ReleaseChannel::Stable;
        let app_commit_sha = Ok(Some("a".to_string()));
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Idle;
        let fetched_version = semver::Version::new(1, 0, 1);

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.to_string(),
            status,
        );

        assert_eq!(newer_version.unwrap(), Some(fetched_version));
    }

    #[test]
    fn test_stable_does_not_update_when_fetched_version_is_not_higher_than_cached() {
        let release_channel = ReleaseChannel::Stable;
        let app_commit_sha = Ok(Some("a".to_string()));
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Updated {
            version: semver::Version::new(1, 0, 1),
        };
        let fetched_version = semver::Version::new(1, 0, 1);

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.to_string(),
            status,
        );

        assert_eq!(newer_version.unwrap(), None);
    }

    #[test]
    fn test_stable_does_update_when_fetched_version_is_higher_than_cached() {
        let release_channel = ReleaseChannel::Stable;
        let app_commit_sha = Ok(Some("a".to_string()));
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Updated {
            version: semver::Version::new(1, 0, 1),
        };
        let fetched_version = semver::Version::new(1, 0, 2);

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.to_string(),
            status,
        );

        assert_eq!(newer_version.unwrap(), Some(fetched_version));
    }

    #[test]
    fn test_nightly_does_not_update_when_fetched_sha_is_same() {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(Some("a".to_string()));
        let mut installed_version = semver::Version::new(1, 0, 0);
        installed_version.build = semver::BuildMetadata::new("a").unwrap();
        let status = AutoUpdateStatus::Idle;
        let fetched_version = "1.0.0+a".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version,
            status,
        );

        assert_eq!(newer_version.unwrap(), None);
    }

    #[test]
    fn test_nightly_does_update_when_fetched_sha_is_not_same() {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(Some("a".to_string()));
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Idle;
        let fetched_version = "1.0.0+b".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.clone(),
            status,
        );

        assert_eq!(
            newer_version.unwrap(),
            Some(fetched_version.parse().unwrap())
        );
    }

    #[test]
    fn test_nightly_does_not_update_when_fetched_version_is_same_as_cached() {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(Some("a".to_string()));
        let mut installed_version = semver::Version::new(1, 0, 0);
        installed_version.build = semver::BuildMetadata::new("a").unwrap();
        let status = AutoUpdateStatus::Updated {
            version: "1.0.0+b".parse().unwrap(),
        };
        let fetched_version = "1.0.0+b".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version,
            status,
        );

        assert_eq!(newer_version.unwrap(), None);
    }

    #[test]
    fn test_nightly_does_update_when_fetched_sha_is_not_same_as_cached() {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(Some("a".to_string()));
        let mut installed_version = semver::Version::new(1, 0, 0);
        installed_version.build = semver::BuildMetadata::new("a").unwrap();
        let status = AutoUpdateStatus::Updated {
            version: "1.0.0+b".parse().unwrap(),
        };
        let fetched_version = "1.0.0+c".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.clone(),
            status,
        );

        assert_eq!(
            newer_version.unwrap(),
            Some(fetched_version.parse().unwrap())
        );
    }

    #[test]
    fn test_nightly_does_not_redownload_after_updating_to_fetched_version() {
        let release_channel = ReleaseChannel::Nightly;
        let installed_version = semver::Version::new(1, 0, 0);
        let fetched_version = "1.0.0+nightly.b".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            Ok(Some("a".to_string())),
            installed_version.clone(),
            fetched_version.clone(),
            AutoUpdateStatus::Idle,
        )
        .unwrap()
        .expect("a newer nightly version should be available");

        let next_check = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            Ok(Some("a".to_string())),
            installed_version,
            fetched_version,
            AutoUpdateStatus::Updated {
                version: newer_version,
            },
        );

        assert_eq!(next_check.unwrap(), None);
    }

    #[test]
    fn test_nightly_does_update_when_installed_versions_sha_cannot_be_retrieved() {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(None);
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Idle;
        let fetched_version = "1.0.0+a".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.clone(),
            status,
        );

        assert_eq!(
            newer_version.unwrap(),
            Some(fetched_version.parse().unwrap())
        );
    }

    #[test]
    fn test_nightly_does_not_update_when_cached_update_is_same_as_fetched_and_installed_versions_sha_cannot_be_retrieved()
     {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(None);
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Updated {
            version: "1.0.0+b".parse().unwrap(),
        };
        let fetched_version = "1.0.0+b".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version,
            status,
        );

        assert_eq!(newer_version.unwrap(), None);
    }

    #[test]
    fn test_nightly_does_update_when_cached_update_is_not_same_as_fetched_and_installed_versions_sha_cannot_be_retrieved()
     {
        let release_channel = ReleaseChannel::Nightly;
        let app_commit_sha = Ok(None);
        let installed_version = semver::Version::new(1, 0, 0);
        let status = AutoUpdateStatus::Updated {
            version: "1.0.0+b".parse().unwrap(),
        };
        let fetched_version = "1.0.0+c".to_string();

        let newer_version = AutoUpdater::check_if_fetched_version_is_newer(
            release_channel,
            app_commit_sha,
            installed_version,
            fetched_version.clone(),
            status,
        );

        assert_eq!(
            newer_version.unwrap(),
            Some(fetched_version.parse().unwrap())
        );
    }
}
