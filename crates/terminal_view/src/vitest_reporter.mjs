import { writeFileSync } from 'node:fs';
import { basename, dirname } from 'node:path';

export default class JzediVitestReporter {
  onTestRunStart(specifications) {
    this.specifications = specifications;
  }

  onTestRunEnd(modules, _errors, reason) {
    if (reason === 'interrupted') return;

    const failures = [];
    for (const module of modules) {
      const specs = (this.specifications ?? []).filter(spec => spec.taskId === module.id);
      const tests = [...module.children.allTests()];
      for (const test of tests) {
        const result = test.result();
        if (result.state !== 'failed') continue;
        const { line, column } = test.location ?? {};
        const frame = (result.errors ?? []).flatMap(error => error.stacks ?? []).find(frame =>
          frame.file === module.moduleId && Number.isInteger(frame.line) && frame.line > 0
        );
        failures.push({
          path: module.moduleId,
          project: module.project.name,
          root: module.project.config.root,
          pool: specs.length === 1 ? specs[0].pool : null,
          name: test.fullName,
          line, column,
          failure_line: frame?.line,
          failure_column: frame?.column,
          // A line filter cannot select one expansion of a parameterized test.
          unambiguous: !!line && tests.filter(candidate => candidate.location?.line === line).length === 1,
        });
      }
    }

    const reportPath = process.env.JZEDI_VITEST_REPORT;
    if (reportPath) {
      const session = basename(dirname(reportPath));
      writeFileSync(reportPath, JSON.stringify({ session, failures }));
    }
  }
}
