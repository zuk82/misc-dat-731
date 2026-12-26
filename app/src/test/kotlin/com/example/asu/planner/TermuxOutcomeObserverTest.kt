package com.example.asu.planner

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.core.TermuxProbeSnapshot
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the interpretation of the delete probe itself. A non-zero exit is never
 * absence unless the parent directory is positively accessible; errors and
 * malformed output return null (fail closed).
 */
class TermuxOutcomeObserverTest {
    private val context: Context = object : ContextWrapper(null) {}
    private val target = "/storage/emulated/0/big.bin"
    private val parent = "/storage/emulated/0"
    private val plan = TermuxOutcomeObservationPolicy.planFor(
        "Hapus file besar",
        PlanStep(
            "termux", "Hapus file besar", ToolRegistry.RUN_TERMUX,
            "rm $target", verifyText = "big.bin terhapus"
        )
    )!!

    private class FakeRunner(private val handler: (String) -> ActionResult?) : TermuxProbeRunner {
        val calls = mutableListOf<String>()
        override suspend fun run(
            context: Context,
            command: String,
            taskId: String,
            probeStepId: String
        ): ActionResult? = handler(command).also { calls += command }
    }

    private fun result(
        status: ActionStatus,
        exitCode: Int?,
        stdout: String = "",
        stderr: String = ""
    ) = ActionResult(
        status = status,
        message = "probe",
        action = ToolRegistry.RUN_TERMUX,
        target = "",
        exitCode = exitCode,
        stdout = stdout,
        stderr = stderr
    )

    private fun observe(handler: (String) -> ActionResult?): Pair<TermuxProbeSnapshot?, List<String>> {
        val runner = FakeRunner(handler)
        val snapshot = runBlocking {
            TermuxOutcomeObserver(runner).capture(context, plan, "task", "step", "before")
        }
        return snapshot to runner.calls
    }

    @Test
    fun accessibleExistingTargetIsPresent() {
        val (snapshot, calls) = observe { result(ActionStatus.SUCCEEDED, 0) }
        assertNotNull(snapshot)
        assertEquals(true, snapshot!!.exists)
        assertEquals(0, snapshot.exitCode)
        assertEquals(listOf("test -e $target"), calls)
    }

    @Test
    fun absentTargetIsAcceptedOnlyAfterAccessibleParentGuard() {
        val (snapshot, calls) = observe { command ->
            when (command) {
                "test -e $target" -> result(ActionStatus.FAILED, 1)
                "test -d $parent" -> result(ActionStatus.SUCCEEDED, 0)
                "test -x $parent" -> result(ActionStatus.SUCCEEDED, 0)
                else -> null
            }
        }
        assertNotNull(snapshot)
        assertEquals(false, snapshot!!.exists)
        assertEquals(1, snapshot.exitCode)
        assertEquals(listOf("test -e $target", "test -d $parent", "test -x $parent"), calls)
    }

    @Test
    fun permissionErrorFailsClosed() {
        val (snapshot, calls) = observe {
            result(ActionStatus.FAILED, 1, stderr = "Permission denied")
        }
        assertNull(snapshot)
        assertEquals(listOf("test -e $target"), calls)
    }

    @Test
    fun missingParentFailsClosedInsteadOfLookingAbsent() {
        val (snapshot, _) = observe { command ->
            when (command) {
                "test -e $target" -> result(ActionStatus.FAILED, 1)
                "test -d $parent" -> result(ActionStatus.FAILED, 1)
                else -> null
            }
        }
        assertNull(snapshot)
    }

    @Test
    fun unsearchableParentFailsClosed() {
        val (snapshot, calls) = observe { command ->
            when (command) {
                "test -e $target" -> result(ActionStatus.FAILED, 1)
                "test -d $parent" -> result(ActionStatus.SUCCEEDED, 0)
                "test -x $parent" -> result(ActionStatus.FAILED, 1)
                else -> null
            }
        }
        assertNull(snapshot)
        assertEquals(listOf("test -e $target", "test -d $parent", "test -x $parent"), calls)
    }

    @Test
    fun unavailableProbeCommandFailsClosed() {
        val (snapshot, _) = observe {
            result(ActionStatus.FAILED, 127, stderr = "test: not found")
        }
        assertNull(snapshot)
    }

    @Test
    fun timedOutProbeFailsClosed() {
        val (snapshot, _) = observe { result(ActionStatus.TIMED_OUT, null) }
        assertNull(snapshot)
    }

    @Test
    fun malformedProbeOutputFailsClosed() {
        val (snapshot, _) = observe { result(ActionStatus.SUCCEEDED, 0, stdout = "garbage") }
        assertNull(snapshot)
    }

    @Test
    fun malformedAbsenceOutputFailsClosed() {
        val (snapshot, _) = observe { command ->
            when (command) {
                "test -e $target" -> result(ActionStatus.FAILED, 1)
                "test -d $parent" -> result(ActionStatus.SUCCEEDED, 0, stdout = "not-a-directory")
                else -> null
            }
        }
        assertNull(snapshot)
    }

    @Test
    fun ambiguousGuardFailureFailsClosed() {
        val (snapshot, _) = observe { command ->
            when (command) {
                "test -e $target" -> result(ActionStatus.FAILED, 1)
                "test -d $parent" -> result(ActionStatus.SUCCEEDED, 2)
                else -> null
            }
        }
        assertNull(snapshot)
    }

    @Test
    fun unapprovedProbeCommandIsNeverExecuted() {
        val runner = FakeRunner { result(ActionStatus.SUCCEEDED, 0) }
        val forged = plan.copy(probeCommand = "rm -rf $target")
        val snapshot = runBlocking {
            TermuxOutcomeObserver(runner).capture(context, forged, "task", "step", "before")
        }
        assertNull(snapshot)
        assertTrue(runner.calls.isEmpty())
    }
}
