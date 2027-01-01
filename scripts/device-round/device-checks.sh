#!/usr/bin/env bash
# One device's checks for the StreamFlix DEV device round (called by scripts/device-round.sh; one run per device, in parallel).
#   device-checks.sh tv|phone SERIAL OUTDIR
# Env from the caller: APK (the DEV apk for this device), PAIR_FILE (dev-test-server.json), LIBS (seeded library names), CRAWL_LIB (crawl-lib.sh),
#   SKIP_INSTALL=1 (keep the installed app), HAS_EPISODE=1 (~/Media/TV Shows has a playable episode), HAS_FORMAT_SAMPLES=1 (~/aiDevTest/format-samples complete),
#   ONLY=home,crawl,docs,pdf,play,highlight,rotation,hindi (a subset of the checks).
# Prints one line per check: "PASS|FAIL|SKIP  kind  name  detail  [screenshot]" and writes the same, tab separated, to OUTDIR/results.tsv.
# Rules kept: no key or tap unless com.ks.streamflix.dev is in front (guard_focus; the notification shade is waited out); the DEV app only;
# the device's stay-awake, rotation settings are put back at the end. Never enters a device PIN.
set -u
KIND="${1:?tv|phone}"; SERIAL="${2:?serial}"; OUT="${3:?outdir}"
ROUND="$(cd "$(dirname "$0")" && pwd)"; UI="$ROUND/ui.py"; OCR="${OCR_BIN:-}"
PKG=com.ks.streamflix.dev; ACTIVITY=$PKG/com.ks.streamflix.android.MainActivity
export ADB_SERIAL="$SERIAL" PKG ACTIVITY OUT LANG_CODE=en
LANG_DIR="$ROUND/../../shared/client/src/commonMain/lang"; UTIL_LANG="$ROUND/../../ks-utility/lang/common"
export LANG_EN="$LANG_DIR/en.json" LANG_HI="$LANG_DIR/hi.json"
export ALLOW="${ALLOW:+$ALLOW,}KS,Griha,Hub,StreamFlix,DEV,dev,viewer,kid,owner,Living,Room,Pixel,TV,Shows,PDF,DOCX,XLSX,CSV,MD,TXT,DOC,MP4,MKV,H264,HEVC,HDR,AC3,EAC3,AAC,HD,UHD,English,Page,Documents,Files,multipage,report,locked,secret,legacy,letter,contract,draft,budget,sheet,fruit,table,garden,plan,harvest,notes,Songs,Movies,Photos"
mkdir -p "$OUT"; rm -f "$OUT/.in-use"; RES="$OUT/results.tsv"; : > "$RES"
# shellcheck disable=SC1090
. "$CRAWL_LIB"      # A, rq, start_with_json, shot (screenshot + dump + analyze.py), PICKERS
PICKERS="$PICKERS com.google.android.permissioncontroller com.android.permissioncontroller"

