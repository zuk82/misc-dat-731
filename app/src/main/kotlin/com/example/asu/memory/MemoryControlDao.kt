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

    @Query("UPDATE active_memory_control SET enabled = :enabled, updated_at = :updatedAt WHERE id = 1")
    suspend fun updateEnabled(enabled: Boolean, updatedAt: Long): Int

    suspend fun isEnabled(): Boolean = selectEnabled() ?: false

    @Transaction
    suspend fun setEnabled(enabled: Boolean): Boolean {
        // Missing state defaults to revoked; only an explicit user action can re-enable.
        ensureRow(ActiveMemoryControlEntity(enabled = false))
        return updateEnabled(enabled, System.currentTimeMillis()) == 1
    }
}
