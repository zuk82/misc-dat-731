package com.example.asu.awareness

import com.example.asu.policy.Redactor

// Create one instance per conversation. No global session lookup or serialization.
class TaskState(private val now: () -> Long = System::currentTimeMillis) : AutoCloseable {
    private var entities = emptyList<String>()
    private var selected: String? = null
    private var started = 0L
    private var closed = false

    @Synchronized fun results(items: List<String>) {
        check(!closed)
        require(items.size <= 20 && items.all { it.isNotBlank() && it.length <= 128 })
        entities = items.map { Redactor.redact(it) }
        selected = null
        started = now()
    }

    // One-based ordinal supplied by the intent parser. Null refers to the last selection.
    @Synchronized fun resolve(ordinal: Int? = null): String? {
        if (closed || now() - started !in 0L until 300_000L) {
            clear()
            return null
        }
        if (ordinal != null) selected = entities.getOrNull(ordinal - 1)
        return selected
    }

    @Synchronized fun clear() {
        entities = emptyList()
        selected = null
    }

    @Synchronized override fun close() {
        closed = true
        clear()
    }
}

/** Completed, explicitly permitted pairs in the current session. */
class RecentTurns(private val now: () -> Long = System::currentTimeMillis) {
    companion object {
        private val generation = java.util.concurrent.atomic.AtomicLong()
        fun invalidateAll() { generation.incrementAndGet() }
    }

    private var seen = generation.get()
    @Synchronized fun ticket(): Long {
        val current = generation.get()
        if (seen != current) {
            turns.clear()
            seen = current
        }
        return current
    }

    internal data class Turn(val at: Long, val user: String, val assistant: String)
    private val turns = ArrayDeque<Turn>()

    @Synchronized fun record(request: String, reply: String, requestTicket: Long = ticket()) {
        if (requestTicket != ticket()) return
        if (turns.size == 3) turns.removeFirst()
        turns.addLast(Turn(now(), Redactor.redact(request.take(300)), Redactor.redact(reply.take(700))))
    }

    @Synchronized internal fun pairs(requestTicket: Long): List<Turn> {
        if (requestTicket != ticket()) return emptyList()
        val time = now()
        turns.removeAll { time - it.at !in 0L until 300_000L }
        return turns.toList()
    }

    @Synchronized fun history(requestTicket: Long = ticket()): String =
        pairs(requestTicket).joinToString("\n") { "Pengguna: ${it.user}\naSu: ${it.assistant}" }.take(3200)

    @Synchronized fun clear() {
        invalidateAll()
        turns.clear()
    }
}
