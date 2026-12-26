package com.example.asu.core

/**
 * Typed provenance emitted by executors when an action has a machine-verifiable
 * external outcome. Free-form result text is never used as the authoritative
 * source for these outcomes.
 */
sealed interface ActionEvidence {
    data class CameraCapture(
        val taskId: String,
        val stepId: String,
        val mediaStoreRowId: Long,
        val actionAt: Long,
        val observedAt: Long,
        val ownerPackage: String? = null,
        val displayName: String? = null,
        val correlation: String = CORRELATION_CORRELATED
    ) : ActionEvidence {
        companion object {
            const val CORRELATION_CORRELATED = "CORRELATED"
        }
    }

    /**
     * Independent pre/post state of the actual Termux-managed target. The probe is
     * a separate read-only command from the action under test; the action's own
     * stdout/stderr is never used as outcome proof.
     */
    data class TermuxTargetState(
        val taskId: String,
        val stepId: String,
        val targetIdentity: String,
        val probeKind: String,
        val before: TermuxProbeSnapshot?,
        val after: TermuxProbeSnapshot?,
        val actionAt: Long,
        val observedAt: Long
    ) : ActionEvidence

    /**
     * Authoritative provider/record read after a save. UI rows and toasts are not
     * persistence proof; this object is only emitted by an authoritative reader.
     */
    data class PersistenceRead(
        val taskId: String,
        val stepId: String,
        val targetIdentity: String,
        val recordId: String,
        val version: String,
        val previousVersion: String,
        val value: String,
        val previousValue: String,
        val authoritative: Boolean,
        val observedAt: Long
    ) : ActionEvidence
}

/** Result of one read-only target probe (existence, content hash, or git HEAD). */
data class TermuxProbeSnapshot(
    val exists: Boolean?,
    val value: String,
    val exitCode: Int,
    val observedAt: Long
)
