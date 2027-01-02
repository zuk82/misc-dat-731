#!/bin/bash
# Diagnostic for #88. Reuse both deterministic dispatch orders and full R4 oracle.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
t=$(mktemp -d "${RUNNER_TEMP:?}/nested.XXXXXXXX")
cp "$f"/schedule{.sh,.py,-fixed.sh} "$t/"
sed -i s/partialRace/nestedCommit2/g "$t/schedule.py"
bash "$t/schedule-fixed.sh" "$1"
python3 -B - "$1/timing.jsonl.gz" <<'PY'
import sys,gzip,json
sys.path.insert(0,'audit/codex-030/r4')
import score
rows=list(map(json.loads,gzip.open(sys.argv[1])))
assert __debug__ and len(rows)==2
for row in rows:
    assert row['case']=='nestedCommit2' and row['counts']=='101' and score.score(row)
    assert [e[2] for e in row['trace'] if e[1]=='budgetEnd']==['ACCEPTED']
PY
