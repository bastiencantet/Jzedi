//! Effective sandbox and artifact checks for opting into the debug consent gate.
use super::{bounded_file, private_dir};
use anyhow::{Context as _, Result, ensure};
use extensions_ui::{LiveServicesPlan, LiveServicesProbe};
use serde_json::{Value, json};
use std::{
    ffi::{CStr, CString, c_int},
    fs,
    os::unix::{ffi::OsStrExt as _, fs::MetadataExt as _},
    path::Path,
};

const SOCKET_POLICY: &str = "8b84f06f188f05e1ddaaa228f7ba70c8fbdf03e69cc090111ca2698efdaa8015";
const TOOLS_POLICY: &str = "dabece285729237ea1b45a440621e1fda5d6c57af24f44bc2b91d6831d09e09c";
const FILTER_NONE: c_int = 0;
const FILTER_PATH: c_int = 1;
// sandbox_check uses the kernel operation name. The SBPL rule spelling
// without the star returns EINVAL even for an explicitly pinned executable.
const CHECK_EXEC: &CStr = c"process-exec*";

// Exported by the macOS SDK's libsystem_sandbox, re-exported by libSystem.
// This SPI is only referenced by the opt-in debug desktop feature.
unsafe extern "C" {
    fn sandbox_check(pid: c_int, operation: *const std::ffi::c_char, filter: c_int, ...) -> c_int;
    fn geteuid() -> u32;
}

pub(super) fn owned(metadata: &fs::Metadata) -> bool {
    // SAFETY: geteuid has no arguments or memory effects.
    metadata.uid() == unsafe { geteuid() }
}

fn sandbox_verdict(operation: &CStr, path: Option<&Path>) -> Result<c_int> {
    let pid = c_int::try_from(std::process::id())?;
    if let Some(path) = path {
        let path = CString::new(path.as_os_str().as_bytes())?;
        // SAFETY: FILTER_PATH takes one C string, which outlives the call.
        Ok(unsafe { sandbox_check(pid, operation.as_ptr(), FILTER_PATH, path.as_ptr()) })
    } else {
        // SAFETY: FILTER_NONE has no variadic argument.
        Ok(unsafe { sandbox_check(pid, operation.as_ptr(), FILTER_NONE) })
    }
}

fn require_verdict(actual: c_int, expected: c_int) -> Result<()> {
    ensure!(
        actual == expected,
        "The effective Services QA sandbox returned {actual}, expected {expected}"
    );
    Ok(())
}

fn executable_verdicts(execute: c_int, write_data: c_int) -> Result<()> {
    require_verdict(execute, 0)
        .context("The pinned Services QA executable is not permitted to run")?;
    require_verdict(write_data, 1)
        .context("The pinned Services QA executable is not protected from writes")
}

fn verify_executable(path: &Path, sha: &str) -> Result<()> {
    ensure!(
        path.symlink_metadata()
            .is_ok_and(|metadata| owned(&metadata) && metadata.mode() & 0o100 != 0),
        "A Services QA executable is not owned and executable"
    );
    LiveServicesProbe::verify_file(path, sha, 16 * 1024 * 1024)?;
    executable_verdicts(
        sandbox_verdict(CHECK_EXEC, Some(path))?,
        sandbox_verdict(c"file-write-data", Some(path))?,
    )
}

