#!/bin/bash
# Extra fault injection. Original consent predicate until a real pre-CAS cut,
# then the same false predicate as disable.patch. Never patch the source checkout.
set -euo pipefail
test "$(git rev-parse HEAD)" = 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
git diff --exit-code HEAD -- app
t=$(mktemp -d "${RUNNER_TEMP:?}/chain.XXXXXX")
cp "$RUNNER_TEMP/d1-classpath" "$t"
ln -s "$RUNNER_TEMP/sdk" "$t/sdk"
export RUNNER_TEMP=$t
python3 -B - "$t" <<'PY'
from pathlib import Path
import sys
t=Path(sys.argv[1])
s=Path('app/src/main/kotlin/com/example/asu/chat/ClauseSearch.kt').read_text()
key='    fun matches(id: String, revision: String) = '
assert s.count(key)==1
(t/'ClauseSearch.kt').write_text(s.replace(key,'    @Volatile var quarantined = false\n'+key+'!quarantined && '))
s=Path('app/src/test/kotlin/com/example/asu/chat/Conversation31Test.kt').read_text()
prefix=s.split('    @Test fun oneQueryTwoLinksAndResume()')[0].replace('class Conversation31Test','class Chain31Test')
(t/'Chain31Test.kt').write_text(prefix+"""
    private class Cut: java.util.concurrent.CancellationException("stop before CAS")
    @Test fun pending() = episode {
        val raw = db.plannerDao()
        var cut = 0
        val watch = object: com.example.asu.planner.PlannerDao by raw {
            override suspend fun commitSearch(expected:com.example.asu.planner.PlannerEntity,
                next:com.example.asu.planner.PlannerEntity):Int {
                check(expected == raw.getTask(expected.taskId))
                cut++
                throw Cut()
            }
        }
        fun inject(name:String,item:Any) = chat.javaClass.getDeclaredField(name).apply {
            isAccessible=true
            set(chat,item)
        }
        inject("plannerDao",watch)
        inject("stageChainCheckpoints",StageChainCheckpointRepository(watch))
        try { send(mixed) } catch (_:Cut) {}
        val row = raw.getAllTasks().single()
        val chain = StageChainCheckpointRepository(raw).latest(ctx).single()
        check(cut==1 && chain.taskId==row.taskId && ClauseSearch.projected(chain.chainId))
        check(ManagedPlan.admitted(ctx,row) && ClauseSearch.matches(chain.chainId,prefs.remoteRevision))
        check(prompts==listOf("Cari sungai dan danau") && requests==listOf("sungai dan danau"))
        val counts = { listOf(prompts.size,requests.size,received.size,updates.size,speech.size) }
        val before=counts()
        check(received.none { "https://" in it })
        val history = db.chatDao().getRecentMessages(100)
        ClauseSearch.quarantined=true
        try {
            check(!ClauseSearch.matches(chain.chainId,prefs.remoteRevision))
            check(!ManagedPlan.admitted(ctx,row))
            inject("plannerDao",raw)
            inject("stageChainCheckpoints",StageChainCheckpointRepository(raw))
            chat.resumePendingWork(ctx,this@Chain31Test)
            chat.publishWaitingResults(ctx,this@Chain31Test)
            check(raw.getAllTasks().single()==row && before==counts())
            check(db.chatDao().getRecentMessages(100)==history)
            println("CHAIN31 realProjected=1 open=1 admissionBefore=1 after=0 rowPreserved=1 newCalls=0 newDelivery=0 newHistory=0")
        } finally { ClauseSearch.quarantined=false }
    }
}
""")
PY
FILES="$t/ClauseSearch.kt $t/Chain31Test.kt" bash audit/codex-030/r4/run.sh pending Chain31Test
grep '^CHAIN31 ' "$t/pending.log"
