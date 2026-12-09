use super::*;
use anyhow::ensure;
use sha2::{Digest, Sha256};

pub const RELEASES: &str = "https://github.com/bastiencantet/Jzedi/releases";
const LATEST: &str = "https://api.github.com/repos/bastiencantet/Jzedi/releases/latest";

pub fn bundled() -> bool {
    cfg!(all(target_os = "macos", target_arch = "aarch64"))
        && env::current_exe().is_ok_and(|path| path.ends_with("Contents/MacOS/jzedi-core"))
}

#[derive(Deserialize)]
struct Release {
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

pub async fn latest(client: &HttpClientWithUrl) -> Result<Package> {
    let request = http_client::http::Request::builder()
        .uri(LATEST)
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
    package(serde_json::from_slice(&body)?)
}

fn package(release: Release) -> Result<Package> {
    ensure!(
        !release.draft && !release.prerelease,
        "Expected a stable Jzedi release"
    );
    let version = Version::parse(
        release
            .tag_name
            .strip_prefix('v')
            .context("Invalid Jzedi tag")?,
    )?;
    ensure!(
        version.pre.is_empty() && version.build.is_empty(),
        "Expected a stable Jzedi version"
    );
    let name = format!("Jzedi-macOS-arm64-{version}.zip");
    let asset = release
        .assets
        .into_iter()
        .find(|asset| asset.name == name)
        .context("Missing Jzedi Apple Silicon package")?;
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

pub fn verify(hash: Sha256, bytes: u64, size: u64, digest: &str) -> Result<()> {
    ensure!(
        bytes == size && format!("{:x}", hash.finalize()) == digest,
        "Jzedi archive failed integrity verification"
    );
    Ok(())
}

#[cfg(target_os = "macos")]
pub fn install(archive: &Path, app: &Path, version: &Version) -> Result<()> {
    use std::{io::Read as _, process::Command};
    fn run(command: &mut Command) -> Result<String> {
        let output = command.output()?;
        ensure!(
            output.status.success(),
            "Jzedi update failed: {}",
            String::from_utf8_lossy(&output.stderr)
        );
        Ok(String::from_utf8(output.stdout)?.trim().to_owned())
    }
    let app = app.canonicalize()?;
    ensure!(
        app.extension() == Some(OsStr::new("app"))
            && app.join("Contents/MacOS/jzedi-core") == env::current_exe()?.canonicalize()?,
        "Run the installed Jzedi application to update"
    );
    let parent = app.parent().context("Missing application directory")?;
    let stage = tempfile::Builder::new()
        .prefix(".jzedi-update-")
        .tempdir_in(parent)
        .context("Move Jzedi to a writable Applications folder to update")?;
    run(Command::new("/usr/bin/ditto")
        .args(["-x", "-k", "--norsrc"])
        .arg(archive)
        .arg(stage.path()))?;
    let candidate = stage.path().join("Jzedi.app");
    ensure!(
        candidate.canonicalize()? == candidate,
        "Unexpected Jzedi bundle path"
    );
    let field = |key: &str| {
        run(Command::new("/usr/bin/plutil")
            .args(["-extract", key, "raw"])
            .arg(candidate.join("Contents/Info.plist")))
    };
    ensure!(
        field("CFBundleIdentifier")? == "local.jzedi.ide"
            && field("CFBundleExecutable")? == "jzedi"
            && field("CFBundleShortVersionString")? == version.to_string(),
        "Unexpected Jzedi application identity or version"
    );
    for name in ["jzedi", "jzedi-core"] {
        let binary = candidate.join("Contents/MacOS").join(name);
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
        .arg(&candidate))?;
    let installed = run(Command::new("/usr/bin/plutil")
        .args(["-extract", "CFBundleShortVersionString", "raw"])
        .arg(app.join("Contents/Info.plist")))?;
    ensure!(
        Version::parse(&installed)? < *version,
        "Jzedi has already been updated"
    );
    swap(&app, &candidate)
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
        return install(&archive, app, &version);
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
