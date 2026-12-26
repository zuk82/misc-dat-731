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
        return insertFactRow(fact)
    }

    @Query("SELECT fact_value FROM memory_facts WHERE fact_key = :key LIMIT 1")
    suspend fun getFact(key: String): String?

    @Query("SELECT * FROM memory_facts WHERE fact_key = :key LIMIT 1")
    suspend fun getFactEntity(key: String): FactEntity?

    @Query("SELECT * FROM memory_facts WHERE category = :category ORDER BY updated_at DESC")
    suspend fun getFactsByCategory(category: String): List<FactEntity>

    @Query("SELECT * FROM memory_facts ORDER BY updated_at DESC LIMIT :limit")
    suspend fun getAllFacts(limit: Int = 100): List<FactEntity>

    @Query("SELECT * FROM memory_facts WHERE fact_key LIKE '%' || :query || '%' OR fact_value LIKE '%' || :query || '%' ORDER BY updated_at DESC LIMIT :limit")
    suspend fun searchFacts(query: String, limit: Int = 10): List<FactEntity>

    /**
     * Serialize the read/merge/write sequence inside SQLite. A JVM mutex would not
     * protect a second Room instance or another process opening the same database.
     */
    @Transaction
    suspend fun upsertMergedFact(incoming: FactEntity): FactEntity {
        // This guard and the merge/write share one SQLite transaction with consent updates.
        check(activeMemoryEnabledForWrite() == 1) { "Active memory is disabled" }
        val existing = getFactEntity(incoming.factKey)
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

    @Query("DELETE FROM memory_facts WHERE fact_key = :key")
    suspend fun deleteFact(key: String)

    @Query("DELETE FROM memory_facts WHERE fact_key = :key")
    suspend fun deleteFactAndCount(key: String): Int

    @Query("DELETE FROM memory_facts")
    suspend fun clearAllFacts(): Int

    @Query("SELECT COALESCE((SELECT enabled FROM active_memory_control WHERE id = 1), 0)")
    suspend fun activeMemoryEnabledForWrite(): Int
}
