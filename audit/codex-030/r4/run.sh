#!/bin/bash
set -euo pipefail
: "${RUNNER_TEMP:?}"
W="$RUNNER_TEMP"
name=$1
shift
t=app/src/test/kotlin/com/example/asu/chat
cp=$(cat "$W/d1-classpath")
main=$(tr : '\n' <<<"$cp" | grep '/runtime_app_classes_jar/.*/classes.jar$')
lib="$GRADLE_USER_HOME/caches/modules-2/files-2.1"
compiler=$(find "$lib"/org.jetbrains.kotlin/kotlin-compiler-embeddable/1.9.24 "$lib"/org.jetbrains.intellij.deps/trove4j "$lib"/org.jetbrains.kotlin/kotlin-script-runtime/1.9.24 -name '*.jar' | paste -sd:)
mkdir -p "$W/$name"
if [[ -z "${SKIP:-}" ]]; then
java -Xmx2g -cp "$compiler:$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$main" -classpath "$cp" -d "$W/$name" ${FILES:-$t/Outer*kt} >$W/$name-compile.log 2>&1 || { tail -30 $W/$name-compile.log; exit 1; }
fi
javac -cp "$cp" -d "$W/$name" audit/codex-030/r4/RunR4.java
cd app
java -ea -Xmx2g -Drobolectric.dependency.dir="$W/sdk" -cp "$W/$name:$cp" RunR4 "$@" >"$W/$name.log" 2>&1 || { grep -E '^TEST|^java.lang|^Caused by:|^STATUS' "$W/$name.log" | tail -35; exit 1; }
grep '^STATUS' $W/$name.log
