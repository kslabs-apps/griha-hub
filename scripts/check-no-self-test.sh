#!/usr/bin/env bash
# SF-106: a production build has no self-test (specs/self-test.md). Looks inside the desktop server's jars for its classes, for
# ks-utility's helpers and for the variable that starts it. Run after a production build (prepush does), or name packaged apps:
#   check-no-self-test.sh [FOLDER…]
set -u
cd "$(dirname "$0")/.."
[ $# -gt 0 ] || set -- shared/desktop/build/libs desktop/mac/build/libs desktop/windows/build/libs
tmp="$(mktemp -d)"; trap 'rm -rf "${tmp:?}"' EXIT
found=0; looked=0
while IFS= read -r jar; do
  looked=$((looked+1))
  if unzip -Z1 "$jar" | grep -qi 'selftest'; then
    # The production source set has one file of its own, which does nothing.
    if unzip -Z1 "$jar" | grep -i 'selftest' | grep -qv '/NoSelfTestKt\.class$'; then echo "FOUND self-test classes in $jar"; found=1; fi
  fi
  # A jar's classes are compressed: the variable's name is looked for in the unpacked bytes.
  if unzip -p "$jar" '*.class' 2>/dev/null | LC_ALL=C grep -aq 'KS_SELFTEST'; then echo "FOUND KS_SELFTEST in $jar"; found=1; fi
done < <(find "$@" -name '*.jar' 2>/dev/null)
[ "$looked" -gt 0 ] || { echo "No jars to check: build first"; exit 1; }
[ "$found" -eq 0 ] && echo "No self-test in $looked jars"
exit $found
