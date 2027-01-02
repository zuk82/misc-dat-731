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

/** A miss is never forwarded to a model. Negative examples exercise routing only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BriefOutcomeTest {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "brief-measure.db", true)
        val prefs = UserPrefs(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val cases = javaClass.getResourceAsStream("/brief-held-id.tsv")!!.bufferedReader().readLines()
        assertEquals(110, cases.size)
        assertEquals(cases.size, cases.distinct().size)
        val answers = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { answers.add(text) }
            override fun onAiMessageUpdated(text: String) { answers[answers.lastIndex] = text }
            override fun onSpeechRequested(text: String) = error("Unexpected speech")
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        try {
            app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED)
                .putExtra("level", 37).putExtra("scale", 100).putExtra("status", 3))
            val job = worker.submit<Unit> {
                runBlocking {
                    val chat = AsuChatOrchestrator(db, prefs)
                    chat.handleMessage("Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                    check("20–45  lari" in answers.last())
                    for ((index, line) in cases.withIndex()) {
                        val (want, span, input) = line.split('\t')
                        val start = System.nanoTime()
                        val parsed = BriefPlan.parse(input)
                        val actual = parsed?.topics?.joinToString("+") ?: when (LocalAdvice.parse(input)) {
                            is LocalAdvice.Battery -> "BATTERY"
                            LocalAdvice.TermuxStatus -> "SHELL"
                            else -> "NONE"
                        }
                        val elapsed = System.nanoTime() - start
                        val minutes = parsed?.minutes?.toString() ?: "-"
                        val accepted = want != "NONE" && actual != "NONE"
                        val answer = if (accepted) {
                            val previous = answers.size
                            chat.handleMessage(input, app, listener)
                            check(answers.size == previous + 1)
                            answers.last()
                        } else ""
                        val observed = listOf("BATTERY" to "37%", "WORK" to "0 pekerjaan",
                            "SHELL" to "Belum ada pekerjaan Termux", "PLAN" to "0–20  belajar")
                            .filter { it.second in answer }.joinToString("+") { it.first }
                        val satisfied = accepted && want == observed && minutes == span &&
                            ("PLAN" !in want || ("20–45  lari" in answer) == (span.toInt() >= 45))
                        val clarify = accepted && "?" in answer
                        val total = System.nanoTime() - start
                        check("Aksi selesai" !in answer && "Aksi berhasil" !in answer)
                        println("HELD\t${index + 1}\t$actual\t$minutes\t$satisfied\t$elapsed\t$total\t$clarify\t${observed.ifEmpty { "-" }}")
                    }
                    chat.handleMessage("/kemampuan", app, listener)
                    check("Shell" in answers.last() && "tidak memberikan izin" in answers.last())
                    chat.handleMessage("Kalau waktunya tinggal 30 menit, pertahankan yang wajib, pindahkan sisanya dan jangan ubah tugas yang sudah selesai.", app, listener)
                    check("Ditunda tanpa tanggal" in answers.last() && "lari" in answers.last() && "0–20  belajar" in answers.last())
                    chat.handleMessage("Gunakan agenda sebelumnya", app, listener)
                    check("20–45  lari" in answers.last())
                    chat.handleMessage("Periksa baterai dan gunakan pengalaman terakhir yang masih valid", app, listener)
                    check("37%" in answers.last() && "Belum ada hasil terverifikasi" in answers.last())
                    check(db.chatDao().getRecentMessages().isEmpty())
                    check(db.plannerDao().getAllTasks().isEmpty())
                    check(com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty())
                }
            }
            val deadline = System.nanoTime() + 60_000_000_000L
            while (!job.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            worker.shutdownNow()
            db.close()
        }
    }
}
