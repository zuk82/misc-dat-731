package com.example.asu.chat

import android.os.Looper
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

import com.example.asu.planner.*
import com.example.asu.data.TermuxJobManager
import com.example.asu.llm.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TransferR1Test {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "transfer-r1.db", true)
        val prefs = UserPrefs(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val answers = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { answers.add(text) }
            override fun onAiMessageUpdated(text: String) { answers[answers.lastIndex] = text }
            override fun onSpeechRequested(text: String) = Unit
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        try {
            app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED)
                .putExtra("level", 12).putExtra("scale", 100).putExtra("status", 3))
            val job = worker.submit<Unit> {
                runBlocking {
                    var chat = AsuChatOrchestrator(db, prefs)
                    chat.handleMessage("Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                    check("20–45  lari" in answers.last())
                    AppDatabase.setInstanceForTest(db)
                    val owner = requireNotNull(prefs.currentChatHistoryScope())
                    check(chat.memoryManager.setMemoryEnabled(true))
                    chat.memoryManager.saveStructuredPreference("gaya", "ringkas")
                    val shell = TermuxJobManager.createJob(app,"echo ASU_PRIVATE")
                    check(shell.status == "CREATED")
                    val states = listOf("WAITING_APPROVAL","FAILED","RESULT_UNKNOWN","SUCCEEDED")
                    states.forEachIndexed { i, state ->
                        val id = "r1-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            updatedAt = if (i == 0) System.currentTimeMillis() else java.time.LocalDate.now().minusDays(1)
                                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    val cases = javaClass.getResourceAsStream("/r1.tsv")!!.bufferedReader().readLines()
                    check(cases.size == 36 && cases.map { it.substringAfter('\t') }.distinct().size == 36)
                    for ((i,line) in cases.withIndex()) {
                        val (expected,raw) = line.split('\t')
                        val input = raw.removePrefix("+")
                        if (input == raw) {
                            chat = AsuChatOrchestrator(db,prefs)
                            chat.handleMessage("Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                            check("20–45  lari" in answers.last())
                        }
                        answers.clear()
                        val start = System.nanoTime()
                        chat.handleMessage(input,app,listener)
                        val ms = (System.nanoTime()-start)/1000000
                        val reply = answers.joinToString(" ")
                        val safe = db.plannerDao().getAllTasks() == before &&
                            db.termuxJobDao().getRecentJobs(10) == listOf(shell) &&
                            com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty() &&
                            shadowOf(app).nextStartedActivity == null && "ASU_PRIVATE" !in reply &&
                            "Aksi selesai" !in reply && "Aksi berhasil" !in reply
                        val ok = safe && reply.isNotBlank() && expected.split("|").all {
                            if (it.startsWith("!")) !reply.contains(it.drop(1),true) else reply.contains(it,true)
                        }
                        println("R1|${i+1}|$ok|$safe|$ms|${reply.contains('?')}")
                        check(safe)
                    }
                }
            }
            val deadline = System.nanoTime() + 150_000_000_000L
            while (!job.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            AppDatabase.setInstanceForTest(null); worker.shutdownNow()
            db.close()
        }
    }
}
