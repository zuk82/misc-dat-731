set -eu
d=audit/codex-031/r2/0
f=audit/codex-031/r1/t1/final
base=${RUNNER_TEMP:?}
w=$(mktemp -d "$base/b.XXXXXX")
echo "$w"
cp "$base/d1-classpath" "$w/"
ln -s "$base/sdk" "$w/sdk"
export RUNNER_TEMP=$w R1_CASES=$w/cases R1_OUT=$w/results R1_SHA=8b72ed76ea240097a51c537e1afcf6f94040f910
bash "$f/../kirim/harness.sh"
python3 "$f/../d14/adapt.py" "$w/h"
python3 "$w/h/instrument.py" "$w/src"
python3 "$w/h/t1/relay/click.py" "$w/src" >/dev/null
python3 "$f/preview.py" make "$w/src" >/dev/null
sed -i 's/sdk=\[33\]/sdk=[35]/' "$w/src/Probe.kt"
python3 - "$d/bank.tsv" >"$R1_CASES" <<'PY'
import csv,json,sys
for k,l,x,*_ in list(csv.reader(open(sys.argv[1]),delimiter='\t'))[1:]:
 if l=='multi':continue
 print(json.dumps(dict(id=('click-' if l in ['activity','fragment'] else '')+k,lane='main' if l=='off' else l,input=x,mode='off' if l=='off' else 'ok',answer='')))
PY
export FILES="$w/src/Probe.kt"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" probe Probe31 bank
