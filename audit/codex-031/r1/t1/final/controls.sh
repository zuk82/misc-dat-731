#!/bin/bash
# Run in the candidate source checkout with a prepared R4 classpath.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
mkdir "$1" "$2"
cp "$RUNNER_TEMP/d1-classpath" "$1/"
ln -s "$(realpath "$RUNNER_TEMP/sdk")" "$1/sdk"
export RUNNER_TEMP=$(realpath "$1")
o=$(realpath "$2")
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test >"$o/source"
w=$RUNNER_TEMP
bash "$f/../kirim/harness.sh"
h=$w/h
python3 -B "$f/../d14/adapt.py" "$h"
bash "$f/../kirim/checks.sh" controls
cp "$w"/{net,rights}.tsv "$o/"
gzip -nc "$w/rights.jsonl" >"$o/rights.jsonl.gz"
gzip -nc "$w/net-net/transport.jsonl" >"$o/net.jsonl.gz"
bash "$f/../kirim/p4.sh" >"$o/p4.txt"
gzip -nc "$w/p4.jsonl" >"$o/p4.jsonl.gz"
bash "$h/t1/relay/click.sh" click
gzip -nc "$w/click.jsonl" >"$o/click.jsonl.gz"
python3 -B "$h/t1/relay/clickscore.py" "$o/click.jsonl.gz" >"$o/click.tsv"
bash "$h/reprobe.sh" open
gzip -nc "$w/open.jsonl" >"$o/open.jsonl.gz"
python3 -B "$h/score.py" open "$w/open.jsonl" >"$o/open.tsv"
bash "$f/../d14/stress.sh" >"$o/stress.txt"
cp "$w/stress.jsonl.gz" "$o/"
python3 -B "$f/../d14/stress.py" "$o/stress.jsonl.gz" >"$o/stress.tsv"
