package com.example.asu.planner

import com.example.asu.memory.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * (WO#6) Integrasi Room nyata untuk CAS `PlannerDao.updateRecoveryResultIfRunning`.
 *
 * Menjalankan kueri produksi di atas SQLite sungguhan (tanpa FakePlannerDao) dan
 * membuktikan bahwa pemulihan tugas RUNNING tidak pernah menimpa keadaan yang lebih
 * baru: pembatalan pengguna, progres planner, dan penghapusan stage-chain semuanya
 * menang, sedangkan snapshot yang masih mutakhir tetap dapat dipulihkan.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RunningRecoveryCasRoomTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "running-recovery-cas-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    private fun runningRow(
        id: String,
        stepsJson: String,
        updatedAt: Long = 111L,
        currentStepIndex: Int = 1,
        stageChainState: String = "stage-lama"
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Kirim pesan ke Ali",
        status = PlannerStatus.RUNNING,
        stepsJson = stepsJson,
        currentStepIndex = currentStepIndex,
        checkpoint = "checkpoint-lama",
        errorSummary = "error-lama",
        retryCount = 2,
        createdAt = 42L,
        updatedAt = updatedAt,
        priority = 5,
        queuedAt = 43L,
        stageChainState = stageChainState
    )

    private fun planJson(secondStepStatus: String = PlannerStatus.RUNNING): String =
        PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s1", "Buka WhatsApp", "openApp", "WhatsApp", status = PlannerStatus.SUCCEEDED),
                PlanStep("s2", "Kirim pesan", "clickText", "Kirim", status = secondStepStatus)
            )
        )

    /** Persist exactly the way the production coordinator does. */
    private suspend fun persistRecovery(
        dao: PlannerDao,
        observed: PlannerEntity,
        result: PlannerEntity
    ): Int = dao.updateRecoveryResultIfRunning(
        taskId = result.taskId,
        expectedUpdatedAt = observed.updatedAt,
        expectedStepsJson = observed.stepsJson,
        expectedCurrentStepIndex = observed.currentStepIndex,
        expectedStageChainState = observed.stageChainState,
        status = result.status,
        stepsJson = result.stepsJson,
        currentStepIndex = result.currentStepIndex,
        checkpoint = result.checkpoint,
        errorSummary = result.errorSummary,
        updatedAt = result.updatedAt
    )

    @Test
    fun currentSnapshotPersistsRecoveryFieldsAndLeavesStageChainIntact() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(runningRow("run-match", raw))
            val observed = dao.getTask("run-match")!!

            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, recovered.status)

            assertEquals("Snapshot mutakhir harus memperbarui 1 baris", 1, persistRecovery(dao, observed, recovered))

            val saved = dao.getTask("run-match")!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
            assertEquals(recovered.stepsJson, saved.stepsJson)
            assertEquals(recovered.currentStepIndex, saved.currentStepIndex)
            assertEquals(recovered.checkpoint, saved.checkpoint)
            assertEquals(recovered.errorSummary, saved.errorSummary)
            assertEquals(222L, saved.updatedAt)
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.parseSteps()[1].status)
            // Kolom di luar klausa SET harus tetap utuh.
            assertEquals("stage-lama", saved.stageChainState)
            assertEquals("Kirim pesan ke Ali", saved.userGoal)
            assertEquals(2, saved.retryCount)
            assertEquals(42L, saved.createdAt)
            assertEquals(5, saved.priority)
            assertEquals(43L, saved.queuedAt)
        } finally {
            database.close()
        }
    }

    @Test
    fun staleSnapshotAfterUserCancellationWritesZeroRowsAndKeepsCancellation() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(runningRow("run-cancel", raw))
            val observed = dao.getTask("run-cancel")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            // Penulis konkuren nyata: ActivityFragment.kt:466 membatalkan tugas RUNNING
            // lewat updateCheckpoint (cancelQueuedTask tidak menjangkau RUNNING).
            dao.updateCheckpoint(
                taskId = "run-cancel",
                status = PlannerStatus.CANCELLED,
                checkpoint = "Dibatalkan oleh pengguna",
                updatedAt = 999L
            )

            assertEquals("Snapshot basi tidak boleh menulis", 0, persistRecovery(dao, observed, recovered))

            val saved = dao.getTask("run-cancel")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals("Dibatalkan oleh pengguna", saved.checkpoint)
            assertEquals(999L, saved.updatedAt)
            assertEquals("stepsJson asli tidak boleh ditimpa", raw, saved.stepsJson)
            assertEquals(1, saved.currentStepIndex)
            assertEquals("error-lama", saved.errorSummary)
        } finally {
            database.close()
        }
    }

    @Test
    fun staleSnapshotAfterPlannerProgressWriteWritesZeroRows() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(runningRow("run-progress", raw))
            val observed = dao.getTask("run-progress")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            // Penulis konkuren nyata: persistPlannerTask (MultiStepPlanner.kt:1358)
            // menulis progres langkah lewat insertOrUpdateTask (Room REPLACE).
            val advanced = planJson(PlannerStatus.SUCCEEDED)
            dao.insertOrUpdateTask(observed.copy(stepsJson = advanced, currentStepIndex = 1, updatedAt = 777L))

            assertEquals(0, persistRecovery(dao, observed, recovered))

            val saved = dao.getTask("run-progress")!!
            assertEquals(PlannerStatus.RUNNING, saved.status)
            assertEquals(advanced, saved.stepsJson)
            assertEquals(777L, saved.updatedAt)
            assertEquals(PlannerStatus.SUCCEEDED, saved.parseSteps()[1].status)
        } finally {
            database.close()
        }
    }

    @Test
    fun staleSnapshotAfterStageChainClearWritesZeroRows() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(runningRow("run-stage", raw))
            val observed = dao.getTask("run-stage")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            dao.clearStageChainState("run-stage")

            assertEquals(0, persistRecovery(dao, observed, recovered))

            val saved = dao.getTask("run-stage")!!
            assertEquals("", saved.stageChainState)
            assertEquals(PlannerStatus.RUNNING, saved.status)
            assertEquals(raw, saved.stepsJson)
        } finally {
            database.close()
        }
    }

    @Test
    fun repeatedRecoveryOnSameSnapshotPersistsOnlyOnce() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(runningRow("run-idem", planJson()))
            val observed = dao.getTask("run-idem")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            assertEquals(1, persistRecovery(dao, observed, recovered))
            assertEquals("Pemulihan harus idempoten", 0, persistRecovery(dao, observed, recovered))
        } finally {
            database.close()
        }
    }

    @Test
    fun coordinatorRecoversRunningTaskThroughCas() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(runningRow("run-coordinator", planJson()))
            val coordinator = PlannerTaskRecoveryCoordinator(plannerDao = dao, pruneOldHistory = { 0 })

            val recovered = coordinator.recoverInterruptedTasks()

            assertEquals(1, recovered.size)
            assertEquals(PlannerStatus.RESULT_UNKNOWN, recovered[0].status)
            val saved = dao.getTask("run-coordinator")!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
            assertEquals(recovered[0].stepsJson, saved.stepsJson)
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.parseSteps()[1].status)
        } finally {
            database.close()
        }
    }

    @Test
    fun coordinatorDropsRecoveryWhenRowIsCancelledAtWriteBoundary() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val real = database.plannerDao()
            real.insertOrUpdateTask(runningRow("run-race", planJson()))
            // Pembatalan pengguna terjadi setelah snapshot dibaca, tepat sebelum CAS menulis.
            // Semua penulisan tetap melewati Room sungguhan.
            val racingDao = object : PlannerDao by real {
                override suspend fun compareAndSet(expected: PlannerEntity, next: PlannerEntity): Int {
                    val taskId = expected.taskId
                    real.updateCheckpoint(
                        taskId = taskId,
                        status = PlannerStatus.CANCELLED,
                        checkpoint = "Dibatalkan oleh pengguna",
                        updatedAt = 999L
                    )
                    return real.compareAndSet(expected, next)
                }
            }
            val coordinator = PlannerTaskRecoveryCoordinator(plannerDao = racingDao, pruneOldHistory = { 0 })

            val recovered = coordinator.recoverInterruptedTasks()

            assertTrue("Pemulihan basi tidak boleh dilaporkan", recovered.isEmpty())
            val saved = real.getTask("run-race")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals("Dibatalkan oleh pengguna", saved.checkpoint)
            assertEquals(999L, saved.updatedAt)
        } finally {
            database.close()
        }
    }

    @Test
    fun staleSnapshotAfterTaskDeletionWritesZeroRowsAndDoesNotResurrect() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(runningRow("run-deleted", planJson()))
            val observed = dao.getTask("run-deleted")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            dao.deleteTask("run-deleted")

            assertEquals(0, persistRecovery(dao, observed, recovered))
            assertNull("Baris yang dihapus tidak boleh dihidupkan kembali", dao.getTask("run-deleted"))
        } finally {
            database.close()
        }
    }

    @Test
    fun staleSnapshotAfterExpiredInspectionDemotionWritesZeroRows() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            val raw = planJson()
            dao.insertOrUpdateTask(runningRow("run-inspection", raw))
            val observed = dao.getTask("run-inspection")!!
            val recovered = PlannerRecoveryPolicy.recoverInterruptedTask(observed, now = 222L)!!

            // Penulis konkuren nyata: AsuChatOrchestrator.kt:726 menurunkan baris yang
            // sedang berjalan menjadi RESULT_UNKNOWN lewat CAS inspeksi kedaluwarsa.
            val demoted = dao.persistExpiredInspectionIfUnchanged(
                expectedCurrentStepIndex = observed.currentStepIndex,
                taskId = "run-inspection",
                expectedStatus = PlannerStatus.RUNNING,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = raw,
                expectedStageChainState = observed.stageChainState,
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = raw,
                currentStepIndex = 0,
                checkpoint = "inspeksi-kedaluwarsa",
                errorSummary = "perlu INSPECT",
                updatedAt = 888L,
                stageChainState = "stage-baru"
            )
            assertEquals(1, demoted)

            assertEquals(0, persistRecovery(dao, observed, recovered))

            val saved = dao.getTask("run-inspection")!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
            assertEquals("inspeksi-kedaluwarsa", saved.checkpoint)
            assertEquals(888L, saved.updatedAt)
            assertEquals("stage-baru", saved.stageChainState)
        } finally {
            database.close()
        }
    }
}
