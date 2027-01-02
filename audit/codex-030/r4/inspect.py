"""Extra black-box cases with read-only observation of the production writer count.
Generates throwaway sources outside the normal suites. Does not replace paired traces."""
from pathlib import Path
import sys
src=Path('app/src/test/kotlin/com/example/asu/chat')
dest=Path(sys.argv[1])
dest.mkdir(parents=True,exist_ok=True)
code=(src/'OuterSql30.kt').read_text().replace('OuterSql30','InspectSql30')
code=code.replace('    val trace =', '''    private val pending=AtomicReference<Any>()
    private val state=com.example.asu.core.SearchPublication::class.java
        .getDeclaredField("state").apply { isAccessible=true }.get(null) as AtomicReference<*>
    fun sample(edge:String, expected:Int) {
        val snapshot=checkNotNull(state.get())
        fun attr(key:String)=snapshot.javaClass.getDeclaredField(key).apply { isAccessible=true }.get(snapshot)
        val actual=attr("transactions")
        check(actual==expected)
        if(expected==1) {
            val signal=checkNotNull(attr("idle"))
            pending.compareAndSet(null,signal)
            check(pending.get()===signal && !(signal as kotlinx.coroutines.Job).isCompleted)
        } else check((pending.get() as kotlinx.coroutines.Job).isCompleted)
        log("meter","$edge/$actual")
    }
    val trace =''')
code=code.replace('if(b || history.get()) log("end"', '''if(b && inserted.get()) sample(if(outer) "physical" else "child",1)
            if(b || history.get()) log("end"''')
code=code.replace('if(op=="INSERT") inserted.set(true)', '''sample(op,1)
                if(op=="INSERT") inserted.set(true)''')
(dest/'InspectSql30.kt').write_text(code)
code=(src/'Outer30Test.kt').read_text().replace('OuterSql30','InspectSql30').replace('Outer30Test','Inspect30Test')
code=code.replace('if(gap) {\n                check(s.updated', '''if(gap) {
                s.sample("after",0)
                check(s.updated''')
code=code.replace('val persisted=matches(db.chatDao().getRecentMessages(100))','''val all=db.chatDao().getRecentMessages(100)
            if(k=="commitUnknown" || k=="thrown") {
                val errors=all.filter { it.content.startsWith("Tahap lanjutan tertunda") }
                check(errors.size==1 && !isResult(errors.single().content))
                check(all.size==errors.size+matches(all).size)
                s.log("postAi","one generic failure notice")
            }
            val persisted=matches(all)''')
(dest/'Inspect30Test.kt').write_text(code)
