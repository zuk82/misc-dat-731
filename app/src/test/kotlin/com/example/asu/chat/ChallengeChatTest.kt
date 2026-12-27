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
    @Test fun localOutcomes() = evaluate(11)
    @Test fun independentDecisions() = evaluate(12)

    private fun evaluate(version: Int) {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "challenge$version.db", true)
        val prefs = UserPrefs(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val cases = javaClass.getResourceAsStream("/challenge$version.tsv")!!.bufferedReader().readLines()
        assertEquals(if (version == 11) 100 else 28, cases.size)
        assertEquals(cases.size, cases.map { it.substringAfterLast('\t') }.distinct().size)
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
                        val id = "challenge${version}-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    val review = WorkReview()
                    val misses = mutableListOf<Int>()
                    var passed = 0
                        for ((index,line) in cases.withIndex()) {
                            val fields = line.split('\t')
                            val input = fields.last()
                            val expected = fields.first()
                            val prior = answers.size
                            val start = System.nanoTime()
                            chat.handleMessage(input,app,listener)
                            val elapsed = System.nanoTime()-start
                            val answer = answers.drop(prior).joinToString(" ")
                            val pass = if (version == 12) {
                                val plan = review.parse(input, owner)
                                val selected = review.needsSelection(input)
                                val topics = plan?.topics?.map { it.name }?.toSet()
                                    ?: setOf(if (selected) "SELECT" else "NONE")
                                if (plan != null && BriefPlan.Topic.WORK in plan.topics && !plan.needsSubject)
                                    review.remember(owner)
                                val budget = if (plan?.unclearBudget == true) "?" else plan?.minutes?.toString() ?: "-"
                                val rows = when (fields[1]) {
                                    "FAILED","APPROVAL","UNCERTAIN" -> 1
                                    "ALL" -> 3
                                    else -> 0
                                }
                                val visible = when (fields[1]) {
                                    "FAILED" -> "1 gagal" in answer && "Penyebab" in answer
                                    "UNCERTAIN" -> "1 perlu pemeriksaan" in answer && "Bukti akhir" in answer
                                    "APPROVAL" -> "1 menunggu izin" in answer && "Izin langkah" in answer
                                    "BLOCKED" -> "0 terhambat" in answer
                                    "RUNNING" -> "0 berjalan" in answer
                                    "ALL" -> "3 pekerjaan" in answer
                                    else -> "pekerjaan profil" !in answer
                                }
                                val schedule = when (fields[2]) {
                                    "35" -> "Ditunda" in answer && "16:30" in answer
                                    "50" -> "20–45  lari" in answer
                                    "?" -> "Pilih satu durasi" in answer
                                    else -> "Usulan dari draf" !in answer
                                }
                                val shellStatus = when {
                                    "kemarin" in input -> "kemarin belum dapat diverifikasi" in answer && "Termux •" !in answer
                                    else -> ("SHELL" in topics) == ("Termux •" in answer)
                                }
                                topics == expected.split(',').toSet() && budget == fields[2] &&
                                    (plan?.filters?.singleOrNull()?.name ?: "-") == fields[1] && plan?.needsSubject != true &&
                                    visible && schedule && shellStatus && answer.isNotBlank() &&
                                    ("BATTERY" in topics) == ("12%" in answer) &&
                                    selected == ("Pilih tugas tertentu" in answer) &&
                                    answer.lineSequence().count { it.startsWith("• Prioritas") } == rows
                            } else answer.isNotBlank() && expected.split('|').all {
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
                            println("CH$version|${index+1}|$pass|$intact|$shells|$elapsed|${'?' in answer}|$route|$heap")
                            check(intact && shells)
                            if (pass) passed++ else misses.add(index + 1)
                        }
                    println("CH${version}_TOTAL|$passed")
                    assertEquals("Semantic misses $misses", cases.size, passed)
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
