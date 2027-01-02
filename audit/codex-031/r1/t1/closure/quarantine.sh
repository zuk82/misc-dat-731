#!/bin/bash
# Only run from the clean C worktree after remaining. Never apply to the shared checkout.
set -euo pipefail
l=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
dst=${1:?unused output directory}
mkdir "$dst"
src=5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
test "$(git rev-parse HEAD)" = "$src"
git diff --exit-code "$src" -- app discovery tools
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test > "$dst/source"
tmp=$(mktemp -d "$w/quarantine.XXXXXX")
# Retain both original disable.patch edits and all assertions in rollback.sh.
python3 -B - "$tmp" "$l" <<'PY'
from pathlib import Path
import sys
t,l=map(Path,sys.argv[1:])
s=Path("audit/codex-031/rollback.sh").read_text()
def extend(key,new):
    global s
    assert s.count(key)==1
    s=s.replace(key,key+new)
extend('  git apply "$a/disable.patch"', '\n  git apply --check "'+str(l/'quarantine.patch')+'"\n  git apply "'+str(l/'quarantine.patch')+'"')
extend('        check(received.size == 2 && received.all { "ditahan" in it })', '''
        val extra = listOf("Pratinjau hitung 64 tambah 6 dan cari di web batu",
            "Halo, hitungin 19 kali 3 dong dan cariin di web taman rempah",
            "Cari di web telaga lalu hitung 17 tambah 6",
            "Catat “LokalTiga” dan cari di web rawa")
        for (turn in extra) {
            val prior = received.size
            send(turn)
            check(received.size == prior+1 && "ditahan" in received.last())
        }
        chat.resumePendingWork(ctx,this)
        check(received.size == 6 && received.all { "ditahan" in it })
        check(db.chatDao().getRecentMessages(100).isEmpty())
        println("DISABLED31 extra=4 held=4 history=0 afterResume=6")''')
(t/'run.sh').write_text(s)
PY
bash "$tmp/run.sh" "$src" |tee "$tmp/log"
grep -E '^(STATUS|FENCE30|DISABLED31|rollback|56 traces|[0-9a-f]{64}  app/)' "$tmp/log" |sed 's/ *$//' > "$dst/status.txt"
cp "$(sed -n 's/^output=//p' "$tmp/log")/rollback.jsonl.gz" "$dst/"
for n in 1 56 3; do grep -qx "STATUS $n 0 0" "$dst/status.txt"; done
