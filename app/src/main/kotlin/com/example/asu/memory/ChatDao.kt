package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ChatDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("SELECT * FROM messages ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int = 20): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE owner_profile_id = :profileId AND conversation_session_id = :sessionId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessagesForScope(profileId: String, sessionId: String, limit: Int = 20): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE owner_profile_id = :profileId AND conversation_session_id = :sessionId AND prompt_eligible = 1 ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getPromptContextMessagesForScope(profileId: String, sessionId: String, limit: Int = 20): List<MessageEntity>

    @Query("DELETE FROM messages WHERE owner_profile_id = :profileId AND conversation_session_id = :sessionId")
    suspend fun clearMessagesForScope(profileId: String, sessionId: String): Int

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: Long): Int

    @Query("DELETE FROM messages")
    suspend fun clearAllMessages()
}
