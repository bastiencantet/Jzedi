//! Private handoff for the real Services smoke test. All receipts are PID-only.
mod isolation;
use std::{
    fs::{self, File, OpenOptions},
    io::{ErrorKind, Read, Write},
    os::unix::fs::MetadataExt,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};

use anyhow::{Context as _, Result, ensure};
use extensions_ui::{LiveServicesPlan, LiveServicesProbe, LiveServicesProgress};
use gpui::{App, AppContext as _, AsyncApp, Global, WindowHandle};
use workspace::MultiWorkspace;

use super::{Args, OpenRequest};

const REQUEST: &str = "services-live.request";
const MATCHED: &str = "services-live.matched";
const TABLE_SELECTED: &str = "services-live.table-selected";
const MENU_TARGET: &str = "services-live.menu-target";
const MENU_OPEN: &str = "services-live.menu-open";
const MENU_CAPTURED: &str = "services-live.menu-captured";
const MENU_CLICK: &str = "services-live.menu-click";
const CLOSE: &str = "services-live.close";
const CLOSED: &str = "services-live.closed";
const QUIT: &str = "services-live.quit";

pub(super) struct LiveServicesRequest {
    profile: PathBuf,
    project: PathBuf,
    archives: Vec<PathBuf>,
    plan: LiveServicesPlan,
}

impl Global for LiveServicesRequest {}

fn private_dir(path: &Path) -> bool {
    path.canonicalize().is_ok_and(|actual| actual == path)
        && path.symlink_metadata().is_ok_and(|metadata| {
            metadata.is_dir() && isolation::owned(&metadata) && metadata.mode() & 0o077 == 0
        })
}

fn bounded_file(path: &Path, limit: u64, private_mode: bool) -> Result<Vec<u8>> {
    let metadata = path.symlink_metadata()?;
    ensure!(
        metadata.is_file()
            && metadata.nlink() == 1
            && isolation::owned(&metadata)
            && (!private_mode || metadata.mode() & 0o077 == 0)
            && metadata.len() <= limit,
        "Invalid private Services QA handoff"
    );
    let file = File::open(path)?;
    let opened = file.metadata()?;
    ensure!(
        opened.dev() == metadata.dev() && opened.ino() == metadata.ino(),
        "Private Services QA handoff was replaced"
    );
    let mut bytes = Vec::new();
    file.take(limit + 1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() as u64 <= limit, "Oversized Services QA handoff");
    Ok(bytes)
}

fn acknowledges(profile: &Path, name: &str, pid: u32) -> Result<bool> {
    match bounded_file(&profile.join(name), 32, true) {
        Ok(bytes) => {
            ensure!(
                bytes == format!("{pid}\n").as_bytes(),
                "Invalid Services QA acknowledgment"
            );
            Ok(true)
        }
        Err(error)
            if error
                .downcast_ref::<std::io::Error>()
                .is_some_and(|e| e.kind() == ErrorKind::NotFound) =>
        {
            Ok(false)
        }
        Err(error) => Err(error),
    }
}

fn mark(profile: &Path, name: &str) -> Result<()> {
    use std::os::unix::fs::OpenOptionsExt as _;
    let staged = profile.join(format!("{name}.partial"));
    let mut file = OpenOptions::new()
        .create_new(true)
        .write(true)
        .mode(0o600)
        .open(&staged)?;
    writeln!(file, "{}", std::process::id())?;
    fs::rename(staged, profile.join(name))?;
    Ok(())
}

impl LiveServicesRequest {
    pub(super) fn arm(args: &Args, cx: &mut App) -> Result<()> {
        if !matches!(std::env::var("JZEDI_QA_SERVICES_LIVE").as_deref(), Ok("1")) {
            return Ok(());
        }
        ensure!(
            matches!(std::env::var("ZED_STATELESS").as_deref(), Ok("1"))
                && std::env::var_os("JZEDI_QA_SERVICES").is_none()
                && std::env::var_os("JZEDI_QA_GIT_POPUP").is_none()
                && std::env::var_os("JZEDI_QA_MARKETPLACE").is_none()
                && std::env::var_os("JZEDI_QA_GIT_HISTORY").is_none(),
            "Services QA requires an exclusive disposable session"
        );
        let profile = PathBuf::from(
            args.user_data_dir
                .as_deref()
                .context("Missing QA profile")?,
        );
        let root = profile.parent().context("Missing QA root")?;
        let project = root.join("Checkout QA");
        ensure!(
            profile == paths::data_dir().as_path()
                && private_dir(root)
                && private_dir(&project)
                && private_dir(&profile)
                && std::env::var_os("HOME")
                    .is_some_and(|home| Path::new(&home) == profile.join("home"))
                && args.paths_or_urls.len() == 1
                && Path::new(&args.paths_or_urls[0]) == project
                && args.diff.is_empty()
                && !args.dev_container,
            "Services QA requires the private profile and generated project"
        );
        let mut entries = fs::read_dir(&project)?;
        ensure!(
            entries
                .next()
                .transpose()?
                .is_some_and(|entry| entry.file_name() == "README.md")
                && entries.next().is_none()
                && bounded_file(&project.join("README.md"), 64, true)?
                    == b"# Private Services QA\n",
            "Services QA requires an untouched generated project"
        );
        for marker in [
            MATCHED,
            TABLE_SELECTED,
            MENU_TARGET,
            MENU_OPEN,
            MENU_CAPTURED,
            MENU_CLICK,
            CLOSE,
            CLOSED,
            QUIT,
        ] {
            ensure!(
                matches!(profile.join(marker).symlink_metadata(),
                Err(error) if error.kind() == ErrorKind::NotFound),
                "Stale Services QA marker"
            );
        }
        let bytes = bounded_file(&profile.join(REQUEST), 4096, true)?;
        let plan: LiveServicesPlan = serde_json::from_slice(&bytes)
            .map_err(|_| anyhow::anyhow!("Invalid Services QA request"))?;
        plan.validate()?;
        let name = if plan.fixture_tools.is_some() {
            "profile-tools"
        } else {
            "profile"
        };
        ensure!(
            profile.file_name().and_then(|name| name.to_str()) == Some(name),
            "Services QA request and profile types do not match"
        );
        ensure!(
            private_dir(&profile.join("home")),
            "Services QA HOME must be owned and private"
        );
        isolation::verify(&plan, root, &profile)?;
        let folder = profile.join("potpourri");
        ensure!(
            folder.canonicalize()? == folder,
            "Noncanonical Services QA archive directory"
        );
        let mut archives = vec![folder.join(&plan.archive)];
        if let Some(tools) = &plan.fixture_tools {
            archives.push(folder.join(&tools.dependency));
        }
        ensure!(
            archives.iter().all(|archive| archive
                .symlink_metadata()
                .is_ok_and(|m| m.is_file() && m.nlink() == 1 && isolation::owned(&m))),
            "Use pinned owned Services QA archives"
        );
        cx.set_global(Self {
            profile,
            project,
            archives,
            plan,
        });
        Ok(())
    }

