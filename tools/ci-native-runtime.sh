#!/usr/bin/env bash
# Stage only the exact Robolectric test runtime that received HTTP 429 in run 44.
# A failed transfer may use the second source. A checksum mismatch is always fatal.
set -euo pipefail
: "${RUNNER_TEMP:?}"
base=org/robolectric/nativeruntime-dist-compat/1.0.16/nativeruntime-dist-compat-1.0.16
dest="$RUNNER_TEMP/asu-test-repo/$base"
mkdir -p "$(dirname "$dest")"
fetch() {
    local ext=$1 hash=$2 repo
    if [[ -f "$dest.$ext" ]] && echo "$hash  $dest.$ext" | sha256sum --check --status; then return; fi
    for repo in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2; do
        if curl --proto '=https' --fail --silent --show-error --retry 2 --max-time 160 --connect-timeout 12 \
            "$repo/$base.$ext" -o "$dest.$ext.part"; then
            echo "$hash  $dest.$ext.part" | sha256sum -c -
            mv "$dest.$ext.part" "$dest.$ext"
            return
        fi
    done
    return 1
}
fetch pom 053dc5be36c03495d157186588b73952f4098cb9890f75cbd6ee26e36fd83d04
fetch jar 2f4e879b00eed634d0e43353ecff80db4d5ce24b3b213d1e6053cb21b0ced10f
