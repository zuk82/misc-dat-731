package com.example.asu.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorLargeTest {
    @Test
    fun largeTextIsNotTruncatedAtFourKilobytes() {
        val text = "kata biasa ".repeat(3_000) // ~33 KB
        val out = Redactor.redactLarge(text)
        assertTrue(out.length > 30_000)
    }

    @Test
    fun secretsFarBeyondFirstChunkAreStillRedacted() {
        val filler = "baris biasa tanpa rahasia\n".repeat(600) // ~15 KB
        val text = filler + "password: rahasiaSuper123\n" + filler + "Bearer abcDEF123456token\n"
        val out = Redactor.redactLarge(text)
        assertFalse(out.contains("rahasiaSuper123"))
        assertFalse(out.contains("abcDEF123456token"))
        assertTrue(out.length > 25_000)
    }

    @Test
    fun smallTextBehavesLikeRedact() {
        val text = "email saya a@b.com dan password: x123"
        assertTrue(Redactor.redactLarge(text) == Redactor.redact(text))
    }

    @Test
    fun hardCapIsApplied() {
        val out = Redactor.redactLarge("kata ".repeat(200_000), maxChars = 50_000)
        assertTrue(out.length <= 50_000)
    }
}
