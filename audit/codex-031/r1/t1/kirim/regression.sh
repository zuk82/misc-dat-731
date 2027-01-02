a=audit/codex-031
r=$a/r1
k=$r/t1/kirim/reg/final
mkdir -p $k
app=app/build/test-results/testDebugUnitTest
dis=discovery/build/test-results/testDebugUnitTest
check_gate() {
  local label=$1
  shift
  "$@" > /tmp/check-$label 2>&1
  echo "$label $?" >>$k/exit.txt
}
check_gate junit python3 -B "$a/junit.py" "$k" "$app" "$dis"
cp /tmp/check-junit "$k/identity.txt"
check_gate ch31 python3 -B "$a/check.py" "$RUNNER_TEMP/reg.jsonl"
gzip -nc "$RUNNER_TEMP/reg.jsonl" > "$k/CH31.jsonl.gz"
check_gate traces python3 -B audit/codex-030/r4/traces.py "$app"/TEST-*Outer30Test.xml "$k/regression.jsonl.gz"
check_gate r4 python3 -B "$a/r4.py" "$k/regression.jsonl.gz"
check_gate ch23 python3 -B "$a/ch23.py" "$app"
for n in 28 29 30;do check_gate ch$n python3 -B tools/ch$n.py;done
check_gate r2 python3 -B audit/codex-030/r2/oracle.py "$app"/TEST-*Publication30Test.xml
check_gate r3 python3 -B audit/codex-030/r3/oracle.py "$app"/TEST-*Continuity30Test.xml
python3 -B - "$k" <<'PY'
import sys,gzip,json,pathlib
p=pathlib.Path(sys.argv[1])
def methods(path):return set(gzip.open(path,'rt').read().splitlines())
actual=methods(p/'methods.tsv.gz')
old=methods('audit/codex-031/results/regression/methods.tsv.gz')
rows=list(map(json.loads,gzip.open(p/'CH31.jsonl.gz','rt')))
with open(p/'identity.txt','a') as f:print('WO031',len(actual&old),'of',len(old),'extra',len(actual-old),'CH31 unique',len({r['id'] for r in rows}),'turns',sum(e[1]=='turn' for r in rows for e in r['events']),file=f)
PY
cat "$k"/{exit,identity}.txt
