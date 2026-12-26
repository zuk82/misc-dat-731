package com.example.asu.policy

/**
 * Isolates user-supplied quoted data from instructions.
 *
 * Quoted text can be a message body, an example, a filename, a search term or a
 * translation source. It is never an executable instruction for the local
 * classifier, planner or approval policy.
 */
internal data class QuotedSegment(
    val content: String,
    val start: Int,
    val end: Int,
    val closed: Boolean
)

internal object QuotedContent {
    private val pairs = mapOf(
        '"' to '"',
        '\'' to '\'',
        '“' to '”',
        '‘' to '’',
        '«' to '»',
        '„' to '“',
        '「' to '」',
        '『' to '』'
    )

    fun segments(text: String): List<QuotedSegment> {
        val result = mutableListOf<QuotedSegment>()
        var index = 0
        while (index < text.length) {
            val opener = text[index]
            val closer = pairs[opener]
            if (closer == null || !canOpen(text, index, opener)) {
                index++
                continue
            }
            var cursor = index + 1
            var escaped = false
            var end = -1
            while (cursor < text.length) {
                val char = text[cursor]
                if (escaped) {
                    escaped = false
                } else if (char == '\\') {
                    escaped = true
                } else if (char == closer) {
                    end = cursor
                    break
                }
                cursor++
            }
            if (end >= 0) {
                result += QuotedSegment(text.substring(index + 1, end), index, end, true)
                index = end + 1
            } else {
                // An unmatched quote must not leak its contents into instructions.
                result += QuotedSegment(text.substring(index + 1), index, text.lastIndex, false)
                break
            }
        }
        return result
    }

    fun quotedTexts(text: String): List<String> = segments(text).map { it.content }

    /** Replaces quoted content and delimiters with spaces while preserving offsets. */
    fun mask(text: String): String {
        if (text.isEmpty()) return text
        val chars = text.toCharArray()
        segments(text).forEach { segment ->
            for (i in segment.start..segment.end) {
                if (chars[i] != '\n' && chars[i] != '\r') chars[i] = ' '
            }
        }
        return String(chars)
    }

    fun unquoted(text: String): String = mask(text)

    private fun canOpen(text: String, index: Int, opener: Char): Boolean {
        if (opener != '\'') return true
        if (index == 0) return true
        val previous = text[index - 1]
        return !previous.isLetterOrDigit()
    }
}
