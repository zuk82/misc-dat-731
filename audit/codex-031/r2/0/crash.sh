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
python3 "$d/crash.py" "$FILES"
sed '/^cd app/,$d;s/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" probe Probe31 bank
cp=$(cat "$w/d1-classpath")
cd app
runprobe(){ java -ea -Xmx2g -Drobolectric.dependency.dir="$w/sdk" -cp "$w/probe:$cp" RunR4 Probe31 bank; }
for who in active claimed; do
 export CASE20=$w/$who
 mkdir "$CASE20"
 echo '{"id":"P3-full-'$who'","mode":"full","history":true,"who":"'$who'"}' >"$R1_CASES"
 code=0
 READ20=no runprobe >"$CASE20/first.log" 2>&1 || code=$?
 test "$code" = 73
 cat "$CASE20/proof"
 READ20=yes runprobe >"$CASE20/next.log" 2>&1
done
