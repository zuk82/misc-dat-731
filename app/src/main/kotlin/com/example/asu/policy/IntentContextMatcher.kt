package com.example.asu.policy

import java.util.Locale

/**
 * Pencocok konteks intent yang dipakai bersama oleh approval classifier dan planner.
 * Negasi hanya membatalkan intent pada klausa yang sama; klausa positif setelah batas
 * kalimat/konjungsi tetap dapat dikenali.
 */
internal object IntentContextMatcher {
    private val negatedIntent = Regex(
        """\b(jangan|tidak|bukan|belum|tanpa|no|never|not|dont|cant|cannot|wont|doesnt|didnt|without)\b(?:\s+[\p{L}\p{N}]+){0,3}\s*$"""
    )
    private val clauseBoundary = Regex("""[.!?;,]|\b(?:but|tapi|tetapi|namun|and|dan)\b""")

    fun normalize(value: String): String =
        maskQuoted(value)
            .lowercase(Locale.ROOT)
            .replace("don't", "dont")
            .replace("can't", "cant")
            .replace("won't", "wont")
            .replace("doesn't", "doesnt")
            .replace("didn't", "didnt")
            .replace(Regex("[^\\p{L}\\p{N}.!?;,]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    /** Quoted text is user payload, not an instruction for the policy engine. */
    fun maskQuoted(value: String): String = QuotedContent.mask(value)

    fun hasPositiveIntent(context: String, verbs: String, objects: String): Boolean {
        val pattern = Regex(
            """\b(?:$verbs)\b(?:\s+[\p{L}\p{N}]+){0,5}\s+\b(?:$objects)\b"""
        )
        return hasPositiveMatch(normalize(context), pattern)
    }

    fun hasPositiveKeyword(context: String, keywords: String): Boolean {
        val pattern = Regex("""\b(?:$keywords)\b""")
        return hasPositiveMatch(normalize(context), pattern)
    }

    private val affirmativeReminder = Regex(
        """\b(?:jangan|dont|do\s+not)\s+(?:lupa|forget)(?:\s+(?:to|untuk))?(?:\s+(?:segera|please|ya|nanti|quickly|now))?\s*$"""
    )

    private fun hasPositiveMatch(context: String, pattern: Regex): Boolean =
        pattern.findAll(context).any { match ->
            val prefix = context.substring(0, match.range.first)
            val boundary = clauseBoundary.findAll(prefix).lastOrNull()?.range?.last ?: -1
            val localPrefix = prefix.substring(boundary + 1).trim()
            val isNegated = negatedIntent.containsMatchIn(localPrefix)
            val isAffirmativeReminder = affirmativeReminder.containsMatchIn(localPrefix)
            !isNegated || isAffirmativeReminder
        }
}
