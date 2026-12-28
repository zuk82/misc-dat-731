#!/usr/bin/env bash
# Run from the latest documentation checkout. Use a fresh, private directory.
set -eu
base=$(pwd)
here=$base/audit/codex-025
dest=$(mktemp -d "${TMPDIR:-/tmp}/asu25.XXXXXXXX")
echo "$dest"
test "$(getconf CLK_TCK)" = 100
javac -d "$dest" "$here/Measure25.java"
for dir in baseline candidate; do
    ref=a49a4cf1551e5f657e212dcc6d363d0697fc08e8
    if [[ $dir == candidate ]]; then ref=bcd3406a4c63b07f87f55057f0c4c7e51b0a97e1; fi
    git worktree add --detach "$dest/$dir" "$ref"
    (
        cd "$dest/$dir"
        cp "$here/Matrix25.kt" app/src/test/kotlin/com/example/asu/chat/
        ./gradlew --offline --daemon --max-workers=3 -I "$here/cp25.gradle" -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*.Matrix25'
    )
done
# No Gradle builds during the measured rounds.
for i in 1 2 3 4; do
    case $i in 1|4) dirs='baseline candidate';; *) dirs='candidate baseline';; esac
    for dir in $dirs; do
        java -Xms384m -Xmx384m -XX:ActiveProcessorCount=2 -cp "$dest:$(cat "$dest/$dir.cp")" Measure25 > "$dest/$dir-$i.txt"
    done
done
