package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.ProofKind
import com.example.asu.policy.SingleActionProof
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cross-channel goal rule: CHAT/ONE_SHOT single actions must reach the same verdict
 * as the planner for the same goal. Dispatched preparation is never goal success.
 */
class GoalOutcomeGateTest {

    private fun success(action: String, target: String, packageName: String? = null) =
        ActionResult(ActionStatus.SUCCEEDED, "ok", action = action, target = target, packageName = packageName)

    private fun playbackProof(
        attemptId: String = "attempt-1",
        operationId: String = "op-1",
        action: String,
        target: String,
        packageName: String? = "com.spotify.music",
        verifiedAt: Long = System.currentTimeMillis()
    ) = SingleActionProof(
        kind = ProofKind.PLAYBACK,
        attemptId = attemptId,
        operationId = operationId,
        action = action,
        target = target,
        targetPackage = packageName,
        detail = "Orbit",
        verifiedAt = verifiedAt
    )

    @Test
    fun whatsAppDraftOrOpenIsNotProofThatTheMessageWasSent() {
        val goal = "kirim pesan halo ke Ari"
        val opened = GoalOutcomeGate.assessSingleAction(
            goal = goal,
            action = ToolRegistry.OPEN_APP,
            target = "WhatsApp",
            details = "",
            result = success(ToolRegistry.OPEN_APP, "WhatsApp", "com.whatsapp")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, opened.verification)
        assertEquals(ActionStatus.RESULT_UNKNOWN, opened.result.status)
        assertFalse(opened.goalVerified)

        val handoff = GoalOutcomeGate.assessSingleAction(
            goal = goal,
            action = ToolRegistry.OPEN_URI,
            target = "https://wa.me/628123456789?text=halo",
            details = "",
            result = success(ToolRegistry.OPEN_URI, "https://wa.me/1", "com.whatsapp"),
            foreground = com.example.asu.observe.ScreenDigest("com.whatsapp", emptyList())
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, handoff.verification)
        assertFalse(handoff.goalVerified)
    }

