package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single-row consent state in the same SQLite database as active-memory facts. */
@Entity(tableName = "active_memory_control")
data class ActiveMemoryControlEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "enabled") val enabled: Boolean = true,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L
)
