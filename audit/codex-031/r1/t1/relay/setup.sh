#!/bin/bash
# Standard Robolectric jars. All test JVMs need JAVA_TOOL_OPTIONS=-Drobolectric.usePreinstrumentedJars=false
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
: "${RUNNER_TEMP:?}"
sed '/^cd .*sdk/,$d' audit/codex-030/r4/setup.sh | bash -eu
cd "$RUNNER_TEMP/sdk"
while read -r digest name; do
    version=${name#android-all-}
    if ! echo "$digest  $name" | sha256sum -c --status; then
        curl -fsSL "https://repo.maven.apache.org/maven2/org/robolectric/android-all/${version%.jar}/$name" -o "$name.part"
        echo "$digest  $name.part" | sha256sum -c -
        mv "$name.part" "$name"
    fi
done <"$d/SDK.sha256"
sha256sum -c "$d/SDK.sha256"
