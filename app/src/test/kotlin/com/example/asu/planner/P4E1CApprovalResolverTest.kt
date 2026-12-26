package com.example.asu.planner

import com.example.asu.chat.ApprovalCommandResolver
import com.example.asu.chat.ApprovalRequestMatch
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P4E1CApprovalResolverTest {
    private fun request(id: String) = ActionApprovalRequest(
        requestId = id,
        action = "clickText",
        target = "Kirim",
        packageName = "com.whatsapp",
        reason = "kirim pesan"
    )

    @Test
    fun ambiguousSuffixDoesNotSelectFirstApproval() {
        val first = request("aaaaaaaa-111111")
        val second = request("bbbbbb-111111")
        val match = ApprovalCommandResolver.resolveRequest(listOf(first, second), "111111")
        assertTrue(match is ApprovalRequestMatch.Ambiguous)
        assertEquals(2, (match as ApprovalRequestMatch.Ambiguous).candidates.size)
        assertEquals(ApprovalRequestStatus.PENDING, first.status)
        assertEquals(ApprovalRequestStatus.PENDING, second.status)
    }

    @Test
    fun exactIdWinsWhenSuffixIsAmbiguous() {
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
}
