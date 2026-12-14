use std::{
    collections::VecDeque,
    fs::{self, File},
    io::Read as _,
    path::{Path, PathBuf},
    sync::Arc,
};

use anyhow::{Context as _, Result, ensure};
use base64::{Engine as _, engine::general_purpose::STANDARD};
use gpui::{App, Entity, EntityId, SharedString};
use project::{Project, WorktreeId, git_store::Repository};
use serde::{Deserialize, Serialize};
use task::{DebugScenario, ShellBuilder, SpawnInTerminal, TaskId};
use tempfile::TempDir;

const REPORT_ENV: &str = "JZEDI_VITEST_REPORT";
const REPORTER: &str = include_str!("vitest_reporter.mjs");
const RERUNNER: &str = include_str!("vitest_rerun.mjs");
const REPORT_LIMIT: u64 = 4 * 1024 * 1024;

#[derive(Clone, Copy, Debug, Deserialize, Serialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub(crate) enum TestOutcome {
    Failed,
    Passed,
    Skipped,
}

#[derive(Clone, Debug, Deserialize, Serialize, PartialEq, Eq)]
pub(crate) struct TestSuite {
    pub id: String,
    pub name: String,
}

#[derive(Clone, Debug, Deserialize, Serialize, PartialEq, Eq)]
pub(crate) struct TestHierarchy {
    pub name: String,
    pub suites: Vec<TestSuite>,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
pub(crate) struct TestCaseResult {
    pub path: PathBuf,
    pub project: String,
    pub root: PathBuf,
    pub pool: Option<String>,
    pub name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hierarchy: Option<TestHierarchy>,
    pub outcome: TestOutcome,
    pub line: Option<u32>,
    pub column: Option<u32>,
    // Display data is kept out of the rerun and debug selection payloads.
    #[serde(default, skip_serializing)]
    pub(crate) failure_message: Option<String>,
    #[serde(default, skip_serializing)]
    pub(crate) duration_ms: Option<u32>,
    pub failure_line: Option<u32>,
    pub failure_column: Option<u32>,
    pub unambiguous: bool,
}

impl TestCaseResult {
    pub(crate) fn duration_label(&self) -> Option<String> {
        if self.outcome == TestOutcome::Skipped {
            return None;
        }
        let duration = self.duration_ms?;
        Some(if duration < 1000 {
            format!("{duration} ms")
        } else {
            format!("{:.1} s", f64::from(duration) / 1000.)
        })
    }

    pub(crate) fn navigation_position(&self) -> (Option<u32>, Option<u32>) {
        if self.failure_line.is_some_and(|line| line > 0) {
            (self.failure_line, self.failure_column)
        } else {
            (self.line, self.column)
        }
    }

    fn can_rerun(&self) -> bool {
        self.unambiguous
            && self.line.is_some_and(|line| line > 0)
            && self.pool.as_deref().is_some_and(|pool| !pool.is_empty())
    }
}

#[derive(Clone, PartialEq, Eq)]
pub(crate) struct TestSourceRevision {
    checkout: Arc<Path>,
    repository: EntityId,
    head: Option<SharedString>,
    branch: Option<SharedString>,
}

impl TestSourceRevision {
    fn of(repository: &Entity<Repository>, cx: &App) -> Self {
        let id = repository.entity_id();
        let repository = repository.read(cx);
        Self {
            checkout: repository.work_directory_abs_path.clone(),
            repository: id,
            head: repository.head_commit.as_ref().map(|head| head.sha.clone()),
            branch: repository
                .branch
                .as_ref()
                .map(|branch| branch.ref_name.clone()),
        }
    }

    pub(crate) fn snapshot(project: &Project, cx: &App) -> Arc<[Self]> {
        project
            .repositories(cx)
            .values()
            .map(|repo| Self::of(repo, cx))
            .collect::<Vec<_>>()
            .into()
    }

    pub(crate) fn at_path(project: &Project, path: &Path, cx: &App) -> Option<Self> {
        let path = project.project_path_for_absolute_path(path, cx)?;
        let (repository, _) = project
            .git_store()
            .read(cx)
            .repository_and_path_for_project_path(&path, cx)?;
        Some(Self::of(&repository, cx))
    }

    pub(crate) fn position_is_current(
        revisions: &[Self],
        current: Option<&Self>,
        canonical_file: &Path,
    ) -> bool {
        let recorded = revisions
            .iter()
            .filter(|revision| canonical_file.starts_with(&revision.checkout))
            .max_by_key(|revision| revision.checkout.components().count());
        recorded == current
    }
}

#[derive(Clone)]
pub(crate) struct TestResults {
    origin: SpawnInTerminal,
    pub tests: Arc<[TestCaseResult]>,
    pub(crate) source_revisions: Option<Arc<[TestSourceRevision]>>,
    source_worktrees: Arc<[(WorktreeId, Arc<Path>)]>,
}

#[derive(Clone, PartialEq, Eq)]
pub(crate) enum TestRun {
    Failures,
    Suite {
        name: SharedString,
        tests: Vec<usize>,
    },
}

#[derive(Default)]
pub(crate) struct TestResultHistory {
    reports: VecDeque<TestResults>,
}

impl TestResultHistory {
    const LIMIT: usize = 12;

