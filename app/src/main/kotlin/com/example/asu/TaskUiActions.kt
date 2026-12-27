package com.example.asu

import android.content.Context
import com.example.asu.chat.NoopChatListener
import com.example.asu.chat.StageChainCheckpointRepository
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.*
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.AttestationAuthority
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
        if (stopped() || dao.getTask(id) != row || !com.example.asu.chat.ManagedPlan.admitted(app, row)) return STALE
        if (request == null) {
            if (!resumable(row)) return STALE
        } else {
            if (!claim(dao, row, request, ::stopped)) return STALE
            if (stopped() || !request.isValid) {
                ActionApprovalManager.reject(request.requestId)
                return STALE
            }
        }
        val result = MultiStepPlanner(dao, owner.memoryManager).resumeTask(id, app, shouldStopBeforeNextStep = ::stopped)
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

    suspend fun reprioritizeQueuedTask(
        dao: PlannerDao,
        expected: PlannerEntity,
        priority: Int
    ): String {
        if (expected.status != PlannerStatus.READY) return STALE
        if (dao.getTask(expected.taskId) != expected) return STALE
        val boundedPriority = priority.coerceIn(-100, 100)
        if (boundedPriority == expected.priority) {
            return "Prioritas tugas sudah $boundedPriority. Urutan antrean memakai prioritas tertinggi lalu FIFO."
        }
        val updated = MultiStepPlanner(dao).setTaskPriority(expected, boundedPriority) ?: return STALE
        return if (updated.priority == boundedPriority) {
            "Prioritas tugas tersimpan: $boundedPriority. Antrean akan memakai nilai ini sebelum task diklaim."
        } else STALE
    }

    /**
     * UI cancellation and D revocation share one path. PENDING is also a stop request:
     * the dispatched side effect may still finish, but its D attempt may no longer
     * publish an E1 experience after the user's stop.
     */
    suspend fun cancelPlannerTask(context: Context, dao: PlannerDao, observed: PlannerEntity): String {
        // Keep emergency stop available for legacy jobs, but never let a different
        // known profile revoke another owner's task.
        if (observed.stageChainState.isNotBlank() || !com.example.asu.chat.ManagedPlan.admitted(context, observed)) {
            val owner = com.example.asu.policy.AttestationAuthority.binding(context, observed)
            if (owner != null && owner.profile != com.example.asu.prefs.UserPrefs(context).recoveryScope()?.profileId) {
                return "Pembatalan ditahan. Gunakan profil pemilik tugas."
            }
        }
        val result = dao.cancelObserved(observed)
        if (result == StopResult.UNCHANGED) return result.message

        val repository = StageChainCheckpointRepository(dao)
        // Row-aware: an incomplete but still parseable checkpoint must never become
        // authoritative evidence for a D revocation set.
        val chainCheck = repository.inspect(observed)
        val chain = chainCheck.chain
        val chainDecodeFailed = chainCheck.state == StageChainCheckpointRepository.RowState.CORRUPT
        val operationIds = (chain?.dAttestationOperationIds.orEmpty() + observed.taskId)
            .filter { it.isNotBlank() }.toSortedSet()

        val fence = if (chain != null) {
            repository.markRevocationPending(
                context.applicationContext, chain.chainId, operationIds
            )
        } else null
        val durablePending = if (fence == StageChainCheckpointRepository.RevocationFence.FENCED) {
            repository.pendingRevocations().chains.firstOrNull { it.chainId == chain?.chainId }
        } else null
        val identitySetConfirmed = fence != StageChainCheckpointRepository.RevocationFence.FENCED ||
            durablePending != null
        val idsToRevoke = (durablePending?.dAttestationOperationIds ?: operationIds)
            .plus(observed.taskId).filter { it.isNotBlank() }.toSortedSet()

        var allRevoked = true
        for (operationId in idsToRevoke) {
            val revoked = try {
                AttestationAuthority.cancelWithProjectionBarrier(
                    context.applicationContext, operationId, "planner task stopped by user"
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (!revoked) allRevoked = false
        }

        if (chain == null && !chainDecodeFailed) {
            return if (allRevoked) result.message else {
                result.message + " Otoritas D belum mengonfirmasi pencabutan klaim; hasil penghentian perlu diperiksa."
            }
        }

        if (chain != null && fence == StageChainCheckpointRepository.RevocationFence.FENCED &&
            identitySetConfirmed && allRevoked) {
            return try {
                if (repository.clear(context.applicationContext, chain.chainId)) {
                    result.message
                } else {
                    result.message + " Pencabutan D terkonfirmasi, tetapi checkpoint tertutup masih dipertahankan untuk pembersihan."
                }
            } catch (_: Exception) {
                result.message + " Pencabutan D terkonfirmasi, tetapi checkpoint tertutup masih dipertahankan untuk pembersihan."
            }
        }

        val reason = when {
            chainDecodeFailed -> "Identitas rantai tidak dapat dibaca; hanya identitas tugas aktif yang dicabut."
            !identitySetConfirmed -> "Kumpulan operation ID dari checkpoint tertutup tidak dapat dibaca; metadata tetap dipertahankan."
            !allRevoked -> "Sebagian pencabutan D belum terkonfirmasi; checkpoint tertutup dipertahankan untuk retry."
            fence == StageChainCheckpointRepository.RevocationFence.FAILED ->
                "Checkpoint revocation belum dapat disimpan; metadata rantai tidak dihapus."
            else -> "Checkpoint rantai tidak ditemukan; seluruh identitas D belum dapat dibuktikan telah dipagari."
        }
        return result.message + " " + reason + " Periksa hasil penghentian sebelum melanjutkan."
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
