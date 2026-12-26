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

    private fun dao(
        rows: List<PlannerEntity> = emptyList(),
        cleared: MutableList<String> = mutableListOf(),
        failRead: Boolean = false
    ): PlannerDao = Proxy.newProxyInstance(
        PlannerDao::class.java.classLoader,
        arrayOf(PlannerDao::class.java)
    ) { _, method, args ->
        when (method.name) {
            "getTasksWithStageChainState" -> {
                if (failRead) throw IllegalStateException("Room unavailable")
                rows
            }
            "compareAndSet" -> {
                val observed = args!![0] as PlannerEntity
                val next = args[1] as PlannerEntity
                check(observed in rows && next == observed.copy(stageChainState = ""))
                cleared += observed.taskId
                1
            }
            else -> null
        }
    } as PlannerDao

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
    fun blankChainIdDoesNotTouchRoomOrPreferences() = kotlinx.coroutines.runBlocking {
        val cleared = mutableListOf<String>()
        val repository = StageChainCheckpointRepository(dao(cleared = cleared))
        repository.clear(context, " ")

        assertTrue(cleared.isEmpty())
    }
}
