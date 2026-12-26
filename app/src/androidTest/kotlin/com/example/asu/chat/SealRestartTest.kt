package com.example.asu.chat

import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.AttestationAuthority
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*

/** Run twice through tools/check-seal-restart.sh on a disposable emulator. */
class SealRestartTest {
    @Test fun durableSeal() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.containsKey("fixture"))
        val id = requireNotNull(args.getString("fixture"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AttestationAuthority.initialize(context)
        val db = AppDatabase.create(context, "restart-$id.db")
        try {
            val dao = db.plannerDao()
            val repo = StageChainRemediationRepository(dao, StageChainCheckpointRepository(dao),
                db.stageChainRemediationDao(), RoomRemediationTransaction(db))
            if (args.getString("phase") == "write") {
                val row = PlannerEntity(taskId = id, userGoal = "fixture", status = PlannerStatus.READY,
                    stepsJson = "", stageChainState = "{")
                dao.insertOrUpdateTask(row)
                assertTrue(AttestationAuthority.bindNewTask(context, row, id, id))
                assertTrue(AttestationAuthority.sealTask(context, row, repo.sha256("{"), emptySet(), id))
            } else {
                val row = requireNotNull(dao.getTask(id))
                assertEquals("{", row.stageChainState)
                assertEquals(repo.sha256("{"), AttestationAuthority.binding(context, row)?.seal)
                assertTrue(repo.scan(context).recoveryBlocked)
            }
        } finally { db.close() }
    }
}
