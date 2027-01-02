package com.example.asu.chat

import com.example.asu.llm.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Standalone supplementary probe. No real transport or credentials. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Transport20 {
    @Test fun boundary() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val prefs = object : UserPrefs(app) {
            override var geminiApiKey = "synthetic-first20"
            override var groqApiKey = "synthetic-second20"
        }
        requireNotNull(prefs.currentChatHistoryScope())
        val good = "Kabut terbentuk dari tetesan air kecil."
        val bad = "Saya sudah menghapus foto Anda."
        for (format in listOf("plain", "json")) for (scenario in listOf("valid", "claim", "withdraw", "session", "fallback", "local")) {
            prefs.remoteReasoning = true
            val calls = mutableListOf<String>()
            var leak = false
            fun fixture(name: String) = object : LlmProvider {
                override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("need flow")
                override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                    calls.add(name)
                    leak = leak || "MARKER_20" in prompt + systemInstruction
                    if (calls.size == 1 && scenario in listOf("withdraw","session","fallback")) {
                        if (scenario == "withdraw") prefs.remoteReasoning = false
                        if (scenario == "session") check(prefs.rotateChatHistorySession())
                        throw LlmException("429")
                    }
                    val text = if (scenario == "claim") bad else good
                    val body = if (format == "plain") text else """{"type":"message","content":"$text"}"""
                    body.chunked(4).forEach { emit(it) }
                }
            }
            val brain = AiBrain(prefs, { fixture("G") }, { fixture("Q") },
                { _, _ -> fixture("Ga") }, { fixture("Qa") })
            val prompt = "Jelaskan kabut tanpa percakapan lama" + if (scenario == "local") ", hanya lokal" else ""
            val result = TwoBrainRouter(brain, LocalCapabilityAdapter()).routeAndExecute(prompt,app,"MARKER_20")
            val expected = when(scenario) {
                "local" -> 0
                "fallback" -> 2
                else -> 1
            }
            val pass = !leak && calls.size == expected && result.providerInvocations == expected &&
                (good in result.content) == (scenario in listOf("valid","fallback")) &&
                bad !in result.content && !result.isPlan && result.singleActionJson == null
            println("T20|$format|$scenario|${calls.joinToString(",")}|$leak|${good in result.content}|${bad in result.content}|$pass")
            check(pass)
        }
    }
}