    pub(crate) fn push(&mut self, results: TestResults) {
        self.reports.push_front(results);
        self.reports.truncate(Self::LIMIT);
    }

    pub(crate) fn is_empty(&self) -> bool {
        self.reports.is_empty()
    }

    pub(crate) fn snapshot(&self) -> Vec<TestResults> {
        self.reports.iter().cloned().collect()
    }
}

#[derive(Deserialize)]
struct RawReport {
    session: String,
    tests: Vec<TestCaseResult>,
}

impl TestResults {
    pub(crate) fn description(&self) -> String {
        let label = &self.origin.label;
        if let Some(cwd) = &self.origin.cwd {
            format!("{label} · {}", cwd.display())
        } else {
            label.clone()
        }
    }

    #[cfg(test)]
    pub(crate) fn for_test(tests: Vec<TestCaseResult>) -> Self {
        Self::for_test_with_origin(tests, SpawnInTerminal::default())
    }

    #[cfg(test)]
    pub(crate) fn for_test_with_origin(
        tests: Vec<TestCaseResult>,
        origin: SpawnInTerminal,
    ) -> Self {
        Self {
            origin,
            tests: tests.into(),
            source_revisions: None,
            source_worktrees: Arc::default(),
        }
    }

    pub(crate) fn can_rerun(&self) -> bool {
        let mut failures = self.failed_tests().peekable();
        failures.peek().is_some() && failures.all(TestCaseResult::can_rerun)
    }

    pub(crate) fn failed_tests(&self) -> impl Iterator<Item = &TestCaseResult> {
        self.tests
            .iter()
            .filter(|test| test.outcome == TestOutcome::Failed)
    }

    pub(crate) fn launch_cwd(&self) -> Option<&Path> {
        self.origin.cwd.as_deref()
    }

    pub(crate) fn run_worktrees_are_current(
        &self,
        run: &TestRun,
        project: &Project,
        cx: &App,
    ) -> bool {
        match run {
            TestRun::Failures => self.worktrees_are_current(project, self.failed_tests(), cx),
            TestRun::Suite { tests, .. } => self.worktrees_are_current(
                project,
                tests.iter().filter_map(|&index| self.tests.get(index)),
                cx,
            ),
        }
    }

    pub(crate) fn worktrees_are_current<'a>(
        &self,
        project: &Project,
        tests: impl IntoIterator<Item = &'a TestCaseResult>,
        cx: &App,
    ) -> bool {
        let style = project.path_style(cx);
        let recorded_checkout = !self.source_worktrees.is_empty();
        self.launch_cwd()
            .into_iter()
            .map(|path| (path, true))
            .chain(
                tests
                    .into_iter()
                    .flat_map(|test| [(test.path.as_path(), true), (test.root.as_path(), false)]),
            )
            .all(|(path, require_owner)| {
                // A surviving parent or a reopened checkout at the same path
                // is not the worktree that produced the report.
                match self
                    .source_worktrees
                    .iter()
                    .filter_map(|(id, root)| {
                        let relative = style.strip_prefix(path, root)?;
                        Some((relative.components().count(), id, root))
                    })
                    .min_by_key(|(depth, _, _)| *depth)
                {
                    Some((_, id, root)) => {
                        project.worktree_for_id(*id, cx).is_some_and(|worktree| {
                            let worktree = worktree.read(cx);
                            worktree.is_visible() && worktree.abs_path() == *root
                        })
                    }
                    None => !recorded_checkout || !require_owner,
                }
            })
    }

    pub(crate) fn can_debug(&self, index: usize) -> bool {
        self.origin.cwd.is_some()
            && self
                .tests
                .get(index)
                .is_some_and(|test| test.outcome != TestOutcome::Skipped && test.can_rerun())
    }

    pub(crate) fn debug_scenario(&self, index: usize) -> Result<Option<DebugScenario>> {
        if !self.can_debug(index) {
            return Ok(None);
        }
        let test = &self.tests[index];
        let selection = serde_json::to_string(&[test])?;
        // The script travels with the definition, so restarting a session does
        // not depend on retaining a temporary file or adding a reporter.
        let driver = STANDARD.encode(format!(
            "const debugTestSelection = {selection};\n{RERUNNER}\n//# sourceURL=jzedi-vitest-rerun.mjs\n"
        ));
        let evaluate = format!("import('data:text/javascript;base64,{driver}')");
        let project = if test.project.is_empty() {
            "default"
        } else {
            &test.project
        };
        let pool = test
            .pool
            .as_deref()
            .context("The Vitest test has no pool")?;
        let line = test
            .line
            .context("The Vitest test has no declaration line")?;
        Ok(Some(DebugScenario {
            adapter: "JavaScript".into(),
            label: format!(
                "Vitest: {} · {project} ({pool}) · {}:{line}",
                test.name,
                test.path.display()
            )
            .into(),
            build: None,
            config: serde_json::json!({
                "type": "pwa-node",
                "request": "launch",
                "runtimeExecutable": "node",
                "runtimeArgs": ["--eval", evaluate],
                "cwd": self.origin.cwd,
                "env": self.origin.env,
                "console": "integratedTerminal",
                "autoAttachChildProcesses": true,
                "pauseForSourceMap": true,
                "stopOnEntry": false,
            }),
            tcp_connection: None,
        }))
    }

