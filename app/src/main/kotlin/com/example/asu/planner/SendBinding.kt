package com.example.asu.planner

import com.example.asu.prefs.ChatHistoryScope

/** Pure binding shared by publication and cancellation. */
internal object SendBinding {
    fun scope(row: PlannerEntity, step: PlanStep, owner: ChatHistoryScope) =
        MandateEvidence.sha256(listOf(owner.profileId, owner.sessionId, owner.generation,
            row.taskId, row.createdAt, step.stepId).joinToString("\u0000"))
}
