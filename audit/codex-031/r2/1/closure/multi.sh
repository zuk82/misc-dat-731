#!/bin/bash
# Run immediately after order.sh with the same RUNNER_TEMP.
set -euo pipefail
base=$RUNNER_TEMP
w=$(head -1 "$base/extra.out")
a=audit/codex-031/r2/1
work=$(mktemp -d "$base/multi.XXXX")
sed -n '/^def add(/,/^if __import__/p' "$a/extra.py" | head -n -1 >"$work/cases.py"
sed -n '/^add(.history/,/^add(.recover/p' "$a/extra.py" >>"$work/cases.py"
python3 -c 'import json,sys;exec(open(sys.argv[1]).read())' "$work/cases.py" >"$work/cases"
export RUNNER_TEMP=$w R1_CASES=$work/cases R1_OUT=$work/results R1_SHA=$(git log -1 --format=%H -- app/src/main)
echo "$work" >"$base/extra-multi-log"
(cd app && java -ea -Xmx2g -Drobolectric.dependency.dir="$w/sdk" -cp "$w/probe:$(cat "$w/d1-classpath")" RunR4 Probe31 bank) >>"$base/extra-multi-log" 2>&1
cp "$base/extra-multi-log" "$work/extra.out"
python3 -B "$a/collect.py" "$work" extra
