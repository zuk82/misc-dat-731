#!/bin/bash
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
w=$RUNNER_TEMP
arg=${1:-stamp}
test ! -e "$w/$arg"
export FILES="$d/Stamp31.kt"
if [[ $arg == sandbox ]]; then
    cp app/src/main/kotlin/com/example/asu/ExecutionControl.kt "$w/ExecutionControl.kt"
    python3 -B "$d/revision.py" "$w/ExecutionControl.kt"
    FILES+=" $w/ExecutionControl.kt"
    sha256sum "$w/ExecutionControl.kt" |cut -d' ' -f1
fi
bash audit/codex-030/r4/run.sh "$arg" Stamp31
grep '^STAMP ' "$w/$arg.log"
