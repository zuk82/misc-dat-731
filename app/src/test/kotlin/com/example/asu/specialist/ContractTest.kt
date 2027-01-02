package com.example.asu.specialist

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class ContractTest(private val case: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf("id", "skill", "extra", "count", "instruction", "model", "version", "endpoint",
            "complexity", "memory", "latency", "input", "context", "cost", "task", "prompt", "length",
            "price", "workers", "steps", "attempts", "queue", "deadline", "depth", "network", "total",
            "timeout", "output", "budget", "target", "goal", "control", "source", "expiry", "scope")
    }

    @Test fun invalidRejected() {
        val a = Agent("a", "edit", "edit", "m", Location.LOCAL)
        val t = Consultation("t", "edit", "p")
        val r = AgentRegistry()
        r.install(a)
        val proposal = Proposal("t", "play", "music")
        val broker = AuthorizedBroker { error("unexpected") }
        assertThrows(IllegalArgumentException::class.java) {
            when (case) {
                "id" -> a.copy(id = "../a")
                "skill" -> a.copy(capability = "")
                "extra" -> a.copy(additionalSkills = "read, bad")
                "count" -> a.copy(additionalSkills = (1..32).joinToString(","))
                "instruction" -> a.copy(instruction = "x".repeat(4097))
                "model" -> a.copy(model = " ")
                "version" -> a.copy(version = 0)
                "endpoint" -> a.copy(destination = "")
                "complexity" -> a.copy(complexity = 6)
                "memory" -> a.copy(memoryMb = -1)
                "latency" -> a.copy(latencyMs = -1)
                "input" -> a.copy(inputChars = 65537)
                "context" -> a.copy(contextKey = "*")
                "cost" -> ModelSupport(estimateMicros = -1)
                "task" -> t.copy(id = "")
                "prompt" -> t.copy(prompt = " ")
                "length" -> t.copy(prompt = "a".repeat(65537))
                "price" -> t.copy(maxMicros = -1)
                "workers" -> Limits(concurrency = 9)
                "steps" -> Limits(steps = 33)
                "attempts" -> Limits(attemptsPerStep = 0)
                "queue" -> Limits(queueMs = 0)
                "deadline" -> Limits(deadlineMs = 600001)
                "depth" -> Limits(depth = 0)
                "network" -> Limits(networkCalls = -1)
                "total" -> Limits(totalChars = 0)
                "timeout" -> Limits(timeoutMs = -1)
                "output" -> Limits(outputChars = 0)
                "budget" -> Limits(estimatedMicros = -1)
                "target" -> ProposalGate(proposal.copy(target = " "), broker)
                "goal" -> ProposalGate(proposal.copy(goalId = ""), broker)
                "control" -> ProposalGate(proposal.copy(target = "a\nb"), broker)
                "source" -> r.authorize(a, t, "")
                "expiry" -> r.authorize(a, t, "x", ttlMs = 0)
                "scope" -> r.authorize(a, t, "x", "unexpected")
            }
        }
    }
}

@RunWith(Parameterized::class)
class RoutingTest(private val case: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf("disabled", "offline", "remote", "skill", "memory", "complexity", "format",
            "price", "unknown", "size", "ready", "json", "latency", "history", "preference", "tie", "stream")
    }

    @Test fun eligibilityBeforeRanking() {
        val r = AgentRegistry()
        val a = Agent("a", "edit", "edit", "m", Location.LOCAL)
        val t = Consultation("t", "edit", "p")
        val candidate = when (case) {
            "remote" -> a.copy(location = Location.REMOTE)
            "memory" -> a.copy(memoryMb = 100)
            "skill" -> a.copy(capability = "other")
            "price" -> a.copy(support = ModelSupport(estimateMicros = 2))
            "size" -> a.copy(inputChars = 36)
            "json" -> a.copy(support = ModelSupport(json = true))
            "stream" -> a.copy(support = ModelSupport(streaming = false))
            "latency" -> a.copy(latencyMs = 5)
            else -> a
        }
        r.install(a.copy(id = "b"))
        r.install(candidate)
        if (case == "disabled") r.configure("a", false, Health.READY)
        if (case == "offline") r.configure("a", true, Health.OFFLINE)
        val engine = ConsultationEngine(r, experience = Experience { id, _ ->
            if (case == "history" && id == "b") 20 else 0
        })
        val request = when (case) {
            "complexity" -> t.copy(complexity = 2)
            "json", "format" -> t.copy(json = true)
            "price", "unknown" -> t.copy(maxMicros = 1)
            "preference" -> t.copy(preferred = "b")
            else -> t
        }
        val route = engine.explain(request)
        assertEquals(route, engine.explain(request))
        val expected = when (case) {
            "disabled" -> Reason.DISABLED
            "offline" -> Reason.HEALTH
            "remote" -> Reason.AUTHORIZATION
            "skill" -> Reason.CAPABILITY
            "memory" -> Reason.MEMORY
            "complexity" -> Reason.COMPLEXITY
            "stream", "format" -> Reason.FORMAT
            "price", "unknown" -> Reason.PRICE
            "size" -> Reason.INPUT
            else -> Reason.ELIGIBLE
        }
        assertEquals(expected, route.single { it.id == "a" }.reason)
        if (expected == Reason.ELIGIBLE)
            assertEquals(if (case in listOf("latency", "history", "preference")) "b" else "a", route.first().id)
    }
}
