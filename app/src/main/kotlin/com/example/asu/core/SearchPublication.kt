package com.example.asu.core

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicReference

/**
 * One process. Every write ends the read interval, even on rollback. Only SQL
 * interference can be resolved with a fresh transaction. An authority transition
 * permanently invalidates the original grant, even if its values are restored.
 */
internal object SearchPublication {
    private class Interval(val writers: Int, val authority: Any, val idle: CompletableDeferred<Unit>?)
    private val interval = AtomicReference(Interval(0, Any(), null))

    fun observe(): () -> Boolean {
        val start = interval.get()
        return { start.writers == 0 && interval.get() === start }
    }

    fun originalAuthority(): () -> Boolean {
        val original = interval.get().authority
        return { interval.get().authority === original }
    }

    // Never wait on a writer thread or hold a lock across a suspension. SQLite
    // serializes a later searchSnapshot with the enclosing transaction as well.
    suspend fun awaitWriters() {
        interval.get().idle?.await()
    }

    private fun update(delta: Int, sql: Boolean) {
        val prior = interval.getAndUpdate {
            val count = it.writers + delta
            Interval(count, if (sql) it.authority else Any(),
                if (count == 0) null else it.idle ?: CompletableDeferred())
        }
        // Resume only after the successful CAS, never inside its retryable lambda.
        if (delta < 0 && prior.writers == 1) prior.idle!!.complete(Unit)
    }

    inline fun <T> changing(write: () -> T): T {
        update(1, false)
        return try { write() } finally { update(-1, false) }
    }

    inline fun <T> plannerWrite(write: () -> T): T {
        update(1, true)
        return try { write() } finally { update(-1, true) }
    }
}
