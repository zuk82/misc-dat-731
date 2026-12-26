package com.example.asu.planner

import com.example.asu.memory.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * (WO#8/WO#9) Integrasi Room nyata untuk CAS `PlannerDao.persistExpiredInspectionIfUnchanged`.
 *
 * Mengeksekusi kueri produksi di atas SQLite in-memory (tanpa FakePlannerDao), membuktikan
 * setiap predikat WHERE secara terisolasi, kolom yang diperbarui, dan penolakan yang
 * mempertahankan baris utuh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExpiredInspectionCasRoomTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "expired-inspection-cas-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    private fun waitingRow(
        id: String,
        stepsJson: String,
        status: String = PlannerStatus.READY,
        updatedAt: Long = 111L
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Buka Settings",
        status = status,
        stepsJson = stepsJson,
        currentStepIndex = 1,
        checkpoint = "checkpoint-lama",
        errorSummary = "error-lama",
        retryCount = 2,
        createdAt = 42L,
        updatedAt = updatedAt,
        priority = 5,
        queuedAt = 43L,
        stageChainState = "stage-lama"
    )

    private fun planJson(status: String = PlannerStatus.WAITING_RESULT): String =
        PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s1", "Buka Settings", "openApp", "Settings", status = status)
            )
        )

    @Test
    fun matchingRowUpdatesExactlyOneRowAndPersistsAllRecoveryFields() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-match", raw))

            val newSteps = planJson(PlannerStatus.RESULT_UNKNOWN)
            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-match",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = newSteps,
                currentStepIndex = 0,
                checkpoint = "checkpoint-baru",
                errorSummary = "error-baru",
                updatedAt = 222L,
                stageChainState = "stage-baru"
            )

            assertEquals("Snapshot yang cocok harus memperbarui 1 baris", 1, affected)
            val saved = dao.getTask("cas-match")!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
            assertEquals(newSteps, saved.stepsJson)
            assertEquals(0, saved.currentStepIndex)
            assertEquals("checkpoint-baru", saved.checkpoint)
            assertEquals("error-baru", saved.errorSummary)
            assertEquals(222L, saved.updatedAt)
            assertEquals("stage-baru", saved.stageChainState)
            // Kolom di luar klausa SET harus tetap utuh.
            assertEquals("Buka Settings", saved.userGoal)
            assertEquals(2, saved.retryCount)
            assertEquals(42L, saved.createdAt)
            assertEquals(5, saved.priority)
            assertEquals(43L, saved.queuedAt)
        } finally {
            database.close()
        }
    }

    @Test
    fun statusMismatchUpdatesZeroRowsAndPreservesRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-status", raw))
            // (WO#9/F3) Ubah HANYA status. updated_at, steps_json dan stage_chain_state
            // tetap identik dengan nilai expected, sehingga predikat `status` sendiri
            // yang harus menolak CAS.
            dao.insertOrUpdateTask(dao.getTask("cas-status")!!.copy(status = PlannerStatus.CANCELLED))
            val before = dao.getTask("cas-status")!!
            assertEquals("Prasyarat: updated_at tidak berubah", 111L, before.updatedAt)
            assertEquals("Prasyarat: steps_json tidak berubah", raw, before.stepsJson)
            assertEquals("Prasyarat: stage_chain_state tidak berubah", "stage-lama", before.stageChainState)

            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-status",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "baru"
            )

            assertEquals("Status tidak cocok -> 0 baris", 0, affected)
            assertEquals("Baris harus utuh setelah penolakan", before, dao.getTask("cas-status"))
        } finally {
            database.close()
        }
    }

    @Test
    fun updatedAtMismatchUpdatesZeroRowsAndPreservesRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-updated", raw))
            dao.updateCheckpoint("cas-updated", PlannerStatus.READY, "checkpoint-baru", 999L)
            val before = dao.getTask("cas-updated")!!
            assertEquals("Prasyarat: status tidak berubah", PlannerStatus.READY, before.status)
            assertEquals("Prasyarat: steps_json tidak berubah", raw, before.stepsJson)
            assertEquals("Prasyarat: stage_chain_state tidak berubah", "stage-lama", before.stageChainState)

            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-updated",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "baru"
            )

            assertEquals("updated_at tidak cocok -> 0 baris", 0, affected)
            assertEquals("Baris harus utuh setelah penolakan", before, dao.getTask("cas-updated"))
        } finally {
            database.close()
        }
    }

    @Test
    fun stepsJsonMismatchUpdatesZeroRowsAndPreservesRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-steps", raw))
            val diverged = planJson(PlannerStatus.SUCCEEDED)
            dao.insertOrUpdateTask(dao.getTask("cas-steps")!!.copy(stepsJson = diverged))
            val before = dao.getTask("cas-steps")!!
            assertEquals("Prasyarat: status tidak berubah", PlannerStatus.READY, before.status)
            assertEquals("Prasyarat: updated_at tidak berubah", 111L, before.updatedAt)
            assertEquals("Prasyarat: stage_chain_state tidak berubah", "stage-lama", before.stageChainState)

            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-steps",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "baru"
            )

            assertEquals("steps_json tidak cocok -> 0 baris", 0, affected)
            assertEquals("Baris harus utuh setelah penolakan", before, dao.getTask("cas-steps"))
        } finally {
            database.close()
        }
    }

    /**
     * (WO#9/M1) Pengguna membersihkan `stage_chain_state`; hanya kolom itu yang berubah.
     * CAS dari snapshot lama harus ditolak agar metadata chain tidak hidup kembali.
     */
    @Test
    fun stageChainStateMismatchUpdatesZeroRowsAndPreservesRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-chain", raw))
            assertEquals("Prasyarat: clear harus mengenai satu baris", 1, dao.clearStageChainState("cas-chain"))
            val before = dao.getTask("cas-chain")!!
            assertEquals("Prasyarat: hanya stage_chain_state yang berubah", "", before.stageChainState)
            assertEquals(PlannerStatus.READY, before.status)
            assertEquals(111L, before.updatedAt)
            assertEquals(raw, before.stepsJson)

            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-chain",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = planJson(PlannerStatus.RESULT_UNKNOWN),
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "stage-baru"
            )

            assertEquals("stage_chain_state tidak cocok -> 0 baris", 0, affected)
            assertEquals("Baris harus utuh setelah penolakan", before, dao.getTask("cas-chain"))
            assertEquals("Metadata chain yang dibersihkan tidak boleh hidup kembali", "", dao.getTask("cas-chain")!!.stageChainState)
        } finally {
            database.close()
        }
    }

    /**
     * (WO#9/F3) taskId tidak ditemukan. Baris decoy memiliki status/updated_at/steps_json/
     * stage_chain_state identik dengan nilai expected, sehingga penghapusan predikat
     * `taskId` akan membuat CAS menimpa decoy dan tes ini gagal.
     */
    @Test
    fun missingTaskIdUpdatesZeroRowsAndLeavesDecoyUntouched() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("decoy-row", raw))
            val before = dao.getTask("decoy-row")!!

            val affected = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "missing-row",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = planJson(PlannerStatus.RESULT_UNKNOWN),
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "baru"
            )

            assertEquals("taskId tidak ditemukan -> 0 baris", 0, affected)
            assertEquals("Decoy tidak boleh tersentuh", before, dao.getTask("decoy-row"))
            assertNull(dao.getTask("missing-row"))
        } finally {
            database.close()
        }
    }

    @Test
    fun repeatedCasOnSameSnapshotUpdatesOnlyOnce() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(waitingRow("cas-repeat", raw))

            val first = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-repeat",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 222L,
                stageChainState = "baru"
            )
            val afterFirst = dao.getTask("cas-repeat")!!
            val second = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = 1,
                taskId = "cas-repeat",
                expectedStatus = PlannerStatus.READY,
                expectedUpdatedAt = 111L,
                expectedStepsJson = raw,
                expectedStageChainState = "stage-lama",
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "baru",
                errorSummary = "baru",
                updatedAt = 333L,
                stageChainState = "baru"
            )

            assertEquals("Inspeksi pertama harus menulis", 1, first)
            assertEquals("Inspeksi berulang atas snapshot lama harus 0 baris", 0, second)
            assertEquals("Baris tidak boleh berubah pada percobaan kedua", afterFirst, dao.getTask("cas-repeat"))
        } finally {
            database.close()
        }
    }
}
