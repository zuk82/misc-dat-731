package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface FactDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(fact: FactEntity): Long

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

    @Query("DELETE FROM memory_facts WHERE fact_key = :key")
    suspend fun deleteFact(key: String)
}
