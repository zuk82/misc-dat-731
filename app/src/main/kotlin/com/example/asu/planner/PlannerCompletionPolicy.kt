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
    fun needsVerification(steps: List<PlanStep>, goal: String? = null, taskId: String = ""): Boolean {
        val mutations = steps.filter { step ->
            step.status == PlannerStatus.SUCCEEDED && (
                step.action == ToolRegistry.RUN_TERMUX_SCRIPT ||
                    step.action == ToolRegistry.WRITE_FILE || step.action == ToolRegistry.APPEND_FILE ||
                    (step.action == ToolRegistry.GIT && !isReadOnlyGitDetails(step.details)) ||
                    (step.action == ToolRegistry.RUN_TERMUX && !isReadOnlyCommand(step.target))
                )
        }
        if (mutations.isEmpty()) return false
        // Publication always supplies a goal. A process receipt, successful test
        // or later read cannot satisfy a different operation's postcondition.
        if (goal != null) return mutations.any { step ->
            taskId.isBlank() || TermuxOutcomeObservationPolicy.planFor(goal,step) == null ||
                !OutcomeEvidencePolicy.hasVerifiedEvidence(goal,step,taskId)
        }
        // Advisory planning only. A workspace check may finish a preparation stage.
        val last = steps.last()
        if (last.status != PlannerStatus.SUCCEEDED) return true
        if (mutations.any { it.action == ToolRegistry.RUN_TERMUX_SCRIPT }) return true
        for (write in mutations.filter { it.action in setOf(ToolRegistry.WRITE_FILE,ToolRegistry.APPEND_FILE) }) {
            if (last.action !in setOf(ToolRegistry.GIT,ToolRegistry.RUN_TESTS) ||
                !write.target.startsWith(last.target.trimEnd('/') + "/")) return true
        }
        if (last.action in setOf(ToolRegistry.READ_FILE,ToolRegistry.LIST_DIR,ToolRegistry.OBSERVE_SCREEN,ToolRegistry.WEB_OPEN))
            return true
        return !((isReadOnlyStep(last) && last.action != ToolRegistry.WEB_SEARCH) ||
            last.action == ToolRegistry.RUN_TESTS)
    }

    // A saved shell proof belongs to one authorization and one task incarnation.
    // Revalidation never dispatches a command or acquires another permission.
    private fun binding(context: android.content.Context, task: PlannerEntity): String? {
        val ticket = com.example.asu.ExecutionControl.ticket(context)
        if (!com.example.asu.ExecutionControl.valid(context,ticket) ||
            !com.example.asu.termux.TermuxBridge.permissionCurrent(context)) return null
        val owner = ticket.owner ?: return null
        return MandateEvidence.sha256(org.json.JSONArray(listOf(owner,ticket.revision,
            task.taskId,task.createdAt,task.userGoal)).toString())
    }

    fun bind(evidence: OutcomeEvidence, context: android.content.Context?, task: PlannerEntity): OutcomeEvidence {
        if (context == null || evidence.source != OutcomeEvidencePolicy.SOURCE_TERMUX_INDEPENDENT ||
            context.applicationContext !is android.app.Application) return evidence
        val key = binding(context,task)
            ?: return evidence.copy(valid=false,reason="Izin atau sesi Termux berubah.")
        return evidence.copy(operationBinding=key)
    }

    fun pending(context: android.content.Context, task: PlannerEntity, steps: List<PlanStep>): Boolean {
        val history = RecoveryPolicy.history(task)
        if (history.pending || SearchObligations.incomplete(context,task) ||
            RecoveryPolicy.incompleteSearch(task.userGoal,history,steps) ||
            needsVerification(steps,task.userGoal,task.taskId)) return true
        val proofs = steps.filter { ToolRegistry.isTermuxBacked(it.action) && it.status == PlannerStatus.SUCCEEDED }
            .mapNotNull { OutcomeEvidence.fromJson(it.outcomeEvidence) }
            .filter { it.source == OutcomeEvidencePolicy.SOURCE_TERMUX_INDEPENDENT }
        if (proofs.isEmpty() || context.applicationContext !is android.app.Application) return false
        val expected = binding(context,task) ?: return true
        return proofs.any { it.operationBinding != expected }
    }

    suspend fun publishableSearch(context: android.content.Context, task: PlannerEntity, dao: PlannerDao): Boolean {
        if (!SearchObligations.managed(task)) return true
        return dao.searchSnapshot(task) != null && com.example.asu.ExecutionControl.allowedTask(context,task.taskId) &&
            com.example.asu.chat.ManagedPlan.admitted(context,task,terminalRead=true) &&
            !pending(context,task,task.parseSteps())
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
