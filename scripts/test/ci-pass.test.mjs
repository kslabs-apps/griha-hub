import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const workflowPath = path.resolve(here, "../../.github/workflows/ci.yml");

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
