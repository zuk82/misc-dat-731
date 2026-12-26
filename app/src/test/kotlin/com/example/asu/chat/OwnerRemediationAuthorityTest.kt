package com.example.asu.chat

import android.app.Application
import android.app.KeyguardManager
import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * CP-08D-OR1: remediation authority composes the app's existing runtime authority.
 *
 * No new credential is invented: the owner is a human operating an unlocked device through the
 * foreground Activity, and the destructive step additionally requires the exact task ID.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class OwnerRemediationAuthorityTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun unlock(interactive: Boolean = true, locked: Boolean = false) {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(interactive)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)
    }

    private fun authorize(
        taskId: String = "task-123",
        confirmation: String = "task-123",
        foreground: Boolean = true
    ) = OwnerRemediationAuthority.authorize(app, taskId, confirmation, foreground)

    @Test
    fun unlockedForegroundOwnerWithExactConfirmationIsAuthorized() {
        unlock()
        assertEquals(OwnerRemediationAuthority.Verdict.Authorized, authorize())
    }

    @Test
    fun backgroundActionIsRejected() {
        unlock()
        val verdict = authorize(foreground = false)
        assertTrue(verdict is OwnerRemediationAuthority.Verdict.Rejected)
    }

    @Test
    fun lockedDeviceIsRejected() {
        unlock(locked = true)
        val verdict = authorize()
        assertTrue("a locked device cannot remediate", verdict is OwnerRemediationAuthority.Verdict.Rejected)
        assertTrue((verdict as OwnerRemediationAuthority.Verdict.Rejected).reason.contains("Buka kunci"))
    }

    @Test
    fun nonInteractiveScreenIsRejected() {
        unlock(interactive = false)
        assertTrue(authorize() is OwnerRemediationAuthority.Verdict.Rejected)
    }

    @Test
    fun wrongOrBlankConfirmationIsRejected() {
        unlock()
        assertTrue(authorize(confirmation = "task-12") is OwnerRemediationAuthority.Verdict.Rejected)
        assertTrue(authorize(confirmation = "  ") is OwnerRemediationAuthority.Verdict.Rejected)
        assertTrue(authorize(confirmation = "TASK-123") is OwnerRemediationAuthority.Verdict.Rejected)
    }

    @Test
    fun blankTaskIdIsRejected() {
        unlock()
        assertTrue(authorize(taskId = "", confirmation = "") is OwnerRemediationAuthority.Verdict.Rejected)
    }

    @Test
    fun surroundingWhitespaceFromTypingIsTolerated() {
        unlock()
        assertEquals(OwnerRemediationAuthority.Verdict.Authorized, authorize(confirmation = " task-123 "))
    }
}
