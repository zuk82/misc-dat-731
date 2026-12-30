#!/bin/bash
# Use with the project JDK 17/SDK 34 and an empty scratch directory.
set -euo pipefail
: "${RUNNER_TEMP:?}"
repo=https://repo.maven.apache.org/maven2
bash tools/ci-native-runtime.sh
file=org/json/json/20240303/json-20240303.jar
dest=$RUNNER_TEMP/asu-test-repo/$file
mkdir -p "$(dirname "$dest")" "$RUNNER_TEMP/sdk"
curl -fsSL "$repo/$file" -o "$dest"
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $dest" | sha256sum --check -
cd "$RUNNER_TEMP/sdk"
for v in 13-robolectric-9030017 15-robolectric-12650502 10-robolectric-5803371 14-robolectric-10818077; do
    f=android-all-instrumented-$v-i7.jar
    url=$repo/org/robolectric/android-all-instrumented/$v-i7/$f
    curl -fsSL "$url.sha512" -o "$f.sha512"
    curl -fsSL "$url" -o "$f"
    echo "$(cat "$f.sha512")  $f" | sha512sum --check -
done
