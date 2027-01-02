package com.example.asu.specialist

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TrustModelTest {
    private fun localAgent(id: String = "a") = Agent(id, "read", "summary", "m", Location.LOCAL)

    // Reproduction (Stage-F T1): the old AgentRegistry.valid() exempted every local context-free
    // agent from permit checks as a blanket rule. An agent installed through the general registry
    // API could therefore be dispatched by consult, batch or workflow with zero authorization.
    // Fixed: implicit dispatch requires an explicit ON_DEVICE installation assertion.
    @Test fun untrustedLocalNeverDispatchedWithoutPermit() = runBlocking {
        val r = AgentRegistry()
        val a = localAgent()
        val hits = AtomicInteger()
        r.register(a, fixture { hits.incrementAndGet(); emit("blocked") })
        r.configure(a.id, true, Health.READY)
        val e = ConsultationEngine(r)
        assertEquals(Status.UNAVAILABLE, e.consult(Consultation("t", "read", "p")).status)
        assertEquals(Status.UNAVAILABLE, e.batch(listOf(Consultation("t", "read", "p"))).single().status)
        assertEquals(Status.UNAVAILABLE, e.workflow(listOf(Step(Consultation("t", "read", "p")))).single().status)
        assertEquals(0, hits.get())
        assertEquals(Reason.AUTHORIZATION,
            e.explain(Consultation("t", "read", "p")).single { it.id == a.id }.reason)
    }

    // Legitimate local agents keep working: the trusted installer asserts on-device trust once,
    // and every internal path continues to re-verify epoch, health, enabled and revision.
    @Test fun trustedLocalDispatchesOnAllPaths() = runBlocking {
        val r = AgentRegistry()
        val a = localAgent()
        val hits = AtomicInteger()
        r.install(a) { hits.incrementAndGet(); emit(it) }
        val e = ConsultationEngine(r)
        assertEquals("p", e.consult(Consultation("t", "read", "p")).text)
        assertEquals(Status.ANSWERED, e.workflow(listOf(Step(Consultation("t", "read", "p")))).single().status)
        assertEquals(2, hits.get())
    }

    // A session-wide policy invalidation must not leave implicitly-trusted local agents running.
    // Before the fix the no-permit exemption ignored the policy revision entirely.
    @Test fun policyInvalidationBlocksLocalUntilTrustedRestore() = runBlocking {
        val r = AgentRegistry()
        val a = localAgent()
        r.install(a)
        assertEquals(Status.ANSWERED, ConsultationEngine(r).consult(Consultation("t", "read", "p")).status)
        r.invalidatePolicy()
        assertEquals(Status.UNAVAILABLE, ConsultationEngine(r).consult(Consultation("t", "read", "p")).status)
        r.reattachTrust(a.id, providerVersion = 2L)
        assertEquals(Status.ANSWERED, ConsultationEngine(r).consult(Consultation("t", "read", "p")).status)
    }

    @Test fun onDeviceTrustRequiresLocalContextFree() {
        val r = AgentRegistry()
        val scoped = localAgent().copy(contextKey = "profile")
        assertThrows(IllegalArgumentException::class.java) {
            r.register(scoped, fixture { emit("x") }, false, 1L, Trust.ON_DEVICE)
        }
    }

    @Test fun reattachTrustRequiresLocalContextFree() {
        val r = AgentRegistry()
        r.install(localAgent())
        val remote = localAgent("rem").copy(location = Location.REMOTE)
        r.register(remote, fixture { emit("x") }, false, 1L, Trust.PERMITTED_ONLY)
        assertThrows(IllegalArgumentException::class.java) {
            r.register(remote, fixture { emit("x") }, true, 1L, Trust.ON_DEVICE)
        }
        assertThrows(IllegalArgumentException::class.java) { r.reattachTrust(remote.id, 2L, Trust.ON_DEVICE) }
    }

    // Discovery feeds dynamic capability matching. A disabled agent must never be offered —
    // previously discover() returned every registration regardless of enabled state.
    @Test fun discoverOmitsDisabledAgents() {
        val r = AgentRegistry()
        val a = localAgent()
        r.install(a)
        assertEquals(1, r.discover("read").size)
        r.configure(a.id, false, Health.READY)
        assertTrue(r.discover().isEmpty())
        assertTrue(r.discover("read").isEmpty())
        r.configure(a.id, true, Health.READY)
        assertTrue(r.discover("read").size == 1)
    }
}
