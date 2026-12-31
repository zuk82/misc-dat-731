#!/bin/bash
# Supplemental observation. Run only after kirim/checks.sh controls in a clean harness.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
h=$RUNNER_TEMP/p3
w=$RUNNER_TEMP/paired-cas-src
export R1_OUT=$RUNNER_TEMP/both.jsonl R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$h/instrument.py" "$w"
python3 -B "$h/t1/prepare.py" "$w"
python3 -B - "$w/Probe.kt" <<'PY'
from pathlib import Path
import sys,re
p=Path(sys.argv[1])
s=p.read_text().replace('for(shape in listOf("full","partial"))','for(shape in listOf("full"))')
s=re.sub('for\\(who in listOf\\("activity".*?\\)\\)', 'for(who in listOf("claimed"))',s)
def add(k,replacement):
    global s
    assert s.count(k)==1,k
    s=s.replace(k,replacement)
add('val watch=object:PlannerDao by raw {','''fun identity(row:PlannerEntity):String {
            val key = row.taskId + "/" + row.createdAt
            return java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
        val watch=object:PlannerDao by raw {''')
add('if(who=="claimed") event("committed",raw.commitSearch(expected,next))','''val opened=checkNotNull(raw.getTask(expected.taskId))
                val live=StageChainCheckpointRepository(raw).latest(ctx)
                event("preCas",identity(opened), opened==expected, ManagedPlan.admitted(ctx,opened),
                    live.size, JSONObject(opened.stageChainState).optBoolean("closed"),
                    prefs.currentChatHistoryScope()!=null,opened.status,live.single().requestSequence)
                event("committed",raw.commitSearch(expected,next))
                val won=checkNotNull(raw.getTask(expected.taskId))
                event("postCas",identity(won),won==next,ManagedPlan.admitted(ctx,won),
                    StageChainCheckpointRepository(raw).latest(ctx).size,
                    JSONObject(won.stageChainState).optBoolean("closed"),
                    prefs.currentChatHistoryScope()!=null,won.status)''')
add('event("row",row.status','event("task",identity(row))\n            event("row",row.status')
p.write_text(s)
PY
export FILES=$(echo "$w"/*.kt)
bash "$RUNNER_TEMP/rights-extra/run.sh" both Return31 startup
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$d/witness.py" "$R1_OUT.gz"
python3 -B "$d/../kirim/closed.py" "$R1_OUT.gz"