    pub(super) fn take(request: &OpenRequest, cx: &mut App) -> Option<Self> {
        let probe = cx.try_global::<Self>()?;
        let [project] = request.open_paths.as_slice() else {
            return None;
        };
        (Path::new(project) == probe.project).then(|| cx.remove_global::<Self>())
    }

    pub(super) async fn open(
        self,
        window: WindowHandle<MultiWorkspace>,
        cx: &mut AsyncApp,
    ) -> Result<()> {
        let Self {
            profile,
            archives,
            plan,
            project,
        } = self;
        let (plan, archives) = cx
            .background_spawn(async move {
                LiveServicesProbe::verify_file(
                    &archives[0],
                    &plan.archive_sha256,
                    32 * 1024 * 1024,
                )?;
                if let Some(tools) = &plan.fixture_tools {
                    LiveServicesProbe::verify_file(
                        &archives[1],
                        &tools.dependency_sha256,
                        32 * 1024 * 1024,
                    )?;
                }
                Ok::<_, anyhow::Error>((plan, archives))
            })
            .await?;
        let mut probe = LiveServicesProbe::new(plan, archives, project);
        let result = async {
            let mut matched = false;
            let mut closed = false;
            let (mut menu_target, mut menu_open, mut menu_click) = (false, false, false);
            let mut deadline = Instant::now() + Duration::from_secs(40);
            let pid = std::process::id();
            while Instant::now() < deadline {
                if closed {
                    if acknowledges(&profile, QUIT, pid)? {
                        return Ok(());
                    }
                } else {
                    let close = matched && acknowledges(&profile, CLOSE, pid)?;
                    let capture_ack = menu_open && acknowledges(&profile, MENU_CAPTURED, pid)?;
                    let phase = window.update(cx, |multi, window, cx| {
                        multi.workspace().update(cx, |workspace, cx| {
                            probe.tick(workspace, window, cx, close, capture_ack)
                        })
                    })??;
                    match phase {
                        LiveServicesProgress::Waiting => {}
                        LiveServicesProgress::TableSelected => mark(&profile, TABLE_SELECTED)?,
                        LiveServicesProgress::MenuTargetReady if !menu_target => {
                            mark(&profile, MENU_TARGET)?;
                            menu_target = true;
                            deadline = Instant::now() + Duration::from_secs(40);
                        }
                        LiveServicesProgress::MenuOpen if !menu_open => {
                            mark(&profile, MENU_OPEN)?;
                            menu_open = true;
                            deadline = Instant::now() + Duration::from_secs(40);
                        }
                        LiveServicesProgress::MenuClickReady if !menu_click => {
                            mark(&profile, MENU_CLICK)?;
                            menu_click = true;
                            deadline = Instant::now() + Duration::from_secs(40);
                        }
                        LiveServicesProgress::MenuTargetReady
                        | LiveServicesProgress::MenuOpen
                        | LiveServicesProgress::MenuClickReady => {}
                        LiveServicesProgress::Matched if !matched => {
                            mark(&profile, MATCHED)?;
                            matched = true;
                            deadline = Instant::now() + Duration::from_secs(40);
                        }
                        LiveServicesProgress::Matched => {}
                        LiveServicesProgress::Closed if close => {
                            mark(&profile, CLOSED)?;
                            closed = true;
                            deadline = Instant::now() + Duration::from_secs(40);
                        }
                        LiveServicesProgress::Closed => {
                            anyhow::bail!("Services QA closed without acknowledgment")
                        }
                    }
                }
                cx.background_executor()
                    .timer(Duration::from_millis(100))
                    .await;
            }
            anyhow::bail!("Services QA timed out")
        }
        .await;
        cx.update(|cx| {
            probe.finish(cx);
            if result.is_ok() {
                cx.quit();
            }
        });
        result
    }
}
