package com.example.asu.monitor

import com.example.asu.core.StructuredErrorLogger
import com.example.asu.core.TaskLifecycleStatus
import com.example.asu.core.TaskStatusSnapshot
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.asu.R
import com.example.asu.glow.AsuVisualState

/** Status tugas minimal untuk notifikasi layar kunci/AOD dan panel ambient aSu. */
object AsuStatusNotifier {
    private const val CHANNEL_ID = "asu_task_status"
    private const val NOTIFICATION_ID = 4202
    private const val PREFS = "asu_ambient_status"

    internal fun visualStateFor(status: String): AsuVisualState = when (status) {
        TaskLifecycleStatus.PLANNED, TaskLifecycleStatus.READY -> AsuVisualState.PLANNING
        TaskLifecycleStatus.RUNNING -> AsuVisualState.EXECUTING
        TaskLifecycleStatus.WAITING_APPROVAL -> AsuVisualState.WAITING_APPROVAL
        TaskLifecycleStatus.WAITING_RESULT -> AsuVisualState.WAITING_RESULT
        TaskLifecycleStatus.RESULT_UNKNOWN -> AsuVisualState.RESULT_UNKNOWN
        TaskLifecycleStatus.SUCCEEDED -> AsuVisualState.SUCCEEDED
        TaskLifecycleStatus.FAILED, TaskLifecycleStatus.BLOCKED, TaskLifecycleStatus.CANCELLED -> AsuVisualState.FAILED
        else -> AsuVisualState.IDLE
    }

    fun publish(context: Context, task: TaskStatusSnapshot) {
        val appContext = context.applicationContext ?: context
        val completed = task.completedSteps.coerceAtLeast(0)
        val total = task.totalSteps.coerceAtLeast(0)
        val visualState = visualStateFor(task.status)
        val label = labelFor(task.status)

        // Jangan simpan tujuan atau isi tugas: layar kunci hanya menampilkan status dan progres.
        // Penyimpanan status bersifat opsional; kegagalan Context/SharedPreferences tidak boleh
        // menghentikan eksekusi planner (misalnya pada unit test atau perangkat yang membatasi storage).
        try {
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("status", task.status)
                .putString("label", label)
                .putString("visual_state", visualState.name)
                .putInt("completed", completed)
                .putInt("total", total)
                .apply()
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuStatusNotifier", "AMBIENT_STATUS_PERSIST_FAILED", error)
            }

        try {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Status tugas aSu",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Status tugas aSu; tampil di layar kunci/AOD sesuai pengaturan perangkat"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }

            val openIntent = Intent().setClassName(appContext, "com.example.asu.MainActivity").apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val terminal = TaskLifecycleStatus.isTerminal(task.status)
            val progress = if (total > 0) "$completed dari $total langkah" else "Status tugas diperbarui"
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("aSu • $label")
                .setContentText(progress)
                .setContentIntent(contentIntent)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setOngoing(!terminal)
                .setAutoCancel(terminal)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuStatusNotifier", "STATUS_NOTIFICATION_PUBLISH_FAILED", error)
            }
    }

    private fun labelFor(status: String): String = when (status) {
        TaskLifecycleStatus.PLANNED -> "Merencanakan"
        TaskLifecycleStatus.READY -> "Menunggu antrean"
        TaskLifecycleStatus.RUNNING -> "Sedang bekerja"
        TaskLifecycleStatus.WAITING_APPROVAL -> "Menunggu persetujuan"
        TaskLifecycleStatus.WAITING_RESULT -> "Menunggu hasil"
        TaskLifecycleStatus.RESULT_UNKNOWN -> "Hasil belum pasti"
        TaskLifecycleStatus.SUCCEEDED -> "Selesai"
        TaskLifecycleStatus.FAILED -> "Gagal"
        TaskLifecycleStatus.BLOCKED -> "Diblokir"
        TaskLifecycleStatus.CANCELLED -> "Dibatalkan"
        else -> "Siaga"
    }
}
