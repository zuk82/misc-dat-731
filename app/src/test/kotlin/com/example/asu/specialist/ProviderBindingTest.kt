package com.example.asu.specialist

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ProviderBindingTest {
    // P05-08: Agent contract version and provider release version are distinct attributes.
    // A permit remembers the provider identity it was minted against.
    @Test fun agentVersionSeparateFromProviderVersion() {
        val r = AgentRegistry()
        val a = Agent("alpha", "read", "summary", "m", Location.LOCAL, version = 1)
        r.install(a, providerVersion = 7L)
        val task = Consultation("t", "read", "p")
        val permit = r.authorize(a, task, "policy")
        assertEquals(7L, permit.providerVersion)
        assertEquals(1, a.version)
        assertEquals(7L, r.snapshot().single().providerVersion)
    }

    // A provider rotation (7 -> 8) invalidates old permits. The old permit never revives and there
    // is no silent fallback: only the renewed pin dispatches the new provider exactly once.
    @Test fun providerRotationInvalidatesOldPermitsWithoutSilentFallback() = runBlocking {
        val r = AgentRegistry()
        val hits = AtomicInteger()
        val v7 = Agent("alpha", "read", "summary", "m7", Location.LOCAL, contextKey = "k")
        r.install(v7, providerVersion = 7L) { hits.incrementAndGet(); emit("old") }
        val task = Consultation("t", "read", "p")
        val grant = r.authorize(v7, task, "policy", "excerpt-value")
        val v8 = v7.copy(model = "m8")
        r.install(v8, replace = true, providerVersion = 8L) { hits.incrementAndGet(); emit("new") }
        val stale = ConsultationEngine(r).consult(task.copy(permits = mapOf("alpha" to grant)))
        assertNull(stale.text)
        assertEquals(0, hits.get())
        val fresh = r.authorize(v8, task, "policy", "excerpt-value")
        assertEquals(8L, fresh.providerVersion)
        val answer = ConsultationEngine(r).consult(task.copy(permits = mapOf("alpha" to fresh)))
        assertEquals("new", answer.text)
        assertEquals(1, hits.get())
    }

    // Old permit presented with the new agent (wrong pairing) is also rejected.
    @Test fun oldPermitNewPinAndNewPermitOldPinBothRejected() {
        runBlocking {
            val r = AgentRegistry()
            val v7 = Agent("alpha", "read", "summary", "m7", Location.LOCAL, contextKey = "k")
            r.install(v7, providerVersion = 7L) { emit("old") }
            val task = Consultation("t", "read", "p")
            val oldGrant = r.authorize(v7, task, "policy", "excerpt")
            val v8 = v7.copy(model = "m8")
            r.install(v8, replace = true, providerVersion = 8L) { emit("new") }
            assertNull(ConsultationEngine(r).consult(task.copy(permits = mapOf("alpha" to oldGrant))).text)
            // Minting against the stale agent object is refused outright.
            assertThrows(IllegalArgumentException::class.java) { r.authorize(v7, task, "policy", "excerpt") }
        }
    }

    @Test fun providerVersionValidation() {
        val r = AgentRegistry()
        val a = Agent("a", "read", "summary", "m", Location.LOCAL)
        assertThrows(IllegalArgumentException::class.java) {
            r.register(a, fixture { emit("x") }, false, 0L, Trust.PERMITTED_ONLY)
        }
        assertThrows(IllegalArgumentException::class.java) {
            r.register(a, fixture { emit("x") }, false, -3L, Trust.ON_DEVICE)
        }
    }

    // Cross-profile isolation stays registry-scoped; provider identity does not extend reach.
    @Test fun permitIssuedElsewhereNeverValid() = runBlocking {
        val owner = AgentRegistry()
        val scoped = Agent("a", "read", "summary", "m", Location.LOCAL, contextKey = "k")
        owner.install(scoped, providerVersion = 7L) { emit("secret-channel") }
        val task = Consultation("t", "read", "p")
        val grant = owner.authorize(scoped, task, "policy", "excerpt-value")
        val other = AgentRegistry()
        other.install(scoped.copy(), providerVersion = 7L) { emit("other-profile"); fail("cross reach") }
        val answer = ConsultationEngine(other).consult(task.copy(permits = mapOf("a" to grant)))
        assertNull(answer.text)
    }

    // Re-attaching trust under the identical providerVersion still rotates the authorization
    // generation: value-equal pins must not revive stale permits (E contract: object identity).
    @Test fun reattachRotatesGenerationEvenWithSameProviderVersion() = runBlocking {
        val r = AgentRegistry()
        val a = Agent("alpha", "read", "summary", "m", Location.LOCAL, contextKey = "k")
        r.install(a, providerVersion = 7L) { emit("first") }
        val task = Consultation("t", "read", "p")
        val grant = r.authorize(a, task, "policy", "excerpt-value")
        r.reattachTrust(a.id, providerVersion = 7L, trust = Trust.PERMITTED_ONLY)   // new generation, same value
        val stale = ConsultationEngine(r).consult(task.copy(permits = mapOf("alpha" to grant)))
        assertNull(stale.text)
        val fresh = r.authorize(a, task, "policy", "excerpt-value")
        assertEquals(Status.ANSWERED, ConsultationEngine(r).consult(task.copy(permits = mapOf("alpha" to fresh))).status)
    }

    @Test fun onDeviceTrustRotatesWithProviderVersion() = runBlocking {
        val r = AgentRegistry()
        val hits = AtomicInteger()
        val a = Agent("alpha", "read", "summary", "m", Location.LOCAL)
        r.install(a, providerVersion = 7L) { hits.incrementAndGet(); emit("v7") }
        assertEquals("v7", ConsultationEngine(r).consult(Consultation("t", "read", "p")).text)
        r.install(a, replace = true, providerVersion = 8L) { hits.incrementAndGet(); emit("v8") }
        // Same Agent object, new provider generation: previous stream identity cannot answer;
        // dispatch now runs through v8 exactly once and never "falls back" to v7.
        val e = ConsultationEngine(r)
        assertEquals(Status.ANSWERED, e.consult(Consultation("t", "read", "p")).status)
        assertEquals(2, hits.get())
    }
}
