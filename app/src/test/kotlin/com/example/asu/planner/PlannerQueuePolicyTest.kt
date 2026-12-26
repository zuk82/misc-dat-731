package com.example.asu.planner

import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerQueuePolicyTest {

    private fun task(
        id: String,
        status: String = PlannerStatus.PLANNED,
        priority: Int = 0,
        queuedAt: Long = 100L,
        createdAt: Long = 50L
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Goal $id",
        status = status,
        stepsJson = "[]",
        priority = priority,
        queuedAt = queuedAt,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    @Test
    fun newTaskEntersReadyQueueAndUsesNowWhenQueueTimestampIsMissing() {
        val source = task("new", queuedAt = 0L, createdAt = 10L, priority = -7)

        val queued = PlannerQueuePolicy.prepareEnqueuedTask(
            task = source,
            existing = null,
            priority = 250,
            now = 500L
        )

        assertEquals(PlannerStatus.READY, queued.status)
        assertEquals(100, queued.priority)
        assertEquals(500L, queued.queuedAt)
        assertEquals("Masuk antrean eksekusi", queued.checkpoint)
        assertEquals(500L, queued.updatedAt)
        assertEquals(-7, source.priority)
    }

    @Test
    fun existingPlannedTaskCanBeRequeuedWithoutResettingItsFifoTimestamp() {
        val source = task("planned", status = PlannerStatus.PLANNED, queuedAt = 25L)

        val queued = PlannerQueuePolicy.prepareEnqueuedTask(
            task = source,
            existing = source,
            priority = -250,
            now = 900L
        )

        assertEquals(PlannerStatus.READY, queued.status)
        assertEquals(-100, queued.priority)
        assertEquals(25L, queued.queuedAt)
        assertEquals("Menunggu antrean eksekusi", queued.checkpoint)
        assertEquals(900L, queued.updatedAt)
    }

    @Test
    fun enqueuePreservesDurableStageChainMetadata() {
        val metadata = """{"taskId":"stage-2","goal":"Build app","wantsContinue":true,"stage":2,"repairsLeft":1,"checksLeft":2,"notes":"continue","savedAt":1000,"chainId":"root"}"""
        val source = task("stage-2", status = PlannerStatus.PLANNED).copy(stageChainState = metadata)

        val queued = PlannerQueuePolicy.prepareEnqueuedTask(
            task = source,
            existing = source,
            priority = source.priority,
            now = 2_000L
        )

        assertEquals(PlannerStatus.READY, queued.status)
        assertEquals(metadata, queued.stageChainState)
    }

    @Test
    fun existingReadyTaskCanUpdatePriorityButRunningTaskIsUntouched() {
        val ready = task("ready", status = PlannerStatus.READY, priority = 1, queuedAt = 30L)
        val updated = PlannerQueuePolicy.prepareEnqueuedTask(
            task = ready,
            existing = ready,
            priority = 40,
            now = 800L
        )
        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(40, updated.priority)
        assertEquals(30L, updated.queuedAt)

        val running = task("running", status = PlannerStatus.RUNNING, priority = 9, queuedAt = 40L)
        val protected = PlannerQueuePolicy.prepareEnqueuedTask(
            task = task("replacement"),
            existing = running,
            priority = 100,
            now = 1_000L
        )
        assertEquals(running, protected)
    }

    @Test
    fun queuedTasksFilterNonReadyAndSortByPriorityFifoThenStableTieBreakers() {
        val items = listOf(
            task("z", status = PlannerStatus.READY, priority = 10, queuedAt = 20L, createdAt = 1L),
            task("b", status = PlannerStatus.READY, priority = 10, queuedAt = 10L, createdAt = 9L),
            task("c", status = PlannerStatus.READY, priority = 10, queuedAt = 10L, createdAt = 8L),
            task("a", status = PlannerStatus.READY, priority = 10, queuedAt = 10L, createdAt = 8L),
            task("normal", status = PlannerStatus.READY, priority = 0, queuedAt = 1L, createdAt = 1L),
            task("low", status = PlannerStatus.READY, priority = -5, queuedAt = 1L, createdAt = 1L),
            task("not-ready", status = PlannerStatus.PLANNED, priority = 100, queuedAt = 0L, createdAt = 0L)
        )

        val orderedIds = PlannerQueuePolicy.queuedTasks(items).map { it.taskId }

        assertEquals(listOf("a", "c", "b", "z", "normal", "low"), orderedIds)
    }

    @Test
    fun priorityClampKeepsValuesWithinSupportedRange() {
        assertEquals(-100, PlannerQueuePolicy.clampPriority(-100))
        assertEquals(100, PlannerQueuePolicy.clampPriority(100))
        assertEquals(-100, PlannerQueuePolicy.clampPriority(Int.MIN_VALUE))
        assertEquals(100, PlannerQueuePolicy.clampPriority(Int.MAX_VALUE))
        assertEquals(0, PlannerQueuePolicy.clampPriority(0))
    }
}
