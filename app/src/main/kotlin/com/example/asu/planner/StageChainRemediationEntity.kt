package com.example.asu.planner

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Durable audit record of one owner-initiated remediation of a corrupt stage-chain checkpoint.
 *
 * The row is keyed by the task and the SHA-256 of the exact raw checkpoint the owner was shown,
 * so archived evidence can never be confused with a later, different corruption of the same
 * task. Evidence is stored verbatim: clearing the recovery path must never destroy it.
 */
@Entity(
    tableName = "stage_chain_remediations",
    primaryKeys = ["taskId", "evidenceSha256"],
    indices = [Index(value = ["taskId"])]
)
data class StageChainRemediationEntity(
    @ColumnInfo(name = "taskId") val taskId: String,
    @ColumnInfo(name = "evidenceSha256") val evidenceSha256: String,
    /** Original raw checkpoint, preserved byte-for-byte. */
    @ColumnInfo(name = "evidence") val evidence: String,
    /** INTENT, REVOKING, REVOKED, RESOLVED or BLOCKED. */
    @ColumnInfo(name = "state") val state: String,
    @ColumnInfo(name = "actor") val actor: String,
    @ColumnInfo(name = "reason") val reason: String,
    /** Authoritative operation identities as first discovered. */
    @ColumnInfo(name = "operationIds") val operationIds: String,
    /** Authoritative operation identities as re-read most recently. */
    @ColumnInfo(name = "latestIds", defaultValue = "[]") val latestIds: String = "[]",
    /** JSON array of identities whose revocation the ledger confirmed. */
    @ColumnInfo(name = "revokedIds") val revokedIds: String,
    /** JSON array of identities that could not be confirmed and must be retried. */
    @ColumnInfo(name = "failedIds") val failedIds: String,
    @ColumnInfo(name = "blockedReason", defaultValue = "") val blockedReason: String = "",
    /** Append-only audit trail of transitions and inventory changes. */
    @ColumnInfo(name = "transitionLog", defaultValue = "") val transitionLog: String = "",
    @ColumnInfo(name = "createdAt") val createdAt: Long,
    @ColumnInfo(name = "updatedAt") val updatedAt: Long
)

@Dao
interface StageChainRemediationDao {

    /** Never replaces an existing audit row: a newer transition must not be overwritten. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(record: StageChainRemediationEntity): Long

    @Query("SELECT * FROM stage_chain_remediations WHERE taskId = :taskId AND evidenceSha256 = :evidenceSha256 LIMIT 1")
    suspend fun get(taskId: String, evidenceSha256: String): StageChainRemediationEntity?

    @Query("SELECT * FROM stage_chain_remediations WHERE taskId = :taskId ORDER BY updatedAt DESC")
    suspend fun forTask(taskId: String): List<StageChainRemediationEntity>

    @Query("SELECT * FROM stage_chain_remediations ORDER BY updatedAt DESC")
    suspend fun all(): List<StageChainRemediationEntity>

    /**
     * Compare-and-set on the durable intent row. A concurrent writer that already moved the
     * state cannot be overwritten, which keeps retry and double-tap safe.
     */
    @Query("""
        UPDATE stage_chain_remediations
        SET state = :nextState,
            latestIds = :latestIds,
            revokedIds = :revokedIds,
            failedIds = :failedIds,
            blockedReason = :blockedReason,
            transitionLog = :transitionLog,
            updatedAt = :updatedAt
        WHERE taskId = :taskId
          AND evidenceSha256 = :evidenceSha256
          AND state = :expectedState
          AND revokedIds = :expectedRevokedIds
          AND latestIds = :expectedLatestIds
          AND failedIds = :expectedFailedIds
          AND transitionLog = :expectedLog
    """)
    suspend fun compareAndSetState(
        taskId: String,
        evidenceSha256: String,
        expectedState: String,
        expectedRevokedIds: String,
        expectedLatestIds: String,
        expectedFailedIds: String,
        expectedLog: String,
        nextState: String,
        latestIds: String,
        revokedIds: String,
        failedIds: String,
        blockedReason: String,
        transitionLog: String,
        updatedAt: Long
    ): Int
}
