use super::*;
use anyhow::ensure;
use settings::UpdateChannel;
use sha2::{Digest, Sha256};

pub const RELEASES: &str = "https://github.com/bastiencantet/Jzedi/releases";
const LAST_LAUNCH: &str = "jzedi-last-launched-release";
const LAST_RELEASE_NOTES: &str = "jzedi-cached-release-notes";
const LATEST: &str = "https://api.github.com/repos/bastiencantet/Jzedi/releases/latest";

pub fn bundled() -> bool {
    cfg!(all(target_os = "macos", target_arch = "aarch64"))
        && env::current_exe().is_ok_and(|path| path.ends_with("Contents/MacOS/jzedi-core"))
}

#[derive(Deserialize)]
pub struct ReleaseNotes {
    pub body: String,
}

pub async fn load_release_notes(client: &HttpClientWithUrl) -> Result<ReleaseNotes> {
    load_release_notes_for_version(client, release_version(), None).await
}

pub(super) async fn load_release_notes_for_version(
    client: &HttpClientWithUrl,
    version: &str,
    cache: Option<&KeyValueStore>,
) -> Result<ReleaseNotes> {
    #[derive(Deserialize, Serialize)]
    struct Response {
        tag_name: String,
        body: Option<String>,
    }

    let tag = format!("v{version}");
    let request = http_client::http::Request::builder()
        .uri(format!(
            "https://api.github.com/repos/bastiencantet/Jzedi/releases/tags/{tag}"
        ))
        .header("User-Agent", "Jzedi-Updater")
        .body(Default::default())?;
    let cached_notes = || {
        let cached = cache.and_then(|kvp| kvp.read_kvp(LAST_RELEASE_NOTES).log_err().flatten())?;
        let cached = serde_json::from_str::<Response>(&cached).ok()?;
        if cached.tag_name != tag {
            return None;
        }
        let body = cached.body.filter(|body| !body.trim().is_empty())?;
        Some(ReleaseNotes { body })
    };
    let mut response = match client.send(request).await {
        Ok(response) => response,
        Err(error) => return cached_notes().ok_or_else(|| error.into()),
    };
    let status = response.status();
    if (status.is_server_error()
        || status == http_client::http::StatusCode::TOO_MANY_REQUESTS
        || status == http_client::http::StatusCode::REQUEST_TIMEOUT)
        && let Some(notes) = cached_notes()
    {
        return Ok(notes);
    }
    ensure!(
        status.is_success(),
        "GitHub changelog request failed ({status})"
    );
    let mut json = Vec::new();
    if let Err(error) = response
        .body_mut()
        .take(2_000_000)
        .read_to_end(&mut json)
        .await
    {
        return cached_notes().ok_or_else(|| error.into());
    }
    let response: Response = serde_json::from_slice(&json)?;
    ensure!(
        response.tag_name == tag,
        "GitHub returned changelog for {}, expected {tag}",
        response.tag_name
    );
    if let Some(cache) = cache
        && response
            .body
            .as_ref()
            .is_some_and(|body| !body.trim().is_empty())
        && let Ok(json) = serde_json::to_string(&response)
    {
        cache
            .write_kvp(LAST_RELEASE_NOTES.into(), json)
            .await
            .log_err();
    }
    let body = response
        .body
        .filter(|body| !body.trim().is_empty())
        .unwrap_or_else(|| {
            format!(
                "This release has no notes. [Open Jzedi Changelog]({})",
                format_args!("{RELEASES}/tag/{tag}")
            )
        });
    Ok(ReleaseNotes { body })
}

pub(super) fn bundle_info() -> Result<plist::Value> {
    let executable = env::current_exe()?;
    let contents = executable
        .parent()
        .and_then(Path::parent)
        .context("Missing Jzedi bundle")?;
    Ok(plist::Value::from_file(contents.join("Info.plist"))?)
}

pub(super) async fn record_bundle_launch(
    kvp: &KeyValueStore,
    info: &plist::Value,
    running_version: &Version,
    existing_profile: bool,
) -> Result<bool> {
    // The path can already refer to the replacement bundle while the
    // old executable is still running. Wait for the new process to record it.
    if bundle_version(info)? != *running_version {
        return Ok(false);
    }
    record_launch(
        kvp,
        running_version,
        build_from_info(info)?,
        existing_profile,
    )
    .await
}

