package com.example.asu.llm

import android.content.Context
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * (M-2) Pesan kegagalan LLM harus membedakan tiga keadaan: konfigurasi tidak tersedia,
 * kegagalan permintaan provider, dan fallback yang benar-benar dicoba. Kunci Gemini yang
 * tidak ada tidak boleh dilaporkan sebagai "Gemini gagal".
 */
class AiBrainFallbackMessageTest {

    private fun createMockPrefs(gemini: String = "", groq: String = ""): UserPrefs {
        val prefsMap = mutableMapOf<String, Any>()
        val sharedPrefs = Proxy.newProxyInstance(
            android.content.SharedPreferences::class.java.classLoader,
            arrayOf(android.content.SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> {
                    val key = args[0] as String
                    val defaultVal = args.getOrNull(1) as? String
                    prefsMap[key] as? String ?: defaultVal
                }
                "getBoolean" -> {
                    val key = args[0] as String
                    val defaultVal = args.getOrNull(1) as? Boolean ?: false
                    prefsMap[key] as? Boolean ?: defaultVal
                }
                "contains" -> prefsMap.containsKey(args[0] as String)
                else -> null
            }
        } as android.content.SharedPreferences

        val mockCtx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences = sharedPrefs
        }

        return object : UserPrefs(mockCtx) {
            override var geminiApiKey: String = gemini
            override var groqApiKey: String = groq
        }
    }

    private fun failingProvider(message: String) = object : LlmProvider {
        override suspend fun generateResponse(prompt: String, systemInstruction: String?): String =
            throw LlmException(message)

        override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
            throw LlmException(message)
        }
    }

    private fun failureOf(block: suspend () -> Unit): String {
        return try {
            runBlocking { block() }
            throw AssertionError("Kegagalan LLM diharapkan, tetapi tidak ada exception")
        } catch (e: LlmException) {
            e.message.orEmpty()
        }
    }

    @Test
    fun missingGeminiKeyNeverClaimsGeminiFailed() {
        val message = failureOf {
            AiBrain(
                prefs = createMockPrefs(gemini = "", groq = "gq"),
                groqProviderFactory = { failingProvider("Groq Error: 429 - rate limit") },
                groqRateLimitFallbackFactory = { _, _ -> failingProvider("Groq Error: 429 - rate limit") }
            ).think("halo")
        }
        assertTrue(
            "Kunci Gemini yang tidak ada harus dilaporkan sebagai konfigurasi, pesan=$message",
            message.contains("Gemini belum dikonfigurasi")
        )
        assertFalse(
            "Tidak boleh mengklaim Gemini gagal, pesan=$message",
            message.contains("Gemini yang tersedia juga gagal")
        )
    }

    @Test
    fun configuredGeminiFallbackFailureReportsBothProviders() {
        val message = failureOf {
            AiBrain(
                prefs = createMockPrefs(gemini = "gk", groq = "gq"),
                geminiProviderFactory = { failingProvider("Gemini Error: 429 - quota") },
                groqProviderFactory = { failingProvider("Groq Error: 429 - rate limit") },
                groqRateLimitFallbackFactory = { _, _ -> failingProvider("Groq Error: 429 - rate limit") },
                geminiRateLimitFallbackFactory = { failingProvider("Gemini Error: 503 - unavailable") }
            ).think("halo")
        }
        assertTrue(
            "Kegagalan Gemini yang benar-benar dicoba harus dilaporkan, pesan=$message",
            message.contains("Gemini yang tersedia juga gagal")
        )
    }

    @Test
    fun missingKeysReportConfigurationInsteadOfProviderFailure() {
        val message = failureOf {
            AiBrain(prefs = createMockPrefs(gemini = "", groq = "")).think("halo")
        }
        assertTrue("pesan=$message", message.contains("API Key kosong"))
        assertFalse("pesan=$message", message.contains("Gemini gagal"))
    }

    @Test
    fun realGeminiRequestFailureIsReportedAsRequestFailure() {
        val message = failureOf {
            AiBrain(
                prefs = createMockPrefs(gemini = "gk", groq = ""),
                geminiProviderFactory = { failingProvider("Gemini Error: 400 - API key not valid") }
            ).think("halo")
        }
        assertTrue("pesan=$message", message.contains("Gemini Error: 400"))
        assertFalse(
            "Kegagalan permintaan bukan masalah konfigurasi, pesan=$message",
            message.contains("belum dikonfigurasi")
        )
    }
}
