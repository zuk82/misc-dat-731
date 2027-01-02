package com.example.asu.executor

import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.policy.Redactor
import java.net.URI
import java.util.Locale

internal object IntentUriPolicy {
    private const val TAG = "IntentUriPolicy"
    private val schemePattern = Regex("^[a-z][a-z0-9+.-]{0,31}$")
    private val allowedSchemes = setOf("http", "https", "mailto", "geo")

    fun normalize(rawValue: String): String? {
        val value = rawValue.trim()
        
        // 1. Batas panjang (Dari kode lama)
        if (value.isBlank() || value.length > 2_048) return null
        
        // 2. Blokir spasi & karakter kontrol (Dari kode lama)
        if (value.any { it.isWhitespace() || it.isISOControl() }) return null

        // 3. Blokir skema berbahaya eksplisit (Dari Gemini)
        val lower = value.lowercase(Locale.ROOT)
        if (lower.startsWith("javascript:") || lower.startsWith("intent:") ||
            lower.startsWith("content:") || lower.startsWith("file:") || lower.startsWith("data:")
        ) {
            Log.w(TAG, "URI ditolak skema terlarang: ${Redactor.redact(value)}")
            return null
        }

        val parsed = try {
            URI(value)
        } catch (_: Exception) {
            return null
        }

        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
        
        // 4. Validasi regex skema (Dari kode lama)
        if (!schemePattern.matches(scheme) || scheme !in allowedSchemes) return null
        
        // 5. Validasi isi (Dari kode lama)
        if (parsed.rawSchemeSpecificPart.isNullOrBlank()) return null

        // 6. Validasi Host & UserInfo (Gabungan kode lama & baru)
        if (scheme == "http" || scheme == "https") {
            if (parsed.host.isNullOrBlank() || parsed.rawUserInfo != null) return null
        }
        
        return value
    }
}
