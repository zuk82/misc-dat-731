package com.example.asu.web

import com.example.asu.core.DeliveryAuthority
import java.util.concurrent.atomic.AtomicBoolean

/** A single query dispatch, including synchronous wrappers and both engines. */
class WebOperation {
    private val authority = DeliveryAuthority.window()
    private val started = AtomicBoolean()
    private val engines = mutableSetOf<String>()
    internal fun start() = current() && started.compareAndSet(false,true)
    internal fun current() = authority?.current() == true
    @Synchronized internal fun debit(endpoint: String) =
        current() && engines.size < 2 && engines.add(endpoint)

    internal companion object {
        private val bound = ThreadLocal<WebOperation?>()
        private val seen = LinkedHashMap<String,Long>()
        fun currentOrNew() = bound.get() ?: WebOperation()

        // Only opaque obligation/choice IDs survive a dispatch. No text, URL,
        // callbacks or permission objects in the process index.
        @Synchronized private fun reserve(id: String): Boolean {
            val now = android.os.SystemClock.elapsedRealtime()
            val iterator = seen.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value <= 86_400_000L) break
                iterator.remove()
            }
            return seen.putIfAbsent(id, now) == null
        }

        fun <T> dispatch(id: String, previouslySpent: Boolean, block: () -> T): T {
            val previous = bound.get()
            if (previous != null) return block()
            val operation = WebOperation()
            operation.claim = { !previouslySpent && reserve(id) }
            bound.set(operation)
            return try { block() } finally { bound.set(previous) }
        }
    }

    internal var claim: () -> Boolean = { true }
        private set
}
