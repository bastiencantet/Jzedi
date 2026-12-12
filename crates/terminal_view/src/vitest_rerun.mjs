import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import Reporter from './vitest_reporter.mjs';

const selection = JSON.parse(readFileSync(process.argv[2], 'utf8'));
if (!selection.length) throw new Error('No failed tests selected.');

const requireFromProject = createRequire(resolve('package.json'));
const version = requireFromProject('vitest/package.json').version;
const [major, minor] = version.split('.').map(Number);
if (major !== 3 || !(minor >= 2)) {
  throw new Error('The Vitest version changed since the failed run.');
}
const { createVitest } = await import(pathToFileURL(requireFromProject.resolve('vitest/node')).href);
const runner = await createVitest('test', {
  watch: false,
  includeTaskLocation: true,
  reporters: ['default', new Reporter()],
});
try {
  const available = await runner.globTestSpecifications();
  const groups = new Map();
  for (const failure of selection) {
    const candidates = available.filter(spec =>
      spec.moduleId === failure.path &&
      spec.project.name === failure.project &&
      spec.project.config.root === failure.root &&
      spec.pool === failure.pool
    );
    if (candidates.length !== 1 || !Number.isInteger(failure.line) || failure.line < 1) {
      throw new Error(`The test scope changed for ${failure.name}. Run its declaration again.`);
    }
    const spec = candidates[0];
    if (!groups.has(spec)) groups.set(spec, []);
    groups.get(spec).push(failure);
  }
  const specs = [...groups].map(([spec, failures]) =>
    spec.project.createSpecification(spec.moduleId, failures.map(failure => failure.line), spec.pool)
  );
  const collected = await runner.collectTests(specs);
  if (collected.unhandledErrors.length) throw new Error('Could not collect the selected tests.');
  for (const [spec, failures] of groups) {
    const module = collected.testModules.find(candidate => candidate.id === spec.taskId);
    if (!module || module.errors().length) throw new Error(`Could not collect ${spec.moduleId}.`);
    const tests = [...module.children.allTests()].filter(test => test.options.mode === 'run');
    if (tests.length !== failures.length) {
      throw new Error(`The selected lines now match a different set of tests in ${spec.moduleId}.`);
    }
    for (const failure of failures) {
      const matches = tests.filter(test => test.location?.line === failure.line);
      if (matches.length !== 1 || matches[0].fullName !== failure.name) {
        throw new Error(`The test location changed for ${failure.name}. Run its declaration again.`);
      }
    }
  }
  const result = await runner.runTestSpecifications(specs);
  if (result.unhandledErrors.length || result.testModules.some(module => !module.ok())) {
    process.exitCode = 1;
  }
} finally {
  await runner.close();
}
