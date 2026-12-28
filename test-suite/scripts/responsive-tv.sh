#!/usr/bin/env bash
# Permanent Google TV 43"+ responsive check on canonical AVD lumio-9-55in-tv14.
# Explicitly targets lumio-9-55in-tv14 via ANDROID_SERIAL (never picks an arbitrary running emulator),
# validates the UI dump with check-dump.py --expect-landscape, uninstalls the DEV APK on EXIT.
# Never creates a new emulator and never touches the real living-room TV (192.168.1.7).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
AVD="lumio-9-55in-tv14"
PKG="com.ks.streamflix.dev"
ACT="$PKG/com.ks.streamflix.android.MainActivity"
OUT="${RESPONSIVE_OUT:-$HOME/aiDevTest/griha-responsive/tv}"
CHECK_DUMP="$ROOT/test-suite/scripts/check-dump.py"
mkdir -p "$OUT"
export ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools"
ADB="$ANDROID_SDK_ROOT/platform-tools/adb"
EMU="$ANDROID_SDK_ROOT/emulator/emulator"
LOCK="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/ks-lock.sh"
EMULATORS_SH="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/emulators.sh"
APK="${TV_DEV_APK:-}"

[ -n "$APK" ] && [ -f "$APK" ] || { echo "responsive-tv: set TV_DEV_APK=/path/to/dev-google-tv.apk" >&2; exit 2; }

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

run_tv() {
  local SERIAL STARTED_EMU=0
  cleanup() {
    if [ -n "${SERIAL:-}" ]; then
      "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$PKG" --locales "" >/dev/null 2>&1 || true
      "$ADB" -s "$SERIAL" uninstall "$PKG" >/dev/null 2>&1 || true
    fi
    if [ "$STARTED_EMU" -eq 1 ] && [ -n "${SERIAL:-}" ]; then
      "$ADB" -s "$SERIAL" emu kill >/dev/null 2>&1 || true
    fi
  }
  trap cleanup EXIT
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
    for _ in $(seq 1 120); do
      SERIAL="$(find_avd_serial "$AVD" || true)"
      [ -n "$SERIAL" ] && [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
      sleep 2
    done
  fi
  [ -n "$SERIAL" ] || { echo "responsive-tv: AVD $AVD did not boot" >&2; exit 1; }
  export ANDROID_SERIAL="$SERIAL"
  "$ADB" -s "$SERIAL" install -r -g "$APK" >/dev/null
  "$ADB" -s "$SERIAL" logcat -c
  local dpi
  dpi="$("$ADB" -s "$SERIAL" shell wm density | awk -F': ' 'END{print $2}' | tr -d '\r')"
  local fails=0
  for lang in en hi; do
    "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$PKG" --locales "$lang" >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell am start -W -n "$ACT" >/dev/null
    sleep 3
    local png="$OUT/tv-${lang}.png" xml="$OUT/tv-${lang}.xml"
    "$ADB" -s "$SERIAL" exec-out screencap -p > "$png"
    "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/rmtv.xml >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" pull -q /sdcard/rmtv.xml "$xml" >/dev/null 2>&1 || true
    read -r pw ph <<< "$(read_png_dims "$png")"
    python3 "$CHECK_DUMP" "$xml" "$pw" "$ph" "${dpi:-320}" --expect-landscape || fails=$((fails + 1))
  done
  "$ADB" -s "$SERIAL" logcat -d -v time > "$OUT/logcat.txt"
  local crashes
  crashes="$(grep -A3 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -c "Process: $PKG" || true)"
  [ "$crashes" -eq 0 ] || { echo "responsive-tv: $crashes fatal exception(s) in $PKG" >&2; exit 1; }
  [ "$fails" -eq 0 ] || { echo "responsive-tv: $fails layout check failure(s)" >&2; exit 1; }
  echo "responsive-tv: PASS (shots in $OUT)"
}

"$LOCK" --device emulator --timeout 900 -- bash -c "$(declare -f find_avd_serial read_png_dims run_tv); AVD='$AVD' PKG='$PKG' ACT='$ACT' OUT='$OUT' CHECK_DUMP='$CHECK_DUMP' ADB='$ADB' EMU='$EMU' EMULATORS_SH='$EMULATORS_SH' APK='$APK'; run_tv"
