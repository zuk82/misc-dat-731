package com.example.asu.chat

import android.content.Context
import android.util.Log
import org.json.JSONObject
import com.example.asu.monitor.ModeGate
import com.example.asu.policy.Redactor

/**
 * Runtime owner authority for checkpoint remediation.
 *
 * The app has no separate owner credential. The existing runtime authority for "a human owner
 * is physically operating an unlocked device in this app" is the foreground Activity plus
 * [ModeGate.isScreenInteractive]. Remediation adds one more requirement, because it destroys
 * recovery state: the owner must type the exact task ID, so a stray tap or a replayed intent
 * cannot trigger it.
 *
 * This is deliberately not a new authorization mechanism: it composes the authority the app
 * already uses and records the result in the durable audit row.
 */
internal object OwnerRemediationAuthority {
    const val ACTOR = "device-owner(foreground-ui)"

    sealed interface Verdict {
        data object Authorized : Verdict
        data class Rejected(val reason: String) : Verdict
    }

    fun authorize(
        context: Context,
        taskId: String,
        typedConfirmation: String,
        foregroundInteractive: Boolean
    ): Verdict {
        if (taskId.isBlank()) return Verdict.Rejected("ID tugas kosong")
        if (!foregroundInteractive) {
            return Verdict.Rejected("Pemulihan hanya boleh dimulai dari UI aplikasi yang aktif")
        }
        if (!ModeGate.isScreenInteractive(context)) {
            return Verdict.Rejected("Buka kunci perangkat sebelum memulai pemulihan")
        }
        if (typedConfirmation.trim() != taskId.trim()) {
            return Verdict.Rejected("Konfirmasi tidak cocok dengan ID tugas")
        }
        return Verdict.Authorized
    }
}

/** Durable, owner-authorized remediation of corrupt stage-chain checkpoints. */
private const val TAG = "aSuRemediation"

