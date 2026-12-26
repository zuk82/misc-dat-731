package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityTextMatcherTest {
    @Test
    fun normalizesCaseWhitespaceAndTypographicApostrophes() {
        assertEquals("don't stop", AccessibilityTextMatcher.normalize("  DON’T   STOP  "))
        assertEquals("user's menu", AccessibilityTextMatcher.normalize("Userʼs\tMenu"))
    }

    @Test
    fun preservesPunctuationOtherThanApostropheVariants() {
        assertEquals("save & continue!", AccessibilityTextMatcher.normalize("Save & Continue!"))
        assertEquals("", AccessibilityTextMatcher.normalize(" \n\t "))
    }
}
