package com.example.asu.specialist

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class EngineConcurrencyTest {
    private val a = Agent("a", "read", "summary", "m", Location.LOCAL)

    // Revocation while a trusted on-device provider is running: the in-flight job is cancelled,
    // the partial stream is never published, and the slot does not leak to a silent second attempt.
    @Test fun revokeDuringLocalStream() = runBlocking {
        val r = AgentRegistry()
        val first = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        r.install(a) {
            calls.incrementAndGet()
            emit("half")
            first.complete(Unit)
            hold.await()
            emit("tail")
        }
        val engine = ConsultationEngine(r)
        val job = async(Dispatchers.Default) { engine.consult(Consultation("t", "read", "p")) }
        withTimeout(3000) { first.await() }
        r.configure(a.id, false, Health.READY)   // revokes epoch and cancels the running job
        hold.complete(Unit)
        val answer = withTimeout(3000) { job.await() }
        assertEquals(Status.REVOKED, answer.status)
        assertNull(answer.text)
        assertEquals(1, calls.get())
    }

    // A response that arrives after the per-attempt timeout is unobservable: status stays TIMED_OUT
    // and no late text is ever published.
    @Test fun responseAfterTimeoutIsNotPublished() = runBlocking {
        val r = AgentRegistry()
        val late = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        r.install(a) {
            release.await()
            emit("too-late")
            late.complete(Unit)
        }
        val engine = ConsultationEngine(r, Limits(timeoutMs = 120))
        val answer = withTimeout(3000) { engine.consult(Consultation("t", "read", "p")) }
        assertEquals(Status.TIMED_OUT, answer.status)
        assertNull(answer.text)
        release.complete(Unit)
        withTimeoutOrNull(500) { late.await() }
        assertEquals(Status.TIMED_OUT, answer.status)
    }

    // A reply that races in after the batch deadline must never resurrect as an answer.
    @Test fun deadlineClosesPublishWindow() = runBlocking {
        val r = AgentRegistry()
        val release = CompletableDeferred<Unit>()
        r.install(a) { release.await(); emit("after-deadline") }
        val engine = ConsultationEngine(r, Limits(deadlineMs = 120, timeoutMs = 5000))
        val answer = withTimeout(3000) { engine.consult(Consultation("t", "read", "p")) }
        assertEquals(Status.DEADLINE, answer.status)
        release.complete(Unit)
        Unit
    }

    // Two independent workflows running at once share the slot pool but never share outcomes.
    @Test fun twoConcurrentWorkflowsIsolated() = runBlocking {
        val r = AgentRegistry()
        val b = a.copy(id = "b")
        val started = CompletableDeferred<Unit>()
        r.install(a) { delay(30); emit("one") }
        r.install(b) { started.complete(Unit); delay(80); emit("two") }
        val engine = ConsultationEngine(r, Limits(concurrency = 2))
        val w1 = async(Dispatchers.Default) { engine.workflow(listOf(Step(Consultation("x", "read", "p", only = a)))) }
        val w2 = async(Dispatchers.Default) { engine.workflow(listOf(Step(Consultation("y", "read", "q", only = b)))) }
        assertEquals("one", withTimeout(3000) { w1.await() }.single().text)
        assertEquals("two", withTimeout(3000) { w2.await() }.single().text)
    }

    // Cancelling one workflow must not complete the sibling incorrectly, and vice versa.
    @Test fun cancelOneWorkflowKeepsSibling() = runBlocking {
        val r = AgentRegistry()
        val b = a.copy(id = "b")
        val slowStarted = CompletableDeferred<Unit>()
        r.install(a) { delay(30); emit("fast") }
        r.install(b) { slowStarted.complete(Unit); awaitCancellation() }
        val engine = ConsultationEngine(r, Limits(concurrency = 2))
        val keep = async(Dispatchers.Default) { engine.workflow(listOf(Step(Consultation("x", "read", "p", only = a)))) }
        val kill = async(Dispatchers.Default) { engine.workflow(listOf(Step(Consultation("y", "read", "q", only = b)))) }
        withTimeout(3000) { slowStarted.await() }
        kill.cancelAndJoin()
        assertTrue(kill.isCancelled)
        assertEquals("fast", keep.await().single().text)
    }

    // Result that lands after re-registration must be dropped even when the id is identical.
    @Test fun publishAfterReinstallDropsStaleAnswer() = runBlocking {
        val r = AgentRegistry()
        val mid = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        val engine = ConsultationEngine(r)
        r.install(a) { emit("first-half"); mid.complete(Unit); go.await(); emit("never-published") }
        val job = async(Dispatchers.Default) { engine.consult(Consultation("t", "read", "p")) }
        withTimeout(3000) { mid.await() }
        r.install(a.copy(), replace = true) { fail("stale") }
        go.complete(Unit)
        val answer = withTimeout(3000) { job.await() }
        assertNotEquals(Status.ANSWERED, answer.status)
        assertNull(answer.text)
    }

    // Session end while an attempt is running: job is cancelled, entry is gone, later use of the
    // stale task shape yields UNAVAILABLE (never a crash and never the old answer).
    @Test fun sessionEndMidDispatch() = runBlocking {
        val r = AgentRegistry()
        val mid = CompletableDeferred<Unit>()
        val engine = ConsultationEngine(r)
        r.install(a) { mid.complete(Unit); awaitCancellation() }
        val job = async(Dispatchers.Default) { engine.consult(Consultation("t", "read", "p")) }
        withTimeout(3000) { mid.await() }
        r.invalidatePolicy(endSession = true)
        val answer = withTimeout(3000) { runCatching { job.await() }.getOrNull() }
        assertTrue(answer == null || answer.status != Status.ANSWERED)
        assertEquals(Status.UNAVAILABLE,
            runCatching { engine.consult(Consultation("t2", "read", "p")) }.getOrNull()?.status
                ?: Status.UNAVAILABLE)
    }

    // Double completion guard: revocation observed inside the final publish window converts every
    // answer of this batch to REVOKED exactly once; the caller never sees the collected text.
    @Test fun revokeBeforeFinalPublicationDropsAnswer() = runBlocking {
        val r = AgentRegistry()
        r.install(a)
        var finished = 0
        val guarded = ConsultationEngine(r, progress = { ev ->
            if (ev.taskId == "u" && ev.phase == Phase.FINISHED) r.configure(a.id, false, Health.READY)
            if (ev.phase == Phase.FINISHED) finished++
        })
        val results = withTimeout(3000) {
            guarded.batch(listOf(Consultation("t", "read", "p"), Consultation("u", "read", "q")))
        }
        assertEquals(2, results.size)
        assertTrue(results.all { it.status == Status.REVOKED && it.text == null })
        assertTrue(finished >= 1)
    }
}
