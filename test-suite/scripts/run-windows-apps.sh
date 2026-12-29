#!/usr/bin/env bash
# The Windows part of the device round: scripts/windows/sf-checks.ps1 on the Windows computer behind `ssh win-test`.
# KS_WIN_DIST: the folder dist-<commit> that `release-build.mjs build --platform windows --variant dev` left. It must
# belong to the commit under test, and its files must match their SHA256SUMS: another build proves nothing.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SUITE="${KS_SUITE_DIR:-$ROOT/../../KS-Suite}"
HOST="${KS_WIN_HOST:-win-test}"
DIST="${KS_WIN_DIST:?the dist-<commit> folder of the Windows DEV build}"
HEAD="$(git -C "$ROOT" rev-parse HEAD)"
case "$(basename "$DIST")" in "dist-${HEAD:0:12}") ;; *) echo "FAIL: $(basename "$DIST") is not a build of ${HEAD:0:12}"; exit 1;; esac
(cd "$DIST" && shasum -a 256 -c "$(dirname "$DIST")/meta-${HEAD:0:12}/SHA256SUMS")
SERVER="$(ls "$DIST"/ks-streamflix-dev-*-server-windows-x64.msi)"
CLIENT="$(ls "$DIST"/ks-streamflix-dev-*-windows-x64.msi | grep -v -- '-server-')"
VERSION="$(basename "$SERVER" | sed -E 's/^ks-streamflix-dev-([0-9.]+)-server-.*/\1/')"
DIR="ks-windows-test/griha-round"
ssh "$HOST" "powershell -NoProfile -Command \"New-Item -ItemType Directory -Force C:/$DIR | Out-Null\""
scp -q -r "$SERVER" "$CLIENT" "$ROOT/dev-seed.json" "$ROOT/dev-seed" "$HOST:C:/$DIR/"
W="C:\\ks-windows-test\\griha-round"
exec node "$SUITE/scripts/win-test.mjs" run-ui-task "$ROOT/scripts/windows/sf-checks.ps1" "$W\\status.txt" 900 highest -- \
  -ServerMsi "$W\\$(basename "$SERVER")" -ClientMsi "$W\\$(basename "$CLIENT")" -Seed "$W\\dev-seed.json" -Work "$W" -ExpectVersion "$VERSION"
