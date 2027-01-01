set -eu
d=audit/codex-031/r2/0
base=${RUNNER_TEMP:?}
w=$(mktemp -d "$base/a.XXXXXX")
echo "$w"
cp "$base/d1-classpath" "$w/"
ln -s "$base/sdk" "$w/sdk"
export RUNNER_TEMP=$w R1_CASES=$w/cases R1_OUT=$w/results R1_SHA=8b72ed76ea240097a51c537e1afcf6f94040f910
bash audit/codex-031/r1/t1/kirim/harness.sh
python3 audit/codex-031/r1/t1/d14/adapt.py "$w/h"
python3 "$w/h/instrument.py" "$w/src"
export FILES="$w/src/Probe.kt"
python3 - "$FILES" >"$R1_CASES" <<'PY'
import json,sys,pathlib
p=pathlib.Path(sys.argv[1])
s=p.read_text().replace('sdk=[33]','sdk=[35]').replace('val text=take() ?: return false','if(lost && phase=="scan"){ event("lost"); return false }; val text=take() ?: return false').replace('private var ambiguous=false','private var lost=false; private var ambiguous=false').replace('ambiguous=who=="ambiguous"','lost=who=="lost"; ambiguous=who=="ambiguous"').replace('scan(a,listener)\n        snapshot()\n        phase="repeat"','scan(chat(),listener)\n        snapshot()\n        phase="repeat"')
p.write_text(s)
for mode in ['full','partial']:
 for who in ['active','lost','noop','claimed','race','ambiguous','rotate']:
  print(json.dumps(dict(id='P3-'+mode+'-'+who,mode=mode,history=True,who=who)))
PY
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" probe Probe31 bank
