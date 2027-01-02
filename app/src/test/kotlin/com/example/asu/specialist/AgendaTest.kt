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
@Config(sdk = [33])
class AgendaTest {
    @Test fun exactCompressionPreservesFeasibleSubsetsEvenWithRemainder() {
        for (lengths in listOf(listOf(60,30,15,45), listOf(13,17,22), listOf(25,25,50))) {
            val unit = lengths.fold(0, Agenda::gcd)
            for (budget in 1..180) for (mask in 0 until (1 shl lengths.size)) {
                val cost = lengths.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.sum()
                assertEquals(cost <= budget, cost / unit <= budget / unit)
            }
        }
    }

    private val command = "/agenda 60; !Rapat|20|5; Laporan|40|5; Email|20|2; Arsip|20|1"

    @Test fun realChatArbitratesAndDiscardsStaleResultsWithoutPersistingInput() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "agenda-test.db", true)
        val prefs = UserPrefs(app)
        val chat = AsuChatOrchestrator(db, prefs)
        var rotate = false
        val answers = mutableListOf<String>()
        val states = mutableListOf<Boolean>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = error("Private labels reached history")
            override fun onAiMessageAdded(text: String) {
                if (rotate) assertTrue(prefs.rotateChatHistorySession())
            }
            override fun onAiMessageUpdated(text: String) { answers.add(text) }
            override fun onSpeechRequested(text: String) = error("Unexpected speech")
            override fun onProcessingStateChanged(isProcessing: Boolean) { states.add(isProcessing) }
        }
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val result = worker.submit<Unit> {
                runBlocking {
                    chat.handleMessage(command, app, listener)
                    chat.handleMessage(command.replace("60", "60 jumlah"), app, listener)
                    chat.handleMessage("Bantu susun agenda. Waktu 50 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                    chat.handleMessage("Sisa waktu 30 menit", app, listener)
                    chat.handleMessage("Jangan buat jadwal, mana yang paling penting?", app, listener)
                    rotate = true
                    chat.handleMessage(command, app, listener)
                    assertTrue(db.chatDao().getRecentMessages().isEmpty())
                    assertTrue(db.plannerDao().getAllTasks().isEmpty())
                }
            }
            val deadline = System.nanoTime() + 30_000_000_000L
            while (!result.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            result.get(1, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(answers.toString(), answers[0].contains("20–60  Laporan"))
            assertTrue(answers[0].contains("Ditunda: Email, Arsip"))
            assertTrue(answers[1].contains("Ditunda: Laporan"))
            assertTrue(answers.toString(), answers[2].contains("20–45  lari"))
            assertTrue(answers[3].contains("Ditunda: lari"))
            assertTrue(answers[4].contains("tanpa jadwal"))
            assertTrue(answers[5].contains("Hasil dibuang"))
            assertEquals(List(12) { it % 2 == 0 }, states)
        } finally { worker.shutdownNow(); db.close() }
    }

    @Test fun ambiguityOrImpossibleMandatoryWorkDoesNotConsult() = runBlocking {
        assertEquals(Agenda.HELP, Agenda.plan("/agenda 30; pesan") { error("ambiguous") })
        assertTrue(Agenda.plan("/agenda 30; !A|31|1") { error("invalid") }.contains("melebihi"))
        assertTrue(Agenda.plan("/agenda 30; A|1|1; a|3|1") { error("duplicate") }.contains("berulang"))
        assertTrue(Agenda.plan("/agenda 30; A|5|2") { error("unnecessary") }.contains("Sisa 25"))
    }

    @Test fun invalidOrUnavailableAdviceCannotFabricateAPlan() = runBlocking {
        val result = Agenda.plan(command) { requests ->
            assertEquals(2, requests.size)
            assertTrue(requests.all { it.maxMicros == 0L && it.preferred == it.capability && it.economy })
            assertTrue(requests.all { it.prompt == "40;40,5;20,2;20,1" && !it.online && it.requestedTools.isEmpty() })
            listOf(Advice("priority", Status.ANSWERED, emptyList(), "7"),
                Advice("quantity", Status.UNAVAILABLE, emptyList()))
        }
        assertTrue(result.contains("belum dapat diverifikasi"))
        val limited = Agenda.plan(command) { listOf(Advice("priority", Status.ANSWERED, emptyList(), "1"),
            Advice("quantity", Status.TIMED_OUT, emptyList())) }
        assertTrue(limited.contains("satu usulan"))
    }

    @Test fun cancellationPropagatesAndRetryCanFinish() = runBlocking {
        val registry = AgentRegistry()
        Agenda.install(registry)
        val engine = ConsultationEngine(registry, Limits(networkCalls = 0))
        val started = CompletableDeferred<Unit>()
        val pending = async { Agenda.plan(command) { started.complete(Unit); awaitCancellation() } }
        started.await()
        pending.cancelAndJoin()
        assertTrue(pending.isCancelled)
        assertTrue(Agenda.plan(command) { engine.batch(it) }.contains("20–60  Laporan"))
    }
}
