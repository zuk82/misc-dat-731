#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK directory}"
a=$(cd "$(dirname "$0")" && pwd)
bt="$ANDROID_HOME/build-tools/34.0.0"
cd "$1"
apk=asu-wo030-r3-ci-debug.apk
sha256sum "$apk"
result=$("$bt/apksigner" verify --verbose --print-certs "$apk")
echo "$result"
grep -Fqx 'Verified using v2 scheme (APK Signature Scheme v2): true' <<<"$result"
grep -Fqx 'Number of signers: 1' <<<"$result"
grep -Fqx 'Signer #1 certificate DN: CN=Android Debug, O=Android, C=US' <<<"$result"
grep -Fxq "$(grep -F 'Signer #1 certificate SHA-256 digest:' <<<"$result")" "$a/ci-build.txt"
grep -Fxq "$(sha256sum "$apk" | cut -d' ' -f1)  app/build/outputs/apk/debug/app-debug.apk" "$a/ci-build.txt"
grep -Fxq "APK bytes $(stat -c %s "$apk")" "$a/ci-build.txt"
"$bt/zipalign" -c 4 "$apk"
echo "zipalign -c 4 PASS"
unzip -tq "$apk"
"$bt/aapt" dump badging "$apk" | sed -n '1,3p'
