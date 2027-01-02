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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class Router26Test {
    @Test fun measuredRoutes() = runBlocking {
        val app=RuntimeEnvironment.getApplication()
        val prefs=object : UserPrefs(app) {
            override var geminiApiKey="synthetic-first26"
            override var groqApiKey="synthetic-second26"
        }
        requireNotNull(prefs.currentChatHistoryScope())
        for (mode in listOf("local","cloud","hybrid","withdraw","fallback")) {
            prefs.remoteReasoning=true
            val packets=mutableListOf<String>()
            fun provider()=object : LlmProvider {
                override suspend fun generateResponse(prompt:String,systemInstruction:String?)=error("stream")
                override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                    packets.add(prompt+systemInstruction.orEmpty())
                    if (packets.size==1 && mode in setOf("withdraw","fallback")) {
                        if (mode=="withdraw") prefs.remoteReasoning=false
                        throw LlmException("429")
                    }
                    emit("Kabut tersusun dari tetesan air.")
                }
            }
            val brain=AiBrain(prefs,{provider()},{provider()},{_,_->provider()},{provider()})
            val router=TwoBrainRouter(brain,LocalCapabilityAdapter())
            val purpose="Jelaskan kabut tanpa percakapan lama"
            val hybrid=mode=="hybrid"
            val question=when(mode) {
                "local" -> "$purpose. Tanpa internet"
                "hybrid" -> "$purpose. Hasil lokal CH26OBS"
                else -> purpose
            }
            val response=router.routeAndExecute(question,app,"CH26HISTORY",if(hybrid) purpose else null)
            val calls=when(mode) { "local" -> 0; "fallback" -> 2; else -> 1 }
            check(packets.size==calls && response.providerInvocations==calls)
            check(packets.none { "CH26HISTORY" in it } && packets.none { "CH26OBS" in it } &&
                (!hybrid || packets.single().contains(purpose)))
            check(("tetesan" in response.content)==(mode in setOf("hybrid","cloud","fallback")))
            println("ROUTE26|$mode|$calls|"+packets.sumOf { it.toByteArray().size })
        }
    }
}
