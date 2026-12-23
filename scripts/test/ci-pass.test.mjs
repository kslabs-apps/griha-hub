import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const workflowPath = path.resolve(here, "../../.github/workflows/ci.yml");
const settingsPath = path.resolve(here, "../../settings.gradle.kts");

function extractCiPassScript() {
  const raw = fs.readFileSync(workflowPath, "utf8");
  const begin = "# ci-pass script: begin";
  const end = "# ci-pass script: end";
  const startIdx = raw.indexOf(begin);
  const endIdx = raw.indexOf(end);
  assert.notEqual(startIdx, -1, "Missing '# ci-pass script: begin' marker in ci.yml");
  assert.notEqual(endIdx, -1, "Missing '# ci-pass script: end' marker in ci.yml");
  assert.ok(endIdx > startIdx, "End marker must follow begin marker");
  const block = raw.slice(startIdx + begin.length, endIdx);
  // Strip the 10-space YAML indentation from the run: | block.
  return block
    .split(/\r?\n/)
    .map((line) => line.replace(/^ {10}/, ""))
    .join("\n")
    .trim();
}

const script = extractCiPassScript();

function runCiPass(env) {
  return spawnSync("bash", ["-c", script], {
    env: {
      PATH: process.env.PATH,
      EVENT_NAME: "pull_request",
      RES_LINUX_TESTS: "success",
      RES_LINUX_LINT_APKS: "success",
      RES_WINDOWS: "success",
      RES_WINDOWS_DEV_MSI: "success",
      RES_MACOS: "skipped",
      ...env,
    },
    encoding: "utf8",
  });
}

test("all required jobs success + macos skipped on pull_request exits 0", () => {
  const res = runCiPass({ EVENT_NAME: "pull_request", RES_MACOS: "skipped" });
  assert.equal(res.status, 0, res.stderr);
});

test("all required jobs success + macos success on workflow_dispatch exits 0", () => {
  const res = runCiPass({ EVENT_NAME: "workflow_dispatch", RES_MACOS: "success" });
  assert.equal(res.status, 0, res.stderr);
});

for (const key of [
  "RES_LINUX_TESTS",
  "RES_LINUX_LINT_APKS",
  "RES_WINDOWS",
  "RES_WINDOWS_DEV_MSI",
]) {
  for (const bad of ["failure", "cancelled", "skipped"]) {
    test(`${key}=${bad} exits 1`, () => {
      const res = runCiPass({ [key]: bad });
      assert.equal(res.status, 1);
    });
  }
}

for (const bad of ["failure", "cancelled"]) {
  test(`macos=${bad} on pull_request exits 1`, () => {
    const res = runCiPass({ EVENT_NAME: "pull_request", RES_MACOS: bad });
    assert.equal(res.status, 1);
  });
}

test("macos=skipped on workflow_dispatch exits 1", () => {
  const res = runCiPass({ EVENT_NAME: "workflow_dispatch", RES_MACOS: "skipped" });
  assert.equal(res.status, 1);
});

function extractJobSection(yaml, jobName) {
  const start = yaml.search(new RegExp(`^  ${jobName}:\\s*$`, "m"));
  assert.notEqual(start, -1, `Missing job '${jobName}' in ci.yml`);
  const rest = yaml.slice(start + 1);
  const next = rest.search(/^  [a-zA-Z0-9_-]+:\s*$/m);
  return next === -1 ? yaml.slice(start) : yaml.slice(start, start + 1 + next);
}

function parseGradlewTokens(jobSection, jobName) {
  const m = jobSection.match(/\.\/gradlew\b[\s\S]*?(?=\n\s*-\s|\n\s*[a-zA-Z0-9_-]+:|\s*$)/);
  assert.ok(m, `Missing ./gradlew command in job '${jobName}'`);
  const joined = m[0].replace(/\\\r?\n/g, " ");
  return joined.trim().split(/\s+/).slice(1);
}

function normalizeTask(task) {
  return task.replace(/^:+/, "");
}

function parseSettingsModules(settingsText) {
  const modules = [];
  for (const m of settingsText.matchAll(/include\(([^)]+)\)/g)) {
    for (const q of m[1].matchAll(/"(:[^"]+)"/g)) {
      modules.push(q[1]);
    }
  }
  return [...new Set(modules)];
}

function validateLinuxCheckCoverage(yaml, settingsText) {
  const modules = parseSettingsModules(settingsText);
  assert.ok(modules.length > 0, "Expected included modules in settings.gradle.kts");

  const testsTokens = parseGradlewTokens(extractJobSection(yaml, "linux-tests"), "linux-tests");
  const lintTokens = parseGradlewTokens(extractJobSection(yaml, "linux-lint-apks"), "linux-lint-apks");

  const excluded = new Set();
  const positional = [];
  for (let i = 0; i < testsTokens.length; i++) {
    const tok = testsTokens[i];
    if (tok === "-x") {
      assert.ok(i + 1 < testsTokens.length, "Dangling -x flag in linux-tests");
      excluded.add(normalizeTask(testsTokens[++i]));
    } else if (!tok.startsWith("-")) {
      positional.push(tok);
    }
  }

  assert.ok(
    positional.includes("check"),
    `linux-tests must run root 'check' instead of a hand-written module list (found: ${positional.join(", ")})`,
  );
  const handWrittenChecks = positional.filter((t) => t.endsWith(":check"));
  assert.equal(
    handWrittenChecks.length,
    0,
    `linux-tests must not use a hand-written module check list (found: ${handWrittenChecks.join(", ")})`,
  );

  const lintTasks = new Set(
    lintTokens.filter((t) => !t.startsWith("-")).map(normalizeTask),
  );
  const missing = [...excluded].filter((t) => !lintTasks.has(t));
  assert.equal(
    missing.length,
    0,
    `Tasks excluded from linux-tests must appear in linux-lint-apks; missing: ${missing.join(", ")}`,
  );

  for (const mod of modules) {
    const checkTask = normalizeTask(`${mod}:check`);
    if (excluded.has(checkTask)) {
      assert.ok(
        lintTasks.has(checkTask),
        `Excluded module check '${mod}:check' from settings.gradle.kts must appear in linux-lint-apks`,
      );
    }
  }
}

test("linux-tests runs root check and every -x exclusion appears in linux-lint-apks", () => {
  const yaml = fs.readFileSync(workflowPath, "utf8");
  const settingsText = fs.readFileSync(settingsPath, "utf8");
  validateLinuxCheckCoverage(yaml, settingsText);
});

test("validateLinuxCheckCoverage fails when an excluded task is missing from linux-lint-apks", () => {
  const yaml = fs.readFileSync(workflowPath, "utf8").replace(
    "-x :tv:google-tv:check \\",
    "-x :tv:google-tv:check \\\n            -x :shared:secrets:check \\",
  );
  const settingsText = fs.readFileSync(settingsPath, "utf8");
  assert.throws(
    () => validateLinuxCheckCoverage(yaml, settingsText),
    /missing:.*shared:secrets:check/,
  );
});

test("validateLinuxCheckCoverage fails when linux-tests uses a hand-written module list", () => {
  const yaml = fs.readFileSync(workflowPath, "utf8").replace(
    "./gradlew --no-daemon check \\",
    "./gradlew --no-daemon :shared:api:check \\",
  );
  const settingsText = fs.readFileSync(settingsPath, "utf8");
  assert.throws(
    () => validateLinuxCheckCoverage(yaml, settingsText),
    /must run root 'check'/,
  );
});
