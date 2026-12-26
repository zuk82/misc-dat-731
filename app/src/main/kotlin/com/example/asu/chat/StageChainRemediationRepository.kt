package com.example.asu.chat

import android.content.Context
import android.util.Log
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
 * Fault-injection ports at the production boundaries of the remediation workflow.
 *
 * They exist so failure modes that normally require a broken disk, a dying process or a racing
 * writer can be produced deterministically in tests. Production leaves every hook at its default
 * no-op, so nothing here can change behaviour on a healthy device.
 */
internal class RemediationFaults {
    internal var beforePlannerRead: suspend () -> Unit = {}
    internal var beforeLedgerRead: suspend () -> Unit = {}
    internal var beforeArchive: suspend () -> Unit = {}
    internal var beforeIntentWrite: suspend () -> Unit = {}
    internal var beforeTransitionRevoking: suspend () -> Unit = {}
    internal var beforeRevoke: suspend (String) -> Unit = {}
    internal var beforeRevocationVerify: suspend () -> Unit = {}
    internal var beforePerOperationPersist: suspend () -> Unit = {}
    internal var beforeRevalidation: suspend () -> Unit = {}
    internal var beforePlannerCas: suspend () -> Unit = {}
    internal var beforeAuditFinal: suspend () -> Unit = {}
    internal var beforeCommit: suspend () -> Unit = {}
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

