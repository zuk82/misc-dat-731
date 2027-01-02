#!/bin/bash
# Reuse only the public transport, gaps and open fixtures. Keep original assessors.
set -euo pipefail
f=audit/codex-031/r1/t1/final
w=${RUNNER_TEMP:?}
bash "$f/../kirim/harness.sh"
h=$w/h
python3 -B "$f/../d14/adapt.py" "$h"
sed -i 's/sdk=\[33\]/sdk=[35]/' "$h/Probe.kt"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
sed -i "s|audit/codex-030/r4/run.sh|$w/run.sh|g" "$h/t1/final/bytes.sh"
bash "$h/t1/final/bytes.sh"
bash "$h/t1/extra.sh" rights gaps
python3 -B "$h/t1/assess.py" gaps "$w/rights.jsonl" >"$w/rights.tsv"
export R1_CASES="$w/open.cases" R1_OUT="$w/open.jsonl" R1_SHA=$(git rev-parse HEAD)
python3 -B "$h/bank.py" open >"$R1_CASES"
export FILES=$(echo "$w/rights-extra"/*.kt)
bash "$w/rights-extra/run.sh" public Probe31 bank
python3 -B "$h/score.py" open "$R1_OUT" >"$w/open.tsv"
