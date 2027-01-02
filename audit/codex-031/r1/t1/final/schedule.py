"""Schedule two real followers. Hold the worker in dispatch until Main has completed the offer."""
from pathlib import Path
import sys
out=Path(sys.argv[1])
out.mkdir()
p=Path('app/src/test/kotlin/com/example/asu/chat')
def edit(src,changes):
    s=src.read_text()
    for a,b in changes:
        assert s.count(a)==1,a
        s=s.replace(a,b)
    (out/src.name).write_text(s)
edit(Path('app/src/main/kotlin/com/example/asu/chat/SearchHandoff.kt'),[
    ('withContext(Dispatchers.Main.immediate)', 'withContext(Schedule31.main)'),
    ('val start = System.nanoTime()', 'val start = System.nanoTime()\n        Schedule31.sql.log("budgetStart")'),
    ('if (!SearchPublication.awaitWriters())', 'Schedule31.sql.log("awaitStart")\n            if (!SearchPublication.awaitWriters())'),
    ('if (next == Outcome.CONFLICT', 'Schedule31.sql.log("budgetEnd",next.toString())\n        if (next == Outcome.CONFLICT')])
edit(p/'OuterSql30.kt',[
    ('empty.get() && Looper.myLooper()!=Looper.getMainLooper() && resumed.compareAndSet(false,true)',
    '''(empty.get() && Looper.myLooper()!=Looper.getMainLooper() && resumed.compareAndSet(false,true)).also {
                if(inGap.isDone) log("install","$it/"+context[kotlinx.coroutines.Job].toString().substringBefore('@'))
            }'''),
    ('if (oldState && case!="longWriter") {','''if(inGap.isDone) log("restore","$oldState/"+context[kotlinx.coroutines.Job].toString().substringBefore('@'))
            if (oldState && case!="longWriter") {''')])
edit(p/'Outer30Test.kt',[
    ('val s=OuterSql30(k)','val s=OuterSql30(k)\n        Schedule31.sql=s'),
    ('s.empty.set(true)','''s.empty.set(true)
                    if(Schedule31.independent){
                        s.log("afterNegativeAck")
                        s.release.countDown()
                    }'''),
    ('@Test fun partialRace()=runCase("partialRace","101")','''@Test fun inlineFirst() {
        Schedule31.independent=false
        runCase("partialRace","101")
    }
    @Test fun independentWriter() {
        Schedule31.independent=true
        runCase("partialRace","101")
    }''')])
(out/'Schedule31.kt').write_text("""package com.example.asu.chat
import kotlinx.coroutines.*
import java.util.concurrent.*
import kotlin.coroutines.CoroutineContext

internal object Schedule31 {
    lateinit var sql:OuterSql30
    var independent=false
    val main=object:CoroutineDispatcher() {
        override fun dispatch(context:CoroutineContext, block:Runnable) {
            val done=CountDownLatch(1)
            sql.log("dispatch")
            Dispatchers.Main.dispatch(context) {
                try { block.run() } finally { done.countDown() }
            }
            check(done.await(5,TimeUnit.SECONDS))
            sql.log("dispatchReturn")
        }
    }
}
""")
