package com.example.asu.specialist

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ScenarioTest {
    private class ScenarioOperationAuthority : OperationClaimAuthority {
        private data class Entry(val proposal: Proposal, var outcome: Outcome? = null)
        private val lock = Any()
        private val entries = mutableMapOf<String, Entry>()

        override suspend fun claim(operationId: String, proposal: Proposal): ClaimDecision =
            synchronized(lock) {
                val existing = entries[operationId]
                when {
                    existing != null && existing.proposal != proposal -> ClaimDecision.DENIED
                    existing != null -> ClaimDecision.DUPLICATE
                    else -> {
                        entries[operationId] = Entry(proposal)
                        ClaimDecision.CLAIMED
                    }
                }
            }

        override suspend fun complete(operationId: String, proposal: Proposal, outcome: Outcome) {
            synchronized(lock) {
                val entry = entries[operationId] ?: error("operation claim missing")
                require(entry.proposal == proposal)
                if (outcome == Outcome.DENIED) entries.remove(operationId)
                else entry.outcome = outcome
            }
        }
    }

    private val r = AgentRegistry()
    private val e = ConsultationEngine(r)
    private val a = Agent("a", "research", "summarize", "m", Location.LOCAL)
    private val t = Consultation("t", "research", "example")
    private val play = Proposal("favorite", "music", "chosen-app")

    @Test fun musicGoalRemainsUnknownAfterLaunch() = runBlocking {
        val gate = ProposalGate(
            OperationScope("scenario-music-goal"),
            play,
            AuthorizedBroker { request ->
                assertEquals("favorite", request.goalId)
                Outcome.UNKNOWN
            },
            ScenarioOperationAuthority()
        )
        r.install(a.copy(capability = "music", contextKey = "preference").also { agent ->
            assertEquals("music", agent.capability)
        }) { emit(it.substringAfterLast('\n')) }
        val task = t.copy(capability = "music", prompt = "play favorite")
        val grant = r.authorize(r.discover().single().agent, task, "preference", "chosen-app")
        val advice = e.consult(task.copy(permits = mapOf("a" to grant)))
        assertEquals(Outcome.UNKNOWN, gate.propose(play.copy(target = advice.text!!)))
    }

    @Test fun comparisonTable() = runBlocking {
        r.install(a) { emit("|" + it.substringAfterLast('\n') + "|") }
        val rows = e.workflow(comparison(listOf("P1","P2","P3"), "compare"))
        assertEquals(listOf("|P1|","|P2|","|P3|"), rows.map { it.text })
    }

    @Test fun translateSummary() = runBlocking {
        val translator = a.copy(id = "b", capability = "translate")
        r.install(a) { emit("tree") }
        r.install(translator) { emit(if (it.endsWith("tree")) "pohon" else "missing") }
        val result = e.workflow(listOf(Step(t), Step(Consultation("b","translate","to ID"), setOf("t"), translator)))
        assertEquals("pohon", result.last().text)
    }

    @Test fun sourceReview() = runBlocking {
        r.install(a.copy(additionalSkills = "review,patch")) { emit(if ("/0" in it) "zero divisor" else "guard") }
        val reviewed = e.workflow(listOf(Step(t.copy(prompt = "x/0", capability = "review")),
            Step(t.copy(id = "p", capability = "patch"), setOf("t"))))
        val output = synthesize(reviewed).render()
        assertTrue("zero divisor" in output && "guard" in output)
    }

    @Test fun localOnly() = runBlocking {
        r.install(a.copy(location = Location.REMOTE)) { fail("network") }
        assertEquals(Status.UNAVAILABLE, e.consult(t).status)
    }

    @Test fun economy() = runBlocking {
        r.install(a.copy(support = ModelSupport(estimateMicros = 100)))
        r.install(a.copy(id = "b", support = ModelSupport(estimateMicros = 10)))
        assertEquals("b", e.consult(t.copy(economy = true)).attempts.single().agentId)
    }

    @Test fun networkLoss() = runBlocking {
        val cloud = a.copy(location = Location.REMOTE)
        r.install(cloud) { emit("partial"); throw java.io.IOException() }
        r.install(a.copy(id = "b", capability = "local"))
        val online = t.copy(online = true)
        val results = e.batch(listOf(online.copy(permits = mapOf("a" to r.authorize(cloud, online, "user"))),
            t.copy(id = "other", capability = "local")))
        assertEquals(Assessment.PARTIAL, synthesize(results).assessment)
        assertNull(results.first().text)
    }

    @Test fun userStopsChildren() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        r.install(a) {
            if (active.incrementAndGet() == 2) ready.complete(Unit)
            try { awaitCancellation() } finally { active.decrementAndGet() }
        }
        val job = launch { e.workflow(listOf(Step(t), Step(t.copy(id = "b")))) }
        withTimeout(5000) { ready.await() }
        job.cancelAndJoin()
        assertEquals(0, active.get())
    }

    @Test fun switchProfile() = runBlocking {
        val other = AgentRegistry()
        val cloud = a.copy(location = Location.REMOTE)
        r.install(cloud)
        other.install(cloud) { fail("other profile") }
        val online = t.copy(online = true)
        val request = online.copy(permits = mapOf("a" to r.authorize(cloud, online, "profile")))
        assertNull(ConsultationEngine(other).consult(request).text)
        r.invalidatePolicy(true)
        assertNull(e.consult(request).text)
    }

    @Test fun unauthorizedTarget() = runBlocking {
        val gate = ProposalGate(
            OperationScope("scenario-unauthorized-target"),
            play,
            AuthorizedBroker { error("foreign proposal must not reach broker") },
            ScenarioOperationAuthority()
        )
        assertEquals(Outcome.DENIED, gate.propose(play.copy(target = "untrusted")))
    }

    @Test fun alternateKeepsGoal() = runBlocking {
        r.install(a) { error("offline") }
        r.install(a.copy(id = "b"))
        val result = e.consult(t)
        assertEquals(t.prompt, result.text)
        assertEquals(listOf("a","b"), result.attempts.map { it.agentId })
    }

    @Test fun conflictingAnswers() = runBlocking {
        val other = a.copy(id = "b")
        r.install(a) { emit("yes") }
        r.install(other) { emit("no") }
        val answers = e.batch(listOf(t.copy(only = a), t.copy(id = "b", only = other)))
        assertEquals(Assessment.CONFLICTING, synthesize(answers, true).assessment)
    }

    @Test fun oneOwner() = runBlocking {
        val count = AtomicInteger()
        val gate = ProposalGate(
            OperationScope("scenario-one-owner"),
            play,
            AuthorizedBroker {
                count.incrementAndGet()
                Outcome.UNKNOWN
            },
            ScenarioOperationAuthority()
        )
        val replies = List(2) { async(Dispatchers.Default) { gate.propose(play) } }.awaitAll()
        assertEquals(setOf(Outcome.DUPLICATE, Outcome.UNKNOWN), replies.toSet())
        assertEquals(1, count.get())
    }

    @Test fun runtimeExtension() = runBlocking {
        assertNull(e.consult(t).text)
        r.install(a.copy(additionalSkills = "code,review"))
        assertEquals("a", r.discover("code").single().agent.id)
        assertEquals(t.prompt, e.consult(t.copy(capability = "review")).text)
    }

    @Test fun joinAndSynthesize() = runBlocking {
        val join = a.copy(id = "join", capability = "join")
        r.install(a)
        r.install(join) { emit(it.substringAfter("excerpts:\n")) }
        val graph = comparison(listOf("A","B"), "data") +
            Step(Consultation("end","join","combine"), linkedSetOf("item0","item1"), join)
        assertEquals("data\nA\ndata\nB", e.workflow(graph).last().text)
    }
}
