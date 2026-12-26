package com.example.asu.memory

import android.content.Context
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Mensimulasikan keadaan nyata di HP: database buatan Room (tanpa DEFAULT), database dengan hash skema usang
 * (versi aplikasi sebelumnya), dan database yang lebih baru daripada aplikasi. Semuanya tidak boleh membuat crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomOpenCompatibilityTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "open-compat-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    private fun task(id: String) = PlannerEntity(
        taskId = id,
        userGoal = "uji kompatibilitas",
        status = PlannerStatus.READY,
        stepsJson = "[]"
    )

    private fun setRawState(version: Int, staleHash: Boolean) {
        val raw = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null)
        try {
            if (staleHash) raw.execSQL("UPDATE room_master_table SET identity_hash = 'stale-hash' WHERE id = 42")
            raw.version = version
        } finally {
            raw.close()
        }
    }


    @Test
    fun atomicAsyncResultWriteCannotOverwriteCancelledRoomRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val step = PlanStep("s1", "Deploy", "runTermux", "pwd", status = PlannerStatus.WAITING_RESULT)
            val task = PlannerEntity(
                taskId = "room-async-cancel-cas",
                userGoal = "Deploy",
                status = PlannerStatus.WAITING_RESULT,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0,
                updatedAt = 100L
            )
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(task)
            val callbackSnapshot = dao.getTask(task.taskId)!!

            dao.updateCheckpoint(
                taskId = task.taskId,
                status = PlannerStatus.CANCELLED,
                checkpoint = "Dibatalkan sebelum callback commit",
                updatedAt = 150L
            )
            val staleRows = dao.updateAsyncResultIfWaiting(
                taskId = task.taskId,
                stepIndex = 0,
                expectedUpdatedAt = callbackSnapshot.updatedAt,
                expectedStepsJson = callbackSnapshot.stepsJson,
                status = PlannerStatus.READY,
                stepsJson = PlannerEntity.serializeSteps(
                    listOf(step.copy(status = PlannerStatus.SUCCEEDED, result = "exit code 0"))
                ),
                currentStepIndex = 1,
                checkpoint = "late callback",
                errorSummary = "",
                updatedAt = 200L
            )

            assertEquals("Room CAS wajib menolak callback setelah cancel", 0, staleRows)
            val saved = dao.getTask(task.taskId)!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals(0, saved.currentStepIndex)
            assertEquals(PlannerStatus.WAITING_RESULT, saved.parseSteps().single().status)
        } finally {
            database.close()
        }
    }

    @Test
    fun roomAsyncResultCasAndReadyCancellationCasAreBothConditional() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val step = PlanStep("s1", "Deploy", "runTermux", "pwd", status = PlannerStatus.WAITING_RESULT)
            val task = PlannerEntity(
                taskId = "room-ready-cancel-cas",
                userGoal = "Deploy",
                status = PlannerStatus.WAITING_RESULT,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0,
                updatedAt = 300L
            )
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(task)
            val callbackSnapshot = dao.getTask(task.taskId)!!
            val succeededSteps = PlannerEntity.serializeSteps(
                listOf(step.copy(status = PlannerStatus.SUCCEEDED, result = "exit code 0"))
            )

            val updatedRows = dao.updateAsyncResultIfWaiting(
                taskId = task.taskId,
                stepIndex = 0,
                expectedUpdatedAt = callbackSnapshot.updatedAt,
                expectedStepsJson = callbackSnapshot.stepsJson,
                status = PlannerStatus.READY,
                stepsJson = succeededSteps,
                currentStepIndex = 1,
                checkpoint = "Termux selesai",
                errorSummary = "",
                updatedAt = 400L
            )
            assertEquals(1, updatedRows)
            val ready = dao.getTask(task.taskId)!!

            val staleCancellationRows = dao.cancelReadyTaskAfterAsyncResult(
                taskId = ready.taskId,
                expectedCurrentStepIndex = ready.currentStepIndex,
                expectedUpdatedAt = ready.updatedAt,
                expectedStepsJson = ready.stepsJson,
                checkpoint = "Dibatalkan setelah callback",
                updatedAt = 500L
            )
            assertEquals(1, staleCancellationRows)
            val cancelled = dao.getTask(task.taskId)!!
            assertEquals(PlannerStatus.CANCELLED, cancelled.status)
            assertEquals(PlannerStatus.SUCCEEDED, cancelled.parseSteps().single().status)

            val duplicateCancelRows = dao.cancelReadyTaskAfterAsyncResult(
                taskId = ready.taskId,
                expectedCurrentStepIndex = ready.currentStepIndex,
                expectedUpdatedAt = ready.updatedAt,
                expectedStepsJson = ready.stepsJson,
                checkpoint = "Duplikat",
                updatedAt = 600L
            )
            assertEquals("CAS kedua tidak boleh menulis ulang status terminal", 0, duplicateCancelRows)
            assertEquals(PlannerStatus.CANCELLED, dao.getTask(task.taskId)!!.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun freshDatabaseCreatedByRoomOpensAndSurvivesReopen() {
        val first = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        runBlocking { first.plannerDao().insertOrUpdateTask(task("t-fresh")) }
        first.close()

        val second = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            assertEquals(7, second.openHelper.writableDatabase.version)
            runBlocking { assertEquals("t-fresh", second.plannerDao().getTask("t-fresh")?.taskId) }
        } finally {
            second.close()
        }
    }

    @Test
    fun databaseWithStaleSchemaHashUpgradesThroughTheEmptyMigration() {
        val fresh = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        runBlocking { fresh.plannerDao().insertOrUpdateTask(task("t-stale")) }
        fresh.close()
        setRawState(version = 6, staleHash = true)

        val upgraded = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val sqlite = upgraded.openHelper.writableDatabase
            assertEquals(7, sqlite.version)
            runBlocking { assertEquals("t-stale", upgraded.plannerDao().getTask("t-stale")?.taskId) }
            sqlite.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertNotEquals("stale-hash", cursor.getString(0))
            }
        } finally {
            upgraded.close()
        }
    }

    @Test
    fun databaseNewerThanTheAppIsRecreatedInsteadOfCrashing() {
        val fresh = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        runBlocking { fresh.plannerDao().insertOrUpdateTask(task("t-newer")) }
        fresh.close()
        setRawState(version = 99, staleHash = false)

        val reopened = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            assertEquals(7, reopened.openHelper.writableDatabase.version)
            runBlocking { assertNull(reopened.plannerDao().getTask("t-newer")) }
        } finally {
            reopened.close()
        }
    }
}
