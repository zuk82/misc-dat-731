package com.example.asu.llm

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

private class RecordingHttpURLConnection(
    url: URL,
    private val responseBody: String
) : HttpURLConnection(url) {
    private val requestBytes = ByteArrayOutputStream()
    var doOutputAtWrite: Boolean? = null
        private set

    val requestBody: String
        get() = requestBytes.toString("UTF-8")

    override fun connect() = Unit

    override fun disconnect() = Unit

    override fun usingProxy(): Boolean = false

    override fun getOutputStream(): OutputStream {
        doOutputAtWrite = doOutput
        return requestBytes
    }

    override fun getInputStream(): InputStream =
        ByteArrayInputStream(responseBody.toByteArray(Charsets.UTF_8))

    override fun getResponseCode(): Int = 200
}

class LlmProviderHttpTest {
    @Test
    fun substitutedEndpointNeverReceivesBody() = runBlocking {
        val connection = RecordingHttpURLConnection(URL("https://example.org/changed"), "")
        val failure = runCatching { GeminiProvider("fixture") { connection }.generateResponse("private") }
        assertTrue(failure.exceptionOrNull() is LlmException)
        assertEquals("", connection.requestBody)
        assertEquals(null, connection.doOutputAtWrite)
    }

    @Test
    fun geminiGenerateContentEnablesOutputBeforeWritingJson() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"),
            """{"candidates":[{"content":{"parts":[{"text":"Gemini reply"}]}}]}"""
        )
        val provider = GeminiProvider("test-key", connectionFactory = { connection })

        assertEquals("Gemini reply", provider.generateResponse("hello"))
        assertEquals(true, connection.doOutputAtWrite)
        assertEquals("POST", connection.requestMethod)
        assertTrue(connection.requestBody.contains("\"text\":\"hello\""))
    }

    @Test
    fun geminiStreamingEnablesOutputBeforeWritingJson() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse"),
            """data: {"candidates":[{"content":{"parts":[{"text":"Gemini stream"}]}}]}

"""
        )
        val provider = GeminiProvider("test-key", connectionFactory = { connection })

        assertEquals(listOf("Gemini stream"), provider.streamResponse("hello").toList())
        assertEquals(true, connection.doOutputAtWrite)
        assertEquals("POST", connection.requestMethod)
        assertTrue(connection.requestBody.contains("\"text\":\"hello\""))
    }

    @Test
    fun groqChatCompletionEnablesOutputBeforeWritingJson() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://api.groq.com/openai/v1/chat/completions"),
            """{"choices":[{"message":{"content":"Groq reply"}}]}"""
        )
        val provider = GroqProvider("test-key", connectionFactory = { connection })

        assertEquals("Groq reply", provider.generateResponse("hello"))
        assertEquals(true, connection.doOutputAtWrite)
        assertEquals("POST", connection.requestMethod)
        assertTrue(connection.requestBody.contains("\"content\":\"hello\""))
    }

    @Test
    fun groqStreamingRejectsEndOfFileWithoutDoneMarker() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://api.groq.com/openai/v1/chat/completions"),
            """data: {"choices":[{"delta":{"content":"partial Groq response"}}]}

"""
        )
        val provider = GroqProvider("test-key", connectionFactory = { connection })

        var failure: LlmException? = null
        try {
            provider.streamResponse("hello").toList()
        } catch (e: LlmException) {
            failure = e
        }

        assertNotNull("An SSE EOF without [DONE] must not be treated as success", failure)
        assertTrue(failure!!.message!!.contains("[DONE]"))
    }

    @Test
    fun groqStreamingEnablesOutputBeforeWritingJson() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://api.groq.com/openai/v1/chat/completions"),
            """data: {"choices":[{"delta":{"content":"Groq stream"}}]}

data: [DONE]

"""
        )
        val provider = GroqProvider("test-key", connectionFactory = { connection })

        assertEquals(listOf("Groq stream"), provider.streamResponse("hello").toList())
        assertEquals(true, connection.doOutputAtWrite)
        assertEquals("POST", connection.requestMethod)
        assertTrue(connection.requestBody.contains("\"content\":\"hello\""))
    }
    @Test
    fun geminiRejectsOversizedJsonResponseInsteadOfParsingATruncatedBody() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"),
            """{"candidates":[]}""" + "x".repeat(BoundedLlmResponseReader.MAX_RESPONSE_CHARS + 1)
        )
        val provider = GeminiProvider("test-key", connectionFactory = { connection })

        var failure: LlmException? = null
        try {
            provider.generateResponse("hello")
        } catch (error: LlmException) {
            failure = error
        }

        assertNotNull(failure)
        assertTrue(failure!!.message.orEmpty().contains("safety limit"))
    }

    @Test
    fun groqRejectsOversizedJsonResponseInsteadOfParsingATruncatedBody() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://api.groq.com/openai/v1/chat/completions"),
            """{"choices":[]}""" + "x".repeat(BoundedLlmResponseReader.MAX_RESPONSE_CHARS + 1)
        )
        val provider = GroqProvider("test-key", connectionFactory = { connection })

        var failure: LlmException? = null
        try {
            provider.generateResponse("hello")
        } catch (error: LlmException) {
            failure = error
        }

        assertNotNull(failure)
        assertTrue(failure!!.message.orEmpty().contains("safety limit"))
    }

    @Test
    fun geminiStreamingRejectsAnOversizedSseLine() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse"),
            "data: " + "x".repeat(BoundedLlmResponseReader.MAX_SSE_LINE_CHARS + 1) + "\n"
        )
        val provider = GeminiProvider("test-key", connectionFactory = { connection })

        var failure: LlmException? = null
        try {
            provider.streamResponse("hello").toList()
        } catch (error: LlmException) {
            failure = error
        }

        assertNotNull(failure)
        assertTrue(failure!!.message.orEmpty().contains("SSE line"))
    }

    @Test
    fun groqStreamingRejectsAnOversizedSseLine() = runBlocking {
        val connection = RecordingHttpURLConnection(
            URL("https://api.groq.com/openai/v1/chat/completions"),
            "data: " + "x".repeat(BoundedLlmResponseReader.MAX_SSE_LINE_CHARS + 1) + "\n"
        )
        val provider = GroqProvider("test-key", connectionFactory = { connection })

        var failure: LlmException? = null
        try {
            provider.streamResponse("hello").toList()
        } catch (error: LlmException) {
            failure = error
        }

        assertNotNull(failure)
        assertTrue(failure!!.message.orEmpty().contains("SSE line"))
    }

}
