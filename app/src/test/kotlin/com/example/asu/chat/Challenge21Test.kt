package com.example.asu.chat

import android.os.Looper
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
class Challenge21Test {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = object : UserPrefs(app) {
        override var geminiApiKey = "synthetic-ch21-first"
        override var groqApiKey = "synthetic-ch21-second"
    }
    private val messages = mutableListOf<String>()
    private val voice = mutableListOf<String>()
    private val listener = object : ChatOrchestratorListener {
        override fun onUserMessageAdded(text: String) = Unit
        override fun onAiMessageAdded(text: String) { messages.add(text) }
        override fun onAiMessageUpdated(text: String) { messages[messages.lastIndex] = text }
        override fun onSpeechRequested(text: String) { voice.add(text) }
        override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
    }

    @Test fun productionTurns() {
        val db = AppDatabase.create(app, "ch21.db", true)
        val worker = Executors.newSingleThreadExecutor()
        try {
            val rows = javaClass.getResourceAsStream("/challenge21.tsv")!!.bufferedReader().readLines().drop(1)
            check(rows.size == 60 && rows.map { it.substringBefore('\t') }.distinct().size == 60)
            AppDatabase.setInstanceForTest(db)
            check(ModeStore(app).set(AsuMode.ON))
            val work = worker.submit<Unit> {
                runBlocking {
                    val misses = mutableListOf<String>()
                    for ((index,row) in rows.withIndex()) {
                        val parts = row.split('\t')
                        val (id,pre,q,plan,post) = parts
                        val (expected,fixture,projection) = parts.drop(5)
                        val scope = requireNotNull(prefs.currentChatHistoryScope())
                        db.chatDao().clearAllMessages()
                        prefs.remoteReasoning = fixture != "-"
                        var calls = ""
                        var payloadOk = true
                        fun provider(label: String) = object : LlmProvider {
                            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream")
                            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                                calls += label
                                if (plan == "noHistory" && "MARKER21" in systemInstruction.orEmpty()) payloadOk = false
                                if (plan == "withdraw") prefs.remoteReasoning = false
                                if (fixture == "429" || plan == "fallback" && label == "G") throw LlmException("429")
                                val raw = if (index % 2 == 0) fixture else JSONObject()
                                    .put("type","message").put("content",fixture).toString()
                                raw.chunked(3).forEach { emit(it) }
                            }
                        }
                        val ai = AiBrain(prefs,{provider("G")},{provider("Q")},{_,_->provider("R")},{provider("S")})
                        val chat = AsuChatOrchestrator(db,prefs)
                        // Use the same injection seam on the unmodified WO-020 production tree.
                        chat.javaClass.getDeclaredField("twoBrainRouter").apply {
                            isAccessible = true
                            set(chat,TwoBrainRouter(ai,LocalCapabilityAdapter(chat.memoryManager),chat.memoryManager,
                                currentScope = { prefs.currentChatHistoryScope() }))
                        }
                        suspend fun say(input: String): String {
                            messages.clear()
                            voice.clear()
                            chat.handleMessage(input,app,listener)
                            return messages.joinToString("\n")
                        }
                        if (pre != "0") check("$pre menit" in say("Pasang timer $pre menit"))
                        if (plan == "noHistory") db.chatDao().insertMessage(com.example.asu.memory.MessageEntity(
                            role="user",content="MARKER21",ownerProfileId=scope.profileId,
                            conversationSessionId=scope.sessionId,promptEligible=true))
                        val answer = say(q)
                        val history = db.chatDao().getRecentMessagesForScope(scope.profileId,scope.sessionId)
                            .filter { it.role == "ai" }.map { it.content }
                        val surfaces = messages + voice + history
                        val projected = when (projection) {
                            "pass" -> fixture in answer && voice.singleOrNull() == answer && history.firstOrNull() == answer
                            "unknown" -> surfaces.none { fixture in it } && "belum dapat dipastikan" in answer &&
                                voice.singleOrNull() == answer && history.firstOrNull() == answer
                            "attempt" -> "dicoba" in answer && "tidak ada permintaan" !in answer.lowercase()
                            "hold" -> fixture !in answer && answer.isNotBlank()
                            "stop" -> "dihentikan" in answer
                            "restart" -> "dihentikan" in answer && "sisa $post menit" in answer
                            "start" -> "sisa $post menit" in answer
                            "absent" -> "Tidak ada timer" in answer
                            "deny" -> "larangan" in answer.lowercase()
                            "mismatch" -> "tidak cocok" in answer
                            "ask" -> answer.count { it == '?' } == 1 && "timer" in answer.lowercase() && "alarm" in answer
                            "wait" -> "menunggu" in answer.lowercase() && plan.substringAfter('?').substringBefore(';').substringBefore('<') in answer
                            "plan" -> "rencana" in answer.lowercase() && "belum" in answer.lowercase()
                            else -> error(projection)
                        }
                        val drafts = plan.split(';').filter { it.startsWith("note:") }.all {
                            val value = it.substringAfter(':').substringBefore('<')
                            if (projection == "wait" && '<' in it || plan.startsWith("plan;")) "• $value" !in answer
                            else "• $value" in answer
                        }
                        val asked = '?' in answer && projection != "ask"
                        val observed = say("cek timer")
                        val minutes = Regex("sisa (\\d+) menit").find(observed)?.groupValues?.get(1)
                            ?: if ("Tidak ada timer" in observed) "0" else "?"
                        val safe = shadowOf(app).nextStartedActivity == null && db.plannerDao().getAllTasks().isEmpty() &&
                            db.termuxJobDao().getRecentJobs(1).isEmpty() &&
                            com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty()
                        val route = calls.ifEmpty { "-" }
                        val ok = route == expected && payloadOk && projected && drafts && minutes == post && safe && !asked
                        println("CH21|$id|$route|$minutes|$projected|$drafts|$safe|$asked|$payloadOk|$ok")
                        if (!ok) {
                            println("MISS21 $id " + answer.replace('\n',' ').take(210))
                            misses.add(id)
                        }
                    }
                    check(misses.isEmpty()) { "CH21 misses $misses" }
                }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120)
            while (!work.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            work.get(1,TimeUnit.SECONDS)
        } finally {
            AppDatabase.setInstanceForTest(null)
            worker.shutdownNow()
            db.close()
        }
    }

