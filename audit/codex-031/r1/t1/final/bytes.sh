#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
d=$RUNNER_TEMP/net-bytes
mkdir "$d"
python3 -B "$f/../../transport.py" "$d"
python3 -B "$f/bytes.py" prepare "$d"
export R1_SHA=$(git rev-parse HEAD) R1_OUT=$d/bytes.jsonl R1_CASES=$d/transport.cases
FILES="$d/Transport.kt" bash audit/codex-030/r4/run.sh bytes Transport31 bank
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$f/../assess.py" net "$R1_OUT.gz" >"$d/score.tsv"
python3 -B "$f/bytes.py" check "$R1_OUT.gz" >"$d/bytes.tsv"
