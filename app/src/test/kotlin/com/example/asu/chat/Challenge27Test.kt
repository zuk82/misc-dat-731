package com.example.asu.chat

import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Looper
import com.example.asu.awareness.DeviceAwareness
import com.example.asu.awareness.DeviceFacts
import com.example.asu.llm.GoalFrame
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Challenge27Test {
    @Test fun paired() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"ch27.db",true)
        val prefs = UserPrefs(app)
        val audio = app.getSystemService(AudioManager::class.java)!!
        val music = AudioManager.STREAM_MUSIC
        val executor = Executors.newSingleThreadExecutor()
        try {
            AppDatabase.setInstanceForTest(db)
            check(prefs.currentChatHistoryScope() != null)
            prefs.remoteReasoning = false
            check(ModeStore(app).set(AsuMode.ON))
            audio.setStreamVolume(music,4,0)
            shadowOf(app.getSystemService(BatteryManager::class.java)!!)
                .setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,-1)
            fun battery(level: Int, scale: Int, present: Boolean) = Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,level).putExtra(BatteryManager.EXTRA_SCALE,scale)
                .putExtra(BatteryManager.EXTRA_PRESENT,present)
            for (bad in listOf(battery(25,100,false),battery(105,100,true),battery(0,0,true)))
                check(DeviceFacts.decode(bad).value == null)
            app.sendStickyBroadcast(battery(25,100,false))
            val job = executor.submit<Unit> {
                runBlocking {
                    check(db.memoryControlDao().setEnabled(true))
                    var chat = AsuChatOrchestrator(db,prefs)
                    val trace = mutableListOf<String>()
                    val events = java.util.Collections.synchronizedList(mutableListOf<GoalEvent>())
                    var reply = ""
                    var writes = 0
                    val speech = mutableListOf<String>()
                    val probe = object : ChatOrchestratorListener, LocalObserver {
                        override fun onUserMessageAdded(text: String) {}
                        override fun onAiMessageAdded(text: String) { reply=text }
                        override fun onAiMessageUpdated(text: String) { reply=text }
                        override fun onSpeechRequested(text: String) { speech.add(text) }
                        override fun onProcessingStateChanged(isProcessing: Boolean) {}
                        override fun probe(method: ReadStrategy.Method, status: ReadStrategy.Status) { trace.add(method.name) }
                        override fun frame(frame: GoalFrame) {}
                        override fun event(event: GoalEvent) { events.add(event) }
                        override fun timer(minutes: Int) { writes++ }
                        override fun history() = error("unexpected history")
                        override fun media(level: Int) { writes++ }
                        override fun battery(method: String) {}
                        override fun scheduled(local: String, delay: Long) = error("unexpected scheduler")
                    }
                    shadowOf(app.getSystemService(BatteryManager::class.java)!!)
                        .setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,62)
                    val rows=java.io.File("../audit/codex-027/CH27.tsv").readLines().drop(1)
                    val misses=mutableListOf<String>()
                    for (row in rows) {
                        val p=row.split('\t')
                        chat=AsuChatOrchestrator(db,prefs)
                        events.clear(); trace.clear(); reply=""; writes=0
                        chat.countdown.observer=probe
                        chat.handleMessage(p[1],app,probe)
                        val copy=events.toList()
                        fun ops(phase:GoalEvent.Phase)=copy.filter { it.phase==phase }.joinToString(","){it.op.name}
                        val state=copy.filter { it.phase==GoalEvent.Phase.EVIDENCE }.joinToString(""){it.state!!.name.take(1)}
                        val draft=reply.substringAfter("Draf di Chat saja • ","-").substringBefore("\n").trim()
                        val timer=chat.countdown.run(com.example.asu.ExecutionControl.ticket(app),GoalFrame.parse("Cek timer")) { true }.single()
                        val duration=Regex("sisa ([0-9]+) menit").find(timer.text)?.groupValues?.get(1) ?: "0"
                        val questions=reply.count { it=='?' }
                        val ok=ops(GoalEvent.Phase.GOAL)==p[2] && ops(GoalEvent.Phase.PLANNER)==p[2] &&
                            state==p[3] && draft==p[4] && duration==p[5] && writes==(if (p[5]=="0") 0 else 1) &&
                            (p[0] !in listOf("D","F") || "= 45" in reply) &&
                            (if (p[0] in listOf("D","E")) questions==1 else questions==0)
                        println("CH27|${p[0]}|${ops(GoalEvent.Phase.GOAL)}|${ops(GoalEvent.Phase.PLANNER)}|${ops(GoalEvent.Phase.ADAPTER)}|$trace|$state|$draft|$duration|$writes|$questions|$ok")
                        if (!ok) misses.add(p[0])
                    }
                    check(rows.size==7 && misses.isEmpty()) { "CH27 $misses" }
                }
            }
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(60)
            while (!job.isDone && System.nanoTime()<deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(2,TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
    @Test fun profile() {
        val app=RuntimeEnvironment.getApplication()
        val db=AppDatabase.create(app,"scope27.db",true)
        val prefs=UserPrefs(app)
        val pool=Executors.newSingleThreadExecutor()
        try {
            AppDatabase.setInstanceForTest(db)
            val scope=requireNotNull(prefs.currentChatHistoryScope())
            check(ModeStore(app).set(AsuMode.ON))
            pool.submit<Unit> { runBlocking {
                val dao=db.memoryControlDao()
                suspend fun cmd(s:String="status")=AdaptiveReads(app,db,prefs,prefs.currentChatHistoryScope(),
                    com.example.asu.ExecutionControl.ticket(app)).control("/strategi $s")
                val initial=requireNotNull(dao.strategyConsent())
                check(initial.enabled && initial.updatedAt==0L)
                val before=cmd()
                check(db.dVerifiedMemoryWriteDao().clearProfileMemoryDataAndRevokePending(scope.profileId,"a".repeat(24),777L)==0)
                check(dao.strategyConsent()!!.consentGeneration>initial.consentGeneration)
                val cleared=cmd()
                check(dao.setEnabled(true))
                val toggled=cmd()
                cmd("aktif")
                val positive=cmd()
                cmd("hapus")
                val kept=cmd()
                cmd("cabut")
                val revoked=cmd()
                check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
                val values=listOf(before,cleared,toggled,positive,kept,revoked,cmd()).map { " aktif." in it }
                println("CH27|H|$values")
                check(values==listOf(false,false,false,true,true,false,false))
            } }.get(30,TimeUnit.SECONDS)
        } finally { pool.shutdownNow(); AppDatabase.setInstanceForTest(null); db.close() }
    }
    @Test fun independentVersions() {
        val book=StrategyBook(RuntimeEnvironment.getApplication().noBackupFilesDir,"race","a")
        book.command("aktif")
        val b=ReadStrategy.Method.BROADCAST
        val f=ReadStrategy.Method.FILE
        check(book.learn(book.load()!!,b,ReadStrategy.Status.INVALID))
        val s=book.load()!!
        check(book.learn(s,f,ReadStrategy.Status.INVALID))
        book.invalidate(s,b) { true }
        val latest=book.load()!!
        val ok=latest.pick(b.goal)==null && latest.pick(f.goal)==f && latest.previous.none { it.method==b }
        println("CH27|I|$ok")
        check(ok)
    }
}