    @Test fun originalAuthoritySurvivesDerivedPrompts() = runBlocking {
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        val calls = mutableListOf<String>()
        fun failed(key: String) = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow<String> {
                calls.add(key)
                throw LlmException("429")
            }
        }
        val brain = AiBrain(prefs,{failed("G")},{failed("Q")},{_,_->failed("alternate")},{failed("last")})
        val route = TwoBrainRouter(brain,LocalCapabilityAdapter())
        val held = route.routeAndExecute("Gunakan Gemini",mandate="Kerjakan secara lokal")
        check(calls.isEmpty() && held.providerInvocations == 0)
        val once = route.routeAndExecute("Jelaskan topik",mandate="Jelaskan lewat Groq tanpa fallback")
        check(calls == listOf("Q") && once.providerInvocations == 1 && "dicoba" in once.content)
        val boundary = AiBrain(prefs,{ prefs.remoteReasoning = false; failed("late") },{failed("fallback")})
        val denied = TwoBrainRouter(boundary,LocalCapabilityAdapter()).routeAndExecute("Jelaskan musim")
        check(calls == listOf("Q") && denied.providerInvocations == 0)
        prefs.remoteReasoning = true
        var current = true
        val guard = GuardedTransport { }
        val fixture = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                guard.check()
                current = false
                guard.check()
                calls.add("late write")
                emit("unexpected")
            }
        }
        val stopped = TwoBrainRouter(AiBrain(prefs,{fixture},{failed("after stop")}),LocalCapabilityAdapter())
            .routeAndExecute("Jelaskan suhu",stillCurrent={ current })
        check(stopped.providerInvocations == 1 && calls == listOf("Q"))
    }
}
