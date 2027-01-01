package com.example.asu.chat

import android.content.Context
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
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

    /** Integrity classification of one persisted checkpoint row. */
    private sealed class RowIntegrity {
        /** Blank state: the task carries no stage chain at all. */
        object Absent : RowIntegrity()
        data class Valid(val state: ChainState, val json: JSONObject) : RowIntegrity()
        /** Non-empty but undecodable, incomplete, or its identity disagrees with the Room row. */
        object Corrupt : RowIntegrity()
    }

    /** Three-way row state for every consumer, so UI and repository cannot disagree. */
    enum class RowState { ABSENT, VALID, CORRUPT }

    /** [chain] is non-null only when [state] is [RowState.VALID]. */
    data class RowCheck(val state: RowState, val chain: ChainState?)

    /**
     * Single validation path: strict decode plus ownership identity plus flag well-formedness.
     * Returns null for anything that is not a complete, self-consistent checkpoint.
     */
    private fun parseRow(row: PlannerEntity): Pair<ChainState, JSONObject>? {
        if (row.stageChainState.isBlank() || row.stageChainState == com.example.asu.planner.RETIRED_CHAIN) return null
        val json = try { JSONObject(row.stageChainState) } catch (_: Exception) { return null }
        val state = try { StageChainStore.fromJson(json) } catch (_: Exception) { return null }
        if (state.taskId != row.taskId || state.goal != row.userGoal) return null
        if (!StageChainStore.flagsAreWellFormed(json)) return null
        return state to json
    }

    /** Row-aware integrity result shared by recovery, revocation and UI cancellation. */
    fun inspect(row: PlannerEntity): RowCheck {
        if (row.stageChainState.isBlank() || row.stageChainState == com.example.asu.planner.RETIRED_CHAIN) return RowCheck(RowState.ABSENT, null)
        val parsed = parseRow(row) ?: return RowCheck(RowState.CORRUPT, null)
        return RowCheck(RowState.VALID, parsed.first)
    }

    /**
     * A corrupt non-empty checkpoint cannot be attributed to a chain, so any chain could be
     * its sibling. Every caller therefore blocks instead of guessing once one exists.
     */
    private fun classify(row: PlannerEntity): RowIntegrity {
        if (row.stageChainState.isBlank() || row.stageChainState == com.example.asu.planner.RETIRED_CHAIN) return RowIntegrity.Absent
        val parsed = parseRow(row) ?: return RowIntegrity.Corrupt
        return RowIntegrity.Valid(parsed.first, parsed.second)
    }

    /**
     * Explicit result of [pendingRevocations]. [blocked] means durable revocation state is
     * uncertain, so callers must not treat [chains] as a complete answer.
     */
    data class PendingRevocationScan(val chains: List<ChainState>, val blocked: Boolean)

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
            val candidates = mutableListOf<Pair<PlannerEntity, ChainState>>()
            var corrupt = 0
            for (row in rows) {
                when (val integrity = classify(row)) {
                    RowIntegrity.Absent -> Unit
                    RowIntegrity.Corrupt -> corrupt++
                    is RowIntegrity.Valid ->
                        if (integrity.state.chainId == chainId) candidates += row to integrity.state
                }
            }
            if (corrupt > 0) {
                // A corrupt row cannot be attributed to a chain, so NO_DURABLE_CHECKPOINT
                // would be a false claim about durable state. Keep the row and fail closed.
                Log.e("aSuStageChain", "STAGE_CHAIN_FENCE_BLOCKED_CORRUPT chain=$chainId count=$corrupt")
                return RevocationFence.FAILED
            }
            val latest = candidates.maxByOrNull { it.second.stage }
                ?: return RevocationFence.NO_DURABLE_CHECKPOINT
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
    suspend fun pendingRevocations(): PendingRevocationScan {
        val rows = try {
            plannerDao.getTasksWithStageChainState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("aSuStageChain", "Cannot read pending D revocation checkpoints", error)
            return PendingRevocationScan(emptyList(), blocked = true)
        }
        val parsed = mutableListOf<Pair<ChainState, JSONObject>>()
        var corrupt = 0
        for (row in rows) {
            when (val integrity = classify(row)) {
                RowIntegrity.Absent -> Unit
                RowIntegrity.Corrupt -> corrupt++
                is RowIntegrity.Valid -> parsed += integrity.state to integrity.json
            }
        }
        if (corrupt > 0) {
            // An empty list here would read as "nothing needs revocation". That is false
            // while a closed marker may be sitting in an unreadable row.
            Log.e("aSuStageChain", "STAGE_CHAIN_PENDING_REVOCATION_CORRUPT count=$corrupt")
            return PendingRevocationScan(emptyList(), blocked = true)
        }
        val blockedChainIds = parsed.filter { (state, json) ->
            json.optBoolean("closed") && json.optBoolean("revocationPending")
        }.map { it.first.chainId }.toSet()
        val chains = parsed.filter { it.first.chainId in blockedChainIds }
            .groupBy { it.first.chainId }.values.mapNotNull { candidates ->
                val latest = candidates.maxByOrNull { it.first.stage }?.first ?: return@mapNotNull null
                val allIds = candidates.flatMap { it.first.dAttestationOperationIds }.toSet()
                latest.copy(dAttestationOperationIds = allIds)
            }
        return PendingRevocationScan(chains, blocked = false)
    }
    suspend fun latest(context: Context): List<ChainState> {
        val snapshots = try {
            val rows = plannerDao.getTasksWithStageChainState()
            val parsed = mutableListOf<Pair<ChainState, JSONObject>>()
            var corrupt = 0
            for (row in rows) {
                when (val integrity = classify(row)) {
                    RowIntegrity.Absent -> Unit
                    RowIntegrity.Corrupt -> corrupt++
                    is RowIntegrity.Valid -> {
                        if (integrity.json.optBoolean("remediated")) {
                            val binding = com.example.asu.policy.AttestationAuthority.binding(context, row)
                            if (binding == null || binding.seal.isBlank() || binding.chain != integrity.state.chainId ||
                                binding.seal != integrity.json.optString("remediationEvidenceSha256") ||
                                !integrity.json.optBoolean("closed")) return emptyList()
                        }
                        parsed += integrity.state to integrity.json
                    }
                }
            }
            if (corrupt > 0) {
                // Returning the apparently valid siblings would let a chain whose durable
                // state is uncertain auto-resume. Ownership cannot be proven, so block all
                // recovery and leave the corrupt row in place for inspection.
                Log.e("aSuStageChain", "STAGE_CHAIN_RECOVERY_BLOCKED_CORRUPT count=$corrupt")
                return emptyList()
            }
            // One pending marker fences every snapshot belonging to the same logical chain.
            val blockedChainIds = parsed.filter { (state, json) ->
                json.optBoolean("closed") && (json.optBoolean("revocationPending") || json.optBoolean("remediated"))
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

    suspend fun clear(context: Context, chainId: String, expectedTerminal: PlannerEntity? = null): Boolean {
        if (chainId.isBlank()) return true
        val rows = try {
            plannerDao.getTasksWithStageChainState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("aSuStageChain", "Cannot read Room checkpoints before cleanup", error)
            return false
        }
        val matching = mutableListOf<PlannerEntity>()
        var corrupt = 0
        for (task in rows) {
            when (val integrity = classify(task)) {
                RowIntegrity.Absent -> Unit
                RowIntegrity.Corrupt -> corrupt++
                is RowIntegrity.Valid -> if (integrity.state.chainId == chainId) matching += task
            }
        }
        if (corrupt > 0) {
            // Reporting success would hide unreadable durable evidence and could retire a
            // pending revocation marker nobody can see. Keep the rows and fail closed.
            Log.e("aSuStageChain", "STAGE_CHAIN_CLEAR_BLOCKED_CORRUPT chain=$chainId count=$corrupt")
            return false
        }
        matching.sortBy { task ->
            // Keep at least one durable pending marker until every ordinary snapshot is retired.
            try { if (JSONObject(task.stageChainState).optBoolean("revocationPending")) 1 else 0 }
            catch (_: Exception) { 0 }
        }
        // Exactly one callback may consume the verified snapshot. The first
        // write must compare against the caller's row, never a refreshed one.
        if (expectedTerminal != null) {
            if (expectedTerminal !in matching || matching.any {
                    JSONObject(it.stageChainState).optBoolean("revocationPending")
                } || JSONObject(expectedTerminal.stageChainState).optBoolean("closed")) return false
            matching.sortBy { it != expectedTerminal }
        }
        for (task in matching) {
            val state = decode(task.stageChainState) ?: continue
            // Closing a verified task retires scheduling metadata without deleting its proof.
            val retained = if (task.status == com.example.asu.planner.PlannerStatus.SUCCEEDED &&
                (state.provenOutcomes.isNotEmpty() || state.draftProven || state.obligations?.complete==true)) {
                JSONObject(task.stageChainState)
                    .put("closed", true)
                    .also { it.remove("revocationPending") }
                    .toString()
            } else com.example.asu.planner.RETIRED_CHAIN
            val updated = try {
                val closing = task.copy(stageChainState = retained)
                if (task.status == com.example.asu.planner.PlannerStatus.SUCCEEDED && state.obligations != null) {
                    if (plannerDao.commitSearch(task,closing) == 1 &&
                        com.example.asu.planner.PlannerCompletionPolicy.publishableSearch(context,closing,plannerDao)) 1 else 0
                } else plannerDao.compareAndSet(task,closing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("aSuStageChain", "Cannot retire Room checkpoint; cleanup deferred", error)
                return false
            }
            if (updated != 1) return false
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
