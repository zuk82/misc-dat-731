package com.example.asu.specialist

import android.os.Looper
import com.example.asu.chat.AsuChatOrchestrator
import com.example.asu.chat.ChatOrchestratorListener
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BriefIntegrationTest {
    @Test fun localReasoningDoesNotDependOnExecutionMode() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "brief-test.db", true)
        val prefs = UserPrefs(app)
        val modes = com.example.asu.monitor.ModeStore(app)
        val original = modes.get()
        val answers = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { answers.add(text) }
            override fun onAiMessageUpdated(text: String) { answers[answers.lastIndex] = text }
            override fun onSpeechRequested(text: String) = error("Unexpected speech")
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED)
                .putExtra("level", 12).putExtra("scale", 100).putExtra("status", 3))
            val job = worker.submit<Unit> {
                runBlocking {
                    // Open and check the same Room fixture before comparing the modes.
                    check(db.plannerDao().getRecentTasks(50).isEmpty())
                    for (mode in com.example.asu.core.AsuMode.entries) {
                        check(modes.set(mode))
                        val chat = AsuChatOrchestrator(db, prefs)
                        chat.handleMessage("Bantu susun agenda. Waktu 50 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                        chat.handleMessage("Sisa waktu 30 menit", app, listener)
                        chat.handleMessage("Lihat baterai dan tugas aktif, susun prioritas untuk satu jam.", app, listener)
                        chat.handleMessage("Lihat agenda", app, listener)
                    }
                    check(db.chatDao().getRecentMessages().isEmpty())
                    check(db.plannerDao().getAllTasks().isEmpty())
                }
            }
            val deadline = System.nanoTime() + 30_000_000_000L
            while (!job.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            job.get(1, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(12, answers.size)
            assertTrue(answers.toString(), "20–45  lari" in answers[0] && "Ditunda: lari" in answers[1])
            assertTrue(answers.toString(), "12%" in answers[2] && "0 pekerjaan" in answers[2] && "20–45  lari" in answers[2])
            assertTrue(answers.toString(), "Ditunda: lari" in answers[3])
            assertEquals(1, answers.chunked(4).distinct().size)
        } finally {
            worker.shutdownNow()
            modes.set(original)
            db.close()
        }
    }
}
