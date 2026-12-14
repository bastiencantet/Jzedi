import { readFileSync, statSync } from 'node:fs';
import { createRequire } from 'node:module';
import { isAbsolute, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const debug = typeof debugTestSelection !== 'undefined';
const initialRun = !debug && process.argv[2] === '--jzedi-initial-run';
const selection = debug
  ? debugTestSelection
  : initialRun ? null : JSON.parse(readFileSync(process.argv[2], 'utf8'));
if (!initialRun && !selection.length) throw new Error('No tests selected.');

const requireFromProject = createRequire(resolve('package.json'));
const version = requireFromProject('vitest/package.json').version;
const [major, minor] = version.split('.').map(Number);
if (major !== 3 || !(minor >= 2)) {
  throw new Error('The Vitest version changed since the failed run.');
}
const vitestEntry = requireFromProject.resolve('vitest/node');
const { createVitest, parseCLI } = await import(pathToFileURL(vitestEntry).href);
const initialArgs = initialRun ? process.argv.slice(3) : [];
const { filter, options } = initialRun
  ? parseCLI(['vitest', 'run', ...initialArgs])
  : { filter: [], options: {} };
process.env.TEST = 'true';
process.env.VITEST = 'true';
process.env.NODE_ENV ??= 'test';
const runner = await createVitest('test', { ...options, watch: false, includeTaskLocation: true });
try {
  if (!debug) {
    const { default: Reporter } = await import('./vitest_reporter.mjs');
    // The reporter lives outside the worktree. Resolve the matching parser from
    // Vitest itself, including when a package manager does not hoist its dependencies.
    let parseStacktrace;
    try {
      const parser = createRequire(vitestEntry).resolve('@vitest/utils/source-map');
      ({ parseStacktrace } = await import(pathToFileURL(parser).href));
    } catch (error) {
      if (!['MODULE_NOT_FOUND', 'ERR_PACKAGE_PATH_NOT_EXPORTED'].includes(error.code)) throw error;
    }
    runner.reporters.push(new Reporter(parseStacktrace));
  }
  if (initialRun) {
    const file = initialArgs.at(-1);
    if (file && isAbsolute(file)) {
      if (!statSync(file, { throwIfNoEntry: false })?.isFile()) {
        throw new Error(`The selected Vitest file was not found: ${file}`);
      }
      // The generated file task passes an existing absolute file. Feeding it
      // back to Vitest's CLI parser can split a literal ":12" suffix or select
      // another module whose path merely contains this argument.
      const specs = (await runner.getRelevantTestSpecifications()).filter(spec => spec.moduleId === file);
      if (!specs.length) throw new Error(`The selected Vitest file was not found: ${file}`);
      await runner.init();
      await runSpecifications(runner, specs);
    } else {
      await runner.start(filter);
    }
  } else {
    await runSelection(runner, selection);
  }
} finally {
  await runner.close();
}

async function runSelection(runner, selection) {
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
  const sourceVersions = new Map(specs.map(spec => [spec.moduleId, sourceVersion(spec.moduleId)]));
  const collected = await runner.collectTests(specs);
  if (collected.unhandledErrors.length || collected.testModules.length !== specs.length) {
    throw new Error('Could not collect exactly the selected test modules.');
  }
  for (const [spec, failures] of groups) {
    const module = collected.testModules.find(candidate =>
      candidate.id === spec.taskId && candidate.moduleId === spec.moduleId &&
      candidate.project.name === spec.project.name && candidate.project.config.root === spec.project.config.root
    );
    if (!module || module.errors().length) throw new Error(`Could not collect ${spec.moduleId}.`);
    const tests = [...module.children.allTests()].filter(test => test.options.mode === 'run');
    if (tests.length !== failures.length) {
      throw new Error(`The selected lines now match a different set of tests in ${spec.moduleId}.`);
    }
    for (const failure of failures) {
      const matches = tests.filter(test => test.location?.line === failure.line);
      if (matches.length !== 1 || matches[0].fullName !== failure.name ||
          (Number.isInteger(failure.column) && failure.column > 0 &&
            matches[0].location?.column !== failure.column) ||
          !matchesHierarchy(matches[0], failure.hierarchy)) {
        throw new Error(`The test location changed for ${failure.name}. Run its declaration again.`);
      }
    }
  }
  await runner.init();
  for (const [path, version] of sourceVersions) {
    if (sourceVersion(path) !== version) {
      throw new Error(`The test file changed during collection: ${path}`);
    }
  }
  await runSpecifications(runner, specs);
}

async function runSpecifications(runner, specs) {
  const result = await runner.runTestSpecifications(specs);
  if (result.unhandledErrors.length || result.testModules.some(module => !module.ok())) {
    process.exitCode = 1;
  }
}

function matchesHierarchy(test, hierarchy) {
  if (hierarchy === undefined) return true;
  if (test.name !== hierarchy?.name || !Array.isArray(hierarchy?.suites)) return false;
  let parent = test.parent;
  // Suite IDs distinguish duplicate groups in a report. Vitest derives them
  // from collection order, which can change when an unrelated test is added.
  for (const suite of hierarchy.suites.slice().reverse()) {
    if (parent?.type !== 'suite' || parent.name !== suite.name) return false;
    parent = parent.parent;
  }
  return parent?.type === 'module';
}

function sourceVersion(path) {
  const { ino, size, mtimeNs, ctimeNs } = statSync(path, { bigint: true });
  return `${ino}:${size}:${mtimeNs}:${ctimeNs}`;
}
