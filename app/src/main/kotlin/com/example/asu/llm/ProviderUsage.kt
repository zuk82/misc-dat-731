package com.example.asu.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** One logical request. Counts provider API invocations, not TCP retransmits.
 * The stream contract provides no billing or token metadata. Never infer either. */
data class ProviderUsage(
    val logicalRequests: Int = 1,
    val attempts: Int = 0,
    val succeeded: Int = 0,
    val failed: Int = 0,
    val cancelled: Int = 0,
    val elapsedMillis: Long = 0,
    val tokens: Long? = null,
    val costUsd: Double? = null
) {
    val fallbacks get() = (attempts - 1).coerceAtLeast(0)
}

class ProviderMeter(val operation: ModelOperation = ModelOperation()) {
    @Volatile var usage = ProviderUsage()
        private set

    internal fun measure(call: () -> Flow<String>): Flow<String> = flow {
        val start = System.nanoTime()
        update { copy(attempts = attempts + 1) }
        var outcome = Outcome.FAILED
        var received = false
        try {
            call().collect {
                if (it.isNotBlank()) received = true
                emit(it)
            }
            if (!received) throw LlmException("Respons provider kosong.")
            outcome = Outcome.SUCCESS
        } catch (cancelled: CancellationException) {
            outcome = Outcome.CANCELLED
            throw cancelled
        } finally {
            update {
                copy(succeeded = succeeded + if (outcome == Outcome.SUCCESS) 1 else 0,
                    failed = failed + if (outcome == Outcome.FAILED) 1 else 0,
                    cancelled = this.cancelled + if (outcome == Outcome.CANCELLED) 1 else 0,
                    elapsedMillis = elapsedMillis + (System.nanoTime() - start) / 1_000_000L)
            }
        }
    }

    private enum class Outcome { FAILED, SUCCESS, CANCELLED }
    @Synchronized private fun update(change: ProviderUsage.() -> ProviderUsage) {
        usage = usage.change()
    }
}
