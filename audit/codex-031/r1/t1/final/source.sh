#!/bin/bash
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
first=$(head -1 "$f/CANDIDATE.txt")
c=$(head -1 "$f/CANDIDATE2.txt")
pre=4690d9d31e258899bb0ea80e9c436b7df784b00b
old=5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
test "$(git branch --show-current)" = codex/asu-takeover-001 || test "$(git rev-parse --abbrev-ref HEAD)" = HEAD
for src in edcd4fc 2831849 "$old" "$pre" 5f1f66b c1c9bf4 878b3b9 ba44968 "$c"; do
    git merge-base --is-ancestor "$src" HEAD
done
for name in CANDIDATE CANDIDATE2; do
  id=$(head -1 "$f/$name.txt")
  git rev-parse "$id" "$id:app/src/main" "$id:app/src/test" "$id:.github/workflows" "$id:discovery"|cmp - "$f/$name.txt"
done
git diff --exit-code "$old" "$pre" -- app discovery tools gradle .github '*.gradle.kts'
git diff --exit-code "$c" -- app discovery tools gradle .github '*.gradle.kts' gradlew gradle.properties testboard secondboard thirdboard
git diff --exit-code ba44968 "$first" -- app/src/main
git diff --exit-code "$first" "$c" -- app/src/test
(cd audit/codex-031/r1; sha256sum --quiet -c FREEZE.sha256; python3 -B bank.py roster |cmp - blind/roster.tsv)
sha256sum --quiet -c "$f/R4-corrected.sha256"
while read -r digest file;do
  test "$(git show "$pre:$file" |sha256sum |cut -d' ' -f1)" = "$digest"
done <audit/codex-030/r4/FIXTURE.sha256
git diff --name-only "$old" "$c" -- app discovery tools .github gradle '*.gradle.kts' gradlew gradle.properties |diff -u - <(cat <<'FILES'
app/src/main/kotlin/com/example/asu/chat/AsuChatOrchestrator.kt
app/src/main/kotlin/com/example/asu/llm/ConversationClauses.kt
app/src/main/kotlin/com/example/asu/llm/GoalFrame.kt
app/src/test/kotlin/com/example/asu/chat/Outer30Test.kt
app/src/test/kotlin/com/example/asu/chat/OuterSql30.kt
FILES
)
for id in $(cat "$f"/{before,after}/source "$f"/official/t1.source |head -n7|sed -n '1p;4p;7p');do
  git rev-parse "$id" "$id:app/src/main" "$id:app/src/test"
done
echo "D11 IPC/lease/owner/manifest/fixture and build inputs unchanged outside listed Chat delta"
