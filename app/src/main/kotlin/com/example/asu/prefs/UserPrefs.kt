package com.example.asu.prefs

import com.example.asu.core.ControlWrite
import android.content.Context
import com.example.asu.core.DiagnosticLog as Log

import com.example.asu.policy.Redactor
import com.example.asu.security.SecureCredentialStore
import java.util.UUID

data class ChatHistoryScope(val profileId: String, val sessionId: String, val generation: Long)

open class UserPrefs(
    context: Context,
    customCryptoEngine: SecureCredentialStore.CryptoEngine? = null
) {
    private val ownerProcess = com.example.asu.ChatOwner.primary(context)
    private val prefs = context.applicationContext
        .getSharedPreferences("asu_user_prefs", Context.MODE_PRIVATE)

    internal val remoteRevision: String get() = prefs.getString("remote.revision", "").orEmpty()

    var remoteReasoning: Boolean
        get() = prefs.getBoolean("remote.consent.${recoveryScope()?.profileId}", false)
        set(value) = ControlWrite.changing {
            if (!ownerProcess) return
            val profile = recoveryScope()?.profileId ?: return
            prefs.edit().putBoolean("remote.consent.$profile", value)
                .putString("remote.revision", UUID.randomUUID().toString()).apply()
        }

    fun clearProviderLimits() = ControlWrite.changing {
        if (!ownerProcess) return
        synchronized(CHAT_HISTORY_LOCK) {
            val owner = recoveryScope()
            prefs.edit().remove("remote.profile.${owner?.profileId}")
                .remove("remote.session.${owner?.sessionId}")
                .putString("remote.revision", UUID.randomUUID().toString()).apply()
        }
    }

    internal fun providerLimit(owner: ChatHistoryScope?): Set<String> {
        val all = setOf("groq", "gemini")
        fun read(key: String) = prefs.getString(key, null)?.split(",")?.toSet() ?: all
        return all intersect read("remote.profile.${owner?.profileId}") intersect
            read("remote.session.${owner?.sessionId}")
    }

    internal fun storeLimit(owner: ChatHistoryScope?, session: Boolean, limit: Set<String>) =
        synchronized(CHAT_HISTORY_LOCK) {
            if (!ownerProcess || owner != recoveryScope()) return@synchronized false
            val key = if (session) "remote.session.${owner?.sessionId}" else "remote.profile.${owner?.profileId}"
            ControlWrite.changing {
                prefs.edit().putString(key, limit.joinToString(","))
                    .putString("remote.revision", UUID.randomUUID().toString()).commit()
            }
        }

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

    fun currentChatHistoryScope(): ChatHistoryScope? = synchronized(CHAT_HISTORY_LOCK) {
        if (!prefs.getBoolean(KEY_CHAT_HISTORY_CONTEXT_ENABLED, true)) return@synchronized null
        val profile = readOrCreateHistoryUuidLocked(KEY_CHAT_HISTORY_PROFILE) ?: return@synchronized null
        val session = readOrCreateHistoryUuidLocked(KEY_CHAT_HISTORY_SESSION) ?: return@synchronized null
        val generation = try { prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L) } catch (_: Exception) { return@synchronized null }
        if (generation < 0L) return@synchronized null
        ChatHistoryScope(profile, session, generation)
    }

    // Reading an owner never enables history or creates a missing identity.
    fun recoveryScope(): ChatHistoryScope? = synchronized(CHAT_HISTORY_LOCK) {
        try {
            prefs.getBoolean(KEY_CHAT_HISTORY_CONTEXT_ENABLED, true) // Reject malformed storage, accept either preference.
            val profile = UUID.fromString(prefs.getString(KEY_CHAT_HISTORY_PROFILE, null) ?: return@synchronized null)
            val session = UUID.fromString(prefs.getString(KEY_CHAT_HISTORY_SESSION, null) ?: return@synchronized null)
            val generation = prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L)
            if (generation < 0) null else ChatHistoryScope(profile.toString(), session.toString(), generation)
        } catch (_: Exception) { null }
    }

    fun isCurrentChatHistoryScope(scope: ChatHistoryScope): Boolean = synchronized(CHAT_HISTORY_LOCK) {
        try {
            prefs.getBoolean(KEY_CHAT_HISTORY_CONTEXT_ENABLED, true) &&
                prefs.getString(KEY_CHAT_HISTORY_PROFILE, null) == scope.profileId &&
                prefs.getString(KEY_CHAT_HISTORY_SESSION, null) == scope.sessionId &&
                prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L) == scope.generation
        } catch (_: Exception) { false }
    }

    private inline fun changeScope(write: () -> Boolean): Boolean {
        if (!ownerProcess) return false
        val saved = ControlWrite.changing { synchronized(CHAT_HISTORY_LOCK) { write() } }
        // SharedPreferences may already have changed in RAM even if disk commit failed.
        com.example.asu.policy.ActionApprovalManager.clearAll()
        return saved
    }

    fun setChatHistoryContextPermission(enabled: Boolean): Boolean = changeScope {
        val current = try { prefs.getBoolean(KEY_CHAT_HISTORY_CONTEXT_ENABLED, true) } catch (_: Exception) { return false }
        if (current == enabled) return true
        val generation = try { prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L) } catch (_: Exception) { return false }
        val next = try { Math.addExact(generation, 1L) } catch (_: ArithmeticException) { return false }
        prefs.edit().putBoolean(KEY_CHAT_HISTORY_CONTEXT_ENABLED, enabled)
            .putString(KEY_CHAT_HISTORY_SESSION, UUID.randomUUID().toString())
            .putLong(KEY_CHAT_HISTORY_GENERATION, next).commit()
    }

    fun rotateChatHistorySession(): Boolean = changeScope {
        val generation = try { prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L) } catch (_: Exception) { return false }
        val next = try { Math.addExact(generation, 1L) } catch (_: ArithmeticException) { return false }
        prefs.edit().putString(KEY_CHAT_HISTORY_SESSION, UUID.randomUUID().toString())
            .putLong(KEY_CHAT_HISTORY_GENERATION, next).commit()
    }

    fun selectChatHistoryProfile(profileId: String): Boolean = changeScope {
        val canonical = try { UUID.fromString(profileId).toString() } catch (_: Exception) { return false }
        if (prefs.getString(KEY_CHAT_HISTORY_PROFILE, null) == canonical) return true
        val generation = try { prefs.getLong(KEY_CHAT_HISTORY_GENERATION, 0L) } catch (_: Exception) { return false }
        val next = try { Math.addExact(generation, 1L) } catch (_: ArithmeticException) { return false }
        prefs.edit().putString(KEY_CHAT_HISTORY_PROFILE, canonical)
            .putString(KEY_CHAT_HISTORY_SESSION, UUID.randomUUID().toString())
            .putLong(KEY_CHAT_HISTORY_GENERATION, next).commit()
    }

    private fun readOrCreateHistoryUuidLocked(key: String): String? {
        val current = try { prefs.getString(key, null) } catch (_: Exception) { return null }
        if (current != null) return try { UUID.fromString(current).toString() } catch (_: Exception) { null }
        if (!ownerProcess) return null
        val created = UUID.randomUUID().toString()
        return ControlWrite.changing { if (prefs.edit().putString(key, created).commit()) created else null }
    }

    /**
     * SharedPreferences updates its in-process snapshot synchronously; Room's
     * consent row is the durable, cross-instance write barrier.
     */
    var activeMemoryEnabled: Boolean
        get() = prefs.getBoolean("active_memory_enabled", true)
        set(value) = ControlWrite.changing {
            if (!ownerProcess) return
            if (activeMemoryEnabled == value) return
            // Invalidate already assembled payloads, including fallback after off/on.
            prefs.edit().putBoolean("active_memory_enabled",value)
                .putString("remote.revision",java.util.UUID.randomUUID().toString()).apply()
        }

    /** API Key Gemini terenkripsi (dilindungi Android KeyStore / AES-256-GCM) */
    open var geminiApiKey: String
        get() {
            val key = secureStore.getGeminiApiKey().ifBlank {
                prefs.getString("gemini_api_key", "") ?: ""
            }
            if (key.isNotBlank()) Redactor.registerSecret(key)
            return key
        }
        set(value) = ControlWrite.changing {
            if (!ownerProcess) return
            val trimmed = value.trim()
            if (trimmed.isNotBlank()) {
                Redactor.registerSecret(trimmed)
                secureStore.saveGeminiApiKey(trimmed)
            } else {
                val old = secureStore.getGeminiApiKey()
                if (old.isNotBlank()) Redactor.unregisterSecret(old)
                secureStore.removeGeminiApiKey()
            }
            prefs.edit().putString("remote.revision", UUID.randomUUID().toString()).apply()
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
        set(value) = ControlWrite.changing {
            if (!ownerProcess) return
            val trimmed = value.trim()
            if (trimmed.isNotBlank()) {
                Redactor.registerSecret(trimmed)
                secureStore.saveGroqApiKey(trimmed)
            } else {
                val old = secureStore.getGroqApiKey()
                if (old.isNotBlank()) Redactor.unregisterSecret(old)
                secureStore.removeGroqApiKey()
            }
            prefs.edit().putString("remote.revision", UUID.randomUUID().toString()).apply()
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
        private const val KEY_CHAT_HISTORY_CONTEXT_ENABLED = "chat_history_context_enabled"
        private const val KEY_CHAT_HISTORY_PROFILE = "chat_history_profile_id"
        private const val KEY_CHAT_HISTORY_SESSION = "chat_history_session_id"
        private const val KEY_CHAT_HISTORY_GENERATION = "chat_history_generation"
        private val CHAT_HISTORY_LOCK = Any()
    }
}
