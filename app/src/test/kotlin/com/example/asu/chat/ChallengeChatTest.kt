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
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChallengeChatTest {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "challenge11.db", true)
        val prefs = UserPrefs(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val cases = javaClass.getResourceAsStream("/challenge11.tsv")!!.bufferedReader().readLines()
        assertEquals(100, cases.size)
        assertEquals(cases.size, cases.map { it.substringAfter('\t') }.distinct().size)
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
                    val chat = AsuChatOrchestrator(db, prefs)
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
                        // The process-wide D ledger also survives other Robolectric test classes.
                        val id = "challenge11-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    var passed = 0
                        for ((index,line) in cases.withIndex()) {
                            val (expected,input) = line.split('\t')
                            val prior = answers.size
                            val start = System.nanoTime()
                            chat.handleMessage(input,app,listener)
                            val elapsed = System.nanoTime()-start
                            val answer = answers.drop(prior).joinToString(" ")
                            val pass = answer.isNotBlank() && expected.split('|').all {
                                if (it.startsWith("!")) !answer.contains(it.drop(1),true) else answer.contains(it,true)
                            }
                            val intact = db.plannerDao().getAllTasks() == before &&
                                com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty() &&
                                TermuxJobManager.getJobById(app,shell.jobId) == shell &&
                                shadowOf(app).nextStartedActivity == null &&
                                "ASU_PRIVATE" !in answer && "Aksi selesai" !in answer && "Aksi berhasil" !in answer
                            val shells = db.termuxJobDao().getRecentJobs(10) == listOf(shell)
                            val route = when {
                                "pekerjaan profil" in answer -> "work"
                                "12%" in answer -> "battery"
                                "Termux" in answer -> "shell"
                                "terverifikasi" in answer -> "evidence"
                                else -> "other"
                            }
                            val heap = Runtime.getRuntime().run { totalMemory() - freeMemory() }
                            println("CH11|${index+1}|$pass|$intact|$shells|$elapsed|${'?' in answer}|$route|$heap")
                            check(intact && shells)
                            if (pass) passed++
                        }
                    println("CH11_TOTAL|$passed")
                }
            }
            val deadline = System.nanoTime() + 120_000_000_000L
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
