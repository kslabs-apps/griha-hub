import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const scriptPath = join(root, "scripts", "mac", "make-dmg.sh");

test("make-dmg.sh creates an LZMA (ULMO) image and verifies it", () => {
  const src = readFileSync(scriptPath, "utf8");
  assert.match(src, /hdiutil create [^\n]*-format ULMO\b/);
  assert.doesNotMatch(src, /hdiutil create [^\n]*-format UDZO\b/);
  assert.match(src, /hdiutil verify [^\n]*"\$DMG"/);
});

test("make-dmg.sh produces a verified ULMO dmg", { skip: process.platform !== "darwin" }, () => {
  const work = mkdtempSync(join(tmpdir(), "ks-ulmo-griha-"));
  try {
    const app = join(work, "Sample.app");
    mkdirSync(join(app, "Contents"), { recursive: true });
    writeFileSync(join(app, "Contents", "Info.plist"), "sample");
    const dmg = join(work, "sample.dmg");
    execFileSync("sh", [scriptPath, app, dmg]);
    const info = execFileSync("hdiutil", ["imageinfo", dmg], { encoding: "utf8" });
    assert.match(info, /^Format: ULMO$/m);
  } finally {
    rmSync(work, { recursive: true, force: true });
  }
});
