package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ReadPathActionExecutorTest {
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun readFileBuildsPagedDdCommandAndPreservesPlannerCorrelation() {
        var dispatched: List<String> = emptyList()
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, _, _ -> null },
            dispatchTermux = { _, command, details, taskId, stepId, _ ->
                dispatched = listOf(command, details, taskId, stepId)
                ActionResult(ActionStatus.DISPATCHED, "queued")
            }
        )

        val result = executor.executeReadPath(
            ToolRegistry.READ_FILE,
            "~/blueprint/arsitektur utama.md",
            context,
            details = "page=3",
            taskId = "task-read-7",
            stepId = "step-read-2"
        )

        assertEquals(
            listOf(
                "dd if=/data/data/com.termux/files/home/blueprint/arsitektur%20utama.md bs=32768 skip=2 count=1 status=none",
                "",
                "task-read-7",
                "step-read-2"
            ),
            dispatched
        )
        assertEquals(ActionStatus.DISPATCHED, result.status)
    }

    @Test
    fun listDirectoryBuildsReadOnlyLsCommandWithExpandedHomeAndEncodedSpaces() {
        var dispatchedCommand = ""
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, _, _ -> null },
            dispatchTermux = { _, command, _, _, _, _ ->
                dispatchedCommand = command
                ActionResult(ActionStatus.DISPATCHED, "queued")
            }
        )

        val result = executor.executeReadPath(
            ToolRegistry.LIST_DIR,
            "~/Blueprint Sistem",
            context
        )

        assertEquals(
            "ls -laR /data/data/com.termux/files/home/Blueprint%20Sistem",
            dispatchedCommand
        )
        assertEquals(ActionStatus.DISPATCHED, result.status)
    }

    @Test
    fun invalidSensitivePathIsRejectedBeforeTermuxDispatch() {
        var dispatchCount = 0
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, _, _ -> null },
            dispatchTermux = { _, _, _, _, _, _ ->
                dispatchCount++
                ActionResult(ActionStatus.DISPATCHED, "unexpected")
            }
        )

        val result = executor.executeReadPath(
            ToolRegistry.READ_FILE,
            "~/.ssh/id_rsa",
            context
        )

        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals(ToolRegistry.READ_FILE, result.action)
        assertEquals("~/.ssh/id_rsa", result.target)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun invalidPageDetailsAreRejectedBeforeDispatch() {
        var dispatchCount = 0
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, _, _ -> null },
            dispatchTermux = { _, _, _, _, _, _ ->
                dispatchCount++
                ActionResult(ActionStatus.DISPATCHED, "unexpected")
            }
        )

        val result = executor.executeReadPath(
            ToolRegistry.READ_FILE,
            "~/blueprint/arsitektur.md",
            context,
            details = "page=99"
        )

        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun modeGateRejectionStopsBeforePathValidationOrDispatch() {
        var gateArgs: List<String> = emptyList()
        var dispatchCount = 0
        val blocked = ActionResult(ActionStatus.NEED_APPROVAL, "session required")
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, action, target ->
                gateArgs = listOf(action, target)
                blocked
            },
            dispatchTermux = { _, _, _, _, _, _ ->
                dispatchCount++
                ActionResult(ActionStatus.DISPATCHED, "unexpected")
            }
        )

        val result = executor.executeReadPath(
            ToolRegistry.READ_FILE,
            "/etc/passwd",
            context
        )

        assertEquals(listOf(ToolRegistry.READ_FILE, "/etc/passwd"), gateArgs)
        assertSame(blocked, result)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun asyncResultCallbackIsForwardedWithoutChangingItsEvidence() {
        val completed = ActionResult(
            ActionStatus.SUCCEEDED,
            "file content received",
            action = "runTermux",
            target = "dd command",
            packageName = "com.termux",
            exitCode = 0
        )
        var callbackResult: ActionResult? = null
        val executor = ReadPathActionExecutor(
            modeGateResult = { _, _, _ -> null },
            dispatchTermux = { _, _, _, _, _, onAsyncResult ->
                onAsyncResult?.invoke(completed)
                ActionResult(ActionStatus.DISPATCHED, "queued")
            }
        )

        executor.executeReadPath(
            ToolRegistry.READ_FILE,
            "~/blueprint/arsitektur.md",
            context,
            onAsyncResult = { callbackResult = it }
        )

        assertSame(completed, callbackResult)
    }
}
