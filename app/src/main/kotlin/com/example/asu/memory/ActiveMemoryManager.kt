package com.example.asu.memory

import android.content.Context
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.core.MemoryCategories
import com.example.asu.core.MemoryFactSummary
import com.example.asu.core.MemoryProvenance
import com.example.asu.core.MemoryVerification
import com.example.asu.policy.Redactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Manajer Memori Aktif (Active Memory) aSu.
 * Bertanggung jawab atas:
 * 1. Pemisahan kategori (PREFERENCE, DECISION, TASK_MEMORY, FACT).
 * 2. Pelacakan asal usul informasi (USER_STATED, ACTION_OBSERVED, INFERENCE) dan verifikasi (VERIFIED, UNVERIFIED, SUPERSEDED, REFUTED).
 * 3. Sanitasi rahasia (Redactor) sebelum persistensi.
 * 4. Pencegahan duplikasi data identik dan penanganan superseding.
 * 5. Pengambilan memori kontekstual yang relevan sebelum interaksi AI / perencana.
 */
class ActiveMemoryManager(
    private val factDao: FactDao,
    private val chatDao: ChatDao? = null,
    private val memoryEnabled: () -> Boolean = { true },
    private val memoryControlDao: MemoryControlDao? = null
) : ActiveMemoryContext {

    private suspend fun memoryPermitted(): Boolean = try {
        memoryEnabled() && (memoryControlDao?.isEnabled() ?: true)
    } catch (_: Exception) {
        false
    }

    object Categories {
        const val PREFERENCE = MemoryCategories.PREFERENCE
        const val DECISION = MemoryCategories.DECISION
        const val TASK_MEMORY = MemoryCategories.TASK_MEMORY
        const val FACT = MemoryCategories.FACT
    }

    object Provenance {
        const val USER_STATED = MemoryProvenance.USER_STATED
        const val ACTION_OBSERVED = MemoryProvenance.ACTION_OBSERVED
        const val INFERENCE = MemoryProvenance.INFERENCE
        const val LEGACY_UNVERIFIED = MemoryProvenance.LEGACY_UNVERIFIED
    }

    object Verification {
        const val VERIFIED = MemoryVerification.VERIFIED
        const val UNVERIFIED = MemoryVerification.UNVERIFIED
        const val SUPERSEDED = MemoryVerification.SUPERSEDED
        const val REFUTED = MemoryVerification.REFUTED
    }

    private suspend fun saveFact(
        key: String,
        value: String,
        category: String = Categories.FACT,
        source: String = Provenance.USER_STATED,
        verificationStatus: String = Verification.VERIFIED,
        confidence: Double = 1.0
    ): FactEntity = withContext(Dispatchers.IO) {
        check(memoryPermitted()) { "Active memory is disabled" }
        val safeKey = Redactor.redact(key.trim())
        val safeValue = Redactor.redact(value.trim())

        require(safeKey.isNotBlank() && safeKey.length <= 160) { "Invalid memory key" }
        require(safeValue.isNotBlank() && safeValue.length <= MAX_FACT_VALUE_CHARS) { "Invalid memory value" }
        require(category in ALLOWED_CATEGORIES) { "Unsupported memory category" }
        require(source in ALLOWED_PROVENANCE) { "Unsupported memory provenance" }
        require(verificationStatus in ALLOWED_VERIFICATION) { "Unsupported verification status" }
        require(confidence.isFinite() && confidence in 0.0..1.0) { "Invalid memory confidence" }
        require(category != Categories.TASK_MEMORY ||
            (source == Provenance.ACTION_OBSERVED && verificationStatus == Verification.VERIFIED)
        ) { "Task memory requires a verified action outcome" }

        val now = System.currentTimeMillis()
        val saved = factDao.upsertMergedFact(
            FactEntity(
                factKey = safeKey,
                factValue = safeValue,
                timestamp = now,
                category = category,
                source = source,
                verificationStatus = verificationStatus,
                confidence = confidence,
                updatedAt = now
            )
        )
        return@withContext saved
    }

    suspend fun savePreference(key: String, value: String): FactEntity {
        return saveFact(
            key = key,
            value = value,
            category = Categories.PREFERENCE,
            source = Provenance.USER_STATED,
            verificationStatus = Verification.VERIFIED
        )
    }

    suspend fun saveDecision(key: String, value: String): FactEntity {
        return saveFact(
            key = key,
            value = value,
            category = Categories.DECISION,
            source = Provenance.USER_STATED,
            verificationStatus = Verification.VERIFIED
        )
    }

    suspend fun getFact(key: String): String? = withContext(Dispatchers.IO) {
        val safeKey = Redactor.redact(key.trim())
        factDao.getFact(safeKey)
    }

    suspend fun deleteFact(key: String) = withContext(Dispatchers.IO) {
        val safeKey = Redactor.redact(key.trim())
        factDao.deleteFact(safeKey)
    }

    override suspend fun deleteMemory(key: String): Boolean = withContext(Dispatchers.IO) {
        val safeKey = Redactor.redact(key.trim())
        if (safeKey.isBlank()) return@withContext false
        factDao.deleteFactAndCount(safeKey) > 0
    }

    override suspend fun clearMemories(): Int = withContext(Dispatchers.IO) {
        factDao.clearAllFacts()
    }

    /**
     * Mengambil memori aktif yang relevan berdasarkan query pengguna.
     * Menggabungkan preferensi aktif, memori tugas terbaru, dan fakta yang cocok dengan kata kunci.
     */
    override suspend fun retrieveRelevantContext(query: String, limit: Int): String = withContext(Dispatchers.IO) {
        if (!memoryPermitted()) return@withContext ""
        val cleanQuery = query.trim().lowercase(Locale.ROOT)
        val sb = StringBuilder()

        // Jangan masukkan fakta yang belum terverifikasi atau berkeyakinan rendah
        // ke konteks model tanpa penanda yang jelas.
        fun isContextEligible(fact: FactEntity): Boolean =
            // Legacy action memories were not issued by Stage D's opaque attestation.
            // Keep them visible for explicit user inspection, never inject them into prompts.
            fact.category != Categories.TASK_MEMORY &&
                fact.confidence >= MIN_CONTEXT_CONFIDENCE &&
                fact.verificationStatus == Verification.VERIFIED

        val preferences = factDao.getFactsByCategory(Categories.PREFERENCE)
            .filter(::isContextEligible)
            .take(5)

        val taskMemories = factDao.getFactsByCategory(Categories.TASK_MEMORY)
            .filter(::isContextEligible)
            .take(3)

        // Abaikan kata umum agar retrieval tidak dipenuhi kecocokan yang lemah.
        val queryTokens = cleanQuery.split(Regex("""[\s,?.!]+"""))
            .filter { it.length > 2 && it !in QUERY_STOP_WORDS }
        val matchingFacts = mutableMapOf<String, FactEntity>()

        for (token in queryTokens) {
            val results = factDao.searchFacts(token, limit)
            for (fact in results) {
                if (isContextEligible(fact) && fact.category == Categories.FACT) {
                    matchingFacts[fact.factKey] = fact
                }
            }
            if (matchingFacts.size >= limit) break
        }

        // Jika tidak ada kata kunci spesifik yang cocok, ambil fakta terbaru
        if (matchingFacts.isEmpty()) {
            val allFacts = factDao.getFactsByCategory(Categories.FACT)
                .filter(::isContextEligible)
                .take(4)
            for (fact in allFacts) {
                matchingFacts[fact.factKey] = fact
            }
        }

        if (preferences.isEmpty() && taskMemories.isEmpty() && matchingFacts.isEmpty()) {
            return@withContext ""
        }

        sb.append("[MEMORI AKTIF aSu]\n")

        if (preferences.isNotEmpty()) {
            sb.append("• PREFERENSI PENGGUNA:\n")
            preferences.forEach { pref ->
                sb.append("  - ${pref.factKey}: ${pref.factValue}\n")
            }
        }

        if (matchingFacts.isNotEmpty()) {
            sb.append("• FAKTA TERKAIT:\n")
            matchingFacts.values.take(limit).forEach { fact ->
                sb.append("  - ${fact.factKey}: ${fact.factValue} (status: ${fact.verificationStatus}, asal: ${fact.source})\n")
            }
        }

        if (taskMemories.isNotEmpty()) {
            sb.append("• MEMORI TUGAS TERAKHIR:\n")
            taskMemories.forEach { task ->
                sb.append("  - ${task.factKey}: ${task.factValue}\n")
            }
        }

        // Batas keras agar memori tidak membanjiri prompt atau mengurangi ruang
        // untuk instruksi pengguna dan hasil perencanaan.
        return@withContext if (memoryPermitted()) sb.toString().trim().take(MAX_CONTEXT_CHARS) else ""
    }

    override suspend fun saveStructuredFact(
        key: String,
        value: String,
        category: String,
        source: String,
        verificationStatus: String,
        confidence: Double
    ): MemoryFactSummary {
        // The generic public writer is only for user/inference facts. It cannot mint
        // verified action memories; D's opaque attestation is required for that path.
        require(category == Categories.FACT) { "Task/decision/preference writes require their scoped APIs" }
        require(source in setOf(Provenance.USER_STATED, Provenance.INFERENCE, Provenance.LEGACY_UNVERIFIED)) {
            "Action-observed memory requires the Stage D attestation"
        }
        require(source != Provenance.INFERENCE || verificationStatus != Verification.VERIFIED) {
            "Inference cannot be promoted to verified truth"
        }
        require(source != Provenance.LEGACY_UNVERIFIED || verificationStatus == Verification.UNVERIFIED) {
            "Legacy provenance must remain unverified"
        }
        val saved = saveFact(key, value, category, source, verificationStatus, confidence)
        return MemoryFactSummary(saved.factKey, saved.factValue, saved.category, saved.verificationStatus)
    }

    override suspend fun saveStructuredPreference(key: String, value: String): MemoryFactSummary {
        val saved = savePreference(key, value)
        return MemoryFactSummary(saved.factKey, saved.factValue, saved.category, saved.verificationStatus)
    }

    override suspend fun listMemorySummaries(limit: Int): List<MemoryFactSummary> =
        getAllFacts().take(limit.coerceAtLeast(0)).map { fact ->
            MemoryFactSummary(fact.factKey, fact.factValue, fact.category, fact.verificationStatus)
        }

    override suspend fun isMemoryEnabled(): Boolean = withContext(Dispatchers.IO) {
        memoryPermitted()
    }

    override suspend fun setMemoryEnabled(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        memoryControlDao?.setEnabled(enabled) ?: false
    }

    suspend fun getAllFacts(): List<FactEntity> = withContext(Dispatchers.IO) {
        factDao.getAllFacts(100)
    }

    suspend fun getFactsByCategory(category: String): List<FactEntity> = withContext(Dispatchers.IO) {
        factDao.getFactsByCategory(category)
    }

    companion object {
        private const val MIN_CONTEXT_CONFIDENCE = 0.70
        private const val MAX_CONTEXT_CHARS = 4_000
        private const val MAX_FACT_VALUE_CHARS = 4_000
        private val ALLOWED_CATEGORIES = setOf(
            Categories.PREFERENCE, Categories.DECISION, Categories.FACT
        )
        private val ALLOWED_PROVENANCE = setOf(
            Provenance.USER_STATED, Provenance.INFERENCE, Provenance.LEGACY_UNVERIFIED
        )
        private val ALLOWED_VERIFICATION = setOf(
            Verification.VERIFIED, Verification.UNVERIFIED, Verification.SUPERSEDED, Verification.REFUTED
        )
        private val QUERY_STOP_WORDS = setOf(
            "yang", "dan", "atau", "untuk", "dengan", "dari", "pada", "ini", "itu",
            "saya", "aku", "kamu", "anda", "the", "and", "or", "for", "with", "from",
            "this", "that", "please", "tolong", "bisa", "buat", "lakukan", "mohon"
        )

        fun fromDatabase(
            database: AppDatabase,
            memoryEnabled: () -> Boolean = { true }
        ): ActiveMemoryManager {
            return ActiveMemoryManager(database.factDao(), database.chatDao(), memoryEnabled, database.memoryControlDao())
        }

        fun fromContext(context: Context): ActiveMemoryManager {
            val app = context.applicationContext
            val db = AppDatabase.getInstance(app)
            val prefs = com.example.asu.prefs.UserPrefs(app)
            return fromDatabase(db) { prefs.activeMemoryEnabled }
        }
    }
}
