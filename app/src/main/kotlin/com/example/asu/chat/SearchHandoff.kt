package com.example.asu.chat

import com.example.asu.core.SearchPublication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** One instance per claimed version. Chat, voice and history share the same
 * clock. Only an explicitly untaken conflict can enter the second attempt. */
internal class SearchHandoff(
    private val clock: () -> Long = System::nanoTime,
    private val sources: Set<String> = emptySet(),
    private val unexpired: () -> Boolean
) {
    private companion object {
        const val LIMIT = 1_500_000_000L
        const val UNSET = Long.MAX_VALUE
    }
    enum class Outcome { ACCEPTED, CONFLICT, STOP }
    private val original = SearchPublication.originalAuthority()
    private val confirmed = SearchPublication.originalFinality()
    private val first = AtomicLong(UNSET)
    private val channels = mutableSetOf<Boolean>()
    private val arms = mutableMapOf<Boolean,Int>()

    private fun remaining(): Long {
        val start = first.get()
        if (start == UNSET) return LIMIT
        val delta = clock() - start
        return if (delta in 0 until LIMIT) LIMIT - delta else 0L
    }

    fun current() = original() && confirmed() && unexpired() && remaining() > 0

    fun invalidated(): Outcome {
        // Publish before returning to the listener, even when its ACK or the
        // dispatcher is delayed. Never move the start forward on another channel.
        val now = clock()
        if (now == UNSET) return Outcome.STOP
        while (true) {
            val prior = first.get()
            if (prior != UNSET && now < prior) return Outcome.STOP
            if (prior <= now || first.compareAndSet(prior,now)) break
        }
        return if (current()) Outcome.CONFLICT else Outcome.STOP
    }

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
        val used = arms[speech] ?: 0
        if (used >= 2) return@withContext Outcome.STOP
        arms[speech] = used + 1
        val recipient = Thread.currentThread()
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
                if (!current() || !channels.add(speech)) return@onSearchReady null
                outcome = Outcome.ACCEPTED
                message
            }
            when {
                acknowledged && outcome == Outcome.ACCEPTED -> Outcome.ACCEPTED
                !acknowledged && outcome == Outcome.CONFLICT -> Outcome.CONFLICT
                else -> Outcome.STOP
            }
        } finally {
            open = false
        }
    }
}
