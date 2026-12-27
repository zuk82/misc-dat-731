package com.example.asu.planner

import android.content.Context
import com.example.asu.executor.ActionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns durable planner queue operations and queue-drain coordination.
 *
 * Execution policy remains in MultiStepPlanner; this coordinator only claims
 * READY tasks in priority/FIFO order and forwards each task's own callbacks to
 * the existing execution pipeline.
 */
internal class PlannerQueueCoordinator(
    private val plannerDao: PlannerDao,
    private val queueExecutionMutex: Mutex,
    private val validateTerminalSuccess: (suspend (PlannerEntity, Context) -> PlanExecutionResult?)? = null,
    private val executePlanInternal: suspend (
        PlannerEntity,
        Context,
        ((PlanStep, Int, Int) -> Unit)?,
        ((ActionResult) -> Unit)?,
        ((PlannerExecutionEvent) -> Unit)?,
        (() -> Boolean)?
    ) -> PlanExecutionResult
) {
    private data class QueuedExecutionCallbacks(
        val onStepProgress: ((PlanStep, Int, Int) -> Unit)? = null,
        val onAsyncResult: ((ActionResult) -> Unit)? = null,
        val onExecutionEvent: ((PlannerExecutionEvent) -> Unit)? = null,
        val shouldStopBeforeNextStep: (() -> Boolean)? = null
    )

    // Callback and cooperative-stop ownership is per task, even when several
    // callers concurrently ask the shared queue to drain.
    private val queuedExecutionCallbacks = ConcurrentHashMap<String, QueuedExecutionCallbacks>()

    /** Retain the newest [keep] completed tasks and return the number deleted. */
    suspend fun pruneOldHistory(keep: Int = 200): Int = withContext(Dispatchers.IO) {
        val old = plannerDao.getHistoryTasks()
            .sortedByDescending { it.updatedAt }
            .drop(keep.coerceAtLeast(0))
        old.forEach { plannerDao.deleteTask(it.taskId) }
        old.size
    }

    /** Enqueue a task without starting it. Priority is clamped to the supported range. */
    suspend fun enqueueTask(task: PlannerEntity, priority: Int = task.priority): PlannerEntity =
        withContext(Dispatchers.IO) {
            val existing = plannerDao.getTask(task.taskId)
            val now = System.currentTimeMillis()
            val queued = PlannerQueuePolicy.prepareEnqueuedTask(
                task = task,
                existing = existing,
                priority = priority,
                now = now
            )
            if (existing == null) {
                if (plannerDao.insertTaskIfAbsent(queued) > 0) queued
                else plannerDao.getTask(task.taskId) ?: queued
            } else {
                if (queued.status !in listOf(PlannerStatus.PLANNED, PlannerStatus.READY)) {
                    return@withContext existing
                }
                val changed = plannerDao.updateTaskIfActive(existing, queued)
                if (changed == 1) queued else plannerDao.getTask(task.taskId) ?: existing
            }
        }

    /** Cancel only queued work; a running external action is never mislabeled as cancelled. */
    suspend fun cancelQueuedTask(taskId: String): Boolean = withContext(Dispatchers.IO) {
        val row = plannerDao.getTask(taskId) ?: return@withContext false
        if (row.status !in setOf(PlannerStatus.READY, PlannerStatus.PLANNED)) return@withContext false
        plannerDao.cancelObserved(row) == StopResult.CANCELLED
    }

    /** Highest priority first, FIFO for equal priorities. */
    suspend fun getQueuedTasks(): List<PlannerEntity> = withContext(Dispatchers.IO) {
        PlannerQueuePolicy.queuedTasks(plannerDao.getAllTasks())
    }

    /** Update a still-queued task only if the exact UI-observed snapshot is unchanged. */
    suspend fun setTaskPriority(expected: PlannerEntity, priority: Int): PlannerEntity? =
        withContext(Dispatchers.IO) {
            if (expected.status !in setOf(PlannerStatus.PLANNED, PlannerStatus.READY)) return@withContext null
            val clamped = PlannerQueuePolicy.clampPriority(priority)
            if (clamped == expected.priority) return@withContext plannerDao.getTask(expected.taskId)
            if (expected.updatedAt == Long.MAX_VALUE) return@withContext null
            val updatedAt = maxOf(System.currentTimeMillis(), expected.updatedAt + 1L)
            val changed = plannerDao.updateQueuedTaskPriorityIfUnchanged(
                taskId = expected.taskId,
                expectedStatus = expected.status,
                expectedPriority = expected.priority,
                expectedUpdatedAt = expected.updatedAt,
                expectedStepsJson = expected.stepsJson,
                expectedCurrentStepIndex = expected.currentStepIndex,
                expectedStageChainState = expected.stageChainState,
                priority = clamped,
                updatedAt = updatedAt
            )
            if (changed != 1) return@withContext null
            plannerDao.getTask(expected.taskId)
        }

    /** ID-based compatibility path still snapshots first and performs the same CAS. */
    suspend fun setTaskPriority(taskId: String, priority: Int): PlannerEntity? =
        withContext(Dispatchers.IO) {
            val current = plannerDao.getTask(taskId) ?: return@withContext null
            setTaskPriority(current, priority)
        }

    /** Enqueue and drain higher-priority work, preserving callback ownership per task. */
    suspend fun executeQueuedPlan(
        task: PlannerEntity,
        context: Context,
        onStepProgress: ((step: PlanStep, current: Int, total: Int) -> Unit)? = null,
        onAsyncResult: ((ActionResult) -> Unit)? = null,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)? = null,
        shouldStopBeforeNextStep: (() -> Boolean)? = null
    ): PlanExecutionResult {
        if (!com.example.asu.chat.ManagedPlan.admitted(context, task)) return PlanExecutionResult(task.taskId, PlannerStatus.BLOCKED,
            "Tugas ditahan. Periksa profil pemilik.", 0, task.parseSteps().size)
        val requestedCallbacks = QueuedExecutionCallbacks(
            onStepProgress, onAsyncResult, onExecutionEvent, shouldStopBeforeNextStep
        )
        val existingCallbacks = queuedExecutionCallbacks.putIfAbsent(task.taskId, requestedCallbacks)
        val ownsCallbacks = existingCallbacks == null
        try {
            val queued = enqueueTask(task, task.priority)
            suspend fun resultFrom(latest: PlannerEntity?): PlanExecutionResult {
                val steps = latest?.parseSteps().orEmpty()
                if (latest?.status == PlannerStatus.SUCCEEDED) {
                    val validator = validateTerminalSuccess
                        ?: return PlanExecutionResult(
                            taskId = queued.taskId,
                            status = PlannerStatus.RESULT_UNKNOWN,
                            message = "Baris SUCCEEDED tidak dapat diverifikasi karena validator terminal tidak tersedia; tujuan belum dianggap selesai.",
                            completedSteps = steps.count { it.status == PlannerStatus.SUCCEEDED },
                            totalSteps = steps.size,
                            goalVerified = false,
                            goalState = GoalExecutionState.VERIFICATION_PENDING
                        )
                    val terminalFailure = validator(latest, context)
                    if (terminalFailure != null) return terminalFailure
                    return PlanExecutionResult(
                        taskId = queued.taskId,
                        status = PlannerStatus.SUCCEEDED,
                        message = latest.checkpoint,
                        completedSteps = steps.count { it.status == PlannerStatus.SUCCEEDED },
                        totalSteps = steps.size,
                        goalVerified = true,
                        goalState = GoalExecutionState.GOAL_VERIFIED
                    )
                }
                return PlanExecutionResult(
                    taskId = queued.taskId,
                    status = latest?.status ?: PlannerStatus.FAILED,
                    message = latest?.checkpoint ?: "Tugas tidak ditemukan setelah pemrosesan antrean.",
                    completedSteps = steps.count { it.status == PlannerStatus.SUCCEEDED },
                    totalSteps = steps.size,
                    goalVerified = false,
                    goalState = PlannerResultSemantics.stateForPersistedTask(latest)
                )
            }
            if (queued.status != PlannerStatus.READY) return resultFrom(queued)

            return queueExecutionMutex.withLock {
                // Another drainer may have completed this task while this caller waited.
                val beforeLock = plannerDao.getTask(queued.taskId)
                if (beforeLock?.status != PlannerStatus.READY) return@withLock resultFrom(beforeLock)

                var requestedResult: PlanExecutionResult? = null
                while (true) {
                    val next = getQueuedTasks().firstOrNull { com.example.asu.chat.ManagedPlan.admitted(context, it) } ?: break
                    // Atomic claim prevents two drainers from executing the same READY task.
                    val claimed = next.copy(
                        status = PlannerStatus.RUNNING,
                        checkpoint = "Diambil dari antrean (prioritas ${next.priority})",
                        updatedAt = System.currentTimeMillis()
                    )
                    val claimResult = plannerDao.updateTaskIfActive(next, claimed)
                    if (claimResult == 0) continue

                    // Route callbacks by task ID, never by whichever caller drains first.
                    val callbacks = queuedExecutionCallbacks[next.taskId] ?: QueuedExecutionCallbacks()
                    val result = executePlanInternal(
                        claimed,
                        context,
                        callbacks.onStepProgress,
                        callbacks.onAsyncResult,
                        callbacks.onExecutionEvent,
                        callbacks.shouldStopBeforeNextStep
                    )
                    queuedExecutionCallbacks.remove(next.taskId, callbacks)
                    if (next.taskId == queued.taskId) requestedResult = result
                }
                requestedResult ?: resultFrom(plannerDao.getTask(queued.taskId))
            }
        } finally {
            if (ownsCallbacks) queuedExecutionCallbacks.remove(task.taskId, requestedCallbacks)
        }
    }

    suspend fun getRecentTasks(limit: Int = 5): List<PlannerEntity> = withContext(Dispatchers.IO) {
        plannerDao.getRecentTasks(limit)
    }
}
