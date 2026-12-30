#!/bin/bash
# From repository root. RUNNER_TEMP must contain the pinned test artifacts.
set -euo pipefail
: "${RUNNER_TEMP:?}"
R=audit/codex-030/r4
G=(-I tools/ci-native-runtime.gradle -I "$R/local.gradle" --max-workers=3 --daemon
   -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process)
if [[ ${OFFLINE:-0} == 1 ]]; then G+=(--offline); fi
case "$1" in
classpath)
    ./gradlew "${G[@]}" -I audit/codex-030/r3/d1-classpath.gradle :app:bundleDebugClassesToRuntimeJar :app:generateDebugUnitTestConfig :app:printD1Classpath ;;
targeted)
    ./gradlew "${G[@]}" :app:testDebugUnitTest --tests '*Outer30Test' --tests '*WriterFence30Test' \
        --tests '*Challenge29Test' --tests '*Challenge30Test' --tests '*Codec30Test' \
        --tests '*Continuity30Test' --tests '*Guard29Test' --tests '*Guard30Test' \
        --tests '*Handoff30Test' --tests '*Publication30Test' --tests '*PublicationGuard30Test' \
        --tests '*PackageDependencyArchitectureTest' --tests '*SearchEvaluationTest'
    ;;
regression)
    # Same two partitions and duplicate-file guard as tools/ci-regression.sh.
    out=app/build/test-results/testDebugUnitTest
    saved=$(mktemp -d "$RUNNER_TEMP/sqlite.XXXXXX")
    echo "isolated=$saved"
    failed=0
    ./gradlew "${G[@]}" --continue -PasuSqlitePartition=isolated :app:testDebugUnitTest || failed=1
    cp "$out"/TEST-*.xml "$saved/"
    test "$(find "$saved" -name 'TEST-*.xml' | wc -l)" -eq 3
    ./gradlew "${G[@]}" --continue -PasuSqlitePartition=remaining :app:testDebugUnitTest :discovery:testDebugUnitTest || failed=1
    for suite in "$saved"/TEST-*.xml; do
        test ! -e "$out/${suite##*/}"
        cp "$suite" "$out/"
    done
    python3 -B tools/semantic17.py
    python3 -B tools/ci-summary.py
    exit "$failed" ;;
build)
    ./gradlew "${G[@]}" --continue :app:assembleDebug :app:compileReleaseKotlin \
       :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest \
       :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
    python3 -B tools/lint-index.py ;;
*) exit 2 ;;
esac
