#!/bin/bash
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
root=$1
dest=$2
mkdir "$dest"
test "$(find "$root/B/alternating" -type f|wc -l)" = 1512
cp "$root/B/"{pair,cost}.tsv "$dest/"
for i in A B;do
    side=base; [[ $i = B ]] && side=t1
    src=$root/$i
    grep -qx 'STATUS bank 1 0 0' "$src/paired.log"
    test "$(wc -l < "$src/paired.jsonl")" = 756
    gzip -nc "$src/paired.jsonl" >"$dest/$side.jsonl.gz"
    if test -f "$src/pause.txt";then cp "$src/pause.txt" "$dest/$side.pause.txt";fi
    cat "$src/revision" >"$dest/$side.source"
    head -1 "$src/paired.jsonl" | python3 -c 'import json,sys;print(json.load(sys.stdin)["sha"])' | cmp - <(head -1 "$src/revision")
    sha256sum "$src/paired.cases" | cut -d' ' -f1 >>"$dest/$side.source"
done
python3 -B "$d/review.py" "$dest" >"$dest/review.tsv"
if test -e "$root/pressure.txt";then
    cp "$root/pressure.txt" "$dest/"
    python3 -B "$d/detail.py" "$dest"
fi
