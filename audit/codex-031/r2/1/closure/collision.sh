#!/bin/bash
set -euo pipefail
w=$RUNNER_TEMP
t=app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt
export FILES="$w/CollisionProbe.kt"
python3 - "$t" "$FILES" <<'PY'
import sys
from pathlib import Path
def bucket(s):
    h=0
    for c in s:h=(h*31+ord(c))%256
    return h
other=next('independent-'+str(i) for i in range(10000) if bucket('independent-'+str(i))==bucket('r3-root'))
print(other,bucket(other),bucket('r3-root'))
s=Path(sys.argv[1]).read_text()
assert s.count('"r3-other"')==1
Path(sys.argv[2]).write_text(s.replace('"r3-other"','"'+other+'"').replace('Continuity30Test','CollisionProbe'))
PY
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh > "$w/collision-run.sh"
bash "$w/collision-run.sh" collision CollisionProbe reserved_D0
sed -n 's/^CONT30\t//p' "$w/collision.log" >"$w/collision.jsonl"
python3 - "$w/collision.jsonl" <<'PY'
import json,sys
d=json.load(open(sys.argv[1]))
print(d['id'],[(e['k'],e['v'][:12]) for e in d['trace'] if e['k'] in ('offerChat','returned','priority','gate','observed','take')])
PY
