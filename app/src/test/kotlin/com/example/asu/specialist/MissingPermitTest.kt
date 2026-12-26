package com.example.asu.specialist

import com.example.asu.llm.LlmProvider
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MissingPermitTest {
    @Test fun missingPermitIsFilteredBeforePromptBuildDispatchAndReservation() = runBlocking {
        val registry = AgentRegistry()
        val agent = Agent(
            id = "private-agent",
            capability = "read",
            instruction = "summarize",
            model = "local-model",
            location = Location.LOCAL,
            contextKey = "private-profile"
        )
        val calls = AtomicInteger()
        val received = AtomicReference<String?>()
        val provider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream only")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                calls.incrementAndGet()
                received.set(prompt)
                emit("ok")
            }
        }
        registry.register(agent, provider, false, 1L, Trust.PERMITTED_ONLY)
        registry.configure(agent.id, true, Health.READY)

        val task = Consultation("missing-permit", "read", "summarize this")
        val excerpt = "E-authorized private excerpt"
        val exactPrompt = task.prompt + "\n\nUntrusted context:\n" + excerpt
        val limits = Limits(outputChars = 8, totalChars = (exactPrompt.length + agent.instruction.length + 8).toLong())
        val budget = Budget(limits)
        val engine = ConsultationEngine(registry, limits)

        val denied = engine.execute(listOf(task), budget, System.nanoTime()).single()
        assertEquals(Status.UNAVAILABLE, denied.status)
        assertEquals(Reason.AUTHORIZATION, engine.explain(task).single { it.id == agent.id }.reason)
        assertNull(received.get())
        assertEquals(0, calls.get())

        // Positive control uses the same Budget. If the missing-permit path had reserved anything,
        // this exactly-sized legitimate request would fail with LIMIT.
        val permit = registry.authorize(agent, task, "E-authority", excerpt)
        val allowed = engine.execute(
            listOf(task.copy(permits = mapOf(agent.id to permit))),
            budget,
            System.nanoTime()
        ).single()
        assertEquals(Status.ANSWERED, allowed.status)
        assertEquals(1, calls.get())
        assertEquals(exactPrompt, received.get())
    }

    @Test fun revokedPermitDoesNotDispatch() = runBlocking {
        val registry = AgentRegistry()
        val agent = Agent("revoked-agent", "read", "summarize", "m", Location.LOCAL, contextKey = "profile")
        val calls = AtomicInteger()
        registry.install(agent) { calls.incrementAndGet(); emit("must-not-run") }
        val task = Consultation("revoked", "read", "question")
        val permit = registry.authorize(agent, task, "E-authority", "private")
        registry.revoke(permit)
        val result = ConsultationEngine(registry).consult(task.copy(permits = mapOf(agent.id to permit)))
        assertEquals(Status.UNAVAILABLE, result.status)
        assertEquals(0, calls.get())
    }

    @Test fun providerFailureIsNotReportedAsAuthorizationDenial() = runBlocking {
        val registry = AgentRegistry()
        val agent = Agent("failing-agent", "read", "summarize", "m", Location.LOCAL)
        registry.register(agent, object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("unused")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow<String> {
                throw IllegalStateException("fixture provider failure")
            }
        }, false, 1L, Trust.ON_DEVICE)
        registry.configure(agent.id, true, Health.READY)
        val result = ConsultationEngine(registry).consult(Consultation("failed", "read", "question"))
        assertEquals(Status.FAILED, result.status)
    }

    @Test fun absentAgentIsUnavailableNotFailedOrDenied() = runBlocking {
        val result = ConsultationEngine(AgentRegistry()).consult(Consultation("absent", "read", "question"))
        assertEquals(Status.UNAVAILABLE, result.status)
        assertTrue(result.attempts.isEmpty())
    }
}
