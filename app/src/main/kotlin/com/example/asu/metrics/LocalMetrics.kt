package com.example.asu.metrics

import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import android.content.SharedPreferences

/** Metrik ringan yang disimpan lokal; tidak mengirim telemetri atau isi percakapan. */
data class LocalMetricsSnapshot(
    val approvalRequests: Int,
    val unverifiedSuccessesPrevented: Int,
    val plannerTasksCompleted: Int
)

object LocalMetrics {
    private const val PREFS = "asu_local_metrics"
    private const val KEY_APPROVAL_REQUESTS = "approval_requests"
    private const val KEY_UNVERIFIED_PREVENTED = "unverified_successes_prevented"
    private const val KEY_COMPLETED = "planner_tasks_completed"
    private const val KEY_COMPLETED_IDS = "completed_task_ids"
    private const val MAX_TRACKED_TASK_IDS = 1_000
    private val lock = Any()

    // Metrik bersifat best-effort: kegagalan storage tidak boleh memengaruhi aksi utama.
    private fun prefs(context: Context): SharedPreferences? = try {
        val appContext = context.applicationContext ?: context
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    } catch (_: Exception) {
        null
    }

    fun recordApprovalRequest(context: Context) = increment(context, KEY_APPROVAL_REQUESTS)

    fun recordUnverifiedSuccessPrevented(context: Context) = increment(context, KEY_UNVERIFIED_PREVENTED)

    /**
     * Simpan jumlah tugas yang benar-benar mencapai SUCCEEDED. ID hanya digunakan untuk
     * deduplikasi callback/resume; tidak ada tujuan tugas atau isi pesan yang disimpan.
     */
    fun recordPlannerTaskCompleted(context: Context, taskId: String) {
        if (taskId.isBlank()) return
        synchronized(lock) {
            val store = prefs(context) ?: return
            try {
                val completedIds = store.getStringSet(KEY_COMPLETED_IDS, emptySet()).orEmpty().toMutableSet()
                if (!completedIds.add(taskId)) return
                if (completedIds.size > MAX_TRACKED_TASK_IDS) {
                    completedIds.clear()
                    completedIds.add(taskId)
                }
                store.edit()
                    .putInt(KEY_COMPLETED, (store.getInt(KEY_COMPLETED, 0) + 1).coerceAtLeast(0))
                    .putStringSet(KEY_COMPLETED_IDS, completedIds)
                    .apply()
            } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMetrics", "METRICS_STORAGE_WRITE_FAILED", error)
            }
        }
    }

    fun snapshot(context: Context): LocalMetricsSnapshot {
        val store = prefs(context) ?: return LocalMetricsSnapshot(0, 0, 0)
        return synchronized(lock) {
            try {
                LocalMetricsSnapshot(
                    approvalRequests = store.getInt(KEY_APPROVAL_REQUESTS, 0).coerceAtLeast(0),
                    unverifiedSuccessesPrevented = store.getInt(KEY_UNVERIFIED_PREVENTED, 0).coerceAtLeast(0),
                    plannerTasksCompleted = store.getInt(KEY_COMPLETED, 0).coerceAtLeast(0)
                )
            } catch (_: Exception) {
                LocalMetricsSnapshot(0, 0, 0)
            }
        }
    }

    private fun increment(context: Context, key: String) {
        synchronized(lock) {
            val store = prefs(context) ?: return
            try {
                store.edit().putInt(key, (store.getInt(key, 0) + 1).coerceAtLeast(0)).apply()
            } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMetrics", "APPROVAL_METRICS_STORAGE_WRITE_FAILED", error)
            }
        }
    }
}
