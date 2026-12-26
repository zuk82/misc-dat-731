package com.example.asu.planner

/**
 * Semantic outcome of a plan execution, independent of the persisted task status.
 *
 * A preparation stage can finish successfully while the original user goal is still
 * pending. Keeping that distinction explicit prevents every caller from inferring
 * goal completion from `status == SUCCEEDED` alone.
 */
enum class GoalExecutionState {
    GOAL_VERIFIED,
    STAGE_COMPLETED_PENDING_CONTINUATION,
    VERIFICATION_PENDING,
    UNCERTAIN_DISPATCH,
    WAITING_APPROVAL,
    WAITING_RESULT,
    CANCELLED,
    FAILED,
    BLOCKED,
    RUNNING;

    companion object {
        /** Conservative mapping when only a status string is available. */
        fun fromStatus(status: String, goalVerified: Boolean = false): GoalExecutionState = when {
            goalVerified && status == PlannerStatus.SUCCEEDED -> GOAL_VERIFIED
            // A bare SUCCEEDED status is not terminal proof; require an explicit verified state.
            status == PlannerStatus.SUCCEEDED -> VERIFICATION_PENDING
            status == PlannerStatus.RESULT_UNKNOWN -> UNCERTAIN_DISPATCH
            status == PlannerStatus.WAITING_APPROVAL -> WAITING_APPROVAL
            status == PlannerStatus.WAITING_RESULT -> WAITING_RESULT
            status == PlannerStatus.CANCELLED -> CANCELLED
            status == PlannerStatus.BLOCKED -> BLOCKED
            status == PlannerStatus.FAILED -> FAILED
            else -> RUNNING
        }
    }
}
