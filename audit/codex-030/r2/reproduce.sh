#!/usr/bin/env bash
# Execute at the repository root, with the SDK, JDK and temporary debug key ready.
set -euo pipefail
A=audit/codex-030/r2
: "${RUNNER_TEMP:?Use a new output directory outside the checkout}"
mkdir -p "$RUNNER_TEMP"
sha256sum -c "$A/FREEZE.sha256"
bash tools/ci-native-runtime.sh
xml=app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Publication30Test.xml
gradle_args=(-I tools/ci-native-runtime.gradle --daemon --max-workers=3)
case "${1:-candidate}" in
baseline)
    # Run this in a separate checkout of the handoff. Use a new detached worktree for #83.
    base="$RUNNER_TEMP/comparison-83"
    git worktree add --detach "$base" 6dba51601ae3d292e1fa7463a6fb8579d23e1406
    fixture=app/src/test/kotlin/com/example/asu/chat/Publication30Test.kt
    cp "$fixture" "$base/$fixture"
    for split in dev reserved; do
        # The old implementation is expected to fail the new stale-payload assertions.
        if (cd "$base" && ./gradlew "${gradle_args[@]}" :app:testDebugUnitTest --tests "*Publication30Test.${split}_*"); then
            echo "Unexpected baseline JUnit success" >&2
            exit 1
        fi
        python3 -B "$A/oracle.py" "$base/$xml" "$RUNNER_TEMP/base-$split.jsonl" >"$RUNNER_TEMP/base-$split.txt"
        diff -u "$A/base-$split.txt" "$RUNNER_TEMP/base-$split.txt"
    done
    ;;
candidate)
    ./gradlew "${gradle_args[@]}" :app:testDebugUnitTest --tests '*Publication30Test*' \
        --tests '*PublicationGuard30Test' --tests '*Guard30Test' --tests '*Guard29Test' \
        --tests '*PackageDependencyArchitectureTest' --tests '*Challenge30Test*' --tests '*Challenge29Test*'
    python3 -B "$A/oracle.py" "$xml" "$RUNNER_TEMP/new.jsonl" >"$RUNNER_TEMP/new.txt"
    diff -u "$A/first.txt" "$RUNNER_TEMP/new.txt"
    python3 tools/ch30.py all "$RUNNER_TEMP/ch30.jsonl"
    python3 tools/ch29.py >"$RUNNER_TEMP/ch29.tsv"
    bash tools/ci-regression.sh
    python3 tools/semantic17.py
    python3 tools/ci-summary.py
    ./gradlew "${gradle_args[@]}" :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin \
        :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
    python3 tools/lint-index.py
    ;;
*) exit 2 ;;
esac
