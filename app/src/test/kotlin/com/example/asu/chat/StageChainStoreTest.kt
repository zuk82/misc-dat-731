package com.example.asu.chat

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

private class MemoryPreferences : InvocationHandler {
    private val values = mutableMapOf<String, Any?>()
    val instance: SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
        this
    ) as SharedPreferences

    fun seed(key: String, value: String) {
        values[key] = value
    }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val key = args?.getOrNull(0) as? String
        return when (method.name) {
            "getAll" -> HashMap(values)
            "getString" -> values[key] as? String ?: args?.getOrNull(1) as? String
            "getStringSet" -> (values[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet()
                ?: (args?.getOrNull(1) as? Set<*>)?.filterIsInstance<String>()?.toMutableSet()
            "getInt" -> values[key] as? Int ?: (args?.getOrNull(1) as? Int ?: 0)
            "getLong" -> values[key] as? Long ?: (args?.getOrNull(1) as? Long ?: 0L)
            "getFloat" -> values[key] as? Float ?: (args?.getOrNull(1) as? Float ?: 0f)
            "getBoolean" -> values[key] as? Boolean ?: (args?.getOrNull(1) as? Boolean ?: false)
            "contains" -> values.containsKey(key)
            "edit" -> editor()
            "registerOnSharedPreferenceChangeListener",
            "unregisterOnSharedPreferenceChangeListener" -> null
            "toString" -> "MemoryPreferences"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.getOrNull(0)
            else -> null
        }
    }

    private fun editor(): SharedPreferences.Editor {
        val handler = InvocationHandler { proxy, method, args ->
            val key = args?.getOrNull(0) as? String
            when (method.name) {
                "putString", "putInt", "putLong", "putFloat", "putBoolean", "putStringSet" -> {
                    val value = args?.getOrNull(1)
                    values[key!!] = if (value is Set<*>) value.toSet() else value
                    proxy
                }
                "remove" -> { values.remove(key); proxy }
                "clear" -> { values.clear(); proxy }
                "commit" -> true
                "apply" -> null
                "toString" -> "MemoryPreferences.Editor"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                else -> null
            }
        }
        return Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
            handler
        ) as SharedPreferences.Editor
    }
}

private class MemoryContext(prefs: SharedPreferences) : ContextWrapper(null) {
    private val sharedPrefs = prefs
    override fun getApplicationContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = sharedPrefs
}

class StageChainStoreTest {
    @Before
    fun setUp() = StageChainStore.clearAllForTest()

    @After
    fun tearDown() = StageChainStore.clearAllForTest()

    private fun state(id: String, savedAt: Long = System.currentTimeMillis()) =
        ChainState(id, "Bangun sistem di VPS", true, 2, 1, 1, "catatan kerja", savedAt)



    @Test
    fun stageChainOperationIdsSurviveJsonAndAccumulateAcrossStages() {
        val chain = ChainState(
            taskId = "stage-2",
            goal = "send message",
            wantsContinue = true,
            stage = 2,
            repairsLeft = 1,
            checksLeft = 2,
            notes = "",
            chainId = "logical-chain",
            dAttestationOperationIds = setOf("logical-chain", "stage-1", "stage-2")
        )
        val restored = StageChainStore.fromJson(StageChainStore.toJson(chain))
        assertEquals(setOf("logical-chain", "stage-1", "stage-2"), restored.dAttestationOperationIds)
        assertEquals("stage-2", restored.dAttestationOperationId)
    }

    @Test
    fun legacySnapshotsRestoreCurrentDOperationIdentityWhenHistoryFieldIsAbsent() {
        val legacy = StageChainStore.toJson(state("legacy-task").copy(chainId = "logical-chain"))
        legacy.remove("dAttestationOperationIds")
        assertEquals(setOf("legacy-task"), StageChainStore.fromJson(legacy).dAttestationOperationIds)

        val prePlan = ChainState("", "goal", false, 1, 0, 0, "", chainId = "logical-chain")
        assertEquals(setOf("logical-chain"), prePlan.dAttestationOperationIds)
    }

    @Test
    fun dAttestationOperationIdUsesCurrentTaskAndFallsBackBeforePlanning() {
        val pending = ChainState(
            taskId = "",
            goal = "open Spotify",
            wantsContinue = false,
            stage = 1,
            repairsLeft = 0,
            checksLeft = 0,
            notes = "",
            chainId = "logical-chain-operation"
        )
        assertEquals("logical-chain-operation", pending.dAttestationOperationId)

        val planned = pending.copy(taskId = "planner-task-stage-2")
        assertEquals("planner-task-stage-2", planned.dAttestationOperationId)
        assertEquals("logical-chain-operation", planned.chainId)
    }

    @Test
    fun provenOutcomesRoundTripAndLegacyChainsDefaultToEmpty() {
        val ledger = state("ledger").copy(provenOutcomes = setOf("PHOTO_CAPTURE"))
        val restored = StageChainStore.fromJson(StageChainStore.toJson(ledger))
        assertEquals(setOf("PHOTO_CAPTURE"), restored.provenOutcomes)

        val legacy = org.json.JSONObject()
            .put("savedAt", 1L)
            .put("taskId", "legacy")
            .put("goal", "g")
            .put("wantsContinue", true)
            .put("stage", 1)
            .put("repairsLeft", 0)
            .put("checksLeft", 0)
            .put("notes", "")
        assertTrue(StageChainStore.fromJson(legacy).provenOutcomes.isEmpty())
    }

    @Test
    fun saveRemoveAndListWorkWithoutAndroidStorage() {
        StageChainStore.save(null, state("a"))
        StageChainStore.save(null, state("b"))
        assertEquals(setOf("a", "b"), StageChainStore.all(null).map { it.taskId }.toSet())
        StageChainStore.remove(null, "a")
        assertEquals(listOf("b"), StageChainStore.all(null).map { it.taskId })
    }

