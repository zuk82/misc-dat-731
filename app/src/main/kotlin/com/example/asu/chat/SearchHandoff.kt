package com.example.asu.chat

import android.util.Log
import com.example.asu.core.SearchPublication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/** One instance per claimed result. Only an explicitly untaken, closed offer
 * or a provably uncommitted history write may request another validation. */
internal class SearchHandoff(private val unexpired: () -> Boolean) {
    enum class Outcome { ACCEPTED, CONFLICT, STOP }
    private val original = SearchPublication.originalAuthority()

    fun current() = original() && unexpired()

    fun invalidated() = if (current()) Outcome.CONFLICT else Outcome.STOP

    suspend fun send(attempt: suspend (unchanged: () -> Boolean) -> Outcome): Boolean {
        suspend fun once(): Outcome {
            coroutineContext.ensureActive()
            val unchanged = SearchPublication.observe()
            return if (current()) attempt(unchanged) else Outcome.STOP
        }
        when (once()) {
            Outcome.ACCEPTED -> return true
            Outcome.STOP -> return false
            Outcome.CONFLICT -> Unit
        }
        val next = withTimeoutOrNull(1_500L) {
            SearchPublication.awaitWriters()
            once()
        }
        if (next == Outcome.CONFLICT || next == null) {
            Log.d("SearchHandoff", "Search delivery unconfirmed after bounded revalidation")
        }
        return next == Outcome.ACCEPTED
    }

    suspend fun offer(listener: ChatOrchestratorListener, speech: Boolean, message: String,
                      unchanged: () -> Boolean): Outcome = withContext(Dispatchers.Main.immediate) {
        val job = coroutineContext[Job]
        val recipient = Thread.currentThread()
        var open = true
        var outcome = Outcome.STOP
        try {
            val acknowledged = listener.onSearchReady(speech) {
                // Only this synchronous recipient may consume it. All mutable
                // state is confined to the calling thread, including closure.
                if (Thread.currentThread() !== recipient || !open) return@onSearchReady null
                open = false
                if (job?.isActive != true || !current()) return@onSearchReady null
                if (!unchanged()) {
                    outcome = invalidated()
                    return@onSearchReady null
                }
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
