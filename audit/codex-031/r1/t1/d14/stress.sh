#!/bin/bash
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
export R1_OUT="$w/stress.jsonl" R1_CASES="$w/stress.cases" R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$w/h/instrument.py" "$w/stress-src"
python3 -B "$d/stress.py" "$w/stress-src" "$R1_CASES"
export FILES=$(echo "$w/stress-src"/*.kt)
bash "$w/rights-extra/run.sh" stress Probe31 bank
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$d/stress.py" "$R1_OUT.gz"
