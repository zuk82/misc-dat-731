package com.example.asu.chat

import android.content.Context
import com.example.asu.executor.ActionExecutor
import com.example.asu.planner.ApprovalLifecyclePolicy
import com.example.asu.planner.GoalExecutionState
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalNotifier
import com.example.asu.policy.ApprovalOrigin
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import com.example.asu.planner.ApprovalValidation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Owns approval, rejection, and approval-recovery command flows.
 *
 * The coordinator receives orchestration callbacks for chain lifecycle/inspection,
 * keeping AsuChatOrchestrator focused on intent handling and stage scheduling.
 * Approval policy and resume behavior remain unchanged.
 */
internal class ChatApprovalCommandHandler(
    private val plannerDao: PlannerDao,
    private val multiStepPlanner: MultiStepPlanner,
    private val actionExecutor: ActionExecutor,
    private val stageChainJobs: StageChainJobRegistry,
    private val latestChainStates: suspend (Context) -> List<ChainState>,
    private val launchChain: (ChainState, String, Context, ChatOrchestratorListener, GoalExecutionState?) -> Unit,
    private val removeActiveInitialChainReservation: (String) -> Unit,
    private val inspectExpiredTask: suspend (PlannerEntity, Context, ChatOrchestratorListener, ChainState?) -> Unit,
    private val verifiedLaunch: (suspend (Context, LaunchPlan, com.example.asu.policy.ActionApprovalRequest) ->
        com.example.asu.executor.ActionResult)? = null,
    private val verifiedLink: (suspend (Context, com.example.asu.policy.ActionApprovalRequest) ->
        com.example.asu.executor.ActionResult)? = null
) {
    suspend fun handleApprovalCommand(
        trimmed: String,
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        withContext(Dispatchers.Main) {
            listener.onUserMessageAdded(trimmed)
        }

        val tokens = trimmed.split(Regex("""\s+"""))
        val explicitId = if (tokens.size > 1 && tokens[0].lowercase(Locale.ROOT) != "ya") tokens[1]
        else if (tokens.size > 2) tokens[2]
        else null

        val pendingList = ActionApprovalManager.getPendingRequests()

        if (pendingList.isEmpty()) {
            // Permintaan tindakan berada di RAM; setelah proses mati, pulihkan konteks dari task Room.
            val waitingTasks = plannerDao.getTasksByStatus(PlannerStatus.WAITING_APPROVAL).filter { ManagedPlan.admitted(context, it) }
            when (val match = ApprovalCommandResolver.resolveTask(waitingTasks, explicitId)) {
                is ApprovalTaskMatch.Single -> {
                    resumeWaitingTaskAfterRecoveredApproval(match.task, context, listener)
                    return
                }
                is ApprovalTaskMatch.Ambiguous -> {
                    val hint = "⚠️ ID tugas \"$explicitId\" tidak unik. Gunakan ID tugas lengkap."
                    withContext(Dispatchers.Main) {
                        listener.onAiMessageAdded(hint)
                        listener.onSpeechRequested(hint)
                    }
                    return
                }
                ApprovalTaskMatch.None -> Unit
            }

            val recoveryHint = when {
                waitingTasks.isEmpty() -> "ℹ️ Tidak ada permintaan aksi aktif atau tugas yang menunggu persetujuan."
                explicitId != null -> "⚠️ Tugas menunggu persetujuan dengan ID \"$explicitId\" tidak ditemukan."
                else -> "Ada ${waitingTasks.size} tugas yang menunggu persetujuan. Gunakan 'setuju <ID tugas>':\\n" +
                    waitingTasks.joinToString("\\n") { "• ${it.taskId.takeLast(6)} — ${Redactor.redact(it.userGoal).take(70)}" }
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(recoveryHint)
                listener.onSpeechRequested(recoveryHint)
            }
            return
        }

        val targetReq = when (val match = ApprovalCommandResolver.resolveRequest(pendingList, explicitId)) {
            is ApprovalRequestMatch.Single -> match.request
            is ApprovalRequestMatch.Ambiguous -> {
                val ambiguousMsg = "⚠️ ID persetujuan \"$explicitId\" tidak unik. Gunakan ID permintaan lengkap; tidak ada persetujuan yang diproses."
                withContext(Dispatchers.Main) {
                    listener.onAiMessageAdded(ambiguousMsg)
                    listener.onSpeechRequested(ambiguousMsg)
                }
                return
            }
            ApprovalRequestMatch.None -> null
        }

        if (explicitId != null && targetReq == null) {
            val notFoundMsg = "⚠️ Permintaan persetujuan dengan ID \"$explicitId\" tidak ditemukan atau telah kedaluwarsa."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(notFoundMsg)
                listener.onSpeechRequested(notFoundMsg)
            }
            return
        }

        if (targetReq == null) {
            val listMsg = "Terdapat ${pendingList.size} permintaan persetujuan aktif. Mohon sebutkan ID permintaan (contoh: 'setuju <ID>'):\n" +
                pendingList.joinToString("\n") { req ->
                    "• ID: ${req.requestId.takeLast(6)} - ${req.action} pada ${req.target} (${req.packageName})"
                }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(listMsg)
                listener.onSpeechRequested("Terdapat beberapa permintaan persetujuan. Mohon sebutkan ID permintaan yang dimaksud.")
            }
            return
        }

        if (targetReq.isExpired) {
            val expiredMsg = "⚠️ Permintaan persetujuan telah kedaluwarsa. Silakan ulangi perintah aksi."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(expiredMsg)
                listener.onSpeechRequested(expiredMsg)
            }
            return
        }

        if (Policy.isCoreHardBlocked(targetReq.packageName) || !Policy.isValidPackageName(targetReq.packageName)) {
            ActionApprovalManager.reject(targetReq.requestId)
            val blockedMsg = "🚫 Permintaan ditolak: Paket ${targetReq.packageName} diblokir permanen oleh sistem keamanan (HardBlock)."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(blockedMsg)
                listener.onSpeechRequested(blockedMsg)
            }
            return
        }

        if (targetReq.taskId.isNotBlank() && plannerDao.getTask(targetReq.taskId)?.let { !ManagedPlan.admitted(context, it) } == true) {
            withContext(Dispatchers.Main) { listener.onAiMessageAdded("Persetujuan ditahan. Periksa profil pemilik.") }
            return
        }
        val approvalChain = latestChainStates(context).firstOrNull { it.taskId == targetReq.taskId }
        val chainStopped = approvalChain?.let { stageChainJobs.isStopRequested(it.chainId) } == true
        val preApproval = ApprovalLifecyclePolicy.validate(
            request = targetReq,
            plannerDao = plannerDao,
            expectedStatus = ApprovalRequestStatus.PENDING,
            chainStopped = chainStopped
        )
        if (!preApproval.valid) {
            ActionApprovalManager.reject(targetReq.requestId)
            ActionApprovalNotifier.dismissNotification(context, targetReq.requestId)
            val invalidMsg = "⚠️ Persetujuan tidak dilanjutkan: ${preApproval.reason}"
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(invalidMsg)
                listener.onSpeechRequested(invalidMsg)
            }
            return
        }

        val approved = ActionApprovalManager.approve(targetReq.requestId)
        if (!approved) {
            val failMsg = "⚠️ Gagal memproses persetujuan: status tidak valid, sudah digunakan, atau kedaluwarsa."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(failMsg)
                listener.onSpeechRequested(failMsg)
            }
            return
        }

        val approvedValidation = ApprovalLifecyclePolicy.validate(
            request = targetReq,
            plannerDao = plannerDao,
            expectedStatus = ApprovalRequestStatus.APPROVED,
            chainStopped = chainStopped
        )
        if (!approvedValidation.valid) {
            ActionApprovalManager.reject(targetReq.requestId)
            ActionApprovalNotifier.dismissNotification(context, targetReq.requestId)
            val invalidMsg = "⚠️ Persetujuan dibatalkan sebelum eksekusi: ${approvedValidation.reason}"
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(invalidMsg)
                listener.onSpeechRequested(invalidMsg)
            }
            return
        }

        ActionApprovalNotifier.dismissNotification(context, targetReq.requestId)
        val safeTarget = Redactor.redact(targetReq.target)
        val safeDetails = if (targetReq.details.isNotBlank()) " [Detail: ${Redactor.redact(targetReq.details)}]" else ""
        val safeReason = if (targetReq.reason.isNotBlank()) " [${Redactor.redact(targetReq.reason)}]" else ""
        val feedback = "Persetujuan dicatat: ${targetReq.action} pada $safeTarget (${targetReq.packageName})$safeDetails$safeReason. Memproses eksekusi..."
        withContext(Dispatchers.Main) {
            listener.onAiMessageAdded(feedback)
            listener.onSpeechRequested(feedback)
        }

        if (targetReq.origin == ApprovalOrigin.PLANNER) {
            val taskToResume = approvedValidation.task
            if (taskToResume == null) {
                ActionApprovalManager.reject(targetReq.requestId)
                val missingMsg = "⚠️ Tugas rencana terkait (${targetReq.taskId}) tidak ditemukan di database."
                withContext(Dispatchers.Main) {
                    listener.onAiMessageAdded(missingMsg)
                    listener.onSpeechRequested(missingMsg)
                }
                return
            }
            val ageMs = System.currentTimeMillis() - taskToResume.updatedAt
            if (!ResumePolicy.shouldAutoResume(taskToResume.parseSteps(), ageMs)) {
                ActionApprovalManager.reject(targetReq.requestId)
                ActionApprovalNotifier.dismissNotification(context, targetReq.requestId)
                inspectExpiredTask(taskToResume, context, listener, approvalChain)
                return
            }
            val approvalChainReserved = approvalChain?.let { stageChainJobs.register(it.chainId) } == true
            if (!ApprovalLifecyclePolicy.claimForDispatch(approvedValidation, plannerDao)) {
                if (approvalChainReserved && approvalChain != null) stageChainJobs.unregister(approvalChain.chainId)
                ActionApprovalManager.reject(targetReq.requestId)
                val staleMsg = "⚠️ Persetujuan tidak dilanjutkan: tugas berubah atau dibatalkan sebelum eksekusi."
                withContext(Dispatchers.Main) {
                    listener.onAiMessageAdded(staleMsg)
                    listener.onSpeechRequested(staleMsg)
                }
                return
            }
            val resumeResult = try {
                multiStepPlanner.resumeTask(
                    taskId = taskToResume.taskId,
                    context = context,
                    onStepProgress = { step, current, total ->
                        val progressMsg = "Langkah $current/$total: ${step.description.ifBlank { step.action }} [${step.status}]"
                        listener.onAiMessageAdded(progressMsg)
                        listener.onSpeechRequested(progressMsg)
                    },
                    onAsyncResult = { asyncRes ->
                        val asyncMsg = "Hasil asinkron: ${asyncRes.message}"
                        listener.onAiMessageAdded(asyncMsg)
                        listener.onSpeechRequested(asyncMsg)
                    },
                    onExecutionEvent = { event ->
                        listener.onAiMessageAdded(PlannerExecutionEventFormatter.format(event))
                    },
                    shouldStopBeforeNextStep = { approvalChain?.let { stageChainJobs.isStopRequested(it.chainId) } == true }
                )
            } catch (error: Exception) {
                if (approvalChainReserved && approvalChain != null) stageChainJobs.unregister(approvalChain.chainId)
                throw error
            }
            if (approvalChainReserved && approvalChain != null) {
                removeActiveInitialChainReservation(approvalChain.chainId)
            }
            approvalChain?.let { savedChain ->
                launchChain(savedChain, resumeResult.status, context, listener, resumeResult.goalState)
            }
            val finishMsg = when (resumeResult.goalState) {
                GoalExecutionState.GOAL_VERIFIED ->
                    "✅ Rencana berhasil diselesaikan: ${resumeResult.message}"
                GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                    "⏳ Persetujuan diproses; tahap selesai tetapi tujuan belum terbukti. Melanjutkan..."
                GoalExecutionState.VERIFICATION_PENDING ->
                    "⏳ Persetujuan diproses; verifikasi hasil masih diperlukan."
                GoalExecutionState.UNCERTAIN_DISPATCH ->
                    "⚠️ Persetujuan diproses, tetapi hasil aksi belum dapat dipastikan; aksi tidak diulang otomatis."
                GoalExecutionState.WAITING_APPROVAL ->
                    "⏸️ Rencana berlanjut dan menunggu persetujuan berikutnya: ${resumeResult.message}"
                else -> "Status rencana: ${resumeResult.message}"
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(finishMsg)
                listener.onSpeechRequested(finishMsg)
            }
            return
        }

        if (targetReq.origin != ApprovalOrigin.STANDALONE) {
            ActionApprovalManager.reject(targetReq.requestId)
            val originMsg = "⚠️ Asal persetujuan tidak dikenali; aksi tidak dijalankan."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(originMsg)
                listener.onSpeechRequested(originMsg)
            }
            return
        }

        // Aksi standalone yang eksplisit tetap berjalan langsung.
        val launch = LaunchPlan.approved(targetReq)
        val result = if (LinkSequence.TAG in targetReq.details) {
            verifiedLink?.invoke(context, targetReq) ?: com.example.asu.executor.ActionResult(
                com.example.asu.executor.ActionStatus.REJECTED, "Rangkaian tidak tersedia.")
        } else if (launch != null && verifiedLaunch != null &&
            com.example.asu.prefs.UserPrefs(context).currentChatHistoryScope() != null)
            verifiedLaunch.invoke(context, launch, targetReq)
        else if (targetReq.action == "openApp") actionExecutor.resumeOpen(context, targetReq)
        else actionExecutor.executeAction(
            action = targetReq.action,
            target = targetReq.target,
            context = context,
            details = targetReq.details,
            taskId = targetReq.taskId,
            stepId = targetReq.stepId
        ) { asyncResult ->
            val asyncMsg = if (asyncResult.action in setOf("runTermux", "runTermuxScript"))
                ChatExecutionFeedback.asyncResult(asyncResult, true)
            else "Hasil: ${asyncResult.message}"
            listener.onAiMessageAdded(asyncMsg)
            listener.onSpeechRequested(asyncMsg)
        }

        // Finalisasi terminal berdasarkan ID; status dan pembersihan map dilakukan atomik oleh manager.
        when (ChatExecutionFeedback.approvalDisposition(result)) {
            ApprovalResultDisposition.VERIFIED,
            ApprovalResultDisposition.DISPATCHED -> ActionApprovalManager.markConsumed(targetReq.requestId)
            ApprovalResultDisposition.FAILED -> ActionApprovalManager.markRejected(targetReq.requestId)
        }

        withContext(Dispatchers.Main) {
            val execMsg = ChatExecutionFeedback.approvalResult(targetReq.action, targetReq.target, result)
            listener.onAiMessageAdded(execMsg)
            listener.onSpeechRequested(execMsg)
        }
    }

    /**
     * Setelah proses mati, request approval dalam RAM hilang tetapi task WAITING_APPROVAL tersimpan.
     * Satu perintah "setuju" membangun ulang target, memvalidasi izin sekali pakai, lalu melanjutkan.
     * Package HardBlock (termasuk aturan HardBlock buatan pengguna) tetap diperiksa oleh kebijakan eksekusi.
     */

    private suspend fun resumeWaitingTaskAfterRecoveredApproval(
        task: PlannerEntity,
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        val ageMs = System.currentTimeMillis() - task.updatedAt
        if (!ResumePolicy.shouldAutoResume(task.parseSteps(), ageMs)) {
            inspectExpiredTask(task, context, listener, null)
            return
        }
        val recoveredValidation = ApprovalLifecyclePolicy.validateRecoveredTask(task, plannerDao)
        if (!recoveredValidation.valid) {
            val msg = "⚠️ Pemulihan persetujuan tidak berlaku: ${recoveredValidation.reason}"
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(msg)
                listener.onSpeechRequested(msg)
            }
            return
        }
        // Jalankan ulang hanya langkah yang memang ditahan; policy akan membuat ulang request bila masih diperlukan.
        val recoveredChain = latestChainStates(context).firstOrNull { it.taskId == task.taskId }
        val recoveredChainReserved = recoveredChain?.let { stageChainJobs.register(it.chainId) } == true
        val probe = try {
            multiStepPlanner.resumeTask(
                taskId = task.taskId,
                context = context,
                shouldStopBeforeNextStep = { recoveredChain?.let { stageChainJobs.isStopRequested(it.chainId) } == true }
            )
        } catch (error: Exception) {
            if (recoveredChainReserved && recoveredChain != null) stageChainJobs.unregister(recoveredChain.chainId)
            throw error
        }
        val restoredRequest = ActionApprovalManager.getPendingRequests()
            .firstOrNull { it.taskId == task.taskId }

        if (restoredRequest == null) {
            if (recoveredChainReserved && recoveredChain != null) removeActiveInitialChainReservation(recoveredChain.chainId)
            recoveredChain?.let { saved -> launchChain(saved, probe.status, context, listener, probe.goalState) }
            val msg = when (probe.goalState) {
                GoalExecutionState.GOAL_VERIFIED ->
                    "✅ Tugas yang tertunda berhasil dilanjutkan: ${probe.message}"
                GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                    "⏳ Tugas tertunda dilanjutkan; tahap selesai tetapi tujuan belum terbukti."
                GoalExecutionState.VERIFICATION_PENDING ->
                    "⏳ Tugas tertunda dilanjutkan; verifikasi hasil masih diperlukan."
                GoalExecutionState.BLOCKED ->
                    "🚫 Tugas tetap diblokir oleh kebijakan keamanan: ${probe.message}"
                GoalExecutionState.UNCERTAIN_DISPATCH ->
                    "⚠️ Hasil tugas masih belum dapat dipastikan; aksi tidak diulang secara buta."
                else -> "Status pemulihan tugas: ${probe.message}"
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(msg)
                listener.onSpeechRequested(msg)
            }
            return
        }

        if (Policy.isCoreHardBlocked(restoredRequest.packageName) ||
            !Policy.isValidPackageName(restoredRequest.packageName)
        ) {
            if (recoveredChainReserved && recoveredChain != null) stageChainJobs.unregister(recoveredChain.chainId)
            ActionApprovalManager.reject(restoredRequest.requestId)
            val msg = "🚫 Package ${restoredRequest.packageName} diblokir permanen; izin tugas tidak dibuat."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(msg)
                listener.onSpeechRequested(msg)
            }
            return
        }

        val pending = ApprovalLifecyclePolicy.validate(restoredRequest, plannerDao)
        val approved = pending.valid && ActionApprovalManager.approve(restoredRequest.requestId)
        val claimable = if (approved) ApprovalLifecyclePolicy.validate(
            restoredRequest, plannerDao, ApprovalRequestStatus.APPROVED,
            chainStopped = recoveredChain?.let { stageChainJobs.isStopRequested(it.chainId) } == true
        ) else ApprovalValidation(valid = false)
        if (!claimable.valid || !ApprovalLifecyclePolicy.claimForDispatch(claimable, plannerDao)) {
            if (recoveredChainReserved && recoveredChain != null) stageChainJobs.unregister(recoveredChain.chainId)
            ActionApprovalManager.reject(restoredRequest.requestId)
            val msg = "⚠️ Pemulihan persetujuan dibatalkan: tugas berubah atau dibatalkan sebelum eksekusi."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(msg)
                listener.onSpeechRequested(msg)
            }
            return
        }

        ActionApprovalNotifier.dismissNotification(context, restoredRequest.requestId)
        val resumed = try {
            multiStepPlanner.resumeTask(
            taskId = task.taskId,
            context = context,
            onStepProgress = { step, current, total ->
                val progress = "Langkah $current/$total: ${step.description.ifBlank { step.action }} [${step.status}]"
                listener.onAiMessageAdded(progress)
                listener.onSpeechRequested(progress)
            },
            onAsyncResult = { async ->
                val resultMessage = "Hasil asinkron: ${async.message}"
                listener.onAiMessageAdded(resultMessage)
                listener.onSpeechRequested(resultMessage)
            },
            onExecutionEvent = { event ->
                listener.onAiMessageAdded(PlannerExecutionEventFormatter.format(event))
            },
            shouldStopBeforeNextStep = { recoveredChain?.let { stageChainJobs.isStopRequested(it.chainId) } == true }
            )
        } catch (error: Exception) {
            if (recoveredChainReserved && recoveredChain != null) stageChainJobs.unregister(recoveredChain.chainId)
            throw error
        }
        if (recoveredChainReserved && recoveredChain != null) removeActiveInitialChainReservation(recoveredChain.chainId)
        recoveredChain?.let { saved ->
            launchChain(saved, resumed.status, context, listener, resumed.goalState)
        }
        val msg = when (resumed.goalState) {
            GoalExecutionState.GOAL_VERIFIED ->
                "✅ Tugas dilanjutkan dan selesai: ${resumed.message}"
            GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                "⏳ Tugas dilanjutkan; tahap selesai tetapi tujuan belum terbukti."
            GoalExecutionState.VERIFICATION_PENDING ->
                "⏳ Tugas dilanjutkan; verifikasi hasil masih diperlukan."
            GoalExecutionState.WAITING_APPROVAL ->
                "Tugas berlanjut, tetapi langkah berikutnya memerlukan persetujuan untuk aplikasi lain: ${resumed.message}"
            GoalExecutionState.UNCERTAIN_DISPATCH ->
                "⚠️ Tugas berlanjut sampai hasil yang tidak pasti; aSu tidak mengulangi aksi itu."
            else -> "Status tugas setelah izin dipulihkan: ${resumed.message}"
        }
        withContext(Dispatchers.Main) {
            listener.onAiMessageAdded(msg)
            listener.onSpeechRequested(msg)
        }
    }


    suspend fun handleRejectCommand(
        trimmed: String,
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        withContext(Dispatchers.Main) {
            listener.onUserMessageAdded(trimmed)
        }

        val tokens = trimmed.split(Regex("""\s+"""))
        val explicitId = if (tokens.size > 1) tokens[1] else null
        val pendingList = ActionApprovalManager.getPendingRequests()

        if (pendingList.isEmpty()) {
            val noPendingMsg = "ℹ️ Tidak ada permintaan aksi yang sedang menunggu untuk dibatalkan."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(noPendingMsg)
                listener.onSpeechRequested(noPendingMsg)
            }
            return
        }

        val targetReq = when (val match = ApprovalCommandResolver.resolveRequest(pendingList, explicitId)) {
            is ApprovalRequestMatch.Single -> match.request
            is ApprovalRequestMatch.Ambiguous -> {
                val ambiguousMsg = "⚠️ ID persetujuan \"$explicitId\" tidak unik. Gunakan ID permintaan lengkap; tidak ada persetujuan yang ditolak."
                withContext(Dispatchers.Main) {
                    listener.onAiMessageAdded(ambiguousMsg)
                    listener.onSpeechRequested(ambiguousMsg)
                }
                return
            }
            ApprovalRequestMatch.None -> null
        }

        if (explicitId != null && targetReq == null) {
            val notFoundMsg = "⚠️ Permintaan dengan ID \"$explicitId\" tidak ditemukan atau telah kedaluwarsa."
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(notFoundMsg)
                listener.onSpeechRequested(notFoundMsg)
            }
            return
        }

        if (targetReq == null) {
            val listMsg = "Terdapat ${pendingList.size} permintaan aktif. Mohon sebutkan ID permintaan yang ingin ditolak (contoh: 'tolak <ID>'):\n" +
                pendingList.joinToString("\n") { req ->
                    "• ID: ${req.requestId.takeLast(6)} - ${req.action} pada ${req.target} (${req.packageName})"
                }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(listMsg)
                listener.onSpeechRequested("Terdapat beberapa permintaan. Mohon sebutkan ID yang ingin ditolak.")
            }
            return
        }

        ActionApprovalManager.reject(targetReq.requestId)
        ActionApprovalNotifier.dismissNotification(context, targetReq.requestId)
        val feedback = "❌ Aksi ditolak: ${targetReq.action} pada ${targetReq.target} (${targetReq.packageName})."
        withContext(Dispatchers.Main) {
            listener.onAiMessageAdded(feedback)
            listener.onSpeechRequested(feedback)
        }
    }

}
