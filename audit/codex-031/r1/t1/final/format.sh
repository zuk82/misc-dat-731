#!/bin/bash
# Profiling only. Run on 909887b application and retain the existing serializer as return value.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
test "$(git rev-parse HEAD:app/src/main)" = "$(sed -n '2p' "$f/CANDIDATE2.txt")"
mkdir "$1"
cp "$RUNNER_TEMP/d1-classpath" "$1/"
ln -s "$(realpath "$RUNNER_TEMP/sdk")" "$1/sdk"
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
bash "$f/../kirim/harness.sh"
python3 -B "$f/../d14/adapt.py" "$w/h"
python3 -B "$w/h/instrument.py" "$w/src"
export R1_SHA=$(git rev-parse HEAD) R1_OUT=$w/format.jsonl R1_CASES=$w/format.cases
python3 -B "$f/../../bank.py" cost|grep -- '-project-'|sed -n '1,12p' >"$R1_CASES"
python3 -B "$f/format.py" adapt "$w/src"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/src/*.kt)
bash "$w/run.sh" study Probe31 bank
test "$(wc -l < "$R1_OUT")" -eq 12
grep '^FORMAT31' "$w/study.log" |gzip -n >"$w/format.tsv.gz"
python3 -B "$f/format.py" check "$w/format.tsv.gz"
