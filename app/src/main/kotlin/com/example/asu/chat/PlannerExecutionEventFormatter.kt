package com.example.asu.chat

import com.example.asu.planner.PlannerExecutionEvent
import com.example.asu.policy.Redactor

/** Pure presentation formatter for planner checkpoint events shown in chat. */
internal object PlannerExecutionEventFormatter {
    fun format(event: PlannerExecutionEvent): String {
        val progress = if (event.totalSteps > 0) {
            "${event.completedSteps}/${event.totalSteps} langkah"
        } else {
            "checkpoint"
        }
        return "🔄 Tugas ${event.taskId} [${event.status}] — $progress: ${Redactor.redact(event.checkpoint)}"
    }
}
