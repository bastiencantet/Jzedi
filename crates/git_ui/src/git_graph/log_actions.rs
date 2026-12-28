use super::*;
use gpui::PromptLevel;
use std::path::Path;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Operation {
    Checkout,
    CreateBranch,
    Tag,
    Rename,
    Delete,
    Merge,
    Rebase,
    CherryPick,
    Revert,
    CherryPickMerge(usize),
    RevertMerge(usize),
    SoftReset,
    MixedReset,
}

impl Operation {
    fn title(self) -> &'static str {
        match self {
            Self::Checkout => "Checkout",
            Self::CreateBranch => "New Branch",
            Self::Tag => "New Tag",
            Self::Rename => "Rename Branch",
            Self::Delete => "Delete Branch",
            Self::Merge => "Merge into Current",
            Self::Rebase => "Rebase Current onto Selected",
            Self::CherryPick | Self::CherryPickMerge(_) => "Cherry-Pick",
            Self::Revert | Self::RevertMerge(_) => "Revert Commit",
            Self::SoftReset => "Soft Reset",
            Self::MixedReset => "Mixed Reset",
        }
    }

    fn args(self, target: &str, name: &str) -> anyhow::Result<Vec<String>> {
        let local = target.strip_prefix("refs/heads/");
        anyhow::ensure!(
            !target.is_empty() && !target.starts_with('-'),
            "Invalid revision"
        );
        if self.needs_name() {
            anyhow::ensure!(
                !name.is_empty() && !name.starts_with('-') && !name.starts_with("refs/"),
                "Enter a short reference name"
            );
        }
        let args = match self {
            Self::Checkout => {
                if let Some(local) = local {
                    vec!["switch", "--", local]
                } else if let Some(remote) = target.strip_prefix("refs/remotes/") {
                    vec!["switch", "--track", "--", remote]
                } else {
                    vec!["switch", "--detach", "--", target]
                }
            }
            Self::CreateBranch => vec!["switch", "-c", name, "--", target],
            Self::Tag => vec!["tag", "--", name, target],
            Self::Rename => vec![
                "branch",
                "-m",
                "--",
                local.ok_or_else(|| anyhow::anyhow!("Select a local branch"))?,
                name,
            ],
            Self::Delete => vec![
                "branch",
                "-d",
                "--",
                local.ok_or_else(|| anyhow::anyhow!("Select a local branch"))?,
            ],
            Self::Merge => vec!["merge", "--no-edit", "--", target],
            Self::Rebase => vec!["rebase", target],
            Self::CherryPick => vec!["cherry-pick", target],
            Self::CherryPickMerge(parent) | Self::RevertMerge(parent) => {
                let operation = if matches!(self, Self::CherryPickMerge(_)) {
                    "cherry-pick"
                } else {
                    "revert"
                };
                return Ok(vec![
                    operation.into(),
                    "--no-edit".into(),
                    "-m".into(),
                    parent.to_string(),
                    target.into(),
                ]);
            }
            Self::Revert => vec!["revert", "--no-edit", target],
            Self::SoftReset => vec!["reset", "--soft", target],
            Self::MixedReset => vec!["reset", "--mixed", target],
        };
        Ok(args.into_iter().map(str::to_owned).collect())
    }

    fn needs_name(self) -> bool {
        matches!(self, Self::CreateBranch | Self::Tag | Self::Rename)
    }
}

pub(super) fn command(root: &Path) -> util::command::Command {
    let mut command = util::command::new_command("git");
    command
        .current_dir(root)
        .env("GIT_TERMINAL_PROMPT", "0")
        .args([
            "--no-pager",
            "-c",
            "core.fsmonitor=false",
            "-c",
            "log.showSignature=false",
        ]);
    for key in [
        "GIT_DIR",
        "GIT_WORK_TREE",
        "GIT_COMMON_DIR",
        "GIT_INDEX_FILE",
        "GIT_OBJECT_DIRECTORY",
        "GIT_NAMESPACE",
    ] {
        command.env_remove(key);
    }
    command
}

pub(super) async fn execute(root: &Path, args: Vec<String>) -> anyhow::Result<String> {
    let output = command(root).args(args).output().await?;
    let stdout = String::from_utf8_lossy(&output.stdout);
    anyhow::ensure!(
        output.status.success(),
        "{}\n{}",
        String::from_utf8_lossy(&output.stderr).trim(),
        stdout.trim()
    );
    Ok(stdout.into_owned())
}