    @Test
    fun typedDraftIsNotProofThatTheMessageWasSent() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "kirim pesan halo ke Ari",
            action = ToolRegistry.TYPE_TEXT,
            target = "halo",
            details = "",
            result = success(ToolRegistry.TYPE_TEXT, "halo")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, verdict.verification)
        assertEquals(ActionStatus.RESULT_UNKNOWN, verdict.result.status)
    }

    @Test
    fun commitControlClickIsNotProofThatTheChangeCommitted() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "hapus file laporan.txt",
            action = ToolRegistry.CLICK_TEXT,
            target = "Hapus",
            details = "",
            result = success(ToolRegistry.CLICK_TEXT, "Hapus")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, verdict.verification)
        assertEquals(ActionStatus.RESULT_UNKNOWN, verdict.result.status)
        assertTrue(verdict.result.message.contains("tidak dapat dipastikan"))
    }

    @Test
    fun cameraGestureWithoutCorrelatedMediaStoreRowIsNotProof() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "ambil foto sekarang",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter",
            details = "",
            result = success(ToolRegistry.TAP_AT, "cameraShutter")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, verdict.verification)
        assertEquals(ActionStatus.RESULT_UNKNOWN, verdict.result.status)
    }

    @Test
    fun cameraGoalIsVerifiedByACorrelatedMediaStoreEvidence() {
        val evidence = ActionEvidence.CameraCapture(
            taskId = "single-action",
            stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
            mediaStoreRowId = 42L,
            actionAt = 1_000L,
            observedAt = 1_500L
        )
        val result = success(ToolRegistry.TAP_AT, "cameraShutter").copy(evidence = evidence)
        // The proof must come from the evidence policy that validated the row.
        val proof = OutcomeEvidencePolicy.cameraProof(
            goal = "ambil foto sekarang",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter",
            result = result,
            attemptId = "attempt-1",
            operationId = "op-1"
        )
        assertNotNull("Verifier harus menerbitkan proof kamera", proof)
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "ambil foto sekarang",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter",
            details = "",
            result = result,
            proof = proof
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, verdict.verification)
        assertTrue(verdict.goalVerified)

        val withoutProof = GoalOutcomeGate.assessSingleAction(
            goal = "ambil foto sekarang",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter",
            details = "",
            result = result
        )
        assertEquals(
            "Evidence tanpa proof dari verifier tidak boleh menaikkan tujuan",
            GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, withoutProof.verification
        )
    }

    @Test
    fun uriHandoffIsOnlyActionLevelUntilTheTargetAppIsObserved() {
        val unobserved = GoalOutcomeGate.assessSingleAction(
            goal = "buka https://example.com/artikel",
            action = ToolRegistry.OPEN_URI,
            target = "https://example.com/artikel",
            details = "",
            result = success(ToolRegistry.OPEN_URI, "https://example.com/artikel", "com.android.chrome")
        )
        assertEquals(GoalOutcomeGate.Verification.ACTION_ONLY, unobserved.verification)
        assertFalse(unobserved.goalVerified)
        assertTrue(unobserved.result.message.contains("bukan bukti tujuan"))

        val otherApp = GoalOutcomeGate.assessSingleAction(
            goal = "buka https://example.com/artikel",
            action = ToolRegistry.OPEN_URI,
            target = "https://example.com/artikel",
            details = "",
            result = success(ToolRegistry.OPEN_URI, "https://example.com/artikel", "com.android.chrome"),
            foreground = com.example.asu.observe.ScreenDigest("com.example.other", emptyList())
        )
        assertEquals(GoalOutcomeGate.Verification.ACTION_ONLY, otherApp.verification)

        val confirmed = GoalOutcomeGate.assessSingleAction(
            goal = "buka https://example.com/artikel",
            action = ToolRegistry.OPEN_URI,
            target = "https://example.com/artikel",
            details = "",
            result = success(ToolRegistry.OPEN_URI, "https://example.com/artikel", "com.android.chrome"),
            foreground = com.example.asu.observe.ScreenDigest("com.android.chrome", emptyList(), listOf(
                com.example.asu.observe.UiElementSnapshot("one", "com.android.chrome", "text", "TextView",
                    text = "https://example.com/artikel", resourceId = "com.android.chrome:id/url_bar",
                    left = 0, top = 0, right = 100, bottom = 20)))
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, confirmed.verification)
        assertTrue(confirmed.goalVerified)
    }

    @Test
    fun openingTheAppSatisfiesAnOpenGoalBecauseTheExecutorObservedTheTarget() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "buka WhatsApp",
            action = ToolRegistry.OPEN_APP,
            target = "WhatsApp",
            details = "",
            result = success(ToolRegistry.OPEN_APP, "WhatsApp", "com.whatsapp")
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, verdict.verification)
    }

    @Test
    fun genericPlaybackIsNotProofOfTheRequestedPlayback() {
        val unverified = GoalOutcomeGate.assessSingleAction(
            goal = "putar lagu Orbit",
            action = ToolRegistry.OPEN_APP,
            target = "Spotify",
            details = "",
            result = success(ToolRegistry.OPEN_APP, "Spotify", "com.spotify.music")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, unverified.verification)
        assertEquals(ActionStatus.RESULT_UNKNOWN, unverified.result.status)

        // A bare SUCCEEDED observation is still not playback proof: the verifier must
        // have minted a proof bound to this attempt, action and target.
        val bareObservation = GoalOutcomeGate.assessSingleAction(
            goal = "putar lagu Orbit",
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "",
            details = "",
            result = success(ToolRegistry.OBSERVE_SCREEN, "")
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, bareObservation.verification)

        val verified = GoalOutcomeGate.assessSingleAction(
            goal = "putar lagu Orbit",
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "",
            details = "",
            result = success(ToolRegistry.OBSERVE_SCREEN, ""),
            proof = playbackProof(action = ToolRegistry.OBSERVE_SCREEN, target = "")
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, verified.verification)
    }

    @Test
    fun plainGestureWithoutAnOutcomeGoalStaysActionLevelHonest() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "klik tombol OK",
            action = ToolRegistry.TAP_AT,
            target = "540,1200",
            details = "",
            result = success(ToolRegistry.TAP_AT, "540,1200")
        )
        assertEquals(GoalOutcomeGate.Verification.ACTION_ONLY, verdict.verification)
        assertEquals(ActionStatus.SUCCEEDED, verdict.result.status)
        assertFalse(verdict.goalVerified)
    }

    @Test
    fun readOnlyAndTermuxResultsKeepTheirOwnVerification() {
        val search = GoalOutcomeGate.assessSingleAction(
            goal = "cari berita hari ini",
            action = ToolRegistry.WEB_SEARCH,
            target = "berita hari ini",
            details = "",
            result = success(ToolRegistry.WEB_SEARCH, "berita hari ini")
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, search.verification)

        val termux = GoalOutcomeGate.assessSingleAction(
            goal = "jalankan pwd",
            action = ToolRegistry.RUN_TERMUX,
            target = "pwd",
            details = "",
            result = success(ToolRegistry.RUN_TERMUX, "pwd")
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, termux.verification)
    }

    @Test
    fun failedDispatchIsNeverPromoted() {
        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = "buka WhatsApp",
            action = ToolRegistry.OPEN_APP,
            target = "WhatsApp",
            details = "",
            result = ActionResult(ActionStatus.FAILED, "gagal")
        )
        assertEquals(GoalOutcomeGate.Verification.NOT_EXECUTED, verdict.verification)
        assertEquals(ActionStatus.FAILED, verdict.result.status)
        assertFalse(verdict.goalVerified)
    }

    @Test fun destinationMustBeVisibleInTheBoundAddressField() {
        val uri = "https://board.invalid/kenari"
        val field = com.example.asu.observe.UiElementSnapshot("one", "receiver", "text", "TextView",
            text = uri, resourceId = "receiver:id/destination_uri", left = 0, top = 0, right = 100, bottom = 20)
        fun matches(node: com.example.asu.observe.UiElementSnapshot) = GoalOutcomeGate.destinationVisible(
            com.example.asu.observe.ScreenDigest("receiver", listOf(uri), listOf(node)), "receiver", uri)
        assertTrue(matches(field))
        assertFalse(matches(field.copy(text = uri + "2")))
        assertFalse(matches(field.copy(packageName = "overlay")))
        assertFalse(matches(field.copy(visible = false)))
        assertFalse(matches(field.copy(resourceId = "body")))
        assertFalse(matches(field.copy(contentComplete = false)))
    }
}
