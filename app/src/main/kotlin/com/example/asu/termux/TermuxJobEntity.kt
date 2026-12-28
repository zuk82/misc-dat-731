package com.example.asu.termux

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Entitas database persisten untuk mencatat siklus hidup pekerjaan Termux.
 * Status yang valid:
 * - CREATED: Pekerjaan tercatat di database, belum dikirim ke Termux.
 * - DISPATCHED: Permintaan telah dikirim ke Termux RunCommandService, menunggu eksekusi/callback.
 * - RUNNING: Eksekusi terkonfirmasi sedang aktif berjalan di Termux (hanya jika ada bukti runtime).
 * - SUCCEEDED: Eksekusi selesai dengan sukses (exit code 0 terkonfirmasi).
 * - FAILED: Eksekusi gagal (exit code nonzero terkonfirmasi atau kegagalan eksekusi).
 * - TIMED_OUT: Batas waktu tunggu callback habis (sesuai batas perintah). Proses Termux mungkin masih berjalan.
 * - RESULT_UNKNOWN: Status tidak dapat dipastikan (misal proses aSu mati/restart saat pekerjaan berjalan).
 * - REJECTED: Perintah ditolak oleh Policy, Safe Mode, atau pengguna sebelum dikirim.
 * - DISPATCH_FAILED: Pengiriman Intent ke Termux gagal (misal Termux tidak terpasang).
 */
@Entity(
    tableName = "termux_jobs",
    indices = [Index(value = ["token"], unique = true)]
)
data class TermuxJobEntity(
    @PrimaryKey
    val jobId: String,
    @ColumnInfo(name = "token")
    val token: String,
    @ColumnInfo(name = "command")
    val command: String,          // Perintah yang telah disensor
    @ColumnInfo(name = "status")
    val status: String,           // CREATED, DISPATCHED, RUNNING, SUCCEEDED, FAILED, TIMED_OUT, RESULT_UNKNOWN, REJECTED, DISPATCH_FAILED
    @ColumnInfo(name = "exit_code")
    val exitCode: Int? = null,
    @ColumnInfo(name = "stdout")
    val stdout: String = "",       // Stdout tersensor
    @ColumnInfo(name = "stderr")
    val stderr: String = "",       // Stderr tersensor
    @ColumnInfo(name = "summary")
    val summary: String = "",      // Ringkasan hasil atau pesan kesalahan
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "task_id")
    val taskId: String = "",      // Tugas Planner pemilik pekerjaan ini (kosong jika dari luar Planner)
    @ColumnInfo(name = "step_id")
    val stepId: String = "",
    // Empty on historical records. Such records still fence replay, but cannot authorize recovery.
    @ColumnInfo(name = "operation_key") val operationKey: String = "",
    @ColumnInfo(name = "attempt_no") val attempt: Long = 1
) {
    val isTerminal: Boolean
        get() = status == TermuxStatus.SUCCEEDED.name ||
                status == TermuxStatus.FAILED.name ||
                status == TermuxStatus.REJECTED.name ||
                status == TermuxStatus.DISPATCH_FAILED.name ||
                status == TermuxStatus.CANCELLED.name

    val isPending: Boolean
        get() = status == TermuxStatus.CREATED.name ||
                status == TermuxStatus.QUEUED.name ||
                status == TermuxStatus.DISPATCHED.name ||
                status == "RUNNING"

    /**
     * Memeriksa apakah transisi status ke newStatus sah:
     * - Status terminal (SUCCEEDED, FAILED, REJECTED, DISPATCH_FAILED) tidak pernah dapat ditimpa/berubah.
     * - Status TIMED_OUT hanya dapat diperbarui oleh callback terminal sah (SUCCEEDED/FAILED).
     * - DISPATCHED/RUNNING dapat bertransisi ke SUCCEEDED, FAILED, TIMED_OUT, atau RESULT_UNKNOWN.
     */
    fun canTransitionTo(newStatus: TermuxStatus): Boolean {
        val current = try {
            TermuxStatus.valueOf(status)
        } catch (_: Exception) {
            return false
        }
        if (isTerminal) return false
        return when (current) {
            TermuxStatus.CREATED -> newStatus in setOf(TermuxStatus.QUEUED, TermuxStatus.REJECTED,
                TermuxStatus.CANCELLED, TermuxStatus.RESULT_UNKNOWN)
            TermuxStatus.QUEUED -> newStatus in setOf(
                TermuxStatus.DISPATCHED,
                TermuxStatus.REJECTED,
                TermuxStatus.DISPATCH_FAILED,
                TermuxStatus.SUCCEEDED,
                TermuxStatus.FAILED,
                TermuxStatus.TIMED_OUT,
                TermuxStatus.RESULT_UNKNOWN
            )
            TermuxStatus.DISPATCHED -> newStatus in setOf(
                TermuxStatus.RUNNING,
                TermuxStatus.SUCCEEDED,
                TermuxStatus.FAILED,
                TermuxStatus.TIMED_OUT,
                TermuxStatus.RESULT_UNKNOWN
            )
            TermuxStatus.RUNNING -> newStatus in setOf(
                TermuxStatus.SUCCEEDED,
                TermuxStatus.FAILED,
                TermuxStatus.TIMED_OUT,
                TermuxStatus.RESULT_UNKNOWN
            )
            TermuxStatus.RESULT_UNKNOWN -> false
            TermuxStatus.TIMED_OUT -> newStatus in setOf(
                TermuxStatus.SUCCEEDED,
                TermuxStatus.FAILED
            )
            else -> false
        }
    }
}

