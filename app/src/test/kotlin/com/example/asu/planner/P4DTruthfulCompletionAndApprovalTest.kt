package com.example.asu.planner

import android.content.Context
import org.robolectric.RuntimeEnvironment
import com.example.asu.chat.ApprovalResultDisposition
import com.example.asu.chat.ChatExecutionFeedback
import com.example.asu.core.ActionEvidence
import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class P4DTruthfulCompletionAndApprovalTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @After
    fun clearApprovals() {
        ActionApprovalManager.clearAll()
    }

    @Test
    fun preparationOnlyWhatsAppPlanCannotSatisfySendGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        val preparation = listOf(
            PlanStep("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("observe", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "")
        )

        val missing = GoalCoveragePolicy.missingOutcomes(goal, preparation)
        assertTrue(missing.contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
        assertTrue(GoalCoveragePolicy.isFinalPlanIncomplete(goal, preparation, wantsContinue = false))
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "WhatsApp"))
    }

    @Test
    fun simpleOpenWhatsAppStillCompletesWithoutOutcomeGate() {
        val goal = "Buka WhatsApp"
        assertTrue(GoalCoveragePolicy.requiredOutcomes(goal).isEmpty())
        assertTrue(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "WhatsApp"))
        assertFalse(GoalCoveragePolicy.isFinalPlanIncomplete(goal, emptyList(), wantsContinue = false))
    }

    @Test
    fun colloquialPhotoGoalRequiresACaptureOutcome() {
        val goal = "Tolong fotoin benda ini"
        val required = GoalCoveragePolicy.requiredOutcomes(goal)
        assertTrue(required.contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE))
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "kamera"))
        assertTrue(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.TAP_AT, "cameraShutter"))
    }

    @Test
    fun negativeSendConstraintRejectsSendButAllowsDraft() {
        val intent = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
        val send = PlanStep("send", "Kirim", ToolRegistry.CLICK_TEXT, "Kirim")
        val draft = PlanStep("draft", "Tulis draf", ToolRegistry.TYPE_TEXT, "Halo")

        assertNotNull(IntentConstraintPolicy.violation(intent, send.action, send.target))
        assertNull(IntentConstraintPolicy.violation(intent, draft.action, draft.target))
    }

    @Test
    fun negativeOpenConstraintRejectsCanonicalCameraName() {
        val intent = RequestIntentClassifier.classify("Jangan buka kamera")
        assertNotNull(IntentConstraintPolicy.violation(intent, ToolRegistry.OPEN_APP, "Camera"))
        assertNull(IntentConstraintPolicy.violation(intent, ToolRegistry.OPEN_APP, "WhatsApp"))
    }

    @Test
    fun negativeCaptureConstraintRejectsShutterButAllowsOpeningCamera() {
        val intent = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
        assertNull(IntentConstraintPolicy.violation(intent, ToolRegistry.OPEN_APP, "kamera"))
        assertNotNull(IntentConstraintPolicy.violation(intent, ToolRegistry.TAP_AT, "cameraShutter"))
    }

    @Test
    fun approvalModeChangeCannotReopenApprovedOrConsumedAuthorization() {
        ActionApprovalManager.clearAll()
        val request = ActionApprovalManager.createRequest(
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            packageName = "com.example.diagnostic",
            reason = "diagnostic"
        )

        assertTrue(ActionApprovalManager.keepPendingIfUnchanged(request.requestId))
        assertTrue(ActionApprovalManager.approve(request.requestId))
        assertFalse(ActionApprovalManager.keepPendingIfUnchanged(request.requestId))
        assertEquals(ApprovalRequestStatus.APPROVED, request.status)

        assertTrue(ActionApprovalManager.markConsumed(request.requestId))
        assertFalse(ActionApprovalManager.keepPendingIfUnchanged(request.requestId))
        assertNull(ActionApprovalManager.getRequest(request.requestId))
        assertFalse(ActionApprovalManager.approve(request.requestId))
    }

    @Test
    fun dispatchedAndUnknownAreNotVerifiedCompletions() {
        val dispatched = ActionResult(ActionStatus.DISPATCHED, "sent to termux", action = "runTermux", target = "pwd")
        val unknown = ActionResult(ActionStatus.RESULT_UNKNOWN, "unknown", action = "clickText", target = "Kirim")
        val verified = ActionResult(ActionStatus.SUCCEEDED, "ok", action = "openApp", target = "WhatsApp")

        assertEquals(ApprovalResultDisposition.DISPATCHED, ChatExecutionFeedback.approvalDisposition(dispatched))
        assertEquals(ApprovalResultDisposition.DISPATCHED, ChatExecutionFeedback.approvalDisposition(unknown))
        assertEquals(ApprovalResultDisposition.VERIFIED, ChatExecutionFeedback.approvalDisposition(verified))

        val dispatchedMessage = ChatExecutionFeedback.approvalResult(dispatched.action, dispatched.target, dispatched)
        val unknownMessage = ChatExecutionFeedback.approvalResult(unknown.action, unknown.target, unknown)
        assertFalse(dispatchedMessage.contains("✅"))
        assertFalse(unknownMessage.contains("✅"))
        assertTrue(dispatchedMessage.contains("belum terverifikasi"))
        assertTrue(unknownMessage.contains("tidak dapat dipastikan"))
    }

    @Test
    fun duplicateAsyncCompletionPublishesOnlyOnce() = runBlocking {
        val dao = FakePlannerDao()
        val step = PlanStep("s1", "Deploy", "runTermux", "pwd", status = PlannerStatus.WAITING_RESULT)
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "p4d_async",
                userGoal = "deploy",
                status = PlannerStatus.WAITING_RESULT,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0
            )
        )
        val planner = MultiStepPlanner(dao, ActiveMemoryManager(FakeFactDao()))

        val first = planner.updateStepFromAsyncResult(
            "p4d_async",
            0,
            ActionResult(ActionStatus.SUCCEEDED, "exit code 0", action = "runTermux", target = "pwd"),
            expectedStepId = "s1"
        )
        val second = planner.updateStepFromAsyncResult(
            "p4d_async",
            0,
            ActionResult(ActionStatus.SUCCEEDED, "late duplicate", action = "runTermux", target = "pwd"),
            expectedStepId = "s1"
        )

        assertNotNull(first)
        assertEquals(PlannerStatus.READY, first?.status)
        assertNull(second)
    }

    @Test
    fun cancelledTaskNeverDispatchesAtFinalBoundary() = runBlocking {
        val dao = FakePlannerDao()
        val step = PlanStep("s1", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim", status = PlannerStatus.PLANNED)
        val task = PlannerEntity(
            taskId = "p4d_cancelled",
            userGoal = "Kirim pesan",
            status = PlannerStatus.CANCELLED,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            currentStepIndex = 0
        )
        dao.insertOrUpdateTask(task)
        val planner = MultiStepPlanner(dao, ActiveMemoryManager(FakeFactDao()))
        val dispatchCount = AtomicInteger(0)
        planner.actionDispatchOverride = { action, target, _, _, _, _, _, _ ->
            dispatchCount.incrementAndGet()
            ActionResult(ActionStatus.SUCCEEDED, "should not run", action = action, target = target)
        }

        val result = planner.executePlan(task, context)

        assertEquals(PlannerStatus.CANCELLED, result.status)
        assertEquals(0, dispatchCount.get())
    }

    @Test
    fun staleApprovalCannotBindToCancelledPlannerTask() = runBlocking {
        val dao = FakePlannerDao()
        val step = PlanStep("s1", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim", status = PlannerStatus.PLANNED)
        val task = PlannerEntity(
            taskId = "p4d_stale",
            userGoal = "Kirim pesan",
            status = PlannerStatus.CANCELLED,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            currentStepIndex = 0
        )
        dao.insertOrUpdateTask(task)
        val request = ActionApprovalRequest(
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            packageName = "com.example.diagnostic",
            reason = "diagnostic",
            taskId = task.taskId,
            stepId = "s1"
        )

        val validation = ApprovalLifecyclePolicy.validate(
            request = request,
            plannerDao = dao,
            expectedStatus = ApprovalRequestStatus.PENDING
        )

        assertFalse(validation.valid)
        assertNotEquals("", validation.reason)
    }
    @Test
    fun timeoutIsUncertainButUnrelatedEvidenceDoesNotProveDispatch() {
        val timedOut = ActionResult(
            ActionStatus.TIMED_OUT, "Batas waktu tercapai", action = "clickText", target = "Kirim"
        )
        // Synthetic mismatch retained as a negative control: this Termux evidence
        // belongs to another task/step and is not evidence for a clickText action.
        val mismatchedEvidence = ActionResult(
            ActionStatus.FAILED,
            "Panggilan gagal sebelum pengiriman terbukti",
            action = "clickText",
            target = "Kirim",
            evidence = ActionEvidence.TermuxTargetState(
                taskId = "task-b",
                stepId = "step-b",
                targetIdentity = "target-b",
                probeKind = "test",
                before = null,
                after = null,
                actionAt = 1L,
                observedAt = 2L
            )
        )
        val failedWithoutEvidence = ActionResult(
            ActionStatus.FAILED, "Gagal sebelum dispatch", action = "clickText", target = "Kirim"
        )

        assertEquals(ApprovalResultDisposition.DISPATCHED, ChatExecutionFeedback.approvalDisposition(timedOut))
        assertEquals(ApprovalResultDisposition.FAILED, ChatExecutionFeedback.approvalDisposition(mismatchedEvidence))
        assertEquals(ApprovalResultDisposition.FAILED, ChatExecutionFeedback.approvalDisposition(failedWithoutEvidence))
        assertFalse(ChatExecutionFeedback.approvalResult(timedOut.action, timedOut.target, timedOut).contains("✅"))
        assertFalse(ChatExecutionFeedback.approvalResult(mismatchedEvidence.action, mismatchedEvidence.target, mismatchedEvidence).contains("✅"))
    }

}