fn build_from_info(info: &plist::Value) -> Result<u64> {
    info.as_dictionary()
        .and_then(|fields| fields.get("CFBundleVersion"))
        .and_then(plist::Value::as_string)
        .context("Missing Jzedi bundle build")?
        .parse::<u64>()
        .context("Invalid Jzedi bundle build")
}

pub(super) async fn record_launch(
    kvp: &KeyValueStore,
    version: &Version,
    build: u64,
    existing_profile: bool,
) -> Result<bool> {
    let version = version.clone();
    kvp.write(move |connection| {
        connection.with_savepoint("jzedi_record_launch", || {
            let mut read = connection
                .select_row_bound::<&str, String>("SELECT value FROM kv_store WHERE key = ?")?;
            let previous = read(LAST_LAUNCH)?.and_then(|value| {
                let (version, build) = value.split_once('/')?;
                Some((Version::parse(version).ok()?, build.parse::<u64>().ok()?))
            });
            let pending = read(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)?;
            let matches_install = pending.as_deref().is_some_and(|target| {
                target.is_empty() || Version::parse(target).is_ok_and(|target| version >= target)
            });
            if matches_install {
                connection.exec_bound::<&str>("DELETE FROM kv_store WHERE key = ?")?(
                    SHOULD_SHOW_UPDATE_NOTIFICATION_KEY,
                )?;
            }
            let current = (version, build);
            if previous.as_ref().is_some_and(|seen| seen >= &current) {
                return Ok(false);
            }
            let identity = format!("{}/{}", current.0, current.1);
            connection.exec_bound::<(&str, &str)>(
                "INSERT OR REPLACE INTO kv_store(key, value) VALUES (?, ?)",
            )?((LAST_LAUNCH, &identity))?;
            Ok(matches_install || previous.is_some() || existing_profile)
        })
    })
    .await
}

#[derive(Deserialize)]
pub(super) struct Release {
    tag_name: String,
    draft: bool,
    prerelease: bool,
    assets: Vec<Asset>,
}

#[derive(Deserialize)]
struct Asset {
    name: String,
    digest: Option<String>,
    size: u64,
}

pub struct Package {
    pub asset: ReleaseAsset,
    pub digest: String,
    pub size: u64,
}

pub(super) async fn latest(client: &HttpClientWithUrl, channel: UpdateChannel) -> Result<Release> {
    let endpoint = match channel {
        UpdateChannel::Stable => LATEST,
        UpdateChannel::Beta => {
            "https://api.github.com/repos/bastiencantet/Jzedi/releases?per_page=30"
        }
    };
    let request = http_client::http::Request::builder()
        .uri(endpoint)
        .header("User-Agent", "Jzedi-Updater")
        .body(Default::default())?;
    let mut response = client.send(request).await?;
    ensure!(
        response.status().is_success(),
        "GitHub release check failed ({})",
        response.status()
    );
    let mut body = Vec::new();
    response
        .body_mut()
        .take(2_000_000)
        .read_to_end(&mut body)
        .await?;
    match channel {
        UpdateChannel::Stable => Ok(serde_json::from_slice(&body)?),
        UpdateChannel::Beta => beta_candidate(serde_json::from_slice(&body)?),
    }
}

// GitHub orders releases by date, which need not match semantic version order.
// A partially uploaded build must not hide a complete release.
fn beta_candidate(releases: Vec<Release>) -> Result<Release> {
    releases
        .into_iter()
        .filter_map(|release| {
            let version = release.version(UpdateChannel::Beta).ok()?;
            release.package(UpdateChannel::Beta).ok()?;
            Some((version, release))
        })
        .max_by(|a, b| a.0.cmp(&b.0))
        .map(|(_, release)| release)
        .context("No complete Jzedi release found for the Beta channel")
}

impl Release {
    pub(super) fn version(&self, channel: UpdateChannel) -> Result<Version> {
        ensure!(
            !self.draft && (!self.prerelease || channel == UpdateChannel::Beta),
            "Release is not available on the selected update channel"
        );
        let version = Version::parse(
            self.tag_name
                .strip_prefix('v')
                .context("Invalid Jzedi tag")?,
        )?;
        ensure!(
            version.pre.is_empty() && version.build.is_empty(),
            "Expected a numeric Jzedi version"
        );
        Ok(version)
    }

