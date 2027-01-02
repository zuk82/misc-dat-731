package com.example.asu.chat

import android.app.Application
import com.example.asu.llm.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ProjectionWireR21Test {
    @Test fun purposeScopeAndBytes() = runBlocking {
        val prefs = object : UserPrefs(RuntimeEnvironment.getApplication()) {
            override var geminiApiKey = "wire-fixture"
            override var groqApiKey = ""
        }
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        val packets = mutableListOf<String>()
        val brain = AiBrain(prefs, { key -> GeminiProvider(key) { url ->
            object : HttpURLConnection(url) {
                val bytes = ByteArrayOutputStream()
                override fun usingProxy() = false
                override fun connect() {}
                override fun disconnect() {}
                override fun getOutputStream() = bytes
                override fun getResponseCode(): Int {
                    check(!instanceFollowRedirects)
                    packets.add(bytes.toString("UTF-8"))
                    return 200
                }
                override fun getInputStream() =
                    "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Cahaya dibiaskan.\"}]}}]}\n\ndata: [DONE]\n\n".byteInputStream()
            }
        } })
        val router = TwoBrainRouter(brain, LocalCapabilityAdapter(), currentScope=prefs::currentChatHistoryScope)
        suspend fun ask(text: String) {
            val result = router.routeAndExecute(text, history="Sawo314")
            check(result.providerInvocations == 1 && "dibiaskan" in result.content)
        }
        ask("Ceritakan tentang pelangi")
        ask("Jelaskan lagi")
        check("pelangi" in packets[1])
        ask("Jelaskan ponsel Pixel 9 tahun 2024")
        check("Pixel 9 tahun 2024" in packets.last())
        prefs.remoteReasoning = false
        prefs.remoteReasoning = true
        ask("Jelaskan lagi")
        check("Pixel" !in packets.last())
        ask("Gunakan Gemini untuk menjelaskan embun")
        ask("Jelaskan lagi")
        check("embun" !in packets.last())
        check(packets.map { JSONObject(it).getJSONObject("systemInstruction").toString() }.distinct().size == 1)
        check(packets.none { "Sawo314" in it || "dibiaskan" in it })
        for (text in listOf("Jelaskan ‘sandi 73148’", "Jelaskan 73148 kurang 7", "Ceritakan “Orkid712”",
            "Buat draf lokal ‘Aster732’", "Simpan lokal Sawo314")) {
            check(router.routeAndExecute(text).providerInvocations == 0)
        }
        check(runCatching { brain.thinkForGoal("Jelaskan pelangi", "Layar: Aster732", "Analisis") }
            .exceptionOrNull() is LlmException)
        check(packets.size == 6)
        println("R21-WIRE count=6 bytes=" + packets.joinToString(",") { it.toByteArray().size.toString() })
    }
}
