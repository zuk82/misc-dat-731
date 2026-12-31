package com.example.asu.chat

import com.example.asu.planner.SearchObligations
import android.content.Context
import com.example.asu.ExecutionControl
import com.example.asu.planner.PlannerStatus
import androidx.room.withTransaction
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.policy.AttestationAuthority
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Only the Room commit publishes a plan. A D-only reservation is inert and
 * cannot authorize a different task incarnation, chain or profile. */
internal object ManagedPlan {
    private fun snapshot(row: PlannerEntity, terminalRead: Boolean = false): ChainState? = runCatching {
        val json = JSONObject(row.stageChainState)
        val state = StageChainStore.fromJson(json)
        require(state.taskId == row.taskId && state.goal == row.userGoal)
        require(StageChainStore.flagsAreWellFormed(json) && (terminalRead || !json.optBoolean("closed")) &&
            !json.optBoolean("revocationPending") && !json.optBoolean("remediated"))
        state
    }.getOrNull()

    fun admitted(context: Context?, row: PlannerEntity, terminalRead: Boolean = false): Boolean {
        val historical = terminalRead && row.status == PlannerStatus.SUCCEEDED
        if (!historical && context != null && !ExecutionControl.allowedTask(context, row.taskId)) return false
        if (row.stageChainState.isBlank()) {
            // Context-free planner simulations have no Android storage.
            if (context == null || context.applicationContext !is android.app.Application) return true
            return AttestationAuthority.unreserved(context, row.taskId)
        }
        if (context == null) return false
        val state = snapshot(row, historical) ?: return false
        val id = state.chainId
        val prefs = UserPrefs(context)
        val scope = prefs.recoveryScope() ?: return false
        if (ClauseSearch.projected(id) && (!prefs.remoteReasoning ||
            !ClauseSearch.matches(id,prefs.remoteRevision) || state.obligations == null ||
            state.wantsContinue || state.repairsLeft != 0 || state.checksLeft != 0 ||
            com.example.asu.monitor.ModeStore(context).get() != com.example.asu.core.AsuMode.ON)) return false
        if (!SearchObligations.admitted(row,state.obligations,state.recovery,state.stage,scope)) return false
        if (state.obligations!=null && System.currentTimeMillis()-state.savedAt !in 0..StageChainStore.MAX_AGE_MS)
            return false
        val owner = AttestationAuthority.binding(context, row) ?: return false
        return owner.chain == id && owner.seal.isEmpty() &&
            scope.profileId == owner.profile
    }

    suspend fun publish(db: AppDatabase, context: Context, row: PlannerEntity,
                        scope: ChatHistoryScope?, previous: PlannerEntity? = null): Boolean {
        val id = snapshot(row)?.chainId ?: return false
        val prefs = UserPrefs(context)
        if (scope == null || prefs.recoveryScope() != scope) return false
        return try {
            db.withTransaction {
                val dao = db.plannerDao()
                if (previous == null) {
                    check(dao.insertTaskIfAbsent(row) >= 0L)
                } else {
                    val parent = requireNotNull(snapshot(previous))
                    val child = requireNotNull(snapshot(row))
                    check(parent.chainId == id && admitted(context, previous))
                    if (parent.obligations!=null || child.obligations!=null) {
                        check(parent.obligations==child.obligations && child.stage==parent.stage+1 &&
                            child.repairsLeft==parent.repairsLeft && child.checksLeft==parent.checksLeft &&
                            parent.recovery.reserved && child.recovery==parent.recovery.copy(reserved=false))
                    }
                    check(dao.advanceStage(previous, row))
                }
                check(AttestationAuthority.bindNewTask(context, row, scope.profileId, id))
                check(prefs.recoveryScope() == scope && admitted(context, row))
                if (previous != null) check(admitted(context, previous))
                true
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { false }
    }
}
