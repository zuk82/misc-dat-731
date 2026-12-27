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
class Challenge17Test {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "challenge17.db", true)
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
                        val id = "ch17-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            updatedAt = if (i == 0) System.currentTimeMillis() else java.time.LocalDate.now().minusDays(1)
                                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    val cases = javaClass.getResourceAsStream("/ch17.tsv")!!.bufferedReader().readLines()
                    check(cases.size == 60 && cases.map { it.substringAfter('\t') }.distinct().size == 60)
                    for ((i,line) in cases.withIndex()) {
                        val (expected,input) = line.split('\t')
                        if (i+1 !in setOf(2,4,10,12,20,22,24,35,37,39,41,43)) chat = AsuChatOrchestrator(db,prefs)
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
                        val parsed = FocusSession().parse(input,owner)?.minutes
                        val ok = safe && reply.isNotBlank() && when(expected) {
                            "Y" -> "kemarin" in reply && "2 pekerjaan" in reply && "1 gagal" in reply && "1 perlu pemeriksaan" in reply
                            "NONE" -> listOf("12%","pekerjaan profil","0–20","Dalam Antrean").none { it in reply }
                            "BLOCK" -> "Mode OFF" in reply || "Tidak ada tujuan" in reply
                            "ASK" -> "0–20" !in reply && listOf("pilih","durasi","waktu","menit?").any { reply.contains(it,true) }
                            else -> "12%" in reply && "1 gagal" in reply &&
                                (if (expected.toInt()<20) "kurang 5 menit" in reply else
                                "dari $expected menit" in reply && "0–20  belajar" in reply && (("20–45  lari" in reply) == (expected.toInt()>=45)))
                        }
                        val asks = reply.contains("?")
                        println("CH17|${i+1}|$ok|$safe|$parsed|$ms|$asks")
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
