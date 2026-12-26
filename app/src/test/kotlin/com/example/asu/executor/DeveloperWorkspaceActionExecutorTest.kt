package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.monitor.AsuMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperWorkspaceActionExecutorTest {
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun rejectsAllDeveloperActionsWhenModeIsOffWithoutDispatch() {
        var dispatchCount = 0
        val executor = DeveloperWorkspaceActionExecutor(
            modeProvider = { AsuMode.OFF },
            dispatchScript = { _, _, _, _, _, _ ->
                dispatchCount++
                ActionResult(ActionStatus.DISPATCHED, "queued")
            }
        )

        assertEquals(ActionStatus.REJECTED, executor.executeWrite(
            "~/projects/demo/src/Main.kt", "content", context
        ).status)
        assertEquals(ActionStatus.REJECTED, executor.executeGit(
            "~/projects/demo", "status", context
        ).status)
        assertEquals(ActionStatus.REJECTED, executor.executeTests(
            "~/projects/demo", "confirm: gradle test", context
        ).status)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun gitMutationsAndTestExecutionRequireExplicitConfirmation() {
        var dispatchCount = 0
        val executor = DeveloperWorkspaceActionExecutor(
            modeProvider = { AsuMode.ON },
            dispatchScript = { _, _, _, _, _, _ ->
                dispatchCount++
                ActionResult(ActionStatus.DISPATCHED, "queued")
            }
        )

        assertEquals(ActionStatus.NEED_APPROVAL, executor.executeGit(
            "~/projects/demo", "commit first", context
        ).status)
        assertEquals(ActionStatus.NEED_APPROVAL, executor.executeGit(
            "~/projects/demo", "push", context
        ).status)
        assertEquals(ActionStatus.NEED_APPROVAL, executor.executeTests(
            "~/projects/demo", "gradle test", context
        ).status)
        assertEquals(0, dispatchCount)
    }

    @Test
    fun writeDispatchAndAsyncCallbackKeepTheDeveloperActionIdentity() {
        var callbackResult: ActionResult? = null
        var dispatchedScript = ""
        val executor = DeveloperWorkspaceActionExecutor(
            modeProvider = { AsuMode.ON },
            dispatchScript = { _, script, _, _, _, callback ->
                dispatchedScript = script
                callback?.invoke(ActionResult(
                    ActionStatus.SUCCEEDED,
                    "done",
                    action = "runTermuxScript",
                    target = "Script"
                ))
                ActionResult(ActionStatus.DISPATCHED, "queued", action = "runTermuxScript")
            }
        )

        val result = executor.executeWrite(
            "~/projects/demo/src/Main.kt",
            "fun main() = println(\"safe payload\")",
            context,
            onAsyncResult = { callbackResult = it }
        )

        assertEquals(ActionStatus.DISPATCHED, result.status)
        assertEquals(ToolRegistry.WRITE_FILE, result.action)
        assertTrue(dispatchedScript.startsWith("python3 -c "))
        assertEquals(ToolRegistry.WRITE_FILE, callbackResult?.action)
        assertEquals("~/projects/demo/src/Main.kt", callbackResult?.target)
    }
}
