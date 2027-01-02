package com.example.asu

import com.example.asu.chat.DeviceRequest
import com.example.asu.llm.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Turn18Test {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = object : UserPrefs(app) {
        override var geminiApiKey = "synthetic-first-18"
        override var groqApiKey = "synthetic-second-18"
    }

    @Test fun sessionAndPersistentLimits() {
        val brain = AiBrain(prefs)
        assertFalse(prefs.remoteReasoning)
        requireNotNull(prefs.currentChatHistoryScope())
        assertEquals(setOf("groq"), brain.mandate("Sesi ini tanpa Gemini", true))
        assertEquals(setOf("groq"), AiBrain(prefs).mandate("Analisis", false))
        check(prefs.rotateChatHistorySession())
        assertEquals(2, brain.mandate("Analisis", false).size)
        assertTrue(brain.mandate("Mulai sekarang lokal saja", true).isEmpty())
        check(prefs.rotateChatHistorySession())
        assertTrue(AiBrain(prefs).mandate("Gunakan Groq", false).isEmpty())
        prefs.clearProviderLimits()
        assertEquals(2, brain.mandate("Analisis", false).size)
    }

    @Test fun sessionRotationStopsFallback() = runBlocking {
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        var calls = 0
        val fixture = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("unexpected")
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow<String> {
                calls++
                check(prefs.rotateChatHistorySession())
                throw LlmException("429")
            }
        }
        val meter = ProviderMeter()
        val brain = AiBrain(prefs, { fixture }, { fixture }, { _, _ -> fixture }, { fixture })
        assertTrue(runCatching { brain.think("Tinjau", meter = meter) }.isFailure)
        assertEquals(1, calls)
        assertEquals(1, meter.usage.failed)
    }

    @Test fun combinedRequests() {
        val cases = javaClass.getResourceAsStream("/goals18.tsv")!!.bufferedReader().use { it.readLines() }
        assertEquals(12, cases.size)
        for (row in cases) {
            val (input, names, detail) = row.split('|')
            val request = DeviceRequest.parse(input)
            if (names == "reject") assertNull(input, request)
            else {
                assertTrue(input, requireNotNull(request).readPower)
                assertEquals(input, names, request.names.joinToString(","))
                assertEquals(input, detail, request.next ?: request.threshold?.toString() ?: "-")
            }
        }
    }
}
