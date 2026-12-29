#!/usr/bin/env bash
# Permanent phone & tablet responsive UI matrix on canonical AVD ks-phone-36.
# Explicitly targets ks-phone-36 via ANDROID_SERIAL (never picks an arbitrary running emulator),
# validates every UI dump with check-dump.py (hard-failing landscape if width <= height),
# uninstalls the DEV APK, and resets wm size/density/font_scale/rotation/locale on EXIT.
# Never creates a new emulator and never touches the real living-room TV (192.168.1.7).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
AVD="ks-phone-36"
PKG="com.ks.streamflix.dev"
ACT="$PKG/com.ks.streamflix.android.MainActivity"
OUT="${RESPONSIVE_OUT:-$HOME/aiDevTest/griha-responsive/phone}"
CHECK_DUMP="$ROOT/test-suite/scripts/check-dump.py"
mkdir -p "$OUT"
export ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools"
ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
EMU="$ANDROID_SDK_ROOT/emulator/emulator"
LOCK="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/ks-lock.sh"
EMULATORS_SH="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/emulators.sh"
APK="${PHONE_DEV_APK:-}"

[ -n "$APK" ] && [ -f "$APK" ] || { echo "responsive-phone: set PHONE_DEV_APK=/path/to/dev-android.apk" >&2; exit 2; }

find_avd_serial() {
  local want="$1" s name
  for s in $("$ADB" devices | awk '$2=="device" && $1 ~ /^emulator-/ {print $1}'); do
    name="$("$ADB" -s "$s" emu avd name 2>/dev/null | head -n 1 | tr -d '\r' || true)"
    if [ "$name" = "$want" ]; then
      printf '%s\n' "$s"
      return 0
    fi
  done
  return 1
}

read_png_dims() {
  python3 -I - "$1" <<'P'
import struct, sys
with open(sys.argv[1], "rb") as f:
    sig = f.read(8)
    if sig != b"\x89PNG\r\n\x1a\n":
        raise SystemExit("not a PNG")
    f.read(8)
    w, h = struct.unpack(">II", f.read(8))
print(f"{w} {h}")
P
}

