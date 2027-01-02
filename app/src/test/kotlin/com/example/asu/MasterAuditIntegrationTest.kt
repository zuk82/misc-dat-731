package com.example.asu

import com.example.asu.glow.AsuVisualState
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.trigger.ShakePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterAuditIntegrationTest {

    @Test
    fun testShakePolicyInAllModes() {
        // Mode ON: Shake active even when screen is OFF (Section 3.1)
        assertTrue(
            "Shake must run in ON mode even when screen is off",
            ShakePolicy.shouldRun(
                mode = AsuMode.ON,
                shakeOn = true,
                screenOn = false,
                taskRunning = false
            )
        )

        // Mode ON: Shake inactive if user explicitly turned shake toggle OFF
        assertFalse(
            "Shake should not run if shakeOn is false",
            ShakePolicy.shouldRun(
                mode = AsuMode.ON,
                shakeOn = false,
                screenOn = false,
                taskRunning = false
            )
        )

        // Mode MONITOR: Shake active during idle/standby
        assertTrue(
            "Shake should run in MONITOR mode when shakeOn is true",
            ShakePolicy.shouldRun(
                mode = AsuMode.MONITOR,
                shakeOn = true,
                screenOn = true,
                taskRunning = false
            )
        )

        // Mode OFF: Shake strictly disabled
        assertFalse(
            "Shake should NEVER run in OFF mode",
            ShakePolicy.shouldRun(
                mode = AsuMode.OFF,
                shakeOn = true,
                screenOn = true,
                taskRunning = false
            )
        )
    }

    @Test
    fun testActionApprovalRequestTaskCorrelation() {
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "pkg update",
            packageName = "com.termux",
            reason = "Update packages",
            details = "full upgrade",
            taskId = "task_9912",
            stepId = "step_3"
        )

        assertEquals("task_9912", req.taskId)
        assertEquals("step_3", req.stepId)
        assertEquals("runTermux", req.action)
        assertEquals("com.termux", req.packageName)
        assertEquals(ApprovalRequestStatus.PENDING, req.status)

        val retrieved = ActionApprovalManager.getRequest(req.requestId)
        assertNotNull(retrieved)
        assertEquals("task_9912", retrieved?.taskId)
        assertEquals("step_3", retrieved?.stepId)
    }

    @Test
    fun testActiveMemoryProvenanceLegacyUnverified() {
        assertEquals("LEGACY_UNVERIFIED", ActiveMemoryManager.Provenance.LEGACY_UNVERIFIED)
        assertEquals("USER_STATED", ActiveMemoryManager.Provenance.USER_STATED)
        assertEquals("ACTION_OBSERVED", ActiveMemoryManager.Provenance.ACTION_OBSERVED)
        assertEquals("INFERENCE", ActiveMemoryManager.Provenance.INFERENCE)

        assertEquals("VERIFIED", ActiveMemoryManager.Verification.VERIFIED)
        assertEquals("UNVERIFIED", ActiveMemoryManager.Verification.UNVERIFIED)
    }

    @Test
    fun testGlowVisualStatesCompleteness() {
        val states = AsuVisualState.values().map { it.name }.toSet()
        val expectedStates = setOf(
            "IDLE",
            "LISTENING",
            "THINKING",
            "PLANNING",
            "EXECUTING",
            "SPEAKING",
            "SUCCEEDED",
            "FAILED",
            "WAITING_APPROVAL"
        )
        for (expected in expectedStates) {
            assertTrue("State $expected must exist in AsuVisualState", states.contains(expected))
        }
    }
}
