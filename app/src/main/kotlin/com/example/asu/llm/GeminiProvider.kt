package com.example.asu.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.example.asu.policy.Redactor
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class GeminiProvider(
    private val apiKey: String,
    private val connectionFactory: (URL) -> HttpURLConnection = { url -> url.openConnection() as HttpURLConnection }
) : LlmProvider {

    init {
        if (apiKey.isNotBlank()) {
            Redactor.registerSecret(apiKey)
        }
    }

    private val model = "gemini-2.5-flash"

    override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = withContext(Dispatchers.IO) {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        
        (connectionFactory as? GuardedTransport)?.check()
        val conn = connectionFactory(url)
        conn.instanceFollowRedirects = false
        if (conn.url.toExternalForm() != url.toExternalForm()) {
            conn.disconnect()
            throw LlmException("Tujuan penyedia berubah.")
        }
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", apiKey)
        conn.connectTimeout = 15000
        conn.readTimeout = 30000

        val payload = buildPayload(prompt, systemInstruction)

        try {
            (connectionFactory as? GuardedTransport)?.check()
            writeAuthorized(conn, payload.toString(), connectionFactory as? GuardedTransport)

            (connectionFactory as? GuardedTransport)?.check()
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val errorStream = conn.errorStream ?: throw LlmException("Gemini HTTP $responseCode")
                val errorText = InputStreamReader(errorStream, Charsets.UTF_8).use { reader ->
                    BoundedLlmResponseReader.readPrefix(reader, BoundedLlmResponseReader.MAX_ERROR_CHARS)
                }
                val safeErr = Redactor.redact(errorText.take(150))
                throw LlmException("Gemini Error: $responseCode - $safeErr")
            }

            val responseText = InputStreamReader(conn.inputStream, Charsets.UTF_8).use { reader ->
                BoundedLlmResponseReader.readOrThrow(reader, "Gemini")
            }
            val jsonResponse = JSONObject(responseText)
            val candidates = jsonResponse.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                if (parts != null && parts.length() > 0) {
                    return@withContext parts.getJSONObject(0).optString("text", "")
                }
            }
            throw LlmException("Gemini tidak mengembalikan teks.")
        } finally {
            conn.disconnect()
        }
    }

    override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> =
        stream(prompt, systemInstruction, jsonMode = false)

    override fun streamJsonResponse(prompt: String, systemInstruction: String?): Flow<String> =
        stream(prompt, systemInstruction, jsonMode = true)

    private fun stream(prompt: String, systemInstruction: String?, jsonMode: Boolean): Flow<String> = flow {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")

        (connectionFactory as? GuardedTransport)?.check()
        val conn = connectionFactory(url)
        conn.instanceFollowRedirects = false
        if (conn.url.toExternalForm() != url.toExternalForm()) {
            conn.disconnect()
            throw LlmException("Tujuan penyedia berubah.")
        }
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", apiKey)
        conn.connectTimeout = 15000
        conn.readTimeout = 30000

        val payload = buildPayload(prompt, systemInstruction, jsonMode)

        try {
            (connectionFactory as? GuardedTransport)?.check()
            writeAuthorized(conn, payload.toString(), connectionFactory as? GuardedTransport)

            (connectionFactory as? GuardedTransport)?.check()
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val errorStream = conn.errorStream ?: throw LlmException("Gemini HTTP $responseCode")
                val errorText = InputStreamReader(errorStream, Charsets.UTF_8).use { reader ->
                    BoundedLlmResponseReader.readPrefix(reader, BoundedLlmResponseReader.MAX_ERROR_CHARS)
                }
                val safeErr = Redactor.redact(errorText.take(150))
                throw LlmException("Gemini Error: $responseCode - $safeErr")
            }

            java.io.PushbackReader(BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)), 1).use { reader ->
                var streamChars = 0L
                var line = BoundedLlmResponseReader.readSseLine(reader, "Gemini")
                while (line != null) {
                    (connectionFactory as? GuardedTransport)?.check()
                    streamChars += line.length.toLong() + 1L
                    BoundedLlmResponseReader.enforceStreamLimit("Gemini", streamChars)
                    val trimmed = line.trim()
                    if (trimmed.startsWith("data:")) {
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isNotBlank()) {
                            // Keep parsing recovery separate from emit: collector cancellation must escape.
                            val chunk = try {
                                val json = JSONObject(data)
                                val candidates = json.optJSONArray("candidates")
                                val parts = if (candidates != null && candidates.length() > 0) {
                                    candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                                } else null
                                if (parts != null && parts.length() > 0) {
                                    parts.getJSONObject(0).optString("text", "")
                                } else ""
                            } catch (_: Exception) {
                                ""
                            }
                            if (chunk.isNotEmpty()) emit(chunk)
                        }
                    }
                    line = BoundedLlmResponseReader.readSseLine(reader, "Gemini")
                }
            }
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun buildPayload(
        prompt: String,
        systemInstruction: String?,
        jsonMode: Boolean = false
    ): JSONObject {
        return JSONObject().apply {
            if (jsonMode) {
                put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            }
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }))
            if (!systemInstruction.isNullOrBlank()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                })
            }
        }
    }
}
