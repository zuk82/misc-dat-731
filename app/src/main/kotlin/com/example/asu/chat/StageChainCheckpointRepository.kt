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

    /** Result of durably fencing a chain before attempting D revocation. */
    enum class RevocationFence { FENCED, NO_DURABLE_CHECKPOINT, FAILED }

    /**
     * Persist the complete revocation identity set in the existing Room checkpoint and
     * mark the chain closed before any D operation is revoked. A closed pending checkpoint
     * is never eligible for automatic resume, but survives process death for retry.
     */
    suspend fun markRevocationPending(
        context: Context,
        chainId: String,
        operationIds: Set<String>
    ): RevocationFence {
        if (chainId.isBlank()) return RevocationFence.FAILED
        repeat(3) {
            val rows = try {
                plannerDao.getTasksWithStageChainState()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("aSuStageChain", "Cannot read Room checkpoint before D revocation", error)
                return RevocationFence.FAILED
            }
            val candidates = rows.mapNotNull { row ->
                val state = decode(row.stageChainState) ?: return@mapNotNull null
                if (state.chainId == chainId && state.taskId == row.taskId && state.goal == row.userGoal) {
                    row to state
                } else null
            }
            val undecodableOwner = rows.any { row ->
                row.taskId in operationIds && row.stageChainState.isNotBlank() && decode(row.stageChainState) == null
            }
            val latest = candidates.maxByOrNull { it.second.stage } ?: return if (undecodableOwner) {
                RevocationFence.FAILED
            } else {
                RevocationFence.NO_DURABLE_CHECKPOINT
            }
            // Preserve IDs from every persisted stage snapshot, not only the newest row.
            val mergedIds = (candidates.flatMap { it.second.dAttestationOperationIds } +
                candidates.map { it.first.taskId } + operationIds).filter { it.isNotBlank() }.toSortedSet()
            val row = latest.first
            val json = JSONObject(row.stageChainState)
                .put("closed", true)
                .put("revocationPending", true)
                .put("dAttestationOperationIds", org.json.JSONArray(mergedIds.toList()))
            val updated = try {
                plannerDao.compareAndSet(row, row.copy(stageChainState = json.toString()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("aSuStageChain", "Cannot persist pending D revocation checkpoint", error)
                return RevocationFence.FAILED
            }
            if (updated == 1) {
                // The Room row now owns every operation ID; stale preferences are not authoritative.
                try {
                    StageChainStore.removeChain(context, chainId)
                } catch (error: Exception) {
                    Log.w("aSuStageChain", "Room checkpoint fenced; preference cache cleanup deferred", error)
                }
                return RevocationFence.FENCED
            }
        }
        return RevocationFence.FAILED
    }

    /** Closed checkpoints awaiting a D revoke acknowledgement; never returned by latest(). */
    suspend fun pendingRevocations(): List<ChainState> = try {
        val parsed = plannerDao.getTasksWithStageChainState().mapNotNull { row ->
            val json = try { JSONObject(row.stageChainState) } catch (_: Exception) { return@mapNotNull null }
            val state = decode(row.stageChainState) ?: return@mapNotNull null
            if (state.taskId != row.taskId || state.goal != row.userGoal) return@mapNotNull null
            state to json
        }
        val blockedChainIds = parsed.filter { (state, json) ->
            json.optBoolean("closed") && json.optBoolean("revocationPending")
        }.map { it.first.chainId }.toSet()
        parsed.filter { it.first.chainId in blockedChainIds }
            .groupBy { it.first.chainId }.values.mapNotNull { candidates ->
                val latest = candidates.maxByOrNull { it.first.stage }?.first ?: return@mapNotNull null
                val allIds = candidates.flatMap { it.first.dAttestationOperationIds }.toSet()
                latest.copy(dAttestationOperationIds = allIds)
            }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("aSuStageChain", "Cannot read pending D revocation checkpoints", error)
        emptyList()
    }
    suspend fun latest(context: Context): List<ChainState> {
        val snapshots = try {
            val rows = plannerDao.getTasksWithStageChainState()
            val parsed = rows.mapNotNull { row ->
                val json = try { JSONObject(row.stageChainState) } catch (_: Exception) { return@mapNotNull null }
                val state = decode(row.stageChainState) ?: return@mapNotNull null
                if (state.taskId != row.taskId || state.goal != row.userGoal) return@mapNotNull null
                state to json
            }
            // One pending marker fences every snapshot belonging to the same logical chain.
            val blockedChainIds = parsed.filter { (state, json) ->
                json.optBoolean("closed") && json.optBoolean("revocationPending")
            }.map { it.first.chainId }.toSet()
            parsed.mapNotNull { (state, json) ->
                if (state.chainId in blockedChainIds || json.optBoolean("closed")) null else state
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

    suspend fun clear(context: Context, chainId: String): Boolean {
        if (chainId.isBlank()) return true
        val matching = plannerDao.getTasksWithStageChainState().mapNotNull { task ->
            val state = decode(task.stageChainState) ?: return@mapNotNull null
            if (state.chainId != chainId || state.taskId != task.taskId) return@mapNotNull null
            task
        }.sortedBy { task ->
            // Keep at least one durable pending marker until every ordinary snapshot is retired.
            try { if (JSONObject(task.stageChainState).optBoolean("revocationPending")) 1 else 0 }
            catch (_: Exception) { 0 }
        }
        for (task in matching) {
            val state = decode(task.stageChainState) ?: continue
            // Closing a verified task retires scheduling metadata without deleting its proof.
            val retained = if (task.status == com.example.asu.planner.PlannerStatus.SUCCEEDED &&
                (state.provenOutcomes.isNotEmpty() || state.draftProven)) {
                JSONObject(task.stageChainState)
                    .put("closed", true)
                    .also { it.remove("revocationPending") }
                    .toString()
            } else ""
            if (plannerDao.compareAndSet(task, task.copy(stageChainState = retained)) != 1) return false
        }
        try {
            StageChainStore.removeChain(context, chainId)
        } catch (error: Exception) {
            // Room is authoritative; preference cache cleanup can be retried independently.
            Log.w("aSuStageChain", "Room checkpoint retired; preference cache cleanup deferred", error)
        }
        return true
    }
}
