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

class GroqProvider(
    private val apiKey: String,
    private val connectionFactory: (URL) -> HttpURLConnection = { url -> url.openConnection() as HttpURLConnection },
    private val model: String = DEFAULT_MODEL
) : LlmProvider {

    init {
        if (apiKey.isNotBlank()) {
            Redactor.registerSecret(apiKey)
        }
    }

    override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = withContext(Dispatchers.IO) {
        val url = URL("https://api.groq.com/openai/v1/chat/completions")
        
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
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.connectTimeout = 15000
        conn.readTimeout = 30000

        val payload = buildPayload(prompt, systemInstruction, stream = false)

        try {
            (connectionFactory as? GuardedTransport)?.check()
            writeAuthorized(conn, payload.toString(), connectionFactory as? GuardedTransport)

            (connectionFactory as? GuardedTransport)?.check()
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val errorStream = conn.errorStream ?: throw LlmException("Groq HTTP $responseCode")
                val errorText = InputStreamReader(errorStream, Charsets.UTF_8).use { reader ->
                    BoundedLlmResponseReader.readPrefix(reader, BoundedLlmResponseReader.MAX_ERROR_CHARS)
                }
                val safeErr = Redactor.redact(errorText.take(150))
                throw LlmException("Groq Error: $responseCode - $safeErr")
            }

            val responseText = InputStreamReader(conn.inputStream, Charsets.UTF_8).use { reader ->
                BoundedLlmResponseReader.readOrThrow(reader, "Groq")
            }
            val jsonResponse = JSONObject(responseText)
            val choices = jsonResponse.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val message = choices.getJSONObject(0).optJSONObject("message")
                val content = message?.optString("content", "") ?: ""
                if (content.isNotBlank()) return@withContext content
            }
            throw LlmException("Groq tidak mengembalikan teks.")
        } finally {
            conn.disconnect()
        }
    }

    override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> =
        stream(prompt, systemInstruction, jsonMode = false)

    override fun streamJsonResponse(prompt: String, systemInstruction: String?): Flow<String> =
        stream(prompt, systemInstruction, jsonMode = true)

    private fun stream(prompt: String, systemInstruction: String?, jsonMode: Boolean): Flow<String> = flow {
        val url = URL("https://api.groq.com/openai/v1/chat/completions")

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
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.connectTimeout = 15000
        conn.readTimeout = 30000

        val payload = buildPayload(prompt, systemInstruction, stream = true, jsonMode = jsonMode)

        try {
            (connectionFactory as? GuardedTransport)?.check()
            writeAuthorized(conn, payload.toString(), connectionFactory as? GuardedTransport)

            (connectionFactory as? GuardedTransport)?.check()
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val errorStream = conn.errorStream ?: throw LlmException("Groq HTTP $responseCode")
                val errorText = InputStreamReader(errorStream, Charsets.UTF_8).use { reader ->
                    BoundedLlmResponseReader.readPrefix(reader, BoundedLlmResponseReader.MAX_ERROR_CHARS)
                }
                val safeErr = Redactor.redact(errorText.take(150))
                throw LlmException("Groq Error: $responseCode - $safeErr")
            }

            var completionMarkerReceived = false
            java.io.PushbackReader(BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)), 1).use { reader ->
                var streamChars = 0L
                var line = BoundedLlmResponseReader.readSseLine(reader, "Groq")
                while (line != null) {
                    (connectionFactory as? GuardedTransport)?.check()
                    streamChars += line.length.toLong() + 1L
                    BoundedLlmResponseReader.enforceStreamLimit("Groq", streamChars)
                    val trimmed = line.trim()
                    if (trimmed.startsWith("data:")) {
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") {
                            completionMarkerReceived = true
                            break
                        }
                        if (data.isNotBlank()) {
                            // Keep parsing recovery separate from emit: collector cancellation must escape.
                            val chunk = try {
                                val json = JSONObject(data)
                                val choices = json.optJSONArray("choices")
                                if (choices != null && choices.length() > 0) {
                                    val delta = choices.getJSONObject(0).optJSONObject("delta")
                                    delta?.optString("content", "") ?: ""
                                } else ""
                            } catch (_: Exception) {
                                ""
                            }
                            if (chunk.isNotEmpty()) emit(chunk)
                        }
                    }
                    line = BoundedLlmResponseReader.readSseLine(reader, "Groq")
                }
            }
            if (!completionMarkerReceived) {
                throw LlmException("Groq stream ended before the [DONE] completion marker.")
            }
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun buildPayload(
        prompt: String,
        systemInstruction: String?,
        stream: Boolean,
        jsonMode: Boolean = false
    ): JSONObject {
        val messages = JSONArray().apply {
            if (!systemInstruction.isNullOrBlank()) {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemInstruction)
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            })
        }

        return JSONObject().apply {
            put("model", model)
            put("messages", messages)
            if (jsonMode) put("response_format", JSONObject().put("type", "json_object"))
            put("temperature", 0.7)
            if (stream) {
                put("stream", true)
            }
        }
    }
    companion object {
        const val DEFAULT_MODEL = "openai/gpt-oss-120b"
        const val RATE_LIMIT_FALLBACK_MODEL = "openai/gpt-oss-20b"
    }

}
