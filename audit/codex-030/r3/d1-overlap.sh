#!/usr/bin/env bash
# Requires the output of :app:printD1Classpath after compiling unit tests.
set -euo pipefail
work=$(mktemp -d "${RUNNER_TEMP:?}/overlap.XXXXXX")
echo "$work"
cp=$(cat "$RUNNER_TEMP/d1-classpath")
main=$(tr : '\n' <<<"$cp" | grep '/runtime_app_classes_jar/.*/classes.jar$')
lib="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
compiler=$(find "$lib"/org.jetbrains.kotlin/kotlin-compiler-embeddable/1.9.24 "$lib"/org.jetbrains.intellij.deps/trove4j "$lib"/org.jetbrains.kotlin/kotlin-script-runtime/1.9.24 -name '*.jar' | paste -sd:)
python3 -B audit/codex-030/r3/d1-overlap.py "$work"
java -Xmx1g -cp "$compiler:$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$main" -classpath "$cp" -d "$work" "$work/D1OverlapTest.kt"
cd app
java -ea -Xmx1g -Drobolectric.dependency.dir="$RUNNER_TEMP/deps" -cp "$work:$cp" org.junit.runner.JUnitCore com.example.asu.chat.D1OverlapTest >"$work/overlap.log" 2>&1
