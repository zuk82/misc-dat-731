#!/bin/bash
# Usage: bash audit/codex-031/run.sh dev /absolute/trace.jsonl
set -euo pipefail
export CH31_OUT=${2:?}
test ! -e "$CH31_OUT"
args=()
case "$1" in
 dev) tests=(development controls);;
 reserve) tests=(reserved);;
 all) tests=(development controls reserved);;
 *) tests=("$1");;
esac
for name in "${tests[@]}"; do args+=(--tests "*Challenge31Test.$name"); done
./gradlew -I tools/ci-native-runtime.gradle -I audit/codex-030/r4/local.gradle --max-workers=3 --daemon \
  -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process \
  :app:testDebugUnitTest --rerun "${args[@]}"
