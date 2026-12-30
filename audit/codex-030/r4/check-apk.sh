#!/bin/bash
# Host checks only. No device install or key export.
set -euo pipefail
bt="${ANDROID_HOME:?}/build-tools/34.0.0"
apk=${1:?provide local debug APK}
echo 'LOCAL debug, WO-030-R4'
sha256sum "$apk" | cut -d' ' -f1
echo "bytes $(stat -c %s "$apk")"
details=$("$bt/apksigner" verify --verbose --print-certs "$apk")
grep -E '^Verified using|^Number of signers:|^Signer #1 certificate (DN|SHA-256 digest):' <<<"$details"
grep -Fqx 'Number of signers: 1' <<<"$details"
grep -Fqx 'Verified using v2 scheme (APK Signature Scheme v2): true' <<<"$details"
grep -q 'Signer #1 certificate DN: CN=Android Debug' <<<"$details"
"$bt/zipalign" -c 4 "$apk"
echo 'zipalign 4 PASS'
unzip -tqq "$apk"
echo 'CRC PASS'
"$bt/aapt" dump badging "$apk" | sed -n '1,3p'
python3 - "$apk" <<'PY'
from zipfile import ZipFile
import sys,re
with ZipFile(sys.argv[1]) as z:
    assert not any(re.search(r'(\.keystore|\.jks|\.p12|\.key|/\.env)$',x,re.I) for x in z.namelist())
    assert 'AndroidManifest.xml' in z.namelist() and 'classes.dex' in z.namelist()
print('manifest, DEX, no key file entries PASS')
PY
