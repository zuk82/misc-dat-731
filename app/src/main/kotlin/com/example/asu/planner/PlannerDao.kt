package com.example.asu.planner

import androidx.room.Dao
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// Persist independently of D, even when no outcome proof needs to survive.
internal const val RETIRED_CHAIN = "retired:v1"

@Dao
interface PlannerDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateTask(task: PlannerEntity)

    /** Insert only when no row exists; a concurrent cancellation/terminal row wins. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTaskIfAbsent(task: PlannerEntity): Long

    /**
     * Enqueue by compare-and-set against the exact row observed before the write.
     * A cancellation, success, or newer checkpoint committed in between makes the
     * update a no-op instead of resurrecting the task as READY.
     */
    @Query("""
        UPDATE planner_tasks
        SET status = 'READY',
            priority = :priority,
            checkpoint = :checkpoint,
            queued_at = :queuedAt,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = :expectedStatus
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND current_step_index = :expectedCurrentStepIndex
          AND stage_chain_state = :expectedStageChainState
    """)
    suspend fun enqueueTaskIfUnchanged(
        taskId: String,
        expectedStatus: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedCurrentStepIndex: Int,
        expectedStageChainState: String,
        priority: Int,
        checkpoint: String,
        queuedAt: Long,
        updatedAt: Long
    ): Int

    @Query("SELECT * FROM planner_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getTask(taskId: String): PlannerEntity?

    /** Room invalidation stream used by async callbacks instead of fixed-interval polling. */
    @Query("SELECT * FROM planner_tasks WHERE taskId = :taskId LIMIT 1")
    fun observeTask(taskId: String): Flow<PlannerEntity?>

    @Query("SELECT * FROM planner_tasks WHERE status IN ('READY', 'RUNNING', 'WAITING_APPROVAL', 'WAITING_RESULT') ORDER BY priority DESC, updated_at DESC")
    suspend fun getActiveTasks(): List<PlannerEntity>

    @Query("SELECT * FROM planner_tasks ORDER BY updated_at DESC LIMIT :limit")
    suspend fun getRecentTasks(limit: Int = 5): List<PlannerEntity>

    @Query("""SELECT * FROM planner_tasks WHERE stage_chain_state != '' AND stage_chain_state != 'retired:v1'
        AND status NOT IN ('SUCCEEDED','CANCELLED') AND updated_at BETWEEN :start AND :end
        ORDER BY CASE WHEN status IN ('RESULT_UNKNOWN','WAITING_RESULT') THEN 0 ELSE 1 END,
        updated_at DESC, taskId LIMIT 50 OFFSET :offset""")
    suspend fun reviewCandidates(start: Long = Long.MIN_VALUE, end: Long = Long.MAX_VALUE, offset: Int = 0): List<PlannerEntity>

    @Query("SELECT * FROM planner_tasks ORDER BY updated_at DESC")
    suspend fun getAllTasks(): List<PlannerEntity>

    @Query("SELECT * FROM planner_tasks WHERE status = :status ORDER BY updated_at DESC")
    suspend fun getTasksByStatus(status: String): List<PlannerEntity>

    /** Tasks carrying durable autonomous stage-chain recovery metadata. */
    @Query("SELECT * FROM planner_tasks WHERE stage_chain_state != '' AND stage_chain_state != '$RETIRED_CHAIN'")
    suspend fun getTasksWithStageChainState(): List<PlannerEntity>

    @Query("UPDATE planner_tasks SET stage_chain_state = '' WHERE taskId = :taskId")
    suspend fun clearStageChainState(taskId: String): Int

    @Query("SELECT * FROM planner_tasks WHERE status IN ('SUCCEEDED', 'FAILED', 'BLOCKED', 'CANCELLED') ORDER BY updated_at DESC")
    suspend fun getHistoryTasks(): List<PlannerEntity>

    @Query("UPDATE planner_tasks SET status = :status, checkpoint = :checkpoint, updated_at = :updatedAt WHERE taskId = :taskId")
    suspend fun updateCheckpoint(
        taskId: String,
        status: String,
        checkpoint: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    /** Room serializes the comparison and UPDATE in the same SQLite transaction.
     * Compare every column, including evidence, retry counters and an empty chain. */
    @Transaction
    suspend fun compareAndSet(expected: PlannerEntity, next: PlannerEntity): Int {
        require(next.taskId == expected.taskId && next.userGoal == expected.userGoal &&
            next.createdAt == expected.createdAt)
        if (getTask(expected.taskId) != expected) return 0
        return writeSnapshot(next)
    }

    /** 0 = CAS loss, -1 = invalid predecessor, 1 = committed. Only Room reads
     * and deterministic receipt checks belong inside this transaction. */
    @Transaction
    suspend fun commitSearch(expected: PlannerEntity, next: PlannerEntity): Int {
        require(next.taskId == expected.taskId && next.userGoal == expected.userGoal &&
            next.createdAt == expected.createdAt && next.status == PlannerStatus.SUCCEEDED)
        if (getTask(expected.taskId) != expected) return 0
        if (SearchObligations.verifiedFindings(next, this) == null) {
            check(writeSnapshot(expected.invalidSource()) == 1)
            return -1
        }
        return writeSnapshot(next)
    }

    /** A read-only validation round sees the same versions of all source rows. */
    @Transaction
    suspend fun searchSnapshot(expected: PlannerEntity, partial:Boolean=false): List<String>? {
        if (getTask(expected.taskId) != expected) return null
        return SearchObligations.verifiedFindings(expected, this, partial)
    }

    @Update
    suspend fun writeSnapshot(next: PlannerEntity): Int

    @Transaction
    suspend fun updateTaskIfActive(expected: PlannerEntity, next: PlannerEntity): Int {
        if (expected.status == PlannerStatus.SUCCEEDED || expected.status == PlannerStatus.CANCELLED) return 0
        return compareAndSet(expected, next)
    }

    /** A new stage cannot appear without retiring the exact predecessor. */
    @Transaction
    suspend fun advanceStage(expected: PlannerEntity, next: PlannerEntity): Boolean {
        if (getTask(expected.taskId) != expected || expected.stageChainState.isBlank() || expected.stageChainState == RETIRED_CHAIN) return false
        if (insertTaskIfAbsent(next) < 0L) return false
        check(compareAndSet(expected, expected.copy(stageChainState = RETIRED_CHAIN)) == 1)
        return true
    }

    /**
     * Compare-and-set a terminal or provisional goal decision derived from the exact
     * row the planner last observed. A newer cancellation, async transition or
     * stage-chain clear wins; the planner must not publish success or overwrite it.
     */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            steps_json = :stepsJson,
            current_step_index = :currentStepIndex,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt,
            stage_chain_state = :stageChainState
        WHERE taskId = :taskId
          AND status = :expectedStatus
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND stage_chain_state = :expectedStageChainState
    """)
    suspend fun updateTerminalStateIfUnchanged(
        taskId: String,
        expectedStatus: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedStageChainState: String,
        status: String,
        stepsJson: String,
        currentStepIndex: Int,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long,
        stageChainState: String
    ): Int

    /** Compare-and-set a demotion derived from the exact SUCCEEDED row observed. */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = :expectedStatus
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
    """)
    suspend fun updateCheckpointIfUnchanged(
        taskId: String,
        expectedStatus: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        status: String,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long
    ): Int

    /**
     * Compare-and-set an asynchronous action result. The complete persisted checkpoint,
     * task status, current index and timestamp must still match the observed waiting row.
     * A concurrent cancellation or newer planner transition therefore wins.
     */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            steps_json = :stepsJson,
            current_step_index = :currentStepIndex,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status IN ('WAITING_RESULT', 'RESULT_UNKNOWN')
          AND current_step_index = :stepIndex
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
    """)
    suspend fun updateAsyncResultIfWaiting(
        taskId: String,
        stepIndex: Int,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        status: String,
        stepsJson: String,
        currentStepIndex: Int,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long
    ): Int

    /**
     * Compare-and-set a recovery transition derived from an observed WAITING_RESULT snapshot.
     * The row must still be the exact waiting row recovery inspected: same taskId, status
     * WAITING_RESULT, updated_at and original steps_json. A concurrent cancellation or newer
     * async-result transition therefore wins, and stale recovery output is never written.
     * Returns the number of rows updated (0 = the expected state no longer exists).
     */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            steps_json = :stepsJson,
            current_step_index = :currentStepIndex,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = 'WAITING_RESULT'
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
    """)
    suspend fun updateRecoveryResultIfWaiting(
        taskId: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        status: String,
        stepsJson: String,
        currentStepIndex: Int,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long
    ): Int

    /**
     * Compare-and-set a recovery transition derived from an observed RUNNING snapshot.
     * The row must still be the exact running row recovery inspected: same taskId, status
     * RUNNING, updated_at, steps_json, current_step_index and stage_chain_state. A concurrent
     * cancellation, planner progress write or stage-chain clear therefore wins, and stale
     * recovery output is never written. Returns the number of rows updated (0 = stale snapshot).
     */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            steps_json = :stepsJson,
            current_step_index = :currentStepIndex,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = 'RUNNING'
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND current_step_index = :expectedCurrentStepIndex
          AND stage_chain_state = :expectedStageChainState
    """)
    suspend fun updateRecoveryResultIfRunning(
        taskId: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedCurrentStepIndex: Int,
        expectedStageChainState: String,
        status: String,
        stepsJson: String,
        currentStepIndex: Int,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long
    ): Int

    /**
     * Compare-and-set an expired-checkpoint inspection derived from an observed snapshot.
     * The row must still be the exact snapshot inspected: same taskId, status, updated_at,
     * steps_json and stage_chain_state. A concurrent cancellation, newer async-result
     * transition or user stage-chain clear therefore wins, and stale inspection output is
     * never written. Returns the number of rows updated (0 = the expected state is gone).
     */
    @Query("""
        UPDATE planner_tasks
        SET status = :status,
            steps_json = :stepsJson,
            current_step_index = :currentStepIndex,
            checkpoint = :checkpoint,
            error_summary = :errorSummary,
            updated_at = :updatedAt,
            stage_chain_state = :stageChainState
        WHERE taskId = :taskId
          AND status = :expectedStatus
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND stage_chain_state = :expectedStageChainState
          AND current_step_index = :expectedCurrentStepIndex
    """)
    suspend fun persistExpiredInspectionIfUnchanged(
        taskId: String,
        expectedCurrentStepIndex: Int,
        expectedStatus: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedStageChainState: String,
        status: String,
        stepsJson: String,
        currentStepIndex: Int,
        checkpoint: String,
        errorSummary: String,
        updatedAt: Long,
        stageChainState: String
    ): Int


    /** Compare-and-set reprioritization; it never changes PLANNED into READY or executes work. */
    @Query("""
        UPDATE planner_tasks
        SET priority = :priority,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = :expectedStatus
          AND status IN ('PLANNED', 'READY')
          AND priority = :expectedPriority
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND current_step_index = :expectedCurrentStepIndex
          AND stage_chain_state = :expectedStageChainState
    """)
    suspend fun updateQueuedTaskPriorityIfUnchanged(
        taskId: String,
        expectedStatus: String,
        expectedPriority: Int,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedCurrentStepIndex: Int,
        expectedStageChainState: String,
        priority: Int,
        updatedAt: Long
    ): Int

    /** Convert READY to CANCELLED only if the exact async-result checkpoint is unchanged. */
    @Query("""
        UPDATE planner_tasks
        SET status = 'CANCELLED',
            checkpoint = :checkpoint,
            error_summary = '',
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = 'READY'
          AND current_step_index = :expectedCurrentStepIndex
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
    """)
    suspend fun cancelReadyTaskAfterAsyncResult(
        taskId: String,
        expectedCurrentStepIndex: Int,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        checkpoint: String,
        updatedAt: Long
    ): Int

    /** Update priority atomically only while a task is still queued. */
    @Query("""
        UPDATE planner_tasks
        SET status = 'READY',
            priority = :priority,
            checkpoint = 'Menunggu antrean eksekusi',
            updated_at = :updatedAt
        WHERE taskId = :taskId AND status IN ('PLANNED', 'READY')
    """)
    suspend fun updateQueuedTaskPriority(
        taskId: String,
        priority: Int,
        updatedAt: Long = System.currentTimeMillis()
    ): Int

    /** Cancel only tasks that have not started. */
    @Query("UPDATE planner_tasks SET status = 'CANCELLED', checkpoint = 'Dibatalkan pengguna sebelum eksekusi', updated_at = :updatedAt WHERE taskId = :taskId AND status IN ('PLANNED', 'READY')")
    suspend fun cancelQueuedTask(
        taskId: String,
        updatedAt: Long = System.currentTimeMillis()
    ): Int

    /**
     * Atomically claim the exact READY snapshot that was queued. A concurrent
     * revision of steps, index or stage-chain metadata makes this a no-op, so a
     * stale snapshot can never be executed even when its timestamp is unchanged.
     */
    @Query("""
        UPDATE planner_tasks
        SET status = 'RUNNING',
            checkpoint = :checkpoint,
            updated_at = :updatedAt
        WHERE taskId = :taskId
          AND status = 'READY'
          AND updated_at = :expectedUpdatedAt
          AND steps_json = :expectedStepsJson
          AND current_step_index = :expectedCurrentStepIndex
          AND stage_chain_state = :expectedStageChainState
    """)
    suspend fun claimQueuedTaskIfUnchanged(
        taskId: String,
        expectedUpdatedAt: Long,
        expectedStepsJson: String,
        expectedCurrentStepIndex: Int,
        expectedStageChainState: String,
        checkpoint: String,
        updatedAt: Long = System.currentTimeMillis()
    ): Int

    /** Legacy claim retained for existing test doubles; production queue uses the snapshot CAS above. */
    @Query("""
        UPDATE planner_tasks
        SET status = 'RUNNING',
            checkpoint = :checkpoint,
            updated_at = :updatedAt
        WHERE taskId = :taskId AND status = 'READY'
    """)
    suspend fun claimQueuedTask(
        taskId: String,
        checkpoint: String,
        updatedAt: Long = System.currentTimeMillis()
    ): Int

    @Query("DELETE FROM planner_tasks WHERE taskId = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("DELETE FROM planner_tasks WHERE status IN ('SUCCEEDED', 'FAILED', 'BLOCKED', 'CANCELLED')")
    suspend fun clearHistoryTasks(): Int

    @Query("DELETE FROM planner_tasks")
    suspend fun clearAllTasks()
}

private fun PlannerEntity.invalidSource(): PlannerEntity {
    val reason = "Bukti sumber pencarian berubah atau hilang. Periksa kembali tanpa mengulang tindakan."
    return copy(status = PlannerStatus.RESULT_UNKNOWN, checkpoint = reason, errorSummary = reason)
}

/** A loser never adopts the winner's success or emits its notifications. */
internal suspend fun PlannerDao.commitDecision(expected: PlannerEntity, next: PlannerEntity): PlannerEntity? {
    if (next.status != PlannerStatus.SUCCEEDED || !SearchObligations.managed(next))
        return next.takeIf { compareAndSet(expected, next) == 1 }
    return when (commitSearch(expected, next)) {
        1 -> next
        -1 -> expected.invalidSource()
        else -> null
    }
}
