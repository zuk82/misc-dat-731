#!/bin/bash
# Offline Kotlin typecheck against the actual candidate and Android framework API.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
cp=$(cat "$w/d1-classpath")
main=$(tr : '\n' <<<"$cp" | grep '/runtime_app_classes_jar/.*/classes.jar$')
lib=$GRADLE_USER_HOME/caches/modules-2/files-2.1
compiler=$(find "$lib"/org.jetbrains.kotlin/kotlin-compiler-embeddable/1.9.24 "$lib"/org.jetbrains.intellij.deps/trove4j "$lib"/org.jetbrains.kotlin/kotlin-script-runtime/1.9.24 -name '*.jar' | paste -sd:)
out=$(mktemp -d "$w/peer.XXXXXX")
java -Xmx2g -cp "$compiler:$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$main" -classpath "$ANDROID_HOME/platforms/android-34/android.jar:$cp" -d "$out" "$d"/*.kt
test -s "$out/com/example/asu/ControlPeer31.class"
test -s "$out/com/example/asu/Owner31Test.class"
echo "Kotlin 1.9.24 SDK 34 peer and owner compile OK. Android IPC NOT_VERIFIED"
