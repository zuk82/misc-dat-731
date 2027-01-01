#!/bin/bash
# Run in a clean checkout of C after relay/setup.sh and local.sh classpath.
set -euo pipefail
test "$(git rev-parse HEAD)" = 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
git diff --exit-code HEAD -- app discovery tools
export CH31_OUT="${RUNNER_TEMP:?}/reg.jsonl"
test ! -e "$CH31_OUT"
for module in app discovery; do test ! -d "$module/build/test-results/testDebugUnitTest"; done
./gradlew -I tools/ci-native-runtime.gradle -I audit/codex-030/r4/local.gradle --max-workers=3 --daemon \
  -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process --offline --continue \
  -PasuSqlitePartition=remaining :app:testDebugUnitTest :discovery:testDebugUnitTest
test -s "$CH31_OUT"
