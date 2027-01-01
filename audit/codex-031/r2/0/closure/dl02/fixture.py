from pathlib import Path
import sys
w=Path(sys.argv[1])
def replace(s,a,b):
 assert s.count(a)==1,a
 return s.replace(a,b)
p=w/'OuterSql30.kt'
s=p.read_text()
s=replace(s,'listOf(time(),k,v','listOf(System.nanoTime()-start,k,v')
s=replace(s,'val turn = object:', '''val held = AtomicBoolean()
    var delayMs=0L
    val turn = object:''')
s=replace(s,'            Looper.myLooper()!=Looper.getMainLooper()', '''            (Looper.myLooper()!=Looper.getMainLooper()).also { worker ->
                val id=context[kotlinx.coroutines.CoroutineName]?.name
                if(worker && empty.get() && id!=null && conflictOwner.get()==id && held.compareAndSet(false,true)) {
                    log("blocked",id)
                    if(delayMs>0L) Thread.sleep(delayMs)
                    log("dispatcher",id)
                }
            }''')
s=replace(s,'log("yield")\n                release.countDown()', 'log("yield")')
s+='''
internal object Clock42 {
    @JvmField var probe:OuterSql30?=null
    @JvmStatic fun conflict() { probe!!.log("t0") }
}
'''
p.write_text(s)
p=w/'Outer30Test.kt'
s=replace(p.read_text(),'sdk=[33]','sdk=[35]')
s=replace(s,'private fun runCase(k:String, expected:String)', 'private fun runCase(k:String, expected:String, delayMs:Long=0L)')
s=replace(s,'val s=OuterSql30(k)','val s=OuterSql30(k); s.delayMs=delayMs; Clock42.probe=s')
s=replace(s,'val result=JSONObject().put("case",k)','val result=JSONObject().put("delay",delayMs).put("case",k).put("task","r4-a").put("version",1)')
s=replace(s,'s.empty.set(true)','''s.empty.set(true)
                    s.log("signal",who)
                    s.release.countDown()''')
s=replace(s,'val text=take()', '''s.log("attempt","r4-a/$k/1/$who/$c/"+retained.size)
                val text=take()''')
s=replace(s,'check(take()==null)','check(take()==null); s.log("repeatDenied",who)')
s=replace(s,'@Test fun fullRace()', '''@Test fun fullDelayed()=runCase("fullRace","101",1665L)
    @Test fun partialDelayed()=runCase("partialRace","101",1665L)
    @Test fun fullRace()''')
p.write_text(s)
