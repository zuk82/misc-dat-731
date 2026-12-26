package com.example.asu.executor

/**
 * Shared normalization for matching visible accessibility text.
 *
 * Kept pure so text matching behavior can be tested without Android nodes.
 */
internal object AccessibilityTextMatcher {
    private val whitespaceRegex = Regex("\\s+")

    fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace('’', '\'').replace('‘', '\'').replace('ʼ', '\'').replace('`', '\'')
            .replace(whitespaceRegex, " ")
            .trim()
}
