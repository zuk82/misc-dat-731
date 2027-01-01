#!/bin/bash
# Git only. Pin source input separately from checkpoint-only commits.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
base=4690d9d31e258899bb0ea80e9c436b7df784b00b
tip=$(head -1 "$f/CANDIDATE4.txt")
for i in '' 2 3 4; do
    p="$f/CANDIDATE$i.txt"
    id=$(head -1 "$p")
    git rev-parse "$id" "$id:app/src/main" "$id:app/src/test" "$id:.github/workflows" "$id:discovery"|cmp - "$p"
    git merge-base --is-ancestor "$id" HEAD
done
for tag in edcd4fc 2831849 5deb91b "$base" d70de713b0eb26534af36799d678e6bd683ff125; do
    git merge-base --is-ancestor "$tag" "$tip"
done
test "$(git rev-parse d70de71^)" = "$(awk -F'\t' '$1=="14" {print $2}' "$f/STATUS.tsv")"
git diff --exit-code "$tip" -- app discovery tools gradle .github '*.gradle.kts' gradlew gradle.properties testboard secondboard thirdboard
git diff --exit-code 5deb91b "$tip" -- discovery tools gradle .github '*.gradle.kts' gradlew gradle.properties app/src/{debug,androidTest} audit/codex-030/r4
git diff --exit-code "$base" "$tip" -- audit/codex-031/r1/t1/d14/android
git diff --name-only "$base" "$tip" -- app |diff -u - <(cat <<'FILES'
app/src/main/kotlin/com/example/asu/chat/AsuChatOrchestrator.kt
app/src/main/kotlin/com/example/asu/llm/ConversationClauses.kt
app/src/main/kotlin/com/example/asu/llm/GoalFrame.kt
app/src/main/kotlin/com/example/asu/planner/EvidenceBinding.kt
app/src/test/kotlin/com/example/asu/chat/Outer30Test.kt
app/src/test/kotlin/com/example/asu/chat/OuterSql30.kt
FILES
)
git diff --binary "$base" "$tip" -- app |cmp - <(gzip -cd "$f/candidate4.patch.gz")
gzip -cd "$f/candidate4.patch.gz" |git apply --reverse --check
sha256sum --quiet -c "$f/R4-corrected.sha256"
(cd audit/codex-031/r1; sha256sum --quiet -c FREEZE.sha256; python3 -B bank.py roster |cmp - blind/roster.tsv)
while read -r digest file; do
    test "$(git show "$base:$file" |sha256sum |cut -d' ' -f1)" = "$digest"
done <audit/codex-030/r4/FIXTURE.sha256
for p in "$f"/v{3,4}/source "$f"/v{3,4}/official/t1.source "$f"/v4/{gates,off,target}/source;do
    id=$(head -1 "$p")
    git rev-parse "$id" "$id:app/src/main" "$id:app/src/test"|cmp - <(head -3 "$p")
    case "$p" in */v3/*) ref=73e53b8;; *) ref="$tip";; esac
    git diff --exit-code "$ref" "$id" -- app discovery tools .github
done
echo "Git $tip, code, instrumentation, frozen public roster, R4 fixtures and patch OK"
git diff --exit-code 5deb91b "$base" -- app discovery tools gradle .github '*.gradle.kts'
git diff --exit-code ba44968 eb6d443 -- app/src/main
git diff --exit-code eb6d443 "$tip" -- app/src/test
git diff --exit-code edcd4fc "$tip" -- '*/SearchHandoff.kt' '*/SearchPublication.kt' '*/SearchWrites.kt'
git diff --exit-code 4690d9d "$tip" -- audit/codex-031/r1/t1/closure
for p in "$f"/v{3,4}/{ch.txt,source} "$f"/v{3,4}/official/t1.source "$f"/v4/{gates,off,target}/source; do
    id=$(head -1 "$p")
    git merge-base --is-ancestor "$id" HEAD
done
python3 -B - "$f" <<'PY'
import subprocess,sys,csv
from pathlib import Path
f=Path(sys.argv[1])
rows=list(csv.DictReader((f/'STATUS.tsv').open(),delimiter='\t'))
assert __debug__ and len(rows)>=23
history=subprocess.check_output(['git','log','--reverse','--format=%H %P','--',str(f/'STATUS.tsv')],text=True).splitlines()
assert len(history)==len(rows)
for n,(row,ids) in enumerate(zip(rows,history),1):
    assert int(row['tahap'])==n and row['parent']==ids.split()[1]
print(len(history),'checkpoint parents matched')
PY
# A checkpoint can advance between probe processes. Validate the actual embedded SHA.
python3 -B - "$f" "$tip" <<'PY'
from pathlib import Path
import sys,json,subprocess,gzip
f=Path(sys.argv[1])
seen=set()
for p in [*f.glob('v[34]/*.jsonl.gz'),*f.glob('v4/gates/*.jsonl.gz')]:
    if p.name in {'timing.jsonl.gz','nested.jsonl.gz'}:continue
    sha,={r['sha'] for r in map(json.loads,gzip.open(p))}
    ref='73e53b8' if 'v3' in p.parts else sys.argv[2]
    if (sha,ref) in seen:continue
    subprocess.run(['git','merge-base','--is-ancestor',sha,'HEAD'],check=True)
    subprocess.run(['git','diff','--exit-code',ref,sha,'--','app','discovery','tools','.github'],check=True)
    seen.add((sha,ref))
print(len(seen),'embedded revisions with identical application and tests for each candidate')
PY
# Reconcile parentage, the D11 dependency subset and the pre-correction web controls.
test "$(git rev-parse 4690d9d^)" = 645b6a91bb28db85e15303db6c1cb873cb33a43f
test "$(git rev-parse 3e2205e^)" = fbb2d0bcda8953bbf6309798d427779a740da774
git diff --exit-code 72da285 5deb91b -- app discovery tools .github
git diff --exit-code 5deb91b "$tip" -- '*/Countdown.kt' '*/ClauseSearch.kt' '*/ExecutionControl.kt' '*/ProcessLease.kt' '*/DeliveryAuthority.kt' '*/UserPrefs.kt'
git diff --exit-code "$tip" HEAD -- . ':(exclude)audit/codex-031/r1/t1/final/**'
# Match each pre-edit bank against its frozen copy, not just the latest manifest.
for pair in c1c9bf4:ba44968:FREEZE 9a4c478:909887b:SECOND 9a4c914:73e53b8:THIRD d70de71:8b72ed7:FOURTH d45f952:8b72ed7:EDGES; do
    IFS=: read -r frozen edit manifest <<<"$pair"
    git merge-base --is-ancestor "$frozen" "$edit^"
    (cd "$f"; git show "$frozen:./$manifest.sha256" | sha256sum --quiet -c -)
done
echo 'Pre-edit banks, D11 dependencies, pre-correction controls and audit-only delta OK'
