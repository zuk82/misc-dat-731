package com.example.asu.data

import android.content.Context
import com.example.asu.core.TermuxJobDispatchResult
import com.example.asu.core.TermuxJobDispatcher
import com.example.asu.termux.TermuxJobEntity

/** Bridges the Room-backed job manager into the core dispatch port. */
object TermuxJobManagerAdapter : TermuxJobDispatcher {
    override fun createAndDispatchJob(
        context: Context,
        command: String,
        taskId: String,
        stepId: String,
        timeoutOverrideMs: Long?,
        onResult: ((TermuxJobDispatchResult) -> Unit)?
    ): TermuxJobDispatchResult {
        val job = TermuxJobManager.createAndDispatchJobWithTimeout(
            context = context,
            command = command,
            taskId = taskId,
            stepId = stepId,
            timeoutOverrideMs = timeoutOverrideMs
        ) { updated ->
            onResult?.invoke(updated.toDispatchResult())
        }
        return job.toDispatchResult()
    }

    private fun TermuxJobEntity.toDispatchResult() = TermuxJobDispatchResult(
        status = status,
        summary = summary,
        exitCode = exitCode,
        stdout = stdout,
        stderr = stderr
    )
}