    pub(crate) fn can_run_suite(&self, tests: &[usize]) -> bool {
        !tests.is_empty()
            && tests.iter().all(|index| {
                self.tests
                    .get(*index)
                    .is_some_and(|test| test.outcome != TestOutcome::Skipped && test.can_rerun())
            })
    }

    /// The original directory and exact selected paths needed to retry the report.
    pub(crate) fn run_source_paths(&self, run: &TestRun) -> Result<Vec<(&Path, bool)>> {
        let cwd = self
            .launch_cwd()
            .context("The test report has no launch directory")?;
        let selected = match run {
            TestRun::Failures => self.failed_tests().collect::<Vec<_>>(),
            TestRun::Suite { tests, .. } => tests
                .iter()
                .map(|&index| {
                    self.tests
                        .get(index)
                        .context("The suite selection no longer exists")
                })
                .collect::<Result<Vec<_>>>()?,
        };
        let mut paths = Vec::new();
        let mut seen = std::collections::HashSet::new();
        for (path, directory) in std::iter::once((cwd, true)).chain(
            selected
                .into_iter()
                .flat_map(|test| [(test.root.as_path(), true), (test.path.as_path(), false)]),
        ) {
            ensure!(
                path.is_absolute(),
                "The test report contains a relative source path"
            );
            if seen.insert((path, directory)) {
                paths.push((path, directory));
            }
        }
        Ok(paths)
    }

    pub(crate) fn prepare_run(self, run: TestRun) -> Result<(SpawnInTerminal, PendingTestResults)> {
        let (selected, label) = match &run {
            TestRun::Failures => {
                ensure!(
                    self.can_rerun(),
                    "The failed tests cannot be selected by location"
                );
                (
                    self.failed_tests().collect::<Vec<_>>(),
                    "Vitest failed tests".to_owned(),
                )
            }
            TestRun::Suite { name, tests } => {
                ensure!(
                    self.can_run_suite(tests),
                    "The suite cannot be selected by location"
                );
                (
                    tests.iter().map(|&index| &self.tests[index]).collect(),
                    format!("Vitest suite: {name}"),
                )
            }
        };
        let mut pending = PendingTestResults::new(self.origin.clone())?;
        let driver = pending.directory.path().join("vitest_rerun.mjs");
        let selection = pending.directory.path().join("selection.json");
        fs::write(&selection, serde_json::to_vec(&selected)?)?;
        let run_description = self.description();
        let mut task = self.origin.clone();
        let builder = ShellBuilder::new(&task.shell, false);
        task.args = [driver, selection]
            .iter()
            .map(|path| quote_path(&builder, path))
            .collect::<Result<_>>()?;
        task.env.insert(REPORT_ENV.into(), pending.report_path()?);
        task.id = TaskId(format!(
            "{}-{}",
            task.id.0,
            pending
                .directory
                .path()
                .file_name()
                .unwrap_or_default()
                .to_string_lossy()
        ));
        task.command = Some("node".into());
        task.label = format!("{label} · {run_description}");
        task.full_label = task.label.clone();
        task.show_rerun = true;
        task.use_new_terminal = true;
        pending.retry = Some((self, run));
        Ok((task, pending))
    }
}

pub(crate) struct PendingTestResults {
    retry: Option<(TestResults, TestRun)>,
    origin: SpawnInTerminal,
    directory: TempDir,
    source_revisions: Option<Arc<[TestSourceRevision]>>,
    source_worktrees: Arc<[(WorktreeId, Arc<Path>)]>,
}

impl PendingTestResults {
    pub(crate) fn is_vitest_run(task: &SpawnInTerminal) -> bool {
        if !matches!(task.command.as_deref(), Some("npm" | "pnpm" | "yarn"))
            || !task.cwd.as_ref().is_some_and(|path| path.is_absolute())
            || task.env.contains_key(REPORT_ENV)
        {
            return false;
        }
        let args: Vec<_> = task.args.iter().map(String::as_str).collect();
        match args.as_slice() {
            ["exec", "--", "vitest", "run"] => true,
            ["exec", "--", "vitest", "run", "--no-file-parallelism", file] => {
                is_absolute_file_argument(file)
            }
            [
                "exec",
                "--",
                "vitest",
                "run",
                "--no-file-parallelism",
                "--testNamePattern",
                pattern,
                file,
            ] => {
                // Generated test-name arguments have outer quotes, so a word
                // that looks like an option cannot occupy the value slot.
                pattern.starts_with('"')
                    && pattern.ends_with('"')
                    && shlex::split(pattern).is_some_and(
                        |tokens| matches!(tokens.as_slice(), [name] if !name.starts_with('-')),
                    )
                    && is_absolute_file_argument(file)
            }
            _ => false,
        }
    }

