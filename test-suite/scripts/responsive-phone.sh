#!/usr/bin/env bash
# Permanent phone & tablet responsive UI matrix on canonical AVD ks-phone-36.
# Always resets wm size, wm density, font_scale, and user_rotation on exit.
# Never creates a new emulator and never touches the real living-room TV.
set -euo pipefail
AVD="ks-phone-36"
PKG="com.ks.streamflix.dev"
ACT="$PKG/com.ks.streamflix.android.MainActivity"
OUT="${RESPONSIVE_OUT:-$HOME/aiDevTest/griha-responsive/phone}"
mkdir -p "$OUT"
export ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools"
ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
EMU="$ANDROID_SDK_ROOT/emulator/emulator"
LOCK="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/ks-lock.sh"
APK="${PHONE_DEV_APK:-}"

[ -n "$APK" ] && [ -f "$APK" ] || { echo "responsive-phone: set PHONE_DEV_APK=/path/to/dev-android.apk" >&2; exit 2; }

SERIAL=""
STARTED_EMU=0
cleanup() {
  if [ -n "$SERIAL" ]; then
    "$ADB" -s "$SERIAL" shell wm size reset >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell wm density reset >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system user_rotation 0 >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
  fi
  if [ "$STARTED_EMU" -eq 1 ] && [ -n "$SERIAL" ]; then
    "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

run_matrix() {
  SERIAL="$("$ADB" devices | awk '$2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
  if [ -z "$SERIAL" ]; then
    "$EMU" -avd "$AVD" -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save >"$OUT/emu.log" 2>&1 &
    STARTED_EMU=1
    for _ in $(seq 1 90); do
      SERIAL="$("$ADB" devices | awk '$2=="device" && $1 ~ /^emulator-/ {print $1; exit}')"
      [ -n "$SERIAL" ] && [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
      sleep 2
    done
  fi
  [ -n "$SERIAL" ] || { echo "responsive-phone: emulator $AVD did not boot" >&2; exit 1; }
  "$ADB" -s "$SERIAL" install -r -g "$APK" >/dev/null
  "$ADB" -s "$SERIAL" shell settings put system accelerometer_rotation 0
  "$ADB" -s "$SERIAL" logcat -c

  # size  density  label
  local specs=(
    "720x1280 320 360x640dp"
    "720x1600 320 360x800dp"
    "1179x2556 480 393x852dp"
    "1236x2745 480 412x915dp"
    "1080x2424 420 pixel11"
    "1840x2944 340 lenovo-tab"
  )
  for entry in "${specs[@]}"; do
    read -r sz dpi label <<< "$entry"
    "$ADB" -s "$SERIAL" shell wm size "$sz"
    "$ADB" -s "$SERIAL" shell wm density "$dpi"
    for fs in 1.0 1.3; do
      "$ADB" -s "$SERIAL" shell settings put system font_scale "$fs"
      "$ADB" -s "$SERIAL" shell settings put system user_rotation 0
      "$ADB" -s "$SERIAL" shell am start -W -n "$ACT" >/dev/null
      sleep 2
      "$ADB" -s "$SERIAL" exec-out screencap -p > "$OUT/${label}-fs${fs}-port.png"
      "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/rm.xml >/dev/null 2>&1 || true
      "$ADB" -s "$SERIAL" pull -q /sdcard/rm.xml "$OUT/${label}-fs${fs}-port.xml" >/dev/null 2>&1 || true
    done
  done

  "$ADB" -s "$SERIAL" logcat -d -v time > "$OUT/logcat.txt"
  local crashes
  crashes="$(grep -A3 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -c "Process: $PKG" || true)"
  [ "$crashes" -eq 0 ] || { echo "responsive-phone: $crashes fatal exception(s) in $PKG" >&2; exit 1; }
  echo "responsive-phone: PASS (${#specs[@]} sizes x 2 font scales, shots in $OUT)"
}

"$LOCK" --device emulator --timeout 900 -- bash -c "$(declare -f run_matrix cleanup); AVD='$AVD' PKG='$PKG' ACT='$ACT' OUT='$OUT' ADB='$ADB' EMU='$EMU' APK='$APK' SERIAL='' STARTED_EMU=0; trap cleanup EXIT; run_matrix"
