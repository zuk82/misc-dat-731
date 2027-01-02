package com.example.asu.chat

import com.example.asu.core.ActionEvidence
import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * K06/K12 classifier and authorization-finalization checks.
 *
 * The classifier is shared by the chat command handler and the notification
 * receiver. Evidence is not a dispatch signal by itself: a result must carry a
 * status that says the external operation may have started.
 */
@RunWith(RobolectricTestRunner::class)
class K06K12ApprovalVerificationTest {

    @After
    fun clearApprovals() {
        ActionApprovalManager.clearAll()
    }

    @Test
    fun timeoutIsUncertainButNeverSuccess() {
        val result = ActionResult(
            ActionStatus.TIMED_OUT,
            "Batas waktu tercapai",
            action = ToolRegistry.RUN_TERMUX,
            target = "echo test"
        )

        assertEquals(ApprovalResultDisposition.DISPATCHED, ChatExecutionFeedback.approvalDisposition(result))
        val message = ChatExecutionFeedback.approvalResult(result.action, result.target, result)
        assertFalse(message.contains("✅"))
        assertTrue(message.contains("melewati batas waktu"))
    }

    @Test
    fun unrelatedEvidenceOnFailedResultCannotAuthorizeConsumption() {
        val result = ActionResult(
            ActionStatus.FAILED,
            "Panggilan gagal sebelum pengiriman",
            action = ToolRegistry.CLICK_TEXT,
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

        assertEquals(ApprovalResultDisposition.FAILED, ChatExecutionFeedback.approvalDisposition(result))
        assertFalse(ChatExecutionFeedback.approvalResult(result.action, result.target, result).contains("✅"))
    }

    @Test
    fun succeededCameraCaptureRemainsVerified() {
        val result = ActionResult(
            ActionStatus.SUCCEEDED,
            "MediaStore mencatat gambar baru",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter",
            evidence = ActionEvidence.CameraCapture(
                taskId = "task-camera",
                stepId = "step-camera",
                mediaStoreRowId = 42L,
                actionAt = 100L,
                observedAt = 101L
            )
        )

        assertEquals(ApprovalResultDisposition.VERIFIED, ChatExecutionFeedback.approvalDisposition(result))
        assertTrue(ChatExecutionFeedback.approvalResult(result.action, result.target, result).contains("✅"))
    }

    @Test
    fun statusMatrixNeverUpgradesFailureOrUncertaintyToSuccess() {
        val expected = mapOf(
            ActionStatus.SUCCEEDED to ApprovalResultDisposition.VERIFIED,
            ActionStatus.DISPATCHED to ApprovalResultDisposition.DISPATCHED,
            ActionStatus.RESULT_UNKNOWN to ApprovalResultDisposition.DISPATCHED,
            ActionStatus.TIMED_OUT to ApprovalResultDisposition.DISPATCHED,
            ActionStatus.REJECTED to ApprovalResultDisposition.FAILED,
            ActionStatus.NEED_APPROVAL to ApprovalResultDisposition.FAILED,
            ActionStatus.DISPATCH_FAILED to ApprovalResultDisposition.FAILED,
            ActionStatus.FAILED to ApprovalResultDisposition.FAILED
        )
        for ((status, disposition) in expected) {
            val result = ActionResult(
                status,
                "matrix $status",
                action = ToolRegistry.RUN_TERMUX,
                target = "echo matrix",
                evidence = null
            )
            assertEquals("status=$status", disposition, ChatExecutionFeedback.approvalDisposition(result))
            if (status != ActionStatus.SUCCEEDED) {
                assertFalse("status=$status", ChatExecutionFeedback.approvalResult(result.action, result.target, result).contains("✅"))
            }
        }
    }

    @Test
    fun approvalConsumesAtMostOnce() {
        val request = ActionApprovalManager.createRequest(
            action = ToolRegistry.RUN_TERMUX,
            target = "echo one",
            packageName = "com.termux",
            reason = "K06/K12 synthetic test"
        )
        assertTrue(ActionApprovalManager.approve(request.requestId))

        assertTrue(ActionApprovalManager.markConsumed(request.requestId))
        assertFalse(ActionApprovalManager.markConsumed(request.requestId))
        assertEquals(ApprovalRequestStatus.CONSUMED, request.status)
        assertNull(ActionApprovalManager.getRequest(request.requestId))
    }

    @Test
    fun rejectionFinalizesAtMostOnceAndCannotBeApprovedLater() {
        val request = ActionApprovalManager.createRequest(
            action = ToolRegistry.RUN_TERMUX,
            target = "echo two",
            packageName = "com.termux",
            reason = "K06/K12 synthetic test"
        )
        assertTrue(ActionApprovalManager.approve(request.requestId))

        assertTrue(ActionApprovalManager.markRejected(request.requestId))
        assertFalse(ActionApprovalManager.markRejected(request.requestId))
        assertEquals(ApprovalRequestStatus.REJECTED, request.status)
        assertFalse(ActionApprovalManager.approve(request.requestId))
        assertNull(ActionApprovalManager.getRequest(request.requestId))
    }

    @Test
    fun mismatchedTargetDoesNotConsumeApproval() {
        val request = ActionApprovalManager.createRequest(
            action = ToolRegistry.RUN_TERMUX,
            target = "echo allowed",
            packageName = "com.termux",
            reason = "K06/K12 synthetic test"
        )
        assertTrue(ActionApprovalManager.approve(request.requestId))

        assertFalse(ActionApprovalManager.consumeApproval(ToolRegistry.RUN_TERMUX, "echo other", "com.termux"))
        assertEquals(ApprovalRequestStatus.APPROVED, request.status)
        assertTrue(ActionApprovalManager.consumeApproval(ToolRegistry.RUN_TERMUX, "echo allowed", "com.termux"))
        assertFalse(ActionApprovalManager.consumeApproval(ToolRegistry.RUN_TERMUX, "echo allowed", "com.termux"))
    }
}