    fn new(origin: SpawnInTerminal) -> Result<Self> {
        let directory = tempfile::Builder::new().prefix("jz-vitest-").tempdir()?;
        fs::write(directory.path().join("vitest_reporter.mjs"), REPORTER)?;
        fs::write(directory.path().join("vitest_rerun.mjs"), RERUNNER)?;
        Ok(Self {
            retry: None,
            origin,
            directory,
            source_revisions: None,
            source_worktrees: Arc::default(),
        })
    }

    pub(crate) fn record_source_context(&mut self, project: &Project, cx: &App) {
        self.source_revisions = Some(TestSourceRevision::snapshot(project, cx));
        self.source_worktrees = project
            .visible_worktrees(cx)
            .map(|worktree| {
                let worktree = worktree.read(cx);
                (worktree.id(), worktree.abs_path())
            })
            .collect::<Vec<_>>()
            .into();
    }

    #[cfg(test)]
    pub(crate) fn report_fixture(tests: serde_json::Value) -> Self {
        let pending = Self::new(SpawnInTerminal::default()).unwrap();
        fs::write(
            pending.report_path().unwrap(),
            serde_json::to_vec(&serde_json::json!({
                "session": pending.report_session(),
                "tests": tests,
            }))
            .unwrap(),
        )
        .unwrap();
        pending
    }

    pub(crate) fn retry_worktrees_are_current(&self, project: &Project, cx: &App) -> bool {
        self.retry
            .as_ref()
            .is_none_or(|(report, run)| report.run_worktrees_are_current(run, project, cx))
    }

    pub(crate) fn take_retry(&mut self) -> Option<(TestResults, TestRun)> {
        self.retry.take()
    }

    fn report_path(&self) -> Result<String> {
        self.directory
            .path()
            .join("result.json")
            .into_os_string()
            .into_string()
            .ok()
            .context("The Vitest report path must be UTF-8")
    }

    fn report_session(&self) -> &str {
        self.directory
            .path()
            .file_name()
            .and_then(|name| name.to_str())
            .unwrap_or_default()
    }

    pub(crate) fn prepare(task: &SpawnInTerminal) -> Result<Option<(SpawnInTerminal, Self)>> {
        if !Self::is_vitest_run(task) {
            return Ok(None);
        }
        let Some(cwd) = task.cwd.as_deref() else {
            return Ok(None);
        };
        if !has_supported_vitest(cwd) {
            return Ok(None);
        }
        let pending = Self::new(task.clone())?;
        let builder = ShellBuilder::new(&task.shell, false);
        let driver = quote_path(&builder, &pending.directory.path().join("vitest_rerun.mjs"))?;
        let mut task = task.clone();
        task.args
            .splice(..4, [driver, "--jzedi-initial-run".into()]);
        task.command = Some("node".into());
        task.env.insert(REPORT_ENV.into(), pending.report_path()?);
        Ok(Some((task, pending)))
    }

    pub(crate) fn read_results(self) -> Result<TestResults> {
        let file = File::open(self.directory.path().join("result.json"))?;
        let mut bytes = Vec::new();
        file.take(REPORT_LIMIT + 1).read_to_end(&mut bytes)?;
        ensure!(
            bytes.len() as u64 <= REPORT_LIMIT,
            "Vitest report exceeds the size limit"
        );
        let RawReport { session, mut tests } = serde_json::from_slice(&bytes)?;
        ensure!(
            session == self.report_session(),
            "Vitest report belongs to another execution"
        );
        ensure!(
            tests
                .iter()
                .all(|test| test.path.is_absolute() && test.root.is_absolute()),
            "Vitest report contained a test without an absolute path"
        );
        for test in &mut tests {
            test.failure_message = test.failure_message.take().and_then(|message| {
                if test.outcome != TestOutcome::Failed {
                    return None;
                }
                let message: String = message
                    .chars()
                    .filter(|&ch| !ch.is_control() || matches!(ch, '\n' | '\t'))
                    .take(2048)
                    .collect();
                let message = message.trim();
                (!message.is_empty()).then(|| message.to_owned())
            });
        }
        Ok(TestResults {
            origin: self.origin,
            tests: tests.into(),
            source_revisions: self.source_revisions,
            source_worktrees: self.source_worktrees,
        })
    }
}

