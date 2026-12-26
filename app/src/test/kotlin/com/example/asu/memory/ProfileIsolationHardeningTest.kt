package com.example.asu.memory

import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.MessageDigest

/**
 * CP-08A-R1: closes the isolation gaps left by profile ownership.
 *
 * Every case runs against real Room/SQLite because each finding is a storage-boundary
 * problem: a race between two scope reads, a DELETE that only matched on fact_key, and a
 * trigger that purged an experience without checking its owner.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ProfileIsolationHardeningTest {

    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var manager: ActiveMemoryManager
    private var scope: ChatHistoryScope? = null

    private val profileA = ChatHistoryScope("profile-A", "session-A", 1L)
    private val profileB = ChatHistoryScope("profile-B", "session-B", 1L)

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        dbName = "cp08a-r1-${System.nanoTime()}.db"
        db = AppDatabase.create(app, dbName, allowMainThreadQueries = true)
        scope = profileA
        manager = ActiveMemoryManager.fromDatabase(db, { true }, { scope })
    }

    @After
    fun tearDown() {
        db.close()
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    // ---------- helpers ----------

    private fun digest24(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)

    private fun scopeDigest(scope: ChatHistoryScope): String =
        digest24(scope.profileId + ":" + scope.sessionId + ":" + scope.generation)

    /**
     * Creates a genuine D-attested TASK_MEMORY row plus its E projection for [owner], going
     * through the production one-shot permit transaction rather than raw inserts.
     */
    private suspend fun seedDExperience(owner: ChatHistoryScope, factKey: String): String {
        val now = System.currentTimeMillis()
        val generation = AuthorizationGeneration.snapshot().coerceAtLeast(1L)
        val consentGeneration = db.memoryControlDao().selectConsentState()!!.consentGeneration
        val evidence = factKey.takeLast(64).padStart(64, 'a')
        val fact = FactEntity(
            factKey = factKey,
            profileId = owner.profileId,
            factValue = "verified ${owner.profileId} action",
            timestamp = now,
            category = ActiveMemoryManager.Categories.TASK_MEMORY,
            source = ActiveMemoryManager.Provenance.D_ATTESTED_ACTION,
            verificationStatus = ActiveMemoryManager.Verification.VERIFIED,
            confidence = 0.9,
            updatedAt = now
        )
        val permit = DVerifiedMemoryWritePermitEntity(
            factKey = factKey,
            evidenceDigest = evidence,
            authorizationGeneration = generation,
            createdAt = now
        )
        val experience = DVerifiedActionExperienceEntity(
            factKey = factKey,
            profileDigest = digest24(owner.profileId),
            scopeDigest = scopeDigest(owner),
            action = "openApp",
            targetSummary = "target for ${owner.profileId}",
            targetPackage = "com.example.target",
            providerPackage = "com.example.target",
            providerInstallTime = 1L,
            providerVersion = "1.0",
            authorizationGeneration = generation,
            evidenceDigest = evidence,
            verifiedAt = now,
            issuedAt = now,
            attestationExpiresAt = now + 10_000L,
            recordedAt = now
        )
        assertNotNull(
            "seeding a D experience must succeed through the one-shot permit",
            db.dVerifiedMemoryWriteDao()
                .persistDVerifiedTaskMemory(fact, permit, experience, "hardening-task", consentGeneration)
        )
        return factKey
    }

    private fun dKeyFor(owner: ChatHistoryScope, suffix: Char = 'b'): String =
        "verified_action_${scopeDigest(owner)}_" + suffix.toString().repeat(64)

    /** An ordinary FACT owned by [owner], deliberately colliding with a D key. */
    private suspend fun insertOrdinaryFact(owner: ChatHistoryScope, factKey: String, value: String) {
        db.factDao().insertFact(
            FactEntity(
                factKey = factKey,
                profileId = owner.profileId,
                factValue = value,
                category = ActiveMemoryManager.Categories.FACT,
                source = ActiveMemoryManager.Provenance.USER_STATED,
                verificationStatus = ActiveMemoryManager.Verification.VERIFIED
            )
        )
    }

    // ---------- Finding A: profile switch during retrieval ----------

    @Test
    fun profileSwitchDuringRetrievalDiscardsPriorProfileContext() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")
        manager.savePreference("gaya", "ringkas")
        scope = profileB
        manager.saveStructuredFact("nama_pengguna", "Siti")
        scope = profileA

        // Deterministic seam: the read has already run against profile A when the
        // active profile switches to B.
        manager.duringContextRetrieval = { scope = profileB }
        val leaked = manager.retrieveRelevantContext("nama_pengguna gaya")
        manager.duringContextRetrieval = {}

        assertEquals("a switched scope must discard the whole result", "", leaked)
        assertFalse(leaked.contains("Budi"))
        assertFalse(leaked.contains("ringkas"))

        // The next retrieval, started under B, sees only B.
        val forB = manager.retrieveRelevantContext("nama_pengguna")
        assertTrue(forB.contains("Siti"))
        assertFalse(forB.contains("Budi"))
    }

    @Test
    fun historyResetDuringRetrievalDiscardsContext() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")

        manager.duringContextRetrieval = {
            scope = ChatHistoryScope(profileA.profileId, profileA.sessionId, profileA.generation + 1)
        }
        val leaked = manager.retrieveRelevantContext("nama_pengguna")
        manager.duringContextRetrieval = {}

        assertEquals("a new history generation invalidates the read", "", leaked)
    }

    @Test
    fun unchangedScopeStillReturnsContext() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")
        manager.duringContextRetrieval = { }
        val context = manager.retrieveRelevantContext("nama_pengguna")
        assertTrue("the same scope must still produce context", context.contains("Budi"))
    }

    // ---------- Finding B: profile-scoped E eviction ----------

    @Test
    fun evictionNeverDeletesAnotherProfilesCollidingFact() = runBlocking {
        val key = dKeyFor(profileB)
        seedDExperience(profileB, key)
        insertOrdinaryFact(profileA, key, "A ordinary fact")

        assertNotNull(db.factDao().getFactEntity(profileB.profileId, key))
        assertNotNull(db.factDao().getFactEntity(profileA.profileId, key))

        val evicted = db.dVerifiedMemoryWriteDao()
            .evictOldestProfileExperiences(profileB.profileId, digest24(profileB.profileId), 1)

        assertEquals("exactly the bounded experience row is evicted", 1, evicted)
        assertNull("B's D row is evicted", db.factDao().getFactEntity(profileB.profileId, key))
        assertNotNull(
            "A's ordinary fact with the same key must survive",
            db.factDao().getFactEntity(profileA.profileId, key)
        )
        assertEquals("A ordinary fact", db.factDao().getFact(profileA.profileId, key))
    }

    // ---------- Finding C: cross-profile E deletion ----------

    @Test
    fun deletingForeignOrdinaryFactDoesNotPurgeExperience() = runBlocking {
        val key = dKeyFor(profileB)
        seedDExperience(profileB, key)
        insertOrdinaryFact(profileA, key, "A ordinary fact")

        db.factDao().deleteFact(profileA.profileId, key)

        assertNull("A's own row is deleted", db.factDao().getFactEntity(profileA.profileId, key))
        assertNotNull("B's E projection must survive", db.dVerifiedMemoryWriteDao().getExperienceEntity(key))
        assertNotNull("B's D task memory must survive", db.factDao().getFactEntity(profileB.profileId, key))
    }

    @Test
    fun rawDeleteOfForeignCollidingFactDoesNotPurgeExperience() = runBlocking {
        val key = dKeyFor(profileB)
        seedDExperience(profileB, key)
        insertOrdinaryFact(profileA, key, "A ordinary fact")

        // Bypasses the DAO entirely: only the SQLite trigger can protect the experience.
        db.openHelper.writableDatabase.execSQL(
            "DELETE FROM memory_facts WHERE profile_id = '${profileA.profileId}' AND fact_key = '$key'"
        )

        assertNotNull("the trigger must not purge a foreign profile's experience",
            db.dVerifiedMemoryWriteDao().getExperienceEntity(key))
        assertNotNull(db.factDao().getFactEntity(profileB.profileId, key))
    }

    @Test
    fun clearingOneProfileDoesNotDeleteAnotherProfilesExperience() = runBlocking {
        val key = dKeyFor(profileB)
        seedDExperience(profileB, key)
        manager.saveStructuredFact("kota", "Bandung")

        val removed = manager.clearMemories()

        assertEquals(1, removed)
        assertNotNull("B's E projection survives A's clear",
            db.dVerifiedMemoryWriteDao().getExperienceEntity(key))
        assertNotNull(db.factDao().getFactEntity(profileB.profileId, key))
        assertEquals(0, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun deletingOwnTaskMemoryStillPurgesItsExperience() = runBlocking {
        val key = dKeyFor(profileB)
        seedDExperience(profileB, key)

        db.factDao().deleteFact(profileB.profileId, key)

        assertNull(db.factDao().getFactEntity(profileB.profileId, key))
        assertNull("the owner's own delete must clean up its E row",
            db.dVerifiedMemoryWriteDao().getExperienceEntity(key))
    }

    @Test
    fun settingsSnapshotHidesTaskMemoryFromAnotherSessionOfTheSameProfile() = runBlocking {
        // Same profile, different session: the D row belongs to a session that is no longer active.
        val oldSession = ChatHistoryScope(profileA.profileId, "session-OLD", 1L)
        val key = dKeyFor(oldSession)
        seedDExperience(oldSession, key)
        manager.saveStructuredFact("kota", "Bandung")

        val actions = MemorySettingsActions(manager) { scope }
        val view = actions.loadFacts(50)
        assertTrue("the snapshot must render for the owner: $view", view is MemorySettingsView.Ready)
        val visibleKeys = (view as MemorySettingsView.Ready).facts.map { it.factKey }

        assertTrue(visibleKeys.contains("kota"))
        assertFalse("another session's D task memory must not be listed", visibleKeys.contains(key))
        assertNotNull("the row still exists; it is only kept out of the current session view",
            db.factDao().getFactEntity(profileA.profileId, key))
    }

    @Test
    fun ownerDigestMismatchIsRejectedAtTheBoundary() = runBlocking {
        val key = dKeyFor(profileB)
        val now = System.currentTimeMillis()
        val generation = AuthorizationGeneration.snapshot().coerceAtLeast(1L)
        val consentGeneration = db.memoryControlDao().selectConsentState()!!.consentGeneration
        val evidence = "c".repeat(64)
        val fact = FactEntity(
            factKey = key,
            profileId = profileA.profileId,
            factValue = "mismatched owner",
            category = ActiveMemoryManager.Categories.TASK_MEMORY,
            source = ActiveMemoryManager.Provenance.D_ATTESTED_ACTION,
            verificationStatus = ActiveMemoryManager.Verification.VERIFIED
        )
        val permit = DVerifiedMemoryWritePermitEntity(key, evidence, generation, now)
        val experience = DVerifiedActionExperienceEntity(
            factKey = key,
            profileDigest = digest24(profileB.profileId),
            scopeDigest = scopeDigest(profileB),
            action = "openApp",
            targetSummary = "x",
            targetPackage = null,
            providerPackage = null,
            providerInstallTime = null,
            providerVersion = null,
            authorizationGeneration = generation,
            evidenceDigest = evidence,
            verifiedAt = now,
            issuedAt = now,
            attestationExpiresAt = now + 10_000L,
            recordedAt = now
        )

        val result = runCatching {
            db.dVerifiedMemoryWriteDao()
                .persistDVerifiedTaskMemory(fact, permit, experience, "hardening-task", consentGeneration)
        }
        assertTrue("owner and digest must agree", result.isFailure)
        assertNull(db.factDao().getFactEntity(profileA.profileId, key))
    }
}