    pub(super) fn package(&self, channel: UpdateChannel) -> Result<Package> {
        let version = self.version(channel)?;
        let name = format!("Jzedi-macOS-arm64-{version}.zip");
        let mut matching_assets = self.assets.iter().filter(|asset| asset.name == name);
        let asset = matching_assets
            .next()
            .context("Missing Jzedi Apple Silicon package")?;
        ensure!(
            matching_assets.next().is_none(),
            "Ambiguous Jzedi Apple Silicon packages"
        );
        let digest = asset
            .digest
            .as_deref()
            .and_then(|value| value.strip_prefix("sha256:"))
            .context("Missing Jzedi SHA-256 digest")?;
        ensure!(
            digest.len() == 64 && digest.bytes().all(|byte| byte.is_ascii_hexdigit()),
            "Invalid Jzedi digest"
        );
        ensure!(
            (1..=1_073_741_824).contains(&asset.size),
            "Invalid Jzedi archive size"
        );
        Ok(Package {
            asset: ReleaseAsset {
                version: version.to_string(),
                url: format!("{RELEASES}/download/v{version}/{name}"),
            },
            digest: digest.to_ascii_lowercase(),
            size: asset.size,
        })
    }
}

pub fn verify(hash: Sha256, bytes: u64, size: u64, digest: &str) -> Result<()> {
    ensure!(
        bytes == size && format!("{:x}", hash.finalize()) == digest,
        "Jzedi archive failed integrity verification"
    );
    Ok(())
}

#[cfg(target_os = "macos")]
fn run(command: &mut std::process::Command) -> Result<()> {
    let output = command.output()?;
    ensure!(
        output.status.success(),
        "Jzedi update failed: {}",
        String::from_utf8_lossy(&output.stderr).trim(),
    );
    Ok(())
}

#[cfg(target_os = "macos")]
fn running_bundle_path(app: &Path) -> Result<PathBuf> {
    let app = app.canonicalize()?;
    ensure!(
        app.extension() == Some(OsStr::new("app"))
            && app.join("Contents/MacOS/jzedi-core") == env::current_exe()?.canonicalize()?,
        "Run the installed Jzedi application to update"
    );
    Ok(app)
}

fn bundle_version(info: &plist::Value) -> Result<Version> {
    let version = info
        .as_dictionary()
        .and_then(|fields| fields.get("CFBundleShortVersionString"))
        .and_then(plist::Value::as_string)
        .context("Missing Jzedi bundle version")?;
    Version::parse(version).context("Invalid Jzedi bundle version")
}

#[cfg(target_os = "macos")]
fn validate_bundle_metadata(info: &plist::Value, version: &Version) -> Result<()> {
    let fields = info
        .as_dictionary()
        .context("Invalid Jzedi bundle metadata")?;
    let field = |key| fields.get(key).and_then(plist::Value::as_string);
    ensure!(
        field("CFBundleIdentifier") == Some("local.jzedi.ide")
            && field("CFBundleExecutable") == Some("jzedi")
            && bundle_version(info)? == *version
            && version.pre.is_empty()
            && version.build.is_empty(),
        "Unexpected Jzedi application identity or version"
    );
    build_from_info(info)?;
    Ok(())
}

#[cfg(target_os = "macos")]
fn verify_bundle(app: &Path, info: &plist::Value, version: &Version) -> Result<()> {
    use std::{io::Read as _, process::Command};

    validate_bundle_metadata(info, version)?;
    for name in ["jzedi", "jzedi-core"] {
        let binary = app.join("Contents/MacOS").join(name);
        // Check the thin Mach-O header without requiring Xcode command line tools.
        let mut header = [0u8; 8];
        std::fs::File::open(&binary)?.read_exact(&mut header)?;
        ensure!(
            binary.canonicalize()? == binary && header == [0xcf, 0xfa, 0xed, 0xfe, 0x0c, 0, 0, 1],
            "Invalid Jzedi executable"
        );
    }
    run(Command::new("/usr/bin/codesign")
        .args(["--verify", "--strict", "--deep"])
        .arg(app))
}

