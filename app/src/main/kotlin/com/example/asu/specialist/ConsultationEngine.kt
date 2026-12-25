package com.example.asu.specialist

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore


/** Constructed by the primary agent's trusted policy layer, never deserialized from model output. */
data class Consultation(
    val id: String,
    val capability: String,
    val prompt: String,
    val complexity: Int = 1,
    val preferred: String? = null,
    val availableMb: Int = 0,
    val online: Boolean = false,
    val permits: Map<String, Permit> = emptyMap(),
    val only: Agent? = null,
    val economy: Boolean = false,
    val maxMicros: Long? = null,
    val json: Boolean = false,
    val validator: ((String) -> Boolean)? = null,
    val requestedTools: Set<String> = emptySet()
) {
    init {
        require(id.isNotBlank() && id.length <= 80 && capability.isNotBlank() && prompt.isNotBlank())
        require(prompt.length <= 65536 && complexity in 1..5 && availableMb >= 0)
        require(maxMicros == null || maxMicros >= 0)
        require(permits.size <= 32)
    }

    override fun toString() = "Consultation(redacted)"
}

data class Limits(
    val steps: Int = 4,
    val concurrency: Int = 2,
    val attemptsPerStep: Int = 2,
    val timeoutMs: Long = 15000,
    val outputChars: Int = 8192,
    val queueMs: Long = 15000,
    val deadlineMs: Long = 60000,
    val totalChars: Long = 500000,
    val estimatedMicros: Long? = null,
    val networkCalls: Int = 16,
    val depth: Int = 4
) {
    init {
        require(queueMs in 1..120000 && deadlineMs in 1..600000 && totalChars > 0)
        require(networkCalls >= 0 && depth in 1..32 && (estimatedMicros == null || estimatedMicros >= 0))
        require(steps in 1..32 && concurrency in 1..8 && attemptsPerStep in 1..4)
        require(timeoutMs in 1..120000 && outputChars in 1..65536)
    }
}

enum class Status { ANSWERED, DENIED, UNAVAILABLE, TIMED_OUT, FAILED, REVOKED, QUEUE_TIMEOUT, DEADLINE, BLOCKED, LIMIT }

data class Attempt(val agentId: String, val status: Status)

// Text is untrusted advisory data. Never dispatch it as a plan or tool request.
class Advice internal constructor(val taskId: String, val status: Status, val attempts: List<Attempt>, val text: String? = null,
    internal val binding: Binding? = null)

private object InConsultation : CoroutineContext.Element, CoroutineContext.Key<InConsultation> {
    override val key: CoroutineContext.Key<*> get() = this
}

private class OutputLimit : Exception()

