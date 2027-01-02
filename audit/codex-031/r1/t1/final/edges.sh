#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
export R1_SHA=$(git rev-parse HEAD) R1_OUT=$w/edges.jsonl R1_CASES=$w/edges.cases
test ! -e "$R1_OUT"
python3 -B "$f/edges.py" cases >"$R1_CASES"
SKIP=1 bash "$w/run.sh" preview Probe31 bank
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$f/edges.py" check "$R1_OUT.gz" >"$w/edges.tsv"
