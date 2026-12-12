use anyhow::{Context as _, Result};
use dap::adapters::DebugAdapterBinary;
use serde_json::Value;
use std::{ffi::OsString, path::Path};
use tempfile::TempDir;
use util::paths::normalize_lexically;

const UNIX_SOCKET_PATH_LIMIT: usize = 103;
// js-debug joins os.tmpdir() to node-cdp.<pid>-<8 hex digits>-<counter>.sock.
const SOCKET_FILE_NAME: &str = "node-cdp.4294967295-ffffffff-4294967295.sock";

fn socket_path_fits(directory: &Path) -> bool {
    let path = directory.join(SOCKET_FILE_NAME);
    normalize_lexically(&path).unwrap_or(path).as_os_str().len() <= UNIX_SOCKET_PATH_LIMIT
}

fn temp_root(mut value: impl FnMut(&str) -> Option<OsString>) -> OsString {
    // Node's os.tmpdir() on Unix prefers the first nonempty value.
    ["TMPDIR", "TMP", "TEMP"]
        .into_iter()
        .find_map(|name| value(name).filter(|value| !value.is_empty()))
        .unwrap_or_else(|| OsString::from("/tmp"))
}

fn env_for_adapter(binary: &DebugAdapterBinary, name: &str) -> Option<OsString> {
    binary
        .envs
        .get(name)
        .map(|value| OsString::from(value.as_str()))
        .or_else(|| std::env::var_os(name))
}

pub(super) fn configure(binary: &mut DebugAdapterBinary) -> Result<Option<TempDir>> {
    let root = temp_root(|name| env_for_adapter(binary, name));
    if socket_path_fits(Path::new(&root)) {
        return Ok(None);
    }

    let temp_dir = tempfile::Builder::new()
        .prefix("jz-dap-")
        .tempdir_in("/tmp")
        .context("creating a private temporary directory for the JavaScript debug adapter")?;
    let path = temp_dir
        .path()
        .to_str()
        .context("the JavaScript debug adapter temporary path must be UTF-8")?;
    binary.envs.insert("TMPDIR".into(), path.into());
    Ok(Some(temp_dir))
}

pub(super) fn restore_target_temp_dir(binary: &DebugAdapterBinary, configuration: &mut Value) {
    let Some(configuration) = configuration.as_object_mut() else {
        return;
    };
    // Terminal launches receive the user's environment from Zed. For internal
    // launches, an envFile can set TMPDIR and must keep precedence.
    if configuration.get("console").and_then(Value::as_str) != Some("internalConsole")
        || configuration
            .get("envFile")
            .and_then(Value::as_str)
            .is_some_and(|path| !path.is_empty())
    {
        return;
    }
    let env = configuration
        .entry("env")
        .or_insert_with(|| Value::Object(Default::default()));
    if env.is_null() {
        *env = Value::Object(Default::default());
    }
    if let Some(env) = env.as_object_mut() {
        env.entry("TMPDIR").or_insert_with(|| {
            env_for_adapter(binary, "TMPDIR")
                .map(|value| Value::String(value.to_string_lossy().into_owned()))
                .unwrap_or(Value::Null)
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use dap::{StartDebuggingRequestArguments, StartDebuggingRequestArgumentsRequest};
    use serde_json::json;
    use std::{fs, os::unix::fs::PermissionsExt as _};

    #[test]
    fn test_js_debug_macos_socket_budget_uses_path_bytes() {
        let parent_len = UNIX_SOCKET_PATH_LIMIT - SOCKET_FILE_NAME.len() - 1;
        let fitting = format!("/{}", "x".repeat(parent_len - 1));
        assert!(socket_path_fits(Path::new(&fitting)));
        assert!(!socket_path_fits(Path::new(&format!("{fitting}x"))));
        assert!(!socket_path_fits(Path::new(&format!(
            "/{}é",
            "x".repeat(parent_len - 2)
        ))));
        assert!(socket_path_fits(Path::new(&format!("{fitting}/.//"))));
        assert_eq!(
            temp_root(|name| match name {
                "TMPDIR" => Some(OsString::new()),
                "TMP" => Some(OsString::from("/tmp/from-tmp")),
                "TEMP" => Some(OsString::from("/tmp/from-temp")),
                _ => None,
            }),
            OsString::from("/tmp/from-tmp")
        );
    }

    #[test]
    fn test_js_debug_private_directory_preserves_the_debuggee_environment() {
        let mut original = DebugAdapterBinary {
            command: None,
            arguments: vec![],
            envs: [("TMPDIR".into(), "/tmp".into())].into_iter().collect(),
            cwd: None,
            connection: None,
            request_args: StartDebuggingRequestArguments {
                configuration: Value::Null,
                request: StartDebuggingRequestArgumentsRequest::Launch,
            },
        };
        assert!(configure(&mut original).unwrap().is_none());
        let long_directory = format!("/tmp/{}", "long".repeat(40));
        original
            .envs
            .insert("TMPDIR".into(), long_directory.clone());
        let mut first = original.clone();
        let mut second = original.clone();
        let first_directory = configure(&mut first).unwrap().unwrap();
        let second_directory = configure(&mut second).unwrap().unwrap();
        assert_ne!(first_directory.path(), second_directory.path());
        assert!(socket_path_fits(first_directory.path()));
        assert_eq!(
            fs::metadata(first_directory.path())
                .unwrap()
                .permissions()
                .mode()
                & 0o777,
            0o700
        );
        assert_eq!(
            first.envs["TMPDIR"],
            first_directory.path().to_str().unwrap()
        );
        assert_eq!(original.envs["TMPDIR"], long_directory);

        let mut launch = json!({"console":"internalConsole","env":{"KEY":"value"}});
        restore_target_temp_dir(&original, &mut launch);
        assert_eq!(launch["env"]["TMPDIR"], long_directory);
        let mut explicit = json!({"console":"internalConsole","env":{"TMPDIR":null}});
        restore_target_temp_dir(&original, &mut explicit);
        assert!(explicit["env"]["TMPDIR"].is_null());
        let mut terminal = json!({"console":"externalTerminal"});
        restore_target_temp_dir(&original, &mut terminal);
        assert!(terminal.get("env").is_none());
        let mut env_file = json!({"console":"internalConsole","envFile":".env"});
        restore_target_temp_dir(&original, &mut env_file);
        assert!(env_file.get("env").is_none());

        let path = first_directory.path().to_owned();
        drop(first_directory);
        assert!(!path.exists());
        assert!(second_directory.path().exists());
    }
}
