#!/bin/bash
# Preserve Gradle's Kotlin internal JVM names for instrumented production companions.
set -euo pipefail
src=$(dirname "$0")
test ! -e "$RUNNER_TEMP/$1.jsonl"
R1_OVERRIDE="$RUNNER_TEMP/$1-run.sh"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$R1_OVERRIDE"
export R1_OVERRIDE
sed "s|^bash audit/codex-030/r4/run.sh|bash \"\$R1_OVERRIDE\"|;s|^dir=.*|dir=$src|" "$src/probe.sh" >"$RUNNER_TEMP/$1-probe.sh"
bash "$RUNNER_TEMP/$1-probe.sh" "$@"
