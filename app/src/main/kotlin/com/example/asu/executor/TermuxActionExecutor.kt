package com.example.asu.executor

import android.content.Context
import com.example.asu.core.AsuMode
import com.example.asu.termux.TermuxBridge
import com.example.asu.core.TermuxJobDispatchResult
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.termux.TermuxStatus
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Owns Termux command/script dispatch and the mapping of persistent job states into ActionResult.
 *
 * ModeGate, package policy, and the process-wide execution lock remain supplied by ActionExecutor,
 * so moving this transport boundary does not create a second permission or concurrency policy.
 */
internal class TermuxActionExecutor(
    private val modeProvider: (Context) -> AsuMode,
    private val oneShotExecutionProvider: () -> Boolean,
    private val modeGateResult: (Context, String, String) -> ActionResult?,
    private val verifyPolicy: (String, String, String, Context, String, String, String) -> ActionResult?,
    private val executionLock: ReentrantLock,
    private val createAndDispatchJob: (
        Context,
        String,
        String,
        String,
        Long?,
        ((TermuxJobDispatchResult) -> Unit)?
    ) -> TermuxJobDispatchResult = { context, command, taskId, stepId, timeoutOverrideMs, onResult ->
        TermuxJobDispatcherRegistry.dispatcher?.createAndDispatchJob(
            context,
            command,
            taskId,
            stepId,
            timeoutOverrideMs,
            onResult
        ) ?: TermuxJobDispatchResult(
            status = TermuxStatus.DISPATCH_FAILED.name,
            summary = "Jalur dispatch Termux belum diinisialisasi oleh aplikasi."
        )
    }
) {
    fun executeRunTermux(
        context: Context,
        command: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = execute(
        context = context,
        command = command,
        details = details,
        taskId = taskId,
        stepId = stepId,
        onAsyncResult = onAsyncResult,
        modeGateAction = ToolRegistry.RUN_TERMUX,
        initialModeGateTarget = command,
        lockedModeGateTarget = command,
        policyAction = "runTermux",
        resultTarget = command,
        lockFailure = ActionResult(
            ActionStatus.FAILED,
            "Aksi Termux dibatalkan: Antrean eksekusi sibuk (timeout lock).",
            action = "runTermux",
            target = command,
            packageName = "com.termux"
        ),
        initialStatus = ::commandInitialStatus
    )

    fun executeRunTermuxScript(
        context: Context,
        script: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = execute(
        context = context,
        command = script,
        details = details,
        taskId = taskId,
        stepId = stepId,
        onAsyncResult = onAsyncResult,
        modeGateAction = ToolRegistry.RUN_TERMUX_SCRIPT,
        initialModeGateTarget = script,
        lockedModeGateTarget = "Script",
        policyAction = "runTermuxScript",
        resultTarget = "Script",
        lockFailure = ActionResult(
            ActionStatus.FAILED,
            "Antrean eksekusi sibuk.",
            action = "runTermuxScript",
            target = script
        ),
        initialStatus = ::scriptInitialStatus
    )

    private fun execute(
        context: Context,
        command: String,
        details: String,
        taskId: String,
        stepId: String,
        onAsyncResult: ((ActionResult) -> Unit)?,
        modeGateAction: String,
        initialModeGateTarget: String,
        lockedModeGateTarget: String,
        policyAction: String,
        resultTarget: String,
        lockFailure: ActionResult,
        initialStatus: (String) -> ActionStatus
    ): ActionResult {
        modeGateResult(context, modeGateAction, initialModeGateTarget)?.let { return it }

        val acquired = try {
            executionLock.tryLock(5, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }
        if (!acquired) {
            if (policyAction == "runTermux") {
                com.example.asu.core.DiagnosticLog.w("ActionExecutor", "Aksi Termux dibatalkan: Antrean eksekusi sibuk (timeout lock).")
            }
            return lockFailure
        }

        try {
            modeGateResult(context, modeGateAction, lockedModeGateTarget)?.let { return it }
            val policyViolation = verifyPolicy(
                policyAction,
                command,
                "com.termux",
                context,
                details,
                taskId,
                stepId
            )
            if (policyViolation != null) return policyViolation

            val currentMode = try {
                modeProvider(context)
            } catch (_: Exception) {
                AsuMode.OFF
            }
            val timeoutOverrideMs = if (
                currentMode == AsuMode.MONITOR || oneShotExecutionProvider()
            ) TermuxBridge.TIMEOUT_MS else null

            val jobEntity = createAndDispatchJob(
                context,
                command,
                taskId,
                stepId,
                timeoutOverrideMs
            ) { updatedJob ->
                onAsyncResult?.invoke(
                    ActionResult(
                        status = callbackStatus(updatedJob.status),
                        message = updatedJob.summary,
                        action = policyAction,
                        target = resultTarget,
                        packageName = "com.termux",
                        exitCode = updatedJob.exitCode,
                        stdout = updatedJob.stdout,
                        stderr = updatedJob.stderr
                    )
                )
            }

            return ActionResult(
                status = initialStatus(jobEntity.status),
                message = jobEntity.summary,
                action = policyAction,
                target = resultTarget,
                packageName = "com.termux",
                exitCode = jobEntity.exitCode,
                stdout = jobEntity.stdout,
                stderr = jobEntity.stderr
            )
        } finally {
            executionLock.unlock()
        }
    }

    private fun callbackStatus(status: String): ActionStatus = when (status) {
        TermuxStatus.SUCCEEDED.name -> ActionStatus.SUCCEEDED
        TermuxStatus.FAILED.name -> ActionStatus.FAILED
        TermuxStatus.TIMED_OUT.name -> ActionStatus.TIMED_OUT
        TermuxStatus.RESULT_UNKNOWN.name, TermuxStatus.CANCELLED.name -> ActionStatus.RESULT_UNKNOWN
        TermuxStatus.REJECTED.name -> ActionStatus.REJECTED
        TermuxStatus.DISPATCH_FAILED.name -> ActionStatus.DISPATCH_FAILED
        else -> ActionStatus.DISPATCHED
    }

    private fun commandInitialStatus(status: String): ActionStatus = when (status) {
        TermuxStatus.DISPATCHED.name -> ActionStatus.DISPATCHED
        TermuxStatus.REJECTED.name -> ActionStatus.REJECTED
        TermuxStatus.DISPATCH_FAILED.name -> ActionStatus.DISPATCH_FAILED
        TermuxStatus.SUCCEEDED.name -> ActionStatus.SUCCEEDED
        TermuxStatus.FAILED.name -> ActionStatus.FAILED
        TermuxStatus.TIMED_OUT.name -> ActionStatus.TIMED_OUT
        else -> ActionStatus.RESULT_UNKNOWN
    }

    private fun scriptInitialStatus(status: String): ActionStatus = when (status) {
        TermuxStatus.DISPATCHED.name,
        TermuxStatus.QUEUED.name,
        TermuxStatus.RUNNING.name -> ActionStatus.DISPATCHED
        TermuxStatus.REJECTED.name -> ActionStatus.REJECTED
        TermuxStatus.CANCELLED.name -> ActionStatus.RESULT_UNKNOWN
        TermuxStatus.DISPATCH_FAILED.name -> ActionStatus.DISPATCH_FAILED
        TermuxStatus.SUCCEEDED.name -> ActionStatus.SUCCEEDED
        TermuxStatus.FAILED.name -> ActionStatus.FAILED
        TermuxStatus.TIMED_OUT.name -> ActionStatus.TIMED_OUT
        else -> ActionStatus.RESULT_UNKNOWN
    }
}
