package com.example.asu.core

import java.util.concurrent.atomic.AtomicReference

/**
 * Single-process ordering for an already validated Room search snapshot.
 * Sample BEFORE reading Room and the authorization stores. Only the recipient
 * can take the result, while the same quiet interval still covers those reads.
 * A new object even on rollback prevents ABA. Writers never wait for Main,
 * another writer, a coroutine, or a listener. This grants no authority by itself.
 */
internal object SearchPublication {
    private class Interval(val writers: Int)
    private val interval = AtomicReference(Interval(0))

    fun observe(): () -> Boolean {
        val start = interval.get()
        return { start.writers == 0 && interval.get() === start }
    }

    private fun update(delta: Int) {
        interval.updateAndGet { Interval(it.writers + delta) }
    }

    inline fun <T> changing(write: () -> T): T {
        update(1)
        return try { write() } finally {
            update(-1)
        }
    }
}
