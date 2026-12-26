package com.example.asu.specialist

import com.example.asu.llm.LlmProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.concurrent.atomic.AtomicInteger

internal fun fixture(block: suspend FlowCollector<String>.(String) -> Unit) = object : LlmProvider {
    override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream only")
    override fun streamResponse(prompt: String, systemInstruction: String?) = flow { block(prompt) }
}

internal fun AgentRegistry.install(a: Agent, replace: Boolean = false,
                                   providerVersion: Long = 1L,
                                   block: suspend FlowCollector<String>.(String) -> Unit = { emit(it) }) {
    // The helper stands in for the trusted installer. On-device trust is asserted explicitly here,
    // never assumed from the agent's location.
    register(a, fixture(block), replace, providerVersion = providerVersion,
        trust = if (a.location == Location.LOCAL && a.contextKey == null) Trust.ON_DEVICE else Trust.PERMITTED_ONLY)
    configure(a.id, true, Health.READY)
}

@RunWith(Parameterized::class)
class AuthorizationTest(private val event: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun events() = listOf("replace", "model", "destination", "local", "context", "remove", "disable",
            "expire", "revoke", "policy", "session", "health")
    }

    private var clock = 0L
    private val registry = AgentRegistry { clock }
    private val engine = ConsultationEngine(registry)
    private val agent = Agent("a", "edit", "edit", "model", Location.REMOTE, "key")
    private val task = Consultation("t", "edit", "draft", online = true)
    private val calls = AtomicInteger()
    private lateinit var grant: Permit

    private fun request(): Consultation {
        grant = registry.authorize(agent, task, "selection", "fixture", 1)
        return task.copy(permits = mapOf("a" to grant))
    }

    private fun change() {
        when (event) {
            "expire" -> clock = 1000000
            "revoke" -> registry.revoke(grant)
            "policy" -> registry.invalidatePolicy()
            "session" -> registry.invalidatePolicy(true)
            "health" -> registry.configure("a", true, Health.DEGRADED)
            "disable" -> registry.configure("a", false, Health.READY)
            else -> {
                if (event == "remove") registry.remove("a")
                val new = when (event) {
                    "model" -> agent.copy(model = "new")
                    "destination" -> agent.copy(destination = "other")
                    "local" -> agent.copy(location = Location.LOCAL)
                    "context" -> agent.copy(contextKey = "other")
                    else -> agent
                }
                registry.install(new, event != "remove") { calls.incrementAndGet(); emit(it) }
            }
        }
    }

    @Test fun beforeDispatch() = runBlocking {
        registry.install(agent) { calls.incrementAndGet(); emit(it) }
        val t = request()
        assertTrue(engine.consult(t).text!!.contains("fixture"))
        change()
        assertNull(engine.consult(t).text)
        assertEquals(1, calls.get())
        if (event == "replace") assertNotNull(engine.consult(request()).text)
    }

    @Test fun duringStream() = runBlocking {
        registry.install(agent) {
            emit("first")
            change()
            emit("last")
        }
        val answer = engine.consult(request())
        if (event == "health") assertEquals("firstlast", answer.text)
        else {
            assertEquals(Status.REVOKED, answer.status)
            assertNull(answer.text)
        }
        assertEquals(0, calls.get())
    }
}
