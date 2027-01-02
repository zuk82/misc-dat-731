package com.example.asu.core

import java.util.concurrent.atomic.AtomicReference

/**
 * The process owns one authority epoch. A writer retires every outstanding
 * offer before mutating storage. Consuming an offer competes on the same CAS.
 * No text, owner identifiers or Jobs are stored here.
 */
internal object DeliveryAuthority {
    private class State(val epoch: Any = Any(), val writers: Int = 0, val offers: Set<Any> = emptySet())
    private val state = AtomicReference(State())

    private fun invalidate(delta: Int) {
        while (true) {
            val old = state.get()
            if (state.compareAndSet(old, State(writers = old.writers + delta))) return
        }
    }

    fun revoke() = invalidate(0)

    inline fun <T> changing(block: () -> T): T {
        invalidate(1)
        return try { block() } finally { invalidate(-1) }
    }

    fun window(): Window? = state.get().takeIf { it.writers == 0 }?.let { Window(it.epoch) }

    class Window internal constructor(private val epoch: Any) {
        fun current() = state.get().epoch === epoch

        /** Call after reading the durable ticket, in the same epoch. */
        fun arm(): Offer? {
            val key = Any()
            while (true) {
                val old = state.get()
                if (old.epoch !== epoch || old.writers != 0) return null
                if (state.compareAndSet(old, State(epoch, 0, old.offers + key))) return Offer(key)
            }
        }
    }

    class Offer internal constructor(private val key: Any) {
        fun take(): Boolean {
            while (true) {
                val old = state.get()
                if (key !in old.offers) return false
                if (state.compareAndSet(old, State(old.epoch, 0, old.offers - key))) return true
            }
        }
        fun close() { take() }
    }
}
