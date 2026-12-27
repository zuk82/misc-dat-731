package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.monitor.AsuMode
import com.example.asu.termux.TermuxBridge
import com.example.asu.core.TermuxJobDispatchResult
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.termux.TermuxStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.locks.ReentrantLock

class TermuxActionExecutorTest {
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    @Suppress("UNUSED_PARAMETER")
    private fun job(
        status: String,
        command: String = "echo aSu"
    ) = TermuxJobDispatchResult(
        status = status,
        summary = "Ringkasan job",
        exitCode = if (status == TermuxStatus.SUCCEEDED.name) 0 else null,
        stdout = "output",
        stderr = ""
    )

    private fun executor(
        mode: AsuMode = AsuMode.ON,
        oneShot: Boolean = false,
        lock: ReentrantLock = ReentrantLock(),
        modeGate: (Context, String, String) -> ActionResult? = { _, _, _ -> null },
        policy: (String, String, String, Context, String, String, String) -> ActionResult? = { _, _, _, _, _, _, _ -> null },
        dispatch: (Context, String, String, String, Long?, ((TermuxJobDispatchResult) -> Unit)?) -> TermuxJobDispatchResult
    ) = TermuxActionExecutor(
        modeProvider = { mode },
        oneShotExecutionProvider = { oneShot },
        modeGateResult = modeGate,
        verifyPolicy = policy,
        executionLock = lock,
        createAndDispatchJob = dispatch
    )

