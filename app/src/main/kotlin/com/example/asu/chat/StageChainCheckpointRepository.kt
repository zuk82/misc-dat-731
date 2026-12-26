package com.example.asu.chat

import android.content.Context
import android.util.Log
import com.example.asu.planner.PlannerDao
import com.example.asu.policy.Redactor
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * Owns durable autonomous stage-chain checkpoints across Room and SharedPreferences.
 *
 * Only Room can authorize recovery. Preferences are a best-effort cache for UI stop signals.
 */
internal class StageChainCheckpointRepository(
    private val plannerDao: PlannerDao
) {
    fun encode(chain: ChainState): String =
        StageChainStore.toJson(chain.copy(
            goal = Redactor.redactLarge(chain.goal),
            notes = Redactor.redactLarge(chain.notes)
        )).toString()

    fun decode(raw: String): ChainState? = try {
        if (raw.isBlank()) null else StageChainStore.fromJson(JSONObject(raw))
    } catch (_: Exception) {
        null
    }

    suspend fun latest(context: Context): List<ChainState> {
        val snapshots = try {
            plannerDao.getTasksWithStageChainState().mapNotNull { row ->
                val state = decode(row.stageChainState) ?: return@mapNotNull null
                if (state.taskId != row.taskId || state.goal != row.userGoal ||
                    JSONObject(row.stageChainState).optBoolean("closed")) return@mapNotNull null
                state
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("aSuStageChain", "Cannot establish Room ownership. Recovery deferred.", error)
            return emptyList()
        }
        val now = System.currentTimeMillis()
        val live = snapshots.filter { now - it.savedAt <= StageChainStore.MAX_AGE_MS }
            .groupBy { it.chainId }.values.mapNotNull { candidates ->
                val stage = candidates.maxOf { it.stage }
                candidates.singleOrNull { it.stage == stage }
            }
        StageChainStore.all(context).filter { old -> live.none { it.taskId == old.taskId } }
            .forEach { StageChainStore.remove(context, it.taskId) }
        return live
    }

    suspend fun clear(context: Context, chainId: String) {
        if (chainId.isBlank()) return
        plannerDao.getTasksWithStageChainState().forEach { task ->
            val state = decode(task.stageChainState) ?: return@forEach
            if (state.chainId != chainId || state.taskId != task.taskId) return@forEach
            // Closing a verified task retires its scheduling metadata without
            // deleting the proof needed for later terminal validation.
            val retained = if (task.status == com.example.asu.planner.PlannerStatus.SUCCEEDED &&
                (state.provenOutcomes.isNotEmpty() || state.draftProven)) {
                JSONObject(task.stageChainState).put("closed", true).toString()
            } else ""
            if (plannerDao.compareAndSet(task, task.copy(stageChainState = retained)) != 1) return
        }
        StageChainStore.removeChain(context, chainId)
    }
}
