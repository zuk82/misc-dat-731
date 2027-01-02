package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.awareness.DeviceObservation
import com.example.asu.ExecutionControl
import com.example.asu.policy.AuthorizationGeneration
import kotlinx.coroutines.CancellationException

/**
 * Per-Chat, bounded routing hints for equivalent read-only probes. Never hand
 * this class a dispatch, a mutation or a retry of an uncertain effect.
 * Only method IDs, scope and monotonic time survive a request, never results.
 */
internal class ReadStrategy(private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    enum class Goal { BATTERY, STORAGE, WIFI_HANDLER }
    // Relative local lookup cost. No provider or paid method is eligible.
    enum class Method(val goal: Goal, val cost: Int) {
        PROPERTY(Goal.BATTERY, 1), BROADCAST(Goal.BATTERY, 2),
        STAT(Goal.STORAGE, 1), FILE(Goal.STORAGE, 2),
        PANEL(Goal.WIFI_HANDLER, 1), SETTINGS(Goal.WIFI_HANDLER, 2)
    }
    enum class Status { VERIFIED, INVALID, UNAVAILABLE, DENIED, TEMPORARY, FAILED }
    data class Sample<T : Any>(val status: Status, val value: T? = null) {
        init { require((status == Status.VERIFIED) == (value != null)) }

        companion object {
            /** Device validation belongs to awareness. Method selection only consumes its verdict. */
            fun <T : Any> from(fact: DeviceObservation<T>): Sample<DeviceObservation<T>> =
                when (fact.status) {
                    DeviceObservation.Status.VERIFIED -> Sample(Status.VERIFIED,fact)
                    DeviceObservation.Status.INVALID -> Sample(Status.INVALID)
                    DeviceObservation.Status.UNAVAILABLE -> Sample(Status.UNAVAILABLE)
                    DeviceObservation.Status.TEMPORARY -> Sample(Status.TEMPORARY)
                    DeviceObservation.Status.FAILED -> Sample(Status.FAILED)
                }
        }
    }
    private data class Scope(val ticket: ExecutionControl.Ticket, val generation: Long, val epoch: String?)
    private data class Hint(val method: Method, val since: Long)
    var epoch: String? = null
    var select: (() -> Method?)? = null
    var preferred: Method? = null
    val attempts = mutableListOf<Pair<Method,Status>>()
    private var scope: Scope? = null
    private val successes = mutableMapOf<Goal, Hint>()
    private val failures = mutableMapOf<Method, Long>()

    // Countdown serializes turns. Only one node per family can be in the
    // parallel path, and MEDIA_LEVEL does not use strategy state.
    fun <T : Any> read(goal: Goal, ticket: ExecutionControl.Ticket, current: () -> Boolean,
                       eligible: Set<Method>, observe: (Method, Status) -> Unit = { _, _ -> },
                       probe: (Method) -> Sample<T>): T? {
        attempts.clear()
        val owner = Scope(ticket, AuthorizationGeneration.snapshot(),epoch)
        fun authorized() = ticket.owner != null && current() && owner.generation == AuthorizationGeneration.snapshot()
        if (!authorized()) return null
        if (scope != owner) {
            successes.clear()
            failures.clear()
            scope = owner
        }
        val time = now()
        // A successful fallback never extends the primary's cool-down.
        val preferred = successes[goal]?.takeIf { time - it.since in 0L until 60_000L }?.method
        val methods = eligible.filter { it.goal == goal }.sortedBy { it.cost }
        val external = (select?.invoke() ?: this.preferred)?.takeIf { it in methods }
        val ordered = if (external != null) methods.sortedBy { it != external }
        else if (preferred != null && preferred in methods && methods.any { method ->
            failures[method]?.let { time - it in 0L until 60_000L } == true && method.cost < preferred.cost
        }) methods.sortedBy { it != preferred } else methods
        for (method in ordered.take(2)) {
            if (now()-time !in 0L until 2000) return null
            if (!authorized()) return null
            val result = try {
                probe(method)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                Sample<T>(Status.DENIED)
            } catch (_: UnsupportedOperationException) {
                Sample<T>(Status.UNAVAILABLE)
            } catch (_: RuntimeException) {
                Sample<T>(Status.FAILED)
            }
            if (!authorized()) return null
            attempts.add(method to result.status)
            observe(method, result.status)
            if (result.status==Status.DENIED) return null
            if (result.value != null) {
                failures.remove(method)
                successes[goal] = Hint(method, time)
                return result.value
            }
            if (successes[goal]?.method == method) successes.remove(goal)
            failures[method] = time
        }
        return null
    }
}