    @Test
    fun runTermuxPreservesDoubleModeGatePolicyAndDispatchContext() {
        val gates = mutableListOf<Pair<String, String>>()
        var policyArgs: List<String> = emptyList()
        var dispatchArgs: List<String> = emptyList()
        var timeout: Long? = -1L
        val executor = executor(
            modeGate = { _, action, target ->
                gates += action to target
                null
            },
            policy = { action, target, packageName, _, details, taskId, stepId ->
                policyArgs = listOf(action, target, packageName, details, taskId, stepId)
                null
            },
            dispatch = { _, command, taskId, stepId, timeoutMs, _ ->
                dispatchArgs = listOf(command, taskId, stepId)
                timeout = timeoutMs
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        val result = executor.executeRunTermux(
            context, "echo aSu", "details", "task-7", "step-3"
        )

        assertEquals(
            listOf(
                ToolRegistry.RUN_TERMUX to "echo aSu",
                ToolRegistry.RUN_TERMUX to "echo aSu"
            ),
            gates
        )
        assertEquals(
            listOf("runTermux", "echo aSu", "com.termux", "details", "task-7", "step-3"),
            policyArgs
        )
        assertEquals(listOf("echo aSu", "task-7", "step-3"), dispatchArgs)
        assertNull(timeout)
        assertEquals(ActionStatus.DISPATCHED, result.status)
        assertEquals("runTermux", result.action)
        assertEquals("echo aSu", result.target)
        assertEquals("com.termux", result.packageName)
    }

    @Test
    fun scriptPreservesItsModeGateTargetsAndQueuedStatusSemantics() {
        val gates = mutableListOf<String>()
        var dispatchedCommand = ""
        val executor = executor(
            modeGate = { _, _, target ->
                gates += target
                null
            },
            dispatch = { _, command, _, _, _, _ ->
                dispatchedCommand = command
                job(TermuxStatus.QUEUED.name, command)
            }
        )

        val result = executor.executeRunTermuxScript(
            context, "python3 -c pass", "script details", "task-script", "step-script"
        )

        assertEquals(listOf("python3 -c pass", "Script"), gates)
        assertEquals("python3 -c pass", dispatchedCommand)
        assertEquals(ActionStatus.DISPATCHED, result.status)
        assertEquals("runTermuxScript", result.action)
        assertEquals("Script", result.target)
    }

    @Test
    fun monitoringCancellationAndUnconfirmedDispatchLeaveOutcomeUnknown() {
        val scriptExecutor = executor(
            dispatch = { _, command, _, _, _, _ ->
                job(TermuxStatus.CANCELLED.name, command)
            }
        )
        val commandExecutor = executor(
            dispatch = { _, command, _, _, _, _ ->
                job(TermuxStatus.QUEUED.name, command)
            }
        )

        assertEquals(
            ActionStatus.RESULT_UNKNOWN,
            scriptExecutor.executeRunTermuxScript(context, "echo script").status
        )
        assertEquals(
            ActionStatus.RESULT_UNKNOWN,
            commandExecutor.executeRunTermux(context, "echo command").status
        )
    }

    @Test
    fun policyRejectionPreventsTermuxDispatch() {
        var dispatchCount = 0
        var gateCount = 0
        val blocked = ActionResult(
            ActionStatus.NEED_APPROVAL,
            "approval required",
            action = "runTermux"
        )
        val executor = executor(
            modeGate = { _, _, _ ->
                gateCount++
                null
            },
            policy = { _, _, _, _, _, _, _ -> blocked },
            dispatch = { _, command, _, _, _, _ ->
                dispatchCount++
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        val result = executor.executeRunTermux(context, "dangerous-command")

        assertEquals(2, gateCount)
        assertEquals(ActionStatus.NEED_APPROVAL, result.status)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun firstModeGateRejectionStopsBeforeLockPolicyAndDispatch() {
        var gateCount = 0
        var policyCount = 0
        var dispatchCount = 0
        val blocked = ActionResult(ActionStatus.NEED_APPROVAL, "session required")
        val executor = executor(
            modeGate = { _, _, _ ->
                gateCount++
                blocked
            },
            policy = { _, _, _, _, _, _, _ ->
                policyCount++
                null
            },
            dispatch = { _, command, _, _, _, _ ->
                dispatchCount++
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        val result = executor.executeRunTermux(context, "echo blocked")

        assertEquals(1, gateCount)
        assertEquals(0, policyCount)
        assertEquals(0, dispatchCount)
        assertEquals(ActionStatus.NEED_APPROVAL, result.status)
        assertEquals("session required", result.message)
    }

    @Test
    fun secondModeGateRejectionReleasesTheSharedLockWithoutDispatch() {
        var gateCount = 0
        var policyCount = 0
        var dispatchCount = 0
        val lock = ReentrantLock()
        val blocked = ActionResult(ActionStatus.REJECTED, "mode changed")
        val executor = executor(
            lock = lock,
            modeGate = { _, _, _ ->
                gateCount++
                if (gateCount == 2) blocked else null
            },
            policy = { _, _, _, _, _, _, _ ->
                policyCount++
                null
            },
            dispatch = { _, command, _, _, _, _ ->
                dispatchCount++
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        val result = executor.executeRunTermux(context, "echo mode changed")

        assertEquals(2, gateCount)
        assertEquals(0, policyCount)
        assertEquals(0, dispatchCount)
        assertEquals(ActionStatus.REJECTED, result.status)
        assertFalse(lock.isLocked)
    }

    @Test
    fun monitorAndOneShotExecutionsKeepTheTermuxTimeoutOverride() {
        val observedTimeouts = mutableListOf<Long?>()
        val monitorExecutor = executor(
            mode = AsuMode.MONITOR,
            dispatch = { _, command, _, _, timeout, _ ->
                observedTimeouts += timeout
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )
        val oneShotExecutor = executor(
            mode = AsuMode.ON,
            oneShot = true,
            dispatch = { _, command, _, _, timeout, _ ->
                observedTimeouts += timeout
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        monitorExecutor.executeRunTermux(context, "echo monitor")
        oneShotExecutor.executeRunTermuxScript(context, "echo one-shot")

        assertEquals(listOf(TermuxBridge.TIMEOUT_MS, TermuxBridge.TIMEOUT_MS), observedTimeouts)
    }

    @Test
    fun asyncCallbackRetainsActionIdentityAndObservedJobResult() {
        var callbackResult: ActionResult? = null
        val executor = executor(
            dispatch = { _, command, _, _, _, onResult ->
                onResult?.invoke(job(TermuxStatus.SUCCEEDED.name, command))
                job(TermuxStatus.DISPATCHED.name, command)
            }
        )

        val initial = executor.executeRunTermuxScript(
            context, "echo callback", onAsyncResult = { callbackResult = it }
        )

        assertEquals(ActionStatus.DISPATCHED, initial.status)
        assertEquals(ActionStatus.SUCCEEDED, callbackResult?.status)
        assertEquals("runTermuxScript", callbackResult?.action)
        assertEquals("Script", callbackResult?.target)
        assertEquals("Ringkasan job", callbackResult?.message)
        assertEquals(0, callbackResult?.exitCode)
        assertEquals("output", callbackResult?.stdout)
    }

    @Test
    fun missingDataAdapterFailsClosedInsteadOfCrashingOrDispatching() {
        val previous = TermuxJobDispatcherRegistry.dispatcher
        try {
            TermuxJobDispatcherRegistry.dispatcher = null
            val executor = TermuxActionExecutor(
                modeProvider = { AsuMode.ON },
                oneShotExecutionProvider = { false },
                modeGateResult = { _, _, _ -> null },
                verifyPolicy = { _, _, _, _, _, _, _ -> null },
                executionLock = ReentrantLock()
            )

            val result = executor.executeRunTermux(context, "echo no-adapter")

            assertEquals(ActionStatus.DISPATCH_FAILED, result.status)
            assertTrue(result.message.contains("belum diinisialisasi"))
        } finally {
            TermuxJobDispatcherRegistry.dispatcher = previous
        }
    }

    @Test
    fun globalExecutionLockIsAlwaysReleasedWhenDispatchThrows() {
        val lock = ReentrantLock()
        val executor = executor(
            lock = lock,
            dispatch = { _, _, _, _, _, _ -> throw IllegalStateException("dispatch failed") }
        )

        try {
            executor.executeRunTermux(context, "echo failure")
            throw AssertionError("Expected dispatch failure")
        } catch (expected: IllegalStateException) {
            assertEquals("dispatch failed", expected.message)
        }

        assertFalse(lock.isLocked)
    }
}
