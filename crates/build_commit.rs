use std::{path::Path, process::Command};

fn git(args: &[&str]) -> Option<String> {
    let output = Command::new("git").args(args).output().ok()?;
    if !output.status.success() {
        return None;
    }
    let text = String::from_utf8(output.stdout).ok()?;
    let value = text.trim();
    (!value.is_empty() && !value.contains(['\n', '\r'])).then(|| value.to_owned())
}

fn watch_git_path(name: &str) -> bool {
    if let Some(path) = git(&["rev-parse", "--git-path", name])
        && Path::new(&path).is_file()
    {
        println!("cargo:rerun-if-changed={path}");
        return true;
    }
    false
}

pub fn commit_sha() -> Option<String> {
    println!("cargo:rerun-if-env-changed=ZED_COMMIT_SHA");
    println!("cargo:rerun-if-changed=Cargo.toml");
    if let Ok(sha) = std::env::var("ZED_COMMIT_SHA") {
        return Some(sha);
    }
    if !Path::new("../../.git").exists() {
        return None;
    }

    // Linked worktrees have a private HEAD and shared branch refs. Watching
    // a missing .git/logs/HEAD would force a rebuild on every Cargo invocation.
    watch_git_path("HEAD");
    if let Some(branch) = git(&["symbolic-ref", "-q", "HEAD"])
        && !watch_git_path(&branch)
    {
        watch_git_path("packed-refs");
        if let Some(path) = git(&["rev-parse", "--git-path", "refs/heads"])
            && Path::new(&path).is_dir()
        {
            // A commit on a packed branch creates a new loose ref, even
            // when the repository has disabled reflogs.
            println!("cargo:rerun-if-changed={path}");
        }
    }
    git(&["rev-parse", "--verify", "HEAD"])
}
