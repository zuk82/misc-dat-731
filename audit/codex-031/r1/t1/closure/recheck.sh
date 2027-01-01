#!/bin/bash
# A single independent R4 check after the first schedule missed its release deadline.
# Keep first.jsonl.gz, partialRace FAIL and the original 1500 ms limit unchanged.
set -euo pipefail
x=${1:?first disable worktree parent}
out=${2:?new directory}
mkdir "$out"
cmp "$x/d1-classpath" "$RUNNER_TEMP/d1-classpath"
(cd "$x/tree"; git diff --exit-code HEAD -- app/src/test; git diff --name-only -z | xargs -0 sha256sum) > "$out/patch.sha256"
l=$(cd "$(dirname "$0")" && pwd)
cmp <(head -2 "$l/attempt/status.txt") "$out/patch.sha256"
w=$(mktemp -d "$RUNNER_TEMP/recheck.XXXXXX")
cp -r "$x/disabled" "$x/d1-classpath" "$w/"
ln -s "$RUNNER_TEMP/sdk" "$w/sdk"
export RUNNER_TEMP=$w SKIP=1
r=audit/codex-030/r4
head -5 "$l/attempt/status.txt" > "$out/status.txt"
echo 'R4 recheck, original 55/56 kept in attempt/' >> "$out/status.txt"
code=0
bash "$r/run.sh" disabled Outer30Test >> "$out/status.txt" || code=$?
cp "$w/disabled.log" "$w/outer.log"
python3 -B "$r/traces.py" "$w/outer.log" "$out/rollback.jsonl.gz" >> "$out/status.txt"
python3 -B audit/codex-031/r4.py "$out/rollback.jsonl.gz" >> "$out/status.txt" || code=1
bash "$r/run.sh" disabled WriterFence30Test >> "$out/status.txt"
grep '^FENCE30|' "$w/disabled.log" >> "$out/status.txt"
sed -i 's/ *$//' "$out/status.txt"
cat "$out/status.txt"
exit "$code"
