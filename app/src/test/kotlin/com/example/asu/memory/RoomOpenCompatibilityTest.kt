package com.example.asu.memory

import android.content.Context
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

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
            assertEquals(18, second.openHelper.writableDatabase.version)
            runBlocking { assertEquals("t-fresh", second.plannerDao().getTask("t-fresh")?.taskId) }
        } finally {
            second.close()
        }
    }

    @Test
    fun chatHistoryQueriesRequireExactProfileSessionAndPromptEligibility() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val profile = "11111111-1111-4111-8111-111111111111"
            val session = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
            database.chatDao().insertMessage(MessageEntity(role = "user", content = "same scope",
                ownerProfileId = profile, conversationSessionId = session, promptEligible = true))
            database.chatDao().insertMessage(MessageEntity(role = "user", content = "other session",
                ownerProfileId = profile, conversationSessionId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", promptEligible = true))
            database.chatDao().insertMessage(MessageEntity(role = "user", content = "other profile",
                ownerProfileId = "22222222-2222-4222-8222-222222222222", conversationSessionId = session, promptEligible = true))
            database.chatDao().insertMessage(MessageEntity(role = "ai", content = "not prompt eligible",
                ownerProfileId = profile, conversationSessionId = session, promptEligible = false))
            database.chatDao().insertMessage(MessageEntity(role = "user", content = "unowned legacy"))

            val visible = database.chatDao().getRecentMessagesForScope(profile, session, 20)
            val prompt = database.chatDao().getPromptContextMessagesForScope(profile, session, 20)
            assertEquals(setOf("same scope", "not prompt eligible"), visible.map { it.content }.toSet())
            assertEquals(listOf("same scope"), prompt.map { it.content })
            assertEquals(2, database.chatDao().clearMessagesForScope(profile, session))
        } finally {
            database.close()
        }
    }

    @Test
    fun roomInstancesShareTheSameConsentTransactionBoundary() = runBlocking {
        val first = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        val second = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val scope = com.example.asu.prefs.UserPrefs(context).currentChatHistoryScope()!!
            val writer = ActiveMemoryManager.fromDatabase(first) { scope }
            val lateWriter = ActiveMemoryManager.fromDatabase(second) { scope }
            writer.saveStructuredFact("before_revoke", "persisted")
            assertTrue(writer.setMemoryEnabled(false))
            assertTrue("Second Room instance must observe revocation", !lateWriter.isMemoryEnabled())
            assertTrue("Late writer cannot bypass the Room transaction guard",
                runCatching { lateWriter.saveStructuredFact("after_revoke", "blocked") }.isFailure)
            assertTrue("SQLite trigger blocks the raw DAO insert primitive",
                runCatching {
                    first.factDao().insertFactRow(FactEntity(profileId = scope.profileId, factKey = "raw_after_revoke", factValue = "blocked"))
                }.isFailure)
            assertNull(first.factDao().getFact(scope.profileId, "after_revoke"))
            assertNull(first.factDao().getFact(scope.profileId, "raw_after_revoke"))
            assertTrue("SQLite guard rejects task-memory insert regardless of caller",
                runCatching {
                    first.factDao().insertFactRow(
                        FactEntity(profileId = scope.profileId, 
                            factKey = "unauthorised_task",
                            factValue = "not attested",
                            category = "TASK_MEMORY",
                            source = ActiveMemoryManager.Provenance.ACTION_OBSERVED,
                            verificationStatus = "VERIFIED"
                        )
                    )
                }.isFailure)
            assertTrue(lateWriter.setMemoryEnabled(true))
            lateWriter.saveStructuredFact("after_regrant", "allowed")
            assertEquals("allowed", first.factDao().getFact(scope.profileId, "after_regrant"))

            assertTrue("Consent is active for this attempt", lateWriter.isMemoryEnabled())
            assertTrue("Even with consent, raw Task Memory insert requires D attestation",
                runCatching {
                    first.factDao().insertFactRow(
                        FactEntity(profileId = scope.profileId, 
                            factKey = "task_memory_without_attestation",
                            factValue = "dispatch cannot authorize learning",
                            category = "TASK_MEMORY",
                            source = ActiveMemoryManager.Provenance.ACTION_OBSERVED,
                            verificationStatus = "VERIFIED"
                        )
                    )
                }.isFailure)
            assertNull(first.factDao().getFact(scope.profileId, "task_memory_without_attestation"))
        } finally {
            second.close()
            first.close()
        }
    }

}