SERIAL=""
STARTED_EMU=0
cleanup() {
  if [ -n "$SERIAL" ]; then
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$PKG" --locales "" >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell wm size reset >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell wm density reset >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell wm user-rotation free >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system user_rotation 0 >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell settings put system accelerometer_rotation 1 >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" uninstall "$PKG" >/dev/null 2>&1 || true
  fi
  if [ "$STARTED_EMU" -eq 1 ] && [ -n "$SERIAL" ]; then
    "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

run_matrix() {
  SERIAL="$(find_avd_serial "$AVD" || true)"
  if [ -z "$SERIAL" ]; then
    if [ -x "$EMULATORS_SH" ]; then
      "$EMULATORS_SH" start "$AVD" >/dev/null 2>&1 || true
    fi
    SERIAL="$(find_avd_serial "$AVD" || true)"
    if [ -z "$SERIAL" ]; then
      "$EMU" -avd "$AVD" -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save >"$OUT/emu.log" 2>&1 &
      STARTED_EMU=1
    fi
    for _ in $(seq 1 90); do
      SERIAL="$(find_avd_serial "$AVD" || true)"
      [ -n "$SERIAL" ] && [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
      sleep 2
    done
  fi
  [ -n "$SERIAL" ] || { echo "responsive-phone: AVD $AVD did not boot" >&2; exit 1; }
  export ANDROID_SERIAL="$SERIAL"
  "$ADB" -s "$SERIAL" install -r -g "$APK" >/dev/null
  "$ADB" -s "$SERIAL" shell settings put system accelerometer_rotation 0
  "$ADB" -s "$SERIAL" logcat -c

  # size  density  label  check_landscape
  local specs=(
    "720x1280 320 360x640dp 0"
    "720x1600 320 360x800dp 1"
    "1179x2556 480 393x852dp 0"
    "1236x2745 480 412x915dp 0"
    "1080x2424 420 pixel11 1"
    "1840x2944 340 lenovo-tab 1"
  )
  local fails=0
  for entry in "${specs[@]}"; do
    read -r sz dpi label do_land <<< "$entry"
    "$ADB" -s "$SERIAL" shell wm size "$sz"
    "$ADB" -s "$SERIAL" shell wm density "$dpi"
    for lang in en hi; do
      "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$PKG" --locales "$lang" >/dev/null 2>&1 || true
      for fs in 1.0 1.3; do
        "$ADB" -s "$SERIAL" shell settings put system font_scale "$fs"
        "$ADB" -s "$SERIAL" shell wm user-rotation lock 0 >/dev/null 2>&1 || true
        "$ADB" -s "$SERIAL" shell settings put system user_rotation 0
        "$ADB" -s "$SERIAL" shell am start -W -n "$ACT" >/dev/null
        sleep 2
        local png="$OUT/${label}-${lang}-fs${fs}-port.png"
        local xml="$OUT/${label}-${lang}-fs${fs}-port.xml"
        "$ADB" -s "$SERIAL" exec-out screencap -p > "$png"
        "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/rm.xml >/dev/null 2>&1 || true
        "$ADB" -s "$SERIAL" pull -q /sdcard/rm.xml "$xml" >/dev/null 2>&1 || true
        read -r pw ph <<< "$(read_png_dims "$png")"
        python3 "$CHECK_DUMP" "$xml" "$pw" "$ph" "$dpi" || fails=$((fails + 1))
      done
    done
    if [ "$do_land" = "1" ]; then
      "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$PKG" --locales en >/dev/null 2>&1 || true
      "$ADB" -s "$SERIAL" shell settings put system font_scale 1.0
      "$ADB" -s "$SERIAL" shell wm user-rotation lock 1 >/dev/null 2>&1 || true
      "$ADB" -s "$SERIAL" shell settings put system user_rotation 1
      "$ADB" -s "$SERIAL" shell am start -W -n "$ACT" >/dev/null
      sleep 2
      local lpng="$OUT/${label}-en-fs1.0-land.png"
      local lxml="$OUT/${label}-en-fs1.0-land.xml"
      "$ADB" -s "$SERIAL" exec-out screencap -p > "$lpng"
      "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/rm.xml >/dev/null 2>&1 || true
      "$ADB" -s "$SERIAL" pull -q /sdcard/rm.xml "$lxml" >/dev/null 2>&1 || true
      read -r lw lh <<< "$(read_png_dims "$lpng")"
      python3 "$CHECK_DUMP" "$lxml" "$lw" "$lh" "$dpi" --expect-landscape || fails=$((fails + 1))
    fi
  done

  "$ADB" -s "$SERIAL" logcat -d -v time > "$OUT/logcat.txt"
  local crashes
  crashes="$(grep -A3 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -c "Process: $PKG" || true)"
  [ "$crashes" -eq 0 ] || { echo "responsive-phone: $crashes fatal exception(s) in $PKG" >&2; exit 1; }
  [ "$fails" -eq 0 ] || { echo "responsive-phone: $fails layout check failure(s)" >&2; exit 1; }
  echo "responsive-phone: PASS (${#specs[@]} sizes, EN+HI, fs 1.0+1.3, landscape verified; shots in $OUT)"
}

"$LOCK" --device emulator --timeout 900 -- bash -c "$(declare -f find_avd_serial read_png_dims run_matrix cleanup); AVD='$AVD' PKG='$PKG' ACT='$ACT' OUT='$OUT' CHECK_DUMP='$CHECK_DUMP' ADB='$ADB' EMU='$EMU' EMULATORS_SH='$EMULATORS_SH' APK='$APK' SERIAL='' STARTED_EMU=0; trap cleanup EXIT; run_matrix"
