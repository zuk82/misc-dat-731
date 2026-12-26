package com.example.asu.planner

import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalOrigin
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.policy.Policy

/**
 * Revalidates an approval against the durable task/step it claims to belong to.
 * A stale request, a cancelled/superseded task, or a mismatched step must never
 * become direct execution authorization.
 */
internal data class ApprovalValidation(
    val valid: Boolean,
    val reason: String = "",
    val task: PlannerEntity? = null,
    val step: PlanStep? = null,
    val stepIndex: Int = -1
)

internal object ApprovalLifecyclePolicy {

    suspend fun validate(
        request: ActionApprovalRequest?,
        plannerDao: PlannerDao,
        expectedStatus: ApprovalRequestStatus = ApprovalRequestStatus.PENDING,
        chainStopped: Boolean = false
    ): ApprovalValidation {
        if (request == null) {
            return invalid("Permintaan persetujuan tidak ditemukan atau sudah dibersihkan.")
        }
        if (request.isExpired) {
            request.status = ApprovalRequestStatus.EXPIRED
            return invalid("Permintaan persetujuan telah kedaluwarsa.")
        }
        if (request.status != expectedStatus) {
            return invalid("Status persetujuan tidak lagi valid (${request.status}).")
        }
        if (Policy.isCoreHardBlocked(request.packageName) || !Policy.isValidPackageName(request.packageName)) {
            return invalid("Paket ${request.packageName} diblokir atau tidak valid.")
        }
        if (chainStopped) {
            return invalid("Rencana sudah dihentikan oleh tujuan baru.")
        }

        return when (request.origin) {
            ApprovalOrigin.STANDALONE -> {
                if (request.taskId.isNotBlank() || request.stepId.isNotBlank()) {
                    invalid("Asosiasi standalone tidak sah: approval membawa identitas tugas.")
                } else {
                    ApprovalValidation(valid = true)
                }
            }

            ApprovalOrigin.PLANNER -> validatePlannerBinding(request, plannerDao)
        }
    }

    /**
     * A recovered approval has no in-memory request, so correlation comes from the
     * persisted task: it must still be WAITING_APPROVAL at its current waiting step.
     */
    suspend fun validateRecoveredTask(
        task: PlannerEntity?,
        plannerDao: PlannerDao
    ): ApprovalValidation {
        if (task == null) return invalid("Tugas rencana tidak ditemukan.")
        val current = plannerDao.getTask(task.taskId)
            ?: return invalid("Tugas rencana ${task.taskId} tidak ditemukan.")
        if (current != task) return invalid("Checkpoint persetujuan sudah berubah.")
        if (current.status != PlannerStatus.WAITING_APPROVAL) {
            return invalid("Tugas ${current.taskId} berstatus ${current.status}; pemulihan persetujuan tidak berlaku.")
        }
        val steps = current.parseSteps()
        val index = current.currentStepIndex
        val step = steps.getOrNull(index)
            ?: return invalid("Langkah aktif tugas ${current.taskId} tidak ditemukan.")
        if (step.status != PlannerStatus.PLANNED && step.status != PlannerStatus.WAITING_APPROVAL) {
            return invalid("Langkah ${step.stepId} berstatus ${step.status}; pemulihan persetujuan tidak berlaku.")
        }
        return ApprovalValidation(valid = true, task = current, step = step, stepIndex = index)
    }

    /**
     * Atomically claims the WAITING_APPROVAL row before resume. A cancellation or
     * competing approval that commits first changes status/updatedAt, so the CAS
     * returns 0 and the caller must not dispatch.
     */
    suspend fun claimForDispatch(
        validation: ApprovalValidation,
        plannerDao: PlannerDao
    ): Boolean {
        val task = validation.task ?: return false
        if (!validation.valid || task.status != PlannerStatus.WAITING_APPROVAL) return false
        // Release this exact approval into the normal planner claim path. Only
        // the planner that wins READY -> RUNNING can consume the one-shot grant.
        return plannerDao.compareAndSet(task, task.copy(
            status = PlannerStatus.READY,
            checkpoint = "Persetujuan valid untuk langkah ${task.currentStepIndex + 1}",
            updatedAt = System.currentTimeMillis()
        )) == 1
    }

    private suspend fun validatePlannerBinding(
        request: ActionApprovalRequest,
        plannerDao: PlannerDao
    ): ApprovalValidation {
        if (request.taskId.isBlank() || request.stepId.isBlank()) {
            return invalid("Asosiasi planner tidak lengkap; persetujuan tidak boleh menjadi aksi standalone.")
        }
        val task = plannerDao.getTask(request.taskId)
            ?: return invalid("Tugas rencana ${request.taskId} tidak ditemukan.")
        if (task.status != PlannerStatus.WAITING_APPROVAL) {
            return invalid("Tugas ${task.taskId} berstatus ${task.status}; persetujuan tidak boleh dilanjutkan.")
        }
        val steps = task.parseSteps()
        val index = steps.indexOfFirst { it.stepId == request.stepId }
        if (index < 0) {
            return invalid("Langkah ${request.stepId} tidak ditemukan pada tugas ${task.taskId}.")
        }
        if (task.currentStepIndex != index) {
            return invalid("Langkah ${request.stepId} bukan langkah aktif tugas ${task.taskId}.")
        }
        val step = steps[index]
        if (step.status != PlannerStatus.PLANNED && step.status != PlannerStatus.WAITING_APPROVAL) {
            return invalid("Langkah ${request.stepId} berstatus ${step.status}; persetujuan sudah tidak berlaku.")
        }
        if (step.action != request.action) {
            return invalid("Aksi langkah berubah (${step.action} != ${request.action}); persetujuan ditolak.")
        }
        if (step.target.trim() != request.target.trim()) {
            return invalid("Target langkah berubah; persetujuan ditolak.")
        }
        val expected = GoalCoveragePolicy.approvalDetailsFor(task.userGoal, step, MessageContinuation.application(task))
        val legacy = step.dispatchStarted == null && step.details == request.details
        if (!legacy && expected != request.details) {
            return invalid("Detail langkah berubah; persetujuan ditolak.")
        }
        return ApprovalValidation(valid = true, task = task, step = step, stepIndex = index)
    }

    private fun invalid(reason: String) = ApprovalValidation(valid = false, reason = reason)
}
