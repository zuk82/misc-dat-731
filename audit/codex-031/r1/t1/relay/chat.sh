#!/bin/bash
# Only the Chat producer, no fallback to ManagedPlan. Wait for launched follow-ups before teardown.
set -eu
d=$(cd "$(dirname "$0")/../.." && pwd)
w=$RUNNER_TEMP/$1-src
export R1_OUT="$RUNNER_TEMP/$1.jsonl" R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$d/instrument.py" "$w"
python3 - "$w/Probe.kt" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1])
s=p.read_text()
i=s.index('        if(events.none { it.getString(1)=="cut" })')
j=s.index('        suspend fun snapshot()',i)
s=s[:i]+'''        settled(app)
        event("settled")
        if(events.none { it.getString(1)=="cut" }) {
            event("fixture","no Chat claim",raw.getAllTasks().map { it.status })
            return
        }
'''+s[j:]
p.write_text(s)
PY
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/*.kt)
bash "$w/run.sh" "$1" Probe31 startup
