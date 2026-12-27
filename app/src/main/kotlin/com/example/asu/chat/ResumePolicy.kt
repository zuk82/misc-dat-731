package com.example.asu.chat

import com.example.asu.executor.ToolRegistry
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus

/**
 * Batas aman auto-resume:
 * - langkah UI hanya boleh dilanjutkan otomatis jika checkpoint berumur <= 10 menit;
 * - pekerjaan Termux/baca hanya boleh dilanjutkan otomatis jika berumur <= 24 jam.
 * Rencana campuran mengikuti batas UI yang lebih ketat.
 */
object ResumePolicy {
    const val UI_MAX_AGE_MS = 10 * 60_000L
    const val TERMUX_MAX_AGE_MS = 24 * 60 * 60_000L

    /** Process restart must respect the same owner priority and FIFO as live work.
     * Ordering is not authorization. Admission, evidence and age are rechecked per task. */
    internal fun progressedQueue(rows: List<PlannerEntity>) = rows
        .filter { it.status == PlannerStatus.READY && it.currentStepIndex > 0 }
        .sortedWith(compareByDescending<PlannerEntity> { it.priority }
            .thenBy { it.queuedAt }.thenBy { it.taskId })

    private val UI_ACTIONS = setOf(
        ToolRegistry.OPEN_APP,
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.GLOBAL_BACK,
        ToolRegistry.OPEN_URI,
        ToolRegistry.TAP_AT,
        ToolRegistry.SWIPE
    )

    /** True for every action that depends on the current Android UI state. */
    fun isUiAction(action: String): Boolean = action in UI_ACTIONS

    /** Ada langkah UI yang belum selesai. */
    fun hasRemainingUiSteps(steps: List<PlanStep>): Boolean =
        steps.any { it.status != PlannerStatus.SUCCEEDED && isUiAction(it.action) }

    /** Ada langkah Termux/baca file yang belum selesai. */
    fun hasRemainingTermuxSteps(steps: List<PlanStep>): Boolean =
        steps.any { it.status != PlannerStatus.SUCCEEDED && ToolRegistry.isTermuxBacked(it.action) }

    fun shouldAutoResume(steps: List<PlanStep>, ageMs: Long): Boolean {
        // Waktu negatif menandakan timestamp/checkpoint tidak tepercaya.
        if (ageMs < 0L) return false
        return when {
            hasRemainingUiSteps(steps) -> ageMs <= UI_MAX_AGE_MS
            hasRemainingTermuxSteps(steps) -> ageMs <= TERMUX_MAX_AGE_MS
            else -> true
        }
    }

    /** Uses the persisted checkpoint timestamp, including queued stages recovered before step one. */
    fun shouldAutoResume(task: PlannerEntity, nowMs: Long = System.currentTimeMillis()): Boolean =
        shouldAutoResume(task.parseSteps(), nowMs - task.updatedAt)
}
