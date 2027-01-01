package com.example.asu.policy

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.asu.core.DiagnosticLog as Log
import androidx.core.app.NotificationCompat
import com.example.asu.R
import com.example.asu.core.ApprovalReceiverContract

object ActionApprovalNotifier {
    private const val TAG = "ActionApprovalNotifier"
    const val CHANNEL_ID = "asu_action_approvals"
    private const val NOTIFICATION_ID_BASE = 4000

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Persetujuan Aksi aSu",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Konfirmasi izin aksi sensitif aSu"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun notifyApprovalNeeded(context: Context, req: ActionApprovalRequest) {
        try {
            ensureChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val approveIntent = Intent().setClassName(context, ApprovalReceiverContract.RECEIVER_CLASS_NAME).apply {
                action = ApprovalReceiverContract.ACTION_APPROVE
                putExtra(ApprovalReceiverContract.EXTRA_REQUEST_ID, req.requestId)
            }
            val approvePendingIntent = PendingIntent.getBroadcast(
                context,
                req.requestId.hashCode(),
                approveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val rejectIntent = Intent().setClassName(context, ApprovalReceiverContract.RECEIVER_CLASS_NAME).apply {
                action = ApprovalReceiverContract.ACTION_REJECT
                putExtra(ApprovalReceiverContract.EXTRA_REQUEST_ID, req.requestId)
            }
            val rejectPendingIntent = PendingIntent.getBroadcast(
                context,
                req.requestId.hashCode() + 1,
                rejectIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val safeTarget = Redactor.redact(req.target)
            val safeReason = Redactor.redact(req.reason)
            val safeDetails = if (req.details.isNotBlank()) "\nDetail: ${Redactor.redact(req.details)}" else ""
            val taskInfo = if (req.taskId.isNotBlank()) "\nTask: ${req.taskId}${if (req.stepId.isNotBlank()) " (Step: ${req.stepId})" else ""}" else ""
            val termuxDetail = if (req.action == "runTermux" || req.packageName.equals("com.termux", ignoreCase = true)) {
                "\nPerintah Termux: $safeTarget"
            } else ""

            val title = if (req.action == "runTermux") "Konfirmasi Eksekusi Termux" else "Konfirmasi Aksi: ${req.action}"
            val body = "Aksi: ${req.action}\nTarget: $safeTarget (${req.packageName})\nAlasan: $safeReason$termuxDetail$safeDetails$taskInfo"

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText("Target: $safeTarget (${req.packageName})")
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .addAction(0, "Setujui", approvePendingIntent)
                .addAction(0, "Tolak", rejectPendingIntent)
                .build()

            manager.notify(req.requestId.hashCode(), notification)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menampilkan notifikasi persetujuan: ${e.message}")
        }
    }

    fun dismissNotification(context: Context, requestId: String) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.cancel(requestId.hashCode())
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menghapus notifikasi: ${e.message}")
        }
    }
}
