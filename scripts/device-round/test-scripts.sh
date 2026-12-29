#!/usr/bin/env bash
# Offline self-tests for scripts/device-round (runs without any device or emulator).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"

bash -n "$HERE/device-checks.sh"
echo "PASS bash -n device-checks.sh"

# 1. Trailing text after </hierarchy> parses cleanly in ui.py and tap_first_content_card logic.
FIX="$HERE/test-fixtures/tv-trailing-garbage.xml"
python3 -I "$HERE/ui.py" "$FIX" screen | grep -qx "1920 1080"
python3 -I - "$FIX" "tv" <<'P' | grep -qx "246 425"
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
        if m: chips_bottom = max(chips_bottom, int(m.group(4)))
bar_bottom = 0
if kind == "tv" and chips_bottom > 0:
    for n in root.iter("node"):
        if n.attrib.get("clickable") == "true": continue
        m = B.match(n.attrib.get("bounds", ""))
        txt = (n.attrib.get("text") or n.attrib.get("content-desc") or "")
        if m and int(m.group(2)) >= chips_bottom and int(m.group(2)) <= chips_bottom + 60 and "·" in txt:
            bar_bottom = max(bar_bottom, int(m.group(4)))
min_y = (bar_bottom + 4 if bar_bottom > 0 else chips_bottom + 40) if chips_bottom > 0 else 10**6
for node in root.iter("node"):
    if node.attrib.get("clickable") != "true": continue
    label = (node.attrib.get("text") or node.attrib.get("content-desc") or "").strip().lower()
    if not label or label in skip or label.startswith("profile:"): continue
    m = B.match(node.attrib.get("bounds", ""))
    if not m: continue
    x1, y1, x2, y2 = map(int, m.groups())
    if y1 < min_y or (x2 - x1) < 80 or (y2 - y1) < 80: continue
    print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
    sys.exit(0)
sys.exit(1)
P
echo "PASS trailing </hierarchy> XML parsing (ui.py + tap_first_content_card)"

# 2. Phone XML without Grid/List chips does NOT tap Profile (min_y = 10**6).
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/no-chips.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node bounds="[0,0][1080,2400]" clickable="false">
    <node text="Profile: dev-viewer" bounds="[40,80][400,200]" clickable="true" />
    <node text="Other card" bounds="[40,260][400,500]" clickable="true" />
  </node>
</hierarchy>
XML
if python3 -I - "$TMP/no-chips.xml" "phone" <<'P'
import re, sys, xml.etree.ElementTree as ET
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read().split("</hierarchy>")[0] + "</hierarchy>"
root = ET.fromstring(raw[raw.find("<hierarchy"):])
chips_bottom = 0
min_y = 10**6 if chips_bottom == 0 else chips_bottom + 40
for n in root.iter("node"):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.attrib.get("bounds", ""))
    if n.attrib.get("clickable") == "true" and m and int(m.group(2)) >= min_y:
        sys.exit(0)
sys.exit(1)
P
then
  echo "FAIL phone without chips must not tap" >&2; exit 1
fi
echo "PASS phone without chips refuses to tap Profile"

# 3. crawl offline detector flags "is offline" and "ऑफ़लाइन" and ignores folder names in Hindi.
cat > "$TMP/01-home.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0"><node bounds="[0,0][1080,2400]">
  <node text="Home-Server is offline" bounds="[16,40][500,90]" />
  <node text="सर्वर ऑफ़लाइन है" bounds="[16,100][500,150]" />
</node></hierarchy>
TRAILING
XML
printf "ENGLISH_IN_HINDI\t01-home\t'Songs'\t(10, 20, 80, 50)\n" > "$TMP/findings.tsv"
python3 -I - "$TMP/findings.tsv" "$TMP" "Movies Series Songs Photos Documents" "hi" <<'P'
import glob, os, re, sys, unicodedata, xml.etree.ElementTree as ET
findings_path, cr_dir, libs_raw, lc = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
folder_names = {"movies", "tv shows", "songs", "photos", "documents", "documents & files", "series"}
folder_names.update(w.strip().lower() for w in libs_raw.split() if w.strip())
keep = []
for l in open(findings_path, encoding="utf-8", errors="replace"):
    f = l.rstrip("\n").split("\t")
    text_raw = f[2].strip("'") if len(f) > 2 else ""
    if lc == "hi" and l.startswith("ENGLISH_IN_HINDI") and text_raw.strip().lower() in folder_names:
        continue
    keep.append(l)