pub(super) fn verify(plan: &LiveServicesPlan, root: &Path, profile: &Path) -> Result<()> {
    require_verdict(sandbox_verdict(c"network-bind", None)?, 1)
        .context("The Services QA profile must deny network binding")?;
    require_verdict(sandbox_verdict(c"network-outbound", None)?, 1)
        .context("The Services QA profile must deny unrestricted outbound connections")?;
    require_verdict(sandbox_verdict(CHECK_EXEC, Some(Path::new("/bin/sh")))?, 1)
        .context("The Services QA profile must deny shell execution")?;
    require_verdict(
        sandbox_verdict(CHECK_EXEC, Some(Path::new("/usr/bin/env")))?,
        1,
    )
    .context("The Services QA profile must deny the environment launcher")?;

    for name in [
        "XDG_DATA_HOME",
        "XDG_CONFIG_HOME",
        "XDG_STATE_HOME",
        "XDG_CACHE_HOME",
    ] {
        if let Some(value) = std::env::var_os(name) {
            let path = Path::new(&value);
            ensure!(
                path.starts_with(root) && path.canonicalize()? == path,
                "A Services QA XDG path is outside the private root"
            );
        }
    }
    let tools = plan.fixture_tools.as_ref();
    let scratch = root.join("fixture");
    let socket_tmp = profile.join("tmp");
    let tmp = if tools.is_some() {
        &scratch
    } else {
        &socket_tmp
    };
    ensure!(
        private_dir(tmp)
            && std::env::var_os("TMPDIR").is_some_and(|path| Path::new(&path) == tmp.as_path()),
        "The Services QA temporary directory is not the selected private fixture directory"
    );
    ensure!(
        [
            "HTTP_PROXY",
            "HTTPS_PROXY",
            "ALL_PROXY",
            "http_proxy",
            "https_proxy",
            "all_proxy",
            "DOCKER_HOST",
            "KUBERNETES_SERVICE_HOST"
        ]
        .iter()
        .all(|key| std::env::var_os(key).is_none()),
        "External connection variables are unavailable in Services QA"
    );

    let jdk =
        profile.join("home/Library/Application Support/Jzedi/runtimes/openj9-25/Contents/Home");
    let java = jdk.join("bin/java");
    let helper = jdk.join("lib/jspawnhelper");
    let Some(tools) = tools else {
        ensure!(
            std::env::var_os("KUBECONFIG").is_none()
                && std::env::var_os("KUBERNETES_SESSION_SCRATCH").is_none(),
            "Tool configuration supplied to the socket-only Services QA profile"
        );
        LiveServicesProbe::verify_file(&root.join("desktop.sb"), SOCKET_POLICY, 8192)?;
        let pin = plan
            .java_sha256
            .as_deref()
            .context("Missing socket Services QA Java pin")?;
        verify_executable(&java, pin)?;
        return require_verdict(sandbox_verdict(CHECK_EXEC, Some(&helper))?, 1)
            .context("The socket-only Services QA profile must deny Java child launches");
    };
    LiveServicesProbe::verify_file(&root.join("kubernetes-desktop.sb"), TOOLS_POLICY, 8192)?;

    let bin = root.join("Fixture Bin");
    let tool = bin.join("kubectl");
    ensure!(
        private_dir(&bin)
            && std::env::var_os("PATH").is_some_and(|path| Path::new(&path) == bin.as_path()),
        "The Services QA tool search path must contain only the private fixture directory"
    );
    let mut files = fs::read_dir(&bin)?;
    ensure!(
        files
            .next()
            .transpose()?
            .is_some_and(|entry| entry.path() == tool)
            && files.next().is_none(),
        "The private Services QA tool directory contains an extra entry"
    );
    ensure!(
        std::env::var_os("KUBERNETES_SESSION_SCRATCH")
            .is_some_and(|path| Path::new(&path) == scratch.as_path()),
        "The Services QA tool scratch directory changed"
    );

    verify_executable(&tool, &tools.kubectl_sha256)?;
    verify_executable(&java, &tools.java_sha256)?;
    verify_executable(&helper, &tools.jspawnhelper_sha256)?;
    let config_dir = scratch.join("config");
    let config = config_dir.join("config.yaml");
    ensure!(
        config_dir.canonicalize()? == config_dir
            && std::env::var_os("KUBECONFIG")
                .is_some_and(|path| Path::new(&path) == config.as_path()),
        "Use only the generated Services QA tool configuration"
    );
    let bytes = bounded_file(&config, 4096, false)?;
    let document: Value =
        serde_json::from_slice(&bytes).context("Invalid generated tool configuration")?;
    verify_config(&document, tools.context.is_backup(), tools.api_port)
}

