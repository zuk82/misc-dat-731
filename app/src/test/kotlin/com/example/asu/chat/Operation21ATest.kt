package com.example.asu.chat

import android.app.Application
import com.example.asu.llm.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebOperation
import com.example.asu.web.WebSearchClient
import java.util.UUID
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Operation21ATest {
    @Test fun reparseWrapperPartialAndNewUser() = runBlocking {
        val prefs = object : UserPrefs(RuntimeEnvironment.getApplication()) {
            override var geminiApiKey = "synthetic-G"
            override var groqApiKey = "synthetic-Q"
        }
        checkNotNull(prefs.currentChatHistoryScope())
        val text = "Jelaskan arah mata angin"
        for (kind in listOf("429","timeout","partial","cancel","revoke","success")) {
            prefs.remoteReasoning = true
            val calls = mutableListOf<String>()
            fun provider(name:String) = object : LlmProvider {
                override suspend fun generateResponse(prompt:String,systemInstruction:String?) = error("unexpected")
                override fun streamResponse(prompt:String,systemInstruction:String?) = flow {
                    calls += name
                    if (name == "G") when (kind) {
                        "429" -> throw LlmException("Gemini HTTP 429")
                        "timeout" -> throw SocketTimeoutException()
                        "partial" -> { emit("piece"); throw LlmException("stopped") }
                        "cancel" -> throw CancellationException("cancelled")
                        "revoke" -> { prefs.remoteReasoning = false; throw LlmException("revoked") }
                    }
                    emit("ok")
                }
            }
            fun brain() = AiBrain(prefs,{provider("G")},{provider("Q")},{_,_->provider("Q")},{provider("G")})
            val op = ModelOperation()
            val original = GoalFrame.parse(text,op)
            val result = runCatching { brain().streamThink(text,operation=op).toList() }
            check(result.isSuccess == (kind in setOf("429","timeout","success")))
            val expected = if (kind in setOf("429","timeout")) listOf("G","Q") else listOf("G")
            check(calls == expected)
            if (kind == "revoke") prefs.remoteReasoning = true
            check(runCatching { brain().think(text,operation=op) }.isFailure)
            val frame = GoalFrame.parse(text,op)
            check(frame.turn === original.turn)
            val turn = brain().authorized(frame.projectRequest(text))
            check(runCatching { brain().complete(turn,text,null,false,ProviderMeter()) }.isFailure)
            check(calls == expected)
            runCatching { brain().think(text,operation=ModelOperation()) }
            check(calls == expected + expected)
        }
    }

    @Test fun engineBudgetSurvivesReconstruction() {
        val w = WebSearchClient
        val saved = w.fetcher
        try {
            for (kind in listOf("empty","timeout","cancel","revoke")) {
                var attempts = 0
                var authorized = true
                w.fetcher = {
                    attempts++
                    when (kind) {
                        "timeout" -> throw SocketTimeoutException()
                        "cancel" -> throw CancellationException()
                        "revoke" -> authorized = false
                    }
                    "empty"
                }
                val key = UUID.randomUUID().toString()
                fun query(id:String) = runCatching {
                    WebOperation.dispatch(id,false) {
                        w.search("arah mata angin",admit={authorized})
                    }
                }
                query(key)
                val total = if (kind in listOf("empty","timeout")) 2 else 1
                check(attempts == total)
                authorized = true
                query(key)
                check(attempts == total)
                query(UUID.randomUUID().toString())
                check(attempts == 2 * total)
            }
        } finally { w.fetcher = saved }
    }
}
