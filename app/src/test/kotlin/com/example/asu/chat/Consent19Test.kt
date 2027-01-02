package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Consent19Test {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = object : UserPrefs(app) {
        override var geminiApiKey = "first19synthetic"
        override var groqApiKey = "second19synthetic"
    }

    @Test fun revokeAtEachAttemptAndPositiveControl() = runBlocking {
        requireNotNull(prefs.currentChatHistoryScope())
        for (withdraw in 0..4) {
            prefs.remoteReasoning = withdraw != 0
            val calls = mutableListOf<String>()
            fun fixture(label: String) = object : LlmProvider {
                override suspend fun generateResponse(prompt: String, systemInstruction: String?) = error("stream expected")
                override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                    calls.add(label)
                    check("PRIVATE_19" !in prompt + systemInstruction)
                    // R2 retains the positive control at the last authorized attempt.
                    if (calls.size < 2 || withdraw != 4) {
                        if (calls.size == withdraw) prefs.remoteReasoning = false
                        throw LlmException("429")
                    }
                    emit("Air membeku pada suhu rendah.")
                }
            }
            val brain = AiBrain(prefs, { fixture("first") }, { fixture("second") },
                { _, _ -> fixture("alternate") }, { fixture("last") })
            val reply = TwoBrainRouter(brain, LocalCapabilityAdapter()).routeAndExecute(
                "Jelaskan es tanpa menyertakan percakapan sebelumnya",app,"PRIVATE_19")
            check(calls == listOf("first","second").take(withdraw))
            check(reply.providerInvocations == calls.size)
            check(("Air membeku" in reply.content) == (withdraw == 4))
        }
    }

    @Test fun coldFlowCannotOutliveAuthorization() = runBlocking {
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        val brain = AiBrain(prefs)
        val meter = ProviderMeter()
        val first = brain.streamThink("Bahas es",meter=meter)
        prefs.remoteReasoning = false
        prefs.remoteReasoning = true
        check(runCatching { first.collect() }.isFailure)
        check(meter.usage.attempts == 0 && meter.usage.tokens == null && meter.usage.costUsd == null)
    }

    @Test fun countdownContinuationDoesNotCrossTickets() {
        var time = 0L
        val timer = Countdown { time }
        val owner = ExecutionControl.ticket(app)
        val ticket = owner.copy(owner="fixture")
        fun run(q: String) = timer.answer(ticket,requireNotNull(timer.match(q)),true)
        check("11 menit" in run("Pasang timer sebelas menit"))
        time += 61000
        check("11 menit 59 detik" in run("Tambahkan dua menit ke timer tadi"))
        check("Tidak ada" in timer.answer(ticket.copy(owner="other"),timer.match("cek timer")!!,true))
        check("dihentikan" in run("Batalkan timer Chat"))
        check("Tidak ada" in run("Cek timer"))
    }

    @Test fun revokeBetweenOpeningStreamAndWritingBody() = runBlocking {
        for (gemini in listOf(true,false)) for (stream in listOf(true,false)) for (revoke in listOf(true,false)) {
            var permitted = true
            val body = java.io.ByteArrayOutputStream()
            val guard = GuardedTransport({ url ->
                object : java.net.HttpURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                    override fun getOutputStream(): java.io.OutputStream {
                        if (revoke) permitted = false
                        return body
                    }
                    override fun getResponseCode() = 400
                    override fun getErrorStream() = "synthetic".byteInputStream()
                }
            }) { check(permitted) }
            val provider: LlmProvider = if (gemini) GeminiProvider("synthetic",guard) else GroqProvider("synthetic",guard)
            runCatching {
                if (stream) provider.streamResponse("MARKER19",null).collect()
                else provider.generateResponse("MARKER19",null)
            }
            check(if (revoke) !permitted && body.size()==0 else "MARKER19" in body.toString())
        }
    }
    @Test fun independentAndCorrectedGoals() {
        check(DeviceRequest.parse("Buka Galeri dan aplikasi Musik")?.next == "Musik")
        check(DeviceRequest.parse("Buka Galeri dan jangan buka Musik") == null)
        check(LocalGoal.parse("Kirim ya")?.capability == "missing")
        check(LocalGoal.parse("Catat beli apel")?.value == "beli apel")
        check(ReplyEvidence.statusInquiry("Pembayaran sudah masuk belum?"))
        check(!ReplyEvidence.statusInquiry("Apa arti terkirim?"))
    }
}
