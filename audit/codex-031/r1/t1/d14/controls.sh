#!/bin/bash
# RUNNER_TEMP contains classpath and sdk. Output goes in a NEW directory.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
k=$d/../kirim
ref=${RUNNER_TEMP:?}
mkdir "$1" "$2"
export RUNNER_TEMP=$(realpath "$1")
w=$RUNNER_TEMP
o=$(realpath "$2")
cp "$ref/d1-classpath" "$w/"
ln -s "$(realpath "$ref/sdk")" "$w/sdk"
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test >"$o/source"
bash "$k/harness.sh"
h=$w/h
python3 -B "$d/adapt.py" "$h"
bash "$k/checks.sh" controls
cp "$w"/{rights,net}.tsv "$o/"
gzip -nc "$w/rights.jsonl" >"$o/rights.jsonl.gz"
gzip -nc "$w/net-net/transport.jsonl" >"$o/net.jsonl.gz"
bash "$k/p4.sh" >"$o/p4.txt"
gzip -nc "$w/p4.jsonl" >"$o/p4.jsonl.gz"
bash "$h/t1/relay/click.sh" click
gzip -nc "$w/click.jsonl" >"$o/click.jsonl.gz"
python3 -B "$h/t1/relay/clickscore.py" "$o/click.jsonl.gz" >"$o/click.tsv"
bash "$h/reprobe.sh" open
gzip -nc "$w/open.jsonl" >"$o/open.jsonl.gz"
python3 -B "$h/score.py" open "$w/open.jsonl" >"$o/open.tsv"
bash "$d/stamp.sh" >"$o/stamp.txt"
bash "$d/witness.sh" >"$o/both.txt"
cp "$w/both.jsonl.gz" "$o/"
code=0
bash "$k/checks.sh" p3 || code=$?
echo "kirim/checks.sh p3 exit $code" >"$o/ui-status.txt"
for name in chat managed views;do
    grep '^STATUS' "$w/$name.log" >>"$o/ui-status.txt"
    gzip -nc "$w/$name.jsonl" >"$o/$name.jsonl.gz"
done
cp "$w"/{views,chat}.tsv "$o/"
python3 -B "$k/closed.py" "$o/views.jsonl.gz" >"$o/closed.txt"
(cd "$o"; python3 -B "$k/resume.py" chat.jsonl.gz managed.jsonl.gz >resume.txt)
exit "$code"
