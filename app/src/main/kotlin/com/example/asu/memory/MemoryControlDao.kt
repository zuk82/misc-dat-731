package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface MemoryControlDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun ensureRow(row: ActiveMemoryControlEntity): Long

    @Query("SELECT enabled FROM active_memory_control WHERE id = 1")
    suspend fun selectEnabled(): Boolean?

    // Used on IO inside the transaction that guards a strategy file mutation.
    @Query("SELECT consent_generation FROM active_memory_control WHERE id = 1 AND enabled = 1")
    fun activeGeneration(): Long?

    @Query("SELECT * FROM active_memory_control WHERE id = 1")
    suspend fun strategyConsent(): ActiveMemoryControlEntity?

    @Query("SELECT enabled, consent_generation FROM active_memory_control WHERE id = 1")
    suspend fun selectConsentState(): ActiveMemoryConsentState?

    @Query("""
        UPDATE active_memory_control
        SET consent_generation = CASE
            WHEN enabled != :enabled THEN consent_generation + 1
            ELSE consent_generation
        END,
        enabled = :enabled,
        updated_at = :updatedAt
        WHERE id = 1
          AND (enabled = :enabled OR consent_generation < 9223372036854775807)
    """)
    suspend fun updateEnabled(enabled: Boolean, updatedAt: Long): Int

    suspend fun isEnabled(): Boolean = selectEnabled() ?: false

    @Transaction
    suspend fun setEnabled(enabled: Boolean): Boolean {
        // Missing state defaults to revoked; only an explicit user action can re-enable.
        ensureRow(ActiveMemoryControlEntity(enabled = false))
        return updateEnabled(enabled, System.currentTimeMillis()) == 1
    }
}
