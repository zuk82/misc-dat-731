package com.example.asu.llm

import java.io.PushbackReader
import java.io.Reader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedLlmResponseReaderTest {
    @Test
    fun successfulResponseIsAcceptedAtTheExactLimit() {
        assertEquals("safe", BoundedLlmResponseReader.readOrThrow(StringReader("safe"), "Test", 4))
    }

    @Test
    fun oversizedResponseIsRejectedAfterOnlyOneOverflowCharacterIsRead() {
        val source = "x".repeat(10_000)
        var consumed = 0
        val reader = object : Reader() {
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                if (consumed >= source.length) return -1
                val count = minOf(length, source.length - consumed)
                source.toCharArray(buffer, offset, consumed, consumed + count)
                consumed += count
                return count
            }

            override fun close() = Unit
        }

        var failure: LlmException? = null
        try {
            BoundedLlmResponseReader.readOrThrow(reader, "Test", 128)
        } catch (error: LlmException) {
            failure = error
        }

        assertTrue(failure?.message.orEmpty().contains("safety limit"))
        assertEquals(129, consumed)
    }

    @Test
    fun errorPrefixReadStopsAtItsConfiguredLimit() {
        val source = "diagnostic".repeat(1_000)
        var consumed = 0
        val reader = object : Reader() {
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                if (consumed >= source.length) return -1
                val count = minOf(length, source.length - consumed)
                source.toCharArray(buffer, offset, consumed, consumed + count)
                consumed += count
                return count
            }

            override fun close() = Unit
        }

        assertEquals(source.take(64), BoundedLlmResponseReader.readPrefix(reader, 64))
        assertEquals(64, consumed)
    }

    @Test
    fun sseLineReaderHandlesCrLfAndRejectsAnOversizedLine() {
        val reader = PushbackReader(StringReader("data: one\rdata: two\r\ndata: three\n"), 1)
        assertEquals("data: one", BoundedLlmResponseReader.readSseLine(reader, "Test", 16))
        assertEquals("data: two", BoundedLlmResponseReader.readSseLine(reader, "Test", 16))
        assertEquals("data: three", BoundedLlmResponseReader.readSseLine(reader, "Test", 16))
        assertEquals(null, BoundedLlmResponseReader.readSseLine(reader, "Test", 16))

        var failure: LlmException? = null
        try {
            BoundedLlmResponseReader.readSseLine(PushbackReader(StringReader("123456"), 1), "Test", 5)
        } catch (error: LlmException) {
            failure = error
        }
        assertTrue(failure?.message.orEmpty().contains("SSE line"))
    }

    @Test
    fun streamLimitRejectsAnOversizedTotalStream() {
        var failure: LlmException? = null
        try {
            BoundedLlmResponseReader.enforceStreamLimit(
                "Test",
                BoundedLlmResponseReader.MAX_STREAM_CHARS + 1
            )
        } catch (error: LlmException) {
            failure = error
        }
        assertTrue(failure?.message.orEmpty().contains("stream exceeded"))
    }
}
