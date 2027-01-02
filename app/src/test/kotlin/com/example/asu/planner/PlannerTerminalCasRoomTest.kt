package com.example.asu.planner

import com.example.asu.memory.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Real Room proof that terminal success and demotion cannot overwrite newer decisions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlannerTerminalCasRoomTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "planner-terminal-cas-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    private fun row(id: String, status: String = PlannerStatus.RUNNING, updatedAt: Long = 111L) =
        PlannerEntity(
            taskId = id,
            userGoal = "Buka WhatsApp",
            status = status,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(PlanStep("open", "Buka WhatsApp", "openApp", "WhatsApp", status = PlannerStatus.SUCCEEDED))
            ),
            checkpoint = "checkpoint-lama",
            errorSummary = "error-lama",
            createdAt = 42L,
            updatedAt = updatedAt,
            stageChainState = "stage-lama"
        )

    @Test
    fun terminalSuccessCasDoesNotOverwriteNewerCancellation() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("terminal-cancel"))
            val observed = dao.getTask("terminal-cancel")!!
            dao.updateCheckpoint(
                "terminal-cancel",
                PlannerStatus.CANCELLED,
                "Dibatalkan oleh pengguna",
                222L
            )

            val changed = dao.updateTerminalStateIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedStageChainState = observed.stageChainState,
                status = PlannerStatus.SUCCEEDED,
                stepsJson = observed.stepsJson,
                currentStepIndex = 1,
                checkpoint = "Semua langkah berhasil",
                errorSummary = "",
                updatedAt = 333L,
                stageChainState = observed.stageChainState
            )

            assertEquals(0, changed)
            val saved = dao.getTask("terminal-cancel")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals("Dibatalkan oleh pengguna", saved.checkpoint)
            assertEquals(222L, saved.updatedAt)
        } finally {
            database.close()
        }
    }

    @Test
    fun terminalSuccessCasWritesWhenObservedRowIsCurrent() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("terminal-match"))
            val observed = dao.getTask("terminal-match")!!

            val changed = dao.updateTerminalStateIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedStageChainState = observed.stageChainState,
                status = PlannerStatus.SUCCEEDED,
                stepsJson = observed.stepsJson,
                currentStepIndex = 1,
                checkpoint = "Semua langkah berhasil dan tujuan terverifikasi",
                errorSummary = "",
                updatedAt = 333L,
                stageChainState = observed.stageChainState
            )

            assertEquals(1, changed)
            val saved = dao.getTask("terminal-match")!!
            assertEquals(PlannerStatus.SUCCEEDED, saved.status)
            assertEquals("Semua langkah berhasil dan tujuan terverifikasi", saved.checkpoint)
            assertEquals("", saved.errorSummary)
            assertEquals(333L, saved.updatedAt)
            assertEquals("stage-lama", saved.stageChainState)
        } finally {
            database.close()
        }
    }

    @Test
    fun activeCheckpointWriteCannotResurrectCancelledTask() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("active-cancel"))
            val observed = dao.getTask("active-cancel")!!
            dao.updateCheckpoint(
                "active-cancel",
                PlannerStatus.CANCELLED,
                "Dibatalkan oleh pengguna",
                222L
            )

            val changed = dao.updateTaskIfActive(observed, observed.copy(
                status = PlannerStatus.RUNNING,
                stepsJson = observed.stepsJson,
                currentStepIndex = 1,
                checkpoint = "Langkah berikutnya berjalan",
                errorSummary = "",
                retryCount = 0,
                updatedAt = 333L,
                priority = 0,
                queuedAt = observed.queuedAt,
                stageChainState = observed.stageChainState
            ))

            assertEquals(0, changed)
            val saved = dao.getTask("active-cancel")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals("Dibatalkan oleh pengguna", saved.checkpoint)
            assertEquals(222L, saved.updatedAt)
        } finally {
            database.close()
        }
    }

    @Test
    fun activeCheckpointWriteStillWorksForRunningTask() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("active-running"))
            val observed = dao.getTask("active-running")!!

            val changed = dao.updateTaskIfActive(observed, observed.copy(
                status = PlannerStatus.RUNNING,
                stepsJson = observed.stepsJson,
                currentStepIndex = 1,
                checkpoint = "Langkah berikutnya berjalan",
                errorSummary = "",
                retryCount = 1,
                updatedAt = 333L,
                priority = 5,
                queuedAt = observed.queuedAt,
                stageChainState = observed.stageChainState
            ))

            assertEquals(1, changed)
            val saved = dao.getTask("active-running")!!
            assertEquals(PlannerStatus.RUNNING, saved.status)
            assertEquals("Langkah berikutnya berjalan", saved.checkpoint)
            assertEquals(1, saved.retryCount)
            assertEquals(5, saved.priority)
        } finally {
            database.close()
        }
    }

    @Test
    fun failedTaskRemainsResumableByExplicitRetry() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("failed-retry", status = PlannerStatus.FAILED))
            val observed = dao.getTask("failed-retry")!!

            val changed = dao.updateTaskIfActive(observed, observed.copy(
                status = PlannerStatus.RUNNING,
                stepsJson = observed.stepsJson,
                currentStepIndex = 0,
                checkpoint = "Mencoba ulang",
                errorSummary = "",
                retryCount = 1,
                updatedAt = 333L,
                priority = 0,
                queuedAt = observed.queuedAt,
                stageChainState = observed.stageChainState
            ))

            assertEquals(1, changed)
            val saved = dao.getTask("failed-retry")!!
            assertEquals(PlannerStatus.RUNNING, saved.status)
            assertEquals("Mencoba ulang", saved.checkpoint)
        } finally {
            database.close()
        }
    }

    @Test
    fun demotionCasDoesNotOverwriteNewerCancellation() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("demote-cancel", status = PlannerStatus.SUCCEEDED))
            val observed = dao.getTask("demote-cancel")!!
            dao.updateCheckpoint(
                "demote-cancel",
                PlannerStatus.CANCELLED,
                "Dibatalkan setelah sukses",
                222L
            )

            val changed = dao.updateCheckpointIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Bukti hasil belum lengkap",
                errorSummary = "Bukti hasil belum lengkap",
                updatedAt = 333L
            )

            assertEquals(0, changed)
            val saved = dao.getTask("demote-cancel")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals("Dibatalkan setelah sukses", saved.checkpoint)
        } finally {
            database.close()
        }
    }

    @Test
    fun demotionCasWritesForCurrentSucceededRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("demote-match", status = PlannerStatus.SUCCEEDED))
            val observed = dao.getTask("demote-match")!!

            val changed = dao.updateCheckpointIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Bukti hasil belum lengkap",
                errorSummary = "Bukti hasil belum lengkap",
                updatedAt = 333L
            )

            assertEquals(1, changed)
            val saved = dao.getTask("demote-match")!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
            assertEquals("Bukti hasil belum lengkap", saved.checkpoint)
            assertTrue(saved.stepsJson.isNotBlank())
        } finally {
            database.close()
        }
    }
}
