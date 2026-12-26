package com.example.asu.policy

import java.security.MessageDigest
import java.util.Locale

/** What an authoritative verifier actually observed for one attempt. */
enum class ProofKind {
    /** MediaSession STATE_PLAYING of the requested track on the requested player. */
    PLAYBACK,

    /** A MediaStore row correlated with the shutter press of this attempt. */
    CAMERA,

    /** The bound launch target was observed in the foreground after dispatch. */
    LAUNCH,

    /** A read-only executor action whose own result is the requested information. */
    READ_BACK,

    /** A Termux job whose independent probe reported the target state. */
    TERMUX,
    /** Canonical planner outcome evidence bound to one persisted dispatch attempt. */
    PLAN_OUTCOME
}

/**
 * Evidence binding for one attempt, minted only by the verifier that owns the
 * observation ([com.example.asu.planner.MediaPlaybackVerificationPolicy],
 * [com.example.asu.planner.OutcomeEvidencePolicy], the local launch port).
 *
 * Callers cannot invent a proof from text, a boolean or a tool message: the gate
 * requires the proof to name the attempt, the action, the target and the time the
 * verifier observed it, and [AttestationAuthority] re-validates all of that against
 * its own attempt record before an attestation exists.
 *
 * In-process isolation is compile-time only. The durable ledger, not this object,
 * is the enforcement point for replay and re-issue.
 */
class SingleActionProof internal constructor(
    val kind: ProofKind,
    val attemptId: String,
    val operationId: String,
    val action: String,
    val target: String,
    val targetPackage: String?,
    val detail: String,
    val verifiedAt: Long
) {
    /** Stable fingerprint of the canonical binding, used to detect post-hoc edits. */
    val digest: String = canonicalDigest()

    private fun canonicalDigest(): String {
        val canonical = listOf(
            kind.name,
            attemptId,
            operationId,
            action,
            target.lowercase(Locale.ROOT),
            targetPackage.orEmpty().lowercase(Locale.ROOT),
            detail,
            verifiedAt.toString()
        ).joinToString("\u001f")
        val bytes = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun belongsTo(attempt: LiveAttempt): Boolean =
        attemptId == attempt.attemptId && operationId == attempt.operationId

    override fun toString(): String =
        "SingleActionProof(kind=$kind, attempt=${attemptId.take(8)}…, action=$action, " +
            "target=${target.take(24)}, verifiedAt=$verifiedAt)"
}
