package com.example.asu.chat

import com.example.asu.planner.PlannerEntity
import com.example.asu.policy.ActionApprovalRequest

internal sealed class ApprovalRequestMatch {
    data class Single(val request: ActionApprovalRequest) : ApprovalRequestMatch()
    data class Ambiguous(val candidates: List<ActionApprovalRequest>) : ApprovalRequestMatch()
    data object None : ApprovalRequestMatch()
}

internal sealed class ApprovalTaskMatch {
    data class Single(val task: PlannerEntity) : ApprovalTaskMatch()
    data class Ambiguous(val candidates: List<PlannerEntity>) : ApprovalTaskMatch()
    data object None : ApprovalTaskMatch()
}

/**
 * Resolves a chat approval command without letting a shared six-character suffix
 * select the first matching request. An exact full ID wins; a non-unique suffix
 * is ambiguous and must not mutate any approval.
 */
internal object ApprovalCommandResolver {
    fun resolveRequest(
        pending: List<ActionApprovalRequest>,
        explicitId: String?
    ): ApprovalRequestMatch {
        if (explicitId.isNullOrBlank()) {
            return if (pending.size == 1) ApprovalRequestMatch.Single(pending.single())
            else ApprovalRequestMatch.None
        }
        val exact = pending.filter { it.requestId.equals(explicitId, ignoreCase = true) }
        if (exact.size == 1) return ApprovalRequestMatch.Single(exact.single())
        if (exact.size > 1) return ApprovalRequestMatch.Ambiguous(exact)
        val suffix = pending.filter { it.requestId.takeLast(6).equals(explicitId, ignoreCase = true) }
        return when (suffix.size) {
            0 -> ApprovalRequestMatch.None
            1 -> ApprovalRequestMatch.Single(suffix.single())
            else -> ApprovalRequestMatch.Ambiguous(suffix)
        }
    }

    fun resolveTask(
        waiting: List<PlannerEntity>,
        explicitId: String?
    ): ApprovalTaskMatch {
        if (explicitId.isNullOrBlank()) {
            return if (waiting.size == 1) ApprovalTaskMatch.Single(waiting.single())
            else ApprovalTaskMatch.None
        }
        val exact = waiting.filter { it.taskId.equals(explicitId, ignoreCase = true) }
        if (exact.size == 1) return ApprovalTaskMatch.Single(exact.single())
        if (exact.size > 1) return ApprovalTaskMatch.Ambiguous(exact)
        val suffix = waiting.filter { it.taskId.takeLast(6).equals(explicitId, ignoreCase = true) }
        return when (suffix.size) {
            0 -> ApprovalTaskMatch.None
            1 -> ApprovalTaskMatch.Single(suffix.single())
            else -> ApprovalTaskMatch.Ambiguous(suffix)
        }
    }
}
