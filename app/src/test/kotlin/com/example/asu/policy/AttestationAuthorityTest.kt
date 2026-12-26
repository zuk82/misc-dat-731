package com.example.asu.policy

import android.content.Context
import com.example.asu.executor.ToolRegistry
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.OneShotGrantStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Authority controls for the D attestation contract.
 *
 * Each test drives the real ledger: SQLite rows, the conditional single-use update and
 * the attempt lifecycle. Nothing here inspects a RAM-only flag, because a RAM-only
 * guarantee would not survive the process that produced it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AttestationAuthorityTest {

    private lateinit var context: Context
    private var now = 1_000_000L

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        ActionApprovalManager.clearAll()
        TaskGrantStore.clearAllForTest()
        AuthorizationGeneration.resetForTest()
        AttestationAuthority.resetForTest(context)
        now = 1_000_000L
        AttestationAuthority.clock = { now }
    }

    @After
    fun tearDown() {
        ActionApprovalManager.clearAll()
        TaskGrantStore.clearAllForTest()
        PackageRulesStore(context).resetToDefault()
        ModeStore(context).set(AsuMode.OFF)
        AttestationAuthority.resetForTest(context)
        AttestationAuthority.clock = System::currentTimeMillis
    }

    private fun attempt(
        operationId: String = "op-1",
        action: String = ToolRegistry.OPEN_APP,
        target: String = "Spotify",
        targetPackage: String? = "com.spotify.music",
        requiresPlayback: Boolean = true,
        grantId: String? = null,
        authorizationGeneration: Long = AuthorizationGeneration.snapshot()
    ): LiveAttempt = AttestationAuthority.beginAttempt(
        context,
        AttemptRequest(
            operationId = operationId,
            taskId = "task-1",
            stepId = "step-1",
            action = action,
            target = target,
            targetPackage = targetPackage,
            grantId = grantId,
            authorizationGeneration = authorizationGeneration,
            requiresPlayback = requiresPlayback
        )
    )!!

    private fun playbackProof(
        attempt: LiveAttempt,
        action: String = attempt.action,
        target: String = attempt.target,
        verifiedAt: Long = now
    ) = SingleActionProof(
        kind = ProofKind.PLAYBACK,
        attemptId = attempt.attemptId,
        operationId = attempt.operationId,
        action = action,
        target = target,
        targetPackage = "com.spotify.music",
        detail = "Orbit",
        verifiedAt = verifiedAt
    )

    private val playbackGoal = "putar lagu Orbit di Spotify"

    @Test
    fun verifiedGoalIssuesAnAttestationThatConsumesExactlyOnce() {
        val attempt = attempt()
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )
        assertNotNull(attestation)
        assertEquals("ISSUED", AttestationAuthority.statusOf(context, attestation!!.handle))

        val claims = AttestationAuthority.consume(context, attestation.handle, "e1-learning")
        assertNotNull(claims)
        assertEquals("op-1", claims!!.operationId)
        assertEquals(attempt.attemptId, claims.attemptId)
        assertEquals(AttestationAuthority.OUTCOME_VERIFIED, claims.outcome)
        assertEquals("com.spotify.music", claims.providerPackage)

        assertNull(
            "second consume must fail: replay is refused by the ledger, not by the caller",
            AttestationAuthority.consume(context, attestation.handle, "e1-learning")
        )
        assertEquals("CONSUMED", AttestationAuthority.statusOf(context, attestation.handle))
    }

    @Test
    fun aForgedHandleNeverExists() {
        attempt()
        assertNull(AttestationAuthority.consume(context, "00000000000000000000000000000000", "e1"))
    }

    @Test
    fun anUnverifiedVerdictIsNeverIssued() {
        val attempt = attempt()
        assertNull(
            "Verdict non-GOAL_VERIFIED tidak boleh menerbitkan attestation",
            AttestationAuthority.issue(context, attempt, false, null, playbackGoal)
        )
    }

    @Test
    fun aPlaybackGoalWithoutAPlaybackProofIsRefused() {
        val attempt = attempt()
        assertNull(AttestationAuthority.issue(context, attempt, true, null, playbackGoal))
    }

    @Test
    fun aProofFromAnotherAttemptIsRefused() {
        val first = attempt(operationId = "op-1")
        val second = attempt(operationId = "op-2")
        assertNull(
            AttestationAuthority.issue(context, first, true, playbackProof(second), playbackGoal)
        )
    }

    @Test
    fun aProofForAnotherTargetOrActionIsRefused() {
        val attempt = attempt()
        assertNull(
            AttestationAuthority.issue(
                context, attempt, true,
                playbackProof(attempt, target = "Musicolet"), playbackGoal
            )
        )
        assertNull(
            AttestationAuthority.issue(
                context, attempt, true,
                playbackProof(attempt, action = ToolRegistry.TAP_AT), playbackGoal
            )
        )
    }

    @Test
    fun aStaleProofIsRefused() {
        val attempt = attempt()
        val tooOld = playbackProof(attempt, verifiedAt = now - AttestationAuthority.MAX_PROOF_AGE_MS - 1)
        assertNull(AttestationAuthority.issue(context, attempt, true, tooOld, playbackGoal))

        val beforeDispatch = playbackProof(attempt, verifiedAt = attempt.dispatchedAt - 1)
        assertNull(AttestationAuthority.issue(context, attempt, true, beforeDispatch, playbackGoal))
    }

    @Test
    fun oneAttemptBacksAtMostOneAttestation() {
        val attempt = attempt()
        assertNotNull(AttestationAuthority.issue(context, attempt, true, playbackProof(attempt), playbackGoal))
        assertNull(
            "re-issuing for a closed attempt must fail",
            AttestationAuthority.issue(context, attempt, true, playbackProof(attempt), playbackGoal)
        )
    }

    @Test
    fun expiryIsEnforcedAtConsumption() {
        val attempt = attempt()
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        now = attestation.expiresAt + 1
        assertNull(AttestationAuthority.consume(context, attestation.handle, "e1"))
    }

    @Test
    fun revocationInvalidatesAnIssuedAttestation() {
        val attempt = attempt()
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        assertEquals(1, AttestationAuthority.revoke(context, "op-1", "profile changed"))
        assertNull(AttestationAuthority.consume(context, attestation.handle, "e1"))
        assertEquals("REVOKED", AttestationAuthority.statusOf(context, attestation.handle))
    }

    @Test
    fun cancellationInvalidatesIssuedAndFutureAttestations() {
        val attempt = attempt()
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        AttestationAuthority.cancel(context, "op-1", "user stopped")
        assertNull(AttestationAuthority.consume(context, attestation.handle, "e1"))

        val lateAttempt = AttestationAuthority.beginAttempt(
            context,
            AttemptRequest(
                operationId = "op-1",
                taskId = "task-1",
                stepId = "step-1",
                action = ToolRegistry.OPEN_APP,
                target = "Spotify",
                targetPackage = "com.spotify.music"
            )
        )
        assertNull("Operasi yang dibatalkan tidak boleh memulai attempt baru", lateAttempt)
    }

    @Test
    fun anUnknownAttemptHandleCannotIssue() {
        val forgedAttempt = LiveAttempt(
            "forged", "op-9", "t", "s", ToolRegistry.OPEN_APP, "Spotify", now,
            targetPackage = "com.spotify.music",
            grantId = null,
            authorizationGeneration = AuthorizationGeneration.snapshot()
        )
        assertNull(
            AttestationAuthority.issue(
                context, forgedAttempt, true, null, "buka Spotify"
            )
        )
    }

    @Test
    fun claimsCarryTheFullBindingForTheConsumer() {
        val attempt = attempt(grantId = "opaque-grant-1")
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        val claims = AttestationAuthority.consume(context, attestation.handle, "e1")!!
        assertEquals("task-1", claims.taskId)
        assertEquals("step-1", claims.stepId)
        assertEquals("opaque-grant-1", claims.grantId)
        assertEquals(attempt.authorizationGeneration, claims.authorizationGeneration)
        assertEquals(ToolRegistry.OPEN_APP, claims.action)
        assertEquals("Spotify", claims.target)
        assertEquals(AttestationAuthority.currentSessionId(), claims.sessionId)
        assertTrue(claims.evidenceDigest.isNotBlank())
        assertTrue(claims.expiresAt > claims.issuedAt)
    }


    @Test
    fun grantIdentityAndGenerationStayBoundThroughIssueAndConsume() {
        val generation = AuthorizationGeneration.snapshot()
        val attempt = attempt(grantId = "approval-opaque-7", authorizationGeneration = generation)
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        val claims = AttestationAuthority.consume(context, attestation.handle, "e1")!!
        assertEquals("approval-opaque-7", claims.grantId)
        assertEquals(generation, claims.authorizationGeneration)
    }

    @Test
    fun authorizationChangeBeforeIssueRejectsTheLiveAttempt() {
        val generation = AuthorizationGeneration.snapshot()
        val attempt = attempt(grantId = "task-grant-opaque", authorizationGeneration = generation)
        AuthorizationGeneration.advance()
        assertNull(AttestationAuthority.issue(context, attempt, true, playbackProof(attempt), playbackGoal))
    }

    @Test
    fun authorizationChangeAfterIssueRevokesBeforeConsume() {
        val generation = AuthorizationGeneration.snapshot()
        val attempt = attempt(grantId = "one-shot-opaque", authorizationGeneration = generation)
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        AuthorizationGeneration.advance()
        assertNull(AttestationAuthority.consume(context, attestation.handle, "e1"))
        assertEquals("REVOKED", AttestationAuthority.statusOf(context, attestation.handle))
    }

    @Test
    fun liveAttemptCannotBeReboundToAnotherGrant() {
        val attempt = attempt(grantId = "approval-original")
        val rebound = LiveAttempt(
            attempt.attemptId, attempt.operationId, attempt.taskId, attempt.stepId,
            attempt.action, attempt.target, attempt.dispatchedAt,
            attempt.targetPackage, "approval-other", attempt.authorizationGeneration
        )
        assertNull(AttestationAuthority.issue(context, rebound, true, playbackProof(attempt), playbackGoal))
    }

    @Test
    fun modeTransitionInvalidatesAnIssuedOneShotAuthorizationEpoch() {
        val modes = ModeStore(context)
        assertTrue(modes.set(AsuMode.OFF))
        val grantId = OneShotGrantStore(context).issue(
            action = ToolRegistry.OPEN_APP,
            target = "Spotify"
        )!!
        val beforeTransition = AuthorizationGeneration.snapshot()

        assertTrue(modes.set(AsuMode.ON))
        assertTrue(AuthorizationGeneration.snapshot() > beforeTransition)
        assertEquals(false, OneShotGrantStore(context).consume(grantId, ToolRegistry.OPEN_APP, "Spotify"))
        assertNull(OneShotGrantStore(context).issue(ToolRegistry.OPEN_APP, "Spotify"))
    }

    @Test
    fun packageRuleChangesInvalidateEarlierAuthorizationEpochs() {
        val rules = PackageRulesStore(context)
        rules.resetToDefault()
        val beforeBlock = AuthorizationGeneration.snapshot()

        assertTrue(rules.setTier("com.spotify.music", PackageRulesStore.Tier.HARD_BLOCK))
        assertTrue(AuthorizationGeneration.snapshot() > beforeBlock)

        val beforeRemoval = AuthorizationGeneration.snapshot()
        rules.removeRule("com.spotify.music")
        assertTrue(AuthorizationGeneration.snapshot() > beforeRemoval)
    }

    @Test
    fun expiringAnApprovedRequestInvalidatesItsAttestationEpoch() {
        val request = ActionApprovalRequest(
            requestId = "expired-grant-epoch",
            action = ToolRegistry.OPEN_APP,
            target = "Spotify",
            packageName = "com.spotify.music",
            reason = "expired test",
            expiresAtMs = System.currentTimeMillis() - 1L,
            status = ApprovalRequestStatus.APPROVED
        )
        val field = ActionApprovalManager::class.java.getDeclaredField("requests").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val registry = field.get(ActionApprovalManager) as java.util.concurrent.ConcurrentHashMap<String, ActionApprovalRequest>
        registry[request.requestId] = request
        val before = AuthorizationGeneration.snapshot()

        assertTrue(!ActionApprovalManager.consumeApproval(ToolRegistry.OPEN_APP, "Spotify", "com.spotify.music"))
        assertEquals(ApprovalRequestStatus.EXPIRED, request.status)
        assertTrue(AuthorizationGeneration.snapshot() > before)
    }

    @Test
    fun liveAttemptFromAnotherProcessSessionCannotIssue() {
        val attempt = attempt()
        val ledger = AttestationLedger(context)
        val values = android.content.ContentValues().apply {
            put("sessionId", "previous-process-session")
        }
        assertEquals(
            1,
            ledger.writableDatabase.update(
                "attempts", values, "attemptId = ?", arrayOf(attempt.attemptId)
            )
        )
        assertNull(AttestationAuthority.issue(context, attempt, true, playbackProof(attempt), playbackGoal))
        ledger.close()
    }

    @Test
    fun attestationFromAnotherProcessSessionIsRevokedBeforeConsume() {
        val attempt = attempt()
        val attestation = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!
        val ledger = AttestationLedger(context)
        val values = android.content.ContentValues().apply {
            put("sessionId", "previous-process-session")
        }
        assertEquals(
            1,
            ledger.writableDatabase.update(
                "attestations", values, "handle = ?", arrayOf(attestation.handle)
            )
        )

        assertNull(AttestationAuthority.consume(context, attestation.handle, "e1"))
        assertEquals("REVOKED", AttestationAuthority.statusOf(context, attestation.handle))
        ledger.close()
    }

    @Test
    fun concurrentConsumersCannotBothWin() {
        val attempt = attempt()
        val handle = AttestationAuthority.issue(
            context, attempt, true, playbackProof(attempt), playbackGoal
        )!!.handle
        val gate = java.util.concurrent.CountDownLatch(1)
        val wins = java.util.concurrent.atomic.AtomicInteger(0)
        val workers = (1..6).map { index ->
            Thread {
                gate.await()
                if (AttestationAuthority.consume(context, handle, "e$index") != null) {
                    wins.incrementAndGet()
                }
            }.apply { start() }
        }
        gate.countDown()
        workers.forEach { it.join(10_000) }
        assertEquals("Hanya satu konsumen boleh memenangkan attestation", 1, wins.get())
        assertEquals("CONSUMED", AttestationAuthority.statusOf(context, handle))
    }
}
