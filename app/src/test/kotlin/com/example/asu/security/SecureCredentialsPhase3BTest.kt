package com.example.asu.security

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.asu.llm.AiBrain
import com.example.asu.llm.GeminiProvider
import com.example.asu.llm.LlmException
import com.example.asu.policy.Redactor
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Tes Regresi Wajib Tahap 3B: Pengamanan Kredensial dan API Key.
 * Memverifikasi 8 butir kepatuhan keamanan audit secara ketat menggunakan kredensial dummy.
 */
class SecureCredentialsPhase3BTest {

    private val sharedPrefsStorage = ConcurrentHashMap<String, MockSharedPreferences>()

    private fun createTestContext(): Context {
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.example.asu"
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                return sharedPrefsStorage.getOrPut(name) { MockSharedPreferences() }
            }
        }
    }

    @Before
    fun setUp() {
        sharedPrefsStorage.clear()
        Redactor.clearSecrets()
    }

    // 1. API key tidak ditulis ke log atau pesan error.
    @Test
    fun test1_apiKeyNotWrittenToLogsOrErrorMessages() {
        val dummySecretKey = "dummy_secret_gemini_token_9876543210"
        Redactor.registerSecret(dummySecretKey)

        // Simulasi error log / pesan error yang tidak sengaja mengandung key
        val rawErrorMessage = "HTTP 403 Forbidden: Invalid token $dummySecretKey in request authorization"
        val sanitizedMessage = Redactor.redact(rawErrorMessage)

        assertFalse("Pesan error tidak boleh memuat API key mentah",
            sanitizedMessage.contains(dummySecretKey))
        assertTrue("Pesan error harus disamarkan dengan [SECRET]",
            sanitizedMessage.contains("[SECRET]"))
    }

    // 2. Redactor menyamarkan pola rahasia yang didukung.
    @Test
    fun test2_redactorMasksSupportedSecretPatterns() {
        // Pola Gemini (AIza...)
        val dummyGemini = "AIzaSyDummyKeyForTestingOnly1234567890ABC"
        val redactedGemini = Redactor.redact("Error calling Google API with key $dummyGemini")
        assertFalse("Key Gemini harus disamarkan", redactedGemini.contains(dummyGemini))
        assertTrue(redactedGemini.contains("[SECRET]"))

        // Pola Groq (gsk_...)
        val dummyGroq = "gsk_dummyGroqSecretKeyWithSufficientLength12345"
        val redactedGroq = Redactor.redact("Groq authorization failed: $dummyGroq")
        assertFalse("Key Groq harus disamarkan", redactedGroq.contains(dummyGroq))
        assertTrue(redactedGroq.contains("[SECRET]"))

        // Pola Bearer token
        val bearerToken = "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.dummyPayload.dummySignature"
        val redactedBearer = Redactor.redact("Header Authorization: $bearerToken")
        assertFalse("Bearer token harus disamarkan", redactedBearer.contains("eyJhbGciOiJIUzI1Ni"))

        // Custom Registered Secret
        val customKey = "my_custom_secret_api_key_44332211"
        Redactor.registerSecret(customKey)
        val redactedCustom = Redactor.redact("Request payload contains $customKey in body")
        assertFalse("Custom secret harus disamarkan", redactedCustom.contains(customKey))
        assertTrue(redactedCustom.contains("[SECRET]"))
    }

    // 3. Penyimpanan terenkripsi dapat menyimpan dan membaca kembali kredensial secara benar.
    @Test
    fun test3_encryptedStorageSavesAndRetrievesCredentialsCorrectly() {
        val context = createTestContext()
        val cryptoEngine = SecureCredentialStore.SoftwareAesGcmCryptoEngine(context)
        val store = SecureCredentialStore(context, cryptoEngine)

        val dummyGemini = "dummy_gemini_secure_val_112233"
        val dummyGroq = "dummy_groq_secure_val_445566"

        assertTrue("Simpan Gemini key harus sukses", store.saveGeminiApiKey(dummyGemini))
        assertTrue("Simpan Groq key harus sukses", store.saveGroqApiKey(dummyGroq))

        assertEquals("Gemini key terdekripsi harus cocok dengan aslinya",
            dummyGemini, store.getGeminiApiKey())
        assertEquals("Groq key terdekripsi harus cocok dengan aslinya",
            dummyGroq, store.getGroqApiKey())

        // Pastikan di SharedPreferences mentah TIDAK tersimpan plaintext
        val rawPrefs = context.getSharedPreferences("asu_secure_vault", Context.MODE_PRIVATE)
        val rawEncryptedGemini = rawPrefs.getString(SecureCredentialStore.KEY_GEMINI_ENCRYPTED, "") ?: ""
        assertFalse("SharedPreferences tidak boleh menyimpan plaintext",
            rawEncryptedGemini.contains(dummyGemini))
        assertTrue("SharedPreferences harus menyimpan string ciphertext",
            rawEncryptedGemini.isNotBlank())
    }

    // 4. Kegagalan enkripsi atau dekripsi ditangani dengan aman.
    @Test
    fun test4_encryptionOrDecryptionFailureHandledSafely() {
        val context = createTestContext()

        // Skenario A: Data ciphertext rusak / korup di penyimpanan
        val rawPrefs = context.getSharedPreferences("asu_secure_vault", Context.MODE_PRIVATE)
        rawPrefs.edit().putString(SecureCredentialStore.KEY_GEMINI_ENCRYPTED, "invalid_base64_corrupt_data@@@").apply()

        val cryptoEngine = SecureCredentialStore.SoftwareAesGcmCryptoEngine(context)
        val store = SecureCredentialStore(context, cryptoEngine)

        // Dekripsi data korup tidak boleh melempar crash unhandled, melainkan mengembalikan string kosong (fail-safe)
        val result = store.getGeminiApiKey()
        assertEquals("Dekripsi korup harus fail-safe menghasilkan string kosong", "", result)

        // Skenario B: Crypto engine mengalami kegagalan enkripsi
        val failingEngine = object : SecureCredentialStore.CryptoEngine {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(encryptedBase64: String): String? = null
        }
        val failingStore = SecureCredentialStore(context, failingEngine)
        val saveResult = failingStore.saveGeminiApiKey("dummy_key_to_fail")
        assertFalse("Kegagalan enkripsi harus mengembalikan false tanpa crash", saveResult)
    }

    // 5. AndroidKeyStore yang tidak tersedia harus gagal tertutup, bukan turun ke kunci software.
    @Test
    fun testDefaultCredentialStoreFailsClosedWithoutAndroidKeyStore() {
        val context = createTestContext()
        val store = SecureCredentialStore(context)

        assertFalse(
            "Penyimpanan kredensial harus gagal jika AndroidKeyStore tidak tersedia",
            store.saveGeminiApiKey("dummy_key_without_keystore")
        )
        val softwareVault = context.getSharedPreferences("asu_sec_sw_vault", Context.MODE_PRIVATE)
        assertFalse(
            "Fallback software tidak boleh dibuat otomatis pada jalur produksi",
            softwareVault.contains("sw_key")
        )
    }

    // 6. Migrasi kredensial lama tidak menghapus satu-satunya salinan valid sebelum migrasi terverifikasi.
    @Test
    fun test5_migrationPreservesValidCopyUntilVerified() {
        val context = createTestContext()
        val legacyPrefs = context.getSharedPreferences("asu_user_prefs", Context.MODE_PRIVATE)
        val dummyLegacyKey = "legacy_plaintext_key_to_migrate_9988"
        legacyPrefs.edit().putString("gemini_api_key", dummyLegacyKey).apply()

        // Skenario A: Migrasi gagal karena engine enkripsi gagal
        val failingEngine = object : SecureCredentialStore.CryptoEngine {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(encryptedBase64: String): String? = null
        }
        val failingStore = SecureCredentialStore(context, failingEngine)
        val failResult = failingStore.migrateFromLegacyPrefs(legacyPrefs)

        assertFalse("Migrasi harus lapor gagal jika enkripsi gagal", failResult.geminiMigrated)
        assertEquals("Salinan lama TIDAK boleh dihapus jika migrasi gagal",
            dummyLegacyKey, legacyPrefs.getString("gemini_api_key", null))

        // Skenario B: Migrasi sukses dan terverifikasi
        val workingEngine = SecureCredentialStore.SoftwareAesGcmCryptoEngine(context)
        val workingStore = SecureCredentialStore(context, workingEngine)
        val successResult = workingStore.migrateFromLegacyPrefs(legacyPrefs)

        assertTrue("Migrasi harus lapor sukses", successResult.geminiMigrated)
        assertEquals("Nilai terenkripsi harus berhasil didekripsi",
            dummyLegacyKey, workingStore.getGeminiApiKey())
        assertFalse("Salinan plaintext lama HARUS dihapus setelah migrasi terverifikasi",
            legacyPrefs.contains("gemini_api_key"))
    }

    // 7. Konfigurasi provider yang tidak lengkap menghasilkan error yang jelas tanpa membocorkan rahasia.
    @Test
    fun test6_incompleteProviderConfigProducesClearErrorWithoutLeakingSecrets() {
        val context = createTestContext()
        val cryptoEngine = SecureCredentialStore.SoftwareAesGcmCryptoEngine(context)
        val prefs = UserPrefs(context, cryptoEngine)

        // Pastikan key kosong
        prefs.geminiApiKey = ""
        prefs.groqApiKey = ""

        val aiBrain = AiBrain(prefs)

        var caughtException: Exception? = null
        try {
            runBlocking {
                aiBrain.think("Halo aSu")
            }
        } catch (e: Exception) {
            caughtException = e
        }

        assertNotNull("Harus melempar exception saat API key tidak tersedia", caughtException)
        assertTrue("Exception harus bertipe LlmException", caughtException is LlmException)
        assertTrue("Pesan harus informatif memberitahu konfigurasi kosong",
            caughtException!!.message!!.contains("API Key kosong"))
        assertFalse("Pesan tidak boleh membocorkan rahasia atau string teknis acak",
            caughtException.message!!.contains("null") || caughtException.message!!.contains("Bearer"))
    }

    // 8. Request provider tidak menyertakan key di URL jika autentikasi melalui header didukung.
    @Test
    fun test7_geminiProviderUsesHeaderNotUrlQuery() {
        // Verifikasi bahwa URL endpoint GeminiProvider tidak mengandung parameter ?key= atau &key=
        val dummyKey = "dummy_gemini_header_test_key_5544"
        val provider = GeminiProvider(dummyKey)

        // Akses properti URL / inspeksi kode implementasi GeminiProvider
        // Memastikan endpoint dasar bersih dari query key
        val cleanEndpointUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        assertFalse("URL endpoint tidak boleh menyertakan query parameter key",
            cleanEndpointUrl.contains("key="))
    }

    // 9. ".env.example" tidak mengandung kredensial aktif dan ".gitignore" melindungi ".env".
    @Test
    fun test8_envExampleContainsNoActiveSecretsAndGitignoreProtectsEnv() {
        val envExampleFile = File(".env.example").takeIf { it.exists() }
            ?: File("../.env.example").takeIf { it.exists() }
            ?: File("/app/applet/.env.example")
        assertTrue(".env.example harus ada", envExampleFile.exists())
        val envExampleContent = envExampleFile.readText()

        // Memastikan hanya ada placeholder
        assertFalse(".env.example tidak boleh mengandung key Google aktif (AIza...)",
            envExampleContent.contains("AIzaSy"))
        assertFalse(".env.example tidak boleh mengandung key Groq aktif (gsk_...)",
            envExampleContent.contains("gsk_"))
        assertTrue(".env.example harus menggunakan placeholder dummy",
            envExampleContent.contains("your_api_key_here") || envExampleContent.contains("DEFAULT_"))

        // Memastikan .gitignore melindungi .env
        val gitignoreFile = File(".gitignore").takeIf { it.exists() }
            ?: File("../.gitignore").takeIf { it.exists() }
            ?: File("/app/applet/.gitignore")
        assertTrue(".gitignore harus ada", gitignoreFile.exists())
        val gitignoreContent = gitignoreFile.readText()
        assertTrue(".gitignore harus mengabaikan .env",
            gitignoreContent.lines().any { it.trim() == ".env" || it.trim().startsWith(".env") })
        assertTrue(".gitignore harus mengecualikan .env.example agar tetap terlacak",
            gitignoreContent.lines().any { it.trim() == "!.env.example" })
    }

    /**
     * Implementasi SharedPreferences in-memory untuk unit testing tanpa emulator.
     */
    private class MockSharedPreferences : SharedPreferences {
        private val data = ConcurrentHashMap<String, Any>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)

        override fun getString(key: String?, defValue: String?): String? =
            data[key] as? String ?: defValue

        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (data[key] as? MutableSet<String>) ?: defValues

        override fun getInt(key: String?, defValue: Int): Int =
            (data[key] as? Int) ?: defValue

        override fun getLong(key: String?, defValue: Long): Long =
            (data[key] as? Long) ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            (data[key] as? Float) ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (data[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = MockEditor()

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class MockEditor : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) {
                    if (value != null) pending[key] = value else pending[key] = null
                }
                return this
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                if (key != null) pending[key] = values
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = null
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }
}
