package com.example.asu.planner

import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.ProofKind
import com.example.asu.policy.SingleActionProof
import java.security.MessageDigest

/**
 * Shared goal-level decision for a single action dispatched outside a plan
 * (CHAT single action, ONE_SHOT and their asynchronous callbacks).
 *
 * The planner already separates "the action ran" from "the goal was reached"
 * through [PlannerImpactPolicy] and [OutcomeEvidencePolicy]. Those callers did
 * not, so a gesture acknowledgement, an `openUri` handoff or a tapped commit
 * control could be reported as a verified success. This gate applies the same
 * outcome rules to every single-action channel so CHAT, ONE_SHOT and PLANNER
 * reach the same verdict for the same goal.
 *
 * It never dispatches, never replays and never authorizes anything; it only
 * interprets evidence a caller already holds.
 */
internal object GoalOutcomeGate {

    enum class Verification {
        /** A goal whose success was established by the evidence carried in the result. */
        GOAL_VERIFIED,

        /** The action itself completed, but it cannot stand for the whole goal. */
        ACTION_ONLY,

        /** The requested outcome was not proven for an action that was already dispatched. */
        UNVERIFIED_OUTCOME,

        /** The action did not succeed, so there is no success to qualify. */
        NOT_EXECUTED
    }

    data class Verdict(
        val result: ActionResult,
        val verification: Verification,
        val reason: String = ""
    ) {
        val goalVerified: Boolean get() = verification == Verification.GOAL_VERIFIED
    }

    /** Actions whose SUCCEEDED status already includes an authoritative read-back. */
    /** A package match alone cannot distinguish a landing page from a deep link. */
    internal fun destinationVisible(screen: com.example.asu.observe.ScreenDigest, pkg: String, uri: String): Boolean =
        pkg.isNotBlank() && uri.isNotBlank() && screen.packageName == pkg &&
            screen.elements.any { it.visible && it.contentComplete && !it.focused && it.packageName == pkg && it.text.trim() == uri &&
                it.resourceId.substringAfterLast('/') in setOf("url_bar", "mozac_browser_toolbar_url_view", "destination_uri") }

    private val VERIFIED_BY_EXECUTOR = setOf(
        ToolRegistry.WEB_SEARCH,
        ToolRegistry.WEB_OPEN,
        ToolRegistry.OBSERVE_SCREEN,
        ToolRegistry.OBSERVE_NOTIFICATIONS,
        ToolRegistry.READ_FILE,
        ToolRegistry.LIST_DIR
    )

    private val UI_ACTIONS = setOf(
        ToolRegistry.TAP_AT,
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SWIPE,
        ToolRegistry.SCROLL,
        ToolRegistry.GLOBAL_BACK
    )

    /**
     * @param foreground observed foreground screen after the action, when the caller
     *   could read it. Used only to confirm an OPEN-app/URI goal; a missing observation
     *   never turns into success.
     * @param proof evidence minted by the verifier that owns the observation. A raw
     *   caller boolean is deliberately not accepted: playback, camera and any other
     *   outcome claim must name the attempt, action, target and time it was observed.
     */
    fun assessSingleAction(
        goal: String,
        action: String,
        target: String,
        details: String,
        result: ActionResult,
        foreground: com.example.asu.observe.ScreenDigest? = null,
        proof: SingleActionProof? = null
    ): Verdict {
        if (result.status != ActionStatus.SUCCEEDED) {
            // RESULT_UNKNOWN means the action ran but its outcome was never proven;
            // calling that "not executed" would hide a dispatched side effect.
            return if (result.status == ActionStatus.RESULT_UNKNOWN) {
                Verdict(result, Verification.UNVERIFIED_OUTCOME)
            } else {
                Verdict(result, Verification.NOT_EXECUTED)
            }
        }
        // Playback is proven only by a MediaSession STATE_PLAYING verification owned by
        // MediaPlaybackVerificationPolicy. A SUCCEEDED openApp/tap/observation without
        // that proof is never playback evidence.
        if (MediaPlaybackVerificationPolicy.requiresPlaybackProof(goal)) {
            if (proof != null && proof.kind == ProofKind.PLAYBACK && proofMatches(proof, action, target)) {
                return Verdict(result, Verification.GOAL_VERIFIED)
            }
            val message = "Aksi '$action' selesai, tetapi belum ada bukti MediaSession STATE_PLAYING " +
                "untuk lagu/pemutar yang diminta. Memutar audio generik bukan bukti lagu yang diminta diputar."
            return Verdict(
                result.copy(status = ActionStatus.RESULT_UNKNOWN, message = message),
                Verification.UNVERIFIED_OUTCOME,
                message
            )
        }

        val required = GoalCoveragePolicy.requiredOutcomes(goal)
        if (required.isNotEmpty()) {
            val evidenceStep = PlanStep(
                stepId = SINGLE_ACTION_STEP_ID,
                description = goal,
                action = action,
                target = target,
                details = details
            )
            if (required == setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)) {
                val cameraProof = proof != null && proof.kind == ProofKind.CAMERA &&
                    proofMatches(proof, action, target)
                if (cameraProof && OutcomeEvidencePolicy.hasCameraEvidence(evidenceStep, result.evidence)) {
                    return Verdict(result, Verification.GOAL_VERIFIED)
                }
                val message = "Gesture kamera selesai, tetapi tidak ada bukti MediaStore baru " +
                    "yang dikorelasikan dengan rana. Pratinjau kamera bukan bukti foto tersimpan."
                return Verdict(
                    result.copy(status = ActionStatus.RESULT_UNKNOWN, message = message),
                    Verification.UNVERIFIED_OUTCOME,
                    message
                )
            }
            val missing = required.joinToString(", ") { it.description }
            val message = "Aksi '$action' ($target) sudah dijalankan, tetapi tujuan meminta $missing " +
                "dan satu aksi ini tidak menghasilkan bukti hasil yang sah. Status tidak dapat dipastikan; " +
                "aSu tidak mengklaim berhasil dan tidak mengulang otomatis."
            return Verdict(
                result.copy(status = ActionStatus.RESULT_UNKNOWN, message = message),
                Verification.UNVERIFIED_OUTCOME,
                message
            )
        }

