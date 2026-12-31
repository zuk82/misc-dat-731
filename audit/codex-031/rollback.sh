#!/usr/bin/env bash
# From a tested checkout, after targeted.sh. Build ONLY into a new detached tree
# and a new directory. RunR4 uses the app working directory for Android resources.
set -euo pipefail
src=$(git rev-parse "${1:?tested revision}^{commit}")
root=$(pwd)
a="$root/audit/codex-031"
r=audit/codex-030/r4
scratch=$(mktemp -d "${RUNNER_TEMP:?}/disable.XXXXXX")
echo "output=$scratch"
test -s "$RUNNER_TEMP/d1-classpath"
git diff --exit-code "$src" -- app/src/main app/src/test
git worktree add --detach "$scratch/tree" "$src"
(
  cd "$scratch/tree"
  test -z "$(git status --porcelain)"
  git apply --check "$a/disable.patch"
  git apply "$a/disable.patch"
  git diff --stat
  git diff --name-only -z | xargs -0 sha256sum
  git diff --exit-code edcd4fc -- '*/SearchPublication.kt' '*/SearchHandoff.kt' '*/SearchWrites.kt'
  python3 - <<'PY'
from pathlib import Path
source = Path('app/src/test/kotlin/com/example/asu/chat/Conversation31Test.kt').read_text()
prefix = source.split('    @Test fun oneQueryTwoLinksAndResume()')[0]
assert '@Test' not in prefix
Path('Disabled31Test.kt').write_text(prefix.replace('class Conversation31Test','class Disabled31Test') + """
    @Test fun disabled() = episode {
        check(!ClauseSearch.matches(ClauseSearch.id(prefs.remoteRevision),prefs.remoteRevision))
        send(mixed)
        send(ambiguous)
        check(received.size == 2 && received.all { "ditahan" in it })
        check(requests.isEmpty() && prompts.isEmpty() && updates.isEmpty() && speech.isEmpty())
        check(db.plannerDao().getAllTasks().isEmpty())
        println("DISABLED31 mixed=held ambiguous=held planner=0 model=0 web=0")
    }
}
""")
PY
)
# Compile the edited sources with the same 1.9.24 compiler, ahead of unmodified app classes.
# The rollback test first asserts that the override is actually loaded.
cp "$RUNNER_TEMP/d1-classpath" "$scratch/"
ln -s "$RUNNER_TEMP/sdk" "$scratch/sdk"
export RUNNER_TEMP="$scratch"
main="$scratch/tree/app/src/main/kotlin/com/example/asu"
FILES="$main/llm/ConversationClauses.kt $main/chat/ClauseSearch.kt $scratch/tree/Disabled31Test.kt" \
    bash "$r/run.sh" disabled Disabled31Test
grep '^DISABLED31' "$scratch/disabled.log"
cp "$scratch/disabled.log" "$scratch/probe.txt"
SKIP=1 bash "$r/run.sh" disabled Outer30Test
python3 -B "$r/traces.py" "$scratch/disabled.log" "$scratch/rollback.jsonl.gz"
python3 -B "$a/r4.py" "$scratch/rollback.jsonl.gz"
cp "$scratch/disabled.log" "$scratch/outer.txt"
SKIP=1 bash "$r/run.sh" disabled WriterFence30Test
grep '^FENCE30|' "$scratch/disabled.log"
