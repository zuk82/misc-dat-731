#!/bin/bash
set -eu
h=$RUNNER_TEMP/h
w=$RUNNER_TEMP/p4-src
export R1_OUT=$RUNNER_TEMP/p4.jsonl R1_SHA=$(git rev-parse HEAD) R1_CASES=$RUNNER_TEMP/p4.cases
test ! -e "$R1_OUT"
python3 -B "$h/instrument.py" "$w"
python3 -B "$h/bank.py" open |grep '"P4[ab]"' >"$R1_CASES"
export FILES=$(echo "$w"/*.kt)
bash "$RUNNER_TEMP/rights-extra/run.sh" p4 Probe31 bank
PYTHONPATH="$h" python3 -B - "$R1_OUT" <<'PY'
import sys,score
cases=[r for r in score.public if r['id'] in ('P4a','P4b')]
assert len(cases)==2
for r,b in zip(score.load(sys.argv[1],cases),cases):
    print(r['id'],score.check(r,b),score.metrics(r))
    assert score.check(r,b)=='ok'
PY
