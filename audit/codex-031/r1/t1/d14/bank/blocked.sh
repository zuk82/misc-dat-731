#!/bin/bash
# Args are left checkout, left and right classpath directories, new run and evidence directories.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
r=audit/codex-031/r1
git diff --exit-code 5deb91b -- app discovery
test "$(git -C "$1" rev-parse HEAD)" = "$(git rev-parse 2831849)"
mkdir "$4" "$5"
out=$(realpath "$4")
dest=$(realpath "$5")
for side in A B; do
    if [ "$side" = A ]; then ref=$2; else ref=$3; fi
    mkdir "$out/$side"
    cp "$ref/d1-classpath" "$out/$side/"
    ln -s "$(realpath "$ref/sdk")" "$out/$side/sdk"
done
export RUNNER_TEMP=$out/B
bash "$r/t1/kirim/harness.sh"
h=$RUNNER_TEMP/h
python3 -B "$d/../adapt.py" "$h"
python3 -B "$d/blocked.py" prepare "$h"
sed -i 's|^src=\$root/audit/codex-031/r1$|src=$RUNNER_TEMP/h|;s/ = 1512/ = 252/' "$h/t1/relay/pair.sh"
bash "$h/t1/relay/pair.sh" "$1" "$out/A"
cmp "$out/A/paired.cases" "$out/B/paired.cases"
cp "$out/B/"{pair,cost}.tsv "$dest/"
sha256sum "$out/B/paired.cases" |cut -d' ' -f1 >"$dest/order.sha256.txt"
for arm in A B; do
    grep -qx 'STATUS bank 1 0 0' "$out/$arm/paired.log"
    gzip -nc "$out/$arm/paired.jsonl" > "$dest/$arm.jsonl.gz"
done
python3 -B "$d/blocked.py" check "$dest/"{A,B}.jsonl.gz >"$dest/result.tsv"
cat "$dest/"{result,pair}.tsv
