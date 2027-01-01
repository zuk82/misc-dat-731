#!/bin/bash
# Recompute from raw records. Never dispatch or execute app code here.
set -euo pipefail
export TMPDIR=$(mktemp -d "${TMPDIR:-/workspace}/replay31.XXXXXXXX")
a=audit/codex-031
r=$a/r1
f=$r/t1/final
d=$r/t1/d14
v=$f/v4
if [ -e CHECKPOINT.txt ]; then sha256sum --quiet -c SHA256SUMS.txt; fi
python3 -B "$f/handoff.py"
(cd "$f"; sha256sum --quiet -c FREEZE.sha256 INSTRUMENTS.sha256 SECOND.sha256 THIRD.sha256 FOURTH.sha256 EXTRA.sha256 EDGES.sha256)
bash "$r/t1/closure/verify.sh" 2>&1 |sed -E '1s|tables .*|tables SCRATCH|;s/ +$//' | cmp - "$f/history.txt"
echo 'History including failed controls OK'
python3 -B "$f/ci/validate.py" 87 88 89
python3 -B "$f/compare.py" |cmp - "$f/compare.tsv"
python3 -B "$f/race.py" |cmp - "$f/race.tsv"
for rev in v3 v4; do
  p=$f/$rev
  for k in preview bounds fallback edges; do
    code=0
    python3 -B "$f/$k.py" check "$p/$k.jsonl.gz" >"$TMPDIR/$k.tsv" 2>"$TMPDIR/err" || code=$?
    if [[ "$k-$rev" == fallback-v3 ]]; then
        test "$code" = 1 && grep -q 'AssertionError: .*guard-0' "$TMPDIR/err" || exit 1
    elif [[ "$k-$rev" == edges-v3 ]]; then
        test "$code" = 1 && grep -q 'AssertionError: .*click-activity-operand' "$TMPDIR/err" || exit 1
    elif [[ "$k-$rev" == fallback-v4 ]]; then
        test "$code" = 1 && grep -Fxq "AssertionError: ['reverse']" "$TMPDIR/err" || exit 1
    else test "$code" = 0; fi
    cmp "$TMPDIR/$k.tsv" "$p/$k.tsv"
  done
  python3 -B "$f/costs.py" "$rev" |cmp - "$p/costs.tsv"
  o=$p/official
  python3 -B "$r/pair.py" "$o"/{base,t1}.jsonl.gz |cmp - "$o/pair.tsv"
  python3 -B "$r/score.py" cost "$o"/{base,t1}.jsonl.gz |cmp - "$o/cost.tsv"
  python3 -B "$d/review.py" "$o" |cmp - "$o/review.tsv"
  e="$p/equivalent"
  mkdir "$TMPDIR/$rev"
  cp "$r"/{score,bank,pair}.py "$TMPDIR/$rev/"
  sed "s/^    s=s.replace(key,'''probe,.*/    s=s.replace(key,'''probe=dict(input='Pratinjau saja. Hitung 64 tambah 6 dan cari di web batu',mode='ok')/" "$d/bank/blocked.py" >"$TMPDIR/$rev/make.py"
  python3 -B "$TMPDIR/$rev/make.py" prepare "$TMPDIR/$rev"
  python3 -B "$TMPDIR/$rev/pair.py" "$e"/{A,B}.jsonl.gz |cmp - "$e/pair.tsv"
  python3 -B "$TMPDIR/$rev/score.py" cost "$e"/{A,B}.jsonl.gz |cmp - "$e/cost.tsv"
  python3 -B "$d/bank/blocked.py" check "$e"/{A,B}.jsonl.gz |cmp - "$e/result.tsv"
done
g=$v/gates
python3 -B "$r/t1/assess.py" gaps "$g/rights.jsonl.gz" |cmp - "$g/rights.tsv"
python3 -B "$r/t1/assess.py" net "$g/net.jsonl.gz" |cmp - "$g/net.tsv"
python3 -B "$r/score.py" open "$g/open.jsonl.gz" |cmp - "$g/open.tsv"
python3 -B "$r/t1/relay/clickscore.py" "$g/click.jsonl.gz" |cmp - "$g/click.tsv"
python3 -B "$d/stress.py" "$g/stress.jsonl.gz" |cmp - "$g/stress.tsv"
python3 -B "$f/network.py" check "$g/extra.jsonl.gz" |cmp - "$g/extra.tsv"
python3 -B "$r/t1/assess.py" net "$g/bytes.jsonl.gz" >"$TMPDIR/bytes-net"
python3 -B "$f/bytes.py" check "$g/bytes.jsonl.gz" |cmp - "$g/bytes.tsv"
code=0
python3 -B "$r/t1/assess.py" ui "$v/corrected.jsonl.gz" >"$TMPDIR/legacy" 2>"$TMPDIR/err" || code=$?
test "$code" = 1
grep -Fx "AssertionError: ['P3-full-false-claimed', 'P3-full-true-claimed']" "$TMPDIR/err"
cmp "$TMPDIR/legacy" "$v/legacy.tsv"
python3 -B "$f/ui.py" check "$v/corrected.jsonl.gz" |cmp - "$v/corrected.tsv"
python3 -B "$a/r4.py" "$v/target/target.jsonl.gz"
python3 -B "$a/r4.py" "$v/off/rollback.jsonl.gz"
python3 -B "$a/check.py" "$v/target/CH31.jsonl.gz" |cmp - "$v/target/check.txt"
python3 -B "$r/legacy.py" "$v/target/CH31.jsonl.gz" |cmp - "$v/target/negative.txt"
python3 -B "$f/preserve.py" |cmp - "$v/preserve.tsv"
python3 -B "$f/latency.py" |cmp - "$f/latency.txt"
python3 -B "$f/relay.py" |cmp - "$f/relay.txt"
python3 -B "$f/reverse.py" |cmp - "$f/reverse.tsv"
echo 'Reverse held, parallel execution and preview controls matched. Fallback still 18/19.'
python3 -B "$f/crosscheck.py"
