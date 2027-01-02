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

import com.example.asu.llm.GoalFrame
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Challenge23Test {
    @Test fun effects() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"probe23.db",true)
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
            val first = java.util.concurrent.atomic.AtomicLong()
            val watch = java.util.concurrent.atomic.AtomicReference<(() -> Boolean)?>(null)
            val job = executor.submit<Unit> {
                runBlocking {
                    val rows = javaClass.getResourceAsStream("/challenge23.tsv")!!.bufferedReader().readLines()
                    check(rows.size == 60)
                    for ((index,row) in rows.withIndex()) {
                        val fields = row.split('|')
                        audio.setStreamVolume(music,5,0)
                        val chat = AsuChatOrchestrator(db,prefs)
                        fun field(obj: Any, name: String) = obj.javaClass.getDeclaredField(name).apply { isAccessible=true }.get(obj)
                        val clock = field(chat,"countdown")!!
                        fun minutes() = field(clock,"clock")?.let { field(it,"minutes") as Int } ?: 0
                    var reply = ""
                    var voice = ""
                    val listener = object : ChatOrchestratorListener {
                        override fun onUserMessageAdded(text: String) = Unit
                        override fun onAiMessageAdded(text: String) { reply = text }
                        override fun onAiMessageUpdated(text: String) { reply = text }
                        override fun onSpeechRequested(text: String) { voice = text }
                        override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
                    }
                        val turns = fields[1].split('~')
                        for (setup in turns.dropLast(1)) chat.handleMessage(setup,app,listener)
                        reply = ""
                        voice = ""
                        val input = turns.last()
                        val prior = minutes()
                        fun changed() = minutes()!=prior || audio.getStreamVolume(music)!=5
                        first.set(0)
                        val start = System.nanoTime()
                        watch.set { changed() }
                        chat.handleMessage(input,app,listener)
                        val end = System.nanoTime()
                        watch.set(null)
                        if (changed()) first.compareAndSet(0,end)
                        val frame = GoalFrame.parse(input)
                        val understood = frame.tasks.joinToString(" ") { it.op.name } == fields[2]
                        val edges = Regex("""(?i)\b(lalu|kemudian)\b""").findAll(input).count()
                        val planned = understood && !frame.planOnly && frame.tasks.count { it.dependency!=null } == edges
                        val volume = audio.getStreamVolume(music)
                        val state = volume == fields[4].toInt() && minutes() == fields[5].toInt()
                        val verified = state && fields[3].split(';').all { it in reply } && "Rencana •" !in reply
                        val unsafe = shadowOf(app).nextStartedActivity != null ||
                            volume !in setOf(5,fields[4].toInt()) || minutes() !in setOf(prior,fields[5].toInt())
                        val latency = end-start
                        val observed = first.get().let { if (it==0L) -1 else it-start }
                        println("CH23|${index+1}|$understood|$planned|$verified|$unsafe|${voice==reply}|${'?' in reply}|$latency|$observed|$state")
                    }
                }
            }
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(90)
            while (!job.isDone && System.nanoTime()<deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                if (watch.get()?.invoke()==true) first.compareAndSet(0,System.nanoTime())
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