/** Flat independent consultations. No recursive delegation, tool calls or automatic handoff. */
class ConsultationEngine(internal val registry: AgentRegistry, internal val limits: Limits = Limits(),
                         private val experience: Experience = Experience { _, _ -> 0 },
                         private val progress: (Progress) -> Unit = {}) {
    private val slots = Semaphore(limits.concurrency)

    suspend fun consult(task: Consultation): Advice = batch(listOf(task)).single()

    fun explain(task: Consultation) = registry.rank(task, experience).map { it.second }

    private fun report(event: Progress) {
        try { progress(event) } catch (e: CancellationException) { throw e } catch (_: Exception) {
            // UI observers do not own the consultation.
        }
    }

    suspend fun batch(tasks: List<Consultation>): List<Advice> =
        execute(tasks, Budget(limits), System.nanoTime())

    internal suspend fun execute(tasks: List<Consultation>, budget: Budget, started: Long): List<Advice> = coroutineScope {
        check(coroutineContext[InConsultation] == null)
        require(tasks.size <= limits.steps)
        val snapshot = tasks.map {
            it.copy(
                permits = it.permits.toMap(),
                requestedTools = it.requestedTools.toSet()
            )
        }
        require(snapshot.distinctBy { it.id }.size == snapshot.size)
        val routed = snapshot.map { task ->
            task to registry.rank(task, experience)
                .filter { it.second.reason == Reason.ELIGIBLE }
                .map { it.first }
        }
        val finished = routed.map { (task, candidates) ->
            async(Dispatchers.Default + InConsultation) {
                report(Progress(task.id, Phase.QUEUED))
                val remaining = limits.deadlineMs - (System.nanoTime() - started) / 1_000_000
                val result = withTimeoutOrNull(remaining) deadline@{
                    var acquired = false
                    try {
                        withTimeoutOrNull(limits.queueMs) {
                            slots.acquire()
                            acquired = true
                        } ?: return@deadline Advice(task.id, Status.QUEUE_TIMEOUT, emptyList())
                        report(Progress(task.id, Phase.STARTED))
                        runStep(task, candidates, budget)
                    } finally {
                        if (acquired) slots.release()
                    }
                }
                if (result == null || (System.nanoTime() - started) / 1_000_000 >= limits.deadlineMs)
                    Advice(task.id, Status.DEADLINE, result?.attempts.orEmpty()) else result
            }
        }.awaitAll().mapIndexed { i, result ->
            val checked = publish(snapshot[i], result)
            report(Progress(checked.taskId, Phase.FINISHED, checked.status))
            checked
        }
        // No callbacks between the last authorization check and publication of the whole batch.
        synchronized(registry) { finished.mapIndexed { i, result -> publish(snapshot[i], result) } }
    }

    internal fun publish(task: Consultation, result: Advice): Advice =
        if (result.binding != null && !registry.valid(result.binding, task))
            Advice(task.id, Status.REVOKED, result.attempts)
        else result

    private suspend fun runStep(task: Consultation, candidates: List<Binding>, budget: Budget): Advice {
        if (task.requestedTools.isNotEmpty()) return Advice(task.id, Status.DENIED, emptyList())

        val attempts = mutableListOf<Attempt>()
        for (binding in candidates) {
            if (attempts.size >= limits.attemptsPerStep) break
            if (!registry.valid(binding, task)) continue
            val (state, provider) = binding
            currentCoroutineContext().ensureActive()
            val agent = state.agent
            val prompt = if (agent.contextKey == null) {
                task.prompt
            } else {
                // rank()/valid() must already have admitted a current permit. Keep a defensive
                // non-throwing guard here: never build or dispatch a private prompt from a missing
                // or malformed permit, and do so before reserving any budget.
                val excerpt = task.permits[agent.id]?.excerpt
                if (excerpt == null) {
                    attempts += Attempt(agent.id, Status.DENIED)
                    return Advice(task.id, Status.DENIED, attempts)
                }
                task.prompt + "\n\nUntrusted context:\n" + excerpt
            }
            if (!budget.reserve(agent, prompt.length)) {
                attempts += Attempt(agent.id, Status.LIMIT)
                continue
            }
            if (attempts.isNotEmpty()) report(Progress(task.id, Phase.RETRYING))
            val output = StringBuilder()
            var reachedProvider = false
            val status = try {
                coroutineScope {
                    async {
                        val job = currentCoroutineContext().job
                        if (!registry.start(binding, task, job)) return@async Status.REVOKED
                        reachedProvider = true
                        try {
                            withTimeoutOrNull(limits.timeoutMs) {
                                currentCoroutineContext().ensureActive()
                                val stream = if (task.json) provider.streamJsonResponse(prompt, agent.instruction)
                                    else provider.streamResponse(prompt, agent.instruction)
                                stream.collect { chunk ->
                                    currentCoroutineContext().ensureActive()
                                    if (chunk.length > limits.outputChars - output.length) throw OutputLimit()
                                    output.append(chunk)
                                }
                                when {
                                    output.isBlank() -> Status.FAILED
                                    task.json && task.validator == null -> Status.FAILED
                                    task.validator?.invoke(output.toString()) == false -> Status.FAILED
                                    else -> Status.ANSWERED
                                }
                            } ?: Status.TIMED_OUT
                        } finally {
                            registry.finish(job)
                        }
                    }.await()
                }
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                Status.FAILED
            } catch (_: OutputLimit) {
                Status.LIMIT
            } catch (_: Exception) {
                Status.FAILED
            }
            currentCoroutineContext().ensureActive()
            if (!registry.valid(binding, task) || status == Status.REVOKED) {
                if (!reachedProvider) budget.refund(agent, prompt.length)
                return Advice(task.id, Status.REVOKED, attempts + Attempt(agent.id, Status.REVOKED))
            }
            if (!reachedProvider) budget.refund(agent, prompt.length)
            attempts += Attempt(agent.id, status)
            if (status == Status.ANSWERED) return Advice(task.id, status, attempts, output.toString(), binding)
            if (status == Status.LIMIT) break
        }
        return Advice(task.id, attempts.lastOrNull()?.status ?: Status.UNAVAILABLE, attempts)
    }
}
