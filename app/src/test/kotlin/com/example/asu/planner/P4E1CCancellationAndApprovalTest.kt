package com.example.asu.planner

import com.example.asu.chat.ApprovalCommandResolver
import com.example.asu.chat.ApprovalRequestMatch
import com.example.asu.memory.AppDatabase
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class P4E1CCancellationAndApprovalTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "p4e1c-cancel-approval-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
        ActionApprovalManager.clearAll()
    }

    private fun row(
        id: String,
        status: String = PlannerStatus.READY,
        updatedAt: Long = 111L
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Buka WhatsApp",
        status = status,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(PlanStep("open", "Buka WhatsApp", "openApp", "WhatsApp"))
        ),
        currentStepIndex = 0,
        checkpoint = "checkpoint-lama",
        errorSummary = "error-lama",
        createdAt = 42L,
        updatedAt = updatedAt,
        priority = 5,
        queuedAt = 43L,
        stageChainState = "stage-lama"
    )

    @Test
    fun enqueueCasCannotOverwriteCancellationCommittedAfterRead() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("cancel-after-read"))
            val observed = dao.getTask("cancel-after-read")!!
            dao.cancelQueuedTask("cancel-after-read", 222L)

            val changed = dao.enqueueTaskIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedCurrentStepIndex = observed.currentStepIndex,
                expectedStageChainState = observed.stageChainState,
                priority = 0,
                checkpoint = "Masuk antrean eksekusi",
                queuedAt = 333L,
                updatedAt = 444L
            )

            assertEquals(0, changed)
            val saved = dao.getTask("cancel-after-read")!!
            assertEquals(PlannerStatus.CANCELLED, saved.status)
            assertEquals(0, dao.claimQueuedTask(saved.taskId, "claim", 555L))
        } finally {
            database.close()
        }
    }

    @Test
    fun enqueueCasCannotOverwriteSuccessCommittedAfterRead() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("success-after-read"))
            val observed = dao.getTask("success-after-read")!!
            dao.updateCheckpoint("success-after-read", PlannerStatus.SUCCEEDED, "selesai", 222L)

            val changed = dao.enqueueTaskIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedCurrentStepIndex = observed.currentStepIndex,
                expectedStageChainState = observed.stageChainState,
                priority = 0,
                checkpoint = "Masuk antrean eksekusi",
                queuedAt = 333L,
                updatedAt = 444L
            )

            assertEquals(0, changed)
            val saved = dao.getTask("success-after-read")!!
            assertEquals(PlannerStatus.SUCCEEDED, saved.status)
            assertEquals(0, dao.claimQueuedTask(saved.taskId, "claim", 555L))
        } finally {
            database.close()
        }
    }

    @Test
    fun validEnqueueIsClaimedExactlyOnce() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("valid-enqueue", PlannerStatus.PLANNED))
            val observed = dao.getTask("valid-enqueue")!!

            val changed = dao.enqueueTaskIfUnchanged(
                taskId = observed.taskId,
                expectedStatus = observed.status,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedCurrentStepIndex = observed.currentStepIndex,
                expectedStageChainState = observed.stageChainState,
                priority = 0,
                checkpoint = "Masuk antrean eksekusi",
                queuedAt = 333L,
                updatedAt = 444L
            )

            assertEquals(1, changed)
            assertEquals(PlannerStatus.READY, dao.getTask("valid-enqueue")?.status)
            assertEquals(1, dao.claimQueuedTask("valid-enqueue", "claim", 555L))
            assertEquals(0, dao.claimQueuedTask("valid-enqueue", "claim-again", 666L))
        } finally {
            database.close()
        }
    }

    @Test
    fun insertIfAbsentCannotReplaceCancelledRow() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val dao = database.plannerDao()
            dao.insertOrUpdateTask(row("insert-race", PlannerStatus.CANCELLED, 222L))
            val inserted = dao.insertTaskIfAbsent(row("insert-race", PlannerStatus.READY, 333L))
            assertEquals(-1L, inserted)
            assertEquals(PlannerStatus.CANCELLED, dao.getTask("insert-race")?.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun coordinatorReturnsCancelledRowWhenCancellationWinsAfterRead() = runBlocking {
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val real = database.plannerDao()
            real.insertOrUpdateTask(row("coordinator-race"))
            var firstRead = true
            val racingDao = object : PlannerDao by real {
                override suspend fun getTask(taskId: String): PlannerEntity? {
                    val observed = real.getTask(taskId)
                    if (firstRead) {
                        firstRead = false
                        real.cancelQueuedTask(taskId, 222L)
                    }
                    return observed
                }
            }
            val coordinator = PlannerQueueCoordinator(
                plannerDao = racingDao,
                queueExecutionMutex = Mutex(),
                validateTerminalSuccess = null,
                executePlanInternal = { _, _, _, _, _, _ ->
                    PlanExecutionResult("", PlannerStatus.FAILED, "", 0, 0)
                }
            )
            val result = coordinator.enqueueTask(row("coordinator-race"), 0)
            assertEquals(PlannerStatus.CANCELLED, result.status)
            assertEquals(PlannerStatus.CANCELLED, real.getTask("coordinator-race")?.status)
        } finally {
            database.close()
        }
    }

    @Test
    fun ambiguousSixCharacterSuffixDoesNotSelectFirstApproval() {
        val first = request("aaaaaaaa-111111")
        val second = request("bbbbbb-111111")
        val match = ApprovalCommandResolver.resolveRequest(listOf(first, second), "111111")
        assertTrue(match is ApprovalRequestMatch.Ambiguous)
        assertEquals(2, (match as ApprovalRequestMatch.Ambiguous).candidates.size)
        assertEquals(ApprovalRequestStatus.PENDING, first.status)
        assertEquals(ApprovalRequestStatus.PENDING, second.status)
    }

    @Test
    fun exactFullIdStillResolvesWhenSuffixIsAmbiguous() {
        val first = request("aaaaaaaa-111111")
        val second = request("bbbbbb-111111")
        val match = ApprovalCommandResolver.resolveRequest(listOf(first, second), first.requestId)
        assertTrue(match is ApprovalRequestMatch.Single)
        assertEquals(first.requestId, (match as ApprovalRequestMatch.Single).request.requestId)
    }

    @Test
    fun packageChangeInvalidatesOldApprovalForSameTaskStep() {
        ActionApprovalManager.clearAll()
        val old = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "kirim pesan",
            taskId = "task-1",
            stepId = "step-1"
        )
        val changed = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.telegram",
            reason = "kirim pesan",
            taskId = "task-1",
            stepId = "step-1"
        )
        assertEquals(ApprovalRequestStatus.REJECTED, old.status)
        assertEquals(ApprovalRequestStatus.PENDING, changed.status)
        assertFalse(ActionApprovalManager.approve(old.requestId))
    }

    @Test
    fun rejectedApprovalCannotBeApprovedLater() {
        ActionApprovalManager.clearAll()
        val created = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "kirim pesan"
        )
        assertTrue(ActionApprovalManager.reject(created.requestId))
        assertFalse(ActionApprovalManager.approve(created.requestId))
        assertEquals(ApprovalRequestStatus.REJECTED, created.status)
        assertTrue(ActionApprovalManager.getPendingRequests().isEmpty())
    }

    @Test
    fun approvalIsSingleUse() {
        ActionApprovalManager.clearAll()
        val created = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "kirim pesan"
        )
        assertTrue(ActionApprovalManager.approve(created.requestId))
        assertFalse(ActionApprovalManager.approve(created.requestId))
        assertTrue(ActionApprovalManager.consumeApproval("clickText", "Kirim", "com.whatsapp"))
        assertFalse(ActionApprovalManager.consumeApproval("clickText", "Kirim", "com.whatsapp"))
    }

    @Test
    fun targetChangeInvalidatesApprovalLifecycle() = runBlocking {
        val dao = FakePlannerDao()
        val original = PlanStep("send", "Kirim pesan", "clickText", "Kirim")
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "task-lifecycle",
                userGoal = "Kirim pesan",
                status = PlannerStatus.WAITING_APPROVAL,
                stepsJson = PlannerEntity.serializeSteps(listOf(original)),
                currentStepIndex = 0,
                updatedAt = 111L
            )
        )
        val request = ActionApprovalRequest(
            requestId = "req-lifecycle",
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "kirim pesan",
            taskId = "task-lifecycle",
            stepId = "send"
        )
        assertTrue(ApprovalLifecyclePolicy.validate(request, dao).valid)

        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "task-lifecycle",
                userGoal = "Kirim pesan",
                status = PlannerStatus.WAITING_APPROVAL,
                stepsJson = PlannerEntity.serializeSteps(listOf(original.copy(target = "Hapus"))),
                currentStepIndex = 0,
                updatedAt = 222L
            )
        )
        assertFalse(ApprovalLifecyclePolicy.validate(request, dao).valid)
    }

    private fun request(id: String) = ActionApprovalRequest(
        requestId = id,
        action = "clickText",
        target = "Kirim",
        packageName = "com.whatsapp",
        reason = "kirim pesan"
    )
}
