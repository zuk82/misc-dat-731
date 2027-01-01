#!/bin/bash
# C checkout. Supply a new destination. Only export synthetic markers and traces.
set -euo pipefail
l=$(cd "$(dirname "$0")" && pwd)
a=audit/codex-031
dst=${1:?new results path}
w=${RUNNER_TEMP:?}
test "$(git rev-parse HEAD)" = 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
git diff --exit-code HEAD -- app discovery tools
grep -qx 0 "$w/remaining.exit"
mkdir "$dst"
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test > "$dst/source"
cp "$w/remaining.exit" "$dst/gradle.exit"
tmp=$(mktemp -d "$w/validate.XXXXXX")
python3 -B tools/semantic17.py > "$tmp/semantic"
python3 -B "$l/join.py" summary > "$tmp/summary" 2>&1
grep -E '^(JUNIT (app|discovery|identities|CI86)|CH(23|24|25|26|27|28|29|30)[ -])' "$tmp/summary" > "$dst/semantic.txt"
sed -e "s|^k=.*|k=$dst|" -e "s|/tmp/check-|$tmp/check-|g" \
    -e 's|python3 -B "$a/junit.py"|python3 -B "'"$l"'/join.py" junit|' "$a/r1/t1/kirim/regression.sh" > "$tmp/gates.sh"
bash "$tmp/gates.sh"
test "$(grep -c ' 0$' "$dst/exit.txt")" = 10
python3 -B "$a/r1/legacy.py" "$dst/CH31.jsonl.gz" > "$dst/negative.txt"
cmp <(gzip -dc "$dst/methods.tsv.gz") <(gzip -dc "$a/results/regression/methods.tsv.gz")
grep -qx 'WO031 3172 of 3172 extra 0 CH31 unique 69 turns 75' "$dst/identity.txt"
