package com.example.asu.planner

import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.policy.ProofKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AD-01 reproduction: a one-shot playback request whose classified action is
 * `observeScreen` used to reach `playbackVerified = true` merely because a baseline
 * existed and the observation returned SUCCEEDED. The observation status says the
 * screen was read, not that the requested track plays.
 */
class SingleActionPlaybackProofTest {

    private val goal = "putar lagu Orbit di Spotify"

    private fun evidence(packageName: String, title: String) = """
        MUSIC_SESSION_CHECK=MediaSessionManager.getActiveSessions()
        MUSIC_SESSION_STATE=STATE_PLAYING
        MUSIC_SESSION_PACKAGE=$packageName
        MUSIC_SESSION_TITLE=$title
    """.trimIndent()

    private fun observation(message: String) = ActionResult(
        ActionStatus.SUCCEEDED, message, action = ToolRegistry.OBSERVE_SCREEN
    )

    private fun verify(
        result: ActionResult,
        attemptId: String = "attempt-1",
        action: String = ToolRegistry.OBSERVE_SCREEN,
        target: String = "Spotify"
    ) = MediaPlaybackVerificationPolicy.verifySingleActionWithProof(
        goal = goal,
        action = action,
        result = result,
        attemptId = attemptId,
        operationId = "op-1",
        target = target,
        proofAction = action,
        before = MusicPlaybackEvidence.PlaybackState.NotPlayingPackage("com.spotify.music"),
        expectedTitle = "Orbit",
        expectedPackage = "com.spotify.music",
        baselineExpectedPackage = "com.spotify.music"
    )

    @Test
    fun ad01_theOldRuleReportedSuccessForABareSuccessfulObservation() {
        val bareObservation = observation("Layar terbaca: 12 elemen")
        // Rule that shipped before the fix: baseline captured + SUCCEEDED observation.
        val baselineCaptured = true
        val oldRuleSaidPlaybackVerified =
            baselineCaptured && bareObservation.status == ActionStatus.SUCCEEDED
        assertTrue(
            "Reproduksi: aturan lama menyatakan playback terverifikasi tanpa bukti MediaSession",
            oldRuleSaidPlaybackVerified
        )

        val verification = verify(bareObservation)
        assertNull("Tidak ada proof tanpa bukti MediaSession", verification.proof)
        assertEquals(ActionStatus.RESULT_UNKNOWN, verification.result.status)

        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = goal,
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "Spotify",
            details = "",
            result = verification.result,
            proof = verification.proof
        )
        assertEquals(GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME, verdict.verification)
        assertTrue("Tidak boleh ada klaim berhasil", !verdict.result.message.contains("berhasil diputar"))
    }

    @Test
    fun aRealMediaSessionObservationProducesAPlaybackProof() {
        val verification = verify(observation(evidence("com.spotify.music", "Orbit")))
        assertEquals(ActionStatus.SUCCEEDED, verification.result.status)
        val proof = verification.proof
        assertNotNull(proof)
        assertEquals(ProofKind.PLAYBACK, proof!!.kind)
        assertEquals("attempt-1", proof.attemptId)
        assertEquals("op-1", proof.operationId)
        assertEquals(ToolRegistry.OBSERVE_SCREEN, proof.action)

        val verdict = GoalOutcomeGate.assessSingleAction(
            goal = goal,
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "Spotify",
            details = "",
            result = verification.result,
            proof = proof
        )
        assertEquals(GoalOutcomeGate.Verification.GOAL_VERIFIED, verdict.verification)
    }

    @Test
    fun anotherTrackPlayingIsNotProofOfTheRequestedTrack() {
        val verification = verify(observation(evidence("com.spotify.music", "Lagu Lain")))
        assertNull(verification.proof)
        assertTrue(
            "Judul lain tidak boleh lolos",
            verification.result.status != ActionStatus.SUCCEEDED
        )
    }

    @Test
    fun anotherPlayerPlayingIsNotProofOfTheRequestedPlayer() {
        val verification = verify(observation(evidence("com.other.player", "Orbit")))
        assertNull(verification.proof)
        assertTrue(verification.result.status != ActionStatus.SUCCEEDED)
    }

    @Test
    fun aNonObservationActionNeverProducesPlaybackProof() {
        val openApp = ActionResult(
            ActionStatus.SUCCEEDED, "Spotify terbuka",
            action = ToolRegistry.OPEN_APP, target = "Spotify", packageName = "com.spotify.music"
        )
        val verification = verify(openApp, action = ToolRegistry.OPEN_APP)
        assertNull("Membuka aplikasi bukan bukti pemutaran", verification.proof)
        assertEquals(ActionStatus.RESULT_UNKNOWN, verification.result.status)
    }
}
