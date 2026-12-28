#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-/Users/kumarsumit/Library/Android/sdk}"
LOCK="${KS_LOCK:-$ROOT/../../KS-Suite/scripts/ks-lock.sh}"
if [ ! -x "$LOCK" ]; then
  LOCK="/Users/kumarsumit/Downloads/work/Github/coding.kumarsumit@gmail.com/Projects/KS Project/KS-Suite/scripts/ks-lock.sh"
fi
exec "$LOCK" --build --timeout 900 -- "$ROOT/gradlew" -p "$ROOT" --no-daemon \
  :shared:client:desktopTest --tests com.ks.streamflix.client.ResponsiveMatrixTest
