use std::borrow::Cow;

use anyhow::{Result, bail};
use async_trait::async_trait;
use dap::{DapLocator, DebugRequest, adapters::DebugAdapterName};
use gpui::{BackgroundExecutor, SharedString};

use task::{DebugScenario, SpawnInTerminal, TaskTemplate, VariableName};

pub(crate) struct NodeLocator;

const TYPESCRIPT_RUNNER_VARIABLE: VariableName =
    VariableName::Custom(Cow::Borrowed("TYPESCRIPT_RUNNER"));

#[async_trait]
impl DapLocator for NodeLocator {
    fn name(&self) -> SharedString {
        SharedString::new_static("Node")
    }

    /// Determines whether this locator can generate debug target for given task.
    async fn create_scenario(
        &self,
        build_config: &TaskTemplate,
        resolved_label: &str,
        adapter: &DebugAdapterName,
    ) -> Option<DebugScenario> {
        if adapter.0.as_ref() != "JavaScript" {
            return None;
        }
        if build_config.command != TYPESCRIPT_RUNNER_VARIABLE.template_value()
            && build_config.command != "npm"
            && build_config.command != "pnpm"
            && build_config.command != "yarn"
        {
            return None;
        }

        let mut config = serde_json::json!({
            "request": "launch",
            "type": "pwa-node",
            "args": build_config.args.clone(),
            "cwd": build_config.cwd.clone().unwrap_or_else(|| VariableName::WorktreeRoot.template_value()),
            "runtimeExecutable": build_config.command.clone(),
            "env": build_config.env.clone(),
            "autoAttachChildProcesses": true,
            "console": "integratedTerminal",
        });

        if build_config
            .args
            .iter()
            .map(String::as_str)
            .take(4)
            .eq(["exec", "--", "vitest", "run"])
        {
            // Vitest transforms TypeScript in its worker. Let js-debug resolve
            // the source map before the worker reaches the first breakpoint.
            config["pauseForSourceMap"] = true.into();
        }

        Some(DebugScenario {
            adapter: adapter.0.clone(),
            label: resolved_label.to_string().into(),
            build: None,
            config,
            tcp_connection: None,
        })
    }

    async fn run(&self, _: SpawnInTerminal, _executor: BackgroundExecutor) -> Result<DebugRequest> {
        bail!("JavaScript locator should not require DapLocator::run to be ran");
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[gpui::test]
    async fn test_node_locator_launches_vitest_through_its_package_manager(
        _cx: &mut gpui::TestAppContext,
    ) {
        let task = TaskTemplate {
            command: TYPESCRIPT_RUNNER_VARIABLE.template_value(),
            args: vec![
                "exec".into(),
                "--".into(),
                "vitest".into(),
                "run".into(),
                "--testNamePattern".into(),
                "billable".into(),
                VariableName::File.template_value(),
            ],
            cwd: Some("$ZED_CUSTOM_TYPESCRIPT_VITEST_PACKAGE_PATH".into()),
            ..TaskTemplate::default()
        };
        let adapter = DebugAdapterName("JavaScript".into());
        let scenario = NodeLocator
            .create_scenario(&task, "Vitest billable", &adapter)
            .await
            .unwrap();
        assert_eq!(scenario.config["runtimeExecutable"], json!(task.command));
        assert_eq!(scenario.config["args"], json!(task.args));
        assert_eq!(scenario.config["cwd"], json!(task.cwd));
        assert_eq!(scenario.config["autoAttachChildProcesses"], true);
        assert_eq!(scenario.config["pauseForSourceMap"], true);
        assert!(scenario.config.get("runtimeArgs").is_none());

        let root_task = TaskTemplate { cwd: None, ..task };
        let scenario = NodeLocator
            .create_scenario(&root_task, "Vitest from worktree", &adapter)
            .await
            .unwrap();
        assert_eq!(
            scenario.config["cwd"],
            VariableName::WorktreeRoot.template_value()
        );

        let package_script = TaskTemplate {
            args: vec!["run".into(), "build".into()],
            ..root_task
        };
        let scenario = NodeLocator
            .create_scenario(&package_script, "Build package", &adapter)
            .await
            .unwrap();
        assert!(scenario.config.get("pauseForSourceMap").is_none());
    }
}
