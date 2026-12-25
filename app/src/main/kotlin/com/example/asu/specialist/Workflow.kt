package com.example.asu.specialist

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only the trusted Primary Agent may construct a graph. Edges are explicit content grants.
 * For handoff the receiving agent is pinned and every node must be local and context-free.
 */
data class Step(val task: Consultation, val after: Set<String> = emptySet(), val receiver: Agent? = null)

enum class Assessment { UNKNOWN, PARTIAL, CONFLICTING, CROSS_CHECKED, ADVICE }

class Summary(val assessment: Assessment, val answers: List<Advice>) {
    fun render(): String = buildString {
        append(when (assessment) {
            Assessment.CONFLICTING -> "Pendapat berbeda. Periksa sumber sebelum memutuskan."
            Assessment.UNKNOWN -> "Belum ada jawaban yang dapat digunakan."
            Assessment.PARTIAL -> "Sebagian tugas belum selesai."
            Assessment.CROSS_CHECKED -> "Jawaban sama. Fakta belum diverifikasi."
            Assessment.ADVICE -> "Saran spesialis, belum diverifikasi."
        })
        answers.forEach { append("\n").append(it.taskId).append(" — ").append(it.text ?: it.status.name) }
    }
}

fun synthesize(answers: List<Advice>, sameQuestion: Boolean = false): Summary {
    val texts = answers.mapNotNull { it.text }
    val assessment = when {
        texts.isEmpty() -> Assessment.UNKNOWN
        sameQuestion && texts.distinct().size > 1 -> Assessment.CONFLICTING
        texts.size < answers.size -> Assessment.PARTIAL
        sameQuestion && answers.mapNotNull { it.attempts.lastOrNull()?.agentId }.distinct().size > 1 ->
            Assessment.CROSS_CHECKED
        else -> Assessment.ADVICE
    }
    return Summary(assessment, answers.toList())
}

fun comparison(items: List<String>, question: String): List<Step> {
    require(items.size in 1..31 && items.all { it.isNotBlank() })
    return items.mapIndexed { i, item -> Step(Consultation("item$i", "research", "$question\n$item")) }
}

/** Layered DAG. Invalid graphs are rejected before the first inference. */
suspend fun ConsultationEngine.workflow(steps: List<Step>): List<Advice> {
    val started = System.nanoTime()
    require(steps.size in 1..limits.steps)
    val pending = steps.map { it.copy(after = it.after.toSet()) }.associateBy { it.task.id }.toMutableMap()
    require(pending.size == steps.size)
    val planned = mutableSetOf<String>()
    val layers = mutableListOf<List<Step>>()
    while (pending.isNotEmpty()) {
        val ready = pending.values.filter { planned.containsAll(it.after) }
        require(ready.isNotEmpty() && layers.size < limits.depth)
        ready.forEach {
            require(!it.task.online && it.task.permits.isEmpty())
            // A mandatory pin never authorizes sharing parent excerpts.
            it.task.only?.let { pin ->
                require(pin.location == Location.LOCAL && pin.contextKey == null)
                require(it.receiver === pin || (it.receiver == null && it.after.isEmpty()))
            }
            if (it.receiver != null) require(it.receiver.location == Location.LOCAL && it.receiver.contextKey == null)
            planned += it.task.id
            pending.remove(it.task.id)
        }
        layers += ready
    }
    val budget = Budget(limits)
    val results = linkedMapOf<String, Advice>()
    val requests = mutableMapOf<String, Consultation>()
    fun refresh() {
        for (layer in layers) for (node in layer) {
            val id = node.task.id
            val old = results[id] ?: continue
            if (node.after.any { results[it]?.status != Status.ANSWERED }) {
                results[id] = Advice(id, Status.BLOCKED, emptyList())
            } else requests[id]?.let { results[id] = publish(it, old) }
        }
    }
    for (layer in layers) {
        currentCoroutineContext().ensureActive()
        refresh()
        val tasks = layer.mapNotNull { node ->
            val id = node.task.id
            val parents = node.after.map { results.getValue(it) }
            if (parents.any { it.status != Status.ANSWERED }) {
                results[id] = Advice(id, Status.BLOCKED, emptyList())
                return@mapNotNull null
            }
            val extra = if (node.receiver == null || parents.isEmpty()) ""
                else parents.joinToString("\n", prefix = "\nUntrusted excerpts:\n") { it.text.orEmpty() }
            if (extra.length + node.task.prompt.length > 65536) {
                results[id] = Advice(id, Status.LIMIT, emptyList())
                return@mapNotNull null
            }
            node.task.copy(prompt = node.task.prompt + extra, only = node.receiver ?: node.task.only).also { requests[id] = it }
        }
        execute(tasks, budget, started).forEach { results[it.taskId] = it }
    }
    return synchronized(registry) {
        refresh()
        steps.map { results.getValue(it.task.id) }
    }
}
