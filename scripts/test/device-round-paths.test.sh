#!/usr/bin/env bash
# Fast regression tests for scripts/device-round.sh (run in CI):
# 1. resolve_suite_root finds KS-Suite/scripts/adb-devices.sh from a worktrees/<branch> directory.
# 2. select_started_logs / start_log_tail (device-round.sh's own functions) skip missing sibling logs
#    and terminate cleanly when killed — never hanging on a log for a leg that did not start.
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"

# 1. Syntax check both scripts
bash -n "$repo_root/scripts/device-round.sh"
bash -n "$repo_root/scripts/device-round/device-checks.sh"

# 2. Exercise resolve_suite_root from a synthetic worktrees/<app> layout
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

# 3. Exercise device-round.sh's OWN select_started_logs and start_log_tail functions
mkdir -p "$tmp/out"
: > "$tmp/out/phone.log"
selected="$(DEVICE_ROUND_LIB_ONLY=1 bash -c 'source "$1"; select_started_logs "$2" "$3"' _ "$tmp/worktrees/app/scripts/device-round.sh" "$tmp/out/tv.log" "$tmp/out/phone.log")"
if [ "$selected" != "$tmp/out/phone.log" ]; then
  echo "FAIL: select_started_logs returned '$selected', expected only '$tmp/out/phone.log'" >&2
  exit 1
fi
DEVICE_ROUND_LIB_ONLY=1 bash -c 'source "$1"; start_log_tail "$2"; [ -z "$TAIL_PID" ] || { echo "UNEXPECTED_PID:$TAIL_PID"; exit 1; }' _ "$tmp/worktrees/app/scripts/device-round.sh" "$tmp/out/missing.log"
DEVICE_ROUND_LIB_ONLY=1 bash -c '
  source "$1"
  start_log_tail "$2" "$3" >"$4"
  [ -n "$TAIL_PID" ] || { echo "NO_PID"; exit 1; }
  echo "hello-phone" >> "$3"
  for _ in $(seq 1 20); do
    grep -q "hello-phone" "$4" 2>/dev/null && break
    sleep 0.1
  done
  kill "$TAIL_PID" 2>/dev/null || true
  wait "$TAIL_PID" 2>/dev/null || true
' _ "$tmp/worktrees/app/scripts/device-round.sh" "$tmp/out/tv.log" "$tmp/out/phone.log" "$tmp/out/tail.out"
tail_out="$(cat "$tmp/out/tail.out")"
case "$tail_out" in
  *hello-phone*) ;;
  *) echo "FAIL: start_log_tail did not stream phone.log (got: '$tail_out')" >&2; exit 1;;
esac

echo "PASS: device-round-paths.test.sh"
