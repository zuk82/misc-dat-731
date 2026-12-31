#!/bin/bash
# Run in the candidate checkout. Always supply a new output directory per attempt.
set -euo pipefail
a=audit/codex-031
r=audit/codex-030/r4
w=${RUNNER_TEMP:?}
dst=$2
mkdir "$dst"
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test >"$dst/source"
case "$1" in
target)
    opts=(-I tools/ci-native-runtime.gradle -I "$r/local.gradle" --max-workers=3 --daemon
          -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process)
    [[ ${OFFLINE:-0} = 1 ]] && opts+=(--offline)
    ./gradlew "${opts[@]}" :app:testDebugUnitTest --tests '*Challenge28Test.uncertain' \
        --tests '*ExecutionControlTest' --tests '*WriterFence30Test' --tests '*Review005Test' \
        --tests '*Conversation31Test' --tests '*PackageDependencyArchitectureTest' \
        --tests '*SearchEvaluationTest' --tests '*Outer30Test'
    python3 -B "$a/junit.py" "$dst" app/build/test-results/testDebugUnitTest > "$dst/identity.txt"
    gzip -cd "$dst/methods.tsv.gz" |grep 'Challenge28Test.*uncertain'
    ;;
regression)
    export CH31_OUT="$w/reg.jsonl"
    test ! -e "$CH31_OUT"
    code=0
    bash "$r/local.sh" regression || code=$?
    echo "$code" >"$dst/gradle.exit"
    # Reuse the previous exact inventory tool. Outputs and temporary paths only.
    tmp=$(mktemp -d "$w/validate.XXXXXX")
    sed -e "s|^k=.*|k=$dst|" -e "s|/tmp/check-|$tmp/check-|g" "$a/r1/t1/kirim/regression.sh" >"$tmp/gates.sh"
    bash "$tmp/gates.sh"
    python3 -B "$a/r1/legacy.py" "$CH31_OUT" > "$dst/negative.txt"
    test "$code" = 0
    test "$(grep -c ' 0$' "$dst/exit.txt")" = 10
    grep -q '^WO031 3172 of 3172 extra 0 CH31 unique 69 turns 75$' "$dst/identity.txt"
    ;;
rollback)
    log=$(mktemp "$w/rollback.XXXXXX")
    bash "$a/rollback.sh" "${3:?tested SHA}" |tee "$log"
    grep -E '^(STATUS|FENCE30|DISABLED31|rollback|56 traces)' "$log" |sed 's/ *$//' >"$dst/status.txt"
    cp "$(sed -n 's/^output=//p' "$log")/rollback.jsonl.gz" "$dst/"
    ;;
*) exit 2;;
esac
