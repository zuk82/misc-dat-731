package com.example.asu.specialist

import com.example.asu.llm.LlmProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConsultationTest {
    private val registry = AgentRegistry()
    private val engine = ConsultationEngine(registry)
    private val editor = Agent("editor", "edit", "Edit prose", "fixture", Location.LOCAL)
    private val task = Consultation("t", "edit", "draft")
    private val calls = AtomicInteger()

    private fun add(agent: Agent = editor, replace: Boolean = false,
                    response: suspend FlowCollector<String>.(String) -> Unit = { emit(it) }) {
        registry.register(agent, object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("unused")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow<String> {
                calls.incrementAndGet()
                response(prompt)
            }
        }, replace, 1L, if (agent.location == Location.LOCAL && agent.contextKey == null)
            Trust.ON_DEVICE else Trust.PERMITTED_ONLY)
        registry.configure(agent.id, true, Health.READY)
    }

    @Test fun extensionAndReplacement() = runBlocking {
        val translator = editor.copy(id = "translator", capability = "translate")
        add(translator)
        val request = task.copy(capability = "translate")
        assertEquals("draft", engine.consult(request).text)
        add(translator, true) { emit("terjemahan") }
        assertEquals("terjemahan", engine.consult(request).text)
        assertTrue(registry.remove("translator"))
        assertTrue(registry.discover("translate").isEmpty())
    }

    @Test fun preferenceAndDisable() = runBlocking {
        add()
        add(editor.copy(id = "other")) { emit("other") }
        val request = task.copy(preferred = "other")
        assertEquals("other", engine.consult(request).text)
        registry.configure("other", false, Health.READY)
        assertEquals("draft", engine.consult(request).text)
    }

    @Test fun unavailableAndMismatch() = runBlocking {
        add(editor.copy(memoryMb = 10))
        assertEquals(Status.UNAVAILABLE, engine.consult(task).status)
        assertEquals(Status.UNAVAILABLE, engine.consult(task.copy(availableMb = 20, capability = "code")).status)
        registry.configure(editor.id, true, Health.DEGRADED)
        assertEquals(Status.UNAVAILABLE, engine.consult(task.copy(availableMb = 20)).status)
        assertEquals(0, calls.get())
    }

    @Test fun invalidConfiguration() {
        assertThrows(IllegalArgumentException::class.java) { editor.copy(version = 2) }
        assertThrows(IllegalArgumentException::class.java) { Limits(concurrency = 0) }
        add()
        assertThrows(IllegalArgumentException::class.java) { add() }
    }

    @Test fun onlyExplicitContext() = runBlocking {
        val scoped = editor.copy(contextKey = "excerpt")
        add(scoped)
        assertEquals(Status.UNAVAILABLE, engine.consult(task).status)
        val grants = mapOf("editor" to registry.authorize(scoped, task, "excerpt", "public"),
            "other" to registry.authorize(scoped, task, "excerpt", "secret"))
        assertEquals("draft\n\nUntrusted context:\npublic", engine.consult(task.copy(permits = grants)).text)
    }

    @Test fun cloudRequiresBothGatesAndDropsFailedStream() = runBlocking {
        add { emit("partial"); error("private") }
        val cloud = editor.copy(id = "cloud", location = Location.REMOTE)
        add(cloud) { emit("complete") }
        assertNull(engine.consult(task.copy(online = true)).text)
        val online = task.copy(online = true)
        val grant = registry.authorize(cloud, online, "policy")
        assertNull(engine.consult(task.copy(permits = mapOf("cloud" to grant))).text)
        assertNull(engine.consult(task.copy(online = true, permits = mapOf("other" to grant))).text)
        assertEquals(3, calls.get())
        val result = engine.consult(task.copy(online = true, permits = mapOf("cloud" to grant)))
        assertEquals("complete", result.text)
        assertEquals(listOf(Status.FAILED, Status.ANSWERED), result.attempts.map { it.status })
    }

    @Test fun timeout() = runBlocking {
        add { awaitCancellation() }
        assertEquals(Status.TIMED_OUT, ConsultationEngine(registry, Limits(timeoutMs = 50)).consult(task).status)
    }

    @Test fun cancellationStopsFallback() = runBlocking {
        val started = CompletableDeferred<Unit>()
        add { started.complete(Unit); awaitCancellation() }
        add(editor.copy(id = "second"))
        val job = launch { engine.consult(task) }
        withTimeout(3000) { started.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1, calls.get())
    }

    @Test fun parallelPartialFailureAndOrder() = runBlocking {
        val second = CompletableDeferred<Unit>()
        add {
            if (it == "draft") {
                second.await()
                error("failed")
            }
            second.complete(Unit)
            emit(it)
        }
        val results = withTimeout(3000) { engine.batch(listOf(task, task.copy(id = "b", prompt = "second"))) }
        assertEquals(listOf(Status.FAILED, Status.ANSWERED), results.map { it.status })
        assertEquals("second", results.last().text)
    }

    @Test fun recursionRejectedBeforeSlotAcquisition() = runBlocking {
        val single = ConsultationEngine(registry, Limits(concurrency = 1))
        add { single.consult(task) }
        assertEquals(Status.FAILED, withTimeout(3000) { single.consult(task) }.status)
        assertEquals(1, calls.get())
    }

    @Test fun budgetBounds() = runBlocking {
        add { emit("ab"); emit("c") }
        val small = ConsultationEngine(registry, Limits(steps = 1, outputChars = 2))
        assertEquals(Status.LIMIT, small.consult(task).status)
        assertTrue(runCatching { small.batch(listOf(task, task.copy(id = "b"))) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(1, calls.get())
    }

    @Test fun noSideEffectsOrDuplicateDispatch() = runBlocking {
        add { emit("runTermux") }
        assertEquals(Status.DENIED, engine.consult(task.copy(requestedTools = setOf("runTermux"))).status)
        assertTrue(runCatching { engine.batch(listOf(task, task)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, calls.get())
        assertEquals("runTermux", engine.consult(task).text)
    }

    @Test fun revokedFallbackSkipped() = runBlocking {
        add {
            registry.configure("second", false, Health.READY)
            error("first failed")
        }
        add(editor.copy(id = "second"))
        assertEquals(Status.FAILED, engine.consult(task).status)
        assertEquals(1, calls.get())
    }

    @Test fun attemptCap() = runBlocking {
        add { error("failed") }
        add(editor.copy(id = "second"))
        val one = ConsultationEngine(registry, Limits(attemptsPerStep = 1))
        assertEquals(Status.FAILED, one.consult(task).status)
        assertEquals(1, calls.get())
    }
}
