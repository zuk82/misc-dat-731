#!/bin/bash
# Read-only offline replay. No Gradle, network or access to blind pairs.
set -euo pipefail
a=audit/codex-031
d=$a/r1/t1/d14
l=$a/r1/t1/closure
export TMPDIR=$(mktemp -d "${TMPDIR:-$PWD}/closure.XXXXXXXX")
(cd "$l"; sha256sum --quiet -c INPUT.sha256 RECOVERY.sha256 LOCAL.sha256 FIRST.sha256 RESULTS.sha256 OUTPUT.sha256)
(cd "$d"; sha256sum --quiet -c OFFICIAL.sha256 CONTROLS.sha256 HELD.sha256)
python3 -B "$l/costs.py" |cmp - "$l/costs.tsv"
python3 -B "$l/proof.py" |cmp - "$l/outcomes.txt"
python3 -B "$l/race.py" |cmp - "$l/race.tsv"
# Supply the missing paths to the unchanged original replay in a private copy.
mkdir -p "$TMPDIR/audit/codex-030" "$TMPDIR/app/src/test/resources"
mkdir -p "$TMPDIR/$a"
tar -cf - --exclude="$a/r1/blind" "$a" | tar -xf - -C "$TMPDIR"
mkdir -p "$TMPDIR/audit/codex-030/r4"
cp audit/codex-030/r4/{score.py,PLAN.tsv,methods.tsv.gz} "$TMPDIR/audit/codex-030/r4/"
cp app/src/test/resources/challenge31.jsonl "$TMPDIR/app/src/test/resources/"
cd "$TMPDIR"
cp -r "$l/disabled" "$d/"
for name in CH31.jsonl.gz regression.jsonl.gz methods.tsv.gz negative.txt exit.txt gradle.exit; do
    test ! -e "$d/reg/$name"
    cp "$l/reg/$name" "$d/reg/"
done
bash "$d/replay.sh"