rec() { # rec STATUS name detail [screenshot]
  printf '%s\t%s\t%s\t%s\t%s\n' "$1" "$KIND" "$2" "$3" "${4:-}" >> "$RES"
  local shot="${4:-}"; shot="${shot#"${OUT%/*}"/}"      # shown relative to the round's folder
  printf '%-5s %-6s %-22s %s%s\n' "$1" "$KIND" "$2" "$3" "${shot:+  [$shot]}"
}
snap() { A exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; printf '%s' "$OUT/$1.png"; }
D() { # one UI dump into $OUT/cur.xml, retried (uiautomator fails while the screen changes)
  local i
  for i in 1 2 3; do
    A exec-out uiautomator dump /dev/tty > "$OUT/cur.xml" 2>/dev/null
    python3 -I "$UI" "$OUT/cur.xml" screen >/dev/null 2>&1 && return 0
    sleep 1
  done
  A shell uiautomator dump /sdcard/dr.xml >/dev/null 2>&1; A pull -q /sdcard/dr.xml "$OUT/cur.xml" 2>/dev/null
  python3 -I "$UI" "$OUT/cur.xml" screen >/dev/null 2>&1
}
U() { python3 -I "$UI" "$OUT/cur.xml" "$@"; }
fg() { A shell 'dumpsys window | grep -m1 mCurrentFocus' 2>/dev/null | tr -d '\r'; }

# The focus guard of device-screen-crawl, made patient: waits out the notification shade, brings the app back once with `am start`
# (never a key), and returns 1 (sending nothing) when something else stays in front.
guard_focus() {
  local f i p tried=0
  for i in $(seq 1 14); do
    f="$(fg)"
    case "$f" in *"$PKG"*) return 0;; esac
    for p in $PICKERS; do case "$f" in *"$p"*) return 0;; esac; done
    # A drop-down's list (Settings) is the app's own popup window: the focus line names it "Pop-Up Window" without the package, so the app
    # must be the resumed activity (never another app's popup).
    case "$f" in *"Pop-Up Window"*) A shell 'dumpsys activity activities | grep -m1 -E "topResumedActivity|ResumedActivity"' 2>/dev/null | grep -q "$PKG" && return 0;; esac
    case "$f" in *NotificationShade*|*StatusBar*|*Volume*|*"=null"*|"") sleep 3; continue;; esac
    if [ "$tried" -eq 0 ]; then tried=1; A shell am start -n "$ACTIVITY" >/dev/null || return 1; sleep 3; continue; fi
    echo "guard: not the app in front, nothing sent: $f" >> "$OUT/guard.log"; return 1
  done
  echo "guard: gave up waiting for the app: $f" >> "$OUT/guard.log"; return 1
}
key() { guard_focus || return 1; A shell input keyevent "$1"; }
keys() { local k; for k in "$@"; do key "$k" || return 1; sleep 0.35; done; }
tapxy() { guard_focus || return 1; A shell input tap "$1" "$2"; }
swipe() { guard_focus || return 1; A shell input swipe "$@"; }
tapl() { # tapl "Label|Other label": tap the first node with that text or description (needs a fresh dump)
  local xy; D; xy="$(U xy "$1")" || return 1; tapxy $xy; sleep 0.7
}
waitfor() { local i; for ((i = 0; i < ${2:-12}; i += 2)); do D; U has "$1" && return 0; sleep 0.7; done; return 1; }
sz() { read -r W H <<< "$(U screen)"; }
scroll_fwd() {
  if [ "$KIND" = tv ]; then keys KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN
  else sz; swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 1100; fi; sleep 0.5
}
scroll_back() {
  if [ "$KIND" = tv ]; then keys KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP
  else sz; swipe $((W / 2)) $((H / 4)) $((W / 2)) $((H * 3 / 4)) 1100; fi; sleep 0.5
}
find_label_xy() { # find_label_xy "Label": skip the TV wall's selected-item bar/header so we tap the card, not the top bar
  local target="$1"
  python3 -I - "$OUT/cur.xml" "$KIND" "$target" <<'P'
import re, sys, xml.etree.ElementTree as ET

path, kind, target = sys.argv[1], sys.argv[2], sys.argv[3]
s = open(path, encoding="utf-8", errors="replace").read()
i, j = s.find("<?xml"), s.rfind("</hierarchy>")
if i < 0 or j < 0:
    sys.exit(1)
root = ET.fromstring(s[i:j + len("</hierarchy>")].split("?>", 1)[1])

B = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")
def box(n):
    m = B.match(n.get("bounds", ""))
    return tuple(map(int, m.groups())) if m else None

def labels(n):
    return [t.replace("\u200b", "").lstrip("← ").strip() for t in (n.get("text"), n.get("content-desc")) if t and t.strip()]

chip_labels = {"grid", "ग्रिड", "list", "लिस्ट"}
chips_bottom = 0
for n in root.iter("node"):
    if any(l.lower() in chip_labels for l in labels(n)):
        b = box(n)
        if b:
            chips_bottom = max(chips_bottom, b[3])

ws = [w.lower() for w in target.split("|")]
bar_bottom = 0
if kind == "tv" and chips_bottom > 0:
    for n in root.iter("node"):
        if n.get("clickable") == "true":
            continue
        b = box(n)
        if b and b[1] >= chips_bottom and b[1] <= chips_bottom + 60 and any("·" in l for l in labels(n)):
            bar_bottom = max(bar_bottom, b[3])
min_y = (bar_bottom + 4 if bar_bottom > 0 else chips_bottom + 40) if kind == "tv" and chips_bottom > 0 else 0

exact_below, sub_below, exact_any, sub_any = [], [], [], []
for n in root.iter("node"):
    b = box(n)
    if not b:
        continue
    ls = [l.lower() for l in labels(n)]
    if not ls:
        continue
    is_exact = any(l in ws for l in ls)
    is_sub = any(w in l for l in ls for w in ws)
    if is_exact:
        exact_any.append(b)
        if b[1] >= min_y:
            exact_below.append(b)
    elif is_sub:
        sub_any.append(b)
        if b[1] >= min_y:
            sub_below.append(b)

chosen = (exact_below or sub_below or (exact_any if min_y == 0 else []) or (sub_any if min_y == 0 else []))
if not chosen:
    sys.exit(1)
b = chosen[0]
print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
P
}
find_tap() { # find_tap "Label": look on screen, then scroll down, then back up, until the label is there; tap it
  local i xy
  for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
    D
    if U xy "$1" >/dev/null; then
      # On Home, a section's "See all" opens the library; otherwise prefer the node below the TV wall header/selected bar.
      xy="$(U rowxy "$1" "See all" 2>/dev/null || U rowxy "$1" "सभी देखें" 2>/dev/null || find_label_xy "$1" 2>/dev/null || U xy "$1")"
      tapxy $xy; sleep 0.8; return 0
    fi
    if [ "$i" -le 4 ]; then scroll_fwd; else scroll_back; fi
  done
  return 1
}
back_one() { # the app's own Back button when the screen has one, else the Back key
  local xy; D; xy="$(U xy "Back|वापस")" && U has "Back|वापस" && { tapxy $xy; sleep 0.7; return; }
  key KEYCODE_BACK; sleep 0.7
}
home_top() { # Home may be scrolled: Settings is at the top
  local i; for i in 1 2 3; do D; U has "Settings|सेटिंग्स" && return 0; if [ "$KIND" = tv ]; then keys KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP; else sz; swipe $((W / 2)) $((H / 4)) $((W / 2)) $((H * 3 / 4)) 1100; swipe $((W / 2)) $((H / 4)) $((W / 2)) $((H * 3 / 4)) 1100; fi; sleep 0.5; done; return 1; }
to_home() { # Home has no Back button (so Back is never sent there); TV library walls also omit the Back button, so leave them with Back key
  local i
  for i in 1 2 3 4 5 6; do
    D
    if ! grep -q "package=\"$PKG\"" "$OUT/cur.xml"; then guard_focus || return 1; sleep 2; continue; fi
    if U has "Cancel|रद्द करें"; then tapl "Cancel|रद्द करें"; sleep 1; continue; fi # a question left open by an earlier step
    if U has "Back|वापस"; then back_one; continue; fi
    if [ "$KIND" = tv ] && ! U has "Settings|सेटिंग्स" && U has "Grid|ग्रिड" && U has "List|लिस्ट"; then key KEYCODE_BACK; sleep 1.3; continue; fi
    home_top && return 0
  done
  return 1
}
hi() { python3 -I "$UI" tr "$LANG_EN,$UTIL_LANG/en.json" "$LANG_HI,$UTIL_LANG/hi.json" "$1"; }
tile_label() { case "$1" in Series) echo "TV Shows";; Documents) echo "Documents & Files";; *) echo "$1";; esac; }
has_lib() { case " $LIBS " in *" $1 "*) return 0;; esac; return 1; }
png_size() { stat -f%z "$1" 2>/dev/null || stat -c%s "$1"; }
mpos() { A shell dumpsys media_session 2>/dev/null | python3 -I -c '
import re, sys
t = sys.stdin.read()
m = re.search(re.escape(sys.argv[1]) + r".{0,4000}?state=PlaybackState \{state=(\d+), position=(\d+)", t, re.S)
print(m.group(1) + " " + m.group(2) if m else "none")' "$PKG"; }

# ---------------------------------------------------------------- setup
SAVE_STAY="$(A shell settings get global stay_on_while_plugged_in | tr -d '\r')"
SAVE_ROT="$(A shell settings get system user_rotation | tr -d '\r')"; SAVE_ACC="$(A shell settings get system accelerometer_rotation | tr -d '\r')"
restore() {
  A shell settings put system user_rotation "${SAVE_ROT:-0}" >/dev/null 2>&1; A shell settings put system accelerometer_rotation "${SAVE_ACC:-1}" >/dev/null 2>&1
  case "${SAVE_STAY:-0}" in 0|null|"") A shell svc power stayon false >/dev/null 2>&1;; *) A shell settings put global stay_on_while_plugged_in "$SAVE_STAY" >/dev/null 2>&1;; esac
}
trap restore EXIT
# The crawl library ends the round when somebody uses the device for something else.
trap 'rec FAIL in-use "stopped: somebody opened another app on the device"; exit 4' TERM

setup_app() {
  A shell input keyevent KEYCODE_WAKEUP; A shell svc power stayon true; A shell wm dismiss-keyguard >/dev/null 2>&1
  A shell settings put system accelerometer_rotation 0; A shell settings put system user_rotation 0
  if [ -z "${SKIP_INSTALL:-}" ]; then
    local out last; out="$(A install -r -g "$APK" 2>&1)"; last="$(printf '%s\n' "$out" | tail -n 1)"
    case "$out" in *Success*|*"Install command complete"*) ;; *) rec FAIL install "$last"; return 1;; esac
    rec PASS install "$(basename "$APK")"
  fi
  A shell pm clear $PKG >/dev/null 2>&1                     # fresh state: language, layout, pairing
  local perm; for perm in POST_NOTIFICATIONS NEARBY_WIFI_DEVICES ACCESS_LOCAL_NETWORK READ_MEDIA_VIDEO READ_MEDIA_IMAGES READ_MEDIA_AUDIO; do A shell pm grant $PKG "android.permission.$perm" >/dev/null 2>&1; done
  A logcat -c; A shell am force-stop $PKG; sleep 1
  local pair_src="$PAIR_FILE"
  case "$SERIAL" in
    emulator-*)
      local wifi_ip="${MAC_IP:-$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null)}"
      if [ -n "$wifi_ip" ]; then
        python3 -I - "$PAIR_FILE" "$OUT/pair-wifi.json" "$wifi_ip" <<'P' && pair_src="$OUT/pair-wifi.json"
import json, re, sys
src, dst, ip = sys.argv[1], sys.argv[2], sys.argv[3]
data = json.load(open(src, encoding="utf-8"))
def rewrite(addr):
    m = re.match(r"^(https?://)?(10\.0\.2\.2|127\.0\.0\.1|localhost)(:\d+)?(/.*)?$", addr)
    return f"{m.group(1) or ''}{ip}{m.group(3) or ''}{m.group(4) or ''}" if m else addr
if isinstance(data.get("addresses"), list):
    data["addresses"] = [rewrite(a) for a in data["addresses"]]
if isinstance(data.get("localAddress"), str):
    data["localAddress"] = rewrite(data["localAddress"])
json.dump(data, open(dst, "w", encoding="utf-8"), indent=1)
P
      fi
      ;;
  esac
  start_with_json dev_pair "$pair_src"
  local i
  for ((i = 0; i < 60; i += 3)); do
    D
    if U has "Settings|सेटिंग्स"; then rec PASS pair-home "auto-paired, on Home" "$(snap 00-home)"; return 0; fi
    if U has "Allow|While using the app"; then tapl "Allow|While using the app" >/dev/null 2>&1; fi     # a system permission question of the DEV app
    if U has "dev-viewer"; then tapl "dev-viewer" >/dev/null 2>&1; fi
    sleep 2
  done
  rec FAIL pair-home "did not reach Home in 60 s (auto-pair file, server reachable, screen on?)" "$(snap 00-stuck)"; return 1
}

# ---------------------------------------------------------------- checks
c_home() {
  to_home || { rec FAIL home-tiles "not on Home"; return; }
  : > "$OUT/home-texts.txt"; local i n=0 m idle=0
  for i in 1 2 3 4 5 6 7 8; do          # scroll down until two rounds bring no new text
    D; cp "$OUT/cur.xml" "$OUT/home-$i.xml"; U texts >> "$OUT/home-texts.txt"; m="$(sort -u "$OUT/home-texts.txt" | wc -l)"
    if [ "$m" -eq "$n" ]; then idle=$((idle + 1)); [ "$idle" -ge 2 ] && break; else idle=0; fi
    n="$m"; scroll_fwd
  done
  D; U texts >> "$OUT/home-texts.txt"; local shot; shot="$(snap 01-home-bottom)"
  local miss="" extra="" lib t
  for lib in Movies Series Songs Photos Documents; do
    t="$(tile_label "$lib")"
    if has_lib "$lib"; then grep -qxF "$t" "$OUT/home-texts.txt" || miss="$miss '$t'"; else grep -qxF "$t" "$OUT/home-texts.txt" && extra="$extra '$t'"; fi
  done
  grep -qxF "Music Videos" "$OUT/home-texts.txt" && extra="$extra 'Music Videos'"
  if [ -z "$miss$extra" ]; then rec PASS home-tiles "My Media tiles only for kinds with files ($LIBS)" "$shot"; else rec FAIL home-tiles "missing:$miss unexpected:$extra" "$shot"; fi
  if has_lib Series; then
    # A My Media card shows the library's name and, under it, its kind ("TV Shows", then "Series"): that kind line is
    # by design. Any other "Series" (a card's name, a shelf heading) means the custom name was not used there.
    local stray; stray="$(awk '$0 == "Series" && prev != "TV Shows" { n++ } { prev = $0 } END { print n + 0 }' "$OUT/home-texts.txt")"
    if grep -qxF "TV Shows" "$OUT/home-texts.txt" && [ "$stray" = 0 ]; then rec PASS series-name "custom name 'TV Shows' shown; 'Series' only as the card's kind line" "$shot"
    else rec FAIL series-name "the custom library name is not used everywhere ($([ "$stray" != 0 ] && echo "'Series' as a name $stray time(s)"; grep -qxF "TV Shows" "$OUT/home-texts.txt" || echo "no 'TV Shows'"))" "$shot"; fi
  else rec SKIP series-name "no Series library seeded"; fi
  to_home >/dev/null
}

BACK_XY=""      # the app's Back button sits in the same place on every sub screen: learned once, then tapped without a dump
learn_back() { [ -n "$BACK_XY" ] || BACK_XY="$(U xy "Back|वापस")"; }
back_fast() { if [ -n "$BACK_XY" ]; then tapxy $BACK_XY; else key KEYCODE_BACK; fi; sleep 1.2; }
back_list() { # from a preview (or item page) to the Documents list: two quick Backs, one dump to check, else enter the list again
  learn_back; back_fast; back_fast; D
  if U has "Grid|ग्रिड" && U hasc "Documents|दस्तावेज़"; then return 0; fi
  c_docs_enter
}

c_docs_enter() {
  to_home || return 1
  waitfor "My Media|मेरा मीडिया|Settings|सेटिंग्स" 12 || return 1
  local i xy
  for i in 1 2 3 4 5 6; do
    if find_tap "Documents & Files"; then
      waitfor "Grid|ग्रिड" 10 && { tapl "List|लिस्ट" >/dev/null 2>&1; sleep 1; return 0; }
    fi
    if [ "$KIND" = phone ]; then
      sz; swipe $((W * 4 / 5)) $((H / 4)) $((W / 5)) $((H / 4)) 700; sleep 1.5
    else
      sleep 1.5
    fi
  done
  return 1
}

c_list_place() { # TV: the Documents list keeps the focused item after Back
  keys KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN || { rec FAIL list-place "left the app"; return; }   # far down the list (13 items)
  sleep 1; D; local before after; before="$(U focus | cut -f1)"
  case "$before" in ""|Back*|Grid|List|Title|Recent|Unwatched|नाम|"हाल ही में"|अनदेखा|अनदेखे|"← Back") rec FAIL list-place "no list item focused before opening (focus: '$before')" "$(snap tv-list-place-0)"; return;; esac
  key KEYCODE_DPAD_CENTER; sleep 2.5; D
  if ! U has "Open file|फ़ाइल खोलें"; then rec FAIL list-place "focused '$before' did not open an item page" "$(snap tv-list-place-1)"; back_list; return; fi
  key KEYCODE_BACK; sleep 2.5; D; after="$(U focus | cut -f1)"
  if [ "$after" = "$before" ]; then rec PASS list-place "focus back on '$before' after Back" "$(snap tv-list-place-2)"
  else rec FAIL list-place "focus was '$before', after Back it is '${after:-nothing}'" "$(snap tv-list-place-2)"; fi
}

open_doc() { # open_doc NAME: from the list to the preview ("Open file"); leaves the preview in front
  find_tap "$1" || return 1
  sleep 1.5; tapl "Open file|फ़ाइल खोलें" || return 2
  sleep 3.5
}

c_doc() { # c_doc NAME KEY WORD  (a preview shows WORD)
  local name="$1" key="$2" word="$3" shot
  open_doc "$name"; case $? in 1) rec FAIL "doc-$key" "'$name' not in the list"; return;; 2) rec FAIL "doc-$key" "no Open file button" "$(snap "doc-$key")"; back_list; return;; esac
  D; learn_back; shot="$(snap "doc-$key")"
  if U hasc "$word"; then rec PASS "doc-$key" "preview shows '$word'" "$shot"; else rec FAIL "doc-$key" "preview lacks '$word'" "$shot"; fi
  back_list
}

c_doc_legacy() { # an old .doc: "can't be previewed", and "Open in another app" shows "No app on this device can open this file." where no app takes it
  local f shot
  open_doc legacy-letter; case $? in 1) rec FAIL doc-legacy "not in the list"; return;; 2) rec FAIL doc-legacy "no Open file button" "$(snap doc-legacy)"; back_list; return;; esac
  D; learn_back
  tapl "Open in another app|किसी दूसरे ऐप में खोलें" || { rec FAIL doc-legacy "no 'Open in another app' button" "$(snap doc-legacy)"; back_list; return; }
  local CRAWL_OTHER_OK=1                                    # another app may take the file: that is the question here
  sleep 2.5; f="$(fg)"; D; shot="$(snap doc-legacy)"
  if U hasc "No app on this device can open this file"; then rec PASS doc-legacy "No app on this device can open this file." "$shot"
  else
    case "$f" in *"$PKG"*) rec FAIL doc-legacy "no 'No app on this device can open this file.' after Open in another app" "$shot";;
      *) rec SKIP doc-legacy "another app opened the .doc on this device: $(echo "$f" | sed 's/.* //')" "$shot"; A shell am start -n "$ACTIVITY" >/dev/null 2>&1; sleep 2;; esac
  fi
  CRAWL_OTHER_OK=""
  back_list
}

c_doc_locked() {
  open_doc locked-secret; case $? in 1) rec FAIL doc-locked "not in the list"; return;; 2) rec FAIL doc-locked "no Open file button" "$(snap doc-locked)"; back_list; return;; esac
  D; local shot; shot="$(snap doc-locked)"
  if U hasc "protected by a password"; then rec PASS doc-locked "password PDF says so, offers another app" "$shot"; else rec FAIL doc-locked "no password message" "$shot"; fi
  back_list
}

ocr_blocks() { # the page numbers read from the big "PAGE n" headings in a screenshot
  [ -x "$OCR" ] && "$OCR" "$1" 1 2>/dev/null | grep -i -o 'PAGE [0-9][0-9]*' | awk '{print $2}' | sort -un | tr '\n' ' '; }

c_pdf() {
  local pg shot
  open_doc multipage-report; case $? in 1) rec FAIL pdf-open "not in the list"; return;; 2) rec FAIL pdf-open "no Open file button" "$(snap pdf-open)"; back_list; return;; esac
  sleep 1.5; D; shot="$(snap pdf-p1)"; pg="$(U page)"
  if [ "$pg" = "1 12" ]; then rec PASS pdf-open "Page 1 of 12" "$shot"; else rec FAIL pdf-open "expected 'Page 1 of 12', got '${pg:-no page indicator}'" "$shot"; back_list; return; fi
  if [ "$KIND" = tv ]; then c_pdf_tv; else c_pdf_phone; fi
  back_list
}

c_pdf_tv() {
  local i f seen="" pg need miss=""
  # 0. the page may hold the focus when the viewer opens (so the arrows scroll it): Up reaches the toolbar
  for i in 1 2 3; do D; f="$(U focus | cut -f1)"; case "$f" in *"Next page"*|*"Previous page"*|*"Go to page"*|*"Zoom"*) break;; esac; key KEYCODE_DPAD_UP; sleep 0.4; done
  # 1. D-pad to "Next page" and press it: the page moves
  # (Previous page and Zoom out are disabled on page 1 at 100%, so the focus may already sit right of Next page: walk Left, then Right)
  for i in 1 2 3 4 5 6 7 8; do D; f="$(U focus | cut -f1)"; case "$f" in *"Next page"*) break;; esac; key KEYCODE_DPAD_LEFT; sleep 0.4; done
  case "$f" in *"Next page"*) ;; *) for i in 1 2 3 4 5 6 7 8; do D; f="$(U focus | cut -f1)"; case "$f" in *"Next page"*) break;; esac; key KEYCODE_DPAD_RIGHT; sleep 0.4; done;; esac
  case "$f" in
    *"Next page"*) key KEYCODE_DPAD_CENTER; sleep 2.5; D; pg="$(U page)"
      if [ "$pg" = "2 12" ]; then rec PASS pdf-page-move "D-pad on Next page: Page 2 of 12" "$(snap pdf-p2)"; else rec FAIL pdf-page-move "after Next page: '${pg:-no indicator}'" "$(snap pdf-p2)"; fi;;
    *) rec FAIL pdf-page-move "D-pad never reached Next page (focus '${f:-nothing}')" "$(snap pdf-p2)"; pg="";;
  esac
  # 2. the page indicator matches the visible page (OCR of the big "PAGE n" heading in the screenshot)
  D; pg="$(U page)"; snap pdf-cur >/dev/null
  if [ -n "$pg" ] && [ -x "$OCR" ]; then
    local n blocks; n="${pg%% *}"; blocks="$(ocr_blocks "$OUT/pdf-cur.png")"
    case " $blocks " in *" $n "*) rec PASS pdf-indicator "indicator $n, page shows PAGE $blocks" "$OUT/pdf-cur.png";; *) rec FAIL pdf-indicator "indicator $n, page shows PAGE ${blocks:-(none read)}" "$OUT/pdf-cur.png";; esac
  else rec SKIP pdf-indicator "no OCR helper or no page indicator"; fi
  # 3. every enabled toolbar control can be focused by D-pad (left end to right end)
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_LEFT; sleep 0.3; done
  for i in 1 2 3 4 5 6 7 8 9 10; do D; f="$(U focus | cut -f1)"; seen="$seen|$f"; key KEYCODE_DPAD_RIGHT; sleep 0.3; done
  for need in "Previous page" "Next page" "Go to page" "Zoom in"; do case "$seen" in *"$need"*) ;; *) miss="$miss '$need'";; esac; done
  local shot; shot="$(snap pdf-toolbar-focus)"
  if [ -z "$miss" ]; then rec PASS pdf-toolbar-dpad "D-pad reaches Previous, Next, Go to page, Zoom in" "$shot"; else rec FAIL pdf-toolbar-dpad "D-pad never focused:$miss (saw: $seen)" "$shot"; fi
  # 4. "Go to page" opens a dialog with buttons (-10, -1, the page, +1, +10, Go, Cancel); Back closes it
  for i in 1 2 3 4 5 6 7 8 9 10; do D; f="$(U focus | cut -f1)"; case "$f" in *"Go to page"*) break;; esac; key KEYCODE_DPAD_LEFT; sleep 0.3; done
  case "$f" in
    *"Go to page"*) key KEYCODE_DPAD_CENTER; sleep 1.5; D; shot="$(snap pdf-goto-dialog)"
      if U has "Cancel|रद्द करें" && U has "Go|जाएँ"; then rec PASS pdf-goto-dialog "Go to page opens a dialog with Go and Cancel" "$shot"; else rec FAIL pdf-goto-dialog "no Go and Cancel buttons after Go to page" "$shot"; fi
      key KEYCODE_BACK; sleep 1;;
    *) rec FAIL pdf-goto-dialog "could not focus Go to page" "$(snap pdf-goto-dialog)";;
  esac
}

rotate_to() { A shell settings put system accelerometer_rotation 0; A shell settings put system user_rotation "$1"; sleep 3; }

c_pdf_phone() {
  local out shot pgtxt="Page 1 of 12" labels=("Previous page" "Next page" "Zoom out" "Zoom in")   # + the page number button (it opens Go to page)
  D; shot="$(snap pdf-toolbar-portrait)"; labels+=("$pgtxt"); out="$(U inside "${labels[@]}" | tr '\n' ';' | tr '\t' ' ')"
  if U inside "${labels[@]}" >/dev/null; then rec PASS pdf-toolbar-portrait "toolbar inside the screen" "$shot"; else rec FAIL pdf-toolbar-portrait "controls outside the screen or missing: $out" "$shot"; fi
  # scroll: the indicator follows the visible page
  local i pg blocks n
  for i in 1 2 3 4; do swipe 540 1700 540 500 300; sleep 0.6; done; sleep 1; D; shot="$(snap pdf-scrolled)"; pg="$(U page)"; n="${pg%% *}"
  if [ -n "$n" ] && [ "$n" -gt 1 ] 2>/dev/null; then rec PASS pdf-scroll-page "scrolling moved the page indicator to $n" "$shot"; else rec FAIL pdf-scroll-page "after scrolling the indicator is '${pg:-missing}'" "$shot"; fi
  if [ -n "$n" ] && [ -x "$OCR" ]; then
    blocks="$(ocr_blocks "$OUT/pdf-scrolled.png")"
    case " $blocks " in *" $n "*) rec PASS pdf-indicator "indicator $n, screen shows block(s): $blocks" "$shot";; *) rec FAIL pdf-indicator "indicator $n, screen shows block(s): ${blocks:-none read}" "$shot";; esac
  else rec SKIP pdf-indicator "no indicator or no OCR helper"; fi
  rotate_to 1; D; shot="$(snap pdf-toolbar-landscape)"; labels[${#labels[@]}-1]="Page $(U page | sed 's/ / of /')"; out="$(U inside "${labels[@]}" | tr '\n' ';' | tr '\t' ' ')"
  if U inside "${labels[@]}" >/dev/null; then rec PASS pdf-toolbar-landscape "toolbar inside the screen" "$shot"; else rec FAIL pdf-toolbar-landscape "controls outside the screen or missing: $out" "$shot"; fi
  rotate_to 0
}

play_verify() { # play_verify NAME WAIT : the picture is not uniform and moves, no player error text on screen, and the position advances
  local name="$1" a b p1 p2 s1 s2 m5a m5b ok="" why="" err=""
  sleep "$2"; a="$(snap "$name-a")"; p1="$(mpos)"; sleep 4; b="$(snap "$name-b")"; p2="$(mpos)"
  s1="$(png_size "$a")"; s2="$(png_size "$b")"; m5a="$(md5 -q "$a" 2>/dev/null || md5sum "$a" | cut -d' ' -f1)"; m5b="$(md5 -q "$b" 2>/dev/null || md5sum "$b" | cut -d' ' -f1)"
  case "$(fg)" in *"$PKG"*) ;; *) rec FAIL "$name" "the app is not in front while playing" "$b"; return 1;; esac
  D
  err="$(python3 -I - "$OUT/cur.xml" <<'P'
import sys, xml.etree.ElementTree as ET
needles = ("can't decode", "can\u2019t decode", "can't be played", "can\u2019t be played", "cannot be played", "नहीं चल सकता", "playback failed", "could not open", "डिकोड नहीं")
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
if "</hierarchy>" not in raw: sys.exit(0)
raw = raw.split("</hierarchy>")[0] + "</hierarchy>"
i = raw.find("<hierarchy")
if i < 0: sys.exit(0)
try: root = ET.fromstring(raw[i:])
except ET.ParseError: sys.exit(0)
for n in root.iter("node"):
    for t in (n.attrib.get("text") or "", n.attrib.get("content-desc") or ""):
        low = t.lower()
        if any(k in low for k in needles):
            print(t.strip())
            sys.exit(0)
P
)"
  if [ -n "$err" ]; then rec FAIL "$name" "player error on screen: $err" "$b"; return 1; fi
  local frames=0 pos=0
  { [ "$s1" -gt 25000 ] || [ "$s2" -gt 25000 ]; } && [ "$m5a" != "$m5b" ] && frames=1
  if [ "$p1" != none ] && [ "$p2" != none ]; then
    [ "${p1%% *}" = 3 ] && [ "${p2#* }" -gt $(( ${p1#* } + 1500 )) ] && pos=1; why="position ${p1#* } -> ${p2#* } ms"
  else why="no media session"; fi
  if [ "$frames" = 1 ] && { [ "$pos" = 1 ] || [ "$p1" = none ]; }; then rec PASS "$name" "plays: picture changes ($s1/$s2 bytes), $why" "$b"
  else rec FAIL "$name" "not playing: frames=$frames ($s1/$s2 bytes), $why" "$b"; return 1; fi
}

leave_player() { key KEYCODE_BACK; sleep 2; D; if U has "Back|वापस" || U has "Settings|सेटिंग्स"; then return 0; fi; key KEYCODE_BACK; sleep 2; }

tap_first_content_card() { # Tap the first clickable content card below the toolbar and TV wallSelectedBar (no fixed title assumed).
  D
  local xy
  xy="$(python3 -I - "$OUT/cur.xml" "$KIND" <<'P'
import re, sys, xml.etree.ElementTree as ET
skip = {"back", "वापस", "grid", "ग्रिड", "list", "लिस्ट", "title", "नाम", "recent", "हाल ही में", "unwatched", "अनदेखा", "अनदेखे", "settings", "सेटिंग्स", "search", "खोजें", "see all", "सभी देखें", "tv shows", "movies", "songs", "photos", "documents & files"}
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
raw = raw.split("</hierarchy>")[0] + "</hierarchy>"
i = raw.find("<hierarchy")
root = ET.fromstring(raw[i:] if i >= 0 else raw)
kind = sys.argv[2]
B = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
chip_labels = {"grid", "ग्रिड", "list", "लिस्ट"}
chips_bottom = 0
for n in root.iter("node"):
    lbls = [(n.attrib.get("text") or "").replace("\u200b", "").lstrip("← ").strip().lower(),
            (n.attrib.get("content-desc") or "").replace("\u200b", "").lstrip("← ").strip().lower()]
    if any(l in chip_labels for l in lbls if l):
        m = B.match(n.attrib.get("bounds", ""))
        if m:
            chips_bottom = max(chips_bottom, int(m.group(4)))
bar_bottom = 0
if kind == "tv" and chips_bottom > 0:
    for n in root.iter("node"):
        if n.attrib.get("clickable") == "true":
            continue
        m = B.match(n.attrib.get("bounds", ""))
        txt = (n.attrib.get("text") or n.attrib.get("content-desc") or "")
        if m and int(m.group(2)) >= chips_bottom and int(m.group(2)) <= chips_bottom + 60 and "·" in txt:
            bar_bottom = max(bar_bottom, int(m.group(4)))
min_y = (bar_bottom + 4 if bar_bottom > 0 else chips_bottom + 40) if chips_bottom > 0 else 10**6
for node in root.iter("node"):
    if node.attrib.get("clickable") != "true":
        continue
    label = (node.attrib.get("text") or node.attrib.get("content-desc") or "").strip().lower()
    if not label:
        texts = [(c.attrib.get("text") or c.attrib.get("content-desc") or "").strip().lower() for c in node.iter("node")]
        label = next((t for t in texts if t), "")
    if not label or label in skip or label.startswith(("profile:", "download", "डाउनलोड")):
        continue
    m = B.match(node.attrib.get("bounds", ""))
    if not m:
        continue
    x1, y1, x2, y2 = map(int, m.groups())
    if y1 < min_y or (x2 - x1) < 80 or (y2 - y1) < 80:
        continue
    print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
    sys.exit(0)
sys.exit(1)
P
)" || return 1
  tapxy $xy; sleep 1.5
}

c_movie() { # Picks ANY movie found in Movies (real media + format samples); FAILS if missing or not playing.
  if ! has_lib Movies; then rec FAIL play-movie "Movies library is not seeded"; return; fi
  to_home && find_tap "Movies" && waitfor "Grid|ग्रिड|List|लिस्ट" 10 || { rec FAIL play-movie "could not open Movies library" "$(snap play-movie-nav)"; return; }
  tap_first_content_card || { rec FAIL play-movie "no movie card found in Movies" "$(snap play-movie-empty)"; return; }
  sleep 1.5; snap movie-page >/dev/null
  tapl "Play|Resume|चलाएं|फिर से चलाएं" || { rec FAIL play-movie "no Play button on movie page" "$(snap movie-page)"; return; }
  play_verify play-movie 8 && :
  leave_player; to_home >/dev/null
}

c_rotate_button() { # phone: the Rotate button in the portrait player turns it to landscape full screen; Back returns to portrait
  rotate_to 0; local w h rot shot sysui i xy=""
  # The controls hide 3 s after the last touch while a video plays, and a dump plus the focus guard take about that
  # long: the old tap often landed after they had gone (it only brought them back). So: bring them up with a tap on
  # the picture (not near its seek bar), pause (paused, they stay), then tap Rotate from that same dump.
  guard_focus || { rec FAIL rotate-button "app not in front" "$(snap rotate-0)"; return; }
  for i in 1 2 3 4 5 6; do
    D
    if U has "Rotate screen|Rotate" && U has "Play"; then xy="$(U xy "Rotate screen|Rotate")"; break; fi
    # A uiautomator dump takes about 2.5 s on the Pixel, so the controls seen in it are gone by the time a tap follows (the 3 s timer):
    # the Pause tap then only brought them back (rotate-button failed on cfecc47 on 2026-12-15 with Rotate on screen). Let them hide,
    # then show them and tap Pause at its place from the dump in one adb call (0.4 s apart); paused, the controls stay up.
    if U has "Pause"; then pxy="$(U xy "Pause")"; sleep 3.5; A shell "input tap 540 450; sleep 0.4; input tap $pxy"; continue; fi
    A shell input tap 540 450; sleep 0.5
  done
  cp "$OUT/cur.xml" "$OUT/rotate-before.xml" 2>/dev/null
  if [ -z "$xy" ]; then rec FAIL rotate-button "no Rotate button in the paused portrait player" "$(snap rotate-0)"; return; fi
  A shell input tap $xy; sleep 3; D; read -r w h <<< "$(U screen)"; shot="$(snap rotate-landscape)"
  sysui="$(grep -c 'package="com.android.systemui"' "$OUT/cur.xml")"; rot="$(A shell dumpsys window displays 2>/dev/null | grep -m1 -o 'mCurrentRotation=ROTATION_[0-9]*')"
  if [ "$w" -gt "$h" ] && [ "$sysui" = 0 ]; then rec PASS rotate-button "Rotate: landscape ${w}x${h}, full screen ($rot)" "$shot"
  elif [ "$w" -gt "$h" ]; then rec FAIL rotate-button "landscape but system bars still visible ($rot)" "$shot"
  else rec FAIL rotate-button "still portrait ${w}x${h} after tapping Rotate at $xy with the controls up, paused ($rot; dump before: rotate-before.xml)" "$shot"; fi
  # play on, so the controls go by themselves: Back with the controls up only hides them
  U has "Play" && A shell input tap $(U xy "Play"); sleep 4
  key KEYCODE_BACK; sleep 3; D; read -r w h <<< "$(U screen)"; shot="$(snap rotate-back)"
  if [ "$w" -lt "$h" ] && case "$(fg)" in *"$PKG"*) true;; *) false;; esac; then rec PASS rotate-back "Back returns to portrait ${w}x${h}" "$shot"; else rec FAIL rotate-back "after Back: ${w}x${h}, focus $(fg | sed 's/.* //')" "$shot"; fi
  rotate_to 0
}

c_episode() { # Picks ANY show found in ~/Media/TV Shows; tests Series page primary button AND playing an episode card (R6).
  if [ -z "${HAS_EPISODE:-}" ] || ! has_lib Series; then rec FAIL play-episode "no episode found in ~/Media/TV Shows or Series library missing"; return; fi
  to_home && find_tap "TV Shows" && waitfor "Grid|ग्रिड|List|लिस्ट" 10 || { rec FAIL play-episode "could not open TV Shows library" "$(snap episode-nav)"; return; }
  tap_first_content_card || { rec FAIL play-episode "no show card found in TV Shows" "$(snap episode-empty)"; return; }
  sleep 1.5; D
  local primary_re="Play S|Resume S|Play again|फिर शुरू करें|चलाएँ|फिर से चलाएँ"
  if U has "$primary_re"; then
    tapl "$primary_re" || { rec FAIL play-episode-primary "could not tap Series page primary button" "$(snap episode-primary)"; return; }
    play_verify play-episode-primary 10 && :
    leave_player; sleep 1.5; D
  fi
  if tap_first_content_card; then
    sleep 1.5; D
    tapl "Play|Resume|चलाएं|चलाएँ|फिर शुरू करें|फिर से चलाएँ" || { rec FAIL play-episode "no Play button on episode page" "$(snap episode-page)"; return; }
  else
    tapl "$primary_re|Play|Resume|चलाएं|चलाएँ|फिर से चलाएँ" || { rec FAIL play-episode "no episode card or Play button found" "$(snap episode-page)"; return; }
  fi
  play_verify play-episode 12 && :
  c_next_episode
  if [ "$KIND" = phone ]; then c_rotate_button; fi
  leave_player; to_home >/dev/null
}

c_next_episode() { # Real-engine proof for kept-player next-episode switching (unit test keptPlayerSwitchesEpisode... uses a fake Player).
  # Note: conversion-after-failure switching is NOT forced in the automated device round yet.
  guard_focus || { rec FAIL next-episode "app not in front"; return; }
  A shell input tap 540 450; sleep 0.5
  D
  if U has "Next episode|अगला एपिसोड|Next"; then
    tapl "Next episode|अगला एपिसोड|Next" || { rec FAIL next-episode "could not tap Next episode" "$(snap next-episode-tap)"; return; }
    play_verify next-episode 8 && :
  else
    rec SKIP next-episode "no Next episode control on the first episode found (single-episode show)" "$(snap next-episode-skip)"
  fi
}

c_format_samples() {
  if [ -n "${HAS_FORMAT_SAMPLES:-}" ]; then rec PASS format-samples "all 4 format samples present in ~/aiDevTest/format-samples"
  else rec FAIL format-samples "missing one or more of ac3-aac-2min.mkv, eac3-2min.mkv, hdr10-1080p.mp4, hdr10-4k.mp4"; fi
}

c_settings_rotation() {
  if [ "$KIND" = tv ]; then rec SKIP settings-rotation "phone only"; return; fi
  to_home && tapl "Settings|सेटिंग्स" || { rec FAIL settings-rotation "no Settings"; return; }
  : > "$OUT/settings-texts.txt"; local i
  for i in 1 2 3 4 5 6; do D; U texts >> "$OUT/settings-texts.txt"; swipe 540 1900 540 500 300; sleep 0.8; done
  local miss="" w shot; shot="$(snap settings-bottom)"
  # A drop-down showing its value (specs/settings-page.md): the other two choices are in its list.
  for w in "Playback" "Screen rotation" "Follow the phone"; do grep -qxF "$w" "$OUT/settings-texts.txt" || miss="$miss '$w'"; done
  if tapl "Follow the phone"; then D; U texts > "$OUT/settings-rotation-list.txt"; shot="$(snap settings-rotation-list)"; key KEYCODE_BACK; sleep 1
  else miss="$miss 'the drop-down'"; fi
  for w in "Landscape for video" "Keep upright"; do grep -qxF "$w" "$OUT/settings-rotation-list.txt" 2>/dev/null || miss="$miss '$w'"; done
  if [ -z "$miss" ]; then rec PASS settings-rotation "Playback > Screen rotation, a drop-down of 3 choices" "$shot"; else rec FAIL settings-rotation "not in Settings:$miss" "$shot"; fi
  back_one; to_home >/dev/null
}

crawl_tour() { # crawl_tour en|hi : every main screen, screenshot + dump + analyze.py (device-screen-crawl)
  local lc="$1" sv="$OUT" cr="$OUT/crawl-$1" lib t crawled="Home Settings Search"
  mkdir -p "$cr"; : > "$cr/findings.tsv"; FAILS=0; export LANG_CODE="$lc"
  OUT="$cr"; export OUT
  tour() { # tour "English label" "Hindi label"
    local l="$1"; [ "$lc" = hi ] && l="$2"
    to_home >/dev/null
    find_tap "$l" || { printf 'MISSING_TILE\t%s\t-\t-\n' "$l" >> "$OUT/findings.tsv"; return; }
    sleep 0.8; shot "lib-$(echo "$1" | tr -c 'A-Za-z' '_')" || true
  }
  to_home >/dev/null; shot 01-home || true
  tapl "Settings|सेटिंग्स" && { shot 02-settings || true; back_one; }
  tapl "Search|खोजें" && { shot 03-search || true; back_one; }
  # D80 budget: default CRAWL_MODE=short checks Home, Settings, Search, plus CRAWL_LIBS (default: Movies Documents) in BOTH EN and HI.
  # CRAWL_MODE=full crawls every library in both languages.
  local crawl_mode="${CRAWL_MODE:-short}"
  local crawl_libs="${CRAWL_LIBS:-Movies Documents}"
  if [ "$crawl_mode" = "full" ]; then
    crawl_libs="Movies Series Songs Photos Documents"
  fi
  for lib in $crawl_libs; do has_lib "$lib" || continue; t="$(tile_label "$lib")"; crawled="$crawled $t"; tour "$t" "$([ "$lib" = Series ] && echo "$t" || hi "$t")"; done
  to_home >/dev/null
  # a node under 10 px wide at the screen's edge is the next card of a row, cut by design: not a finding
  # nor is a short word on one line: analyze.py counts code points, so a two-letter Hindi word such as 'गाने'
  # (ग ा न े, 4 code points, 34 px wide on the TV) looked squeezed; count the letters a reader sees instead
  # A6: fail on "is offline" / "ऑफ़लाइन" while the test server runs; A7: ignore seeded folder/library names in Hindi.
  python3 -I - "$OUT/findings.tsv" "$OUT" "${LIBS:-}" "$lc" <<'P'
import glob, os, re, sys, unicodedata, xml.etree.ElementTree as ET
findings_path, cr_dir, libs_raw, lc = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
folder_names = {"movies", "tv shows", "songs", "photos", "documents", "documents & files", "series"}
folder_names.update(w.strip().lower() for w in libs_raw.split() if w.strip())
keep = []
for l in open(findings_path, encoding="utf-8", errors="replace"):
    m = re.search(r"\((-?\d+), (-?\d+), (-?\d+), (-?\d+)\)", l)
    f = l.rstrip("\n").split("\t")
    text_raw = f[2].strip("'") if len(f) > 2 else ""
    if l.startswith("SQUEEZED") and m:
        w, h = int(m.group(3)) - int(m.group(1)), int(m.group(4)) - int(m.group(2))
        if w < 10: continue
        seen = sum(1 for c in text_raw if not unicodedata.category(c).startswith("M") and not c.isspace())
        if seen < 4 and h <= 2 * w: continue
    if lc == "hi" and l.startswith("ENGLISH_IN_HINDI") and text_raw.strip().lower() in folder_names:
        continue
    keep.append(l)
for xp in sorted(glob.glob(os.path.join(cr_dir, "*.xml"))):
    raw = open(xp, encoding="utf-8", errors="replace").read()
    if "</hierarchy>" not in raw: continue
    raw = raw.split("</hierarchy>")[0] + "</hierarchy>"
    idx = raw.find("<hierarchy")
    if idx < 0: continue
    try: root = ET.fromstring(raw[idx:])
    except ET.ParseError: continue
    screen = os.path.basename(xp)[:-4]
    for n in root.iter("node"):
        txt = (n.attrib.get("text") or n.attrib.get("content-desc") or "").strip()
        low = txt.lower()
        if "is offline" in low or "ऑफ़लाइन" in txt:
            keep.append(f"OFFLINE_BANNER\t{screen}\t{txt!r}\t{n.attrib.get('bounds', '')}\n")
open(findings_path, "w", encoding="utf-8").write("".join(keep))
P
  local n; n="$(grep -c . "$OUT/findings.tsv")"; OUT="$sv"; export OUT
  if [ "$n" -eq 0 ]; then rec PASS "crawl-$lc" "mode=$crawl_mode screens=[$crawled] clean (squeezed, clipped, error, wrong-language text)" "$cr"
  else rec FAIL "crawl-$lc" "mode=$crawl_mode screens=[$crawled] $n finding(s): $(head -3 "$cr/findings.tsv" | tr '\t' ' ' | tr '\n' ';')" "$cr/findings.tsv"; fi
  export LANG_CODE=en
}

set_language() { # set_language hi|system (retries cleanly if an offline DEV banner briefly shifts Home)
  local attempt
  for attempt in 1 2 3; do
    to_home >/dev/null || { sleep 2; continue; }
    tapl "Settings|सेटिंग्स" || { sleep 2; continue; }
    # The Language drop-down shows its value (System language (…), English or हिंदी) and opens its list (specs/settings-page.md).
    if tapl "System language|सिस्टम की भाषा|English|हिंदी"; then
      if [ "$1" = hi ]; then tapl "हिंदी" && { sleep 1.0; back_one; to_home >/dev/null; return 0; }
      else tapl "System language|सिस्टम की भाषा" && { sleep 1.0; back_one; to_home >/dev/null; return 0; }
      fi
    fi
    back_one >/dev/null 2>&1 || true
    sleep 2
  done
  return 1
}

c_profile_dropdown() { # SF-096: Settings > Profile is a drop-down showing the current profile; its list holds every profile, checked one first; Back closes it unchanged
  to_home >/dev/null; tapl "Settings|सेटिंग्स" || { rec FAIL profile-dropdown "no Settings" "$(snap profile-0)"; return; }
  tapl "dev-viewer" || { rec FAIL profile-dropdown "no Profile drop-down showing dev-viewer" "$(snap profile-0)"; return; }
  sleep 1; D; U texts > "$OUT/profile-list.txt"; local shot miss="" w; shot="$(snap profile-list)"
  for w in "dev-viewer" "dev-kid" "✓"; do grep -qxF "$w" "$OUT/profile-list.txt" || miss="$miss '$w'"; done
  grep -qxiF "Manage profiles" "$OUT/profile-list.txt" && miss="$miss 'Manage profiles shown to a viewer'"
  key KEYCODE_BACK; sleep 1; D
  U has "dev-viewer" || miss="$miss 'the drop-down after Back'"
  if [ -z "$miss" ]; then rec PASS profile-dropdown "Profile drop-down lists dev-viewer (checked) and dev-kid; Back closes it unchanged" "$shot"; else rec FAIL profile-dropdown "missing:$miss" "$shot"; fi
  back_one; to_home >/dev/null
}

c_film_page_highlight() { # B1 / Page 59 A3: remote keys only; every opened film page must focus Play/Resume, never Back.
  if [ "$KIND" != tv ]; then rec SKIP film-page-highlight "TV only"; return; fi
  if ! has_lib Movies; then rec FAIL film-page-highlight "Movies library is not seeded"; return; fi
  to_home && find_tap "Movies" && waitfor "Grid|ग्रिड|List|लिस्ट" 10 || { rec FAIL film-page-highlight "could not open Movies library" "$(snap highlight-nav)"; return; }
  local limit="${HIGHLIGHT_COUNT:-24}" i prev="" cur foc bad="" checked=0 step=KEYCODE_DPAD_RIGHT
  # Use D-pad remote keys only to move through the Movies list and open each film.
  D
  for i in 1 2 3 4 5 6; do
    foc="$(U focus | cut -f1)"
    case "$foc" in ""|Back*|वापस*|Grid|ग्रिड|List|लिस्ट|Title|नाम|Recent|"हाल ही में"|Unwatched|अनदेखा|अनदेखे)
      key KEYCODE_DPAD_DOWN; sleep 0.4; D;;
      *) break;;
    esac
  done
  for i in $(seq 1 "$limit"); do
    D; cur="$(U focus | cut -f1)"
    # The grid: along the row, one row down at its end, then back the other way. Down alone would open one film per row.
    if [ -n "$cur" ] && [ "$cur" = "$prev" ]; then
      key KEYCODE_DPAD_DOWN; sleep 0.4; D; cur="$(U focus | cut -f1)"
      if [ "$step" = KEYCODE_DPAD_RIGHT ]; then step=KEYCODE_DPAD_LEFT; else step=KEYCODE_DPAD_RIGHT; fi
    fi
    if [ -z "$cur" ] || [ "$cur" = "$prev" ]; then break; fi
    prev="$cur"
    key KEYCODE_DPAD_CENTER; sleep 2.5; D
    foc="$(U focus | cut -f1)"
    checked=$((checked + 1))
    case "$foc" in
      Play*|Resume*|चलाएं*|"फिर से चलाएं"*) ;;
      *) # A series in the film list opens its episode list: the first episode is right there. Wrong are Back, nothing, or a visible Play without the highlight.
        case "$foc" in ""|Back*|वापस*|"← "*) false;; *) ! U has "Play|Resume|चलाएं|फिर से चलाएं";; esac ||
          { bad="$bad '$cur' -> '${foc:-NO FOCUS}';"; snap "highlight-bad-$i" >/dev/null; };;
    esac
    key KEYCODE_BACK; sleep 1.0
    key $step; sleep 0.4
  done
  if [ "$checked" -eq 0 ]; then rec FAIL film-page-highlight "no film card could be focused with D-pad" "$(snap highlight-empty)"
  elif [ -n "$bad" ]; then rec FAIL film-page-highlight "wrong initial focus on:$bad" "$(snap highlight-fail)"
  else rec PASS film-page-highlight "all $checked opened film page(s) focused Play/Resume"; fi
  to_home >/dev/null
}

c_logcat() {
  A logcat -d -v time > "$OUT/logcat.txt" 2>&1
  local f a; f="$(grep -A3 'FATAL EXCEPTION' "$OUT/logcat.txt" | grep -c "Process: $PKG")"; a="$(grep -c "ANR in $PKG" "$OUT/logcat.txt")"
  if [ "$f" -eq 0 ] && [ "$a" -eq 0 ]; then rec PASS logcat "no FATAL EXCEPTION or ANR for $PKG" "$OUT/logcat.txt"; else rec FAIL logcat "$f fatal exception(s), $a ANR(s)" "$OUT/logcat.txt"; fi
  [ -s "$OUT/guard.log" ] && rec FAIL focus-guard "keys were withheld: $(tail -1 "$OUT/guard.log")" "$OUT/guard.log"
}

want() { [ -z "${ONLY:-}" ] || case ",$ONLY," in *",$1,"*) return 0;; *) return 1;; esac; }
# ---------------------------------------------------------------- run
echo "== $KIND $SERIAL: $(date +%H:%M:%S)"
if setup_app; then
  want home && c_home
  want crawl && crawl_tour en
  if want docs || want pdf; then
    if c_docs_enter; then
      if want docs; then
        [ "$KIND" = tv ] && c_list_place
        c_doc harvest-notes txt plumbaggio; c_doc garden-plan md marzipanix; c_doc fruit-table csv kumquatzo
        c_doc contract-draft docx quorblatz; c_doc budget-sheet xlsx zeppelinwort
        c_doc_legacy; c_doc_locked
      fi
      c_pdf
    else rec FAIL docs-enter "could not open Documents & Files" "$(snap docs-enter)"; fi
  fi
  want play && c_format_samples
  want play && c_movie
  want play && c_episode
  { want highlight || want play; } && c_film_page_highlight
  want rotation && c_settings_rotation
  want profile && c_profile_dropdown
  if want hindi; then
    if set_language hi; then crawl_tour hi; set_language system || { rec FAIL language-restore "could not set the app language back to the system's"; A shell pm clear $PKG >/dev/null 2>&1; }
    else rec FAIL crawl-hi "could not switch the app to Hindi" "$(snap lang-hi)"; fi
  fi
  c_logcat
fi
echo "== $KIND done: $(date +%H:%M:%S)"
exit 0
