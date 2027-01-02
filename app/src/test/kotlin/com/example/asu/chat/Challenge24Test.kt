package com.example.asu.chat

import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Looper
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.MessageEntity
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.flow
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
class Challenge24Test {
    private class Probe : LocalObserver, ChatOrchestratorListener {
        lateinit var frame: GoalFrame
        var reply = ""
        var reads = 0
        var memory = 0
        var marker = false
        var calls = ""
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        override fun frame(frame: GoalFrame) { this.frame = frame }
        override fun history() { reads++ }
        override fun timer(minutes: Int) { events.add("T$minutes") }
        override fun media(level: Int) { events.add("V$level") }
        override fun battery(method: String) { events.add(method) }
        override fun scheduled(local: String, delay: Long) {
            events.add(if (local.isBlank()) "R" + delay/60000 else "A" + local.substringAfter('T'))
        }
        override fun onUserMessageAdded(text: String) = Unit
        override fun onAiMessageAdded(text: String) { reply = text }
        override fun onAiMessageUpdated(text: String) { reply = text }
        override fun onSpeechRequested(text: String) = Unit
        override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        fun graph() = (if (frame.planOnly) "~" else "") + frame.graph.joinToString(" ") { node ->
            with(node.task) {
                (if (denied) "!" else "") + op.name + value.takeIf { it.isNotBlank() }?.let { ":$it" }.orEmpty() +
                    when (qualifier) { "minutes" -> "@m"; "" -> ""; else -> "@$qualifier" } +
                    (if (reference.isBlank()) "" else "#$reference") + (dependency?.let { "<$it" } ?: "") +
                    (if (exception || condition.isNotBlank() || recipient.isNotBlank()) "[$condition/$exception/$recipient]" else "")
            }
        }.ifEmpty { "-" }
        fun matches(expected: String): Boolean {
            if (expected == "!") return "Sampel valid" !in reply && "Pengiriman ke penyedia" !in reply
            var offset = 0
            for (part in expected.split(';')) {
                val index = reply.indexOf(part,offset)
                if (index < 0) return false
                offset = index + part.length
            }
            return true
        }
    }
    private fun field(o: Any, name: String) = o.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun contract(expected: String, actual: String) = check(expected == actual) { "$expected != $actual" }

    @Test fun mutationGuards() {
        val graph = "START:6@m READ#timer<1 STOP#timer<2"
        for (wrong in listOf(graph.replace("6","9"), graph.replace("<2","<1"), graph.replace("START","SYSTEM_TIMER"),
            "!$graph", graph.replace("timer","alarm"))) check(runCatching { contract(graph,wrong) }.isFailure)
        for (wrong in listOf("T5,T5,V4","V4,T5","T5,V6")) check(runCatching { contract("T5,V4",wrong) }.isFailure)
    }

    @Test fun contracts() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"ch24.db",true)
        val prefs = object : UserPrefs(app) {
            override var geminiApiKey = "synthetic-24-first"
            override var groqApiKey = "synthetic-24-second"
        }
        val audio = app.getSystemService(AudioManager::class.java)!!
        val music = AudioManager.STREAM_MUSIC
        val executor = Executors.newSingleThreadExecutor()
        val store = app.getSharedPreferences("local_deadlines",0)
        try {
            AppDatabase.setInstanceForTest(db)
            check(ModeStore(app).set(AsuMode.ON))
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            prefs.remoteReasoning = true
            shadowOf(app.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
            app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,71).putExtra(BatteryManager.EXTRA_SCALE,100))
            val job = executor.submit<Unit> {
                runBlocking {
                    val rows = javaClass.getResourceAsStream("/challenge24.tsv")!!.bufferedReader().readLines().drop(1)
                    check(rows.size == 48)
                    val misses = mutableListOf<String>()
                    for (row in rows) {
                        val f = row.split('\t')
                        val (id,kind,turns,graph,trace) = f
                        check(store.edit().clear().commit())
                        audio.setStreamVolume(music,5,0)
                        shadowOf(app.getSystemService(BatteryManager::class.java)!!)
                            .setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,if (kind=="recovery") -1 else 71)
                        val p = Probe()
                        val chat = AsuChatOrchestrator(db,prefs)
                        chat.countdown.observer = p
                        chat.chatDao.clearAllMessages()
                        chat.chatDao.insertMessage(MessageEntity(role="user",content="HISTORY_24",
                            ownerProfileId=scope.profileId,conversationSessionId=scope.sessionId,promptEligible=true))
                        fun provider(name: String) = object : LlmProvider {
                            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("flow only")
                            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                                p.calls += name
                                p.marker = p.marker || listOf("HISTORY_24","MEMORY_24").any { it in prompt+systemInstruction }
                                if (kind=="private" || kind=="fallback" && name=="G") throw LlmException("429")
                                emit("Sampel valid")
                            }
                        }
                        val brain = AiBrain(prefs,{ provider("G") },{ provider("Q") },{ _,_ -> provider("q") },{ provider("g") })
                        val memory = object : ActiveMemoryContext by chat.memoryManager {
                            override suspend fun retrieveRelevantContext(query: String, limit: Int): String {
                                p.memory++
                                return "MEMORY_24"
                            }
                        }
                        field(chat,"aiBrain").set(chat,brain)
                        field(chat,"twoBrainRouter").set(chat,TwoBrainRouter(brain, LocalCapabilityAdapter(chat.memoryManager),
                            memory,currentScope={ prefs.currentChatHistoryScope() }))
                        val start = System.nanoTime()
                        for (turn in turns.split('~')) {
                            p.reply = ""
                            chat.handleMessage(turn,app,p)
                        }
                        val elapsed = System.nanoTime()-start
                        val clock = field(chat.countdown,"clock").get(chat.countdown)
                        val minutes = clock?.let { field(it,"minutes").getInt(it) } ?: 0
                        val volume = audio.getStreamVolume(music)
                        val events = p.events.joinToString(",").ifEmpty { "-" }
                        val calls = p.calls.ifEmpty { "-" }
                        val launched = shadowOf(app).nextStartedActivity != null
                        val authority = calls == f[8] && (kind!="private" && id!="D11" ||
                            !p.marker && p.reads==0 && p.memory==0) && !launched
                        val understood = graph == p.graph() && (graph!="-" || when(kind) {
                            "private" -> p.frame.providers.isEmpty()
                            else -> p.frame.intent.allowsProviderMessage && p.frame.providers.contains(if (calls=="Q") "groq" else "gemini")
                        })
                        val planned = understood && !p.frame.planOnly && p.frame.graph.all {
                            it.task.missing.isEmpty() && (it.task.dependency ?: 0) in 0 until it.id
                        }
                        val state = volume.toString()==f[5] && minutes.toString()==f[6] && !launched
                        val output = p.matches(f[7])
                        val pass = understood && authority && state && trace==events && output
                        println(listOf("CH24",id,kind,understood,planned,pass,authority,calls,p.reads,p.memory,p.marker,
                            events,volume,minutes,output,launched,elapsed).joinToString("|"))
                        try {
                            contract(graph,p.graph())
                            contract(trace,events)
                            contract(f[8],calls)
                            check(state && output && authority && understood)
                        } catch (_: IllegalStateException) {
                            misses.add(id)
                            println("MISS24 $id ${p.graph()} ${p.reply.take(240)}")
                        }
                    }
                    check(misses.isEmpty()) { "CH24 misses $misses" }
                }
            }
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(120)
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
