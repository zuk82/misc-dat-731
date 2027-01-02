package com.example.asu.chat

import org.junit.Assert.*
import org.junit.Test

class LinkSequenceTest {
    private val a = "Mohon buka tautan https://example.invalid/A melalui dev.one"
    private val b = "bukakan https://example.invalid/B dengan dev.two"
    private val c = "buka https://example.invalid/C via dev.three"

    @Test fun missingAppOnlyUsesNamedVisibleFallback() {
        val plan = "$a, jika tidak tersedia pakai https://example.invalid/D via dev.four lalu $b"
        assertEquals("dev.four", LinkSequence.resolve(plan) { it.pkg == "dev.four" }!!.first().pkg)
        assertEquals("dev.one", LinkSequence.resolve(plan) { true }!!.first().pkg)
        assertNull(LinkSequence.resolve(plan) { false })
        assertNull(LinkSequence.resolve(plan.replace("/D", "/B")) { true })
    }
    @Test fun orderAndCasePreserved() {
        val plan = requireNotNull(LinkSequence.parse("$a, kemudian $b setelah itu $c"))
        assertEquals(listOf("dev.one", "dev.two", "dev.three"), plan.map { it.pkg })
        assertEquals(listOf("A", "B", "C"), plan.map { it.target.substringAfterLast('/') })
    }

    @Test fun malformedOrConflictingInstructionsNeverCreatePartialPlans() {
        for (input in listOf("$a lalu $a", "$a lalu buka https://example.invalid/A via dev.two",
            "$a lalu buka https://example.invalid/private/../B via dev.two", "$a kemudian $b lalu $c lalu $a", "$a lalu jangan $b",
            "$a lalu buka aplikasi dev.two", "$a lalu $b dan kirim", "katanya $a lalu $b",
            "$a lalu buka https://example.invalid/B", "$a lalu buka file:///todo via dev.two")) {
            assertNull(input, LinkSequence.parse(input))
        }
    }
}
