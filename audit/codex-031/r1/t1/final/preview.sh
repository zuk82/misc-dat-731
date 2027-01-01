#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
mkdir "$1"
cp "$w/d1-classpath" "$1/"
ln -s "$(realpath "$w/sdk")" "$1/sdk"
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
bash "$f/../kirim/harness.sh"
h=$w/h
python3 -B "$f/../d14/adapt.py" "$h"
python3 -B "$h/instrument.py" "$w/src"
python3 -B "$h/t1/relay/click.py" "$w/src" >"$w/original.cases"
export R1_SHA=$(git rev-parse HEAD) R1_OUT=$w/preview.jsonl R1_CASES=$w/preview.cases
python3 -B "$f/preview.py" make "$w/src" >"$R1_CASES"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/src/*.kt)
bash "$w/run.sh" preview Probe31 bank
gzip -nc "$R1_OUT" >"$R1_OUT.gz"
python3 -B "$f/preview.py" check "$R1_OUT.gz" >"$w/preview.tsv"
