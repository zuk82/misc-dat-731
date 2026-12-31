#!/bin/bash
# Independent zero-budget producer like Outer30Test. Keep initial Chat failures.
set -eu
d=$(cd "$(dirname "$0")" && pwd)
w=$RUNNER_TEMP/$1-src
python3 -B "$d/instrument.py" "$w"
sed -i 's/for(shape in listOf("full","partial"))/for(shape in listOf("partial"))/;s/try { app.handleMessage(goal,ctx,listener) } catch(_:Cut) { event("interrupted") }/event("producer","managed")/;s/event("fixture","no Chat claim")/event("plan","no repairs or checks")/' "$w/Probe.kt"
export R1_OUT="$RUNNER_TEMP/$1.jsonl" R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/*.kt)
bash "$w/run.sh" "$1" Probe31 startup
