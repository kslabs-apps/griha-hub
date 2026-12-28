#!/usr/bin/env bash
# Permanent Google TV 43"+ responsive check on canonical AVD lumio-9-55in-tv14.
# Never creates a new emulator and never touches the real living-room TV (192.168.1.7).
set -euo pipefail
AVD="lumio-9-55in-tv14"
PKG="com.ks.streamflix.dev"
ACT="$PKG/com.ks.streamflix.android.MainActivity"
OUT="${RESPONSIVE_OUT:-$HOME/aiDevTest/griha-responsive/tv}"
mkdir -p "$OUT"
export ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools"
ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
EMU="$ANDROID_SDK_ROOT/emulator/emulator"
LOCK="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/ks-lock.sh"
APK="${TV_DEV_APK:-}"

[ -n "$APK" ] && [ -f "$APK" ] || { echo "responsive-tv: set TV_DEV_APK=/path/to/dev-google-tv.apk" >&2; exit 2; }

run_tv() {
  local SERIAL STARTED_EMU=0
  cleanup() {
    if [ "$STARTED_EMU" -eq 1 ] && [ -n "${SERIAL:-}" ]; then
      "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
    fi
  }
  trap cleanup EXIT
  SERIAL="$("$ADB" devices | awk '$2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
  if [ -z "$SERIAL" ]; then
    "$EMU" -avd "$AVD" -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save >"$OUT/emu.log" 2>&1 &
    STARTED_EMU=1
    for _ in $(seq 1 120); do
      SERIAL="$("$ADB" devices | awk '$2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
      [ -n "$SERIAL" ] && [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
      sleep 2
    done
  fi
  [ -n "$SERIAL" ] || { echo "responsive-tv: emulator $AVD did not boot" >&2; exit 1; }
  "$ADB" -s "$SERIAL" install -r -g "$APK" >/dev/null
  "$ADB" -s "$SERIAL" logcat -c
  "$ADB" -s "$SERIAL" shell am start -W -n "$ACT" >/dev/null
  sleep 3
  "$ADB" -s "$SERIAL" exec-out screencap -p > "$OUT/tv-launch.png"
  "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/rmtv.xml >/dev/null 2>&1 || true
  "$ADB" -s "$SERIAL" pull -q /sdcard/rmtv.xml "$OUT/tv-launch.xml" >/dev/null 2>&1 || true
  "$ADB" -s "$SERIAL" logcat -d -v time > "$OUT/logcat.txt"
  local crashes
  crashes="$(grep -A3 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -c "Process: $PKG" || true)"
  [ "$crashes" -eq 0 ] || { echo "responsive-tv: $crashes fatal exception(s) in $PKG" >&2; exit 1; }
  echo "responsive-tv: PASS (shots in $OUT)"
}

"$LOCK" --device emulator --timeout 900 -- bash -c "$(declare -f run_tv); AVD='$AVD' PKG='$PKG' ACT='$ACT' OUT='$OUT' ADB='$ADB' EMU='$EMU' APK='$APK'; run_tv"
