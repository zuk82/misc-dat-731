package com.example.asu.specialist

import com.example.asu.core.SpecialistAnswer
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.specialist.DraftConversation.Outcome
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DraftTransactionTest {
    private val scope = ChatHistoryScope("A", "one", 1)
    private val chat = DraftConversation { 0 }
    private fun prepare(text: String) = requireNotNull(chat.interpret(text, scope))
    private suspend fun accepted(turn: DraftConversation.Turn) = chat.finish(scope, turn,
        chat.evaluate(turn) { SpecialistAnswer("ok", true) }).outcome
    private suspend fun seed() {
        assertEquals(Outcome.UPDATED, accepted(prepare("Susun agenda. Waktu 60 menit, lari 30 menit.")))
    }
    @Test fun failureTimeoutInvalidAndRetry() = runBlocking {
        seed()
        val edit = prepare("Waktu 45 menit")
        val failed = chat.evaluate(edit) { error("unavailable") }
        val invalid = chat.evaluate(edit) { SpecialistAnswer("invalid", false) }
        val timeout = chat.evaluate(edit, 20) { awaitCancellation() }
        listOf(failed to Outcome.FAILED, invalid to Outcome.INVALID, timeout to Outcome.TIMEOUT).forEach { (r, expected) ->
            assertEquals(expected, chat.finish(scope, edit, r).outcome)
            assertEquals(60, prepare("lihat agenda").next?.budget)
        }
        assertEquals(Outcome.UPDATED, accepted(prepare("Waktu 45 menit")))
        assertEquals(45, prepare("lihat agenda").next?.budget)
    }

    @Test fun lateResponseAndRotationAreRejected() = runBlocking {
        seed()
        val old = prepare("Waktu 35 menit")
        val next = prepare("Waktu 50 menit")
        assertEquals(Outcome.UPDATED, accepted(next))
        assertEquals(Outcome.STALE, accepted(old))
        val other = prepare("Waktu 20 menit")
        assertEquals(Outcome.STALE, chat.finish(scope.copy(sessionId = "two"), other,
            chat.evaluate(other) { SpecialistAnswer("ok", true) }).outcome)
        assertEquals(50, prepare("lihat agenda").next?.budget)
        assertEquals(Outcome.CANCELLED, accepted(prepare("batalkan agenda")))
        assertEquals(Outcome.STALE, accepted(other))
        assertNull(chat.interpret("lihat agenda", scope))
    }

    @Test fun cancellationPropagatesWithoutCommitting() = runBlocking {
        seed()
        val edit = prepare("Waktu 20 menit")
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            chat.finish(scope, edit, chat.evaluate(edit) { entered.complete(Unit); awaitCancellation() })
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(60, prepare("lihat agenda").next?.budget)
    }
}
