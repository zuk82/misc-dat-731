package com.example.asu.accessibility

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.asu.core.AsuMode
import com.example.asu.monitor.InteractionSession
import com.example.asu.core.ModeAction
import com.example.asu.monitor.ModeGate
import com.example.asu.monitor.ModeStore

/**
 * Receives system notifications only after the user explicitly grants Notification Access.
 * Content is kept in the bounded in-memory store and is never written to disk or logs.
 */
class ASuNotificationListenerService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val pruneRunnable = object : Runnable {
        override fun run() {
            NotificationObservationStore.pruneExpired()
            if (NotificationObservationStore.isListenerConnected()) {
                handler.postDelayed(this, PRUNE_INTERVAL_MS)
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationObservationStore.setListenerConnected(true)
        handler.removeCallbacks(pruneRunnable)
        handler.postDelayed(pruneRunnable, PRUNE_INTERVAL_MS)
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacks(pruneRunnable)
        NotificationObservationStore.clear()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        handler.removeCallbacks(pruneRunnable)
        NotificationObservationStore.clear()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || !mayObserveNotifications()) return
        val notification = sbn.notification ?: return
        if (notification.visibility == Notification.VISIBILITY_SECRET) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val regularText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString("\n") { it.toString() }
            .orEmpty()
        val text = when {
            bigText.isNotBlank() -> bigText
            regularText.isNotBlank() -> regularText
            else -> textLines
        }

        NotificationObservationStore.publish(
            key = sbn.key,
            packageName = sbn.packageName,
            title = title,
            text = text,
            postedAtMs = sbn.postTime
        )
    }

    private fun mayObserveNotifications(): Boolean = try {
        val mode = ModeStore(this).get()
        val monitorSessionActive = mode == AsuMode.MONITOR && InteractionSession(this).isActive()
        ModeGate.evaluate(
            mode = mode,
            action = ModeAction.NOTIFICATION_OBSERVATION,
            monitorSessionActive = monitorSessionActive,
            screenInteractive = ModeGate.isScreenInteractive(this)
        ) == com.example.asu.monitor.ModeGateDecision.ALLOW
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val PRUNE_INTERVAL_MS = 60_000L
    }
}
