import { writeFileSync } from 'node:fs';
import { basename, dirname, isAbsolute } from 'node:path';

// Keep optional diagnostics small and preserve the reader's existing 4 MiB limit.
const REPORT_LIMIT = 4 * 1024 * 1024;
const FAILURE_MESSAGE_LIMIT = 2048;
const FAILURE_MESSAGE_BUDGET = 32 * 1024;

export default class JzediVitestReporter {
  constructor(parseStacktrace) {
    this.parseStacktrace = parseStacktrace;
  }

  failureFrame(errors, moduleId) {
    for (const error of errors ?? []) {
      let frames = Array.isArray(error?.stacks) ? error.stacks : [];
      // Vitest 3 does not populate error.stacks for a normal CLI run.
      if (!frames.length && typeof error?.stack === 'string' && this.parseStacktrace) {
        frames = this.parseStacktrace(error.stack);
      }
      const local = frames.find(frame =>
        frame?.file === moduleId && Number.isInteger(frame.line) && frame.line > 0
      );
      if (local) return local;
    }
  }

  onTestRunStart(specifications) {
    this.specifications = specifications;
  }

  onTestRunEnd(modules, _errors, reason) {
    if (reason === 'interrupted') return;

    const results = [];
    let messageBudget = FAILURE_MESSAGE_BUDGET;
    for (const module of modules) {
      if (!isAbsolute(module.moduleId)) continue;
      const specs = (this.specifications ?? []).filter(spec => spec.taskId === module.id);
      // Vitest reports unselected siblings as skipped on line-scoped reruns.
      // Keep genuine skips on full runs and never hide unexpected executions.
      const lines = specs.length === 1 && specs[0].testLines?.length
        ? new Set(specs[0].testLines) : null;
      const tests = [...module.children.allTests()];
      const positions = new Map();
      for (const test of tests) {
        const line = test.location?.line;
        if (line) positions.set(line, (positions.get(line) ?? 0) + 1);
      }
      for (const test of tests) {
        const result = test.result();
        if (!['failed', 'passed', 'skipped'].includes(result.state)) continue;
        const { line, column } = test.location ?? {};
        if (lines && result.state === 'skipped' && !lines.has(line)) continue;
        const duration = result.state === 'skipped' ? undefined : test.diagnostic?.()?.duration;
        const durationMs = Number.isFinite(duration) && duration >= 0 && duration <= 0xffffffff
          ? Math.round(duration)
          : undefined;
        const frame = result.state === 'failed'
          ? this.failureFrame(result.errors, module.moduleId)
          : undefined;
        const failureMessage = result.state === 'failed' && messageBudget > 0
          ? result.errors?.find(error => typeof error?.message === 'string' && error.message.trim())
              ?.message
              .slice(0, Math.min(FAILURE_MESSAGE_LIMIT, messageBudget))
              .replace(/\u001b\[[0-?]*[ -/]*[@-~]/g, '')
              .replace(/[\uD800-\uDFFF]/gu, '\uFFFD')
          : undefined;
        if (failureMessage) messageBudget -= Buffer.byteLength(failureMessage);
        results.push({
          path: module.moduleId,
          project: module.project.name,
          root: module.project.config.root,
          pool: specs.length === 1 ? specs[0].pool : null,
          name: test.fullName,
          hierarchy: typeof test.name === 'string' ? testHierarchy(test) : undefined,
          outcome: result.state,
          line, column,
          failure_message: failureMessage || undefined,
          duration_ms: durationMs,
          failure_line: frame?.line,
          failure_column: Number.isInteger(frame?.column) && frame.column > 0 ? frame.column : undefined,
          // A line filter cannot select one expansion of a parameterized test.
          unambiguous: positions.get(line) === 1,
        });
      }
    }

    const reportPath = process.env.JZEDI_VITEST_REPORT;
    if (reportPath) {
      const session = basename(dirname(reportPath));
      let report = JSON.stringify({ session, tests: results });
      if (messageBudget !== FAILURE_MESSAGE_BUDGET && Buffer.byteLength(report) > REPORT_LIMIT) {
        for (const test of results) delete test.failure_message;
        report = JSON.stringify({ session, tests: results });
      }
      if (Buffer.byteLength(report) > REPORT_LIMIT) {
        for (const test of results) delete test.duration_ms;
        report = JSON.stringify({ session, tests: results });
      }
      writeFileSync(reportPath, report);
    }
  }
}

function testHierarchy(test) {
  const suites = [];
  for (let parent = test.parent; parent?.type === 'suite'; parent = parent.parent) {
    suites.push({ id: parent.id, name: parent.name });
  }
  return { name: test.name, suites: suites.reverse() };
}
