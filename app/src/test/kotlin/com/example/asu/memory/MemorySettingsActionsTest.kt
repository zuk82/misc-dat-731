package com.example.asu.memory

import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * CP-08A-R1A: the settings memory page must act on the owner it rendered.
 *
 * These cases drive the same [MemorySettingsActions] coordinator the activities use, against
 * real Room, so the outcome the UI shows is the outcome the database produced.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class MemorySettingsActionsTest {

    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var manager: ActiveMemoryManager
    private lateinit var actions: MemorySettingsActions
    private var scope: ChatHistoryScope? = null

    private val profileA = ChatHistoryScope("profile-A", "session-A", 1L)
    private val profileB = ChatHistoryScope("profile-B", "session-B", 1L)

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        dbName = "cp08a-r1a-${System.nanoTime()}.db"
        db = AppDatabase.create(app, dbName, allowMainThreadQueries = true)
        scope = profileA
        manager = ActiveMemoryManager.fromDatabase(db, { true }, { scope })
        actions = MemorySettingsActions(manager) { scope }
    }

    @After
    fun tearDown() {
        db.close()
        RuntimeEnvironment.getApplication().deleteDatabase(dbName)
    }

    private suspend fun consentGeneration(): Long =
        db.memoryControlDao().selectConsentState()!!.consentGeneration

    private suspend fun seedBothProfiles() {
        manager.saveStructuredFact("kota", "Bandung")
        scope = profileB
        manager.saveStructuredFact("kota", "Surabaya")
        scope = profileA
    }

    private suspend fun renderedScope(): ChatHistoryScope {
        val view = actions.loadFacts(50)
        assertTrue("render must succeed for an owner: $view", view is MemorySettingsView.Ready)
        return (view as MemorySettingsView.Ready).scope
    }

    // ---------- Finding A: bulk clear is bound to the rendered profile ----------

    @Test
    fun bulkClearUnderStaleScopeIsCancelledAndDeletesNothing() = runBlocking {
        seedBothProfiles()
        val rendered = renderedScope()
        assertEquals(profileA, rendered)
        val consentBefore = consentGeneration()

        // The page stays open while the profile switches to B.
        scope = profileB
        val outcome = actions.clearAll(rendered)

        assertEquals(MemoryActionOutcome.ScopeChanged, outcome)
        assertEquals("A's memory must survive", "Bandung", db.factDao().getFact(profileA.profileId, "kota"))
        assertEquals("B's memory must survive", "Surabaya", db.factDao().getFact(profileB.profileId, "kota"))
        assertEquals("a cancelled clear must not rotate consent", consentBefore, consentGeneration())
    }

    @Test
    fun freshClearRemovesOnlyTheRenderedProfileAndRotatesConsent() = runBlocking {
        seedBothProfiles()
        scope = profileB
        val rendered = renderedScope()
        assertEquals(profileB, rendered)
        val consentBefore = consentGeneration()

        val outcome = actions.clearAll(rendered)

        assertTrue("the rendered profile is cleared: $outcome", outcome is MemoryActionOutcome.Deleted)
        assertEquals(1, (outcome as MemoryActionOutcome.Deleted).rows)
        assertNull(db.factDao().getFactEntity(profileB.profileId, "kota"))
        assertEquals("A's memory is untouched", "Bandung", db.factDao().getFact(profileA.profileId, "kota"))
        assertTrue(
            "consent generation still rotates globally (conservative cross-profile invalidation)",
            consentGeneration() > consentBefore
        )
    }

    @Test
    fun bulkClearWithNothingStoredReportsNotFound() = runBlocking {
        val rendered = renderedScope()
        val outcome = actions.clearAll(rendered)
        assertEquals(MemoryActionOutcome.NotFound, outcome)
    }

    // ---------- Finding B: honest outcomes ----------

    @Test
    fun deleteReportsAffectedRowsOnlyWhenTheRowWasRemoved() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        val rendered = renderedScope()

        val outcome = actions.deleteFact(rendered, "kota")

        assertEquals(MemoryActionOutcome.Deleted(1), outcome)
        assertNull(db.factDao().getFactEntity(profileA.profileId, "kota"))
    }

    @Test
    fun deleteAfterScopeChangeIsCancelledAndReportsNoSuccess() = runBlocking {
        seedBothProfiles()
        val rendered = renderedScope()

        scope = profileB
        val outcome = actions.deleteFact(rendered, "kota")

        assertEquals(MemoryActionOutcome.ScopeChanged, outcome)
        assertNotNull("A's row must survive a stale delete", db.factDao().getFactEntity(profileA.profileId, "kota"))
        assertNotNull("B's row must never be the substitute target", db.factDao().getFactEntity(profileB.profileId, "kota"))
    }

    @Test
    fun deleteOfAbsentRowIsNotFoundNotSuccess() = runBlocking {
        val rendered = renderedScope()
        val outcome = actions.deleteFact(rendered, "tidak_ada")
        assertEquals(MemoryActionOutcome.NotFound, outcome)
    }

    @Test
    fun deleteDoesNotTouchCollidingKeyOwnedByAnotherProfile() = runBlocking {
        seedBothProfiles()
        val rendered = renderedScope()

        val outcome = actions.deleteFact(rendered, "kota")

        assertEquals(MemoryActionOutcome.Deleted(1), outcome)
        assertEquals("B keeps its own row for the same key", "Surabaya", db.factDao().getFact(profileB.profileId, "kota"))
    }

    // ---------- Finding C: no owner means no data and no recursion ----------

    @Test
    fun loadWithoutOwnerShowsNothingAndIsStable() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        scope = null

        val first = actions.loadFacts(50)
        val second = actions.loadFacts(50)

        assertEquals(MemorySettingsView.Unavailable, first)
        assertEquals("repeated loads must stay stable, never reschedule work", first, second)
        // The stored row is still there: it is simply never exposed without an owner.
        assertEquals("Bandung", db.factDao().getFact(profileA.profileId, "kota"))
    }

    @Test
    fun loadBecomesStaleWhenTheOwnerChangesDuringTheRead() = runBlocking {
        manager.saveStructuredFact("kota", "Bandung")
        actions.afterFactsRead = { scope = profileB }

        val view = actions.loadFacts(50)
        actions.afterFactsRead = {}

        assertEquals("a snapshot from a gone owner must never render", MemorySettingsView.Stale, view)
    }

    @Test
    fun loadReturnsOnlyTheRenderedOwnerFacts() = runBlocking {
        seedBothProfiles()

        val view = actions.loadFacts(50) as MemorySettingsView.Ready

        assertEquals(profileA, view.scope)
        assertEquals(1, view.facts.size)
        assertEquals("Bandung", view.facts.single().factValue)
        assertTrue("no other profile's value may appear", view.facts.none { it.factValue == "Surabaya" })
    }
}
