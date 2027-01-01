package com.example.asu.chat

import android.content.Context
import com.example.asu.core.DiagnosticLog as Log
import androidx.room.withTransaction
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.StageChainRemediationDao
import com.example.asu.planner.StageChainRemediationEntity
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.OperationClosure
import com.example.asu.policy.Redactor
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "aSuRemediation"

/** Runs a block inside the single Room database that holds planner state and audit records. */
internal interface RemediationTransaction {
    suspend fun <T> run(block: suspend () -> T): T
}

/** Room-backed transaction boundary used in production and in the file-backed tests. */
internal class RoomRemediationTransaction(private val db: AppDatabase) : RemediationTransaction {
    override suspend fun <T> run(block: suspend () -> T): T = db.withTransaction { block() }
}

/**
 * Durable, owner-authorized remediation of corrupt stage-chain checkpoints.
 *
 * The workflow is deliberately one step per call and safe to repeat: a retry resumes the durable
 * state, revocation is idempotent, and the checkpoint only leaves the recovery path inside a Room
 * transaction that records the final audit state in the same commit.
 */
internal class StageChainRemediationRepository(
    private val plannerDao: PlannerDao,
    private val checkpoints: StageChainCheckpointRepository,
    private val remediationDao: StageChainRemediationDao,
    private val transaction: RemediationTransaction
) {
    enum class State { INTENT, REVOKING, REVOKED, RESOLVED, BLOCKED }

    /** Outcome of a compare-and-set the workflow depends on. */
    enum class Cas { SUCCESS, CONFLICT, ALREADY_RESOLVED, STALE_SNAPSHOT, STORAGE_FAILURE }

    /** Authoritative operation identity discovery. Never derived from checkpoint JSON. */
    sealed interface Discovery {
        data class Found(val ids: Set<String>) : Discovery
        /** The checkpoint claims an identity that cannot be trusted. */
        data class Ambiguous(val reason: String) : Discovery
        /** The checkpoint is not readable as an object, so its identity is unproven. */
        data object Unproven : Discovery
        /** D's ledger could not be read; an empty result is never assumed. */
        data object Unavailable : Discovery
    }

    /**
     * One corrupt checkpoint as the owner sees it. [taskId], [taskStatus] and [updatedAt] come
     * from trusted Room columns, never from the unreadable JSON.
     */
    data class Candidate(
        val taskId: String,
        val taskStatus: String,
        val updatedAt: Long,
        val evidenceSha256: String,
        val evidenceBytes: Int,
        val discovery: Discovery
    )

    data class Scan(val candidates: List<Candidate>, val recoveryBlocked: Boolean, val unavailable: Boolean = false, val hidden: Int = 0)

    enum class Outcome { RESOLVED, PARTIAL, BLOCKED, REJECTED, NOT_APPLICABLE, FAILED, UNKNOWN }

    data class Result(
        val outcome: Outcome,
        val state: State?,
        val detail: String,
        val revoked: Int = 0,
        val remaining: Int = 0
    )

    /** A request carries the owner's ticket; a caller-supplied boolean is never authority. */
    data class Request(
        val taskId: String,
        val evidenceSha256: String,
        val approval: OwnerApprovalTicket?,
        val reason: String
    )

    internal val faults = RemediationFaults()

    // ---------- discovery ----------

    suspend fun scan(context: Context): Scan {
        val rows = try {
            plannerDao.getTasksWithStageChainState()
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            return Scan(emptyList(), recoveryBlocked = true, unavailable = true)
        }
        val profile = com.example.asu.prefs.UserPrefs(context).recoveryScope()?.profileId
        var hidden = 0
        var uncertain = false
        val corrupt = rows.mapNotNull { row ->
            if (checkpoints.inspect(row).state != StageChainCheckpointRepository.RowState.CORRUPT) {
                val digest = archivedDigestOf(row.stageChainState)
                if (digest == null && runCatching { JSONObject(row.stageChainState).optBoolean("remediated") }.getOrDefault(false)) uncertain = true
                if (digest != null && alreadyRemediated(context, row, row.taskId, digest).outcome != Outcome.RESOLVED) {
                    uncertain = true
                }
                return@mapNotNull null
            }
            val binding = AttestationAuthority.binding(context, row)
            if (binding == null || profile != binding.profile) {
                hidden++
                return@mapNotNull null
            }
            Candidate(
                taskId = row.taskId,
                taskStatus = row.status,
                updatedAt = row.updatedAt,
                evidenceSha256 = sha256(row.stageChainState),
                evidenceBytes = row.stageChainState.toByteArray(Charsets.UTF_8).size,
                discovery = discover(context, row)
            )
        }
        return Scan(corrupt, corrupt.isNotEmpty() || hidden > 0 || uncertain, uncertain, hidden)
    }

    /** Durable audit record for this exact snapshot; the UI reads this instead of guessing. */
    suspend fun statusFor(taskId: String, digest: String): StageChainRemediationEntity? = try {
        remediationDao.get(taskId, digest)
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        Log.e(TAG, "REMEDIATION_STATUS_READ_FAILED task=$taskId", error)
        null
    }

    /**
     * Operation identity for one corrupt row. D's ledger is keyed by the trusted Room taskId, so it
     * is authoritative and independent of the corrupt JSON. A readable but foreign taskId inside
     * the JSON makes ownership ambiguous, and an unreadable ledger is never treated as "none".
     */
    private suspend fun discover(context: Context, row: PlannerEntity): Discovery {
        val declared = declaredTaskId(row.stageChainState) ?: return Discovery.Unproven
        if (declared != row.taskId) {
            return Discovery.Ambiguous("checkpoint menyebut tugas lain")
        }
        faults.beforeLedgerRead()
        val ids = AttestationAuthority.operationIdsForTask(context, row.taskId)
            ?: return Discovery.Unavailable
        return Discovery.Found(ids)
    }

    // ---------- remediation ----------

    /**
     * Owner-initiated remediation. One phase transition per call, safe to repeat after process
     * death: revocation is idempotent and finalization only happens once the ledger confirms every
     * operation is closed.
     */
    suspend fun remediate(context: Context, request: Request): Result {
        val taskId = request.taskId
        val digest = request.evidenceSha256

        // Authority first: an invalid ticket changes nothing at all.
        val verdict = OwnerRemediationApproval.verify(context, request.approval, taskId, digest)
        if (verdict is OwnerRemediationApproval.Verdict.Invalid) {
            return Result(Outcome.REJECTED, null, verdict.reason)
        }

        faults.beforePlannerRead()
        val row = try {
            plannerDao.getTask(taskId)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.e(TAG, "REMEDIATION_PLANNER_READ_FAILED task=$taskId", error)
            return Result(Outcome.FAILED, null, "Tidak dapat membaca checkpoint")
        } ?: return Result(Outcome.NOT_APPLICABLE, null, "Tugas tidak ditemukan")

        val owner = AttestationAuthority.binding(context, row)
            ?: return Result(Outcome.UNKNOWN, null, "Pemilik tugas belum dapat dibuktikan")
        if (owner.profile != request.approval?.scope?.profileId) return invalidated()
        if (owner.seal.isNotEmpty() && owner.seal != digest) {
            return Result(Outcome.UNKNOWN, null, "Bukti pemulihan berbeda")
        }
        if (archivedDigestOf(row.stageChainState) == digest) {
            // This exact corruption was already remediated and the row carries our closed marker.
            return alreadyRemediated(context, row, taskId, digest)
        }
        if (sha256(row.stageChainState) != digest) {
            // The owner confirmed a snapshot that has since changed; never act on a different one.
            return Result(Outcome.NOT_APPLICABLE, null, "Checkpoint berubah sejak ditampilkan; muat ulang")
        }

        if (checkpoints.inspect(row).state != StageChainCheckpointRepository.RowState.CORRUPT) {
            return alreadyRemediated(context, row, taskId, digest)
        }

        val discovery = discover(context, row)
        if (discovery !is Discovery.Found) {
            val blockedReason = blockedReasonOf(discovery)
            persistBlocked(row, digest, request, blockedReason)
            return Result(Outcome.BLOCKED, State.BLOCKED, blockedReason)
        }

        if (!OwnerRemediationApproval.stillActive(context, request.approval)) return invalidated()
        val record = loadOrCreateRecord(row, digest, discovery.ids, request)
            ?: return Result(Outcome.FAILED, null, "Niat pemulihan tidak dapat disimpan")

        if (record.state == State.RESOLVED.name) return alreadyRemediated(context, row, taskId, digest)

        // The inventory is the union of what D reports now and what we already archived: a late
        // attempt found on a retry is never dropped, and a confirmed id is never forgotten.
        val targetIds = inventory(record)?.plus(discovery.ids)?.toSortedSet()
            ?: return Result(Outcome.UNKNOWN, null, "Inventaris pemulihan rusak")
        if (record.state !in State.entries.map { it.name } ||
            record.evidence != row.stageChainState || !discovery.ids.containsAll(targetIds)) {
            return Result(Outcome.UNKNOWN, null, "Bukti operasi tidak lengkap")
        }
        val confirmed = AttestationAuthority.operationClosures(context, targetIds)
            ?.filterValues { it.closed }?.keys
            ?: return Result(Outcome.UNKNOWN, null, "Ledger tidak tersedia")
        if (record.state == State.REVOKED.name && confirmed == targetIds &&
            parseIds(record.revokedIds) == confirmed && parseIds(record.failedIds).isEmpty()) {
            return finalize(context, row, taskId, digest, confirmed, request)
        }
        val needsRevokingPhase = record.state != State.REVOKING.name ||
            parseIds(record.latestIds) != targetIds || parseIds(record.failedIds) != (targetIds - confirmed)

        if (needsRevokingPhase) {
            faults.beforeTransitionRevoking()
            when (casState(record, record.state, State.REVOKING.name, targetIds, confirmed,
                targetIds - confirmed, "", "REVOKING ids=${targetIds.size} confirmed=${confirmed.size}")) {
                Cas.SUCCESS -> Unit
                Cas.ALREADY_RESOLVED, Cas.STALE_SNAPSHOT -> return reclassifyConflict(context, taskId, digest)
                Cas.CONFLICT -> return Result(Outcome.PARTIAL, State.REVOKING, "Pemulihan lain sedang berjalan")
                Cas.STORAGE_FAILURE -> return Result(Outcome.FAILED, null, "Status pemulihan tidak dapat disimpan")
            }
        }

        val revokedNow = mutableSetOf<String>()
        for (id in targetIds) {
            if (id in confirmed) continue
            if (plannerDao.getTask(taskId) != row) return reclassifyConflict(context, taskId, digest)
            if (!OwnerRemediationApproval.stillActive(context, request.approval)) return invalidated()
            if (revokeOne(context, id, request)) revokedNow += id
        }

        // Closure is proven by the ledger itself, in one authoritative read after the attempts.
        faults.beforeRevocationVerify()
        val closures: Map<String, OperationClosure> = try {
            AttestationAuthority.operationClosures(context, targetIds)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.e(TAG, "REMEDIATION_CLOSURE_READ_FAILED task=$taskId", error)
            null
        } ?: return Result(
            Outcome.PARTIAL, State.REVOKING,
            "Pencabutan belum dapat diverifikasi; checkpoint tetap ditahan",
            confirmed.size, (targetIds - confirmed).size
        )

        val nowConfirmed = closures.filterValues { it.closed }.keys
        val remaining = targetIds - nowConfirmed
        val liveDetail = closures.filterValues { !it.closed }.values.joinToString("; ") {
            "op ${it.operationId.take(12)}: attempt=${it.liveAttempts} attestation=${it.liveAttestations} claim=${it.liveClaims}"
        }
        Log.i(
            TAG,
            "REMEDIATION_REVOCATION task=$taskId revokedNow=${revokedNow.size} " +
                "confirmed=${nowConfirmed.size} remaining=${remaining.size}"
        )

        faults.beforePerOperationPersist()
        val durableRecord = loadRecord(taskId, digest)
            ?: return Result(Outcome.PARTIAL, State.REVOKING, "Catatan pemulihan hilang",
                nowConfirmed.size, remaining.size)
        if (durableRecord.state != State.REVOKING.name ||
            inventory(durableRecord) != targetIds || !nowConfirmed.containsAll(parseIds(durableRecord.revokedIds))) {
            return reclassifyConflict(context, taskId, digest)
        }
        when (casState(
            record = durableRecord,
            expectedState = State.REVOKING.name,
            nextState = if (remaining.isEmpty()) State.REVOKED.name else State.REVOKING.name,
            latestIds = targetIds,
            revokedIds = nowConfirmed,
            failedIds = remaining,
            blockedReason = if (remaining.isEmpty()) "" else liveDetail.ifBlank { "Sebagian operasi belum dikonfirmasi" },
            logLine = "confirmed=${nowConfirmed.size} pending=${remaining.size}"
        )) {
            Cas.SUCCESS -> Unit
            Cas.ALREADY_RESOLVED, Cas.STALE_SNAPSHOT -> return reclassifyConflict(context, taskId, digest)
            Cas.CONFLICT -> return Result(Outcome.PARTIAL, State.REVOKING, "Status pencabutan berubah; ulangi",
                nowConfirmed.size, remaining.size)
            Cas.STORAGE_FAILURE -> return Result(Outcome.PARTIAL, State.REVOKING, "Hasil pencabutan belum tersimpan",
                nowConfirmed.size, remaining.size)
        }
        if (remaining.isNotEmpty()) {
            return Result(Outcome.PARTIAL, State.REVOKING, "Pencabutan belum lengkap",
                nowConfirmed.size, remaining.size)
        }

        // Re-validate the authoritative set immediately before finalization: an attempt or claim
        // that appeared while we were revoking must be revoked too, never left behind.
        faults.beforeRevalidation()
        val fresh = discover(context, row)
        if (fresh !is Discovery.Found) {
            val reason = blockedReasonOf(fresh)
            persistBlocked(row, digest, request, reason)
            return Result(Outcome.PARTIAL, State.REVOKED, reason, nowConfirmed.size, 0)
        }
        val unseen = fresh.ids - nowConfirmed
        if (unseen.isNotEmpty()) {
            val current = loadRecord(taskId, digest)
                ?: return Result(Outcome.PARTIAL, State.REVOKED, "Catatan pemulihan hilang",
                    nowConfirmed.size, unseen.size)
            if (inventory(current) != targetIds) return reclassifyConflict(context, taskId, digest)
            casState(current, State.REVOKED.name, State.REVOKING.name, targetIds + unseen, nowConfirmed,
                unseen, "Operasi baru muncul selama pemulihan", "REOPENED new=${unseen.size}")
            return Result(Outcome.PARTIAL, State.REVOKING, "Operasi baru muncul selama pemulihan; ulangi",
                nowConfirmed.size, unseen.size)
        }

        return finalize(context, row, taskId, digest, nowConfirmed, request)
    }

    /**
     * Moves the checkpoint out of the recovery path and records RESOLVED in the same Room
     * transaction. Any failure rolls the whole transaction back, so a partially finalized
     * remediation can never be observed, let alone reported as success.
     */
    private suspend fun finalize(
        context: Context,
        snapshot: PlannerEntity,
        taskId: String,
        digest: String,
        confirmed: Set<String>,
        request: Request
    ): Result {
        val marker = StageChainStore.toJson(
            ChainState(
                taskId = snapshot.taskId,
                goal = snapshot.userGoal,
                wantsContinue = false,
                stage = 1,
                repairsLeft = 0,
                checksLeft = 0,
                notes = "",
                savedAt = System.currentTimeMillis(),
                chainId = AttestationAuthority.binding(context, snapshot)?.chain
                    ?: return Result(Outcome.UNKNOWN, null, "Identitas rantai tidak tersedia"),
                // A closed marker must remain decodable even for an empty ledger.
                // The audit retains the exact empty inventory.
                dAttestationOperationIds = confirmed.ifEmpty { setOf(taskId) }
            )
        ).put("closed", true)
            .put("revocationPending", false)
            .put("remediated", true)
            .put("remediationEvidenceSha256", digest)

        if (checkpoints.inspect(snapshot.copy(stageChainState = marker.toString())).state !=
            StageChainCheckpointRepository.RowState.VALID) {
            return Result(Outcome.UNKNOWN, State.REVOKED, "Penanda tidak valid")
        }
        val abort = AtomicAbort()
        try {
            transaction.run {
                faults.beforePlannerCas()
                val current = plannerDao.getTask(taskId) ?: throw abort.withReason("Tugas hilang")
                if (current != snapshot) throw abort.withReason("Checkpoint berubah; finalisasi ditunda")

                val record = remediationDao.get(taskId, digest)
                    ?: throw abort.withReason("Catatan pemulihan hilang")
                if (record.state != State.REVOKED.name) {
                    throw abort.withReason("Status pencabutan bukan REVOKED")
                }
                if (inventory(record) != confirmed || parseIds(record.revokedIds) != confirmed ||
                    record.evidence != snapshot.stageChainState || !OwnerRemediationApproval.stillActive(context, request.approval)) {
                    throw abort.withReason("Daftar operasi tercabut tidak konsisten")
                }

                val plannerCas = plannerDao.compareAndSet(current, current.copy(stageChainState = marker.toString()))
                if (plannerCas != 1) throw abort.withReason("Checkpoint berubah; finalisasi ditunda")

                // A failure here must roll the planner update back as well.
                faults.beforeAuditFinal()
                val auditCas = remediationDao.compareAndSetState(
                    taskId = taskId,
                    evidenceSha256 = digest,
                    expectedState = State.REVOKED.name,
                    expectedRevokedIds = record.revokedIds,
                    expectedLatestIds = record.latestIds,
                    expectedFailedIds = record.failedIds,
                    expectedLog = record.transitionLog,
                    nextState = State.RESOLVED.name,
                    latestIds = record.latestIds,
                    revokedIds = jsonArray(confirmed),
                    failedIds = "[]",
                    blockedReason = "",
                    transitionLog = appendLog(
                        record.transitionLog,
                        "RESOLVED actor=${OwnerRemediationApproval.actorFor(request.approval?.scope)}"
                    ),
                    updatedAt = System.currentTimeMillis()
                )
                if (auditCas != 1) throw abort.withReason("Catatan audit berubah; finalisasi dibatalkan")
                faults.beforeCommit()
                if (plannerDao.getTask(taskId) != snapshot.copy(stageChainState = marker.toString()) ||
                    remediationDao.get(taskId, digest)?.state != State.RESOLVED.name ||
                    !OwnerRemediationApproval.stillActive(context, request.approval) ||
                    !AttestationAuthority.sealTask(context, snapshot, digest, confirmed,
                        requireNotNull(request.approval?.scope?.profileId))) {
                    throw abort.withReason("Bukti atau persetujuan berubah")
                }
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            val reason = if (error is AtomicAbort && error.reason.isNotBlank()) error.reason
            else "Finalisasi Room belum terkonfirmasi. Periksa kembali bukti pencabutan."
            Log.e(TAG, "REMEDIATION_FINALIZE_ROLLED_BACK task=$taskId: $reason", error)
            return Result(Outcome.PARTIAL, State.REVOKED, reason, confirmed.size, 0)
        }

        // Read the durable state back: success is only reported after it is observed on disk.
        val durableRow = try { plannerDao.getTask(taskId) } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            null
        }
        val durableRecord = loadRecord(taskId, digest)
        val committed = durableRecord?.state == State.RESOLVED.name &&
            AttestationAuthority.binding(context, snapshot)?.seal == digest &&
            inventory(durableRecord) == confirmed && proven(context, taskId, confirmed) &&
            durableRow?.stageChainState == marker.toString()
        if (!committed) {
            return Result(
                Outcome.UNKNOWN, State.REVOKED,
                "Finalisasi tidak dapat dipastikan; muat ulang sebelum mengulang",
                confirmed.size, 0
            )
        }
        return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan selesai dan terverifikasi", confirmed.size, 0)
    }

    /** Marker for an aborted finalization; the transaction rollback is driven by it. */
    private class AtomicAbort : Exception() {
        var reason: String = ""
        fun withReason(value: String): AtomicAbort = apply { reason = value }
    }

    private suspend fun revokeOne(context: Context, operationId: String, request: Request): Boolean = try {
        faults.beforeRevoke(operationId)
        AttestationAuthority.cancelWithProjectionBarrier(
            context, operationId, "owner-remediation: ${request.reason}", request.taskId
        ) { OwnerRemediationApproval.stillActive(context, request.approval) }
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        Log.e(TAG, "REMEDIATION_REVOKE_FAILED op=$operationId", error)
        false
    }

    private suspend fun casState(
        record: StageChainRemediationEntity,
        expectedState: String,
        nextState: String,
        latestIds: Set<String>,
        revokedIds: Set<String>,
        failedIds: Set<String>,
        blockedReason: String,
        logLine: String
    ): Cas {
        val updated = try {
            remediationDao.compareAndSetState(
                taskId = record.taskId,
                evidenceSha256 = record.evidenceSha256,
                expectedState = expectedState,
                expectedRevokedIds = record.revokedIds,
                expectedLatestIds = record.latestIds,
                expectedFailedIds = record.failedIds,
                expectedLog = record.transitionLog,
                nextState = nextState,
                latestIds = jsonArray(latestIds),
                revokedIds = jsonArray(revokedIds),
                failedIds = jsonArray(failedIds),
                blockedReason = blockedReason,
                transitionLog = appendLog(record.transitionLog, logLine),
                updatedAt = System.currentTimeMillis()
            )
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.e(TAG, "REMEDIATION_CAS_FAILED task=${record.taskId} $expectedState->$nextState", error)
            return Cas.STORAGE_FAILURE
        }
        if (updated == 1) return Cas.SUCCESS
        val durable = loadRecord(record.taskId, record.evidenceSha256)
        return when {
            durable == null -> Cas.CONFLICT
            durable.state == State.RESOLVED.name -> Cas.ALREADY_RESOLVED
            // A required CAS that changed nothing leaves the caller's snapshot stale.
            else -> Cas.STALE_SNAPSHOT
        }
    }

    /** A lost race is reported as success only when the final state is verified on disk. */
    private suspend fun reclassifyConflict(context: Context, taskId: String, digest: String): Result {
        val row = try {
            plannerDao.getTask(taskId)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            null
        }
        if (row != null && archivedDigestOf(row.stageChainState) == digest) {
            return alreadyRemediated(context, row, taskId, digest)
        }
        return Result(Outcome.PARTIAL, null, "Status berubah, muat ulang")
    }

    private fun proven(context: Context, taskId: String, ids: Set<String>): Boolean {
        if (AttestationAuthority.operationIdsForTask(context, taskId) != ids) return false
        val closures = AttestationAuthority.operationClosures(context, ids) ?: return false
        return closures.keys == ids && closures.values.all { it.closed }
    }

    private fun invalidated() = Result(Outcome.REJECTED, null, "Persetujuan tidak lagi berlaku")

    private fun inventory(record: StageChainRemediationEntity): Set<String>? = try {
        listOf(record.operationIds, record.latestIds, record.revokedIds, record.failedIds)
            .flatMap { raw ->
                val array = JSONArray(raw)
                List(array.length()) { i -> (array.get(i) as String).also { require(it.isNotBlank()) } }
            }.toSet()
    } catch (_: Exception) {
        null
    }

    private suspend fun alreadyRemediated(context: Context, row: PlannerEntity, taskId: String, digest: String): Result {
        val done = loadRecord(taskId, digest)
        val ids = done?.let(::inventory)
        val marker = runCatching { JSONObject(row.stageChainState) }.getOrNull()
        val binding = AttestationAuthority.binding(context, row)
        if (done?.state == State.RESOLVED.name && ids != null &&
            binding?.seal == digest && binding.chain == checkpoints.inspect(row).chain?.chainId &&
            sha256(done.evidence) == digest && archivedDigestOf(row.stageChainState) == digest &&
            marker?.opt("closed") == true && marker.opt("remediated") == true &&
            marker.opt("revocationPending") == false && checkpoints.inspect(row).chain?.dAttestationOperationIds == ids.ifEmpty { setOf(taskId) } &&
            parseIds(done.revokedIds) == ids && parseIds(done.failedIds).isEmpty() && proven(context, taskId, ids)) {
            return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan sudah selesai dan terverifikasi", ids.size, 0)
        }
        return Result(Outcome.UNKNOWN, null, "Bukti finalisasi belum lengkap")
    }

    private suspend fun loadRecord(taskId: String, digest: String): StageChainRemediationEntity? = try {
        remediationDao.get(taskId, digest)
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        Log.e(TAG, "REMEDIATION_RECORD_READ_FAILED task=$taskId", error)
        null
    }

    /**
     * Archives the exact evidence and the durable intent. Insert-if-absent, so a retry can never
     * overwrite a record a concurrent attempt already advanced.
     */
    private suspend fun loadOrCreateRecord(
        row: PlannerEntity,
        digest: String,
        ids: Set<String>,
        request: Request
    ): StageChainRemediationEntity? {
        loadRecord(row.taskId, digest)?.let { return it }
        try {
            faults.beforeArchive()
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.e(TAG, "REMEDIATION_ARCHIVE_FAILED task=${row.taskId}", error)
            return null
        }
        val now = System.currentTimeMillis()
        val intent = StageChainRemediationEntity(
            taskId = row.taskId,
            evidenceSha256 = digest,
            evidence = row.stageChainState,
            state = State.INTENT.name,
            actor = OwnerRemediationApproval.actorFor(request.approval?.scope),
            reason = Redactor.redactLarge(request.reason),
            operationIds = jsonArray(ids),
            latestIds = jsonArray(ids),
            revokedIds = jsonArray(emptySet()),
            failedIds = jsonArray(ids),
            transitionLog = "INTENT discovered=${ids.size}",
            createdAt = now,
            updatedAt = now
        )
        return try {
            faults.beforeIntentWrite()
            remediationDao.insertIfAbsent(intent)
            loadRecord(row.taskId, digest)
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            // No durable intent means no authority to revoke: fail closed before D is touched.
            Log.e(TAG, "REMEDIATION_INTENT_WRITE_FAILED task=${row.taskId}", error)
            null
        }
    }

    /** Records a blocked attempt without ever lowering a more advanced existing record. */
    private suspend fun persistBlocked(row: PlannerEntity, digest: String, request: Request, blockedReason: String) {
        val now = System.currentTimeMillis()
        try {
            val existing = loadRecord(row.taskId, digest)
            if (existing != null && existing.state != State.BLOCKED.name) return
            val log = appendLog(existing?.transitionLog.orEmpty(), "BLOCKED $blockedReason")
            if (existing == null) {
                remediationDao.insertIfAbsent(
                    StageChainRemediationEntity(
                        taskId = row.taskId,
                        evidenceSha256 = digest,
                        evidence = row.stageChainState,
                        state = State.BLOCKED.name,
                        actor = OwnerRemediationApproval.actorFor(request.approval?.scope),
                        reason = Redactor.redactLarge(request.reason),
                        operationIds = "[]",
                        latestIds = "[]",
                        revokedIds = "[]",
                        failedIds = "[]",
                        blockedReason = blockedReason,
                        transitionLog = log,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                remediationDao.compareAndSetState(
                    taskId = row.taskId,
                    evidenceSha256 = digest,
                    expectedState = State.BLOCKED.name,
                    expectedRevokedIds = existing.revokedIds,
                    expectedLatestIds = existing.latestIds,
                    expectedFailedIds = existing.failedIds,
                    expectedLog = existing.transitionLog,
                    nextState = State.BLOCKED.name,
                    latestIds = existing.latestIds,
                    revokedIds = existing.revokedIds,
                    failedIds = existing.failedIds,
                    blockedReason = blockedReason,
                    transitionLog = log,
                    updatedAt = now
                )
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            // A blocked attempt that cannot be recorded still changed nothing.
            Log.e(TAG, "REMEDIATION_BLOCKED_WRITE_FAILED task=${row.taskId}", error)
        }
    }

    private fun blockedReasonOf(discovery: Discovery): String = when (discovery) {
        is Discovery.Ambiguous -> discovery.reason
        Discovery.Unproven ->
            "Checkpoint tidak dapat dibaca sebagai objek, jadi himpunan operasi D tidak dapat dibuktikan"
        Discovery.Unavailable -> "Ledger D tidak dapat dibaca"
        is Discovery.Found -> ""
    }

    // ---------- helpers ----------

    private fun appendLog(existing: String, line: String): String {
        // Keep the first occurrence of a repeated observation. updatedAt tracks the last.
        if (existing.substringAfterLast('\n').substringAfter(' ') == line) return existing
        val entry = "${System.currentTimeMillis()} $line"
        return if (existing.isBlank()) entry else "$existing\n$entry"
    }

    private fun archivedDigestOf(raw: String): String? = try {
        JSONObject(raw).optString("remediationEvidenceSha256", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    /** Best-effort identity read used only to detect ambiguity, never as an ID source. */
    private fun declaredTaskId(raw: String): String? = try {
        JSONObject(raw).optString("taskId", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    internal fun sha256(raw: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    internal fun jsonArray(ids: Collection<String>): String =
        JSONArray(ids.filter { it.isNotBlank() }.distinct().sorted()).toString()

    internal fun parseIds(raw: String): Set<String> = try {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
    } catch (_: Exception) {
        emptySet()
    }
}
