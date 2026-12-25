package com.example.asu.specialist

/** Supplied by the trusted provider adapter. Null price means unknown. */
data class ModelSupport(
    val streaming: Boolean = true,
    val json: Boolean = false,
    val estimateMicros: Long? = null
) {
    init { require(estimateMicros == null || estimateMicros in 0..1_000_000_000) }
}

enum class Reason { DISABLED, HEALTH, AUTHORIZATION, CAPABILITY, COMPLEXITY, MEMORY, FORMAT, PRICE, INPUT, ELIGIBLE }
data class Decision(val id: String, val reason: Reason, val preference: Boolean,
                    val cost: Long?, val local: Boolean, val experience: Int, val latencyMs: Int)

fun interface Experience {
    /** Application-owned aggregate, never a prompt or a policy decision. */
    fun score(agentId: String, capability: String): Int
}

internal fun AgentRegistry.rank(task: Consultation, experience: Experience): List<Pair<Binding, Decision>> =
    snapshot().map { binding ->
        val state = binding.state
        val a = state.agent
        val cost = a.support.estimateMicros
        val reason = when {
            !state.enabled -> Reason.DISABLED
            state.health != Health.READY -> Reason.HEALTH
            task.only != null && task.only !== a -> Reason.AUTHORIZATION
            !valid(binding, task) -> Reason.AUTHORIZATION
            task.capability !in a.skills -> Reason.CAPABILITY
            task.complexity > a.complexity -> Reason.COMPLEXITY
            task.availableMb < a.memoryMb -> Reason.MEMORY
            !a.support.streaming || (task.json && !a.support.json) -> Reason.FORMAT
            task.maxMicros != null && (cost == null || cost > task.maxMicros) -> Reason.PRICE
            task.prompt.length + (task.permits[a.id]?.excerpt?.length ?: 0) +
                a.instruction.length + 32 > a.inputChars -> Reason.INPUT
            else -> Reason.ELIGIBLE
        }
        val score = if (reason == Reason.ELIGIBLE)
            try {
                experience.score(a.id, task.capability).coerceIn(-100, 100)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                0
            } else 0
        binding to Decision(a.id, reason, a.id == task.preferred, cost, a.location == Location.LOCAL, score, a.latencyMs)
    }.sortedWith(compareBy(
        { it.second.reason != Reason.ELIGIBLE },
        { !it.second.preference },
        { if (task.economy) it.second.cost ?: Long.MAX_VALUE else 0L },
        { !it.second.local },
        { -it.second.experience },
        { it.second.latencyMs },
        { it.second.id }
    ))

enum class Phase { QUEUED, STARTED, RETRYING, FINISHED }
data class Progress(val taskId: String, val phase: Phase, val status: Status? = null)

internal class Budget(private val limits: Limits) {
    private var chars = 0L
    private var micros = 0L
    private var remote = 0

    /** Reserve worst-case output before dispatch. Attempts that ran remain charged. */
    @Synchronized
    fun reserve(agent: Agent, input: Int): Boolean {
        val cost = agent.support.estimateMicros
        // Saturating guard: an arithmetic overflow must never read as "within budget".
        val weight = input.toLong() + agent.instruction.length + limits.outputChars
        if (weight < 0 || chars > Long.MAX_VALUE - weight) return false
        val next = chars + weight
        if (next > limits.totalChars) return false
        if (agent.location == Location.REMOTE && remote >= limits.networkCalls) return false
        if (limits.estimatedMicros != null && (cost == null || micros > limits.estimatedMicros - cost)) return false
        chars = next
        if (cost != null) micros = if (micros <= Long.MAX_VALUE - cost) micros + cost else Long.MAX_VALUE
        if (agent.location == Location.REMOTE) remote++
        return true
    }

    /** An attempt that never reached the provider must not keep its reservation. */
    @Synchronized
    fun refund(agent: Agent, input: Int) {
        chars = (chars - input.toLong() - agent.instruction.length - limits.outputChars).coerceAtLeast(0L)
        agent.support.estimateMicros?.let { micros = (micros - it).coerceAtLeast(0L) }
        if (agent.location == Location.REMOTE) remote = (remote - 1).coerceAtLeast(0)
    }
}
