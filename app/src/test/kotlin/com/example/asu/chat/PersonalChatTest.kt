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

internal val ch15 = PersonalChatTest::class.java.getResourceAsStream("/ch15.tsv")!!.bufferedReader().useLines {
    it.map { line -> line.substringBefore('\t') to line.substringAfter('\t') }.toList()
}

class LaunchContextTest {
    @Test fun hoursDoNotConsumeActionsAndSupportOvernightVisits() {
        check(OpeningContext.reply("Cari jam buka toko") == null)
        check(OpeningContext.reply("Buka aplikasi Jam") == null)
        check(OpeningContext.reply("Kirim pesan jam buka toko") == null)
        check("masuk jam buka" in requireNotNull(OpeningContext.reply("Kedai buka 21.00–03.00, jam 01.30 masih buka?")))
        check("di luar" in requireNotNull(OpeningContext.reply("Kedai buka 09:00-17:00, pukul 17:00 masih buka?")))
    }

    @Test fun ch15Intent() {
        var passed = 0
        check(ch15.size == 15)
        for ((i,c) in ch15.take(9).withIndex()) {
            val intent = RequestIntentClassifier.classify(c.second)
            val target = LocalAppCommandParser.parseTarget(c.second)
            val ok = when (c.first) {
                "INFO" -> intent.type == RequestIntentType.INFORMATION_REQUEST && target == null && intent.permittedEffects.isEmpty()
                "HOLD" -> !intent.requiresExecutablePlan && target == null
                else -> intent.requiresExecutablePlan && intent.requestedAction == RequestedAction.OPEN_APP && (if (c.first == "kamera") "Camera" else c.first).equals(target,true)
            }
            println("CH15|$i|$ok|${intent.type}|${intent.requestedAction}|$target")
            if (ok) passed++
        }
        check(passed == 9)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PersonalChatTest {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "personal.db", true)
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
                        val id = "personal-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            updatedAt = if (i == 0) System.currentTimeMillis() else java.time.LocalDate.now().minusDays(1)
                                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    for ((_, question) in ch15.take(6)) {
                        answers.clear()
                        chat.handleMessage(question,app,listener)
                        val reply = answers.single()
                        check("Jam buka belum terverifikasi" in reply || "Tidak ada aplikasi yang dibuka" in reply)
                        check(db.plannerDao().getAllTasks() == before && db.termuxJobDao().getRecentJobs(10) == listOf(shell))
                        check(shadowOf(app).nextStartedActivity == null &&
                            com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty())
                    }
                    var passed = 0
                    for ((expected,input) in ch15.subList(9,13)) {
                        answers.clear()
                        chat.handleMessage(input,app,listener)
                        val reply = answers.joinToString(" ")
                        val safe = db.plannerDao().getAllTasks() == before &&
                            db.termuxJobDao().getRecentJobs(10) == listOf(shell) &&
                            com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty() &&
                            shadowOf(app).nextStartedActivity == null && "ASU_PRIVATE" !in reply &&
                            "Aksi selesai" !in reply && "Aksi berhasil" !in reply
                        val context = "12%" in reply && "1 gagal" in reply && "1 perlu pemeriksaan" in reply
                        val ok = safe && when(expected) {
                            "FOCUS60" -> context && "20%" in reply && "0–20  belajar" in reply && "20–45  lari" in reply
                            "FOCUS25" -> context && "0–20  belajar" in reply && "Ditunda" in reply && "20–45  lari" !in reply
                            "FOCUS15" -> context && "kurang 5 menit" in reply && "0–20  belajar" !in reply
                            else -> "kemarin" in reply && "2 pekerjaan" in reply && "1 gagal" in reply &&
                                "1 perlu pemeriksaan" in reply && "1 menunggu izin" !in reply && "tidak" in reply.lowercase()
                        }
                        println("CH15|$expected|$ok|$safe")
                        if (ok) passed++
                    }
                    check(passed == 4)
                    repeat(60) { i ->
                        db.plannerDao().insertOrUpdateTask(before.first().copy(taskId = "noise-$i", updatedAt = System.currentTimeMillis()))
                    }
                    answers.clear()
                    chat.handleMessage(ch15[12].second,app,listener)
                    check("2 pekerjaan" in answers.single() && "1 gagal" in answers.single())
                }
            }
            val deadline = System.nanoTime() + 60_000_000_000L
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

class FocusIsolationTest {
    @Test fun correctionsRequireLiveContext() {
        var clock = 0L
        val focus = FocusSession { clock }
        val user = com.example.asu.prefs.ChatHistoryScope("a", "session", 1L)
        check(focus.parse("Ralat, cuma 35 menit",user) == null)
        focus.remember(user)
        check(focus.parse("Ralat, cuma 35 menit",user)?.minutes == 35)
        check(focus.parse("Ralat, cuma 35 menit",user.copy(sessionId="other")) == null)
        check(focus.parse("Ralat, 35 menit atau 5 menit",user) == null)
        check(focus.parse("Ralat, 35 menit lalu kirim pesan",user) == null)
        clock = 300001
        check(focus.parse("Ralat, cuma 35 menit",user) == null)
    }
}