#[cfg(all(not(test), target_os = "macos"))]
pub(super) fn installed_update(
    app: &Path,
    running_version: &Version,
) -> Result<Option<(Version, PathBuf)>> {
    let app = running_bundle_path(app)?;
    let installed = verify_installed_update(&app, running_version, verify_bundle)?;
    Ok(installed.map(|version| (version, app)))
}

#[cfg(target_os = "macos")]
fn verify_installed_update(
    app: &Path,
    running_version: &Version,
    verify: impl FnOnce(&Path, &plist::Value, &Version) -> Result<()>,
) -> Result<Option<Version>> {
    let info = plist::Value::from_file(app.join("Contents/Info.plist"))?;
    let installed = bundle_version(&info)?;
    if installed <= *running_version {
        return Ok(None);
    }
    verify(app, &info, &installed)?;
    Ok(Some(installed))
}

#[cfg(target_os = "macos")]
fn staging_directory_error(error: std::io::Error) -> anyhow::Error {
    use std::io::ErrorKind;

    let message = match error.kind() {
        ErrorKind::StorageFull | ErrorKind::QuotaExceeded => {
            "Free space on the volume containing Jzedi and check for updates again"
        }
        ErrorKind::PermissionDenied | ErrorKind::ReadOnlyFilesystem => {
            "Move Jzedi to a writable Applications folder to update"
        }
        _ => "Could not create an update directory beside the installed Jzedi application",
    };
    anyhow::Error::from(error).context(message)
}

#[cfg(target_os = "macos")]
pub fn install(archive: &Path, app: &Path, version: &Version) -> Result<PathBuf> {
    use std::process::Command;

    let app = running_bundle_path(app)?;
    install_into_running_bundle(
        archive,
        &app,
        version,
        |archive, stage| {
            run(Command::new("/usr/bin/ditto")
                .args(["-x", "-k", "--norsrc"])
                .arg(archive)
                .arg(stage))
        },
        verify_bundle,
    )?;
    Ok(app)
}

#[cfg(target_os = "macos")]
fn install_into_running_bundle(
    archive: &Path,
    app: &Path,
    version: &Version,
    extract: impl FnOnce(&Path, &Path) -> Result<()>,
    verify: impl FnOnce(&Path, &plist::Value, &Version) -> Result<()>,
) -> Result<()> {
    let parent = app.parent().context("Missing application directory")?;
    let stage = tempfile::Builder::new()
        .prefix(".jzedi-update-")
        .tempdir_in(parent)
        .map_err(staging_directory_error)?;
    extract(archive, stage.path())?;
    let candidate = stage.path().join("Jzedi.app");
    ensure!(
        candidate.canonicalize()? == candidate,
        "Unexpected Jzedi bundle path"
    );
    let info = plist::Value::from_file(candidate.join("Contents/Info.plist"))?;
    verify(&candidate, &info, version)?;
    let installed = plist::Value::from_file(app.join("Contents/Info.plist"))?;
    ensure!(
        bundle_version(&installed)? < *version,
        "Jzedi has already been updated. Check for updates again to restart."
    );
    swap(app, &candidate)
}

