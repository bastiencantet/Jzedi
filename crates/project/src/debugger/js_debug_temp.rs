use anyhow::{Context as _, Result};
use dap::adapters::DebugAdapterBinary;
use std::{ffi::OsString, fs::OpenOptions, io::Write as _, path::Path};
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
    let adapter_entry = binary
        .arguments
        .first()
        .context("missing JavaScript debug adapter entry point")?;

    let temp_dir = tempfile::Builder::new()
        .prefix("jz-dap-")
        .tempdir_in("/tmp")
        .context("creating a private temporary directory for the JavaScript debug adapter")?;
    let path = temp_dir
        .path()
        .to_str()
        .context("the JavaScript debug adapter temporary path must be UTF-8")?;
    let preload = temp_dir.path().join("adapter-tmpdir.cjs");
    let mut file = OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&preload)
        .context("creating the JavaScript debug adapter temporary-directory preload")?;
    // Override the Node API in the adapter itself, leaving process.env and the
    // DAP env/envFile merge intact. Only the adapter entry point uses this API
    // override, even if a child inherits Node's --require argument via execArgv.
    writeln!(
        file,
        "const {{ resolve }} = require('node:path');\n\
         if (process.argv[1] && resolve(process.argv[1]) === resolve({})) {{\n\
           require('node:os').tmpdir = () => {};\n\
           require('node:module').syncBuiltinESMExports();\n\
         }}",
        serde_json::to_string(adapter_entry)?,
        serde_json::to_string(path)?,
    )
    .context("writing the JavaScript debug adapter temporary-directory preload")?;
    binary.arguments.splice(
        ..0,
        ["--require".into(), preload.to_string_lossy().into_owned()],
    );
    Ok(Some(temp_dir))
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
            arguments: vec!["/test/dapDebugServer.js".into(), "4711".into()],
            envs: [("TMPDIR".into(), "/tmp".into())].into_iter().collect(),
            cwd: None,
            connection: None,
            request_args: StartDebuggingRequestArguments {
                configuration: json!({"console":"internalConsole","envFile":".env"}),
                request: StartDebuggingRequestArgumentsRequest::Launch,
            },
        };
        assert!(configure(&mut original).unwrap().is_none());
        assert_eq!(original.arguments[0], "/test/dapDebugServer.js");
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
        assert_eq!(first.envs, original.envs);
        assert_eq!(
            first.request_args.configuration,
            original.request_args.configuration
        );
        assert_eq!(first.arguments[0], "--require");
        assert_eq!(&first.arguments[2..], original.arguments.as_slice());
        let preload = Path::new(&first.arguments[1]);
        assert_eq!(preload.parent(), Some(first_directory.path()));
        let source = fs::read_to_string(preload).unwrap();
        assert!(source.contains(first_directory.path().to_str().unwrap()));
        assert!(source.contains(&original.arguments[0]));

        let path = first_directory.path().to_owned();
        drop(first_directory);
        assert!(!path.exists());
        assert!(second_directory.path().exists());
    }
}
