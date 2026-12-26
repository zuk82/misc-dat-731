package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry

/** Retry terbatas untuk kegagalan sementara yang aman diulang. */
internal object SmartRetryPolicy {
    const val MAX_RETRIES = 2
    private const val BASE_DELAY_MS = 350L
    private const val MAX_DELAY_MS = 1_200L

    fun shouldRetry(step: PlanStep, result: ActionResult): Boolean {
        val definition = ToolRegistry.find(step.action) ?: return false
        // Metadata registry adalah syarat wajib, bukan izin untuk memperluas retry:
        // hanya openApp yang memiliki bukti kegagalan lock sementara yang aman diulang.
        if (definition.retrySafety != ToolRegistry.RetrySafety.IDEMPOTENT) return false
        if (step.action != ToolRegistry.OPEN_APP) return false
        if (result.status != ActionStatus.FAILED) return false

        val allowedRetries = step.maxRetries.coerceIn(0, MAX_RETRIES)
        if (step.retryCount >= allowedRetries) return false

        // Hanya lock timeout yang diketahui bersifat sementara. Jangan retry error target/policy.
        return result.message.contains(
            "Antrean eksekusi sibuk (timeout lock)",
            ignoreCase = true
        )
    }

    fun delayBeforeRetry(retryNumber: Int): Long {
        val exponent = (retryNumber - 1).coerceIn(0, 2)
        return (BASE_DELAY_MS * (1L shl exponent)).coerceAtMost(MAX_DELAY_MS)
    }
}
