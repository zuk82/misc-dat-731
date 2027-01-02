package com.example.asu.chat

import com.example.asu.core.SearchPublication
import com.example.asu.core.DeliveryAuthority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.os.SystemClock
import kotlin.coroutines.coroutineContext

/** One instance per claimed version. Chat, voice and history share the same
 * clock. Only an explicitly untaken conflict can enter the second attempt. */
internal class SearchHandoff(
    private val clock: () -> Long = SystemClock::elapsedRealtimeNanos,
    private val sources: Set<String> = emptySet(),
    private val unexpired: () -> Boolean
) {
    // The owner and mandate fields are existing digests. A stage has a single
    // immutable published snapshot of each kind in Room 18. Re-rendering,
    // regrant, transient priority and partialOffered are not versions.
    data class Identity(val owner: String, val mandate: String, val chain: String,
                        val task: String, val stage: Int, val partial: Boolean)

    companion object {
        private val owners = mutableMapOf<Identity,SearchHandoff>()

        /** Called on the worker. Entries hold no UI, payload, DB or Context.
         * Reclaim only beyond the original retention limit. Room's claim must
         * still succeed, even when no in-process owner remains. */
        @Synchronized fun claimed(id: Identity, sources: Set<String>, savedAt: Long,
                                  clock: () -> Long = SystemClock::elapsedRealtimeNanos): SearchHandoff {
            owners[id]?.let { return it }
            val now = System.currentTimeMillis()
            owners.entries.removeAll { (_, old) -> now - old.savedAt > StageChainStore.MAX_AGE_MS }
            val owner = SearchHandoff(clock,sources.toSet()) {
                System.currentTimeMillis() - savedAt in 0..StageChainStore.MAX_AGE_MS
            }
            owner.savedAt = savedAt
            owners[id] = owner
            return owner
        }

        const val LIMIT = 1_500_000_000L
        const val UNSET = -1L
    }
    enum class Outcome { ACCEPTED, CONFLICT, STOP }
    enum class Receipt { NOT_OFFERED, OFFERED, CONFLICT, TAKEN, ACCEPTED, ENQUEUED, REJECTED, AMBIGUOUS, CANCELLED }
    private val receipts = java.util.concurrent.ConcurrentHashMap<Boolean,Receipt>()
    fun receipt(speech: Boolean) = receipts[speech] ?: Receipt.NOT_OFFERED

    private var savedAt = 0L
    private val dispatch = java.util.concurrent.atomic.AtomicBoolean()
    fun beginDelivery() = current() && dispatch.compareAndSet(false, true)

    private val authority = DeliveryAuthority.window()
    private val original = SearchPublication.originalAuthority()
    private val confirmed = SearchPublication.originalFinality()
    private var first = UNSET
    private var last = UNSET
    private var expired = false
    private val channels = mutableSetOf<Boolean>()
    private val arms = mutableMapOf<Boolean,Int>()

    // Serialize clock samples, not callbacks. An invalid or regressing clock
    // permanently retires this result, including offers on a different channel.
    @Synchronized private fun remaining(conflict: Boolean = false): Long {
        if (expired) return 0
        if (first == UNSET && !conflict) return LIMIT
        val now = try { clock() } catch (_: RuntimeException) { UNSET }
        if (now < 0 || now == Long.MAX_VALUE || now < last) {
            expired = true
            return 0
        }
        if (first == UNSET) first = now
        last = now
        val delta = now - first
        if (delta >= LIMIT) expired = true
        return if (expired) 0 else LIMIT - delta
    }

    fun current() = authority?.current() == true && original() && confirmed() && unexpired() && remaining() > 0

    fun invalidated(): Outcome =
        if (remaining(conflict = true) > 0 && current()) Outcome.CONFLICT else Outcome.STOP

    suspend fun send(attempt: suspend (unchanged: () -> Boolean) -> Outcome): Boolean {
        suspend fun once(): Outcome {
            coroutineContext.ensureActive()
            if (!current()) return Outcome.STOP
            val unchanged = SearchPublication.observeResult(sources)
            return attempt { unchanged() && current() }
        }
        when (once()) {
            Outcome.ACCEPTED -> return true
            Outcome.STOP -> return false
            Outcome.CONFLICT -> if (invalidated() != Outcome.CONFLICT) return false
        }
        // Timeout covers the waiter only. An ACK already published on Main
        // must survive a delayed return from the dispatcher (H1).
        val waitMs = (remaining() + 999_999L) / 1_000_000L
        if (withTimeoutOrNull(waitMs) { SearchPublication.awaitWriters() } != true) return false
        return once() == Outcome.ACCEPTED
    }

    suspend fun offer(listener: ChatOrchestratorListener, speech: Boolean, message: String,
                      unchanged: () -> Boolean): Outcome = withContext(Dispatchers.Main.immediate) {
        val job = coroutineContext[Job]
        if (!listener.readyForResult() || !current() || speech in channels) return@withContext Outcome.STOP
        // No new arm after a take, a cancelled/uncertain offer or a nested
        // callback. Only an explicitly untaken conflict can be retried.
        val state = receipt(speech)
        if (state != Receipt.NOT_OFFERED && state != Receipt.CONFLICT) return@withContext Outcome.STOP
        val used = arms[speech] ?: 0
        if (used >= 2) return@withContext Outcome.STOP
        arms[speech] = used + 1
        val permit = authority?.arm() ?: return@withContext Outcome.STOP
        val recipient = Thread.currentThread()
        receipts[speech] = Receipt.OFFERED
        var open = true
        var outcome = Outcome.STOP
        try {
            val acknowledged = listener.onSearchReady(speech) {
                if (Thread.currentThread() !== recipient || !open) return@onSearchReady null
                open = false
                if (job?.isActive != true || !listener.readyForResult() || !current()) return@onSearchReady null
                if (!unchanged()) {
                    outcome = invalidated()
                    return@onSearchReady null
                }
                // A take is irreversible, even if the listener throws, returns
                // a negative ACK or loses its coroutine immediately afterwards.
                if (!current() || !permit.take() || !current() || !channels.add(speech)) return@onSearchReady null
                receipts[speech] = Receipt.TAKEN
                outcome = Outcome.ACCEPTED
                message
            }
            // Publish independently of withContext's cancellable return.
            val audio = speech && listener.confirmsAudioQueue()
            receipts[speech] = when {
                outcome == Outcome.CONFLICT && !acknowledged -> Receipt.CONFLICT
                outcome != Outcome.ACCEPTED -> Receipt.CANCELLED
                audio && !acknowledged && listener.audioUncertain() -> Receipt.AMBIGUOUS
                audio -> if (acknowledged) Receipt.ENQUEUED else Receipt.REJECTED
                acknowledged -> Receipt.ACCEPTED
                else -> Receipt.AMBIGUOUS
            }
            when {
                acknowledged && outcome == Outcome.ACCEPTED -> Outcome.ACCEPTED
                !acknowledged && outcome == Outcome.CONFLICT -> Outcome.CONFLICT
                else -> Outcome.STOP
            }
        } finally {
            open = false
            if (receipts[speech] == Receipt.TAKEN) receipts[speech] = Receipt.AMBIGUOUS
            if (receipts[speech] == Receipt.OFFERED) receipts[speech] = Receipt.CANCELLED
            permit.close()
        }
    }
}
