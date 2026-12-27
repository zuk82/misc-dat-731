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
    val missingBeforeLaunch: Boolean = false
) {
    val isSuccess: Boolean get() = status == ActionStatus.SUCCEEDED
    val isDispatched: Boolean get() = status == ActionStatus.DISPATCHED
}
