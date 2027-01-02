"""Add time and origin observations to a scratch copy of the frozen harness."""
from pathlib import Path
import sys
p=Path(sys.argv[1])/'Probe.kt'
s=p.read_text()
def edit(old,new):
    global s
    assert s.count(old)==1, old
    s=s.replace(old,new)
edit('internal object Recorder31 {','''internal object Recorder31 {
    @Volatile var trace: ((String,Long,Long)->Unit)?=null
    private val bean=java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    @JvmStatic fun mark(tag:String) {
        trace?.invoke(tag,bean.currentThreadCpuTime,bean.getThreadAllocatedBytes(Thread.currentThread().id))
    }
    @JvmStatic fun queued(block:Any) { mark("q:"+block.javaClass.name.substringAfterLast('.')) }
''')
edit('    private var start=0L','''    private val collectors=java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()
    private val rt=java.lang.management.ManagementFactory.getRuntimeMXBean()
    private var start=0L
    @Volatile private var measuring=false''')
edit('        start=System.nanoTime()', '''        val gc0=collectors.sumOf{it.collectionTime}
        val count0=collectors.sumOf{it.collectionCount}
        val up=rt.uptime
        start=System.nanoTime()''')
edit('        Recorder31.sink={k,n->event("io",k,n)}','''        event("clock",start,up)
        measuring=true
        Recorder31.trace={tag,cpu,bytes->event("point",tag,cpu,bytes)}
        Recorder31.sink={k,n->
            event("io",k,n)
            if(k=="validation" || k=="recovery" || k=="scope") Recorder31.mark(k)
            if(k=="validation" && id.startsWith("warmup-") && id.endsWith("-00"))
                event("caller",Thread.currentThread().stackTrace.filter {
                    it.className.startsWith("com.example.asu") && !it.className.contains("Probe31") &&
                    !it.className.contains("Recorder31")
                }.take(14).map { it.className.substringAfterLast('.')+"."+it.methodName+":"+it.lineNumber })
        }''')
edit('            phase="readback"','''            measuring=false
            Recorder31.trace=null
            event("resource",collectors.sumOf{it.collectionTime}-gc0,collectors.sumOf{it.collectionCount}-count0)
            phase="readback"''')
edit('                    Shadows.shadowOf(Looper.getMainLooper()).idle()\n                    Thread.sleep(1)','''                    val a=System.nanoTime()
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    val b=System.nanoTime()
                    Thread.sleep(1)
                    val c=System.nanoTime()
                    if (measuring && a>=start && c-a>3_000_000L) event("pump", (a-start)/1000, (b-a)/1000, (c-b)/1000)''')
edit('        event("turn",text)','''        event("turn",text)
        Recorder31.mark("launch")''')
edit('            event("entry")','''            event("entry")
            Recorder31.mark("entry")''')
edit('        turn.start()','''        Recorder31.mark("schedule")
        turn.start()''')
edit('                val body=take()','''                Recorder31.mark("take")
                val body=take()''') if 'val body=take()' in s else None
edit('            override fun onAiMessageAdded(text:String) {','''            override fun onAiMessageAdded(text:String) {
                Recorder31.mark("accepted")''')
p.write_text(s)
# Check the exact same stamp read for equality within the episode. Do not store UUIDs.
p=p.parent/'ExecutionControl.kt'
s=p.read_text()
key='Recorder31.read("file.readText()") { file.readText() }'
assert key in s
p.write_text(s.replace(key,key+'.also { Recorder31.stamp(it) }'))
s=(p.parent/'Probe.kt').read_text()
edit('    @Volatile var trace:', '''    @Volatile var revision:String?=null
    fun stamp(s:String) {
        if(trace==null) return
        if(revision==null) revision=s
        mark(if(s==revision) "sameStamp" else "differentStamp")
    }
    @Volatile var trace:''')
edit('        measuring=true','        Recorder31.revision=null\n        measuring=true')
(p.parent/'Probe.kt').write_text(s)
