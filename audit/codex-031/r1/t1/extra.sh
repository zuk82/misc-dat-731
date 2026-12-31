#!/bin/bash
# Same Gradle classpath and production overlays as reprobe.sh.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(dirname "$here")
w="${RUNNER_TEMP:?}/$1-extra"
export R1_OUT="$RUNNER_TEMP/$1.jsonl" R1_CASES="$RUNNER_TEMP/$1.cases" R1_SHA=$(git rev-parse HEAD)
test ! -e "$R1_OUT"
python3 -B "$root/instrument.py" "$w"
if [[ $2 == ui ]]; then
    python3 -B "$here/prepare.py" "$w"
    suite=(Return31 startup)
else
    python3 -B "$here/gaps.py" "$w" "$R1_CASES"
    suite=(Probe31 bank)
fi
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/' audit/codex-030/r4/run.sh >"$w/run.sh"
export FILES=$(echo "$w"/*.kt)
bash "$w/run.sh" "$1" "${suite[@]}"
