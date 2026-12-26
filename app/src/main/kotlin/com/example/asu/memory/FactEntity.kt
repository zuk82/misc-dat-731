package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "memory_facts",
    indices = [Index(value = ["fact_key"], unique = true)]
)
data class FactEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "fact_key")
    val factKey: String,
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

