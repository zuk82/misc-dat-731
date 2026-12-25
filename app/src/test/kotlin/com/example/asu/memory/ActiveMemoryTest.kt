package com.example.asu.memory

import com.example.asu.policy.Redactor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * In-memory stand-in for [FactDao] that models only the `memory_facts` table.
 *
 * The primitives are implemented here and the DAO's own default bodies
 * (`insertFact`, `deleteFact`, `deleteFactAndCount`, `clearAllFacts`,
 * `upsertMergedFact`) are inherited on purpose, so tests exercise the real
 * production control flow instead of a copy of it. The D-experience, consent
 * snapshot and write-permit tables are not modelled, so their clears are no-ops;
 * [rotateConsentGenerationForClear] still advances a local generation counter so
 * the clear path stays truthful.
 */
class FakeFactDao : FactDao {
    /** Rows keyed by (owner, fact_key) so profile-scoped uniqueness is modelled truthfully. */
    private val memory = mutableMapOf<Pair<String, String>, FactEntity>()
    private var autoId = 1L
    private var consentGeneration = 1L

    val rows: Collection<FactEntity> get() = memory.values

    private fun keyOf(fact: FactEntity): Pair<String, String> =
        requireNotNull(fact.profileId) { "Active profile identity unavailable" } to fact.factKey

    override suspend fun insertFactRow(fact: FactEntity): Long {
        val id = if (fact.id > 0) fact.id else autoId++
        memory[keyOf(fact)] = fact.copy(id = id)
        return id
    }

    override suspend fun getFact(profileId: String, key: String): String? = memory[profileId to key]?.factValue

    override suspend fun getFactEntity(profileId: String, key: String): FactEntity? = memory[profileId to key]

    override suspend fun getFactsByCategory(profileId: String, category: String): List<FactEntity> =
        memory.values.filter { it.profileId == profileId && it.category == category }

    override suspend fun getAllFacts(profileId: String, limit: Int): List<FactEntity> =
        memory.values.filter { it.profileId == profileId }.take(limit)

    override suspend fun searchFacts(profileId: String, query: String, limit: Int): List<FactEntity> =
        memory.values.filter {
            it.profileId == profileId &&
                (it.factKey.contains(query, ignoreCase = true) || it.factValue.contains(query, ignoreCase = true))
        }.take(limit)

    override suspend fun countFactsForProfile(profileId: String): Int =
        memory.values.count { it.profileId == profileId }

    override suspend fun countQuarantinedFacts(): Int = memory.values.count { it.profileId == null }

    override suspend fun deleteDVerifiedExperienceForFact(profileId: String, key: String) = Unit

    override suspend fun deleteFactRow(profileId: String, key: String): Int =
        if (memory.remove(profileId to key) != null) 1 else 0

    override suspend fun clearProfileFactRows(profileId: String): Int {
        val keys = memory.keys.filter { it.first == profileId }
        keys.forEach(memory::remove)
        return keys.size
    }

    override suspend fun clearProfileDVerifiedExperiences(profileDigest: String): Int = 0

    override suspend fun clearAllFactRows(): Int {
        val removed = memory.size
        memory.clear()
        return removed
    }

    override suspend fun clearAllDVerifiedExperiences() = Unit

    override suspend fun clearAllMemoryConsentSnapshots() = Unit

    override suspend fun clearAllDVerifiedMemoryPermits() = Unit

    override suspend fun rotateConsentGenerationForClear(now: Long): Int {
        consentGeneration = if (consentGeneration < Long.MAX_VALUE) consentGeneration + 1 else 1L
        return 1
    }

    override suspend fun activeMemoryEnabledForWrite(): Int = 1
}

class ActiveMemoryTest {

    private lateinit var factDao: FakeFactDao
    private lateinit var memoryManager: ActiveMemoryManager

    /** Durable profile owner: production memory writes fail closed without one. */
    private var scope = com.example.asu.prefs.ChatHistoryScope("profile-test-owner", "session-1", 0L)

    @Before
    fun setUp() {
        factDao = FakeFactDao()
        scope = com.example.asu.prefs.ChatHistoryScope("profile-test-owner", "session-1", 0L)
        memoryManager = ActiveMemoryManager(factDao, currentHistoryScope = { scope })
        Redactor.registerSecret("super_secret_token_123")
    }

    @Test
    fun testContextualMemoryRetrievalMatchesKeywords() = runBlocking {
        memoryManager.savePreference("bahasa", "Bahasa Indonesia formal")
        memoryManager.saveStructuredFact(
            key = "nama_pengguna",
            value = "Budi Hartono",
            category = ActiveMemoryManager.Categories.FACT
        )
        memoryManager.saveStructuredFact(
            key = "alamat_kantor",
            value = "Jalan Sudirman Jakarta",
            category = ActiveMemoryManager.Categories.FACT
        )
        val contextForName = memoryManager.retrieveRelevantContext("siapa nama_pengguna saya?")
        assertTrue("Konteks harus memuat nama pengguna", contextForName.contains("Budi Hartono"))
        assertTrue("Konteks harus memuat preferensi pengguna", contextForName.contains("bahasa: Bahasa Indonesia formal"))

    }

