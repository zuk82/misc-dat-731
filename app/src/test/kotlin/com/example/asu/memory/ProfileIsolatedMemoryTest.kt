package com.example.asu.memory

import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * CP-08A: active memory is owned by exactly one durable profile.
 *
 * These tests run against a real Room/SQLite database so profile scoping is proven at the
 * storage boundary, not in a hand-rolled fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ProfileIsolatedMemoryTest {

    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var manager: ActiveMemoryManager
    private var scope: ChatHistoryScope? = null

    private val profileA = ChatHistoryScope("profile-A", "session-A", 1L)
    private val profileB = ChatHistoryScope("profile-B", "session-B", 2L)

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        dbName = "cp08a-${System.nanoTime()}.db"
        db = AppDatabase.create(app, dbName, allowMainThreadQueries = true)
        scope = profileA
        manager = ActiveMemoryManager.fromDatabase(db, { true }, { scope })
    }

    @After
    fun tearDown() {
        db.close()
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    @Test
    fun profileAReadsItsOwnFactBack() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")

        assertEquals("Budi", manager.getFact("nama_pengguna"))
        assertTrue(manager.retrieveRelevantContext("nama_pengguna").contains("Budi"))
    }

    @Test
    fun profileBCannotReadProfileAFacts() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")
        manager.savePreference("gaya", "ringkas")

        scope = profileB

        assertNull("cross-profile getFact must fail closed", manager.getFact("nama_pengguna"))
        val contextB = manager.retrieveRelevantContext("nama_pengguna gaya")
        assertFalse("profile A fact must not leak into profile B context", contextB.contains("Budi"))
        assertFalse(contextB.contains("ringkas"))
        assertTrue("profile B sees nothing it does not own", manager.listMemorySummaries(50).isEmpty())
    }

    @Test
    fun bothProfilesOwnTheSameFactKeyIndependently() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        scope = profileB
        manager.saveStructuredFact("kota", "Surabaya")

        assertEquals("Surabaya", manager.getFact("kota"))
        scope = profileA
        assertEquals("Bandung", manager.getFact("kota"))

        assertEquals(1, db.factDao().countFactsForProfile(profileA.profileId))
        assertEquals(1, db.factDao().countFactsForProfile(profileB.profileId))
    }

    @Test
    fun duplicateKeyInsideOneProfileStaysDeterministic() = runBlocking {
        manager.saveStructuredFact(
            "warna", "Biru",
            verificationStatus = ActiveMemoryManager.Verification.UNVERIFIED,
            confidence = 0.5
        )
        manager.saveStructuredFact("warna", "Biru", confidence = 0.95)

        assertEquals("one row per (profile, key)", 1, db.factDao().countFactsForProfile(profileA.profileId))
        val stored = db.factDao().getFactEntity(profileA.profileId, "warna")!!
        assertEquals(0.95, stored.confidence, 0.0001)
        assertEquals(ActiveMemoryManager.Verification.VERIFIED, stored.verificationStatus)
    }

    @Test
    fun missingProfileIdentityFailsClosedOnWrite() = runBlocking {
        scope = null

        val rejected = runCatching { manager.saveStructuredFact("kota", "Bandung") }
        assertTrue("a write without an owner must be refused", rejected.isFailure)
        assertEquals(0, db.factDao().countQuarantinedFacts())
        assertEquals(0, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun missingProfileIdentityReturnsEmptyReads() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        scope = null

        assertNull(manager.getFact("kota"))
        assertEquals("", manager.retrieveRelevantContext("kota"))
        assertTrue(manager.listMemorySummaries(50).isEmpty())
        assertFalse("deletion must not run without an owner", manager.deleteMemory("kota"))
        assertEquals("the row is untouched", 1, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun deletionIsScopedToTheOwningProfile() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        scope = profileB
        manager.saveStructuredFact("kota", "Surabaya")

        // Profile B deletes its own key; profile A's row with the same key must survive.
        assertTrue(manager.deleteMemory("kota"))
        assertEquals(0, db.factDao().countFactsForProfile(profileB.profileId))
        assertEquals(1, db.factDao().countFactsForProfile(profileA.profileId))

        scope = profileA
        assertEquals("Bandung", manager.getFact("kota"))
    }

    @Test
    fun clearingMemoriesOnlyTouchesTheActiveProfile() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        scope = profileB
        manager.saveStructuredFact("kota", "Surabaya")

        val removed = manager.clearMemories()

        assertEquals(1, removed)
        assertEquals(0, db.factDao().countFactsForProfile(profileB.profileId))
        assertEquals("profile A memory must survive profile B clear", 1, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun unownedRowCannotBeCreatedAtTheSqliteBoundary() = runBlocking {
        // Pre-v16 legacy rows keep existing; a NEW ownerless row must be refused by SQLite,
        // not only by the manager that happens to call the DAO.
        val rawInsert = runCatching {
            db.openHelper.writableDatabase.execSQL(
                """
                INSERT INTO memory_facts
                (fact_key, fact_value, timestamp, category, source, verification_status, confidence, updated_at, profile_id)
                VALUES ('legacy_kota', 'Jakarta', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, NULL)
                """.trimIndent()
            )
        }
        assertTrue("raw unowned insert must abort", rawInsert.isFailure)

        val blankOwner = runCatching {
            db.openHelper.writableDatabase.execSQL(
                """
                INSERT INTO memory_facts
                (fact_key, fact_value, timestamp, category, source, verification_status, confidence, updated_at, profile_id)
                VALUES ('legacy_kota', 'Jakarta', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, '   ')
                """.trimIndent()
            )
        }
        assertTrue("blank owner must abort", blankOwner.isFailure)

        val daoInsert = runCatching {
            db.factDao().insertFactRow(FactEntity(factKey = "legacy_kota", factValue = "Jakarta"))
        }
        assertTrue("direct DAO insert without an owner must abort", daoInsert.isFailure)

        assertEquals("nothing was created", 0, db.factDao().countQuarantinedFacts())
        assertEquals(0, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun ownedRowCannotBeDowngradedToUnowned() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")

        val downgrade = runCatching {
            db.openHelper.writableDatabase.execSQL(
                "UPDATE memory_facts SET profile_id = NULL WHERE fact_key = 'kota'"
            )
        }
        assertTrue("update to an unowned state must abort", downgrade.isFailure)
        assertEquals("Bandung", manager.getFact("kota"))
        assertEquals(1, db.factDao().countFactsForProfile(profileA.profileId))
    }

    @Test
    fun profileSwitchDoesNotRetainPreviousContext() = runBlocking {
        manager.saveStructuredFact("nama_pengguna", "Budi")
        assertTrue(manager.retrieveRelevantContext("nama_pengguna").contains("Budi"))

        scope = profileB
        manager.saveStructuredFact("nama_pengguna", "Siti")

        val switched = manager.retrieveRelevantContext("nama_pengguna")
        assertTrue(switched.contains("Siti"))
        assertFalse("the previous profile's context must not persist", switched.contains("Budi"))
    }

    @Test
    fun disabledConsentStillBlocksRetrievalAndWrites() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        assertTrue(manager.setMemoryEnabled(false))

        assertEquals("", manager.retrieveRelevantContext("kota"))
        val rejected = runCatching { manager.saveStructuredFact("kota2", "Bogor") }
        assertTrue(rejected.isFailure)
    }
}
