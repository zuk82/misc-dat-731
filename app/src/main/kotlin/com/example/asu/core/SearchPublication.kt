package com.example.asu.core

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicReference

/** One process. Statement intervals also protect planner decisions. Only a
 * conflicted delivery waits for the enclosing SQLite transactions to finish. */
internal object SearchPublication {
    private class Interval(val writers: Int = 0, val authority: Any = Any())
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
                       transaction: Int = 0, failure: Boolean = false) {
        while (true) {
            val old = state.get()
            val before = old.interval
            val interval = if (statement == 0) before else
                Interval(before.writers + statement, if (authority) Any() else before.authority)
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

    inline fun <T> plannerWrite(write: () -> T): T {
        update(1)
        return try { write() } finally { update(-1) }
    }
}
