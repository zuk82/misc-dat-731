package com.example.asu.awareness

import com.example.asu.memory.MessageEntity

/**
 * Membentuk konteks percakapan ringkas dari riwayat tersimpan.
 * Logika ini murni: tidak membaca database, mengubah pesan, atau memanggil model.
 */
internal object ConversationHistoryContextPolicy {
    private val musicPlaybackIntent = Regex(
        """(?iu)\b(putar|mainkan|memutar|dengarkan|play|listen)\b.{0,80}\b(lagu|musik|music|song|track)\b"""
    )
    private val musicTitleQuestion = Regex(
        """(?iu)\b(lagu|song|track)\b.{0,90}\b(apa|what|judul|title|ingin|mau)\b|\b(apa|what)\b.{0,60}\b(lagu|song|track)\b"""
    )
    private val shortAnswer = Regex("""(?iu)^[\p{L}\p{N}][\p{L}\p{N} ._'’-]{0,79}$""")

    /**
     * Resolve a short answer against the immediately preceding assistant clarification.
     * This is deliberately narrow: it only fills a requested music-title slot and never
     * turns an arbitrary one-word message into a device action.
     */
    fun resolveFollowUp(messages: List<MessageEntity>, currentText: String): String {
        val answer = currentText.trim()
        if (answer.isBlank() || !shortAnswer.matches(answer)) return currentText

        val ordered = messages.sortedBy { it.timestamp }.asReversed()
        val currentIndex = ordered.indexOfFirst {
            it.role == "user" && it.content.trim() == answer
        }
        if (currentIndex < 0) return currentText

        val previous = ordered.drop(currentIndex + 1)
            .filter {
                val content = it.content.trim()
                content.isNotBlank() && !content.startsWith("Langkah ") && !isLocalControlMessage(content)
            }
        val clarification = previous.firstOrNull { it.role == "ai" }?.content?.trim().orEmpty()
        if (!musicTitleQuestion.containsMatchIn(clarification)) return currentText

        val priorRequest = previous.firstOrNull { it.role == "user" }?.content?.trim().orEmpty()
        if (!musicPlaybackIntent.containsMatchIn(priorRequest)) return currentText

        return "Lanjutkan permintaan sebelumnya: $priorRequest. " +
            "aSu menanyakan judul lagu melalui: \"$clarification\". " +
            "Jawaban pengguna adalah judul lagu: \"$answer\". " +
            "Pahami jawaban ini sebagai pengisian konteks lagu, bukan topik baru. " +
            "Lanjutkan tujuan awal untuk memutar lagu tersebut."
    }

    private fun isLocalControlMessage(content: String): Boolean {
        val command = content.trim().lowercase()
        return command.startsWith("/memori") || command == "/baterai" || command.startsWith("/konteks")
    }

    fun build(messages: List<MessageEntity>, currentText: String): String {
        val lines = mutableListOf<String>()
        var skippedCurrent = false
        for (msg in messages.sortedBy { it.timestamp }.asReversed()) {
            val content = msg.content.trim()
            if (content.isBlank() || content.startsWith("Langkah ") || isLocalControlMessage(content)) continue
            if (!skippedCurrent && msg.role == "user" && content == currentText.trim()) {
                skippedCurrent = true
                continue
            }
            val limit = if (lines.isEmpty() && msg.role != "user") 1500 else 300
            val clipped = if (content.length > limit) content.substring(0, limit) + "…" else content
            lines.add((if (msg.role == "user") "Pengguna: " else "aSu: ") + clipped)
            if (lines.size >= 6) break
        }
        return lines.asReversed().joinToString("\n").take(3500)
    }
}
