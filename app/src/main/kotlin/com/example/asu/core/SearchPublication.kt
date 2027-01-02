package com.example.asu.core

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicReference

/** One process. Statement intervals also protect planner decisions. Only a
 * conflicted delivery waits for the enclosing SQLite transactions to finish. */
internal object SearchPublication {
    private class Interval(
        val writers: Int = 0, val authority: Any = Any(),
        val unknown: Any = Any(), val priority: Map<String, Any> = emptyMap()
    )
    private class State(
        val interval: Interval = Interval(),
        val transactions: Int = 0,
        val finality: Any = Any(),
        val idle: CompletableDeferred<Boolean>? = null,
        val failed: Boolean = false
    )
    private val state = AtomicReference(State())

    fun observe(): () -> Boolean {
        val start = state.get().interval
        return { start.writers == 0 && state.get().interval === start }
    }

    // A priority-only CAS is disjoint only when its exact task ID differs.
    // Forget all in-memory keys on an untyped write or at capacity. Rotate
    // unknown at eviction so no observer can miss an update to a dropped ID.
    private const val MAX_PRIORITY_IDS = 256

    fun observeResult(sources: Set<String>): () -> Boolean {
        if (sources.isEmpty()) return observe()
        val start = state.get().interval
        val keys = sources.toList()
        return {
            val snapshot = state.get()
            val now = snapshot.interval
            start.writers == 0 && now.writers == 0 && (now === start ||
                snapshot.transactions == 0 && now.unknown === start.unknown &&
                keys.all { start.priority[it] === now.priority[it] })
        }
    }

    fun originalAuthority(): () -> Boolean {
        val original = state.get().interval.authority
        return { state.get().interval.authority === original }
    }

    // An unconfirmed end can precede the sender's first await. Never turn
    // removal of a failed writer into permission for an older handoff.
    fun originalFinality(): () -> Boolean {
        val original = state.get().finality
        return { state.get().finality === original }
    }

    suspend fun awaitWriters(): Boolean = state.get().idle?.await() ?: true

    fun transactionStarted() = update(transaction = 1)
    fun transactionEnded(confirmed: Boolean) = update(transaction = -1, failure = !confirmed)

    private fun update(statement: Int = 0, authority: Boolean = false,
                       transaction: Int = 0, failure: Boolean = false, priorityId: String? = null) {
        while (true) {
            val old = state.get()
            val before = old.interval
            val interval = if (statement == 0) before else
                if (priorityId == null) Interval(before.writers + statement, if (authority) Any() else before.authority)
                else if (before.priority.size >= MAX_PRIORITY_IDS && priorityId !in before.priority)
                    Interval(before.writers + statement, before.authority, priority = mapOf(priorityId to Any()))
                else Interval(before.writers + statement, before.authority, before.unknown,
                    before.priority + (priorityId to Any()))
            val transactions = old.transactions + transaction
            check(transactions >= 0 && interval.writers >= 0)
            val busy = transactions != 0 || interval.writers != 0
            val failed = old.failed || failure
            val next = State(interval, transactions, if (failure) Any() else old.finality,
                if (busy) old.idle ?: CompletableDeferred() else null, busy && failed)
            if (!state.compareAndSet(old, next)) continue
            // The signal has no parent Job. A cancelled waiter cannot cancel
            // the group. Publish the new state before resuming any waiter.
            if (!busy) old.idle?.complete(!failed)
            return
        }
    }

    inline fun <T> changing(write: () -> T): T {
        update(1, authority = true)
        return try { write() } finally { update(-1, authority = true) }
    }

    inline fun <T> priorityWrite(id: String, write: () -> T): T {
        update(1,priorityId=id)
        return try { write() } finally { update(-1,priorityId=id) }
    }

    inline fun <T> plannerWrite(write: () -> T): T {
        update(1)
        return try { write() } finally { update(-1) }
    }
}
