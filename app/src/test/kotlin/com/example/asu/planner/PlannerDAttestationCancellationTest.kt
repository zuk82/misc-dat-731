package com.example.asu.planner

import android.content.Context
import androidx.room.Room
import com.example.asu.chat.ChainState
import com.example.asu.chat.StageChainCheckpointRepository
import com.example.asu.memory.AppDatabase
import com.example.asu.TaskUiActions
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AttemptRequest
import com.example.asu.policy.AuthorizationGeneration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlannerDAttestationCancellationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        AuthorizationGeneration.resetForTest()
        AttestationAuthority.resetForTest(context)
        AttestationAuthority.clock = System::currentTimeMillis
    }

    @After
    fun tearDown() {
        AttestationAuthority.resetForTest(context)
        AttestationAuthority.clock = System::currentTimeMillis
    }

    private fun request(taskId: String, stepId: String) = AttemptRequest(
        operationId = taskId,
        taskId = taskId,
        stepId = stepId,
        action = ToolRegistry.CLICK_TEXT,
        target = "Kirim",
        targetPackage = "com.example.chat",
        authorizationGeneration = AuthorizationGeneration.snapshot()
    )

    @Test
    fun uiStopRevokesEveryDOperationIdPersistedByStageChain() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = database.plannerDao()
            val previousTaskId = "planner-stage-one"
            val currentTaskId = "planner-stage-two"
            val previousRequest = request(previousTaskId, "play")
            val currentRequest = request(currentTaskId, "send")
            val previousAttempt = AttestationAuthority.beginAttempt(context, previousRequest)
                ?: error("Prior-stage D attempt was not created")
            val currentAttempt = AttestationAuthority.beginAttempt(context, currentRequest)
                ?: error("Current-stage D attempt was not created")
            val chain = ChainState(
                taskId = currentTaskId,
                goal = "Putar musik lalu kirim pesan",
                wantsContinue = true,
                stage = 2,
                repairsLeft = 1,
                checksLeft = 1,
                notes = "",
                chainId = "logical-multi-stage",
                dAttestationOperationIds = setOf(
                    "logical-multi-stage", previousTaskId, currentTaskId
                )
            )
            val step = PlanStep(
                stepId = "send",
                description = "Kirim pesan",
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                status = PlannerStatus.RUNNING,
                dispatchStarted = true,
                dAttestationAttemptId = currentAttempt.attemptId,
                dAttestationOperationId = currentTaskId,
                dAttestationTargetPackage = "com.example.chat",
                dAttestationAuthorizationGeneration = currentAttempt.authorizationGeneration
            )
            val row = PlannerEntity(
                taskId = currentTaskId,
                userGoal = chain.goal,
                status = PlannerStatus.RUNNING,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0,
                stageChainState = StageChainCheckpointRepository(dao).encode(chain)
            )
            dao.insertOrUpdateTask(row)
            assertTrue(AttestationAuthority.resumeAttempt(context, previousAttempt.attemptId, previousRequest) != null)
            assertTrue(AttestationAuthority.resumeAttempt(context, currentAttempt.attemptId, currentRequest) != null)

            val message = TaskUiActions.cancelPlannerTask(context, dao, row)
            val stopped = dao.getTask(currentTaskId)!!

            assertEquals(StopResult.PENDING.message, message)
            assertEquals(PlannerStatus.RUNNING, stopped.status)
            assertTrue(stopped.parseSteps().single().stopAfterResult)
            assertTrue("Successful revocation should retire the closed chain checkpoint", stopped.stageChainState == RETIRED_CHAIN)
            assertNull(
                "A callback for the previous stage must not revive its D attempt",
                AttestationAuthority.resumeAttempt(context, previousAttempt.attemptId, previousRequest)
            )
            assertNull(
                "A late callback for the active stage must not revive its D attempt",
                AttestationAuthority.resumeAttempt(context, currentAttempt.attemptId, currentRequest)
            )
            val scan = StageChainCheckpointRepository(dao).pendingRevocations()
            assertFalse(scan.blocked)
            assertTrue(scan.chains.isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun uiStopRevokesDClaimEvenWhenDispatchedActionMustRemainPending() = runBlocking {
        val taskId = "planner-stop-d-claim"
        val stepId = "send"
        val request = request(taskId, stepId)
        val live = AttestationAuthority.beginAttempt(context, request) ?: error("D attempt was not created")
        assertTrue(AttestationAuthority.resumeAttempt(context, live.attemptId, request) != null)

        val step = PlanStep(
            stepId = stepId,
            description = "Kirim pesan",
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            status = PlannerStatus.RUNNING,
            dispatchStarted = true,
            dAttestationAttemptId = live.attemptId,
            dAttestationOperationId = taskId,
            dAttestationTargetPackage = "com.example.chat",
            dAttestationAuthorizationGeneration = live.authorizationGeneration
        )
        val row = PlannerEntity(
            taskId = taskId,
            userGoal = "Kirim pesan test",
            status = PlannerStatus.RUNNING,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            currentStepIndex = 0
        )
        val dao = FakePlannerDao().also { it.insertOrUpdateTask(row) }

        val message = TaskUiActions.cancelPlannerTask(context, dao, row)
        val stopped = dao.getTask(taskId)!!

        assertEquals(StopResult.PENDING.message, message)
        assertEquals(PlannerStatus.RUNNING, stopped.status)
        assertTrue(stopped.parseSteps().single().stopAfterResult)
        assertNull(
            "A late async callback must not revive the stopped D attempt",
            AttestationAuthority.resumeAttempt(context, live.attemptId, request)
        )
    }
}
