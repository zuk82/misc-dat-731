#!/bin/bash
# Run at root of chosen revision after R4/local.sh classpath, dedicated RUNNER_TEMP per checkout.
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
export R1_SHA=$(git rev-parse HEAD)
export R1_CASES="$RUNNER_TEMP/$1.cases"
export R1_OUT="$RUNNER_TEMP/$1.jsonl"
test ! -e "$R1_OUT"
test -s "$RUNNER_TEMP/d1-classpath"
python3 -B "$dir/bank.py" "${2:-open}" >"$R1_CASES"
if [[ -z "${SKIP:-}" ]]; then
  src="$RUNNER_TEMP/$1-src"
  python3 -B "$dir/instrument.py" "$src"
  export FILES=$(echo "$src"/*.kt)
fi
bash audit/codex-030/r4/run.sh "${CLASSES:-$1}" Probe31 "${3:-bank}"
