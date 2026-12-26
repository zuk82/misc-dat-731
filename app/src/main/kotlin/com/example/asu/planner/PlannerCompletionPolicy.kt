package com.example.asu.planner

import com.example.asu.executor.ShellCommandPolicy
import com.example.asu.executor.ToolRegistry

/**
 * Kebijakan murni untuk menentukan hasil akhir rencana dari status langkah-langkahnya.
 * Memisahkan klasifikasi status dari efek samping persistensi dan notifikasi planner.
 */
internal object PlannerCompletionPolicy {

    /**
     * Mengembalikan status kegagalan jika ada langkah FAILED atau BLOCKED.
     * BLOCKED tetap memiliki prioritas seperti perilaku planner sebelumnya.
     */
    fun failureStatus(steps: List<PlanStep>): String? {
        val hasFailed = steps.any { it.status == PlannerStatus.FAILED }
        val hasBlocked = steps.any { it.status == PlannerStatus.BLOCKED }
        if (!hasFailed && !hasBlocked) return null
        return if (hasBlocked) PlannerStatus.BLOCKED else PlannerStatus.FAILED
    }

    /**
     * Menentukan status rencana yang belum selesai.
     * Pemanggil memberikan daftar langkah yang statusnya bukan SUCCEEDED.
     */
    fun incompleteStatus(incompleteSteps: List<PlanStep>): String? {
        if (incompleteSteps.isEmpty()) return null
        return when {
            incompleteSteps.any { it.status == PlannerStatus.WAITING_RESULT } -> PlannerStatus.WAITING_RESULT
            incompleteSteps.any { it.status == PlannerStatus.WAITING_APPROVAL } -> PlannerStatus.WAITING_APPROVAL
            incompleteSteps.any { it.status == PlannerStatus.CANCELLED } -> PlannerStatus.CANCELLED
            else -> PlannerStatus.RESULT_UNKNOWN
        }
    }

    /**
     * A mutating action without a final read-only check is not terminal goal proof.
     * This is shared with the autonomous follow-up stage so the planner can refuse
     * terminal success before any success notification, metric or memory is written.
     */
    fun needsVerification(steps: List<PlanStep>): Boolean {
        val mutating = steps.any { step ->
            step.status == PlannerStatus.SUCCEEDED && (
                step.action == ToolRegistry.RUN_TERMUX_SCRIPT ||
                    step.action == ToolRegistry.WRITE_FILE || step.action == ToolRegistry.APPEND_FILE ||
                    (step.action == ToolRegistry.GIT && !isReadOnlyGitDetails(step.details)) ||
                    (step.action == ToolRegistry.RUN_TERMUX && !isReadOnlyCommand(step.target))
                )
        }
        if (!mutating) return false
        val last = steps.lastOrNull() ?: return false
        return !((isReadOnlyStep(last) && last.action != ToolRegistry.WEB_SEARCH) ||
            last.action == ToolRegistry.RUN_TESTS)
    }

    fun isReadOnlyPlan(steps: List<PlanStep>): Boolean =
        steps.isNotEmpty() && steps.all { isReadOnlyStep(it) }

    fun isReadOnlyCommand(command: String): Boolean =
        ShellCommandPolicy.analyze(command).effect == ShellCommandPolicy.Effect.READ_ONLY

    internal fun isReadOnlyGitDetails(details: String): Boolean {
        val command = details.trim().let {
            if (it.startsWith("confirm:", ignoreCase = true)) it.substringAfter(":").trim() else it
        }
        val parsed = com.example.asu.executor.DeveloperWorkspacePolicy.parseGitRequest(command) ?: return false
        return !parsed.mutatesRepository
    }

    private fun isReadOnlyStep(step: PlanStep): Boolean = when (step.action) {
        ToolRegistry.READ_FILE, ToolRegistry.LIST_DIR, ToolRegistry.WEB_SEARCH,
        ToolRegistry.WEB_OPEN, ToolRegistry.OBSERVE_SCREEN -> true
        ToolRegistry.RUN_TERMUX -> isReadOnlyCommand(step.target)
        ToolRegistry.GIT -> isReadOnlyGitDetails(step.details)
        else -> false
    }
}