    data class Scan(val candidates: List<Candidate>, val recoveryBlocked: Boolean)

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
            return Scan(emptyList(), recoveryBlocked = true)
        }
        val corrupt = rows.mapNotNull { row ->
            if (checkpoints.inspect(row).state != StageChainCheckpointRepository.RowState.CORRUPT) {
                return@mapNotNull null
            }
            Candidate(
                taskId = row.taskId,
                taskStatus = row.status,
                updatedAt = row.updatedAt,
                evidenceSha256 = sha256(row.stageChainState),
                evidenceBytes = row.stageChainState.length,
                discovery = discover(context, row)
            )
        }
        return Scan(corrupt, recoveryBlocked = corrupt.isNotEmpty())
    }

    /** Latest durable audit record for a task; the UI reads this instead of guessing. */
    suspend fun statusFor(taskId: String): StageChainRemediationEntity? = try {
        remediationDao.forTask(taskId).firstOrNull()
    } catch (error: Exception) {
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
            return Discovery.Ambiguous("checkpoint menyebut tugas lain ($declared), bukan ${row.taskId}")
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
            Log.e(TAG, "REMEDIATION_PLANNER_READ_FAILED task=$taskId", error)
            return Result(Outcome.FAILED, null, "Tidak dapat membaca checkpoint")
        } ?: return Result(Outcome.NOT_APPLICABLE, null, "Tugas tidak ditemukan")

        if (archivedDigestOf(row.stageChainState) == digest) {
            // This exact corruption was already remediated and the row carries our closed marker.
            return alreadyRemediated(row, taskId, digest)
        }
        if (sha256(row.stageChainState) != digest) {
            // The owner confirmed a snapshot that has since changed; never act on a different one.
            return Result(Outcome.NOT_APPLICABLE, null, "Checkpoint berubah sejak ditampilkan; muat ulang")
        }

        if (checkpoints.inspect(row).state != StageChainCheckpointRepository.RowState.CORRUPT) {
            return alreadyRemediated(row, taskId, digest)
        }

        val discovery = discover(context, row)
        if (discovery !is Discovery.Found) {
            val blockedReason = blockedReasonOf(discovery)
            persistBlocked(row, digest, request, blockedReason)
            return Result(Outcome.BLOCKED, State.BLOCKED, blockedReason)
        }

        val record = loadOrCreateRecord(row, digest, discovery.ids, request)
            ?: return Result(Outcome.FAILED, null, "Niat pemulihan tidak dapat disimpan")

        if (record.state == State.RESOLVED.name) return alreadyRemediated(row, taskId, digest)

        // The inventory is the union of what D reports now and what we already archived: a late
        // attempt found on a retry is never dropped, and a confirmed id is never forgotten.
        val targetIds = (discovery.ids + parseIds(record.operationIds) + parseIds(record.latestIds))
            .toSortedSet()
        val confirmed = parseIds(record.revokedIds)
        val needsRevokingPhase = record.state != State.REVOKING.name ||
            parseIds(record.latestIds) != targetIds || parseIds(record.failedIds) != (targetIds - confirmed)

        if (needsRevokingPhase) {
            faults.beforeTransitionRevoking()
            when (val cas = casState(record, record.state, State.REVOKING.name, targetIds, confirmed,
                targetIds - confirmed, "", "REVOKING ids=${targetIds.size} confirmed=${confirmed.size}")) {
                Cas.SUCCESS -> Unit
                Cas.ALREADY_RESOLVED, Cas.STALE_SNAPSHOT -> return reclassifyConflict(taskId, digest)
                Cas.CONFLICT -> return Result(Outcome.PARTIAL, State.REVOKING, "Pemulihan lain sedang berjalan")
                Cas.STORAGE_FAILURE -> return Result(Outcome.FAILED, null, "Status pemulihan tidak dapat disimpan")
            }
        }

        val revokedNow = mutableSetOf<String>()
        for (id in targetIds) {
            if (id in confirmed) continue
            if (revokeOne(context, id, request.reason)) revokedNow += id
        }

        // Closure is proven by the ledger itself, in one authoritative read after the attempts.
        faults.beforeRevocationVerify()
        val closures: Map<String, OperationClosure> = try {
            AttestationAuthority.operationClosures(context, targetIds)
        } catch (error: Exception) {
            Log.e(TAG, "REMEDIATION_CLOSURE_READ_FAILED task=$taskId", error)
            null
        } ?: return Result(
            Outcome.PARTIAL, State.REVOKING,
            "Pencabutan belum dapat diverifikasi; checkpoint tetap ditahan",
            confirmed.size, (targetIds - confirmed).size
        )

        val nowConfirmed = confirmed + closures.filterValues { it.closed }.keys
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
        when (val persisted = casState(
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
            Cas.ALREADY_RESOLVED, Cas.STALE_SNAPSHOT -> return reclassifyConflict(taskId, digest)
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
            casState(current, State.REVOKED.name, State.REVOKING.name, targetIds + unseen, nowConfirmed,
                unseen, "Operasi baru muncul selama pemulihan", "REOPENED new=${unseen.size}")
            return Result(Outcome.PARTIAL, State.REVOKING, "Operasi baru muncul selama pemulihan; ulangi",
                nowConfirmed.size, unseen.size)
        }

        return finalize(row, taskId, digest, nowConfirmed, request)
    }

    /**
     * Moves the checkpoint out of the recovery path and records RESOLVED in the same Room
     * transaction. Any failure rolls the whole transaction back, so a partially finalized
     * remediation can never be observed, let alone reported as success.
     */
    private suspend fun finalize(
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
                chainId = "remediated:${digest.take(16)}",
                dAttestationOperationIds = confirmed
            )
        ).put("closed", true)
            .put("revocationPending", false)
            .put("remediated", true)
            .put("remediationEvidenceSha256", digest)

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
                if (parseIds(record.revokedIds) != confirmed) {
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
            }
        } catch (error: Exception) {
            val reason = if (error is AtomicAbort && error.reason.isNotBlank()) error.reason
            else "Finalisasi gagal; tidak ada perubahan yang disimpan"
            Log.e(TAG, "REMEDIATION_FINALIZE_ROLLED_BACK task=$taskId: $reason", error)
            return Result(Outcome.PARTIAL, State.REVOKED, reason, confirmed.size, 0)
        }

        // Read the durable state back: success is only reported after it is observed on disk.
        val durableRow = try { plannerDao.getTask(taskId) } catch (error: Exception) { null }
        val durableRecord = loadRecord(taskId, digest)
        val committed = durableRecord?.state == State.RESOLVED.name &&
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

    private suspend fun revokeOne(context: Context, operationId: String, reason: String): Boolean = try {
        faults.beforeRevoke(operationId)
        AttestationAuthority.revoke(context, operationId, "owner-remediation: $reason")
        true
    } catch (error: Exception) {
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
                nextState = nextState,
                latestIds = jsonArray(latestIds),
                revokedIds = jsonArray(revokedIds),
                failedIds = jsonArray(failedIds),
                blockedReason = blockedReason,
                transitionLog = appendLog(record.transitionLog, logLine),
                updatedAt = System.currentTimeMillis()
            )
        } catch (error: Exception) {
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
    private suspend fun reclassifyConflict(taskId: String, digest: String): Result {
        val durable = loadRecord(taskId, digest)
        val row = try { plannerDao.getTask(taskId) } catch (error: Exception) { null }
        val verified = durable?.state == State.RESOLVED.name && row != null &&
            archivedDigestOf(row.stageChainState) == digest
        return if (verified) {
            Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan sudah selesai dan terverifikasi",
                parseIds(durable!!.revokedIds).size, 0)
        } else {
            val state = durable?.state?.let { runCatching { State.valueOf(it) }.getOrNull() }
            Result(Outcome.PARTIAL, state, "Pemulihan lain sedang berjalan")
        }
    }

    private suspend fun alreadyRemediated(row: PlannerEntity, taskId: String, digest: String): Result {
        val archived = archivedDigestOf(row.stageChainState) ?: digest
        val done = loadRecord(taskId, archived)
        return if (done?.state == State.RESOLVED.name) {
            Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan sudah selesai dan terverifikasi",
                parseIds(done.revokedIds).size, 0)
        } else {
            Result(Outcome.NOT_APPLICABLE, null, "Checkpoint tidak lagi rusak; tidak ada yang diubah")
        }
    }

    private suspend fun loadRecord(taskId: String, digest: String): StageChainRemediationEntity? = try {
        remediationDao.get(taskId, digest)
    } catch (error: Exception) {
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
        val entry = "${System.currentTimeMillis()} $line"
        return if (existing.isBlank()) entry else "$existing\n$entry".takeLast(4_000)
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
