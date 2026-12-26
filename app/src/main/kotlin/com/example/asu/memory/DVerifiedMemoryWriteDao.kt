package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.asu.core.TaskLifecycleStatus

/**
 * The only SQLite path that can project a previously validated, consumed Stage D claim
 * into TASK_MEMORY. The marker and row write are one Room transaction; SQL triggers
 * consume the marker at the row boundary so generic DAO/raw writes remain denied.
 */
@Dao
interface DVerifiedMemoryWriteDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPermitRow(permit: DVerifiedMemoryWritePermitEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFactRow(fact: FactEntity): Long

    @Query("SELECT * FROM memory_facts WHERE fact_key = :factKey LIMIT 1")
    suspend fun getFactEntity(factKey: String): FactEntity?

    @Query("DELETE FROM d_verified_memory_write_permits WHERE fact_key = :factKey")
    suspend fun deletePermit(factKey: String)

    @Query("SELECT COALESCE((SELECT enabled FROM active_memory_control WHERE id = 1), 0)")
    suspend fun activeMemoryEnabledForWrite(): Int

    /** Existing planner row is the durable cancellation/terminal authority, not a second ledger. */
    @Query("SELECT status FROM planner_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun plannerTaskStatusForWrite(taskId: String): String?

    @Transaction
    suspend fun persistDVerifiedTaskMemory(
        fact: FactEntity,
        permit: DVerifiedMemoryWritePermitEntity,
        taskId: String
    ): FactEntity? {
        require(fact.factKey.isNotBlank() && fact.category == ActiveMemoryManager.Categories.TASK_MEMORY)
        require(fact.source == ActiveMemoryManager.Provenance.D_ATTESTED_ACTION)
        require(fact.verificationStatus == ActiveMemoryManager.Verification.VERIFIED)
        require(permit.factKey == fact.factKey)
        require(permit.evidenceDigest.matches(Regex("[0-9a-f]{64}")))
        require(permit.authorizationGeneration > 0L && permit.createdAt > 0L)
        check(activeMemoryEnabledForWrite() == 1) { "Active memory is disabled" }
        require(taskId.isNotBlank())

        // A retry after Room commit but before D acknowledgement is idempotent. Verify
        // that earlier committed row first: its planner status may since have advanced
        // to CANCELLED, but the fact was already durably published before that stop.
        val existing = getFactEntity(fact.factKey)
        if (existing != null) {
            check(existing.category == fact.category &&
                existing.source == fact.source &&
                existing.verificationStatus == fact.verificationStatus &&
                existing.factValue == fact.factValue
            ) { "Conflicting task-memory key" }
            return existing
        }

        // The Room transaction serializes this status read with cancelObserved()/planner CAS.
        // Missing task rows are allowed for CHAT/ONE_SHOT; existing planner rows must be
        // terminally SUCCEEDED before their first experience row is published.
        val taskStatus = plannerTaskStatusForWrite(taskId)
        if (taskStatus != null && taskStatus != TaskLifecycleStatus.SUCCEEDED) return null

        insertPermitRow(permit)
        try {
            val id = insertFactRow(fact)
            val stored = getFactEntity(fact.factKey)
                ?: error("D-attested task-memory row was not persisted")
            check(stored.category == ActiveMemoryManager.Categories.TASK_MEMORY &&
                stored.source == ActiveMemoryManager.Provenance.D_ATTESTED_ACTION &&
                stored.verificationStatus == ActiveMemoryManager.Verification.VERIFIED &&
                stored.factValue == fact.factValue
            ) { "D-attested task-memory read-back mismatch" }
            return stored.copy(id = id)
        } finally {
            // AFTER INSERT/UPDATE consumes the permit first; this also handles rollback-safe cleanup.
            deletePermit(fact.factKey)
        }
    }
}
