#!/bin/bash
# Run from the checkout containing this kit. Never change the candidate or a shared branch.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
test ! -e "${1:?new worktree path}"
git worktree add --detach "$1" 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
cd "$1"
test -z "$(git status --porcelain)"
cp "$d/ControlPeer31.kt" app/src/debug/kotlin/com/example/asu/
cp "$d/Owner31Test.kt" app/src/androidTest/kotlin/com/example/asu/
sed -i '/<application>/a\        <service android:name=".ControlPeer31" android:exported="false" android:process=":lease_fixture" />' app/src/debug/AndroidManifest.xml
git diff --exit-code -- app/src/main
git status --short
