package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Transaction-local SQLite capability for a single D-consumed task-memory row. */
@Entity(tableName = "d_verified_memory_write_permits")
data class DVerifiedMemoryWritePermitEntity(
    @PrimaryKey
    @ColumnInfo(name = "fact_key")
    val factKey: String,
    @ColumnInfo(name = "evidence_digest")
    val evidenceDigest: String,
    @ColumnInfo(name = "authorization_generation")
    val authorizationGeneration: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
)