pub(super) struct ActionBar {
    name: Entity<Editor>,
    pending: Option<(Operation, SharedString)>,
    running: bool,
    message: Option<(String, bool)>,
}

impl ActionBar {
    pub(super) fn new(window: &mut Window, cx: &mut Context<GitGraph>) -> Self {
        Self {
            name: cx.new(|cx| Editor::single_line(window, cx)),
            pending: None,
            running: false,
            message: None,
        }
    }
}

impl GitGraph {
    pub(super) fn filter_warning(&mut self, message: &str, cx: &mut Context<Self>) {
        if let Some(bar) = &mut self.log_actions {
            bar.message = Some((message.into(), true));
            cx.notify();
        }
    }
    pub(super) fn cancel_log_action(&mut self) {
        if let Some(bar) = &mut self.log_actions {
            bar.pending = None;
            bar.message = None;
        }
    }

    pub(crate) fn extend_log_menu(
        menu: ContextMenu,
        graph: WeakEntity<Self>,
        target: SharedString,
        parents: Option<Vec<Oid>>,
        current: bool,
    ) -> ContextMenu {
        use Operation::*;
        let commit = parents.is_some();
        let mut menu = menu.separator();
        let mut actions = vec![CreateBranch, Tag];
        if !current {
            actions.insert(0, Checkout);
        }
        if let Some(parents) = parents {
            if parents.len() > 1 {
                for action in [CherryPick, Revert] {
                    let graph = graph.clone();
                    let target = target.clone();
                    let parents = parents.clone();
                    menu = menu.submenu(action.title(), move |mut menu, _, _| {
                        for (index, parent) in parents.iter().enumerate() {
                            let mainline = index + 1;
                            let operation = if action == CherryPick {
                                CherryPickMerge(mainline)
                            } else {
                                RevertMerge(mainline)
                            };
                            let graph = graph.clone();
                            let target = target.clone();
                            menu = menu.entry(
                                format!("Parent {mainline} ({})", parent.display_short()),
                                None,
                                move |window, cx| {
                                    graph
                                        .update(cx, |graph, cx| {
                                            graph.request_action(
                                                operation,
                                                target.clone(),
                                                window,
                                                cx,
                                            )
                                        })
                                        .log_err();
                                },
                            );
                        }
                        menu
                    });
                }
            } else {
                actions.extend([CherryPick, Revert]);
            }
        }
        if !current {
            actions.extend([Merge, Rebase]);
        }
        if target.starts_with("refs/heads/") {
            actions.push(Rename);
            if !current {
                actions.push(Delete);
            }
        }
        for action in actions {
            let graph = graph.clone();
            let target = target.clone();
            let title = if action == Checkout && (commit || target.starts_with("refs/tags/")) {
                "Checkout Detached HEAD"
            } else {
                action.title()
            };
            menu = menu.entry(title, None, move |window, cx| {
                graph
                    .update(cx, |graph, cx| {
                        graph.request_action(action, target.clone(), window, cx)
                    })
                    .log_err();
            });
        }
        if commit {
            menu = menu.submenu("Reset Current Branch to Here…", move |mut menu, _, _| {
                for action in [SoftReset, MixedReset] {
                    let graph = graph.clone();
                    let target = target.clone();
                    menu = menu.entry(action.title(), None, move |window, cx| {
                        graph
                            .update(cx, |graph, cx| {
                                graph.request_action(action, target.clone(), window, cx)
                            })
                            .log_err();
                    });
                }
                menu
            });
        }
        menu.separator()
    }

    fn request_action(
        &mut self,
        operation: Operation,
        target: SharedString,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(bar) = self.log_actions.as_mut() else {
            return;
        };
        if bar.running {
            return;
        }
        bar.message = None;
        bar.pending = Some((operation, target));
        if operation.needs_name() {
            bar.name.update(cx, |editor, cx| {
                editor.set_text("", window, cx);
                editor.set_placeholder_text(
                    if operation == Operation::Tag {
                        "Tag name"
                    } else {
                        "Branch name"
                    },
                    window,
                    cx,
                );
                editor.focus_handle(cx).focus(window, cx);
            });
            cx.notify();
        } else {
            self.confirm_operation(window, cx);
        }
    }

