package com.example.asu.chat

import com.example.asu.core.SearchPublication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/**
 * Owns at most one follow-up coroutine per logical autonomous chain.
 *
 * A chain may create multiple planner task IDs as it advances, so callers must
 * register it with its stable chainId rather than the current taskId.
 */
internal class StageChainJobRegistry {
    private class ActiveChain {
        val stopRequested = AtomicBoolean(false)
        @Volatile var job: Job? = null
    }

    private val chains = ConcurrentHashMap<String, ActiveChain>()

    /**
     * Reserve a logical chain while its first planner stage is still running.
     * A stop request can now be recorded before the follow-up coroutine exists.
     */
    fun register(chainId: String): Boolean {
        if (chainId.isBlank()) return false
        var registered = false
        chains.compute(chainId) { _, existing ->
            val job = existing?.job
            if (existing == null || (job != null && (job.isCompleted || job.isCancelled))) {
                registered = true
                ActiveChain()
            } else {
                existing
            }
        }
        return registered
    }

    /**
     * Launch against an existing reservation when present, preserving any stop signal
     * received during the initial planner stage.
     */
    fun launch(scope: CoroutineScope, chainId: String, block: suspend () -> Unit): Boolean {
        if (chainId.isBlank()) return false

        var launchedJob: Job? = null
        chains.compute(chainId) { _, existing ->
            val existingJob = existing?.job
            val entry = if (existing == null ||
                (existingJob != null && (existingJob.isCompleted || existingJob.isCancelled))
            ) ActiveChain() else existing

            if (entry.job == null) {
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        block()
                    } finally {
                        chains.remove(chainId, entry)
                    }
                }
                entry.job = job
                launchedJob = job
            }
            entry
        }

        val job = launchedJob ?: return false
        job.start()
        return true
    }

    /** Release an unused reservation; an already-running follow-up is left untouched. */
    fun unregister(chainId: String): Boolean {
        val entry = chains[chainId] ?: return false
        val job = entry.job
        if (job != null && !job.isCompleted && !job.isCancelled) return false
        return chains.remove(chainId, entry)
    }

    /** Request a cooperative stop at the next safe stage boundary; never interrupts an action. */
    fun requestStop(chainId: String): Boolean {
        if (chainId.isBlank()) return false
        var requested = false
        chains.compute(chainId) { _, existing ->
            val entry = existing ?: ActiveChain()
            requested = com.example.asu.policy.OpenClaim.change {
                SearchPublication.changing { entry.stopRequested.compareAndSet(false, true) }
            }
            entry
        }
        return requested
    }

    /**
     * Request a stop only when a chain is already reserved or running.
     * Unlike [requestStop], this never creates a reservation for a stale snapshot.
     */
    fun requestStopIfActive(chainId: String): Boolean {
        if (chainId.isBlank()) return false
        var requested = false
        chains.computeIfPresent(chainId) { _, entry ->
            requested = com.example.asu.policy.OpenClaim.change {
                SearchPublication.changing { entry.stopRequested.compareAndSet(false, true) }
            }
            entry
        }
        return requested
    }

    fun isStopRequested(chainId: String): Boolean =
        chains[chainId]?.stopRequested?.get() == true

    /** Immediate cancellation is reserved for lifecycle teardown, not ordinary new user messages. */
    fun cancel(chainId: String): Boolean {
        val job = chains[chainId]?.job ?: return false
        if (job.isCompleted || job.isCancelled) return false
        com.example.asu.policy.OpenClaim.change { SearchPublication.changing { job.cancel() } }
        return true
    }

    /** Includes an initial-stage reservation before a follow-up job has been launched. */
    fun isActive(chainId: String): Boolean {
        val entry = chains[chainId] ?: return false
        val job = entry.job ?: return true
        return !job.isCompleted && !job.isCancelled
    }
}
