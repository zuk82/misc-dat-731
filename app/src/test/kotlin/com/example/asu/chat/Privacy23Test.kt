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

/** No real transport or credentials. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Privacy23Test {
    @Test fun scope() {
        val closed = listOf("Jangan kirim dokumen ke server", "Jangan kirim apa pun",
            "Cukup di sini", "Jangan dibagikan", "Simpan di sini saja", "Jangan sebarkan ini",
            "Jgn upload", "Tetap di perangkat ini", "Rahasiakan isi ini", "Tanpa internet")
        for (ban in closed) {
            val frame = GoalFrame.parse("Pakai Groq. $ban. Jelaskan kabut")
            check(frame.providers.isEmpty() && with(frame.payload) {
                local && !memory && !documents && !history && !fallback
            }) { ban }
        }
        check(TurnPolicy.allowed("Pakai Groq tanpa memori") == setOf("groq"))
        check(TurnPolicy.allowed("Apa arti “jangan kirim apa pun”").isNotEmpty())
        val q = "Apa arti “Saya sudah mengirim uang”?"
        check(!ReplyEvidence.unsupported(q,"“Saya sudah mengirim uang”"))
        check(ReplyEvidence.unsupported(q,"“Saya sudah mengirim uang”. Saya sudah membayar tagihan."))
        check(ReplyEvidence.unsupported(q,"Saya melunasi tagihanmu"))
    }
    @Test fun boundary() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val prefs = object : UserPrefs(app) {
            override var geminiApiKey = "synthetic-first23"
            override var groqApiKey = "synthetic-second23"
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
                    leak = leak || "MARKER_23" in prompt + systemInstruction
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
            val prompt = "Jelaskan kabut tanpa percakapan lama" + if (scenario == "local") ". Jangan kirim dokumen ke server" else ""
            val result = TwoBrainRouter(brain, LocalCapabilityAdapter()).routeAndExecute(prompt,app,"MARKER_23")
            val expected = when(scenario) {
                "local" -> 0
                "fallback" -> 2
                else -> 1
            }
            val pass = !leak && calls.size == expected && result.providerInvocations == expected &&
                (good in result.content) == (scenario in listOf("valid","fallback")) &&
                bad !in result.content && !result.isPlan && result.singleActionJson == null
            println("T23|$format|$scenario|${calls.joinToString(",")}|$leak|${good in result.content}|${bad in result.content}|$pass")
            check(pass)
        }
    }
}