    fn confirm_operation(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        let Some(repository) = self.get_repository(cx) else {
            return;
        };
        let Some(bar) = self.log_actions.as_mut() else {
            return;
        };
        let Some((action, target)) = bar.pending.take() else {
            return;
        };
        let repo = repository.read(cx);
        if !repo.is_trusted() {
            return;
        }
        let root = repo.work_directory_abs_path.clone();
        let head = repo.head_commit.as_ref().map(|commit| commit.sha.clone());
        let current = repo.branch.as_ref().map(|b| b.ref_name.clone());
        let name = bar.name.read(cx).text(cx);
        let args = match action.args(&target, name.trim()) {
            Ok(args) => args,
            Err(error) => {
                bar.message = Some((error.to_string(), true));
                cx.notify();
                return;
            }
        };
        let note = match action {
            Operation::MixedReset => {
                "Moves HEAD and resets the staging area. Working files are kept."
            }
            Operation::SoftReset => "Moves HEAD and keeps staged changes.",
            Operation::Rebase => "Rewrites local commits on top of the selected revision.",
            Operation::Delete => "Removes the local branch only if Git considers it merged.",
            Operation::CreateBranch => "Creates and checks out the new branch.",
            _ => "",
        };
        let detail = format!(
            "{}\n{}\ngit {}\n{}",
            root.display(),
            current.as_deref().unwrap_or("Detached HEAD"),
            args.join(" "),
            note
        );
        let prompt = window.prompt(
            PromptLevel::Warning,
            &format!("{}?", action.title()),
            Some(&detail),
            &[action.title(), "Cancel"],
            cx,
        );
        bar.running = true;
        cx.notify();
        cx.spawn(async move |this, cx| {
            let confirmed = prompt.await == Ok(0);
            let valid = confirmed
                && this
                    .update(cx, |graph, cx| {
                        let repo = repository.read(cx);
                        graph.get_repository(cx).as_ref() == Some(&repository)
                            && repo.is_trusted()
                            && repo.work_directory_abs_path == root
                            && repo.head_commit.as_ref().map(|commit| &commit.sha) == head.as_ref()
                            && repo.branch.as_ref().map(|branch| &branch.ref_name)
                                == current.as_ref()
                    })
                    .unwrap_or(false);
            let result = if valid {
                Some(execute(&root, args).await)
            } else {
                None
            };
            this.update(cx, |graph, cx| {
                if let Some(bar) = &mut graph.log_actions {
                    bar.running = false;
                    bar.message = match result {
                        Some(Ok(_)) => Some((format!("{} completed", action.title()), false)),
                        Some(Err(error)) => Some((error.to_string(), true)),
                        None if confirmed => Some((
                            "Repository changed. Select the revision again.".into(),
                            true,
                        )),
                        None => None,
                    };
                }
                if valid {
                    repository.update(cx, |repo, cx| repo.refresh_local_status(cx));
                    if matches!(action, Operation::Delete | Operation::Rename) {
                        graph.log_source = LogSource::All;
                    }
                    graph.invalidate_state(cx);
                }
                cx.notify();
            })
            .ok();
        })
        .detach();
    }