#[cfg(target_os = "macos")]
fn swap(app: &Path, candidate: &Path) -> Result<()> {
    use std::{ffi::CString, os::unix::ffi::OsStrExt};
    let old = CString::new(app.as_os_str().as_bytes())?;
    let new = CString::new(candidate.as_os_str().as_bytes())?;
    // Both paths are live C strings on the same volume. A failed swap leaves the installed bundle intact.
    if unsafe { libc::renamex_np(old.as_ptr(), new.as_ptr(), libc::RENAME_SWAP) } != 0 {
        return Err(std::io::Error::last_os_error()).context("Could not replace Jzedi");
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[cfg(target_os = "macos")]
    #[test]
    fn staging_directory_reports_the_cause_and_retry_for_a_full_volume() {
        use std::io::{Error, ErrorKind};

        for errno in [libc::ENOSPC, libc::EDQUOT] {
            let error = staging_directory_error(Error::from_raw_os_error(errno));
            assert_eq!(
                error.to_string(),
                "Free space on the volume containing Jzedi and check for updates again"
            );
            assert_eq!(
                error.downcast_ref::<Error>().unwrap().raw_os_error(),
                Some(errno)
            );
        }
        for kind in [ErrorKind::PermissionDenied, ErrorKind::ReadOnlyFilesystem] {
            assert_eq!(
                staging_directory_error(Error::from(kind)).to_string(),
                "Move Jzedi to a writable Applications folder to update"
            );
        }
    }

    #[gpui::test]
    async fn updates_are_announced_once_per_packaged_upgrade() {
        let kvp = KeyValueStore::open_test_db("jzedi_record_launch").await;
        let old = Version::new(0, 1, 23);
        let current = Version::new(0, 1, 24);
        assert!(!record_launch(&kvp, &old, 54, false).await.unwrap());
        kvp.write_kvp(
            SHOULD_SHOW_UPDATE_NOTIFICATION_KEY.into(),
            current.to_string(),
        )
        .await
        .unwrap();
        assert!(!record_launch(&kvp, &old, 54, false).await.unwrap());
        assert_eq!(
            kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY).unwrap(),
            Some(current.to_string())
        );
        assert!(record_launch(&kvp, &current, 55, false).await.unwrap());
        assert!(!record_launch(&kvp, &current, 55, false).await.unwrap());
        assert!(record_launch(&kvp, &current, 56, false).await.unwrap());
        assert!(!record_launch(&kvp, &old, 54, false).await.unwrap());
        assert!(!record_launch(&kvp, &current, 55, false).await.unwrap());
        assert_eq!(
            kvp.read_kvp(LAST_LAUNCH).unwrap().as_deref(),
            Some("0.1.24/56")
        );
        assert!(
            kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)
                .unwrap()
                .is_none()
        );
    }

    #[gpui::test]
    async fn replaced_bundle_does_not_record_the_running_executable_as_updated() {
        let kvp = KeyValueStore::open_test_db("jzedi_replaced_bundle_launch").await;
        let old = Version::new(0, 1, 25);
        let installed = Version::new(0, 1, 29);
        assert!(!record_launch(&kvp, &old, 59, false).await.unwrap());
        kvp.write_kvp(
            SHOULD_SHOW_UPDATE_NOTIFICATION_KEY.into(),
            Version::new(0, 1, 27).to_string(),
        )
        .await
        .unwrap();

        let mut fields = plist::Dictionary::new();
        fields.insert(
            "CFBundleShortVersionString".into(),
            plist::Value::String(installed.to_string()),
        );
        fields.insert("CFBundleVersion".into(), plist::Value::String("64".into()));
        for (key, value) in [
            ("CFBundleShortVersionString", "invalid-version"),
            ("CFBundleVersion", "invalid-build"),
        ] {
            let mut invalid_fields = fields.clone();
            invalid_fields.insert(key.into(), plist::Value::String(value.into()));
            let invalid = plist::Value::Dictionary(invalid_fields);
            assert!(
                record_bundle_launch(&kvp, &invalid, &installed, true)
                    .await
                    .is_err()
            );
            assert_eq!(
                kvp.read_kvp(LAST_LAUNCH).unwrap().as_deref(),
                Some("0.1.25/59")
            );
            assert_eq!(
                kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)
                    .unwrap()
                    .as_deref(),
                Some("0.1.27")
            );
        }
        let info = plist::Value::Dictionary(fields);

        assert!(!record_bundle_launch(&kvp, &info, &old, true).await.unwrap());
        assert_eq!(
            kvp.read_kvp(LAST_LAUNCH).unwrap().as_deref(),
            Some("0.1.25/59")
        );
        assert_eq!(
            kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)
                .unwrap()
                .as_deref(),
            Some("0.1.27")
        );
        assert!(
            record_bundle_launch(&kvp, &info, &installed, true)
                .await
                .unwrap()
        );
        assert!(
            !record_bundle_launch(&kvp, &info, &installed, true)
                .await
                .unwrap()
        );
        assert_eq!(
            kvp.read_kvp(LAST_LAUNCH).unwrap().as_deref(),
            Some("0.1.29/64")
        );
        assert!(
            kvp.read_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY)
                .unwrap()
                .is_none()
        );
    }

    #[gpui::test]
    async fn concurrent_launches_only_announce_the_same_update_once() {
        let kvp = KeyValueStore::open_test_db("jzedi_concurrent_launches").await;
        let old = Version::new(0, 1, 26);
        let updated = Version::new(0, 1, 27);
        assert!(!record_launch(&kvp, &old, 59, false).await.unwrap());

        let (first, second) = futures::join!(
            record_launch(&kvp, &updated, 61, false),
            record_launch(&kvp, &updated, 61, false),
        );
        assert_ne!(first.unwrap(), second.unwrap());
        assert!(!record_launch(&kvp, &updated, 61, false).await.unwrap());
    }

    #[gpui::test]
    async fn first_manual_upgrade_of_an_existing_profile_is_announced() {
        let kvp = KeyValueStore::open_test_db("jzedi_existing_profile").await;
        let version = Version::new(0, 1, 24);
        assert!(record_launch(&kvp, &version, 55, true).await.unwrap());
        assert!(!record_launch(&kvp, &version, 55, true).await.unwrap());
    }

    #[gpui::test]
    async fn preserves_pending_notifications_from_older_releases() {
        let kvp = KeyValueStore::open_test_db("jzedi_legacy_launch").await;
        let version = Version::new(0, 1, 24);
        kvp.write_kvp(SHOULD_SHOW_UPDATE_NOTIFICATION_KEY.into(), String::new())
            .await
            .unwrap();
        assert!(record_launch(&kvp, &version, 55, false).await.unwrap());
        assert!(!record_launch(&kvp, &version, 55, false).await.unwrap());
    }

    fn package(release: Release) -> Result<Package> {
        release.package(UpdateChannel::Stable)
    }

    #[test]
    fn beta_includes_stable_and_skips_incomplete_or_draft_releases() -> Result<()> {
        fn candidate(patch: u64, prerelease: bool) -> Release {
            let mut item = release();
            item.tag_name = format!("v0.1.{patch}");
            item.assets[0].name = format!("Jzedi-macOS-arm64-0.1.{patch}.zip");
            item.prerelease = prerelease;
            item
        }
        let mut draft = candidate(34, true);
        draft.draft = true;
        let mut broken = candidate(35, false);
        broken.assets[0].digest = None;
        let selected = beta_candidate(vec![
            candidate(32, true),
            draft,
            broken,
            candidate(31, false),
        ])?;
        assert!(selected.package(UpdateChannel::Stable).is_err());
        assert_eq!(
            selected.package(UpdateChannel::Beta)?.asset.version,
            "0.1.32"
        );
        let stable = beta_candidate(vec![candidate(32, true), candidate(33, false)])?;
        assert_eq!(stable.package(UpdateChannel::Beta)?.asset.version, "0.1.33");
        assert!(beta_candidate(Vec::new()).is_err());
        Ok(())
    }

    fn release() -> Release {
        Release {
            tag_name: "v0.1.11".into(),
            draft: false,
            prerelease: false,
            assets: vec![Asset {
                name: "Jzedi-macOS-arm64-0.1.11.zip".into(),
                size: 3,
                digest: Some(format!("sha256:{:x}", Sha256::digest(b"abc"))),
            }],
        }
    }

    #[test]
    fn stable_package_is_pinned_to_the_jzedi_repository() -> Result<()> {
        let package = package(release())?;
        assert_eq!(
            package.asset.url,
            "https://github.com/bastiencantet/Jzedi/releases/download/v0.1.11/Jzedi-macOS-arm64-0.1.11.zip"
        );
        let hash = Sha256::new().chain_update(b"abc");
        verify(hash.clone(), 3, package.size, &package.digest)?;
        assert!(verify(hash, 2, package.size, &package.digest).is_err());
        assert!(
            verify(
                Sha256::new().chain_update(b"xyz"),
                3,
                package.size,
                &package.digest
            )
            .is_err()
        );
        Ok(())
    }

    #[test]
    fn rejects_unstable_versions_and_unverified_assets() {
        for tag in ["v0.1.11-beta", "main", "v0.1.11+dev"] {
            assert!(
                package(Release {
                    tag_name: tag.into(),
                    ..release()
                })
                .is_err()
            );
        }
        assert!(
            package(Release {
                prerelease: true,
                ..release()
            })
            .is_err()
        );
        assert!(
            package(Release {
                draft: true,
                ..release()
            })
            .is_err()
        );
        let mut wrong_arch = release();
        wrong_arch.assets[0].name = "Jzedi-macOS-x86_64-0.1.11.zip".into();
        assert!(package(wrong_arch).is_err());
        let mut missing_digest = release();
        missing_digest.assets[0].digest = None;
        assert!(package(missing_digest).is_err());
    }

    #[test]
    fn rejects_duplicate_jzedi_release_assets_in_either_order() {
        for invalid_first in [false, true] {
            let mut release = release();
            let valid = release.assets.first().unwrap();
            let invalid = Asset {
                name: valid.name.clone(),
                size: valid.size,
                digest: None,
            };
            release.assets.insert(usize::from(!invalid_first), invalid);
            let error = package(release).err().unwrap();
            assert_eq!(error.to_string(), "Ambiguous Jzedi Apple Silicon packages");
        }
    }

    #[cfg(target_os = "macos")]
    #[test]
    fn already_replaced_bundle_requires_valid_identity_build_and_verification() -> Result<()> {
        let fixture = tempfile::tempdir()?;
        let contents = fixture.path().join("Contents");
        std::fs::create_dir(&contents)?;
        let plist_path = contents.join("Info.plist");
        let running = Version::new(0, 1, 26);
        let installed = Version::new(0, 1, 27);
        let write_info = |version: &Version, id: &str, build: Option<&str>| -> Result<()> {
            let mut fields = plist::Dictionary::new();
            fields.insert(
                "CFBundleIdentifier".into(),
                plist::Value::String(String::from(id)),
            );
            fields.insert(
                "CFBundleExecutable".into(),
                plist::Value::String("jzedi".into()),
            );
            fields.insert(
                "CFBundleShortVersionString".into(),
                plist::Value::String(version.to_string()),
            );
            if let Some(build) = build {
                fields.insert("CFBundleVersion".into(), plist::Value::String(build.into()));
            }
            plist::Value::Dictionary(fields).to_file_xml(&plist_path)?;
            Ok(())
        };

        write_info(&running, "local.jzedi.ide", Some("59"))?;
        assert_eq!(
            verify_installed_update(fixture.path(), &running, |_, _, _| panic!(
                "the running version needs no restart"
            ))?,
            None
        );
        for (id, build) in [
            ("local.jzedi.ide", None),
            ("local.jzedi.ide", Some("18446744073709551616")),
            ("local.jzedi.ide", Some("61-preview")),
            ("local.other.app", Some("61")),
        ] {
            write_info(&installed, id, build)?;
            assert!(
                verify_installed_update(fixture.path(), &running, |_, info, version| {
                    validate_bundle_metadata(info, version)
                })
                .is_err()
            );
        }
        write_info(&installed, "local.jzedi.ide", Some("61"))?;
        assert!(
            verify_installed_update(fixture.path(), &running, |_, _, _| {
                anyhow::bail!("signature verification failed")
            })
            .is_err()
        );
        assert_eq!(
            verify_installed_update(fixture.path(), &running, |_, info, version| {
                validate_bundle_metadata(info, version)
            })?,
            Some(installed)
        );
        Ok(())
    }

    #[cfg(target_os = "macos")]
    #[test]
    fn failed_extraction_or_signature_keeps_installed_bundle() -> Result<()> {
        use std::fs;

        let fixture = tempfile::tempdir()?;
        let root = fixture.path().canonicalize()?;
        let app = root.join("Installed Jzedi.app");
        let archive = root.join("new.zip");
        let plist = |version: &str, build: &str| {
            format!(
                r#"<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>local.jzedi.ide</string>
<key>CFBundleExecutable</key><string>jzedi</string>
<key>CFBundleShortVersionString</key><string>{version}</string>
<key>CFBundleVersion</key><string>{build}</string>
</dict></plist>"#
            )
        };
        let old_info = plist("0.1.26", "59");
        fs::create_dir_all(app.join("Contents"))?;
        fs::write(app.join("Contents/Info.plist"), &old_info)?;
        fs::write(app.join("original-file"), "original data")?;
        fs::write(&archive, b"isolated ZIP fixture")?;
        let version = Version::new(0, 1, 27);

        for (extraction_fails, expected_error) in [
            (true, "truncated archive"),
            (false, "signature verification failed"),
        ] {
            let error = install_into_running_bundle(
                &archive,
                &app,
                &version,
                |archive_path, stage| {
                    assert_eq!(archive_path, archive.as_path());
                    assert_eq!(stage.parent(), Some(root.as_path()));
                    let contents = stage.join("Jzedi.app/Contents");
                    fs::create_dir_all(&contents)?;
                    if extraction_fails {
                        fs::write(contents.join("Info.plist"), "partial")?;
                        anyhow::bail!("truncated archive");
                    }
                    fs::write(contents.join("Info.plist"), plist("0.1.27", "61"))?;
                    Ok(())
                },
                |candidate, info, expected_version| {
                    assert!(
                        !extraction_fails,
                        "partial extraction must stop before verification"
                    );
                    assert_ne!(candidate, app.as_path());
                    validate_bundle_metadata(info, expected_version)?;
                    anyhow::bail!("signature verification failed");
                },
            )
            .unwrap_err();
            assert_eq!(error.to_string(), expected_error);
            assert_eq!(
                fs::read_to_string(app.join("Contents/Info.plist"))?,
                old_info
            );
            assert_eq!(
                fs::read_to_string(app.join("original-file"))?,
                "original data"
            );
            let entries = fs::read_dir(&root)?.collect::<std::io::Result<Vec<_>>>()?;
            assert_eq!(
                entries.len(),
                2,
                "failed staging should leave only the original app and archive"
            );
        }
        Ok(())
    }

    #[cfg(target_os = "macos")]
    #[test]
    fn atomic_swap_keeps_current_bundle_on_failure() -> Result<()> {
        let directory = tempfile::tempdir()?;
        let current = directory.path().join("Jzedi.app");
        let next = directory.path().join("New Jzedi.app");
        std::fs::create_dir(&current)?;
        std::fs::write(current.join("version"), "old")?;
        assert!(swap(&current, &next).is_err());
        assert_eq!(std::fs::read_to_string(current.join("version"))?, "old");
        std::fs::create_dir(&next)?;
        std::fs::write(next.join("version"), "new")?;
        swap(&current, &next)?;
        assert_eq!(std::fs::read_to_string(current.join("version"))?, "new");
        assert_eq!(std::fs::read_to_string(next.join("version"))?, "old");
        Ok(())
    }
}