        if (action in VERIFIED_BY_EXECUTOR || ToolRegistry.isTermuxBacked(action)) {
            return Verdict(result, Verification.GOAL_VERIFIED)
        }
        if (action == ToolRegistry.OPEN_APP) {
            // LocalLaunch reports SUCCEEDED only after the bound target package was
            // observed in the foreground, so the open goal itself is proven.
            return Verdict(result, Verification.GOAL_VERIFIED)
        }
        if (action == ToolRegistry.OPEN_URI) {
            val expected = result.packageName?.takeIf { it.isNotBlank() }
            val confirmed = expected != null && foreground != null &&
                destinationVisible(foreground, expected, target)
            if (confirmed) {
                return Verdict(
                    result.copy(message = "Alamat tujuan terlihat di $expected setelah URI diserahkan."),
                    Verification.GOAL_VERIFIED
                )
            }
            val message = "URI sudah diserahkan ke ${expected ?: "aplikasi tujuan"}, tetapi aSu belum mengamati " +
                "alamat yang diminta di aplikasi tujuan. Penyerahan URI hanya bukti pengiriman Intent, bukan bukti tujuan tercapai."
            return Verdict(result.copy(message = message), Verification.ACTION_ONLY, message)
        }
        if (action in UI_ACTIONS) {
            // A gesture/click acknowledgement proves the control was pressed, not that
            // the screen changed in the requested direction.
            return Verdict(result, Verification.ACTION_ONLY)
        }
        return Verdict(result, Verification.ACTION_ONLY)
    }

    internal fun verifiedSingleActionProof(
        goal: String, action: String, target: String, targetPackage: String?,
        attemptId: String, operationId: String, verdict: Verdict,
        verifiedAt: Long = System.currentTimeMillis()
    ): SingleActionProof? {
        if (verdict.verification != Verification.GOAL_VERIFIED ||
            verdict.result.status != ActionStatus.SUCCEEDED || attemptId.isBlank() || operationId.isBlank() ||
            GoalCoveragePolicy.requiredOutcomes(goal).isNotEmpty() ||
            MediaPlaybackVerificationPolicy.requiresPlaybackProof(goal)
        ) return null
        val kind = when {
            action == ToolRegistry.OPEN_APP || action == ToolRegistry.OPEN_URI -> ProofKind.LAUNCH
            action in VERIFIED_BY_EXECUTOR -> ProofKind.READ_BACK
            else -> return null
        }
        if (kind == ProofKind.LAUNCH && (targetPackage.isNullOrBlank() ||
                targetPackage != verdict.result.packageName || target != verdict.result.target)) return null
        val material = listOf(action, target, targetPackage.orEmpty(), verdict.result.packageName.orEmpty(),
            verdict.result.message).joinToString("\u001f")
        val detail = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SingleActionProof(kind, attemptId, operationId, action, target, targetPackage, detail, verifiedAt)
    }

    const val SINGLE_ACTION_STEP_ID = "single-action"

    /**
     * A proof may only support the action and target it was minted for. An observation
     * of one control never verifies a different one, and a proof for another attempt is
     * rejected by [com.example.asu.policy.AttestationAuthority] as well.
     */
    private fun proofMatches(proof: SingleActionProof, action: String, target: String): Boolean {
        if (!proof.action.equals(action, ignoreCase = true)) return false
        val proofTarget = proof.target.trim()
        val expectedTarget = target.trim()
        if (proofTarget.isEmpty() || expectedTarget.isEmpty()) return true
        return proofTarget.equals(expectedTarget, ignoreCase = true)
    }
}
