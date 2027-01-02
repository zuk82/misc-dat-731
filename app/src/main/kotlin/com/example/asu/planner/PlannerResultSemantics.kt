package com.example.asu.planner

import org.json.JSONObject

/**
 * Shared interpretation of persisted planner state.
 *
 * Callers must not reconstruct goal completion from a status string. This object
 * keeps the persisted-state interpretation in one place for the queue coordinator,
 * recovery paths and publication gates.
 */
object PlannerResultSemantics {

    fun stageChainWantsContinue(raw: String): Boolean = try {
        raw.isNotBlank() && JSONObject(raw).optBoolean("wantsContinue", false)
    } catch (_: Exception) {
        false
    }

    /**
     * Conservative state for a persisted row. A bare SUCCEEDED row is never promoted
     * to GOAL_VERIFIED here; terminal validation must do that explicitly.
     */
    fun stateForPersistedTask(task: PlannerEntity?): GoalExecutionState {
        if (task == null) return GoalExecutionState.FAILED
        if (task.status != PlannerStatus.RESULT_UNKNOWN) {
            return GoalExecutionState.fromStatus(task.status, goalVerified = false)
        }
        val steps = task.parseStepsStrict() ?: task.parseSteps()
        if (steps.isEmpty() || steps.any { it.status != PlannerStatus.SUCCEEDED }) {
            return GoalExecutionState.UNCERTAIN_DISPATCH
        }
        return when {
            PlannerCompletionPolicy.needsVerification(steps,task.userGoal,task.taskId) -> GoalExecutionState.VERIFICATION_PENDING
            stageChainWantsContinue(task.stageChainState) ->
                GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION
            else -> GoalExecutionState.UNCERTAIN_DISPATCH
        }
    }

    /**
     * True only for an unfinished row whose completed steps contain no uncertain
     * dispatch. The next action is a planner continuation or a read-only verification,
     * never a replay of a completed external action.
     */
    fun isSafeStageContinuation(task: PlannerEntity?): Boolean {
        if (task == null || task.status != PlannerStatus.RESULT_UNKNOWN) return false
        val steps = task.parseStepsStrict() ?: return false
        if (steps.isEmpty() || steps.any { it.status != PlannerStatus.SUCCEEDED }) return false
        return SearchObligations.current(task)?.complete==false ||
            stageChainWantsContinue(task.stageChainState) ||
            PlannerCompletionPolicy.needsVerification(steps,task.userGoal,task.taskId)
    }

    fun hasUncertainDispatch(task: PlannerEntity?): Boolean {
        val steps = task?.parseSteps().orEmpty()
        return steps.any {
            it.status == PlannerStatus.RESULT_UNKNOWN ||
                it.status == PlannerStatus.WAITING_RESULT
        }
    }
}