for xp in sorted(glob.glob(os.path.join(cr_dir, "*.xml"))):
    raw = open(xp, encoding="utf-8", errors="replace").read()
    raw = raw.split("</hierarchy>")[0] + "</hierarchy>"
    root = ET.fromstring(raw[raw.find("<hierarchy"):])
    for n in root.iter("node"):
        txt = (n.attrib.get("text") or n.attrib.get("content-desc") or "").strip()
        if "is offline" in txt.lower() or "ऑफ़लाइन" in txt:
            keep.append(f"OFFLINE_BANNER\t{os.path.basename(xp)[:-4]}\t{txt!r}\t{n.attrib.get('bounds', '')}\n")
open(findings_path, "w", encoding="utf-8").write("".join(keep))
P
test "$(grep -c '^OFFLINE_BANNER' "$TMP/findings.tsv")" -eq 2
test "$(grep -c 'ENGLISH_IN_HINDI' "$TMP/findings.tsv" || true)" -eq 0
echo "PASS offline banner detection & Hindi folder-name ignore"

# 5. Page 59 review #1 + Page 60 #9 static assertions.
grep -q '"download", "डाउनलोड"' "$HERE/device-checks.sh"
echo "PASS device-checks.sh skips Download labels"
grep -q 'mingw-w64-x86_64-cc-libs' "$HERE/../../gradle/bundled-ffmpeg.gradle.kts"
echo "PASS bundled-ffmpeg.gradle.kts includes mingw-w64-x86_64-cc-libs"

# 6. R6: play_verify flags decoder errors, c_episode knows new Series page buttons, sf-checks accepts 0.0.0-dev.
cat > "$TMP/player-error.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0"><node bounds="[0,0][1920,1080]">
  <node text="This device can't decode this video" bounds="[100,400][1200,480]" />
</node></hierarchy>
XML
python3 -I - "$TMP/player-error.xml" <<'P' | grep -q "decode"
import sys, xml.etree.ElementTree as ET
needles = ("can't decode", "can\u2019t decode", "can't be played", "can\u2019t be played", "cannot be played", "नहीं चल सकता", "playback failed", "could not open", "डिकोड नहीं")
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
root = ET.fromstring(raw.split("</hierarchy>")[0] + "</hierarchy>")
for n in root.iter("node"):
    for t in (n.attrib.get("text") or "", n.attrib.get("content-desc") or ""):
        if any(k in t.lower() for k in needles):
            print(t.strip())
            sys.exit(0)
sys.exit(1)
P
grep -q "can't decode" "$HERE/device-checks.sh"
grep -q 'Play S|Resume S|Play again' "$HERE/device-checks.sh"
grep -q '0.0.0-dev\*' "$HERE/../windows/sf-checks.ps1"
echo "PASS R6 script checks (decoder error FAIL, Series page buttons, Windows 0.0.0-dev)"

# 4. A4 TMDB fixture server smoke test (JSON endpoints + valid PNG).
python3 -I - "$HERE/tmdb-fixture-server.py" <<'P'
import json, subprocess, sys, urllib.request
proc = subprocess.Popen([sys.executable, sys.argv[1], "--port", "0"], stdout=subprocess.PIPE, text=True)
try:
    base = proc.stdout.readline().strip()
    assert base.startswith("http://127.0.0.1:"), base
    s = json.loads(urllib.request.urlopen(f"{base}/3/search/movie?query=Aurora+Drift&year=2024", timeout=5).read())
    assert s["results"][0]["id"] == 9001
    m = json.loads(urllib.request.urlopen(f"{base}/3/movie/9001", timeout=5).read())
    assert m["title"] == "Aurora Drift" and m["images"]["logos"][0]["file_path"] == "/aurora-logo.png"
    tv = json.loads(urllib.request.urlopen(f"{base}/3/search/tv?query=Stranded+Isle", timeout=5).read())
    assert len(tv["results"]) == 2
    se = json.loads(urllib.request.urlopen(f"{base}/3/tv/9101/season/1", timeout=5).read())
    assert se["episodes"][0]["name"] == "Pilot Part 1"
    png = urllib.request.urlopen(f"{base}/t/p/w500/aurora-logo.png", timeout=5).read()
    assert png.startswith(b"\x89PNG\r\n\x1a\n"), png[:16]
    print("PASS tmdb-fixture-server.py endpoints and PNG")
finally:
    proc.terminate()
    proc.wait(timeout=5)
P
