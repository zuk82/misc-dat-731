#!/usr/bin/env bash
# Disjoint suite partitions. No retry, result replacement or SDK filtering.
set -euo pipefail
out=app/build/test-results/testDebugUnitTest
saved=$(mktemp -d "${RUNNER_TEMP:?}/sqlite.XXXXXX")
args=(-I tools/ci-native-runtime.gradle --stacktrace --daemon --continue)
failed=0
./gradlew "${args[@]}" -PasuSqlitePartition=isolated :app:testDebugUnitTest || failed=1
cp "$out"/TEST-*.xml "$saved/"
test "$(find "$saved" -name 'TEST-*.xml' | wc -l)" -eq 3
./gradlew "${args[@]}" -PasuSqlitePartition=remaining :app:testDebugUnitTest :discovery:testDebugUnitTest || failed=1
for suite in "$saved"/TEST-*.xml; do
    test ! -e "$out/${suite##*/}"
    cp "$suite" "$out/"
done
exit "$failed"
