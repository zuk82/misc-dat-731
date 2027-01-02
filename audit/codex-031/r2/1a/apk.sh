#!/bin/bash
set -euo pipefail
archive=$1
digest=$2
echo "$digest  $archive" | sha256sum --check --status
echo "ZIP $(sha256sum <"$archive" | cut -d' ' -f1) $(stat -c %s "$archive")"
name=$(unzip -Z1 "$archive"|grep -E '(^|/)app-debug.apk$')
test "$(wc -l <<<"$name")" = 1
apk=$(mktemp "$RUNNER_TEMP/apk.XXXXXXXX")
unzip -p "$archive" "$name" > "$apk"
unzip -tq "$apk" >/dev/null
echo "APK $(sha256sum <"$apk" | cut -d' ' -f1) $(stat -c %s "$apk")"
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$apk" | grep -E 'Verified using v2|certificate SHA-256 digest|^Verifies$'
