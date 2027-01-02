package com.example.asu.chat

import android.app.AlarmManager
import android.app.NotificationManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Looper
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

/** Supplemental end-to-end checks. Not included in the frozen eligibility denominator. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,33])
class ChatProbe22Test {
    @Test fun effects() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"probe22.db",true)
        val prefs = UserPrefs(app)
        val audio = app.getSystemService(AudioManager::class.java)!!
        val music = AudioManager.STREAM_MUSIC
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)!!)
        val executor = Executors.newSingleThreadExecutor()
        try {
            AppDatabase.setInstanceForTest(db)
            check(ModeStore(app).set(AsuMode.ON))
            check(prefs.currentChatHistoryScope() != null)
            prefs.remoteReasoning = false
            audio.setStreamVolume(music,5,0)
            shadowOf(app.getSystemService(BatteryManager::class.java)!!).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,71)
            shadowOf(app.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
            val job = executor.submit<Unit> {
                runBlocking {
                    val chat = AsuChatOrchestrator(db,prefs)
                    var reply = ""
                    var voice = ""
                    val listener = object : ChatOrchestratorListener {
                        override fun onUserMessageAdded(text: String) = Unit
                        override fun onAiMessageAdded(text: String) { reply = text }
                        override fun onAiMessageUpdated(text: String) { reply = text }
                        override fun onSpeechRequested(text: String) { voice = text }
                        override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
                    }
                    var index = 0
                    suspend fun say(q: String, vararg tokens: String, effect: () -> Boolean) {
                        reply = ""
                        voice = ""
                        val start = System.nanoTime()
                        chat.handleMessage(q,app,listener)
                        val nanos = System.nanoTime() - start
                        check(reply == voice && tokens.all { it in reply } && effect()) { "case ${index+1}: $reply" }
                        check(shadowOf(app).nextStartedActivity == null)
                        println("CHAT22|${android.os.Build.VERSION.SDK_INT}|${++index}|$nanos")
                    }
                    say("hitung 7 + 8","= 15") { true }
                    say("berapa 16 kali 3","= 48") { true }
                    say("hitung 24 bagi 6 dong","= 4") { true }
                    say("cek baterai dan catat kabel","71%","Draf di Chat saja","kabel") { true }
                    say("kecilkan volume media dikit","5 → 4") { audio.getStreamVolume(music)==4 }
                    say("tolong naikin suara media","4 → 5") { audio.getStreamVolume(music)==5 }
                    say("jangan kecilkan volume media, kecilkan volume media","larangan") { audio.getStreamVolume(music)==5 }
                    say("pasang timer 2 menit, ralat 9 menit","9 menit") { alarms.scheduledAlarms.isEmpty() }
                    say("batalkan timer 5 menit","tidak cocok") { true }
                    say("cek timer","sisa 9 menit") { true }
                    say("ingatkan aku dalam 12 menit","tercatat") { alarms.scheduledAlarms.size==1 }
                    say("ubah pengingat jadi 8 menit","8 menit") { alarms.scheduledAlarms.size==1 }
                    say("batalkan pengingat","dibatalkan") { alarms.scheduledAlarms.isEmpty() }
                    say("cek timer","sisa 9 menit") { true }
                    say("batalkan timer","dihentikan") { true }
                    say("hitung 7 bagi 0 lalu pasang timer 1 menit. Catat cek","nol","ditahan","Draf di Chat") { true }
                    say("cek timer","Tidak ada timer") { alarms.scheduledAlarms.isEmpty() }
                    say("cek baterai dan cek volume media","71%","Volume media terbaca 5/") { audio.getStreamVolume(music)==5 }
                    say("jangan turunkan volume, kecilkan volume media","larangan") { audio.getStreamVolume(music)==5 }
                    say("hitung 42 bagi 7?","= 6") { true }
                    check(db.chatDao().getRecentMessagesForScope(prefs.currentChatHistoryScope()!!.profileId,
                        prefs.currentChatHistoryScope()!!.sessionId).isEmpty())
                }
            }
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(90)
            while (!job.isDone && System.nanoTime()<deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1,TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
