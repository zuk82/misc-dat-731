package com.example.asu.integration

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.AsuApplication
import com.example.asu.core.ApprovalReceiverContract
import com.example.asu.core.AsuMode
import com.example.asu.core.ModeAction
import com.example.asu.core.ModeGateDecision
import com.example.asu.core.StructuredErrorLogger
import com.example.asu.executor.ActionExecutor
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.MessageEntity
import com.example.asu.monitor.InteractionSession
import com.example.asu.monitor.ModeGate
import com.example.asu.monitor.ModeStore
import com.example.asu.chat.ApprovalResultDisposition
import com.example.asu.chat.ChatExecutionFeedback
import com.example.asu.chat.NoopChatListener
import com.example.asu.planner.ApprovalLifecyclePolicy
import com.example.asu.planner.GoalExecutionState
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalNotifier
import com.example.asu.policy.ApprovalOrigin
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Receiver aman untuk menangani aksi dari tombol Notifikasi Android (Setujui / Tolak).
 * Seluruh pekerjaan async receiver memakai goAsync() dan process-owned application scope.
 */
class ActionApprovalReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val appContext = context.applicationContext ?: context
        val application = appContext as? AsuApplication
        if (application == null) {
            Log.e(TAG, "APPROVAL_RECEIVER_APPLICATION_SCOPE_UNAVAILABLE")
            return
        }

        when (intent.action) {
            ACTION_APPROVE -> {
                if (!inFlightApprovals.add(requestId)) {
                    Log.w(TAG, "Permintaan persetujuan $requestId sedang dalam eksekusi; penekanan berulang diabaikan.")
                    return
                }

                // Acquire PendingResult before any branch can start asynchronous database work.
                val pendingResult = goAsync()
                val receiverJob = launchReceiverWork(application.applicationScope, pendingResult::finish) {
                    try {
                        processApproval(application, appContext, requestId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.e(TAG, "Gagal memproses approval dari notifikasi untuk request $requestId", error)
                        val currentReq = ActionApprovalManager.getRequest(requestId)
                        if (currentReq?.status == ApprovalRequestStatus.APPROVED) {
                            currentReq.status = ApprovalRequestStatus.REJECTED
                        }
                        throw error
                    } finally {
                        inFlightApprovals.remove(requestId)
                    }
                }
                // Also release the in-flight guard if the process scope is already cancelled
                // and the coroutine body never gets a chance to enter its try/finally.
                receiverJob.invokeOnCompletion { inFlightApprovals.remove(requestId) }
            }

            ACTION_REJECT -> {
                val req = ActionApprovalManager.getRequest(requestId)
                ActionApprovalManager.reject(requestId)
                ActionApprovalNotifier.dismissNotification(appContext, requestId)
                Log.i(TAG, "Menerima aksi Tolak dari notifikasi untuk requestId=$requestId")

                val pendingResult = goAsync()
                launchReceiverWork(application.applicationScope, pendingResult::finish) {
                    val targetDesc = if (req != null) "${req.action} pada ${req.target}" else "ID: $requestId"
                    AppDatabase.getInstance(appContext).chatDao().insertMessage(
                        MessageEntity(
                            role = "assistant",
                            content = "❌ [Persetujuan Notifikasi] Permintaan aksi $targetDesc ditolak oleh pengguna."
                        )
                    )
                }
            }
        }
    }

    private suspend fun processApproval(
        application: AsuApplication,
        appContext: Context,
        requestId: String
    ) {
        val req = ActionApprovalManager.getRequest(requestId)
        ActionApprovalNotifier.dismissNotification(appContext, requestId)

        if (req == null || req.isExpired || req.status != ApprovalRequestStatus.PENDING) {
            Log.w(TAG, "Persetujuan diabaikan: request $requestId tidak ditemukan, kedaluwarsa, atau sudah diproses.")
            insertStatusMessage(
                appContext,
                "⚠️ [Persetujuan Notifikasi] Permintaan persetujuan tidak ditemukan atau telah kedaluwarsa."
            )
            return
        }

        val approvalMode = try {
            ModeStore(appContext).get()
        } catch (error: Exception) {
            Log.e(TAG, "Gagal membaca mode saat approval; fail-closed ke OFF", error)
            AsuMode.OFF
        }
        val approvalSession = try {
            InteractionSession(appContext)
        } catch (error: Exception) {
            Log.e(TAG, "Gagal membuat sesi interaksi saat approval", error)
            null
        }
        if (approvalMode == AsuMode.MONITOR) {
            try {
                approvalSession?.start()
            } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuApprovalReceiver", "APPROVAL_SESSION_START_FAILED", error)
            }
        }
        val sessionActive = approvalMode == AsuMode.MONITOR && try {
            approvalSession?.isActive() == true
        } catch (error: Exception) {
            Log.e(TAG, "Gagal memeriksa sesi approval; akses ditolak", error)
            false
        }
        val approvalGate = ModeGate.evaluate(
            approvalMode,
            ModeAction.APPROVAL,
            sessionActive,
            ModeGate.isScreenInteractive(appContext)
        )
        if (approvalGate != ModeGateDecision.ALLOW) {
            val gateMessage = if (approvalGate == ModeGateDecision.MODE_OFF) {
                "Mode aSu OFF. Permintaan tetap menunggu; aktifkan MONITOR/ON lalu setujui kembali dari chat."
            } else {
                ModeGate.message(approvalGate)
            }
            Log.w(TAG, "APPROVAL_MODE_GATE_BLOCKED")
            insertStatusMessage(appContext, "⏸️ [Persetujuan Notifikasi] $gateMessage")
            return
        }

        if (Policy.isCoreHardBlocked(req.packageName) || !Policy.isValidPackageName(req.packageName)) {
            ActionApprovalManager.reject(requestId)
            Log.w(TAG, "Persetujuan ditolak keras (HardBlock / Invalid) untuk paket: ${req.packageName}")
            insertStatusMessage(
                appContext,
                "🚫 [Persetujuan Notifikasi] Ditolak: Paket ${req.packageName} diblokir permanen oleh sistem keamanan (HardBlock)."
            )
            return
        }

        // Recheck mode setelah goAsync; OFF tidak boleh mengeksekusi approval lama.
        val executionMode = try {
            ModeStore(appContext).get()
        } catch (error: Exception) {
            Log.e(TAG, "Gagal membaca ulang mode sebelum eksekusi approval; fail-closed ke OFF", error)
            AsuMode.OFF
        }
        if (executionMode == AsuMode.OFF) {
            val stillPending = ActionApprovalManager.keepPendingIfUnchanged(requestId)
            insertStatusMessage(
                appContext,
                if (stillPending) {
                    "⏸️ Mode berubah ke OFF sebelum eksekusi. Persetujuan tetap menunggu; aktifkan mode lalu setujui kembali."
                } else {
                    "⚠️ Mode berubah ke OFF, dan persetujuan sudah tidak lagi berstatus menunggu. Tidak ada tindakan yang dijalankan."
                }
            )
            return
        }

        val database = AppDatabase.getInstance(appContext)
        val plannerDao = database.plannerDao()
        if (req.taskId.isNotBlank() && plannerDao.getTask(req.taskId)?.let {
                !com.example.asu.chat.ManagedPlan.admitted(appContext, it)
            } == true) return
        val chainStopped = application.chatOrchestrator.isTaskStopRequested(appContext, req.taskId)
        val preApproval = ApprovalLifecyclePolicy.validate(
            request = req,
            plannerDao = plannerDao,
            expectedStatus = ApprovalRequestStatus.PENDING,
            chainStopped = chainStopped
        )
        if (!preApproval.valid) {
            ActionApprovalManager.reject(requestId)
            insertStatusMessage(
                appContext,
                "⚠️ [Persetujuan Notifikasi] Persetujuan tidak dilanjutkan: ${preApproval.reason}"
            )
            return
        }

        val approvedNow = ActionApprovalManager.approve(requestId)
        if (!approvedNow) {
            insertStatusMessage(
                appContext,
                "⚠️ [Persetujuan Notifikasi] Gagal memproses persetujuan: permintaan telah digunakan, kedaluwarsa, atau dibatalkan."
            )
            return
        }

        val approvedValidation = ApprovalLifecyclePolicy.validate(
            request = req,
            plannerDao = plannerDao,
            expectedStatus = ApprovalRequestStatus.APPROVED,
            chainStopped = application.chatOrchestrator.isTaskStopRequested(appContext, req.taskId)
        )
        if (!approvedValidation.valid) {
            ActionApprovalManager.reject(requestId)
            insertStatusMessage(
                appContext,
                "⚠️ [Persetujuan Notifikasi] Persetujuan dibatalkan sebelum eksekusi: ${approvedValidation.reason}"
            )
            return
        }

        if (req.origin == ApprovalOrigin.PLANNER) {
            val taskToResume = approvedValidation.task
            if (taskToResume == null || !ApprovalLifecyclePolicy.claimForDispatch(approvedValidation, plannerDao)) {
                ActionApprovalManager.reject(requestId)
                insertStatusMessage(
                    appContext,
                    "⚠️ [Persetujuan Notifikasi] Persetujuan tidak dilanjutkan: tugas berubah atau dibatalkan sebelum eksekusi."
                )
                return
            }
            val planner = com.example.asu.planner.MultiStepPlanner(plannerDao)
            val resumeResult = planner.resumeTask(
                taskId = taskToResume.taskId,
                context = appContext,
                shouldStopBeforeNextStep = {
                    application.chatOrchestrator.isTaskStopRequested(appContext, taskToResume.taskId)
                }
            )
            val reportMsg = when (resumeResult.goalState) {
                GoalExecutionState.GOAL_VERIFIED ->
                    "✅ [Persetujuan Notifikasi] Rencana ${req.taskId} berhasil diselesaikan: ${resumeResult.message}"
                GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                    "⏳ [Persetujuan Notifikasi] Rencana ${req.taskId}: tahap selesai, tetapi tujuan belum terbukti; melanjutkan..."
                GoalExecutionState.VERIFICATION_PENDING ->
                    "⏳ [Persetujuan Notifikasi] Rencana ${req.taskId}: verifikasi hasil masih diperlukan."
                GoalExecutionState.WAITING_APPROVAL ->
                    "⏸️ [Persetujuan Notifikasi] Rencana ${req.taskId} menunggu persetujuan berikutnya: ${resumeResult.message}"
                else ->
                    "⚠️ [Persetujuan Notifikasi] Status rencana ${req.taskId}: ${resumeResult.message}"
            }
            insertStatusMessage(appContext, reportMsg)
            if (resumeResult.goalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ||
                resumeResult.goalState == GoalExecutionState.VERIFICATION_PENDING
            ) {
                application.chatOrchestrator.resumeStageChainForTask(
                    taskToResume.taskId,
                    appContext,
                    NoopChatListener
                )
            }
            return
        }

        if (req.origin != ApprovalOrigin.STANDALONE) {
            ActionApprovalManager.reject(requestId)
            insertStatusMessage(
                appContext,
                "⚠️ [Persetujuan Notifikasi] Asal persetujuan tidak dikenali; aksi tidak dijalankan."
            )
            return
        }

        val executor = ActionExecutor()
        val result = if (req.action == "openApp") executor.resumeOpen(appContext, req)
        else executor.executeAction(
            action = req.action,
            target = req.target,
            context = appContext,
            details = req.details,
            taskId = req.taskId,
            stepId = req.stepId
        ) { asyncResult ->
            // The receiver PendingResult belongs to the initial broadcast only. A later
            // Termux callback uses the application scope and never touches that finished token.
            application.applicationScope.launch {
                try {
                    val asyncReport = "Hasil eksekusi lanjutan (${req.action}): ${asyncResult.message}"
                    insertStatusMessage(appContext, asyncReport)
                } catch (error: Exception) {
                    Log.e(TAG, "Gagal mencatat update hasil async ke database", error)
                }
            }
        }

        when (ChatExecutionFeedback.approvalDisposition(result)) {
            ApprovalResultDisposition.VERIFIED,
            ApprovalResultDisposition.DISPATCHED -> ActionApprovalManager.markConsumed(requestId)
            ApprovalResultDisposition.FAILED -> ActionApprovalManager.markRejected(requestId)
        }

        val safeDetails = if (req.details.isNotBlank()) " [Detail: ${Redactor.redact(req.details)}]" else ""
        val reportMsg = "[Persetujuan Notifikasi] $safeDetails " +
            ChatExecutionFeedback.approvalResult(req.action, req.target, result)
        insertStatusMessage(appContext, reportMsg)
    }

    private suspend fun insertStatusMessage(context: Context, message: String) {
        AppDatabase.getInstance(context).chatDao().insertMessage(
            MessageEntity(role = "assistant", content = message)
        )
    }

    companion object {
        private const val TAG = "ActionApprovalReceiver"
        const val ACTION_APPROVE = ApprovalReceiverContract.ACTION_APPROVE
        const val ACTION_REJECT = ApprovalReceiverContract.ACTION_REJECT
        const val EXTRA_REQUEST_ID = ApprovalReceiverContract.EXTRA_REQUEST_ID
        private val inFlightApprovals = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    }
}

/**
 * Shared lifecycle wrapper for receiver work. Keeping finish in finally makes all early
 * returns and exceptions release Android's BroadcastReceiver PendingResult exactly once.
 */
internal fun launchReceiverWork(
    scope: CoroutineScope,
    finish: () -> Unit,
    block: suspend () -> Unit
): Job {
    val finished = AtomicBoolean(false)
    fun finishOnce() {
        if (finished.compareAndSet(false, true)) {
            try {
                finish()
            } catch (error: Exception) {
                Log.e("ActionApprovalReceiver", "ASYNC_RECEIVER_FINISH_FAILED", error)
            }
        }
    }

    return try {
        val job = scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("ActionApprovalReceiver", "ASYNC_RECEIVER_WORK_FAILED", error)
            } finally {
                finishOnce()
            }
        }
        // Also runs when an already-cancelled application scope prevents the body from starting.
        job.invokeOnCompletion { finishOnce() }
        job
    } catch (error: Exception) {
        Log.e("ActionApprovalReceiver", "ASYNC_RECEIVER_LAUNCH_FAILED", error)
        finishOnce()
        throw error
    }
}
