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
class Android25Test {
    @Test fun composedChat() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"local25.db",true)
        val prefs = UserPrefs(app)
        val audio = app.getSystemService(AudioManager::class.java)!!
        val music = AudioManager.STREAM_MUSIC
        val executor = Executors.newSingleThreadExecutor()
        try {
            AppDatabase.setInstanceForTest(db)
            check(prefs.currentChatHistoryScope() != null)
            prefs.remoteReasoning = false
            check(ModeStore(app).set(AsuMode.OFF))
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
                    val chat = AsuChatOrchestrator(db,prefs)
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
                        override fun frame(frame: GoalFrame) {}
                        override fun event(event: GoalEvent) { events.add(event) }
                        override fun timer(minutes: Int) {}
                        override fun history() = error("unexpected history")
                        override fun media(level: Int) { writes++ }
                        override fun battery(method: String) {}
                        override fun scheduled(local: String, delay: Long) = error("unexpected scheduler")
                    }
                    chat.countdown.observer = probe
                    suspend fun say(input: String, vararg parts: String) {
                        reply=""
                        chat.handleMessage(input,app,probe)
                        check(parts.all { it in reply }) { "turn misses at event count ${events.size}" }
                    }
                    say("Tolong periksa pekerjaan berjalan", "0 berjalan")
                    check(speech.isEmpty())
                    say("Hitung 17 tambah 4", "= 21")
                    check(speech.single() == reply)
                    speech.clear()
                    val awareness = DeviceAwareness(app,chat.memoryManager)
                    check(PowerRecovery.read(app)==null && awareness.batteryReply(false,false)=="Baterai tidak tersedia.")
                    say("Cek baterai dan hitung 8 kali 3","belum diketahui","= 24")
                    app.sendStickyBroadcast(battery(34,50,true))
                    check(PowerRecovery.read(app)==68 && "68%" in awareness.batteryReply(false,false))
                    say("Cek pekerjaan tertunda dan cek baterai dan naikkan volume media","pekerjaan profil","68%","mode ON")
                    check(writes==0 && audio.getStreamVolume(music)==4)
                    check(ModeStore(app).set(AsuMode.ON))
                    speech.clear()
                    say("Periksa tugas gagal dan hitung 6 kali 9","0 gagal","= 54")
                    say("Status pekerjaan Termux terakhir dan hitung 6 kali 9","Termux","= 54")
                    check(speech.isEmpty())
                    say("Pasang timer 9 menit dan cek pekerjaan tertunda","sisa 9 menit","pekerjaan profil")
                    say("Hitung 12 kali 3 dan cek baterai dan catat hasil hitungan","= 36","68%","• 36")
                    say("Ralat timer jadi 7 menit","sisa 7 menit")
                    say("Cek volume media lalu naikkan volume media lalu cek volume media dan catat hasilnya",
                        "terbaca 4/","4 → 5","terbaca 5/","• 5/")
                    check(writes==1 && audio.getStreamVolume(music)==5)
                    check(events.sumOf { it.effects }==3)
                    check(events.map { it.phase }.toSet()==GoalEvent.Phase.values().toSet())
                    speech.clear()
                    val jobs = db.termuxJobDao()
                    val before = jobs.getRecentJobs()
                    say("Tolong periksa hasil Termux sebelumnya", "Belum ada pekerjaan Termux", "bukti berkas")
                    say("Cek ulang hasil Termux tadi", "Ditahan")
                    check("Belum ada pekerjaan Termux" !in reply && jobs.getRecentJobs() == before)
                    val receipt = com.example.asu.data.TermuxJobManager.createJob(app,"echo synthetic")
                    val day = YesterdayWork.period()
                    val ended = receipt.copy(status="SUCCEEDED",exitCode=0,createdAt=day.first,updatedAt=day.last)
                    suspend fun dated(row: com.example.asu.termux.TermuxJobEntity, expected: String) {
                        jobs.insertOrUpdate(row)
                        say("Kemarin perintah terakhir Termux sukses nggak?",expected)
                        check("synthetic" !in reply && jobs.getJobById(row.jobId)==row)
                        if (expected != "Kode keluar 0") check("Kode keluar 0" !in reply)
                    }
                    dated(ended.copy(updatedAt=day.last+1),"kemarin belum dapat diverifikasi")
                    dated(ended.copy(createdAt=day.first-1),"kemarin belum dapat diverifikasi")
                    dated(ended.copy(status="RESULT_UNKNOWN",exitCode=null),"Periksa hasil pada target")
                    dated(ended,"Kode keluar 0")
                    check("bukti terpisah" in reply && speech.isEmpty() && jobs.getRecentJobs().size==before.size+1)
                    check(prefs.rotateChatHistorySession())
                    say("Ralat timer jadi 4 menit","Durasi mana")
                    check(events.sumOf { it.effects }==3)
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
