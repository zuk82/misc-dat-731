package com.example.asu.core

/** Result status and immutable result contract shared by planners and executors. */
enum class ActionStatus {
    REJECTED,
    NEED_APPROVAL,
    DISPATCH_FAILED,
    DISPATCHED,
    SUCCEEDED,
    FAILED,
    TIMED_OUT,
    RESULT_UNKNOWN
}

/** Positive signals from the adapter boundary, never inferred from localized messages. */
enum class FailureSignal { UNSPECIFIED, MISSING_HANDLER, BUSY, MISSING_LABEL, EMPTY_SEARCH,
    SEARCH_TRANSIENT, SEARCH_EXCEPTION, EXPORT_DENIED, INVALID_INPUT,
    EXPORT_INTERRUPTED, EXPORT_REVOKED_AFTER_RESPONSE }

data class ActionResult(
    val status: ActionStatus,
    val message: String,
    val action: String = "",
    val target: String = "",
    val packageName: String? = null,
    val exitCode: Int? = null,
    val stdout: String = "",
    val stderr: String = "",
    val modeGateDecision: ModeGateDecision? = null,
    val evidence: ActionEvidence? = null,
    val missingBeforeLaunch: Boolean = false,
    val failureSignal: FailureSignal = FailureSignal.UNSPECIFIED
) {
    val isSuccess: Boolean get() = status == ActionStatus.SUCCEEDED
    val isDispatched: Boolean get() = status == ActionStatus.DISPATCHED
}
