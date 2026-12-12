import { writeFileSync } from 'node:fs';
import { basename, dirname, isAbsolute } from 'node:path';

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
    for (const module of modules) {
      if (!isAbsolute(module.moduleId)) continue;
      const specs = (this.specifications ?? []).filter(spec => spec.taskId === module.id);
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
        const frame = result.state === 'failed'
          ? this.failureFrame(result.errors, module.moduleId)
          : undefined;
        results.push({
          path: module.moduleId,
          project: module.project.name,
          root: module.project.config.root,
          pool: specs.length === 1 ? specs[0].pool : null,
          name: test.fullName,
          hierarchy: typeof test.name === 'string' ? testHierarchy(test) : undefined,
          outcome: result.state,
          line, column,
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
      writeFileSync(reportPath, JSON.stringify({ session, tests: results }));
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
