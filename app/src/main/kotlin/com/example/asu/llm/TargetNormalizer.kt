package com.example.asu.llm

import java.util.Locale

/**
 * Normalizes a spoken application target without touching the rest of the user request.
 * It removes only grammatical filler around a target; it never rewrites message payloads,
 * song titles or recipient names.
 */
internal object TargetNormalizer {
    private val leadingArticle = Regex("""(?i)^(?:the\s+)?(?:aplikasi|app|android\s+app)\s+""")
    private val leadingPolite = Regex("""(?i)^(?:please|tolong|mohon)\s+""")
    private val trailingPolite = Regex("""(?i)\s+(?:for\s+me|please|tolong|dong|ya|yah|sih|deh|nih|yaa|sebentar|bentar|dulu)$""")
    private val aliases = mapOf(
        "wa" to "WhatsApp",
        "w.a." to "WhatsApp",
        "ig" to "Instagram",
        "yt" to "YouTube",
        "fb" to "Facebook",
        "the browser" to "browser"
    )
    private val canonicalNames = mapOf(
        "whatsapp" to "WhatsApp",
        "instagram" to "Instagram",
        "youtube" to "YouTube",
        "facebook" to "Facebook",
        "musicolet" to "Musicolet",
        "spotify" to "Spotify",
        "chrome" to "Chrome",
        "camera" to "Camera",
        "kamera" to "Camera"
    )

    fun normalize(raw: String): String {
        var target = raw.trim().trimEnd('?', '.', '!', ',').trim()
        if (target.isEmpty()) return target
        target = target.replace(leadingArticle, "")
        target = target.replace(leadingPolite, "")
        target = target.replace(trailingPolite, "")
        target = target.trim()
        if (target.isEmpty()) return target
        val key = target.lowercase(Locale.ROOT)
        return aliases[key] ?: canonicalNames[key]
            ?: if (key.startsWith("kamera") || key.startsWith("camera")) "Camera" else target
    }
}
