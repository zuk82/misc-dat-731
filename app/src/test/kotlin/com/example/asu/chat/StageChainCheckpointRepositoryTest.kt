package com.example.asu.chat

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

class StageChainCheckpointRepositoryTest {
    @Before
    fun setUp() = StageChainStore.clearAllForTest()

    @After
    fun tearDown() = StageChainStore.clearAllForTest()

    private fun state(
        taskId: String,
        chainId: String = "logical-chain",
        stage: Int = 1,
        savedAt: Long = System.currentTimeMillis()
    ) = ChainState(
        taskId = taskId,
        goal = "Bangun sistem otonom",
        wantsContinue = true,
        stage = stage,
        repairsLeft = 1,
        checksLeft = 2,
        notes = "catatan kerja",
        savedAt = savedAt,
        chainId = chainId
    )

    /**
     * [failWrites] loses that many compare-and-set races before the next write succeeds,
     * mimicking a concurrent writer. [writeAvailable] models an unavailable Room write path
     * and can be flipped mid-test.
     */
    private fun dao(
        rows: List<PlannerEntity> = emptyList(),
        cleared: MutableList<String> = mutableListOf(),
        failRead: Boolean = false,
        failWrites: Int = 0,
        writeAvailable: () -> Boolean = { true }
    ): PlannerDao {
        val storedRows = rows.toMutableList()
        var remainingLostWrites = failWrites
        return Proxy.newProxyInstance(
            PlannerDao::class.java.classLoader,
            arrayOf(PlannerDao::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getTasksWithStageChainState" -> {
                    if (failRead) throw IllegalStateException("Room unavailable")
                    storedRows.filter { it.stageChainState.isNotBlank() }
                }
                "compareAndSet" -> {
                    when {
                        !writeAvailable() -> 0
                        remainingLostWrites > 0 -> {
                            remainingLostWrites -= 1
                            0
                        }
                        else -> {
                            val observed = args!![0] as PlannerEntity
                            val next = args[1] as PlannerEntity
                            val index = storedRows.indexOf(observed)
                            if (index < 0) 0 else {
                                storedRows[index] = next
                                if (next.stageChainState.isBlank()) cleared += observed.taskId
                                1
                            }
                        }
                    }
                }
                else -> null
            }
        } as PlannerDao
    }

    private fun roomRow(snapshot: ChainState, status: String = PlannerStatus.READY) = PlannerEntity(
        taskId = snapshot.taskId,
        userGoal = snapshot.goal,
        status = status,
        stepsJson = "[]",
        stageChainState = StageChainCheckpointRepository(dao()).encode(snapshot)
    )

    private val context: Context
        get() = ContextWrapper(null)

    @Test
    fun encodeRedactsSensitiveGoalAndDecodePreservesCheckpointFields() {
        val repository = StageChainCheckpointRepository(dao())
        val original = state("task-1").copy(goal = "Deploy server password: rahasia123")

        val encoded = repository.encode(original)
        val decoded = repository.decode(encoded) ?: error("Encoded checkpoint did not decode")

        assertFalse(encoded.contains("rahasia123"))
        assertEquals(original.copy(goal = decoded.goal), decoded)
        assertEquals(original.chainId, decoded.chainId)
        assertEquals(original.stage, decoded.stage)
    }

    @Test
    fun latestMergesRoomAndPreferenceSnapshotsAndSelectsNewestStage() = kotlinx.coroutines.runBlocking {
        val now = System.currentTimeMillis()
        val preferenceSnapshot = state("pref-stage-2", stage = 2, savedAt = now - 1_000L)
        val roomSnapshot = state("room-stage-3", stage = 3, savedAt = now)
        StageChainStore.save(null, preferenceSnapshot)
        val roomTask = PlannerEntity(
            taskId = roomSnapshot.taskId,
            userGoal = roomSnapshot.goal,
            status = PlannerStatus.READY,
            stepsJson = "[]",
            stageChainState = StageChainCheckpointRepository(dao()).encode(roomSnapshot)
        )
        val repository = StageChainCheckpointRepository(dao(listOf(roomTask)))

        val latest = repository.latest(context)

        assertEquals(listOf("room-stage-3"), latest.map { it.taskId })
    }

    @Test
    fun roomReadFailureFallsBackToPreferenceCheckpoint() = kotlinx.coroutines.runBlocking {
        val saved = state("preference-only")
        StageChainStore.save(null, saved)
        val repository = StageChainCheckpointRepository(dao(failRead = true))

        assertTrue(repository.latest(context).isEmpty())
        assertEquals(listOf(saved), StageChainStore.all(null))
    }

    @Test
    fun clearRemovesAllRoomAndPreferenceSnapshotsForLogicalChain() = kotlinx.coroutines.runBlocking {
        val cleared = mutableListOf<String>()
        val first = state("stage-1", stage = 1)
        val second = state("stage-2", stage = 2)
        val unrelated = state("other-chain", chainId = "other")
        StageChainStore.save(null, first)
        StageChainStore.save(null, second)
        StageChainStore.save(null, unrelated)
        val rows = listOf(first, second, unrelated).map { chain ->
            PlannerEntity(
                taskId = chain.taskId,
                userGoal = chain.goal,
                status = PlannerStatus.READY,
                stepsJson = "[]",
                stageChainState = StageChainCheckpointRepository(dao()).encode(chain)
            )
        }
        val repository = StageChainCheckpointRepository(dao(rows, cleared))

        repository.clear(context, "logical-chain")

        assertEquals(setOf("stage-1", "stage-2"), cleared.toSet())
        assertEquals(listOf("other-chain"), StageChainStore.all(null).map { it.taskId })
    }

    @Test
    fun pendingRevocationIsRoomDurableAndFencesEverySnapshotOfTheLogicalChain() = kotlinx.coroutines.runBlocking {
        val older = state("stage-1", stage = 1).copy(
            dAttestationOperationIds = setOf("logical-chain", "stage-1")
        )
        val chain = state("stage-2", stage = 2).copy(
            dAttestationOperationIds = setOf("logical-chain", "stage-1", "stage-2")
        )
        val rows = listOf(older, chain).map { snapshot ->
            PlannerEntity(
                taskId = snapshot.taskId,
                userGoal = snapshot.goal,
                status = if (snapshot == chain) PlannerStatus.CANCELLED else PlannerStatus.READY,
                stepsJson = "[]",
                stageChainState = StageChainCheckpointRepository(dao()).encode(snapshot)
            )
        }
        val dao = dao(rows)
        val repository = StageChainCheckpointRepository(dao)

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, chain.chainId, setOf("stage-3"))
        )
        StageChainStore.clearAllForTest() // Simulate process-cache loss.

        assertTrue("One pending marker must block every older snapshot in the chain", repository.latest(context).isEmpty())
        val pending = repository.pendingRevocations().single()
        assertEquals(
            setOf("logical-chain", "stage-1", "stage-2", "stage-3"),
            pending.dAttestationOperationIds
        )

        assertTrue(repository.clear(context, chain.chainId))
        assertTrue(repository.pendingRevocations().isEmpty())
        assertTrue(repository.latest(context).isEmpty())
    }
    @Test
    fun blankChainIdDoesNotTouchRoomOrPreferences() = kotlinx.coroutines.runBlocking {
        val cleared = mutableListOf<String>()
        val repository = StageChainCheckpointRepository(dao(cleared = cleared))
        repository.clear(context, " ")

        assertTrue(cleared.isEmpty())
    }

    @Test
    fun failedRoomWriteLeavesTheChainUnfencedAndRecoverable() = kotlinx.coroutines.runBlocking {
        val snapshot = state("stage-1").copy(dAttestationOperationIds = setOf("logical-chain", "stage-1"))
        val repository = StageChainCheckpointRepository(
            dao(listOf(roomRow(snapshot)), writeAvailable = { false })
        )

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-1"))
        )
        assertTrue("A failed fence must never look pending", repository.pendingRevocations().isEmpty())
        assertEquals(
            "Without a durable fence the chain must stay visible so the caller cannot claim it is retired",
            listOf("stage-1"),
            repository.latest(context).map { it.taskId }
        )
    }

    @Test
    fun lostCompareAndSetRaceIsRetriedAndStillFencesTheChain() = kotlinx.coroutines.runBlocking {
        val snapshot = state("stage-1").copy(dAttestationOperationIds = setOf("logical-chain", "stage-1"))
        val repository = StageChainCheckpointRepository(dao(listOf(roomRow(snapshot)), failWrites = 2))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-2"))
        )
        assertTrue("A fenced chain must not be recoverable", repository.latest(context).isEmpty())
        assertEquals(
            setOf("logical-chain", "stage-1", "stage-2"),
            repository.pendingRevocations().single().dAttestationOperationIds
        )
    }

    @Test
    fun roomReadFailureCannotFenceAndKeepsRecoveryBlocked() = kotlinx.coroutines.runBlocking {
        val repository = StageChainCheckpointRepository(dao(failRead = true))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-1"))
        )
        assertTrue(repository.pendingRevocations().isEmpty())
        assertTrue("An unreadable Room must not authorize recovery", repository.latest(context).isEmpty())
    }

    @Test
    fun corruptSoleSnapshotOwnerFailsClosed() = kotlinx.coroutines.runBlocking {
        val corrupt = PlannerEntity(
            taskId = "stage-1",
            userGoal = "Bangun sistem otonom",
            status = PlannerStatus.RUNNING,
            stepsJson = "[]",
            stageChainState = "{not-json"
        )
        val repository = StageChainCheckpointRepository(dao(listOf(corrupt)))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-1"))
        )
        assertTrue(repository.pendingRevocations().isEmpty())
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun failedCheckpointClearRetainsThePendingMarker() = kotlinx.coroutines.runBlocking {
        val snapshot = state("stage-1").copy(dAttestationOperationIds = setOf("logical-chain", "stage-1"))
        var writable = true
        val repository = StageChainCheckpointRepository(
            dao(listOf(roomRow(snapshot)), writeAvailable = { writable })
        )
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-1"))
        )

        writable = false
        assertFalse("A failed clear must report failure", repository.clear(context, "logical-chain"))
        assertEquals(
            "A failed clear must never drop the fence",
            listOf("stage-1"),
            repository.pendingRevocations().map { it.taskId }
        )
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun clearRetiresSchedulingMetadataWithoutDestroyingProvenEvidence() = kotlinx.coroutines.runBlocking {
        val proven = state("stage-1").copy(
            dAttestationOperationIds = setOf("logical-chain", "stage-1"),
            provenOutcomes = setOf("kirim-pesan")
        )
        val dao = dao(listOf(roomRow(proven, status = PlannerStatus.SUCCEEDED)))
        val repository = StageChainCheckpointRepository(dao)

        assertTrue(repository.clear(context, "logical-chain"))

        val retained = dao.getTasksWithStageChainState().single().stageChainState
        assertTrue("Verified evidence must survive scheduling cleanup", retained.isNotBlank())
        val json = org.json.JSONObject(retained)
        assertTrue(json.optBoolean("closed"))
        assertFalse("Retiring a verified chain must not leave a pending revocation", json.has("revocationPending"))
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun refencingAnAlreadyFencedChainUnionsNewOperationIds() = kotlinx.coroutines.runBlocking {
        val snapshot = state("stage-1").copy(dAttestationOperationIds = setOf("logical-chain", "stage-1"))
        val repository = StageChainCheckpointRepository(dao(listOf(roomRow(snapshot))))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-1"))
        )
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, "logical-chain", setOf("stage-3"))
        )
        assertEquals(
            setOf("logical-chain", "stage-1", "stage-3"),
            repository.pendingRevocations().single().dAttestationOperationIds
        )
    }

    @Test
    fun pendingRevocationSurvivesAFreshRepositoryInstanceAfterProcessDeath() = kotlinx.coroutines.runBlocking {
        val older = state("stage-1", stage = 1).copy(dAttestationOperationIds = setOf("logical-chain", "stage-1"))
        val newer = state("stage-2", stage = 2).copy(
            dAttestationOperationIds = setOf("logical-chain", "stage-2")
        )
        val dao = dao(listOf(roomRow(older), roomRow(newer)))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            StageChainCheckpointRepository(dao).markRevocationPending(context, "logical-chain", setOf("stage-2"))
        )

        // A new repository stands in for a restarted process with no in-memory state.
        val restarted = StageChainCheckpointRepository(dao)
        assertTrue("A pending marker must block every snapshot after restart", restarted.latest(context).isEmpty())
        assertEquals(
            "An operation ID that only an older snapshot recorded must still be revoked",
            setOf("logical-chain", "stage-1", "stage-2"),
            restarted.pendingRevocations().single().dAttestationOperationIds
        )
    }
}
