package com.example.asu.chat

import android.content.Intent
import com.example.asu.ExecutionControl
import com.example.asu.ExecutionControl.State
import android.os.Process
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.SettingsPageActivity
import com.example.asu.executor.ToolRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.AttemptRequest
import com.example.asu.policy.AttestationAuthority
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** External driver kills the target while the selected boundary is suspended. */
class SealRestartTest {
    @Test fun durableSeal() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.containsKey("fixture"))
        val fixture = requireNotNull(args.getString("fixture"))
        require(fixture.matches(Regex("[a-z0-9-]+")))
        val writing = args.getString("phase") == "write"
        val point = args.getString("point")
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        if (point == "storage") {
            val id = fixture
            val marker = java.io.File(context.filesDir, fixture)
            if (writing) {
                check(ExecutionControl.state(context) == State.ACTIVE)
                java.io.File(context.filesDir, "$id-prior").writeText(requireNotNull(
                    ExecutionControl.newTaskId(context, "plan_probe")))
                val fault = object : android.content.ContextWrapper(context) {
                    override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences {
                        val prefs = super.getSharedPreferences(name, mode)
                        if (name !in setOf("dispatch_control", "dispatch_recovery")) return prefs
                        return object : android.content.SharedPreferences by prefs {
                            override fun edit(): android.content.SharedPreferences.Editor = error("injected failure")
                        }
                    }
                }
                ExecutionControl.change(fault, State.ACTIVE, State.STOPPED)
                check(!ExecutionControl.allowed(context))
                marker.writeText(Process.myPid().toString())
                delay(90000)
                error("Driver did not stop process")
            }
            check(marker.readText().toInt() != Process.myPid())
            check(ExecutionControl.state(context) == State.STOPPED)
            check(ExecutionControl.newTaskId(context, "plan_probe") == null)
            ExecutionControl.change(context, State.STOPPED, State.ACTIVE)
            check(ExecutionControl.allowed(context))
            check(!ExecutionControl.allowedTask(context, java.io.File(context.filesDir, "$id-prior").readText()))
            return@runBlocking
        }
        // The preceding storage/stop fixture retired all old IDs. Use the
        // current namespace on both sides of the boot, never change policy.
        val id = requireNotNull(ExecutionControl.newTaskId(context, fixture))
        val prefs = UserPrefs(context)
        val scope = requireNotNull(prefs.currentChatHistoryScope())
        val activity = inst.startActivitySync(Intent(context, SettingsPageActivity::class.java)
            .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_RECOVERY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingsPageActivity
        inst.waitForIdleSync()
        val db = AppDatabase.create(context, "restart-$id.db")
        val dao = db.plannerDao()
        val audit = db.stageChainRemediationDao()
        val checkpoints = StageChainCheckpointRepository(dao)
        val marker = java.io.File(context.filesDir, fixture)
        suspend fun pause(at: String) {
            if (writing && at == point) {
                marker.writeText(Process.myPid().toString())
                delay(90_000)
                error("Driver did not stop process")
            }
        }
        val transaction = object : RemediationTransaction {
            override suspend fun <T> run(block: suspend () -> T): T =
                db.withTransaction { block().also { pause("sealed") } }.also { pause("committed") }
        }
        val repo = StageChainRemediationRepository(dao, checkpoints, audit, transaction)
        val raw = """{"taskId":"$id","goal":"fixture"}"""
        val digest = repo.sha256(raw)
        val row = PlannerEntity(taskId = id, userGoal = "fixture", status = PlannerStatus.READY,
            stepsJson = "", stageChainState = checkpoints.encode(ChainState(id, "fixture", false, 1, 0, 0, "")),
            createdAt = 123456789L)
        val ops = setOf("$id-a", "$id-b")
        try {
            if (!writing) assertNotEquals(marker.readText().toInt(), Process.myPid())
            if (writing || point == "bound") {
                assertNull(dao.getTask(id))
                db.withTransaction {
                    assertTrue(ManagedPlan.publish(db, context, row, scope))
                    pause("bound")
                }
                for (op in ops) {
                    assertNotNull(AttestationAuthority.beginAttempt(context, AttemptRequest(
                        operationId = op, taskId = id, stepId = "fixture", action = ToolRegistry.OPEN_APP,
                        target = "fixture", targetPackage = "com.example.fixture")))
                }
                dao.insertOrUpdateTask(row.copy(stageChainState = raw))
            }
            assertEquals(ops, AttestationAuthority.operationIdsForTask(context, id))
            if (!writing) {
                assertEquals(point != "committed", repo.scan(context).recoveryBlocked)
                val expected = when (point) {
                    "intent" -> "INTENT"
                    "between" -> "REVOKING"
                    "sealed" -> "REVOKED"
                    "committed" -> "RESOLVED"
                    else -> null
                }
                assertEquals(expected, audit.all().singleOrNull()?.state)
                if (point == "between") assertEquals(1, ops.count { AttestationAuthority.isOperationClosed(context, it) == true })
                if (point == "sealed") assertEquals(digest, AttestationAuthority.binding(context, row)?.seal)
            }
            repo.faults.beforeIntentWrite = { pause("before") }
            repo.faults.beforeTransitionRevoking = { pause("intent") }
            var n = 0
            repo.faults.beforeRevoke = { if (++n == 2) pause("between") }
            val issued = OwnerRemediationApproval.request(context, id, digest, id, activity, scope)
            val ticket = (issued as OwnerRemediationApproval.Issue.Issued).ticket
            val result = repo.remediate(context, StageChainRemediationRepository.Request(id, digest, ticket, "uji emulator"))
            assertFalse(writing)
            assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
            assertFalse(repo.scan(context).recoveryBlocked)
            assertTrue(ops.all { AttestationAuthority.isOperationClosed(context, it) == true })
            assertEquals(raw, audit.all().single().evidence)
        } finally {
            db.close()
            inst.runOnMainSync { activity.finish() }
        }
    }
}
