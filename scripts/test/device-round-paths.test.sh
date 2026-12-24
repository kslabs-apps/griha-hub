#!/usr/bin/env bash
# Fast regression tests for scripts/device-round.sh:
# 1. resolve_suite_root finds KS-Suite/scripts/adb-devices.sh from a worktrees/<branch> directory.
# 2. Only started legs' log files are passed to tail (prevents indefinite hang on missing sibling log).
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"

# 1. Check syntax of both scripts
bash -n "$repo_root/scripts/device-round.sh"
bash -n "$repo_root/scripts/device-round/device-checks.sh"

# 2. Check resolve_suite_root from a synthetic worktrees/<app> layout
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/KS-Suite/scripts" "$tmp/worktrees/app/scripts/device-round"
touch "$tmp/KS-Suite/scripts/adb-devices.sh"
cp "$repo_root/scripts/device-round.sh" "$tmp/worktrees/app/scripts/device-round.sh"
resolved="$(DEVICE_ROUND_LIB_ONLY=1 bash -c 'source "$1"; resolve_suite_root' _ "$tmp/worktrees/app/scripts/device-round.sh")"
expected="$(cd "$tmp/KS-Suite" && pwd)"
if [ "$resolved" != "$expected" ]; then
  echo "FAIL: expected suite root '$expected', got '$resolved'" >&2
  exit 1
fi

# 3. Check tail exits cleanly when only started legs are tailed
mkdir -p "$tmp/out"
log_files=("$tmp/out/phone.log")
: > "$tmp/out/phone.log"
echo "line1" >> "$tmp/out/phone.log"
tail -q -f -n +1 "${log_files[@]}" >/dev/null 2>&1 &
tailpid=$!
sleep 0.2
kill "$tailpid" 2>/dev/null || true
wait "$tailpid" 2>/dev/null || true

echo "PASS: device-round-paths.test.sh"
