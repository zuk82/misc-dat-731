package com.example.asu.chat

import android.app.Application
import com.example.asu.llm.AiBrain
import com.example.asu.llm.LlmException
import com.example.asu.llm.LlmProvider
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TransportBudgetR21Test {
    @Test fun fallback() {
        val prefs = object : UserPrefs(RuntimeEnvironment.getApplication()) {
            override var geminiApiKey = "test-key-a"
            override var groqApiKey = "test-key-b"
        }
        requireNotNull(prefs.currentChatHistoryScope())
        val reader = com.example.asu.web.WebPageReader
        check(reader.sameDestination("https://example.org/path", "https://example.org/new"))
        for (bad in listOf("https://example.org.test/", "http://example.org/", "https://example.org:8443/",
            "https://example.org@test.invalid/", "https://user@example.org/")) {
            check(!reader.sameDestination("https://example.org/path",bad))
        }
        for (stage in listOf("before","revoke","aba","profile","cancel","partial","valid","rate","direct")) {
            prefs.remoteReasoning = true
            val calls = mutableListOf<String>()
            fun fake(name: String) = object : LlmProvider {
                override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = error("unexpected")
                override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                    calls.add(name)
                    if (name == "G" && stage != "direct") {
                        when (stage) {
                            "revoke" -> prefs.remoteReasoning = false
                            "aba" -> { prefs.remoteReasoning = false; prefs.remoteReasoning = true }
                            "profile" -> check(prefs.selectChatHistoryProfile(UUID.randomUUID().toString()))
                            "cancel" -> throw CancellationException()
                            "partial" -> emit("part")
                        }
                        throw LlmException("ordinary failure")
                    }
                    if (stage == "rate" && name != "G2") throw LlmException("429")
                    emit("answer")
                }
            }
            val brain = AiBrain(prefs,{fake("G")},{fake("Q")},{_,_->fake("Q2")},{fake("G2")})
            val work = brain.streamThink("Jelaskan arah mata angin")
            if (stage == "before") prefs.remoteReasoning = false
            val result = runCatching { runBlocking { work.toList() } }
            println("R21 $stage calls=${calls.joinToString(",")} complete=${result.isSuccess}")
            check(calls == when (stage) {
                "before" -> emptyList()
                "valid", "rate" -> listOf("G","Q")
                else -> listOf("G")
            })
            check(result.isSuccess == (stage == "valid" || stage == "direct"))
            if (stage == "rate" || stage == "direct") {
                val count = calls.size
                check(runCatching { runBlocking { work.toList() } }.isFailure)
                check(calls.size == count)
            }
        }
    }
}
