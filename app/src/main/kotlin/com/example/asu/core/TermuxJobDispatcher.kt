package com.example.asu.core

import android.content.Context

/** Minimal immutable result contract shared between the Termux executor and data adapter. */
data class TermuxJobDispatchResult(
    val status: String,
    val summary: String,
    val exitCode: Int? = null,
    val stdout: String = "",
    val stderr: String = ""
)

/** Outbound port for durable Termux job creation/dispatch. Implemented by the data layer. */
fun interface TermuxJobDispatcher {
    fun createAndDispatchJob(
        context: Context,
        command: String,
        taskId: String,
        stepId: String,
        timeoutOverrideMs: Long?,
        onResult: ((TermuxJobDispatchResult) -> Unit)?
    ): TermuxJobDispatchResult
}

/** The application composition root installs the data-layer adapter during process startup. */
object TermuxJobDispatcherRegistry {
    @Volatile
    var dispatcher: TermuxJobDispatcher? = null
}