#[cfg(all(test, target_os = "macos", target_arch = "aarch64"))]
#[test]
#[ignore = "Requires a packaged Jzedi ZIP and its expected version"]
fn packaged_upgrade() -> Result<()> {
    use std::{fs, process::Command};
    let archive = PathBuf::from(env::var("JZEDI_TEST_ZIP")?).canonicalize()?;
    let version = Version::parse(&env::var("JZEDI_TEST_VERSION")?)?;
    let executable = env::current_exe()?.canonicalize()?;
    if bundled() {
        let app = executable
            .ancestors()
            .nth(3)
            .context("Expected a test bundle")?;
        anyhow::ensure!(
            app.join("test-fixture").is_file(),
            "Expected an isolated fixture"
        );
        return install(&archive, app, &version).map(drop);
    }
    let scratch = tempfile::tempdir()?;
    let app = scratch.path().join("Jzedi.app");
    fs::create_dir_all(app.join("Contents/MacOS"))?;
    fs::write(app.join("test-fixture"), [])?;
    fs::write(
        app.join("Contents/Info.plist"),
        "<plist version=\"1.0\"><dict><key>CFBundleShortVersionString</key><string>0.0.1</string></dict></plist>",
    )?;
    let core = app.join("Contents/MacOS/jzedi-core");
    fs::copy(executable, &core)?;
    let result = Command::new(&core)
        .args(["--ignored", "--exact", "jzedi::packaged_upgrade"])
        .status()?;
    ensure!(
        result.success() && !app.join("test-fixture").exists(),
        "Package installation failed"
    );
    ensure!(
        Command::new("/usr/bin/codesign")
            .args(["--verify", "--deep", "--strict"])
            .arg(&app)
            .status()?
            .success(),
        "Installed bundle verification failed"
    );
    Ok(())
}
