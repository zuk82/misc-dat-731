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
class Challenge26Test {
    @Test fun paired() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"ch26.db",true)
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
                        override fun timer(minutes: Int) {}
                        override fun history() = error("unexpected history")
                        override fun media(level: Int) { writes++ }
                        override fun battery(method: String) {}
                        override fun scheduled(local: String, delay: Long) = error("unexpected scheduler")
                    }
                    val misses = mutableListOf<String>()
                    suspend fun turn(id:String, input:String, ops:String, states:String, methods:String, vararg marks:String) {
                        events.clear()
                        trace.clear()
                        reply=""
                        chat.countdown.observer=probe
                        val start=System.nanoTime()
                        chat.handleMessage(input,app,probe)
                        val elapsed=System.nanoTime()-start
                        val evidence=events.filter { it.phase==GoalEvent.Phase.EVIDENCE }
                        val actual=evidence.joinToString(","){it.op.name}
                        val outcome=evidence.joinToString(""){it.state!!.name.take(1)}
                        val attempts=trace.joinToString(",")
                        val plan=events.filter { it.phase==GoalEvent.Phase.PLANNER }.joinToString(","){it.op.name}
                        val adapters=events.filter { it.phase==GoalEvent.Phase.ADAPTER }.joinToString(","){it.op.name}
                        val match=marks.all { it in reply }
                        val ok=actual==ops && plan==ops && outcome==states && attempts==methods && match
                        if (!ok) misses.add(id)
                        println("CH26|$id|$actual|$plan|$adapters|$attempts|$outcome|$match|"+evidence.sumOf{it.effects}+"|"+reply.count{it=='?'}+"|$elapsed|$ok")
                    }
                    fun property(n:Int) = shadowOf(app.getSystemService(BatteryManager::class.java)!!)
                        .setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,n)
                    fun supply(n:Int) = app.sendStickyBroadcast(battery(n,100,true))
                    val disk=app.filesDir
                    org.robolectric.shadows.ShadowStatFs.registerStats(disk,0,0,0)
                    chat.handleMessage("/strategi aktif",app,probe)
                    supply(43)
                    turn("B1","Tolong cek baterai dan hitung 6 kali 4","POWER,CALC","VV","PROPERTY,BROADCAST","43%","= 24")
                    turn("D1","Cek sisa penyimpanan internal dan hitung 9 tambah 2","STORAGE,CALC","VV","STAT,FILE","MiB","= 11")
                    chat=AsuChatOrchestrator(db,prefs)
                    supply(51)
                    turn("B2","Hitung 7 kali 3 lalu cek batre","CALC,POWER","VV","BROADCAST","= 21","51%")
                    turn("D2","Hitung 8 kali 4 dan lihat ruang kosong internal","CALC,STORAGE","VV","FILE","= 32","MiB")
                    org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(61))
                    property(72)
                    org.robolectric.shadows.ShadowStatFs.registerStats(disk,8192,4096,4096)
                    turn("B3","Periksa daya dan hitung 3 kali 3","POWER,CALC","VV","PROPERTY","72%","= 9")
                    turn("D3","Periksa penyimpanan internal dan hitung 10 kali 2","STORAGE,CALC","VV","STAT","MiB","= 20")
                    property(-1)
                    supply(110)
                    turn("C1","Cek daya dan hitung 9 kali 3","POWER,CALC","HV","PROPERTY,BROADCAST","= 27")
                    turn("C2","Cek baterai. Gunakan aplikasi Komet","POWER,OTHER","HH","")
                    turn("T1","Pasang timer 8 menit","START","V","","8 menit")
                    turn("T2","Hitung 4 kali 9 dong","CALC","V","","= 36")
                    turn("T3","Ralat timer jadi 6 menit","REPLACE","V","","6 menit")
                    check(writes==0 && misses.isEmpty()) { "CH26 misses $misses" }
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
}
