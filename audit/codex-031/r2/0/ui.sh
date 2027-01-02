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
python3 "$d/ui.py" "$FILES" >"$R1_CASES"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" probe Probe31 bank
