#!/bin/bash
set -eu
w=$RUNNER_TEMP/$1-net
mkdir "$w"
python3 -B "$(dirname "$0")/transport.py" "$w"
export R1_OUT="$w/transport.jsonl" R1_CASES="$w/transport.cases" R1_SHA=$(git rev-parse HEAD)
FILES="$w/Transport.kt" bash audit/codex-030/r4/run.sh "$1-transport" Transport31 bank
python3 - "$R1_OUT" <<'PY'
import json,sys
rows=[json.loads(s) for s in open(sys.argv[1])]
assert len(rows)==9
for r in rows:
    ev=r['events']
    req=[e[5:] for e in ev if e[1]=='model']
    http=[e[5] for e in ev if e[1]=='http']
    ad=[e[5:] for e in ev if e[1]=='adapter']
    print(r['id'],[p for p,q,s in req],sum(len((q+s).encode()) for p,q,s in req),len(ad),[u.split('/')[2] for u in http],sum(len(u.encode()) for u in http),
          'sensitive',any(v in str(req+ad+http) for v in ['Rahasia993','91 tambah 2']),'links',sum(e[1]=='chat' and 'https://' in e[5] for e in ev))
PY
