#!/bin/bash
# Offline evidence replay from repository root or extracted package. No application runs.
set -euo pipefail
a=audit/codex-031
r=$a/r1
k=$r/t1/kirim
d=$r/t1/d14
g=$d/gates
t=$(mktemp -d)
echo "Temporary verification tables $t"
(cd "$d"; sha256sum --quiet -c PROFILE.sha256 TRIAL.sha256 OFFICIAL.sha256 CONTROLS.sha256)
for p in "$k/d14" "$k/993f517" "$d/profile" "$d/trial" "$d/official"; do
    pair=("$p/base.jsonl.gz" "$p/t1.jsonl.gz")
    python3 -B "$r/pair.py" "${pair[@]}" |cmp - "$p/pair.tsv"
    python3 -B "$r/score.py" cost "${pair[@]}" |cmp - "$p/cost.tsv"
    file=$p/review.tsv
    if [[ $p == "$k/"* ]]; then file=$d/${p##*/}.tsv; fi
    python3 -B "$d/review.py" "$p" |cmp - "$file"
    if test -f "$p/episodes.tsv";then
        out="$t/${p##*/}"
        mkdir "$out"
        cp "$p/"{base,t1}.{jsonl.gz,pause.txt} "$p/pressure.txt" "$out/"
        python3 -B "$d/detail.py" "$out"
        for tab in dispatch episodes calls;do cmp "$p/$tab.tsv" "$out/$tab.tsv";done
    fi
    echo "Matched $p"
done
python3 -B "$k/stages.py" "$k/d14/"{base,t1}.jsonl.gz |cmp - "$k/final/stages.tsv"
python3 -B "$k/993f517/stages.py" "$k/993f517/"{base,t1}.jsonl.gz |cmp - "$k/993f517/stages.tsv"
python3 -B "$d/sums.py" "$d/profile" "$d/trial" |cmp - "$d/resources.tsv"
python3 -B "$d/compare.py" pair |cmp - "$d/comparison.tsv"
python3 -B "$d/compare.py" cost |cmp - "$d/cost.tsv"
python3 -B "$d/bank/preview.py" "$k"/{d14,993f517}/{base,t1}.jsonl.gz "$d"/official/{base,t1}.jsonl.gz |cmp - "$d/bank/preview.tsv"
python3 -B "$d/channels.py" "$g" |cmp - "$d/channels.tsv"
python3 -B "$r/t1/assess.py" gaps "$g/rights.jsonl.gz" |cmp - "$g/rights.tsv"
python3 -B "$r/t1/assess.py" net "$g/net.jsonl.gz" |cmp - "$g/net.tsv"
python3 -B "$r/t1/relay/clickscore.py" "$g/click.jsonl.gz" |cmp - "$g/click.tsv"
python3 -B "$d/stress.py" "$g/stress.jsonl.gz" |cmp - "$g/stress.tsv"
python3 -B "$r/score.py" open "$g/open.jsonl.gz" |cmp - "$g/open.tsv"
python3 -B "$r/score.py" startup "$g/chat.jsonl.gz" |cmp - "$g/chat.tsv"
python3 -B "$k/resume.py" "$g"/{chat,managed}.jsonl.gz
python3 -B "$d/witness.py" "$g/both.jsonl.gz"
python3 -B "$k/closed.py" "$g/both.jsonl.gz"
python3 -B "$k/closed.py" "$g/views.jsonl.gz" |cmp - "$g/closed.txt"
# The two historical failures are expected to be reproduced exactly, never reclassified.
ui=0
python3 -B "$r/t1/assess.py" ui "$g/views.jsonl.gz" >"$t/views.tsv" 2>"$t/ui.err" || ui=$?
test "$ui" = 1
cmp "$g/views.tsv" "$t/views.tsv"
grep -Fx "AssertionError: ['P3-full-false-claimed', 'P3-full-true-claimed']" "$t/ui.err"
echo 'UI original 34/36, exit 1 preserved'
PYTHONPATH="$r" python3 -B - "$g/p4.jsonl.gz" <<'PY'
import score,sys
cases=[r for r in score.public if r['id'] in ('P4a','P4b')]
assert len(cases)==2
for r,b in zip(score.load(sys.argv[1],cases),cases):assert score.check(r,b)=='ok'
PY
python3 -B "$a/r4.py" "$d/target/target.jsonl.gz"
if [[ ${1:-} = initial ]];then exit 0;fi
python3 -B "$a/check.py" "$d/reg/CH31.jsonl.gz" > "$t/CH31.txt"
python3 -B "$r/legacy.py" "$d/reg/CH31.jsonl.gz" |cmp - "$d/reg/negative.txt"
cmp <(gzip -cd "$a/results/regression/methods.tsv.gz") <(gzip -cd "$d/reg/methods.tsv.gz")
test "$(grep -c ' 0$' "$d/reg/exit.txt")" = 10
test "$(cat "$d/reg/gradle.exit")" = 0
python3 -B "$a/r4.py" "$d/reg/regression.jsonl.gz"
python3 -B "$a/r4.py" "$d/disabled/rollback.jsonl.gz"
grep -qx 'STATUS 3 0 0' "$d/disabled/status.txt"
mkdir "$t/held"
cp "$r/"{bank,score,pair}.py "$t/held/"
python3 -B "$d/bank/blocked.py" prepare "$t/held"
arms=("$d/blocked/A.jsonl.gz" "$d/blocked/B.jsonl.gz")
python3 -B "$d/bank/blocked.py" check "${arms[@]}" |cmp - "$d/blocked/result.tsv"
python3 -B "$t/held/pair.py" "${arms[@]}" |cmp - "$d/blocked/pair.tsv"
python3 -B "$t/held/score.py" cost "${arms[@]}" |cmp - "$d/blocked/cost.tsv"
echo 'Replay complete. See the report for the open gates.'
