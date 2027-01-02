#!/bin/bash
set -eu
d=$(cd "$(dirname "$0")" && pwd)
w=$RUNNER_TEMP/$1-src
export R1_OUT="$RUNNER_TEMP/$1.jsonl" R1_CASES="$RUNNER_TEMP/$1.cases" R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$d/../../instrument.py" "$w"
python3 -B "$d/click.py" "$w" >"$R1_CASES"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/*.kt)
bash "$w/run.sh" "$1" Probe31 bank
