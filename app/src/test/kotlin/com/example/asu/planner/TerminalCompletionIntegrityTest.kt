package com.example.asu.planner

import android.app.Application
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.memory.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class TerminalCompletionIntegrityTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "terminal-integrity-${System.nanoTime()}.db"
    private lateinit var database: AppDatabase
    private lateinit var planner: MultiStepPlanner

    @Before
    fun setUp() {
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        planner = MultiStepPlanner(database.plannerDao())
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(databaseName)
    }

    private fun step(
        id: String,
        action: String = ToolRegistry.OPEN_APP,
        target: String = "WhatsApp",
        status: String = PlannerStatus.SUCCEEDED
    ) = PlanStep(
        stepId = id,
        description = "Step $id",
        action = action,
        target = target,
        status = status
    )

    private fun task(
        taskId: String,
        steps: List<PlanStep>,
        goal: String = "Buka WhatsApp"
    ) = PlannerEntity(
        taskId = taskId,
        userGoal = goal,
        status = PlannerStatus.SUCCEEDED,
        stepsJson = PlannerEntity.serializeSteps(steps),
        currentStepIndex = steps.size,
        createdAt = 1L,
        updatedAt = 1L,
        queuedAt = 1L
    )

    private fun assertRejected(
        task: PlannerEntity,
        expectedMessagePart: String,
        preserveExactPayload: Boolean = true
    ) = runBlocking {
        database.plannerDao().insertOrUpdateTask(task)
        val result = planner.validateTerminalSuccess(task, context)
        assertNotNull("Terminal contradiction must be rejected: ${task.stepsJson}", result)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, result!!.status)
        assertFalse("Rejected terminal row cannot be goal-verified", result.goalVerified)
        assertNotEquals(GoalExecutionState.GOAL_VERIFIED, result.goalState)
        assertEquals(
            "Persisted status must be downgraded",
            PlannerStatus.RESULT_UNKNOWN,
            database.plannerDao().getTask(task.taskId)?.status
        )
        assertTrue(
            "Reconciliation must explain the rejection: ${result.message}",
            result.message.contains(expectedMessagePart)
        )
        val saved = database.plannerDao().getTask(task.taskId)!!
        if (preserveExactPayload) {
            assertTrue("Original step payload must be preserved", saved.stepsJson == task.stepsJson)
        } else {
            assertNotNull("Reconciled step graph must remain parseable", saved.parseStepsStrict())
            assertEquals(
                "Reconciliation must not drop mandatory steps",
                task.parseStepsStrict()?.size,
                saved.parseStepsStrict()?.size
            )
        }
    }

    @Test
    fun succeededTaskWithPlannedStepIsRejected() = runBlocking {
        assertRejected(
            task("b01", listOf(step("s1"), step("s2", status = PlannerStatus.PLANNED))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithRunningStepIsRejected() = runBlocking {
        assertRejected(
            task("b02", listOf(step("s1"), step("s2", status = PlannerStatus.RUNNING))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithWaitingApprovalStepIsRejected() = runBlocking {
        assertRejected(
            task("b03", listOf(step("s1"), step("s2", status = PlannerStatus.WAITING_APPROVAL))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithWaitingResultStepIsRejected() = runBlocking {
        assertRejected(
            task("b04", listOf(step("s1"), step("s2", status = PlannerStatus.WAITING_RESULT))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithResultUnknownStepIsRejected() = runBlocking {
        assertRejected(
            task("b05", listOf(step("s1"), step("s2", status = PlannerStatus.RESULT_UNKNOWN))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithFailedStepIsRejected() = runBlocking {
        assertRejected(
            task("b06", listOf(step("s1"), step("s2", status = PlannerStatus.FAILED))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithCancelledOrBlockedStepIsRejected() = runBlocking {
        assertRejected(
            task("b07a", listOf(step("s1"), step("s2", status = PlannerStatus.CANCELLED))),
            "langkah wajib belum selesai"
        )
        assertRejected(
            task("b07b", listOf(step("s1"), step("s2", status = PlannerStatus.BLOCKED))),
            "langkah wajib belum selesai"
        )
    }

    @Test
    fun succeededTaskWithMalformedGraphIsRejected() = runBlocking {
        val malformed = task("b08", listOf(step("s1"))).copy(stepsJson = "[]")
        database.plannerDao().insertOrUpdateTask(malformed)
        val result = planner.validateTerminalSuccess(malformed, context)
        assertNotNull(result)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, result!!.status)
        assertFalse(result.goalVerified)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, database.plannerDao().getTask("b08")?.status)
        assertTrue("Malformed graph must be explained", result.message.contains("struktur rencana"))
    }

    @Test
    fun allStepsSuccessfulButRequiredOutcomeEvidenceMissingIsRejected() = runBlocking {
        val goal = "Kirim pesan test ke self dari wa"
        val steps = listOf(
            step("conversation", ToolRegistry.CLICK_TEXT, "Self"),
            step("body", ToolRegistry.TYPE_TEXT, "test"),
            step("send", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertRejected(
            task("b09", steps, goal),
            "bukti hasil terminal",
            preserveExactPayload = false
        )
    }

    @Test
    fun allRequiredStepsAndEvidenceValidIsAccepted() = runBlocking {
        val goal = "Kirim pesan test ke self dari wa"
        val taskId = "b10"
        val steps = listOf(
            step("conversation", ToolRegistry.CLICK_TEXT, "Self"),
            step("body", ToolRegistry.TYPE_TEXT, "test"),
            evidencedSend(taskId, goal)
        )
        val valid = task(taskId, steps, goal)
        database.plannerDao().insertOrUpdateTask(valid)
        val result = planner.validateTerminalSuccess(valid, context)
        assertNull("Fresh correlated evidence must satisfy terminal validation", result)
    }

    @Test
    fun resumeAndQueueRejectContradictoryTerminalState() = runBlocking {
        val contradictory = task("b11", listOf(step("s1"), step("s2", status = PlannerStatus.PLANNED)))
        database.plannerDao().insertOrUpdateTask(contradictory)

        val resumed = planner.resumeTask("b11", context)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, resumed.status)
        assertFalse(resumed.goalVerified)

        database.plannerDao().insertOrUpdateTask(contradictory)
        val queued = planner.executeQueuedPlan(contradictory, context)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, queued.status)
        assertFalse(queued.goalVerified)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, database.plannerDao().getTask("b11")?.status)
    }

    @Test
    fun invalidTerminalReconciliationDoesNotReplayActionsOrOverwriteNewerCancellation() = runBlocking {
        val fakeDao = FakePlannerDao()
        val fakePlanner = MultiStepPlanner(fakeDao)
        val dispatched = mutableListOf<String>()
        fakePlanner.actionDispatchOverride = { action, target, _, _, _, stepId, _, _ ->
            dispatched.add(stepId)
            ActionResult(ActionStatus.SUCCEEDED, "ok", action = action, target = target)
        }
        val contradictory = task("b12", listOf(step("s1"), step("s2", status = PlannerStatus.PLANNED)))
        fakeDao.insertOrUpdateTask(contradictory)
        fakeDao.beforeTerminalCas = {
            fakeDao.tasks["b12"] = fakeDao.tasks["b12"]!!.copy(
                status = PlannerStatus.CANCELLED,
                updatedAt = 2L,
                checkpoint = "Dibatalkan oleh pengguna"
            )
        }

        val result = fakePlanner.validateTerminalSuccess(contradictory, context)

        assertEquals("Newer cancellation must win", PlannerStatus.CANCELLED, result?.status)
        assertFalse(result?.goalVerified ?: true)
        assertEquals(PlannerStatus.CANCELLED, fakeDao.getTask("b12")?.status)
        assertTrue("Terminal validation must not dispatch external actions", dispatched.isEmpty())
    }

    private fun evidencedSend(taskId: String, goal: String): PlanStep {
        val base = PlanStep(
            stepId = "send",
            description = "Kirim pesan",
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            verifyText = "Pesan terkirim",
            status = PlannerStatus.SUCCEEDED
        )
        val now = System.currentTimeMillis()
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = base,
            priorSteps = listOf(
                PlanStep("conversation", "Pilih chat", ToolRegistry.CLICK_TEXT, "Self"),
                PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test")
            ),
            preActionLines = listOf("[com.whatsapp] Self", "[com.whatsapp] test", "[com.whatsapp] Kirim"),
            postActionLines = listOf("[com.whatsapp] Self: test — Pesan terkirim"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        return base.copy(
            result = "Klik telah dikirim (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
    }
}
