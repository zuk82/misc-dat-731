#!/bin/bash
set -euo pipefail
a=audit/codex-031/r2/1
export R21_AUDIT=$(mktemp -d "$RUNNER_TEMP/order.XXXX")
cp "$a"/{extra.sh,oracle.tsv,ObserveFiles.java} "$R21_AUDIT/"
sed '/^add(.history/,$d' "$a/extra.py" > "$R21_AUDIT/extra.py"
cat >>"$R21_AUDIT/extra.py" <<'PY'
add('P1b','cari di web motif awan pesisir lalu hitung 37 tambah 8','empty')
add('P2b','hitung 43 kurang 6 dan cari di web migrasi kupu-kupu')
add('reverse','cari di web bunga kapas lalu hitung 832741 kurang 16')
add('fresh','cari di web peta bakau lalu hitung 81 kurang 13')
add('forward','hitung 72 tambah 11 dan cari di web kaktus')
add('offline','cari di web kaktus lalu hitung 75 kurang 11','off')
add('dependent','cari di web harga tiket lalu hitung dua kali harga itu')
PY
bash "$R21_AUDIT/extra.sh" > "$RUNNER_TEMP/extra.out"
python3 -B "$a/collect.py" "$RUNNER_TEMP" extra > "$RUNNER_TEMP/order.jsonl"
python3 - "$RUNNER_TEMP/order.jsonl" <<'PY'
import json,sys
for line in open(sys.argv[1]):
 d=json.loads(line)
 print(d['id'],json.dumps(d['messages'],ensure_ascii=False),len(d['packets']),len(d['queries']),d['mainSql'],d['mainFiles'],sep='\t')
PY
