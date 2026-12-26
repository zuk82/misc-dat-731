package com.example.asu.specialist

import com.example.asu.llm.LlmProvider
import kotlinx.coroutines.flow.flow

/** Explicit on-device consultation. The payload never enters the chat history or cloud router. */
internal class LocalTextReview {
    private val registry = AgentRegistry()
    private val engine = ConsultationEngine(registry)

    init {
        register("kata") { text -> text.split(Regex("\\s+")).count { it.isNotBlank() } }
        register("baris") { text -> text.lineSequence().count { it.isNotBlank() } }
    }

    private fun register(skill: String, count: (String) -> Int) {
        val agent = Agent(skill, skill, "Hitung $skill", "local-text-v1", Location.LOCAL, inputChars = 16500)
        // The on-device text reviewer is an explicit trusted installation, not an implicit exemption.
        registry.register(agent, object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = count(prompt).toString()
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                emit(generateResponse(prompt, systemInstruction))
            }
        }, false, providerVersion = 1L, trust = Trust.ON_DEVICE)
        registry.configure(skill, true, Health.READY)
    }

    suspend fun respond(message: String): String? {
        if (!message.startsWith("/cek-teks", ignoreCase = true)) return null
        val payload = message.drop(9)
        if (payload.firstOrNull()?.isWhitespace() != true || payload.isBlank())
            return "Gunakan /cek-teks diikuti teks yang ingin dihitung."
        val text = payload.trim()
        if (text.length > 16384) return "Teks melebihi batas 16.384 karakter."
        val results = engine.batch(listOf("kata", "baris").map { Consultation(it, it, text) })
        if (results.any { it.status != Status.ANSWERED }) return "Penghitungan lokal belum selesai."
        return "${results[0].text} kata dan ${results[1].text} baris berisi teks."
    }
}
