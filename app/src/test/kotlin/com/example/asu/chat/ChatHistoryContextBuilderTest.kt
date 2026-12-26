package com.example.asu.chat

import com.example.asu.memory.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHistoryContextBuilderTest {
    @Test
    fun formatsRecentMessagesInChronologicalOrderAndSkipsCurrentUserMessageOnce() {
        val messages = listOf(
            MessageEntity(role = "user", content = "Pertanyaan lama", timestamp = 1),
            MessageEntity(role = "ai", content = "Jawaban lama", timestamp = 2),
            MessageEntity(role = "user", content = "Pesan sekarang", timestamp = 3),
            MessageEntity(role = "user", content = "Pesan sekarang", timestamp = 4),
            MessageEntity(role = "ai", content = "Jawaban terbaru", timestamp = 5)
        )

        val context = ChatHistoryContextBuilder.build(messages, " Pesan sekarang ")

        assertEquals(
            "Pengguna: Pertanyaan lama\naSu: Jawaban lama\nPengguna: Pesan sekarang\naSu: Jawaban terbaru",
            context
        )
    }

    @Test
    fun ignoresBlankAndPlannerProgressMessages() {
        val context = ChatHistoryContextBuilder.build(
            listOf(
                MessageEntity(role = "user", content = "   ", timestamp = 1),
                MessageEntity(role = "ai", content = "Langkah 1/2: membuka aplikasi", timestamp = 2),
                MessageEntity(role = "ai", content = "Jawaban yang berguna", timestamp = 3)
            ),
            "pesan baru"
        )

        assertEquals("aSu: Jawaban yang berguna", context)
    }

    @Test
    fun clipsFirstAssistantMessageTo1500AndOtherMessagesTo300Characters() {
        val firstAssistant = "A".repeat(1600)
        val userMessage = "B".repeat(400)
        val context = ChatHistoryContextBuilder.build(
            listOf(
                MessageEntity(role = "user", content = userMessage, timestamp = 1),
                MessageEntity(role = "ai", content = firstAssistant, timestamp = 2)
            ),
            "pesan baru"
        )

        assertTrue(context.startsWith("Pengguna: " + "B".repeat(300) + "…"))
        assertTrue(context.endsWith("aSu: " + "A".repeat(1500) + "…"))
        assertFalse(context.contains("A".repeat(1501)))
    }

    @Test
    fun localMemoryAndContextCommandsNeverEnterPromptHistory() {
        val context = ChatHistoryContextBuilder.build(
            listOf(
                MessageEntity(role = "user", content = "Percakapan yang sah", timestamp = 1),
                MessageEntity(role = "user", content = "/memori simpan fakta token: rahasia", timestamp = 2),
                MessageEntity(role = "user", content = "/konteks nonaktif", timestamp = 3),
                MessageEntity(role = "user", content = "/baterai", timestamp = 4),
                MessageEntity(role = "ai", content = "Jawaban", timestamp = 5)
            ),
            "pesan baru"
        )
        assertTrue(context.contains("Percakapan yang sah"))
        assertFalse(context.contains("/memori"))
        assertFalse(context.contains("/konteks"))
        assertFalse(context.contains("/baterai"))
        assertFalse(context.contains("rahasia"))
    }

    @Test
    fun includesAtMostSixMessages() {
        val messages = (1L..8L).map { index ->
            MessageEntity(role = "user", content = "Pesan $index", timestamp = index)
        }

        val context = ChatHistoryContextBuilder.build(messages, "pesan yang tidak ada")

        assertEquals(6, context.lines().size)
        assertFalse(context.contains("Pesan 1"))
        assertTrue(context.contains("Pesan 8"))
    }
}