internal class StageChainRemediationRepository(
    private val plannerDao: com.example.asu.planner.PlannerDao,
    private val checkpoints: StageChainCheckpointRepository,
    private val remediationDao: com.example.asu.planner.StageChainRemediationDao
) {
    enum class State { INTENT, REVOKING, REVOKED, RESOLVED, BLOCKED }

    /** Authoritative operation identity discovery. Never derived from checkpoint JSON. */
    sealed interface Discovery {
        data class Found(val ids: Set<String>) : Discovery
        /** The checkpoint claims an identity D also knows, so ownership cannot be proven. */
        data class Ambiguous(val reason: String) : Discovery
        /** The checkpoint is not even readable as an object, so its identity is unproven. */
        data object Unproven : Discovery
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

    enum class Outcome { RESOLVED, PARTIAL, BLOCKED, REJECTED, NOT_APPLICABLE, FAILED }

    data class Result(
        val outcome: Outcome,
        val state: State?,
        val detail: String,
        val revoked: Int = 0,
        val remaining: Int = 0
    )

    /** Test seams for failure injection; production leaves them inert. */
    internal var beforeIntentWrite: suspend () -> Unit = {}
    internal var beforeRevoke: suspend (String) -> Unit = {}
    internal var beforeFinalize: suspend () -> Unit = {}
    internal var afterArchive: suspend () -> Unit = {}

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

    /**
     * Operation identity for one corrupt row. D's ledger is keyed by the trusted Room taskId, so
     * it is authoritative and independent of the corrupt JSON. A readable but foreign taskId
     * inside the JSON makes ownership ambiguous: the ledger may hold operations under a task
     * identity this row does not own, so remediation must not guess.
     */
    private suspend fun discover(context: Context, row: com.example.asu.planner.PlannerEntity): Discovery {
        // The task identity is proven by the trusted Room primary key, and only confirmed —
        // never supplied — by the checkpoint. A readable identity that disagrees means this row
        // may be a snapshot of a chain D knows under another id, so no guess is allowed.
        val declared = declaredTaskId(row.stageChainState) ?: return Discovery.Unproven
        if (declared != row.taskId) {
            return Discovery.Ambiguous("checkpoint menyebut tugas lain ($declared), bukan ${row.taskId}")
        }
        val ids = com.example.asu.policy.AttestationAuthority.operationIdsForTask(context, row.taskId)
            ?: return Discovery.Unavailable
        return Discovery.Found(ids)
    }

    /** Evidence digest recorded by our own resolved marker, if this row carries one. */
    private fun archivedDigestOf(raw: String): String? = try {
        JSONObject(raw).optString("remediationEvidenceSha256", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    /** Best-effort identity read used only to detect ambiguity, never as an ID source. */
    private fun declaredTaskId(raw: String): String? = try {
        org.json.JSONObject(raw).optString("taskId", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    /**
     * Owner-initiated remediation. Runs at most one phase transition per call and is safe to
     * repeat after process death: revocation is idempotent, and finalization only happens once
     * the ledger confirms every operation is closed.
     */
    suspend fun remediate(
        context: Context,
        taskId: String,
        expectedEvidenceSha256: String,
        typedConfirmation: String,
        foregroundInteractive: Boolean,
        reason: String
    ): Result {
        val verdict = OwnerRemediationAuthority.authorize(context, taskId, typedConfirmation, foregroundInteractive)
        if (verdict is OwnerRemediationAuthority.Verdict.Rejected) {
            return Result(Outcome.REJECTED, null, verdict.reason)
        }
        val row = try {
            plannerDao.getTask(taskId)
        } catch (error: Exception) {
            return Result(Outcome.FAILED, null, "Tidak dapat membaca checkpoint")
        } ?: return Result(Outcome.NOT_APPLICABLE, null, "Tugas tidak ditemukan")

        val digest = sha256(row.stageChainState)
        if (checkpoints.inspect(row).state != StageChainCheckpointRepository.RowState.CORRUPT) {
            // A retry of an already finished remediation is a no-op, not a new remediation. The
            // resolved marker names the evidence it replaced, so the retry can find its own record.
            val archived = archivedDigestOf(row.stageChainState) ?: digest
            val done = try { remediationDao.get(taskId, archived) } catch (error: Exception) { null }
            if (done?.state == State.RESOLVED.name) {
                return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan sudah selesai")
            }
            return Result(Outcome.NOT_APPLICABLE, null, "Checkpoint tidak lagi rusak; tidak ada yang diubah")
        }
        if (digest != expectedEvidenceSha256) {
            // The owner confirmed a snapshot that has since changed; never act on a different one.
            return Result(Outcome.NOT_APPLICABLE, null, "Checkpoint berubah sejak ditampilkan; muat ulang")
        }

        val discovery = discover(context, row)
        if (discovery !is Discovery.Found) {
            val blockedReason = when (discovery) {
                is Discovery.Ambiguous -> discovery.reason
                Discovery.Unproven ->
                    "Checkpoint tidak dapat dibaca sebagai objek, jadi himpunan operasi D tidak dapat dibuktikan"
                Discovery.Unavailable -> "Ledger D tidak dapat dibaca"
                is Discovery.Found -> ""
            }
            persistBlocked(row, digest, taskId, reason, blockedReason)
            return Result(Outcome.BLOCKED, State.BLOCKED, blockedReason)
        }

        val existing = try {
            remediationDao.get(taskId, digest)
        } catch (error: Exception) {
            return Result(Outcome.FAILED, null, "Tidak dapat membaca catatan pemulihan")
        }

        val record = existing ?: run {
            val intent = com.example.asu.planner.StageChainRemediationEntity(
                taskId = taskId,
                evidenceSha256 = digest,
                evidence = row.stageChainState,
                state = State.INTENT.name,
                actor = OwnerRemediationAuthority.ACTOR,
                reason = Redactor.redactLarge(reason),
                operationIds = jsonArray(discovery.ids),
                revokedIds = jsonArray(emptySet()),
                failedIds = jsonArray(discovery.ids),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            try {
                beforeIntentWrite()
                remediationDao.upsert(intent)
                afterArchive()
            } catch (error: Exception) {
                // No durable intent means no authority to revoke: fail closed before D is touched.
                Log.e(TAG, "REMEDIATION_INTENT_WRITE_FAILED task=$taskId", error)
                return Result(Outcome.FAILED, null, "Niat pemulihan tidak dapat disimpan")
            }
            intent
        }

        if (record.state == State.RESOLVED.name && record.evidenceSha256 == digest) {
            return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan sudah selesai")
        }

        // The authoritative set is what D reports now; a retained INTENT set is never trusted
        // over a fresh read, and new ids are merged so a late attempt is not missed.
        val targetIds = (discovery.ids + parseIds(record.operationIds)).toSortedSet()
        if (record.state == State.INTENT.name || record.state == State.BLOCKED.name ||
            record.operationIds != jsonArray(targetIds)
        ) {
            val moved = try {
                remediationDao.compareAndSetState(
                    taskId = taskId,
                    evidenceSha256 = digest,
                    expectedState = record.state,
                    expectedRevokedIds = record.revokedIds,
                    nextState = State.REVOKING.name,
                    revokedIds = record.revokedIds,
                    failedIds = jsonArray(targetIds - parseIds(record.revokedIds)),
                    blockedReason = "",
                    updatedAt = System.currentTimeMillis()
                )
            } catch (error: Exception) {
                return Result(Outcome.FAILED, null, "Status pemulihan tidak dapat disimpan")
            }
            if (moved != 1) return Result(Outcome.PARTIAL, null, "Pemulihan lain sedang berjalan")
        }

        val confirmed = parseIds(record.revokedIds).toMutableSet()
        val failed = mutableSetOf<String>()
        for (id in targetIds) {
            if (id in confirmed) continue
            val revokedNow = try {
                beforeRevoke(id)
                com.example.asu.policy.AttestationAuthority.revoke(context, id, "owner-remediation: $reason")
                true
            } catch (error: Exception) {
                Log.e(TAG, "REMEDIATION_REVOKE_FAILED op=$id", error)
                false
            }
            // A revoke that did not throw still has to be proven by the ledger.
            val closed = revokedNow &&
                com.example.asu.policy.AttestationAuthority.isOperationClosed(context, id) == true
            if (closed) confirmed += id else failed += id
        }

        val remaining = targetIds - confirmed
        val durable = try {
            remediationDao.compareAndSetState(
                taskId = taskId,
                evidenceSha256 = digest,
                expectedState = State.REVOKING.name,
                expectedRevokedIds = record.revokedIds,
                nextState = if (remaining.isEmpty()) State.REVOKED.name else State.REVOKING.name,
                revokedIds = jsonArray(confirmed),
                failedIds = jsonArray(remaining),
                blockedReason = if (remaining.isEmpty()) "" else "Sebagian operasi belum dikonfirmasi",
                updatedAt = System.currentTimeMillis()
            )
        } catch (error: Exception) {
            return Result(Outcome.PARTIAL, State.REVOKING, "Hasil pencabutan belum tersimpan", confirmed.size, remaining.size)
        }
        if (durable != 1 && remaining.isNotEmpty()) {
            return Result(Outcome.PARTIAL, State.REVOKING, "Status pencabutan berubah; ulangi", confirmed.size, remaining.size)
        }
        if (remaining.isNotEmpty()) {
            return Result(Outcome.PARTIAL, State.REVOKING, "Pencabutan belum lengkap", confirmed.size, remaining.size)
        }

        try {
            beforeFinalize()
        } catch (error: Exception) {
            Log.e(TAG, "REMEDIATION_FINALIZE_ABORTED task=$taskId", error)
            return Result(Outcome.PARTIAL, State.REVOKED, "Finalisasi gagal; checkpoint tetap ditahan", confirmed.size, 0)
        }
        // Only now may the checkpoint leave the recovery path: evidence is archived, intent is
        // durable and D confirmed every operation. CAS on the exact row snapshot protects us
        // from a concurrent writer.
        val marker = StageChainStore.toJson(
            ChainState(
                taskId = row.taskId,
                goal = row.userGoal,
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
        val cas = try {
            plannerDao.compareAndSet(row, row.copy(stageChainState = marker.toString()))
        } catch (error: Exception) {
            -1
        }
        if (cas != 1) {
            return Result(Outcome.PARTIAL, State.REVOKED, "Checkpoint berubah; finalisasi ditunda", confirmed.size, 0)
        }
        try {
            remediationDao.compareAndSetState(
                taskId = taskId,
                evidenceSha256 = digest,
                expectedState = State.REVOKED.name,
                expectedRevokedIds = jsonArray(confirmed),
                nextState = State.RESOLVED.name,
                revokedIds = jsonArray(confirmed),
                failedIds = "[]",
                blockedReason = "",
                updatedAt = System.currentTimeMillis()
            )
        } catch (error: Exception) {
            // The checkpoint is already out of recovery; a later retry only re-marks the row.
            return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan selesai; catatan audit menunggu")
        }
        return Result(Outcome.RESOLVED, State.RESOLVED, "Pemulihan selesai", confirmed.size, 0)
    }

    /** Records a blocked attempt so the owner can see why nothing was changed. */
    private suspend fun persistBlocked(
        row: com.example.asu.planner.PlannerEntity,
        digest: String,
        taskId: String,
        reason: String,
        blockedReason: String
    ) {
        val now = System.currentTimeMillis()
        try {
            val existing = remediationDao.get(taskId, digest)
            val record = com.example.asu.planner.StageChainRemediationEntity(
                taskId = taskId,
                evidenceSha256 = digest,
                evidence = row.stageChainState,
                state = State.BLOCKED.name,
                actor = OwnerRemediationAuthority.ACTOR,
                reason = Redactor.redactLarge(reason),
                operationIds = existing?.operationIds ?: "[]",
                revokedIds = existing?.revokedIds ?: "[]",
                failedIds = existing?.failedIds ?: "[]",
                blockedReason = blockedReason,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            remediationDao.upsert(record)
        } catch (_: Exception) {
            // A blocked attempt that cannot be recorded still changed nothing.
        }
    }

    internal fun sha256(raw: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun jsonArray(ids: Collection<String>): String =
        org.json.JSONArray(ids.filter { it.isNotBlank() }.distinct().sorted()).toString()

    private fun parseIds(raw: String): Set<String> = try {
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
    } catch (_: Exception) {
        emptySet()
    }
}
