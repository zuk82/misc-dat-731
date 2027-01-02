package com.example.asu.chat

import android.content.Intent
import android.os.BatteryManager
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import com.example.asu.chat.ReadStrategy.Method.*
import com.example.asu.chat.ReadStrategy.Status.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class Consent27Test {
    @Test fun migrationExpiryAndContention() {
        val dir=RuntimeEnvironment.getApplication().noBackupFilesDir
        var elapsed=100L
        var wall=200L
        fun open(boot:String="boot")=StrategyBook(dir,"migration",boot,{elapsed},{wall})
        val book=open()
        val path=book.load()!!.file
        java.io.DataOutputStream(path.outputStream()).use {
            it.writeInt(1); it.writeLong(7); it.writeBoolean(true); it.writeUTF("old")
            it.writeInt(0); it.writeInt(0)
        }
        check(!open().load()!!.enabled)
        book.command("hapus")
        check(!open().load()!!.enabled)
        book.command("aktif")
        check(book.learn(book.load()!!,BROADCAST,INVALID))
        val old=book.load()!!
        check(book.learn(old,BROADCAST,INVALID))
        book.invalidate(old,BROADCAST) { true }
        check(open().load()!!.pick(BROADCAST.goal)==BROADCAST)
        check(open("boot2").load()!!.current.isEmpty())
        elapsed+=59999; wall+=59999
        check(open().load()!!.pick(BROADCAST.goal)==BROADCAST)
        wall+=5001
        check(open().load()!!.current.isEmpty())
        wall-=5000; elapsed++
        check(open().load()!!.current.isEmpty())
        java.io.RandomAccessFile(path.path+".lock","rw").use { f ->
            f.channel.lock().use { check(open().load()==null) }
        }
        book.command("cabut")
        book.command("aktif")
        check(!book.learn(old,FILE,INVALID))
        check(open().load()!!.run { enabled && current.isEmpty() && previous.isEmpty() })
    }

    @Test fun barriersAndCost() {
        val app=RuntimeEnvironment.getApplication()
        val db=AppDatabase.create(app,"cost27.db",true)
        val pool=Executors.newSingleThreadExecutor()
        val prefs=UserPrefs(app)
        try {
            AppDatabase.setInstanceForTest(db)
            val scope=requireNotNull(prefs.currentChatHistoryScope())
            check(ModeStore(app).set(AsuMode.ON))
            val battery=shadowOf(app.getSystemService(BatteryManager::class.java)!!)
            fun property(n:Int)=battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,n)
            fun supply(n:Int)=app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,n).putExtra(BatteryManager.EXTRA_SCALE,100))
            property(-1); supply(47)
            pool.submit<Unit> { runBlocking {
                fun session(a:ReadAudit?=null)=AdaptiveReads(app,db,prefs,scope,ExecutionControl.ticket(app),a)
                fun command(s:String)=runBlocking { session().control("/strategi $s") }
                val probes=mutableListOf<String>()
                val observer=object : LocalObserver {
                    override fun probe(method:ReadStrategy.Method,status:ReadStrategy.Status) { probes.add(method.name) }
                    override fun frame(frame:GoalFrame) {}
                    override fun timer(minutes:Int)=error("timer")
                    override fun history()=error("history")
                    override fun media(level:Int)=error("media")
                    override fun battery(method:String) {}
                    override fun scheduled(local:String,delay:Long)=error("schedule")
                }
                suspend fun read(a:ReadAudit=ReadAudit(),memory:Boolean=true): String {
                    probes.clear()
                    val out=session(a).read(GoalFrame.Task(GoalFrame.Op.POWER),memory,observer){true}
                    check(out?.state==Countdown.State.VERIFIED)
                    return requireNotNull(out?.value)
                }
                check(read()=="47%" && read()=="47%" && probes.size==2)
                command("aktif")
                check(read()=="47%")
                supply(53)
                check(read()=="53%" && probes==listOf("BROADCAST"))
                for (phase in listOf("read","commit")) {
                    var hit=0
                    val audit=ReadAudit { at -> if (at==phase) { hit++; command("cabut") } }
                    if (phase=="commit") command("aktif")
                    check(read(audit)=="53%" && hit==1 && probes.first()=="PROPERTY")
                    check("nonaktif." in command("status") && audit.filesWritten==0)
                }
                command("aktif")
                val revoked=ReadAudit { if (it=="commit") runBlocking {
                    check(db.memoryControlDao().setEnabled(false))
                    check(db.memoryControlDao().setEnabled(true))
                } }
                read(revoked)
                check(revoked.filesWritten==0 && "BROADCAST" !in command("status"))
                for (recovered in listOf(false,true)) {
                    command("hapus")
                    property(-1)
                    read()
                    if (recovered) property(53)
                    for (i in -2 until 10) for (memory in listOf(i%2==0,i%2!=0)) {
                        val a=ReadAudit()
                        val start=System.nanoTime()
                        check(read(a,memory)=="53%")
                        val cost=System.nanoTime()-start
                        check(probes.size==if(memory || recovered) 1 else 2)
                        if(i>=0) println("COST27|$recovered|$i|$memory|${probes.size}|${a.checks}|${a.filesRead}|${a.filesWritten}|${a.roomReads}|$cost")
                    }
                }
            } }.get(60,TimeUnit.SECONDS)
        } finally { pool.shutdownNow(); AppDatabase.setInstanceForTest(null); db.close() }
    }
}