fn verify_config(document: &Value, backup: bool, port: u16) -> Result<()> {
    let active = format!("http://127.0.0.1:{port}");
    let dormant = "http://127.0.0.1:1";
    let (primary_url, backup_url, context) = if backup {
        (dormant, active.as_str(), "test-backup")
    } else {
        (active.as_str(), dormant, "test-only")
    };
    let expected = json!({
        "apiVersion":"v1", "kind":"Config", "current-context":context,
        "users":[{"name":"local","user":{}}],
        "clusters":[
            {"name":"local-fixture","cluster":{"server":primary_url}},
            {"name":"backup-fixture","cluster":{"server":backup_url}}
        ],
        "contexts":[
            {"name":"test-only","context":{"cluster":"local-fixture","user":"local","namespace":"fixture-space"}},
            {"name":"test-backup","context":{"cluster":"backup-fixture","user":"local","namespace":"fixture-backup-space"}}
        ]
    });
    ensure!(
        port > 1 && *document == expected,
        "The tool configuration differs from the private two-context fixture"
    );
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn execution_query_is_recognized_by_the_running_system() -> Result<()> {
        // The surrounding test runner can be isolated or unrestricted.
        // Neither mode may turn an invalid query into a permission decision.
        for binary in ["/bin/sh", "/usr/bin/env"] {
            let actual = sandbox_verdict(CHECK_EXEC, Some(Path::new(binary)))?;
            assert!(
                matches!(actual, 0 | 1),
                "Invalid execution query result: {actual}"
            );
        }
        Ok(())
    }

    #[test]
    fn failed_os_queries_never_become_permissions() {
        for expected in [0, 1] {
            assert!(require_verdict(expected, expected).is_ok());
            assert!(require_verdict(-1, expected).is_err());
            assert!(require_verdict(1 - expected, expected).is_err());
        }
    }

    #[test]
    fn executable_requires_an_explicit_allow_and_write_denial() {
        for execute in [-1, 0, 1] {
            for write_data in [-1, 0, 1] {
                assert_eq!(
                    executable_verdicts(execute, write_data).is_ok(),
                    execute == 0 && write_data == 1
                );
            }
        }
    }

    #[test]
    fn configuration_refuses_credentials_endpoints_and_the_inactive_context() {
        let primary = json!({
            "apiVersion":"v1", "kind":"Config", "current-context":"test-only",
            "users":[{"name":"local","user":{}}],
            "clusters":[
                {"name":"local-fixture","cluster":{"server":"http://127.0.0.1:15342"}},
                {"name":"backup-fixture","cluster":{"server":"http://127.0.0.1:1"}}
            ],
            "contexts":[
                {"name":"test-only","context":{"cluster":"local-fixture","user":"local","namespace":"fixture-space"}},
                {"name":"test-backup","context":{"cluster":"backup-fixture","user":"local","namespace":"fixture-backup-space"}}
            ]
        });
        assert!(verify_config(&primary, false, 15342).is_ok());
        assert!(verify_config(&primary, true, 15342).is_err());
        let mut backup = primary.clone();
        backup["current-context"] = json!("test-backup");
        backup["clusters"][0]["cluster"]["server"] = json!("http://127.0.0.1:1");
        backup["clusters"][1]["cluster"]["server"] = json!("http://127.0.0.1:15342");
        assert!(verify_config(&backup, true, 15342).is_ok());
        backup["clusters"][0]["cluster"]["server"] = json!("https://example.invalid");
        assert!(verify_config(&backup, true, 15342).is_err());
        let mut with_credentials = primary.clone();
        with_credentials["users"][0]["user"]["exec"] = json!({"command":"/bin/sh"});
        assert!(verify_config(&with_credentials, false, 15342).is_err());
    }
}
