package com.example.asu.specialist

import com.example.asu.llm.LlmProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SpecialistRuntimeTest {
    @Test fun isolatedEntryPointForwardsPrimaryScopePermitsAndCostSnapshot() = runBlocking {
        val registry = AgentRegistry()
        val agent = Agent("entry-agent", "read", "summarize", "m", Location.LOCAL, contextKey = "profile")
        val calls = AtomicInteger()
        val received = AtomicReference<String?>()
        registry.register(agent, object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream only")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                calls.incrementAndGet()
                received.set(prompt)
                emit("review complete")
            }
        }, false, 7L, Trust.PERMITTED_ONLY)
        registry.configure(agent.id, true, Health.READY)
        val task = Consultation("entry-task", "read", "review this")
        var permitOperation: String? = null
        var costOperation: String? = null
        val excerpt = "E-only excerpt"
        val entry = AndroidSpecialistEntryPoint(
            registry = registry,
            engine = ConsultationEngine(registry),
            permits = SpecialistPermitSource { operationId, request ->
                permitOperation = operationId
                mapOf(agent.id to registry.authorize(agent, request, "E-authority", excerpt))
            },
            costs = SpecialistCostSnapshotSource { operationId ->
                costOperation = operationId
                listOf("STARTED\u0001null")
            }
        )
        val operation = OperationScope("primary-operation-uuid")
        assertEquals(0, calls.get()) // construction is inert; no automatic provider activity
        val result = entry.consult(operation, task)
        assertEquals(operation.id, result.operationId)
        assertEquals(operation.id, permitOperation)
        assertEquals(operation.id, costOperation)
        assertEquals(Status.ANSWERED, result.advice.status)
        assertEquals("review complete", result.advice.text)
        assertTrue(received.get()!!.contains(excerpt))
        assertEquals(listOf("STARTED\u0001null"), result.costSnapshot)
        entry.onSessionEnded()
    }

    @Test fun proposalGateFailsClosedUntilDClaimAuthorityIsInjected() = runBlocking {
        val registry = AgentRegistry()
        val brokerCalls = AtomicInteger()
        val broker = object : AuthorizedBroker {
            override suspend fun submit(request: Proposal): Outcome {
                brokerCalls.incrementAndGet()
                return Outcome.VERIFIED
            }
        }
        val entry = AndroidSpecialistEntryPoint(
            registry,
            ConsultationEngine(registry),
            SpecialistPermitSource { _, _ -> emptyMap() },
            SpecialistCostSnapshotSource { emptyList() },
            proposalBroker = broker,
            operationClaims = null
        )
        val proposal = Proposal("goal", "open", "target")
        val outcome = entry.proposalGate(OperationScope("primary-op"), proposal).propose(proposal)
        assertEquals(Outcome.UNAVAILABLE, outcome)
        assertEquals(0, brokerCalls.get())
        entry.onSessionEnded()
    }

    @Test fun policyInvalidationUsesExistingRegistryLifecycle() = runBlocking {
        val registry = AgentRegistry()
        val agent = Agent("local", "read", "summarize", "m", Location.LOCAL)
        val started = CompletableDeferred<Unit>()
        registry.install(agent) { started.complete(Unit); awaitCancellation() }
        val entry = AndroidSpecialistEntryPoint(
            registry,
            ConsultationEngine(registry),
            SpecialistPermitSource { _, _ -> emptyMap() },
            SpecialistCostSnapshotSource { emptyList() }
        )
        val result = async { entry.consult(OperationScope("lifecycle-op"), Consultation("life", "read", "question")) }
        withTimeout(3000) { started.await() }
        entry.onPolicyInvalidated()
        val revoked = result.await()
        assertEquals(Status.REVOKED, revoked.advice.status)
        entry.onSessionEnded()
    }
}
