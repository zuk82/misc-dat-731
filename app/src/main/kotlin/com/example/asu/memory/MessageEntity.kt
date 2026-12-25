package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "role")
    val role: String,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "owner_profile_id")
    val ownerProfileId: String = "",
    @ColumnInfo(name = "conversation_session_id")
    val conversationSessionId: String = "",
    @ColumnInfo(name = "prompt_eligible")
    val promptEligible: Boolean = false
)
