package com.example.asu.specialist

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RuntimeTest {
    private val r = AgentRegistry()
    private val a = Agent("a", "read", "read", "m", Location.LOCAL)
    private val t = Consultation("x", "read", "payload")
    private val e = ConsultationEngine(r)
    private val two = listOf(t, t.copy(id = "y"))
    private val graph = listOf(Step(t), Step(two.last(), setOf("x")))

    private fun rejected(nodes: List<Step>, engine: ConsultationEngine = e) {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { engine.workflow(nodes) } }
    }
    @Test fun cycle() = rejected(listOf(Step(t, setOf("y")), graph.last()))
    @Test fun selfLoop() = rejected(listOf(Step(t, setOf("x"))))
    @Test fun missingParent() = rejected(listOf(graph.last()))
    @Test fun duplicateNode() = rejected(listOf(Step(t), Step(t)))
    @Test fun maxDepth() = rejected(graph, ConsultationEngine(r, Limits(depth = 1)))
    @Test fun remoteHandoff() = rejected(listOf(graph.first(), graph.last().copy(receiver = a.copy(location = Location.REMOTE))))
    @Test fun contextHandoff() = rejected(listOf(graph.first(), graph.last().copy(receiver = a.copy(contextKey = "secret"))))
    @Test fun graphCannotUseNetwork() = rejected(listOf(Step(t.copy(online = true))))

    @Test fun failureIsolation() = runBlocking {
        r.install(a)
        val plan = listOf(Step(t.copy(capability = "missing")), graph.last(), Step(t.copy(id = "z")))
        assertEquals(listOf(Status.UNAVAILABLE, Status.BLOCKED, Status.ANSWERED), e.workflow(plan).map { it.status })
    }

    @Test fun noImplicitTransfer() = runBlocking {
        r.install(a) { emit("answer-$it") }
        assertEquals("answer-payload", e.workflow(graph).last().text)
    }

    @Test fun combinedCost() = runBlocking {
        r.install(a.copy(support = ModelSupport(estimateMicros = 5)))
        val replies = ConsultationEngine(r, Limits(estimatedMicros = 9)).batch(two)
        assertEquals(setOf(Status.LIMIT, Status.ANSWERED), replies.map { it.status }.toSet())
    }

    @Test fun sharedGraphBudget() = runBlocking {
        r.install(a)
        val replies = ConsultationEngine(r, Limits(totalChars = 8203)).workflow(graph)
        assertEquals(listOf(Status.ANSWERED, Status.LIMIT), replies.map { it.status })
    }

    @Test fun unknownCostBlocked() = runBlocking {
        r.install(a)
        assertEquals(Status.LIMIT, ConsultationEngine(r, Limits(estimatedMicros = 0)).consult(t).status)
    }

    @Test fun networkBudget() = runBlocking {
        val agent = a.copy(location = Location.REMOTE)
        r.install(agent)
        val online = t.copy(online = true)
        val request = online.copy(permits = mapOf("a" to r.authorize(agent, online, "consent")))
        assertEquals(Status.LIMIT, ConsultationEngine(r, Limits(networkCalls = 0)).consult(request).status)
    }

    @Test fun deadlineAndRecovery() = runBlocking {
        r.install(a) { awaitCancellation() }
        val limited = ConsultationEngine(r, Limits(deadlineMs = 200, concurrency = 1))
        assertEquals(Status.DEADLINE, limited.consult(t).status)
        r.install(a, true)
        assertEquals(Status.ANSWERED, limited.consult(t).status)
    }

    @Test fun queueAndCleanup() = runBlocking {
        val go = CompletableDeferred<Unit>()
        r.install(a) { go.complete(Unit); awaitCancellation() }
        val single = ConsultationEngine(r, Limits(queueMs = 50, concurrency = 1))
        val job = launch { single.consult(t) }
        withTimeout(5000) { go.await() }
        assertEquals(Status.QUEUE_TIMEOUT, single.consult(two.last()).status)
        job.cancelAndJoin()
        r.install(a, true)
        assertEquals(Status.ANSWERED, single.consult(t).status)
    }

    @Test fun queuedReplacement() = runBlocking {
        val go = CompletableDeferred<Unit>()
        val queued = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        r.install(a) { go.complete(Unit); release.await(); emit("old") }
        val single = ConsultationEngine(r, Limits(concurrency = 1), progress = {
            if (it.taskId == "y" && it.phase == Phase.QUEUED) queued.complete(Unit)
        })
        withTimeout(5000) {
            val first = async { single.consult(t) }
            go.await()
            val next = async { single.consult(two.last()) }
            queued.await()
            r.install(a, true) { fail("stale request") }
            release.complete(Unit)
            assertNull(first.await().text)
            assertNull(next.await().text)
        }
    }

    @Test fun revokeBeforeBatchPublication() = runBlocking {
        r.install(a)
        val guarded = ConsultationEngine(r, progress = {
            if (it.taskId == "y" && it.phase == Phase.FINISHED) r.remove("a")
        })
        assertTrue(guarded.batch(two).all { it.text == null })
    }

    @Test fun temporaryContextWrongPrompt() = runBlocking {
        val scoped = a.copy(contextKey = "quote")
        r.install(scoped)
        val permit = r.authorize(scoped, t, "selection", "secret")
        assertNull(e.consult(t.copy(prompt = "changed", permits = mapOf("a" to permit))).text)
    }

    @Test fun localGrantCannotGoRemote() = runBlocking {
        val scoped = a.copy(contextKey = "quote")
        r.install(scoped)
        val online = t.copy(online = true)
        val permit = r.authorize(scoped, online, "selection", "secret")
        r.install(scoped.copy(location = Location.REMOTE), true)
        assertNull(e.consult(online.copy(permits = mapOf("a" to permit))).text)
    }

    @Test fun emptyStream() = runBlocking {
        r.install(a) { emit("  ") }
        assertEquals(Status.FAILED, e.consult(t).status)
    }

    @Test fun malformedJson() = runBlocking {
        r.install(a.copy(support = ModelSupport(json = true))) { emit("not-json") }
        assertNull(e.consult(t.copy(json = true, validator = { it == "{}" })).text)
    }

    @Test fun exactSchema() = runBlocking {
        r.install(a.copy(support = ModelSupport(json = true))) { emit("{"); emit("}") }
        assertEquals("{}", e.consult(t.copy(json = true, validator = { it == "{}" })).text)
    }

    @Test fun noExperienceService() = runBlocking {
        r.install(a)
        val offline = ConsultationEngine(r, experience = Experience { _, _ -> error("absent") })
        assertEquals(Status.ANSWERED, offline.consult(t).status)
    }

    @Test fun progressRedaction() = runBlocking {
        r.install(a)
        val events = mutableListOf<Progress>()
        ConsultationEngine(r, progress = { events.add(it) }).consult(t)
        assertFalse(events.toString().contains(t.prompt))
        assertEquals(listOf(Phase.QUEUED, Phase.STARTED, Phase.FINISHED), events.map { it.phase })
    }

    @Test fun concurrentManagement() = runBlocking {
        List(32) { i -> launch(Dispatchers.Default) {
            val agent = a.copy(id = "worker$i")
            r.install(agent)
            r.configure(agent.id, true, Health.READY)
            assertTrue(r.remove(agent.id))
        } }.joinAll()
        assertTrue(r.discover().isEmpty())
    }

    @Test fun crossCheckIsNotVerification() = runBlocking {
        val b = a.copy(id = "b")
        r.install(a)
        r.install(b)
        val replies = e.batch(listOf(t.copy(only = a), two.last().copy(only = b)))
        assertEquals(Assessment.CROSS_CHECKED, synthesize(replies, true).assessment)
    }

    @Test fun concurrencyCap() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        r.install(a) {
            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            try { delay(15); emit(it) } finally { active.decrementAndGet() }
        }
        val replies = e.batch(List(4) { t.copy(id = "$it") })
        assertTrue(peak.get() in 1..2 && replies.all { it.status == Status.ANSWERED })
        assertEquals(0, active.get())
    }
}