fn is_absolute_file_argument(argument: &str) -> bool {
    let Some(parts) = shlex::split(argument) else {
        return false;
    };
    let [file] = parts.as_slice() else {
        return false;
    };
    if !Path::new(file).is_absolute() || file.chars().any(|c| matches!(c, '\n' | '\r')) {
        return false;
    }
    if argument == format!("\"{file}\"") {
        !file.chars().any(|c| matches!(c, '"' | '$' | '`' | '\\'))
    } else if argument == format!("'{file}'") {
        !file.contains('\'')
    } else {
        file == argument
            && file
                .chars()
                .all(|c| c.is_alphanumeric() || matches!(c, '/' | '.' | '_' | '-' | ':'))
    }
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;

    #[test]
    fn test_vitest_history_keeps_only_recent_reports() {
        let mut history = TestResultHistory::default();
        assert!(history.is_empty());
        for id in 0..TestResultHistory::LIMIT + 2 {
            history.push(TestResults {
                origin: SpawnInTerminal {
                    label: id.to_string(),
                    ..Default::default()
                },
                tests: Vec::new().into(),
                source_revisions: None,
                source_worktrees: Arc::default(),
            });
        }
        let reports = history.snapshot();
        assert_eq!(reports.len(), TestResultHistory::LIMIT);
        assert_eq!(
            reports.first().unwrap().description(),
            (TestResultHistory::LIMIT + 1).to_string()
        );
        assert_eq!(reports.last().unwrap().description(), "2");
    }

    #[test]
    fn test_vitest_failed_results_keep_paths_projects_and_positions() {
        let test_dir = tempfile::tempdir().unwrap();
        let root = test_dir.path().join("linked checkout");
        fs::create_dir_all(root.join("node_modules/vitest")).unwrap();
        fs::write(
            root.join("node_modules/vitest/package.json"),
            r#"{"version":"3.2.4"}"#,
        )
        .unwrap();
        let task = SpawnInTerminal {
            id: TaskId("vitest".to_owned()),
            command: Some("npm".into()),
            args: ["exec", "--", "vitest", "run"].map(str::to_owned).into(),
            cwd: Some(root.clone()),
            ..SpawnInTerminal::default()
        };
        assert!(PendingTestResults::is_vitest_run(&task));
        let (instrumented, pending) = PendingTestResults::prepare(&task).unwrap().unwrap();
        assert_eq!(instrumented.command.as_deref(), Some("node"));
        assert_eq!(instrumented.args[1], "--jzedi-initial-run");

        let path = root.join("core app/cart.test.ts");
        let fixture = TestCaseResult {
            path: path.clone(),
            project: "node".into(),
            root,
            pool: Some("forks".into()),
            name: "outer > same test name".into(),
            hierarchy: Some(TestHierarchy {
                name: "same test name".into(),
                suites: vec![TestSuite {
                    id: "outer-id".into(),
                    name: "outer".into(),
                }],
            }),
            outcome: TestOutcome::Failed,
            line: Some(12),
            column: Some(5),
            failure_message: None,
            duration_ms: None,
            failure_line: Some(18),
            failure_column: Some(9),
            unambiguous: true,
        };
        let mut browser = fixture.clone();
        browser.project = "browser".into();
        browser.line = Some(21);
        let mut passed = fixture.clone();
        passed.outcome = TestOutcome::Passed;
        passed.name = "outer > passes [a]+ > b".into();
        passed.line = Some(25);
        passed.hierarchy.as_mut().unwrap().name = "passes [a]+ > b".into();
        let mut skipped = fixture.clone();
        skipped.outcome = TestOutcome::Skipped;
        skipped.pool = None;
        skipped.hierarchy = None;
        let mut tests = serde_json::json!([fixture, browser, passed, skipped]);
        tests[0]["duration_ms"] = 17.into();
        tests[2]["duration_ms"] = 1300.into();
        tests[3]["duration_ms"] = 0.into();
        fs::write(
            pending.report_path().unwrap(),
            serde_json::to_vec(&serde_json::json!({
                "session": pending.report_session(),
                "tests": tests,
            }))
            .unwrap(),
        )
        .unwrap();
        let results = pending.read_results().unwrap();
        assert!(results.can_rerun());
        assert_eq!(results.tests.len(), 4);
        assert_eq!(results.failed_tests().count(), 2);
        assert_eq!(results.tests[0].path, path);
        assert_eq!(results.tests[0].column, Some(5));
        assert_eq!(results.tests[0].duration_label().as_deref(), Some("17 ms"));
        assert_eq!(results.tests[1].duration_label(), None);
        assert_eq!(results.tests[2].duration_label().as_deref(), Some("1.3 s"));
        assert_eq!(results.tests[3].duration_label(), None);
        assert_eq!(results.tests[0].navigation_position(), (Some(18), Some(9)));
        assert!(results.tests[3].hierarchy.is_none());
        let debug = results.debug_scenario(0).unwrap().unwrap();
        assert_eq!(debug.config["cwd"], serde_json::json!(task.cwd));
        assert_eq!(debug.config["env"], serde_json::json!(task.env));
        assert_eq!(debug.config["runtimeArgs"][0], "--eval");
        assert_eq!(debug.config["pauseForSourceMap"], true);
        assert_eq!(debug.config["stopOnEntry"], false);
        let encoded = debug.config["runtimeArgs"][1]
            .as_str()
            .unwrap()
            .strip_prefix("import('data:text/javascript;base64,")
            .unwrap()
            .strip_suffix("')")
            .unwrap();
        let script = String::from_utf8(STANDARD.decode(encoded).unwrap()).unwrap();
        assert!(script.ends_with("\n//# sourceURL=jzedi-vitest-rerun.mjs\n"));
        let selection = script
            .lines()
            .next()
            .unwrap()
            .strip_prefix("const debugTestSelection = ")
            .unwrap()
            .strip_suffix(';')
            .unwrap();
        let selected: Vec<TestCaseResult> = serde_json::from_str(selection).unwrap();
        assert_eq!(selected.len(), 1);
        assert_eq!(selected[0].project, "node");
        assert_eq!(selected[0].line, Some(12));
        assert_eq!(selected[0].duration_ms, None);
        assert_eq!(selected[0].hierarchy, results.tests[0].hierarchy);
        assert_eq!(selected[0].name, "outer > same test name");
        assert!(results.debug_scenario(3).unwrap().is_none());
        assert!(!results.can_run_suite(&[0, 3]));
        let (_, mut suite_pending) = results
            .clone()
            .prepare_run(TestRun::Suite {
                name: "outer".into(),
                tests: vec![0, 2],
            })
            .unwrap();
        let suite_selection: Vec<TestCaseResult> = serde_json::from_slice(
            &fs::read(suite_pending.directory.path().join("selection.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(
            suite_selection
                .iter()
                .map(|test| test.line)
                .collect::<Vec<_>>(),
            [Some(12), Some(25)]
        );
        assert_eq!(suite_selection[1].name, "outer > passes [a]+ > b");
        let (suite_report, suite_run) = suite_pending.take_retry().unwrap();
        let (_, suite_retry) = suite_report.prepare_run(suite_run).unwrap();
        assert_eq!(
            fs::read(suite_retry.directory.path().join("selection.json")).unwrap(),
            fs::read(suite_pending.directory.path().join("selection.json")).unwrap(),
        );
        let (rerun, pending) = results.prepare_run(TestRun::Failures).unwrap();
        assert_eq!(rerun.cwd, task.cwd);
        assert_eq!(rerun.command.as_deref(), Some("node"));
        let selection: Vec<TestCaseResult> = serde_json::from_slice(
            &fs::read(pending.directory.path().join("selection.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(selection.len(), 2);
        assert_eq!(selection[0].project, "node");
        assert_eq!(selection[0].duration_ms, None);
        assert_eq!(selection[0].hierarchy, selected[0].hierarchy);
        assert_eq!(selection[1].project, "browser");
        assert_eq!(selection[1].line, Some(21));
        assert_ne!(rerun.id, task.id);
        let mut pending = pending;
        let (report, run) = pending
            .take_retry()
            .expect("targeted runs retain their selection");
        let (retried, retry_pending) = report.prepare_run(run).unwrap();
        assert_ne!(retried.id, rerun.id);
        assert!(retried.show_rerun);
        assert_eq!(retried.cwd, rerun.cwd);
        assert_eq!(
            fs::read(retry_pending.directory.path().join("selection.json")).unwrap(),
            fs::read(pending.directory.path().join("selection.json")).unwrap(),
        );
    }

    #[test]
    fn test_vitest_task_and_debug_use_the_same_tsx_failure_in_each_worktree() {
        use serde_json::{Value, json};
        use task::Shell;

        let fixture = tempfile::tempdir().unwrap();
        let mut initial_reports = Vec::new();
        let mut rerun_reports = Vec::new();

        for checkout in ["checkout A", "checkout B"] {
            let root = fixture.path().join(checkout).join("repo");
            let path = root.join("same path.test.tsx");
            fs::create_dir_all(root.join("node_modules/vitest")).unwrap();
            fs::write(
                root.join("node_modules/vitest/package.json"),
                r#"{"version":"3.2.4"}"#,
            )
            .unwrap();
            let shell = Shell::Program("/bin/sh".into());
            let file = shlex::try_quote(path.to_str().unwrap())
                .unwrap()
                .into_owned();
            let task = SpawnInTerminal {
                id: TaskId("vitest".into()),
                label: "Tests".into(),
                command: Some("npm".into()),
                args: ["exec", "--", "vitest", "run", "--no-file-parallelism"]
                    .map(str::to_owned)
                    .into_iter()
                    .chain([file])
                    .collect(),
                cwd: Some(root.clone()),
                env: [("QA_WORKTREE".into(), checkout.into())]
                    .into_iter()
                    .collect(),
                shell: shell.clone(),
                ..Default::default()
            };
            let (initial, pending) = PendingTestResults::prepare(&task).unwrap().unwrap();
            assert_eq!(initial.id, task.id);
            assert_eq!(initial.cwd, task.cwd);
            let report_path = pending.report_path().unwrap();
            initial_reports.push(report_path.clone());
            assert_eq!(initial.env[REPORT_ENV], report_path);
            assert_eq!(initial.env["QA_WORKTREE"], checkout);
            let spawn = crate::terminal_panel::prepare_task_for_spawn(&initial, &shell, false);
            assert_eq!(spawn.command.as_deref(), Some("/bin/sh"));
            assert_eq!(
                shlex::split(spawn.args.last().unwrap()).unwrap(),
                [
                    "node",
                    pending
                        .directory
                        .path()
                        .join("vitest_rerun.mjs")
                        .to_str()
                        .unwrap(),
                    "--jzedi-initial-run",
                    "--no-file-parallelism",
                    path.to_str().unwrap(),
                ]
                .map(str::to_owned)
            );

            let failure = json!({
                "path": path, "root": root, "project": "probe", "pool": "forks",
                "name": "worker breakpoint", "hierarchy": {"name": "worker breakpoint", "suites": []},
                "outcome": "failed", "line": 5, "column": 1,
                "failure_line": 9, "failure_column": 32, "unambiguous": true,
            });
            let mut control = failure.clone();
            control["name"] = json!("control");
            control["hierarchy"]["name"] = json!("control");
            control["outcome"] = json!("passed");
            control["line"] = json!(15);
            control["failure_line"] = Value::Null;
            control["failure_column"] = Value::Null;
            fs::write(
                report_path,
                json!({"session": pending.report_session(), "tests": [failure, control]})
                    .to_string(),
            )
            .unwrap();
            let results = pending.read_results().unwrap();
            assert_eq!(results.tests[0].navigation_position(), (Some(9), Some(32)));

            let debug = results.debug_scenario(0).unwrap().unwrap();
            assert_eq!(debug.adapter.as_ref(), "JavaScript");
            let evaluation = debug.config["runtimeArgs"][1].as_str().unwrap();
            assert_eq!(
                debug.config,
                json!({
                    "type": "pwa-node", "request": "launch", "runtimeExecutable": "node",
                    "runtimeArgs": ["--eval", evaluation], "cwd": root, "env": task.env,
                    "console": "integratedTerminal", "autoAttachChildProcesses": true,
                    "pauseForSourceMap": true, "stopOnEntry": false,
                })
            );
            let payload = evaluation
                .strip_prefix("import('data:text/javascript;base64,")
                .unwrap()
                .strip_suffix("')")
                .unwrap();
            let evaluated = String::from_utf8(STANDARD.decode(payload).unwrap()).unwrap();
            let (first_line, rest) = evaluated.split_once('\n').unwrap();
            let selection = first_line
                .strip_prefix("const debugTestSelection = ")
                .unwrap()
                .strip_suffix(';')
                .unwrap();
            assert_eq!(
                serde_json::from_str::<Value>(selection).unwrap(),
                json!([failure])
            );
            assert_eq!(
                rest,
                format!("{RERUNNER}\n//# sourceURL=jzedi-vitest-rerun.mjs\n")
            );

            let (rerun, pending) = results.prepare_run(TestRun::Failures).unwrap();
            assert_eq!(rerun.cwd, task.cwd);
            assert_eq!(rerun.env["QA_WORKTREE"], checkout);
            let rerun_report = pending.report_path().unwrap();
            assert_eq!(rerun.env[REPORT_ENV], rerun_report);
            rerun_reports.push(rerun_report);
            assert!(rerun.use_new_terminal && rerun.show_rerun);
            let spawn = crate::terminal_panel::prepare_task_for_spawn(&rerun, &shell, false);
            let args = shlex::split(spawn.args.last().unwrap()).unwrap();
            assert_eq!(
                args,
                [
                    "node",
                    pending
                        .directory
                        .path()
                        .join("vitest_rerun.mjs")
                        .to_str()
                        .unwrap(),
                    pending
                        .directory
                        .path()
                        .join("selection.json")
                        .to_str()
                        .unwrap(),
                ]
                .map(str::to_owned)
            );
            let selection: Value = serde_json::from_slice(&fs::read(&args[2]).unwrap()).unwrap();
            assert_eq!(selection, json!([failure]));
        }

        let paths = initial_reports
            .into_iter()
            .chain(rerun_reports)
            .collect::<std::collections::BTreeSet<_>>();
        assert_eq!(paths.len(), 4);
    }

    #[test]
    fn test_vitest_debug_labels_distinguish_worktrees_and_pools() {
        let build_report = |root: &Path, pool: &str| TestResults {
            origin: SpawnInTerminal {
                cwd: Some(root.into()),
                label: "Tests".into(),
                ..SpawnInTerminal::default()
            },
            tests: vec![TestCaseResult {
                path: root.join("core app/cart.test.ts"),
                root: root.into(),
                project: "node".into(),
                pool: Some(pool.into()),
                name: "outer > inner > checks a > b".into(),
                hierarchy: None,
                outcome: TestOutcome::Failed,
                line: Some(5),
                column: Some(1),
                failure_message: None,
                duration_ms: None,
                failure_line: Some(12),
                failure_column: None,
                unambiguous: true,
            }]
            .into(),
            source_revisions: None,
            source_worktrees: Arc::default(),
        };
        let first = build_report(Path::new("/fixtures/first/checkout"), "forks");
        let second = build_report(Path::new("/fixtures/second/checkout"), "forks");
        let threads = build_report(Path::new("/fixtures/first/checkout"), "threads");
        let label = |results: &TestResults| results.debug_scenario(0).unwrap().unwrap().label;
        assert_ne!(label(&first), label(&second));
        assert_ne!(label(&first), label(&threads));
        assert!(label(&first).contains("outer > inner > checks a > b"));
        assert!(label(&first).contains("core app/cart.test.ts:5"));
    }

    #[test]
    fn test_vitest_no_report_or_selectable_failures_does_not_rerun() {
        let task = SpawnInTerminal::default();
        assert!(!PendingTestResults::is_vitest_run(&task));
        assert!(
            PendingTestResults::new(task.clone())
                .unwrap()
                .read_results()
                .is_err()
        );
        let pending = PendingTestResults::new(task.clone()).unwrap();
        fs::write(
            pending.report_path().unwrap(),
            serde_json::to_vec(&serde_json::json!({
                "session": pending.report_session(), "tests": []
            }))
            .unwrap(),
        )
        .unwrap();
        assert!(!pending.read_results().unwrap().can_rerun());
        let results = TestResults {
            origin: task,
            tests: vec![TestCaseResult {
                path: "/checkout/cart.test.ts".into(),
                project: "unit".into(),
                root: "/checkout".into(),
                pool: Some("forks".into()),
                name: "same-line parameterized test".into(),
                hierarchy: None,
                outcome: TestOutcome::Failed,
                line: Some(8),
                column: Some(1),
                failure_message: None,
                duration_ms: None,
                failure_line: None,
                failure_column: None,
                unambiguous: false,
            }]
            .into(),
            source_revisions: None,
            source_worktrees: Arc::default(),
        };
        assert!(results.prepare_run(TestRun::Failures).is_err());
    }

    #[test]
    fn test_vitest_custom_reporters_and_paths_are_left_alone() {
        let task = SpawnInTerminal {
            command: Some("npm".into()),
            cwd: Some("/linked checkout".into()),
            ..Default::default()
        };
        for args in [
            vec!["exec", "--", "vitest", "run", "--reporter=json"],
            vec![
                "exec",
                "--",
                "vitest",
                "run",
                "--no-file-parallelism",
                "--reporter=json",
            ],
            vec![
                "exec",
                "--",
                "vitest",
                "run",
                "--no-file-parallelism",
                "--testNamePattern",
                "--reporter=json",
                "/test.ts",
            ],
            vec!["exec", "--", "./other/node_modules/.bin/vitest", "run"],
            vec![
                "exec",
                "--",
                "vitest",
                "run",
                "--no-file-parallelism",
                "/calc.ts;other-command",
            ],
        ] {
            let custom = SpawnInTerminal {
                args: args.into_iter().map(str::to_owned).collect(),
                ..task.clone()
            };
            assert!(!PendingTestResults::is_vitest_run(&custom));
            assert!(PendingTestResults::prepare(&custom).unwrap().is_none());
        }
        let generated = SpawnInTerminal {
            args: [
                "exec",
                "--",
                "vitest",
                "run",
                "--no-file-parallelism",
                "--testNamePattern",
                "\"cart totals\"",
                "\"/linked checkout/cart: totals.test.ts\"",
            ]
            .map(str::to_owned)
            .into(),
            ..task
        };
        assert!(PendingTestResults::is_vitest_run(&generated));
        assert!(is_absolute_file_argument("/linked/cart:totals.test.ts"));
    }

    #[test]
    fn test_vitest_report_from_previous_execution_is_ignored() {
        let original = PendingTestResults::new(SpawnInTerminal::default()).unwrap();
        let replacement = PendingTestResults::new(SpawnInTerminal::default()).unwrap();
        fs::write(
            replacement.report_path().unwrap(),
            serde_json::to_vec(&serde_json::json!({
                "session": original.report_session(), "tests": []
            }))
            .unwrap(),
        )
        .unwrap();
        assert!(replacement.read_results().is_err());
    }
}

fn quote_path(builder: &ShellBuilder, path: &Path) -> Result<String> {
    let path = path
        .to_str()
        .context("The Vitest helper path must be UTF-8")?;
    builder
        .kind()
        .try_quote(path)
        .map(|path| path.into_owned())
        .context("Could not quote the Vitest helper path for the task shell")
}

fn has_supported_vitest(cwd: &Path) -> bool {
    for ancestor in cwd.ancestors() {
        let path = ancestor.join("node_modules/vitest/package.json");
        let Ok(contents) = fs::read(path) else {
            continue;
        };
        let Ok(package) = serde_json::from_slice::<serde_json::Value>(&contents) else {
            return false;
        };
        return package
            .get("version")
            .and_then(serde_json::Value::as_str)
            .and_then(|version| semver::Version::parse(version).ok())
            .is_some_and(|version| {
                version.major == 3 && version.minor >= 2 && version.pre.is_empty()
            });
    }
    false
}