    @Test
    fun saveLoadsExistingPersistedChainsBeforeWriting() {
        val prefs = MemoryPreferences()
        val existing = state("restored")
        prefs.seed("chains", JSONArray().put(StageChainStore.toJson(existing)).toString())
        val context = MemoryContext(prefs.instance)

        StageChainStore.save(context, state("new"))

        assertEquals(setOf("restored", "new"), StageChainStore.all(context).map { it.taskId }.toSet())
        StageChainStore.clearAllForTest()
        assertEquals(setOf("restored", "new"), StageChainStore.all(context).map { it.taskId }.toSet())
    }

    @Test
    fun removeLoadsAndDeletesPersistedChainBeforeAnyListRead() {
        val prefs = MemoryPreferences()
        prefs.seed("chains", JSONArray().put(StageChainStore.toJson(state("restored"))).toString())
        val context = MemoryContext(prefs.instance)

        StageChainStore.remove(context, "restored")

        assertTrue(StageChainStore.all(context).isEmpty())
        StageChainStore.clearAllForTest()
        assertTrue(StageChainStore.all(context).isEmpty())
    }

    @Test
    fun jsonRoundTripKeepsAllFields() {
        val s = state("x").copy(chainId = "logical-chain")
        val back = StageChainStore.fromJson(StageChainStore.toJson(s))
        assertEquals(s, back)
    }

    @Test
    fun legacySnapshotsDefaultChainIdToTheirTaskId() {
        val legacy = StageChainStore.toJson(state("legacy"))
        legacy.remove("chainId")
        assertEquals("legacy", StageChainStore.fromJson(legacy).chainId)
    }

    @Test
    fun legacySnapshotsDefaultRequestSequenceToZero() {
        val legacy = StageChainStore.toJson(state("legacy"))
        legacy.remove("requestSequence")
        assertEquals(0L, StageChainStore.fromJson(legacy).requestSequence)
    }

    @Test
    fun jsonRoundTripKeepsRequestSequence() {
        val original = state("ordered").copy(requestSequence = 1_700_000_000_000_000_123L)
        assertEquals(original, StageChainStore.fromJson(StageChainStore.toJson(original)))
    }

    @Test
    fun removeChainDeletesEveryPersistedStageSnapshotForThatChain() {
        StageChainStore.save(null, state("stage-1").copy(chainId = "root-chain"))
        StageChainStore.save(null, state("stage-2").copy(chainId = "root-chain"))
        StageChainStore.save(null, state("other").copy(chainId = "other-chain"))

        StageChainStore.removeChain(null, "root-chain")

        assertEquals(listOf("other"), StageChainStore.all(null).map { it.taskId })
    }

    @Test
    fun latestByChainReturnsOnlyTheNewestStageSnapshot() {
        StageChainStore.save(null, state("stage-1", savedAt = 1_000L).copy(chainId = "root-chain"))
        StageChainStore.save(null, state("other", savedAt = 1_500L).copy(chainId = "other-chain"))
        StageChainStore.save(null, state("stage-2", savedAt = 2_000L).copy(chainId = "root-chain"))

        assertEquals(
            listOf("other", "stage-2"),
            StageChainStore.latestByChain(null, now = 2_001L).map { it.taskId }
        )
    }

    @Test
    fun latestByChainPrefersHigherStageWhenSnapshotsShareTimestamp() {
        StageChainStore.save(null, state("stage-2", savedAt = 2_000L).copy(stage = 2, chainId = "root-chain"))
        StageChainStore.save(null, state("stage-3", savedAt = 2_000L).copy(stage = 3, chainId = "root-chain"))

        assertEquals(
            listOf("stage-3"),
            StageChainStore.latestByChain(null, now = 2_001L).map { it.taskId }
        )
    }

    @Test
    fun latestByChainMergesRoomBackedSnapshotsWithPreferenceSnapshots() {
        StageChainStore.save(null, state("stored-stage-2", savedAt = 2_000L).copy(stage = 2, chainId = "root-chain"))
        val roomSnapshot = state("room-stage-3", savedAt = 2_000L).copy(stage = 3, chainId = "root-chain")

        assertEquals(
            listOf("room-stage-3"),
            StageChainStore.latestByChain(null, additional = listOf(roomSnapshot), now = 2_001L).map { it.taskId }
        )
    }

    @Test
    fun expiredOldSnapshotDoesNotHideTheLatestStageSnapshot() {
        StageChainStore.save(null, state("old-stage", savedAt = 1_000L).copy(chainId = "root-chain"))
        StageChainStore.save(null, state("new-stage", savedAt = 90_000_000_000L).copy(chainId = "root-chain"))

        assertEquals(
            listOf("new-stage"),
            StageChainStore.latestByChain(null, now = 90_000_001_000L).map { it.taskId }
        )
    }

    @Test
    fun expiredChainsAreDroppedAndPersisted() {
        val now = 100_000_000_000L
        StageChainStore.save(null, state("old", savedAt = now - 25 * 60 * 60 * 1000L))
        StageChainStore.save(null, state("new", savedAt = now - 1_000L))
        val ids = StageChainStore.all(null, now).map { it.taskId }
        assertTrue("new" in ids)
        assertFalse("old" in ids)
    }

    @Test
    fun blankTaskIdIsIgnoredAndSecretsInGoalAreRedacted() {
        StageChainStore.save(null, state(""))
        assertTrue(StageChainStore.all(null).isEmpty())
        StageChainStore.save(null, state("s").copy(goal = "login password: rahasia123 ke server"))
        assertFalse(StageChainStore.all(null).first().goal.contains("rahasia123"))
    }
}
