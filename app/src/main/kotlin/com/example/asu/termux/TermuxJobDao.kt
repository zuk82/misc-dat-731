package com.example.asu.termux

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TermuxJobDao {

    @Query("SELECT * FROM termux_jobs ORDER BY created_at DESC")
    fun getAllJobsFlow(): Flow<List<TermuxJobEntity>>

    @Query("SELECT * FROM termux_jobs ORDER BY created_at DESC LIMIT :limit")
    suspend fun getRecentJobs(limit: Int = 20): List<TermuxJobEntity>

    @Query("SELECT * FROM termux_jobs WHERE status IN ('CREATED','QUEUED','DISPATCHED','RUNNING')")
    suspend fun pendingJobs(): List<TermuxJobEntity>

    @Query("SELECT * FROM termux_jobs WHERE task_id = :task AND step_id = :step ORDER BY (status = 'REJECTED') ASC, attempt_no DESC, rowid DESC LIMIT 1")
    suspend fun latestForStep(task: String, step: String): TermuxJobEntity?

    @Query("SELECT * FROM termux_jobs WHERE jobId = :jobId LIMIT 1")
    suspend fun getJobById(jobId: String): TermuxJobEntity?

    @Query("SELECT * FROM termux_jobs WHERE token = :token LIMIT 1")
    suspend fun getJobByToken(token: String): TermuxJobEntity?

    /**
     * Memasukkan pekerjaan baru dengan perlindungan konflik (IGNORE).
     * Mencegah penulisan ulang jika pekerjaan dengan jobId yang sama sudah ada.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertJob(job: TermuxJobEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(job: TermuxJobEntity)

    /**
     * Memperbarui status dan ringkasan pekerjaan hanya jika status saat ini BUKAN status terminal.
     * Mencegah kondisi balapan (race condition) di mana status terminal ditimpa pembaruan non-terminal.
     */
    @Query("UPDATE termux_jobs SET status = :status, summary = :summary, updated_at = :updatedAt WHERE jobId = :jobId AND (status = 'QUEUED' OR (:status = 'CANCELLED' AND status IN ('CREATED','DISPATCHED','RUNNING','PAUSED','WAITING_APPROVAL')))")
    suspend fun updateJobNonTerminal(jobId: String, status: String, summary: String, updatedAt: Long): Int

    /**
     * Pembaruan status atomik dari CREATED ke DISPATCHED atau penolakan awal.
     */
    @Query("UPDATE termux_jobs SET status = :newStatus, summary = :summary, updated_at = :updatedAt WHERE jobId = :jobId AND status = 'CREATED'")
    suspend fun updateCreatedToDispatched(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int

    /**
     * Pembaruan hasil akhir eksekusi (SUCCEEDED atau FAILED) secara atomik dan bersyarat.
     * Hanya memperbarui jika status saat ini BUKAN status terminal yang telah final.
     * RESULT_UNKNOWN dikunci. Hanya hasil proses definitif dapat menyelesaikan TIMED_OUT.
     */
    @Query("""UPDATE termux_jobs SET status = :status, exit_code = :exitCode, stdout = :stdout, stderr = :stderr, summary = :summary, updated_at = :updatedAt WHERE token = :token AND (
      (status IN ('QUEUED','DISPATCHED','RUNNING') AND :status IN ('SUCCEEDED','FAILED','REJECTED','DISPATCH_FAILED','RESULT_UNKNOWN'))
      OR (status = 'CREATED' AND :status = 'RESULT_UNKNOWN')
      OR (status = 'TIMED_OUT' AND :status IN ('SUCCEEDED','FAILED')))
      AND (:status != 'SUCCEEDED' OR :exitCode = 0)
      AND (:status != 'FAILED' OR :exitCode != 0)""")
    suspend fun updateTerminalResult(
        token: String,
        status: String,
        exitCode: Int?,
        stdout: String,
        stderr: String,
        summary: String,
        updatedAt: Long
    ): Int

    /**
     * Menandai pekerjaan sebagai TIMED_OUT secara atomik hanya jika pekerjaan masih dalam proses (CREATED, DISPATCHED, RUNNING).
     * Mencegah menimpa status SUCCEEDED atau FAILED jika callback tiba sebelum/bersamaan dengan timeout.
     */
    @Query("UPDATE termux_jobs SET status = 'TIMED_OUT', summary = :summary, updated_at = :updatedAt WHERE token = :token AND status IN ('CREATED', 'QUEUED', 'DISPATCHED', 'RUNNING')")
    suspend fun markTimedOutIfPending(token: String, summary: String, updatedAt: Long): Int

    @Query("UPDATE termux_jobs SET status = :newStatus, summary = :summary, updated_at = :updatedAt WHERE jobId = :jobId AND status IN ('CREATED', 'QUEUED', 'DISPATCHED', 'RUNNING')")
    suspend fun markJobUnknownIfPending(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int

    @Query("DELETE FROM termux_jobs WHERE jobId = :jobId")
    suspend fun deleteJobById(jobId: String)
}
