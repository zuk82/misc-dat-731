package com.example.asu.executor

import java.util.Locale

/** Extracts an explicitly named browser from user goal or planner details. */
internal object UriHandlerPreference {
    private val directive = Regex(
        """(?i)\b(?:preferredApp|browserApp|handlerApp)\s*[:=]\s*["']?([^;"'\n,]{1,80})"""
    )

    fun requestedApp(details: String, userGoal: String): String? {
        directive.find(details)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

        val source = userGoal.lowercase(Locale.ROOT)
        val namedPatterns = listOf(
            "via" to Regex("""(?i)(?:\b(?:lewat|melalui|gunakan|pakai|buka)\s+(?:app\s+)?via(?:\s+browser)?\b|\bapp(?:\s+nya)?\s+via(?:\s+browser)?\b|\baplikasi(?:\s+nya)?\s+via(?:\s+browser)?\b|^\s*via(?:\s+browser)?\s*$)"""),
            "chrome" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+chrome\b"""),
            "firefox" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+firefox\b"""),
            "brave" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+brave\b"""),
            "opera" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+opera\b"""),
            "edge" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+edge\b"""),
            "samsung internet" to Regex("""(?i)\b(?:lewat|melalui|gunakan|pakai|browser)\s+samsung\s+internet\b""")
        )
        return namedPatterns.lastOrNull { (_, pattern) -> pattern.containsMatchIn(source) }?.first?.let {
            when (it) {
                "via browser", "via" -> "Via"
                "chrome" -> "Chrome"
                "firefox" -> "Firefox"
                "brave" -> "Brave"
                "opera" -> "Opera"
                "edge" -> "Edge"
                "samsung internet" -> "Samsung Internet"
                else -> null
            }
        }
    }
}
