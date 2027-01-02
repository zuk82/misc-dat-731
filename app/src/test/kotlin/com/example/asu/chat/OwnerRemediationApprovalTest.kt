package com.example.asu.chat

import android.app.Application
import android.app.KeyguardManager
import android.os.PowerManager
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * CP-08D-OR1-R1 F-02: the approval is a single-use, short-lived, signed ticket bound to the task,
 * the evidence digest and the active profile/session. A caller-supplied boolean is not authority.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class OwnerRemediationApprovalTest {
    private val owner by lazy {
        org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
    }

    @org.junit.After
    fun closeOwner() { owner.close() }


    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val taskId = "task-123"
    private val digest = "a".repeat(64)

    private fun device(interactive: Boolean = true, locked: Boolean = false) {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(interactive)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)
    }

    private fun scope(): ChatHistoryScope = requireNotNull(UserPrefs(app).currentChatHistoryScope())

    private fun issue(
        confirmation: String = taskId,
        resumed: Boolean = true,
        boundDigest: String = digest,
        scope: ChatHistoryScope? = scope()
    ) = OwnerRemediationApproval.request(
        context = app,
        taskId = taskId,
        evidenceSha256 = boundDigest,
        typedConfirmation = confirmation,
        activity = (if (resumed) owner else owner.pause()).get(),
        scope = scope
    )

    private fun ticket(): OwnerApprovalTicket =
        (issue() as OwnerRemediationApproval.Issue.Issued).ticket

    private fun verify(
        ticket: OwnerApprovalTicket?,
        task: String = taskId,
        evidence: String = digest,
        now: Long = System.currentTimeMillis()
    ) = OwnerRemediationApproval.verify(app, ticket, task, evidence, now)

    @Test
    fun frontmostUnlockedOwnerWithExactConfirmationGetsATicket() {
        device()
        val verdict = verify(ticket())
        assertEquals(OwnerRemediationApproval.Verdict.Valid, verdict)
    }

    @Test
    fun backgroundActivityCannotObtainATicket() {
        device()
        val issue = issue(resumed = false)
        assertTrue(issue is OwnerRemediationApproval.Issue.Rejected)
    }

    @Test
    fun lockedOrNonInteractiveDeviceCannotObtainATicket() {
        device(locked = true)
        assertTrue(issue() is OwnerRemediationApproval.Issue.Rejected)
        device(interactive = false)
        assertTrue(issue() is OwnerRemediationApproval.Issue.Rejected)
    }

    @Test
    fun wrongConfirmationCannotObtainATicket() {
        device()
        assertTrue(issue(confirmation = "task-12") is OwnerRemediationApproval.Issue.Rejected)
        assertTrue(issue(confirmation = "TASK-123") is OwnerRemediationApproval.Issue.Rejected)
        assertTrue(issue(confirmation = "  ") is OwnerRemediationApproval.Issue.Rejected)
    }

    @Test
    fun surroundingWhitespaceFromTypingIsAccepted() {
        device()
        val issued = issue(confirmation = " task-123 ")
        assertTrue(issued is OwnerRemediationApproval.Issue.Issued)
    }

    @Test
    fun thereIsNoAuthorityWithoutATicket() {
        device()
        val verdict = OwnerRemediationApproval.verify(app, null, taskId, digest)
        assertTrue(verdict is OwnerRemediationApproval.Verdict.Invalid)
    }

    @Test
    fun ticketIsSingleUse() {
        device()
        val issued = ticket()
        assertEquals(OwnerRemediationApproval.Verdict.Valid, verify(issued))
        val replay = verify(issued)
        assertTrue("a replayed ticket must be refused", replay is OwnerRemediationApproval.Verdict.Invalid)
    }

    @Test
    fun ticketExpires() {
        device()
        val issued = ticket()
        val late = verify(issued, now = issued.expiresAt + 1)
        assertTrue(late is OwnerRemediationApproval.Verdict.Invalid)
        assertTrue((late as OwnerRemediationApproval.Verdict.Invalid).reason.contains("kedaluwarsa"))
    }

    @Test
    fun ticketIsBoundToTheTaskAndEvidence() {
        device()
        assertTrue(verify(ticket(), task = "other-task") is OwnerRemediationApproval.Verdict.Invalid)
        assertTrue(verify(ticket(), evidence = "b".repeat(64)) is OwnerRemediationApproval.Verdict.Invalid)
    }

    @Test
    fun forgedTicketIsRefused() {
        device()
        val issued = ticket()
        val forged = issued.copy(issuedAt = issued.issuedAt - 60_000, expiresAt = issued.expiresAt + 60_000)
        assertTrue(
            "a ticket whose claims were edited must fail signature verification",
            verify(forged) is OwnerRemediationApproval.Verdict.Invalid
        )
    }

    @Test
    fun changingTheProfileVoidsTheApproval() {
        device()
        val atConfirmation = scope()
        val issued = (issue(scope = atConfirmation) as OwnerRemediationApproval.Issue.Issued).ticket

        // The owner switches profile before the destructive step runs.
        app.getSharedPreferences("asu_user_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("chat_history_profile_id", java.util.UUID.randomUUID().toString())
            .commit()

        val verdict = verify(issued)
        assertTrue("a stale approval from another profile must be refused",
            verdict is OwnerRemediationApproval.Verdict.Invalid)
    }

    @Test
    fun lockingTheDeviceAfterConfirmationVoidsTheApproval() {
        device()
        val issued = ticket()
        device(locked = true)
        assertTrue(verify(issued) is OwnerRemediationApproval.Verdict.Invalid)
    }

    @Test
    fun actorRecordIsPseudonymousAndStable() {
        val actor = OwnerRemediationApproval.actorFor(scope())
        assertTrue("the actor label must not contain the raw profile id", !actor.contains(scope().profileId))
        assertTrue(actor.startsWith(OwnerRemediationApproval.ACTOR))
        assertEquals(actor, OwnerRemediationApproval.actorFor(scope()))
        assertEquals(OwnerRemediationApproval.ACTOR, OwnerRemediationApproval.actorFor(null))
        assertNotEquals(OwnerRemediationApproval.actorFor(null), actor)
    }

    @Test
    fun missingOwnerAndBlankTaskCannotAuthorize() {
        device()
        assertTrue(OwnerRemediationApproval.request(app, " ", digest, " ", owner.get(), scope())
            is OwnerRemediationApproval.Issue.Rejected)
        val prefs = UserPrefs(app)
        try {
            assertTrue(prefs.setChatHistoryContextPermission(false))
            assertTrue(issue(scope = null) is OwnerRemediationApproval.Issue.Rejected)
        } finally {
            prefs.setChatHistoryContextPermission(true)
        }
    }

    @Test
    fun expirationBoundaryPauseAndSessionRotationInvalidateTickets() {
        device()
        val issued = ticket()
        assertEquals(120_000L, issued.expiresAt - issued.issuedAt)
        assertTrue(verify(issued, now = issued.expiresAt) is OwnerRemediationApproval.Verdict.Invalid)
        val stale = ticket()
        assertTrue(UserPrefs(app).rotateChatHistorySession())
        assertTrue(verify(stale) is OwnerRemediationApproval.Verdict.Invalid)
        val paused = ticket()
        owner.pause()
        assertTrue(verify(paused) is OwnerRemediationApproval.Verdict.Invalid)
    }
}
