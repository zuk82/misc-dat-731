package com.example.asu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLoggerTest {
    @Test
    fun formatContainsThreadDeviceAndStackTrace() {
        val text = CrashLogger.format("main", IllegalStateException("Migration didn't properly handle: memory_facts"), 0L, "Samsung SM-G960F, Android 10 (API 29), com.example.asu")
        // O4/O5 retire V4's requirement to persist raw device and exception data.
        assertTrue(text.contains("CRASH"))
        assertTrue(text.contains("STATE"))
        for (privatePart in listOf("main","Samsung","memory_facts","Migration","CrashLoggerTest"))
            assertFalse(text.contains(privatePart))
    }

    @Test
    fun secretsInsideTheMessageAreRedacted() {
        val text = CrashLogger.format("main", RuntimeException("gagal login password: rahasia123 ke server"), 0L, "hp")
        assertFalse(text.contains("rahasia123"))
    }

    @Test
    fun trimKeepsTheNewestPartWithinTheLimit() {
        assertEquals("abc", CrashLogger.trim("abc", 10))
        assertEquals("cdef", CrashLogger.trim("abcdef", 4))
        assertEquals(CrashLogger.MAX_BYTES, CrashLogger.trim("x".repeat(CrashLogger.MAX_BYTES * 2), CrashLogger.MAX_BYTES).length)
    }
}