    @Test
    fun testFactDeduplicationUpdatesMetadataWithoutDuplicateRows() = runBlocking {
        val fact1 = memoryManager.saveStructuredFact(
            key = "warna_favorit",
            value = "Biru",
            category = ActiveMemoryManager.Categories.FACT,
            verificationStatus = ActiveMemoryManager.Verification.UNVERIFIED,
            confidence = 0.5
        )

        // Simpan fakta dengan key dan value yang sama tetapi status terverifikasi
        val fact2 = memoryManager.saveStructuredFact(
            key = "warna_favorit",
            value = "Biru",
            category = ActiveMemoryManager.Categories.FACT,
            verificationStatus = ActiveMemoryManager.Verification.VERIFIED,
            confidence = 0.95
        )

        assertEquals("Kunci tetap sama (tidak menduplikasi fakta)", fact1.factKey, fact2.factKey)
        assertEquals("Nilai fakta tetap sama", fact1.factValue, fact2.factValue)
        assertEquals("Status verifikasi harus diperbarui", ActiveMemoryManager.Verification.VERIFIED, fact2.verificationStatus)

        val all = memoryManager.getAllFacts()
        assertEquals("Hanya boleh ada 1 record di database", 1, all.size)
        assertEquals("Confidence tersimpan pada row Room", 0.95, all.single().confidence, 0.001)
    }

    @Test
    fun identicalFactCanBeExplicitlyRefutedAndRemovedFromContext() = runBlocking {
        memoryManager.saveStructuredFact("preferred_editor", "Vim")
        assertTrue(memoryManager.retrieveRelevantContext("preferred_editor").contains("Vim"))

        val refuted = memoryManager.saveStructuredFact(
            key = "preferred_editor",
            value = "Vim",
            verificationStatus = ActiveMemoryManager.Verification.REFUTED
        )
        assertEquals(ActiveMemoryManager.Verification.REFUTED, refuted.verificationStatus)
        assertFalse(memoryManager.retrieveRelevantContext("preferred_editor").contains("Vim"))
    }

    @Test
    fun testSecretRedactionBeforeSavingToMemory() = runBlocking {
        val rawValue = "Kunci otentikasi adalah super_secret_token_123 dan password123"
        val saved = memoryManager.saveStructuredFact(
            key = "token_api",
            value = rawValue,
            category = ActiveMemoryManager.Categories.FACT
        )

        assertFalse("Rahasia tidak boleh tersimpan mentah dalam memori", saved.factValue.contains("super_secret_token_123"))
        assertTrue("Rahasia harus tersensor dengan token [SECRET]", saved.factValue.contains("[SECRET]"))
    }

    @Test
    fun testMemoryCategorizationSeparation() = runBlocking {
        memoryManager.savePreference("mode_tampilan", "gelap")
        memoryManager.saveDecision("arsitektur_disepakati", "Gunakan MVVM dan Room")
        memoryManager.saveStructuredFact("kota_asal", "Bandung")

        val prefs = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.PREFERENCE)
        val decisions = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.DECISION)
        val tasks = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY)
        val facts = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.FACT)

        assertEquals(1, prefs.size)
        assertEquals("mode_tampilan", prefs[0].factKey)

        assertEquals(1, decisions.size)
        assertEquals("arsitektur_disepakati", decisions[0].factKey)

        assertTrue("Raw task-experience writes remain disabled until D supplies its attestation", tasks.isEmpty())

        // A verified legacy row is not equivalent to a D-issued attestation.
        factDao.insertFact(
            FactEntity(
                factKey = "legacy_task",
                profileId = scope.profileId,
                factValue = "old action result",
                category = ActiveMemoryManager.Categories.TASK_MEMORY,
                source = ActiveMemoryManager.Provenance.ACTION_OBSERVED,
                verificationStatus = ActiveMemoryManager.Verification.VERIFIED,
                confidence = 1.0
            )
        )
        assertFalse("Legacy action experience must not enter model context",
            memoryManager.retrieveRelevantContext("old action").contains("old action result"))

        assertEquals(1, facts.size)
        assertEquals("kota_asal", facts[0].factKey)
    }
    @Test fun adaptationCannotReplaceFactsOrReuseOldChatSuccess() = runBlocking {
        memoryManager.saveStructuredFact("kota", "Bogor")
        memoryManager.savePreference("kota", "Bandung")
        assertEquals("Bogor", memoryManager.getFact("kota"))
        val rawTaskWriteRejected = runCatching {
            memoryManager.saveStructuredFact(
                "last_action_1",
                "legacy",
                ActiveMemoryManager.Categories.TASK_MEMORY,
                ActiveMemoryManager.Provenance.ACTION_OBSERVED,
                ActiveMemoryManager.Verification.VERIFIED
            )
        }.isFailure
        assertTrue("Generic Room writer must not accept action-observed memory", rawTaskWriteRejected)
        assertFalse(memoryManager.retrieveRelevantContext("tugas").contains("legacy"))
    }
}
