package com.example.asu.chat

import com.example.asu.memory.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationContextResolverTest {
    @Test
    fun shortAnswerFillsPendingMusicTitleQuestion() {
        val messages = listOf(
            MessageEntity(role = "user", content = "Putar lagu di musik", timestamp = 1),
            MessageEntity(role = "ai", content = "Song apa yang ingin Anda putar?", timestamp = 2),
            MessageEntity(role = "user", content = "Bunga", timestamp = 3)
        )

        val resolved = ChatHistoryContextBuilder.resolveFollowUp(messages, "Bunga")

        assertTrue(resolved.contains("judul lagu: \"Bunga\""))
        assertTrue(resolved.contains("Putar lagu di musik"))
        assertTrue(resolved.contains("bukan topik baru"))
    }

    @Test
    fun sameShortWordIsNotReinterpretedWithoutPendingMusicQuestion() {
        val messages = listOf(
            MessageEntity(role = "user", content = "Apa arti bunga?", timestamp = 1),
            MessageEntity(role = "ai", content = "Bunga adalah bagian tumbuhan.", timestamp = 2),
            MessageEntity(role = "user", content = "Bunga", timestamp = 3)
        )

        assertEquals("Bunga", ChatHistoryContextBuilder.resolveFollowUp(messages, "Bunga"))
    }

    @Test
    fun musicTitleQuestionWithoutPriorPlaybackIntentDoesNotCreateAnAction() {
        val messages = listOf(
            MessageEntity(role = "user", content = "Apa rekomendasi lagu?", timestamp = 1),
            MessageEntity(role = "ai", content = "Song apa yang ingin Anda putar?", timestamp = 2),
            MessageEntity(role = "user", content = "Bunga", timestamp = 3)
        )

        assertEquals("Bunga", ChatHistoryContextBuilder.resolveFollowUp(messages, "Bunga"))
    }
}