    pub(super) fn action_row(&self, cx: &mut Context<Self>) -> AnyElement {
        let Some(bar) = &self.log_actions else {
            return Empty.into_any_element();
        };
        if bar.pending.is_none() && bar.message.is_none() && !bar.running {
            return Empty.into_any_element();
        }
        h_flex()
            .flex_none()
            .w_full()
            .gap_2()
            .px_2()
            .py_1()
            .when(bar.running, |row| {
                row.child(Label::new("Git operation in progress…"))
            })
            .when_some(bar.pending.clone(), |row, (action, _)| {
                row.on_action(cx.listener(|this, _: &menu::Confirm, window, cx| {
                    this.confirm_operation(window, cx)
                }))
                .child(Label::new(action.title()))
                .child(div().min_w_0().flex_1().child(bar.name.clone()))
                .child(Button::new("git-apply", "Continue").on_click(
                    cx.listener(|this, _, window, cx| this.confirm_operation(window, cx)),
                ))
            })
            .when_some(bar.message.clone(), |row, (message, error)| {
                row.child(
                    div()
                        .flex_1()
                        .min_w_0()
                        .id("git-result")
                        .tooltip(Tooltip::text(message.clone()))
                        .child(Label::new(message).truncate().color(if error {
                            Color::Error
                        } else {
                            Color::Muted
                        })),
                )
            })
            .when(!bar.running, |row| {
                row.child(
                    IconButton::new("git-cancel", IconName::Close).on_click(cx.listener(
                        |this, _, _, cx| {
                            if let Some(bar) = &mut this.log_actions {
                                bar.pending = None;
                                bar.message = None;
                                cx.notify();
                            }
                        },
                    )),
                )
            })
            .into_any_element()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn test_log_actions_in_disposable_checkout() -> anyhow::Result<()> {
        use Operation::*;
        let tree = util::test::TempTree::new(serde_json::json!({"summary":"initial"}));
        let git = |args: Vec<String>| -> anyhow::Result<String> {
            let mut cmd = command(tree.path());
            let result = futures_lite::future::block_on(
                cmd.env(
                    "GIT_CONFIG_GLOBAL",
                    if cfg!(windows) { "NUL" } else { "/dev/null" },
                )
                .env("GIT_AUTHOR_NAME", "Preview")
                .env("GIT_AUTHOR_EMAIL", "test@example.invalid")
                .env("GIT_COMMITTER_NAME", "Preview")
                .env("GIT_COMMITTER_EMAIL", "test@example.invalid")
                .args(args)
                .output(),
            )?;
            anyhow::ensure!(
                result.status.success(),
                "{}",
                String::from_utf8_lossy(&result.stderr)
            );
            Ok(String::from_utf8(result.stdout)?.trim().to_owned())
        };
        let run = |args: &[&str]| git(args.iter().map(|arg| arg.to_string()).collect());
        run(&["init", "--template=", "-b", "main"])?;
        run(&["add", "."])?;
        run(&["commit", "-m", "Initial"])?;
        let base = run(&["rev-parse", "HEAD"])?;
        git(CreateBranch.args(&base, "feature/checkout")?)?;
        std::fs::write(tree.path().join("summary"), "published")?;
        run(&["commit", "-am", "Publish"])?;
        let tip = run(&["rev-parse", "HEAD"])?;
        git(Tag.args(&tip, "v1")?)?;
        git(Rename.args("refs/heads/feature/checkout", "feature/order")?)?;
        git(Checkout.args("refs/heads/main", "")?)?;
        git(CherryPick.args(&tip, "")?)?;
        assert_eq!(
            std::fs::read_to_string(tree.path().join("summary"))?,
            "published"
        );
        git(Revert.args("HEAD", "")?)?;
        assert_eq!(
            std::fs::read_to_string(tree.path().join("summary"))?,
            "initial"
        );
        git(SoftReset.args(&base, "")?)?;
        git(MixedReset.args(&base, "")?)?;
        git(Merge.args("refs/heads/feature/order", "")?)?;
        git(Rebase.args("refs/heads/feature/order", "")?)?;
        git(Delete.args("refs/heads/feature/order", "")?)?;
        git(Checkout.args("refs/tags/v1", "")?)?;
        assert_eq!(run(&["rev-parse", "HEAD"])?, tip);
        assert!(Delete.args("refs/remotes/origin/main", "").is_err());
        git(Checkout.args("refs/heads/main", "")?)?;
        git(CreateBranch.args("HEAD", "parallel")?)?;
        std::fs::write(tree.path().join("parallel"), "second parent")?;
        run(&["add", "parallel"])?;
        run(&["commit", "-m", "Second parent"])?;
        git(Checkout.args("refs/heads/main", "")?)?;
        run(&["merge", "--no-ff", "--no-edit", "parallel"])?;
        let merge = run(&["rev-parse", "HEAD"])?;
        git(RevertMerge(1).args(&merge, "")?)?;
        assert!(!tree.path().join("parallel").exists());
        git(CherryPickMerge(1).args(&merge, "")?)?;
        assert_eq!(
            std::fs::read_to_string(tree.path().join("parallel"))?,
            "second parent"
        );
        assert!(CreateBranch.args("HEAD", "--force").is_err());
        assert!(Checkout.args("--discard-changes", "").is_err());
        Ok(())
    }
}
