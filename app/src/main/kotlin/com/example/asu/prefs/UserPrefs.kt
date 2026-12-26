package com.example.asu.prefs

import android.content.Context
import android.util.Log

import com.example.asu.policy.Redactor
import com.example.asu.security.SecureCredentialStore

open class UserPrefs(
    context: Context,
    customCryptoEngine: SecureCredentialStore.CryptoEngine? = null
) {
    private val prefs = context.applicationContext
        .getSharedPreferences("asu_user_prefs", Context.MODE_PRIVATE)

    val secureStore by lazy {
        SecureCredentialStore(context, customCryptoEngine).also { store ->
            try {
                store.migrateFromLegacyPrefs(prefs)
            } catch (e: Exception) { Log.e("aSuPrefs", "LEGACY_CREDENTIAL_MIGRATION_FAILED (${e.javaClass.simpleName})") }
        }
    }

    var userName: String
        get() = prefs.getString("user_name", null) ?: DEFAULT_NAME
        set(value) = prefs.edit().putString("user_name", value.trim().ifBlank { DEFAULT_NAME }).apply()

    var voiceOn: Boolean
        get() = prefs.getBoolean("voice_on", true)
        set(value) = prefs.edit().putBoolean("voice_on", value).apply()

    var vibrateOn: Boolean
        get() = prefs.getBoolean("vibrate_on", true)
        set(value) = prefs.edit().putBoolean("vibrate_on", value).apply()

    var glowOn: Boolean
        get() = prefs.getBoolean("glow_on", true)
        set(value) = prefs.edit().putBoolean("glow_on", value).apply()

    var language: String
        get() = prefs.getString("language", "id") ?: "id"
        set(value) = prefs.edit().putString("language", value).apply()

    /** API Key Gemini terenkripsi (dilindungi Android KeyStore / AES-256-GCM) */
    open var geminiApiKey: String
        get() {
            val key = secureStore.getGeminiApiKey().ifBlank {
                prefs.getString("gemini_api_key", "") ?: ""
            }
            if (key.isNotBlank()) Redactor.registerSecret(key)
            return key
        }
        set(value) {
            val trimmed = value.trim()
            if (trimmed.isNotBlank()) {
                Redactor.registerSecret(trimmed)
                secureStore.saveGeminiApiKey(trimmed)
            } else {
                val old = secureStore.getGeminiApiKey()
                if (old.isNotBlank()) Redactor.unregisterSecret(old)
                secureStore.removeGeminiApiKey()
            }
            if (prefs.contains("gemini_api_key")) {
                prefs.edit().remove("gemini_api_key").apply()
            }
        }

    /** API Key Groq terenkripsi (dilindungi Android KeyStore / AES-256-GCM) */
    open var groqApiKey: String
        get() {
            val key = secureStore.getGroqApiKey().ifBlank {
                prefs.getString("groq_api_key", "") ?: ""
            }
            if (key.isNotBlank()) Redactor.registerSecret(key)
            return key
        }
        set(value) {
            val trimmed = value.trim()
            if (trimmed.isNotBlank()) {
                Redactor.registerSecret(trimmed)
                secureStore.saveGroqApiKey(trimmed)
            } else {
                val old = secureStore.getGroqApiKey()
                if (old.isNotBlank()) Redactor.unregisterSecret(old)
                secureStore.removeGroqApiKey()
            }
            if (prefs.contains("groq_api_key")) {
                prefs.edit().remove("groq_api_key").apply()
            }
        }

    val hasGeminiApiKey: Boolean get() = geminiApiKey.isNotBlank()
    val hasGroqApiKey: Boolean get() = groqApiKey.isNotBlank()

    var shakeOn: Boolean
        get() = prefs.getBoolean("shake_on", false)
        set(value) = prefs.edit().putBoolean("shake_on", value).apply()

    var ttsVoiceName: String
        get() = prefs.getString("tts_voice_name", "") ?: ""
        set(value) = prefs.edit().putString("tts_voice_name", value).apply()

    var termuxSafeMode: Boolean
        get() = prefs.getBoolean("termux_safe_mode", false)
        set(value) = prefs.edit().putBoolean("termux_safe_mode", value).apply()

    companion object {
        const val DEFAULT_NAME = "Aklis"
    }
}
