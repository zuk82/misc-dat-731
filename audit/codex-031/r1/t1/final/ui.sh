#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
mkdir "$1"
cp "$RUNNER_TEMP/d1-classpath" "$1/"
ln -s "$(realpath "$RUNNER_TEMP/sdk")" "$1/sdk"
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
bash "$f/../kirim/harness.sh"
h=$w/h
python3 -B "$f/../d14/adapt.py" "$h"
sed -i '/^        suspend fun snapshot()/i\        settled(app)' "$h/Probe.kt"
sed -i '/python3 .*prepare.py/a\    python3 -B "$here/final/ui.py" prepare "$w"' "$h/t1/extra.sh"
bash "$h/t1/extra.sh" corrected ui
gzip -nc "$w/corrected.jsonl" >"$w/corrected.jsonl.gz"
rc=0
python3 -B "$f/../assess.py" ui "$w/corrected.jsonl.gz" >"$w/legacy.tsv" 2>"$w/err" || rc=$?
test "$rc" = 1
grep -Fx "AssertionError: ['P3-full-false-claimed', 'P3-full-true-claimed']" "$w/err"
python3 -B "$f/ui.py" check "$w/corrected.jsonl.gz" >"$w/corrected.tsv"
