"""Separate diagnostic. Order two existing DAO calls without adding a SELECT or changing a result."""
from pathlib import Path
import hashlib,sys
s=Path('app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt').read_text()
assert hashlib.sha256(s.encode()).hexdigest()=='c3fef459e72dffad38550af92beeeb50fd5aefd61cc658b7f303132600d2987e'
s=s[:s.index('    @Test fun dev_A0')]+'''    @Test fun reserved_D1()=episode(4,true,"bakau")
}
'''
def edit(old,new):
    global s
    assert s.count(old)==1
    s=s.replace(old,new)
edit('class Continuity30Test','class D1OverlapTest')
edit('val barrier=CyclicBarrier','''val resumeRival=CompletableDeferred<Unit>()
        val rivalRead=CompletableDeferred<Unit>()
        val barrier=CyclicBarrier''')
edit('fun app():Pair','fun app(rivalWorker:Boolean=false):Pair')
edit('val rival=app().first','val rival=app(true).first')
edit('val row=dao.getTask(taskId)','''val overlap=rivalWorker && !first && !rivalRead.isCompleted
                    if (overlap) withTimeout(10000) { resumeRival.await() }
                    val row=dao.getTask(taskId)
                    if (overlap) {
                        mark("rivalRead",row?.status.orEmpty())
                        rivalRead.complete(Unit)
                    }''')
edit('val byId=ConcurrentHashMap','''if (rounds.get()==0) {
                        mark("window","start")
                        resumeRival.complete(Unit)
                    }
                    val byId=ConcurrentHashMap''')
edit('val all=sourceReads.get()-reads','''if (rounds.get()==0) withTimeout(10000) { rivalRead.await() }
                    val all=sourceReads.get()-reads''')
edit('if (id=="r3-root") sourceReads.incrementAndGet()','''if (id=="r3-root") {
                                sourceReads.incrementAndGet()
                                mark("rootSQL", if (roundReads.get()==null) "outside" else "snapshot")
                            }''')
with (Path(sys.argv[1])/'D1OverlapTest.kt').open('x') as f:f.write(s)
