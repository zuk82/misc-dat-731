#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
mkdir "$1"
cp "$w/d1-classpath" "$1/"
ln -s "$(realpath "$w/sdk")" "$1/sdk"
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
python3 -B "$f/schedule.py" "$w/src"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/src/*.kt)
rc=0
bash "$w/run.sh" timing Outer30Test inlineFirst independentWriter || rc=$?
test -f "$w/timing.log"
grep -E '^STATUS|^TEST|received ... expected' "$w/timing.log" >"$w/result.txt"
grep '^OUTER30' "$w/timing.log" | cut -f2- |gzip -nc >"$w/timing.jsonl.gz"
cat "$w/result.txt"
exit "$rc"
