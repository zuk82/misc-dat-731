#!/bin/bash
# Two supplemental full-claimed controls. Use the harness copy created by checks.sh controls.
set -eu
h=$RUNNER_TEMP/p3
w=$RUNNER_TEMP/preclaim-src
export R1_OUT=$RUNNER_TEMP/preclaim.jsonl R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$h/instrument.py" "$w"
python3 -B "$h/t1/prepare.py" "$w"
python3 - "$w/Probe.kt" <<'PY'
from pathlib import Path
import sys,re
p=Path(sys.argv[1])
s=p.read_text().replace('for(shape in listOf("full","partial"))','for(shape in listOf("full"))')
s=re.sub('for\\(who in listOf\\("activity".*?\\)\\)', 'for(who in listOf("claimed"))',s)
line='                event("cut","full",expected.status)'
assert s.count(line)==1
s=s.replace(line,line+'''
                val opened = raw.getTask(expected.taskId)
                val available = StageChainCheckpointRepository(raw).latest(ctx)
                event("preclaim",opened == expected, ManagedPlan.admitted(ctx,expected),available.size,
                    JSONObject(expected.stageChainState).optBoolean("closed"),
                    prefs.currentChatHistoryScope()!=null,expected.status)
''')
p.write_text(s)
PY
export FILES=$(echo "$w"/*.kt)
bash "$RUNNER_TEMP/rights-extra/run.sh" preclaim Return31 startup
python3 -B - "$R1_OUT" <<'PY'
import json,sys
rows=list(map(json.loads,open(sys.argv[1])))
assert [r['id'] for r in rows]==['P3-full-false-claimed','P3-full-true-claimed']
for r,h in zip(rows,[False,True]):
    ev=r['events']
    assert [e[5:] for e in ev if e[1]=='preclaim']==[[True,True,1,False,h,'SUCCEEDED']]
    assert [e[5] for e in ev if e[1]=='committed']==[1]
    print(r['id'],'open, admitted, latest=1 before winning CAS')
PY
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$(dirname "$0")/closed.py" "$R1_OUT.gz"
