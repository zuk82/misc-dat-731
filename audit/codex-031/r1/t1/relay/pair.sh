#!/bin/bash
# Start from the candidate checkout. The two classpaths must point to distinct worktrees.
set -euo pipefail
a=$(cd "${1:?2831849 checkout}" && pwd)
left=$(cd "${2:?baseline RUNNER_TEMP}" && pwd)
right=${RUNNER_TEMP:?}
root=$(pwd)
src=$root/audit/codex-031/r1
test "$(git -C "$a" rev-parse HEAD)" = "$(git rev-parse 2831849)"
test -z "$(git -C "$a" status --porcelain -- app discovery)"
test -z "$(git status --porcelain -- app discovery)"
export R1_SYNC="$right/alternating"
mkdir "$R1_SYNC"
for arm in 0 1; do
    if [[ $arm == 0 ]]; then work=$a; out=$left; else work=$root; out=$right; fi
    grep -qF "$work/app/build/" "$out/d1-classpath"
    (cd "$work"; RUNNER_TEMP=$out R1_ARM=$arm bash "$src/reprobe.sh" paired cost) >"$out/paired.out" 2>&1 &
    jobsByArm[$arm]=$!
done
wait "${jobsByArm[0]}"
wait "${jobsByArm[1]}"
test "$(find "$R1_SYNC" -type f | wc -l)" = 1512
python3 -B "$src/pair.py" "$left/paired.jsonl" "$right/paired.jsonl" >"$right/pair.tsv"
python3 -B "$src/score.py" cost "$left/paired.jsonl" "$right/paired.jsonl" >"$right/cost.tsv"
