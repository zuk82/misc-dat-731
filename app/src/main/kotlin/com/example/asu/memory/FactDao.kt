package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface FactDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFactRow(fact: FactEntity): Long

    @Transaction
    suspend fun insertFact(fact: FactEntity): Long {
        check(activeMemoryEnabledForWrite() == 1) { "Active memory is disabled" }
        // A row without a durable owner would become global memory; refuse instead.
        require(!fact.profileId.isNullOrBlank()) { "Active profile identity unavailable" }
        return insertFactRow(fact)
    }

    @Query("SELECT fact_value FROM memory_facts WHERE profile_id = :profileId AND fact_key = :key LIMIT 1")
    suspend fun getFact(profileId: String, key: String): String?

    @Query("SELECT * FROM memory_facts WHERE profile_id = :profileId AND fact_key = :key LIMIT 1")
    suspend fun getFactEntity(profileId: String, key: String): FactEntity?

    @Query("SELECT * FROM memory_facts WHERE profile_id = :profileId AND category = :category ORDER BY updated_at DESC")
    suspend fun getFactsByCategory(profileId: String, category: String): List<FactEntity>

    @Query("SELECT * FROM memory_facts WHERE profile_id = :profileId ORDER BY updated_at DESC LIMIT :limit")
    suspend fun getAllFacts(profileId: String, limit: Int = 100): List<FactEntity>

    @Query("SELECT * FROM memory_facts WHERE profile_id = :profileId AND (fact_key LIKE '%' || :query || '%' OR fact_value LIKE '%' || :query || '%') ORDER BY updated_at DESC LIMIT :limit")
    suspend fun searchFacts(profileId: String, query: String, limit: Int = 10): List<FactEntity>

    @Query("SELECT COUNT(*) FROM memory_facts WHERE profile_id = :profileId")
    suspend fun countFactsForProfile(profileId: String): Int

    @Query("SELECT COUNT(*) FROM memory_facts WHERE profile_id IS NULL")
    suspend fun countQuarantinedFacts(): Int

    /**
     * Serialize the read/merge/write sequence inside SQLite. A JVM mutex would not
     * protect a second Room instance or another process opening the same database.
     */
    @Transaction
    suspend fun upsertMergedFact(incoming: FactEntity): FactEntity {
        check(activeMemoryEnabledForWrite() == 1) { "Active memory is disabled" }
        val profileId = incoming.profileId
        require(!profileId.isNullOrBlank()) { "Active profile identity unavailable" }
        require(incoming.profileId == profileId)
        val existing = getFactEntity(profileId, incoming.factKey)
        val merged = when {
            existing == null -> incoming
            existing.category != incoming.category -> return existing
            existing.verificationStatus == "VERIFIED" && incoming.source == "INFERENCE" -> return existing
            existing.factValue == incoming.factValue -> existing.copy(
                verificationStatus = when (incoming.verificationStatus) {
                    "REFUTED" -> "REFUTED"
                    "SUPERSEDED" -> "SUPERSEDED"
                    "VERIFIED" -> "VERIFIED"
                    else -> existing.verificationStatus
                },
                confidence = maxOf(existing.confidence, incoming.confidence),
                updatedAt = incoming.updatedAt
            )
            else -> existing.copy(
                factValue = incoming.factValue,
                category = incoming.category,
                source = incoming.source,
                verificationStatus = incoming.verificationStatus,
                confidence = incoming.confidence,
                updatedAt = incoming.updatedAt
            )
        }
        val rowId = insertFactRow(merged)
        return merged.copy(id = rowId)
    }

    /**
     * E projection is deleted only when the requesting profile actually owns a D-attested
     * TASK_MEMORY row for this key. An ordinary FACT/PREFERENCE with a colliding key in
     * another profile must never purge someone else's experience.
     */
    @Query("""
        DELETE FROM d_verified_action_experiences
        WHERE fact_key = :key
          AND EXISTS (
              SELECT 1 FROM memory_facts f
              WHERE f.fact_key = :key
                AND f.profile_id = :profileId
                AND f.category = 'TASK_MEMORY'
          )
    """)
    suspend fun deleteDVerifiedExperienceForFact(profileId: String, key: String)

    @Query("DELETE FROM memory_facts WHERE profile_id = :profileId AND fact_key = :key")
    suspend fun deleteFactRow(profileId: String, key: String): Int

    @Transaction
    suspend fun deleteFact(profileId: String, key: String) {
        deleteDVerifiedExperienceForFact(profileId, key)
        deleteFactRow(profileId, key)
    }

    @Transaction
    suspend fun deleteFactAndCount(profileId: String, key: String): Int {
        deleteDVerifiedExperienceForFact(profileId, key)
        return deleteFactRow(profileId, key)
    }

    @Query("DELETE FROM memory_facts WHERE profile_id = :profileId")
    suspend fun clearProfileFactRows(profileId: String): Int

    @Query("DELETE FROM d_verified_action_experiences WHERE profile_digest = :profileDigest")
    suspend fun clearProfileDVerifiedExperiences(profileDigest: String): Int

    /** Profile-scoped clear for managers without the D write DAO; consent epoch still rotates. */
    @Transaction
    suspend fun clearProfileFactsAndRevoke(profileId: String, profileDigest: String, now: Long): Int {
        if (profileId.isBlank()) return 0
        rotateConsentGenerationForClear(now)
        val removed = clearProfileFactRows(profileId)
        clearProfileDVerifiedExperiences(profileDigest)
        return removed
    }

    @Query("DELETE FROM memory_facts")
    suspend fun clearAllFactRows(): Int

    @Query("DELETE FROM d_verified_action_experiences")
    suspend fun clearAllDVerifiedExperiences()

    @Query("DELETE FROM memory_consent_snapshots")
    suspend fun clearAllMemoryConsentSnapshots()

    @Query("DELETE FROM d_verified_memory_write_permits")
    suspend fun clearAllDVerifiedMemoryPermits()

    @Query("UPDATE active_memory_control SET consent_generation = CASE WHEN consent_generation < 9223372036854775807 THEN consent_generation + 1 ELSE 1 END, updated_at = :now WHERE id = 1")
    suspend fun rotateConsentGenerationForClear(now: Long): Int

    @Transaction
    suspend fun clearAllFacts(): Int {
        // All public clear paths invalidate any pre-clear D projection before rows disappear.
        rotateConsentGenerationForClear(System.currentTimeMillis())
        val removed = clearAllFactRows()
        clearAllDVerifiedExperiences()
        clearAllMemoryConsentSnapshots()
        clearAllDVerifiedMemoryPermits()
        return removed
    }

    @Query("SELECT COALESCE((SELECT enabled FROM active_memory_control WHERE id = 1), 0)")
    suspend fun activeMemoryEnabledForWrite(): Int
}
