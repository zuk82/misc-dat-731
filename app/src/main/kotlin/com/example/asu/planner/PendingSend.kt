package com.example.asu.planner

import android.content.Context
import androidx.room.withTransaction
import com.example.asu.ExecutionControl
import com.example.asu.chat.ManagedPlan
import com.example.asu.chat.StageChainStore
import com.example.asu.memory.AppDatabase
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalNotifier
import com.example.asu.policy.TaskGrantStore
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs
import org.json.JSONObject

/** A user can retract a single outstanding message commit without deleting the draft
 * or stopping an independent workflow. No row means no inference about delivery. */
internal object PendingSend {
    fun scope(row: PlannerEntity, step: PlanStep, owner: ChatHistoryScope) =
        MandateEvidence.sha256(listOf(owner.profileId, owner.sessionId, owner.generation,
            row.taskId, row.createdAt, step.stepId).joinToString("\u0000"))

    private const val UNRESOLVED =
        "Tidak ada satu pengiriman yang bisa dibatalkan dengan pasti. Periksa tugas dan izin di Aktivitas."

    suspend fun cancel(context: Context, db: AppDatabase, owner: ChatHistoryScope): String {
        val dao = db.plannerDao()
        val ticket = ExecutionControl.ticket(context)
        fun current() = ExecutionControl.valid(context, ticket) && UserPrefs(context).recoveryScope() == owner
        // Inspect the entire waiting set under the same Room transaction as the CAS.
        // Never infer uniqueness from a capped recent-activity window.
        val cancelled = db.withTransaction {
            if (!current()) return@withTransaction null
            val candidates = dao.getTasksByStatus(PlannerStatus.WAITING_APPROVAL).filter {
                it.stageChainState.isNotBlank() && ManagedPlan.admitted(context, it) &&
                    GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND in GoalCoveragePolicy.requiredOutcomes(it.userGoal)
            }
            val row = candidates.singleOrNull() ?: return@withTransaction null
            val steps = row.parseStepsStrict() ?: return@withTransaction null
            val send = steps.last()
            val chain = JSONObject(row.stageChainState)
            val prefix = steps.dropLast(1)
            if (row.currentStepIndex != steps.lastIndex || send.status != PlannerStatus.WAITING_APPROVAL ||
                send.pendingSendScope != scope(row, send, owner) || !MessageContinuation.required(row.userGoal, send) ||
                StageChainStore.fromJson(chain).wantsContinue || steps.any { it.stopAfterResult } ||
                prefix.any { it.status != PlannerStatus.SUCCEEDED || MessageContinuation.required(row.userGoal, it) } ||
                !(GoalCoveragePolicy.hasSuccessfulMessageDraft(row.userGoal, prefix) ||
                    MandateEvidence.ledger(row, context).draftProven)) return@withTransaction null

            // Patch only the cancelled step, keeping prior evidence and any newer fields intact.
            val json = org.json.JSONArray(row.stepsJson)
            json.getJSONObject(steps.lastIndex).put("status", PlannerStatus.CANCELLED)
                .put("result", "Pengiriman dibatalkan saat menunggu izin.").remove("pendingSendScope")
            val next = row.copy(status = PlannerStatus.CANCELLED, stepsJson = json.toString(),
                stageChainState = chain.put("closed", true).toString(),
                updatedAt = System.currentTimeMillis(), checkpoint = "Pengiriman dibatalkan. Draf tidak diubah.")
            if (!current() || dao.compareAndSet(row, next) != 1) return@withTransaction null
            check(current())
            next to send.stepId
        } ?: return UNRESOLVED
        val (row, stepId) = cancelled
        ActionApprovalManager.getPendingRequests().filter {
            it.taskId == row.taskId && it.stepId == stepId
        }.forEach {
            ActionApprovalManager.reject(it.requestId)
            ActionApprovalNotifier.dismissNotification(context, it.requestId)
        }
        TaskGrantStore.revokeTask(context, row.taskId)
        StageChainStore.remove(context, row.taskId)
        com.example.asu.monitor.AsuStatusNotifier.publish(context, row.toTaskStatusSnapshot())
        return "Langkah pengiriman yang menunggu izin dibatalkan. aSu tidak mengubah draf. Periksa draf di aplikasi tujuan."
    }
}
