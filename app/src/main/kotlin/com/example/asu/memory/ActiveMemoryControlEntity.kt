package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single-row consent state in the same SQLite database as active-memory facts. */
@Entity(tableName = "active_memory_control")
data class ActiveMemoryControlEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "enabled") val enabled: Boolean = true,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0L,
    @ColumnInfo(name = "consent_generation", defaultValue = "1") val consentGeneration: Long = 1L
)

/** Projection of the current memory consent gate in Room. */
data class ActiveMemoryConsentState(
    @ColumnInfo(name = "enabled") val enabled: Boolean,
    @ColumnInfo(name = "consent_generation") val consentGeneration: Long
)

/**
 * Durable E-side snapshot captured before a D action attempt is dispatched.
 * It binds pending D projection to the exact memory-consent generation that
 * existed when the attempt began, even across callback delay or process recovery.
 */
@Entity(
    tableName = "memory_consent_snapshots",
    indices = [androidx.room.Index(value = ["created_at"])]
)
data class MemoryConsentSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "attempt_id")
    val attemptId: String,
    @ColumnInfo(name = "consent_generation")
    val consentGeneration: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
)
