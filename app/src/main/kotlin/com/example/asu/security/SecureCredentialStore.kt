package com.example.asu.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.policy.Redactor
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Penyimpanan kredensial terenkripsi yang dilindungi Android KeyStore (AES-256-GCM).
 *
 * Mengikuti standar keamanan Android:
 * - Kunci enkripsi utama dihasilkan dan disimpan di dalam perangkat keras / TEE Android KeyStore.
 * - Cipher menggunakan algoritma AES/GCM/NoPadding dengan IV 12-byte acak per operasi enkripsi.
 * - Engine software hanya dapat diinjeksi eksplisit oleh tes; tidak pernah menjadi fallback otomatis.
 * - Tidak pernah menuliskan isi key ke log.
 * - Menyediakan alur migrasi aman (verifikasi sebelum hapus plaintext lama).
 */
class SecureCredentialStore(
    context: Context,
    private val customCryptoEngine: CryptoEngine? = null
) {
    private val appContext = context.applicationContext ?: context
    private val securePrefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val cryptoEngine: CryptoEngine = customCryptoEngine ?: resolveDefaultCryptoEngine()

    interface CryptoEngine {
        fun encrypt(plaintext: String): String?
        fun decrypt(encryptedBase64: String): String?
    }

    private fun resolveDefaultCryptoEngine(): CryptoEngine {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            AndroidKeyStoreCryptoEngine()
        } catch (e: Exception) {
            // Fail closed: kunci software yang disimpan di SharedPreferences yang sama
            // bukan pengganti AndroidKeyStore dan dapat dibaca bersama ciphertext.
            Log.e(TAG, "AndroidKeyStore tidak tersedia; penyimpanan kredensial dinonaktifkan (fail-closed): ${e.javaClass.simpleName}")
            UnavailableCryptoEngine
        }
    }

    private object UnavailableCryptoEngine : CryptoEngine {
        override fun encrypt(plaintext: String): String? = null
        override fun decrypt(encryptedBase64: String): String? = null
    }

    /**
     * Engine enkripsi berbasis hardware Android KeyStore.
     */
    private class AndroidKeyStoreCryptoEngine : CryptoEngine {
        private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        private fun getOrCreateKey(): SecretKey {
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }
            return keyStore.getKey(KEY_ALIAS, null) as SecretKey
        }

        override fun encrypt(plaintext: String): String? {
            return try {
                val secretKey = getOrCreateKey()
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey)
                val iv = cipher.iv ?: return null
                val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

                val combined = ByteArray(iv.size + ciphertext.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
                encodeBase64(combined)
            } catch (e: Exception) {
                Log.e(TAG, "Enkripsi KeyStore gagal (fail-safe): ${e.javaClass.simpleName}")
                null
            }
        }

        override fun decrypt(encryptedBase64: String): String? {
            return try {
                val secretKey = getOrCreateKey()
                val combined = decodeBase64(encryptedBase64)
                if (combined.size < GCM_IV_LENGTH + 1) return null

                val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
                val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
                val decrypted = cipher.doFinal(ciphertext)
                String(decrypted, Charsets.UTF_8)
            } catch (e: Exception) {
                Log.e(TAG, "Dekripsi KeyStore gagal (fail-safe): ${e.javaClass.simpleName}")
                null
            }
        }
    }

    /**
     * Engine cadangan untuk JVM Unit Test atau sistem tanpa hardware KeyStore.
     */
    internal class SoftwareAesGcmCryptoEngine(context: Context) : CryptoEngine {
        private val localPrefs = context.getSharedPreferences("asu_sec_sw_vault", Context.MODE_PRIVATE)
        private val secretKey: SecretKey = getOrCreateLocalKey()

        private fun getOrCreateLocalKey(): SecretKey {
            val existing = try { localPrefs.getString("sw_key", null) } catch (_: Exception) { null }
            if (!existing.isNullOrBlank()) {
                val raw = try { decodeBase64(existing) } catch (_: Exception) { null }
                if (raw != null && raw.size == 32) {
                    return SecretKeySpec(raw, "AES")
                }
            }
            val raw = ByteArray(32)
            SecureRandom().nextBytes(raw)
            try {
                localPrefs.edit()?.putString("sw_key", encodeBase64(raw))?.apply()
            } catch (e: Exception) { Log.w(TAG, "SOFTWARE_KEY_PERSIST_FAILED (${e.javaClass.simpleName})") }
            return SecretKeySpec(raw, "AES")
        }

        override fun encrypt(plaintext: String): String? {
            return try {
                val iv = ByteArray(GCM_IV_LENGTH)
                SecureRandom().nextBytes(iv)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

                val combined = ByteArray(iv.size + ciphertext.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
                encodeBase64(combined)
            } catch (e: Exception) {
                Log.e(TAG, "Enkripsi Software AES-GCM gagal: ${e.javaClass.simpleName}")
                null
            }
        }

        override fun decrypt(encryptedBase64: String): String? {
            return try {
                val combined = decodeBase64(encryptedBase64)
                if (combined.size < GCM_IV_LENGTH + 1) return null

                val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
                val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                val decrypted = cipher.doFinal(ciphertext)
                String(decrypted, Charsets.UTF_8)
            } catch (e: Exception) {
                Log.e(TAG, "Dekripsi Software AES-GCM gagal: ${e.javaClass.simpleName}")
                null
            }
        }
    }

    // --- Operasi Gemini API Key ---

    fun saveGeminiApiKey(apiKey: String): Boolean {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            return removeGeminiApiKey()
        }
        val encrypted = cryptoEngine.encrypt(trimmed) ?: return false
        val success = securePrefs.edit().putString(KEY_GEMINI_ENCRYPTED, encrypted).commit()
        if (success) {
            Redactor.registerSecret(trimmed)
        }
        return success
    }

    fun getGeminiApiKey(): String {
        val encrypted = securePrefs.getString(KEY_GEMINI_ENCRYPTED, null) ?: return ""
        val decrypted = cryptoEngine.decrypt(encrypted) ?: return ""
        if (decrypted.isNotBlank()) {
            Redactor.registerSecret(decrypted)
        }
        return decrypted
    }

    fun removeGeminiApiKey(): Boolean {
        val existing = getGeminiApiKey()
        if (existing.isNotBlank()) {
            Redactor.unregisterSecret(existing)
        }
        return securePrefs.edit().remove(KEY_GEMINI_ENCRYPTED).commit()
    }

    // --- Operasi Groq API Key ---

    fun saveGroqApiKey(apiKey: String): Boolean {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            return removeGroqApiKey()
        }
        val encrypted = cryptoEngine.encrypt(trimmed) ?: return false
        val success = securePrefs.edit().putString(KEY_GROQ_ENCRYPTED, encrypted).commit()
        if (success) {
            Redactor.registerSecret(trimmed)
        }
        return success
    }

    fun getGroqApiKey(): String {
        val encrypted = securePrefs.getString(KEY_GROQ_ENCRYPTED, null) ?: return ""
        val decrypted = cryptoEngine.decrypt(encrypted) ?: return ""
        if (decrypted.isNotBlank()) {
            Redactor.registerSecret(decrypted)
        }
        return decrypted
    }

    fun removeGroqApiKey(): Boolean {
        val existing = getGroqApiKey()
        if (existing.isNotBlank()) {
            Redactor.unregisterSecret(existing)
        }
        return securePrefs.edit().remove(KEY_GROQ_ENCRYPTED).commit()
    }

    // --- Migrasi Aman dari Penyimpanan Lama ---

    data class MigrationResult(
        val geminiMigrated: Boolean = false,
        val groqMigrated: Boolean = false,
        val errors: List<String> = emptyList()
    )

    fun migrateFromLegacyPrefs(legacyPrefs: SharedPreferences): MigrationResult {
        var geminiSuccess = false
        var groqSuccess = false
        val errors = mutableListOf<String>()

        val legacyGemini = legacyPrefs.getString("gemini_api_key", null)?.trim()
        if (!legacyGemini.isNullOrBlank()) {
            if (saveGeminiApiKey(legacyGemini)) {
                val readBack = getGeminiApiKey()
                if (readBack == legacyGemini) {
                    legacyPrefs.edit().remove("gemini_api_key").apply()
                    geminiSuccess = true
                    Log.i(TAG, "Migrasi gemini_api_key berhasil dan salinan plaintext dihapus.")
                } else {
                    errors.add("Verifikasi gemini_api_key gagal setelah enkripsi. Salinan lama dipertahankan.")
                    Log.e(TAG, "Verifikasi integritas gemini_api_key gagal.")
                }
            } else {
                errors.add("Penyimpanan terenkripsi gagal untuk gemini_api_key. Salinan lama dipertahankan.")
                Log.e(TAG, "Gagal mengenkripsi gemini_api_key.")
            }
        }

        val legacyGroq = legacyPrefs.getString("groq_api_key", null)?.trim()
        if (!legacyGroq.isNullOrBlank()) {
            if (saveGroqApiKey(legacyGroq)) {
                val readBack = getGroqApiKey()
                if (readBack == legacyGroq) {
                    legacyPrefs.edit().remove("groq_api_key").apply()
                    groqSuccess = true
                    Log.i(TAG, "Migrasi groq_api_key berhasil dan salinan plaintext dihapus.")
                } else {
                    errors.add("Verifikasi groq_api_key gagal setelah enkripsi. Salinan lama dipertahankan.")
                    Log.e(TAG, "Verifikasi integritas groq_api_key gagal.")
                }
            } else {
                errors.add("Penyimpanan terenkripsi gagal untuk groq_api_key. Salinan lama dipertahankan.")
                Log.e(TAG, "Gagal mengenkripsi groq_api_key.")
            }
        }

        return MigrationResult(geminiSuccess, groqSuccess, errors)
    }

    companion object {
        private const val TAG = "SecureCredentialStore"
        private const val PREFS_NAME = "asu_secure_vault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "asu_secure_credential_master_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        const val KEY_GEMINI_ENCRYPTED = "enc_gemini_api_key"
        const val KEY_GROQ_ENCRYPTED = "enc_groq_api_key"

        fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().withoutPadding().encodeToString(bytes)
        fun decodeBase64(str: String): ByteArray = Base64.getDecoder().decode(str.trim())
    }
}
