package com.example.asu

import com.example.asu.chat.NoopChatListener
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.*
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import java.util.concurrent.ConcurrentHashMap

/** Suppress duplicate UI submissions across dialog and Activity recreation.
 * The durable authority remains ApprovalLifecyclePolicy and Room CAS. */
internal object TaskUiActions {
    private val active = ConcurrentHashMap.newKeySet<String>()
    const val STALE = "Status berubah atau izin tidak aktif. Periksa kembali tugas."
    const val UNKNOWN = "Hasil belum diketahui. Periksa tugas sebelum mencoba lagi."
    fun acquire(id: String) = active.add(id)
    fun release(id: String) { active.remove(id) }

    fun reject(request: ActionApprovalRequest?): Boolean {
        if (request == null) return false
        val manager = ActionApprovalManager
        // Same lock order as createRequest/prune. No suspension inside either lock.
        return synchronized(manager) {
            synchronized(request) {
                manager.getPendingRequestById(request.requestId) === request &&
                    manager.reject(request.requestId)
            }
        }
    }

    fun resumable(row: PlannerEntity): Boolean {
        if (row.status !in setOf(PlannerStatus.PLANNED, PlannerStatus.READY)) return false
        val steps = row.parseStepsStructural() ?: return false
        return row.currentStepIndex in steps.indices && steps.none {
            it.stopAfterResult || it.status in setOf(PlannerStatus.WAITING_APPROVAL,
                PlannerStatus.RUNNING, PlannerStatus.RESULT_UNKNOWN, PlannerStatus.WAITING_RESULT)
        }
    }

    internal suspend fun claim(
        dao: PlannerDao, row: PlannerEntity, request: ActionApprovalRequest, stopped: () -> Boolean
    ): Boolean {
        val manager = ActionApprovalManager
        if (manager.getPendingRequestById(request.requestId) !== request) return false
        val pre = ApprovalLifecyclePolicy.validate(request, dao, ApprovalRequestStatus.PENDING, stopped())
        if (!pre.valid || pre.task != row || stopped() || !manager.approve(request.requestId)) return false
        var claimed = false
        try {
            val approved = ApprovalLifecyclePolicy.validate(request, dao, ApprovalRequestStatus.APPROVED, stopped())
            claimed = approved.valid && approved.task == row && !stopped() &&
                request.isValid && ApprovalLifecyclePolicy.claimForDispatch(approved, dao)
            return claimed
        } finally {
            if (!claimed) manager.reject(request.requestId)
        }
    }

    suspend fun resume(app: AsuApplication, dao: PlannerDao, row: PlannerEntity,
                       request: ActionApprovalRequest?): String {
        val id = row.taskId
        val owner = app.chatOrchestrator
        val store = ModeStore(app)
        val mode = store.get()
        fun stopped() = mode == AsuMode.OFF || store.get() != mode || owner.isTaskStopRequested(app, id)
        if (stopped() || dao.getTask(id) != row) return STALE
        if (request == null) {
            if (!resumable(row)) return STALE
        } else {
            if (!claim(dao, row, request, ::stopped)) return STALE
            if (stopped() || !request.isValid) {
                ActionApprovalManager.reject(request.requestId)
                return STALE
            }
        }
        val result = MultiStepPlanner(dao).resumeTask(id, app, shouldStopBeforeNextStep = ::stopped)
        val latest = dao.getTask(id) ?: return UNKNOWN
        if (latest.status == PlannerStatus.CANCELLED || stopped()) return "Kelanjutan dihentikan. Periksa hasil terakhir."
        if (result.goalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ||
            result.goalState == GoalExecutionState.VERIFICATION_PENDING) {
            if (PlannerResultSemantics.isSafeStageContinuation(latest) && !stopped()) {
                owner.resumeStageChainForTask(id, app, NoopChatListener)
            }
            return "Tahap diproses. Periksa kelanjutan dan verifikasi."
        }
        return if (result.goalVerified && result.status == PlannerStatus.SUCCEEDED &&
            latest.status == PlannerStatus.SUCCEEDED) "Tujuan terverifikasi oleh perencana."
        else status(latest.status)
    }

    fun status(value: String): String = when (value) {
        PlannerStatus.SUCCEEDED -> "Tahap selesai. Lihat verifikasi tujuan."
        PlannerStatus.RESULT_UNKNOWN -> "Hasil belum diketahui"
        PlannerStatus.WAITING_RESULT -> "Menunggu hasil"
        PlannerStatus.WAITING_APPROVAL -> "Menunggu persetujuan"
        PlannerStatus.CANCELLED -> "Dibatalkan"
        PlannerStatus.RUNNING -> "Sedang berjalan"
        PlannerStatus.READY, PlannerStatus.PLANNED -> "Dalam persiapan"
        PlannerStatus.BLOCKED -> "Terblokir"
        PlannerStatus.FAILED -> "Gagal"
        else -> UNKNOWN
    }
}
