package com.example.asu.llm

import java.io.PushbackReader
import java.io.Reader

/**
 * Bounds provider response reads before JSON/SSE parsing.
 *
 * Oversized successful responses are rejected rather than truncated, because a
 * partial JSON body must never be presented as a complete model response.
 */
internal object BoundedLlmResponseReader {
    const val MAX_RESPONSE_CHARS = 1_000_000
    const val MAX_ERROR_CHARS = 4_096
    const val MAX_STREAM_CHARS = 1_000_000L
    const val MAX_SSE_LINE_CHARS = 256_000

    private const val READ_BUFFER_CHARS = 8 * 1024

    fun readOrThrow(
        reader: Reader,
        provider: String,
        maxChars: Int = MAX_RESPONSE_CHARS
    ): String {
        require(maxChars >= 0) { "maxChars must not be negative" }
        val output = StringBuilder(minOf(maxChars, READ_BUFFER_CHARS))
        val buffer = CharArray(minOf(maxChars + 1, READ_BUFFER_CHARS).coerceAtLeast(1))

        while (true) {
            val remainingIncludingOverflowProbe = maxChars - output.length + 1
            val count = reader.read(buffer, 0, minOf(buffer.size, remainingIncludingOverflowProbe))
            if (count < 0) break
            if (count == 0) {
                val next = reader.read()
                if (next < 0) break
                output.append(next.toChar())
            } else {
                output.append(buffer, 0, count)
            }
            if (output.length > maxChars) {
                throw LlmException("$provider response exceeded the $maxChars-character safety limit.")
            }
        }
        return output.toString()
    }

    /** Reads only a bounded prefix for a short, sanitized HTTP error diagnostic. */
    fun readPrefix(reader: Reader, maxChars: Int): String {
        require(maxChars >= 0) { "maxChars must not be negative" }
        if (maxChars == 0) return ""

        val output = StringBuilder(minOf(maxChars, READ_BUFFER_CHARS))
        val buffer = CharArray(minOf(maxChars, READ_BUFFER_CHARS))
        while (output.length < maxChars) {
            val count = reader.read(buffer, 0, minOf(buffer.size, maxChars - output.length))
            if (count < 0) break
            if (count == 0) {
                val next = reader.read()
                if (next < 0) break
                output.append(next.toChar())
            } else {
                output.append(buffer, 0, count)
            }
        }
        return output.toString()
    }

    /** Reads one SSE line without allowing BufferedReader.readLine() to allocate without a bound. */
    fun readSseLine(reader: PushbackReader, provider: String, maxChars: Int = MAX_SSE_LINE_CHARS): String? {
        require(maxChars >= 0) { "maxChars must not be negative" }
        val line = StringBuilder(minOf(maxChars, 256))
        while (true) {
            val next = reader.read()
            if (next < 0) return if (line.isEmpty()) null else line.toString()
            if (next == '\n'.code) return line.toString()
            if (next == '\r'.code) {
                val following = reader.read()
                if (following >= 0 && following != '\n'.code) reader.unread(following)
                return line.toString()
            }
            if (line.length >= maxChars) {
                throw LlmException("$provider SSE line exceeded the $maxChars-character safety limit.")
            }
            line.append(next.toChar())
        }
    }

    fun enforceStreamLimit(provider: String, consumedChars: Long) {
        if (consumedChars > MAX_STREAM_CHARS) {
            throw LlmException("$provider stream exceeded the $MAX_STREAM_CHARS-character safety limit.")
        }
    }
}
