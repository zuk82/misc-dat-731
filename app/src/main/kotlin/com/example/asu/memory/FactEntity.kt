package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Active-memory row owned by exactly one profile.
 *
 * Uniqueness is profile-scoped, so two profiles may hold the same `fact_key` without
 * colliding. `profileId` is nullable only for legacy rows persisted before version 15:
 * a NULL owner is quarantined — never assigned to whichever profile happens to be active
 * and never returned by FACT/PREFERENCE retrieval.
 */
@Entity(
    tableName = "memory_facts",
    indices = [Index(value = ["profile_id", "fact_key"], unique = true)]
)
data class FactEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "fact_key")
    val factKey: String,
    /** Durable owner from the canonical chat-history profile identity; null = legacy quarantine. */
    @ColumnInfo(name = "profile_id")
    val profileId: String? = null,
    @ColumnInfo(name = "fact_value")
    val factValue: String,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "category")
    val category: String = "FACT",
    @ColumnInfo(name = "source")
    val source: String = "USER_STATED",
    @ColumnInfo(name = "verification_status")
    val verificationStatus: String = "VERIFIED",
    @ColumnInfo(name = "confidence")
    val confidence: Double = 1.0,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)

