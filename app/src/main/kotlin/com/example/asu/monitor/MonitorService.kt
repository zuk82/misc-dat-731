package com.example.asu.monitor

import com.example.asu.core.StructuredErrorLogger
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.example.asu.core.DiagnosticLog as Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.asu.core.AccessibilityModeControllerRegistry
import com.example.asu.core.VoiceInteractionLauncherRegistry
import com.example.asu.prefs.UserPrefs
import com.example.asu.trigger.ShakeDetector

@Throws(RuntimeException::class)
internal fun ensureMonitorNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java)
        ?: throw IllegalStateException("notification manager unavailable")
    val channel = NotificationChannel(
        MonitorService.CHANNEL_ID_FOR_TESTS,
        "aSu Monitor",
        NotificationManager.IMPORTANCE_LOW,
    ).apply {
        description = "Status monitor aSu; aksi otomatis nonaktif"
    }
    manager.createNotificationChannel(channel)
}

internal fun refreshAccessibilityStateSafely() {
    try { AccessibilityModeControllerRegistry.refreshModeState() }
    catch (_: Exception) { Log.e("aSuMonitor", "MODE_REFRESH_FAILED") }
}

internal fun stopMonitorTransition(
    setOff: () -> Boolean,
    stopService: () -> Unit,
    refreshState: () -> Unit,
    onPersistenceFailure: () -> Unit,
    onStopFailure: () -> Unit = {},
    onRefreshFailure: () -> Unit = {},
): Boolean {
    val persisted = try { setOff() } catch (_: Exception) { false }
    val stopped = try { stopService(); true } catch (_: Exception) { false }
    val refreshed = try { refreshState(); true } catch (_: Exception) { false }
    if (!persisted) try { onPersistenceFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_TRANSITION_PERSISTENCE_CALLBACK_FAILED", error)
            }
    if (!stopped) try { onStopFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_TRANSITION_STOP_CALLBACK_FAILED", error)
            }
    if (!refreshed) try { onRefreshFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_TRANSITION_REFRESH_CALLBACK_FAILED", error)
            }
    return persisted
}

internal fun recoverFromForegroundPromotionFailure(
    setOff: () -> Boolean,
    shutDown: () -> Unit,
    refreshState: () -> Unit,
    onPersistenceFailure: () -> Unit,
    onPromotionFailure: () -> Unit,
    onShutdownFailure: () -> Unit = {},
    onRefreshFailure: () -> Unit = {},
) {
    val persisted = try { setOff() } catch (_: Exception) { false }
    val stopped = try { shutDown(); true } catch (_: Exception) { false }
    val refreshed = try { refreshState(); true } catch (_: Exception) { false }
    if (!persisted) try { onPersistenceFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_RECOVERY_PERSISTENCE_CALLBACK_FAILED", error)
            }
    if (!stopped) try { onShutdownFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_RECOVERY_SHUTDOWN_CALLBACK_FAILED", error)
            }
    if (!refreshed) try { onRefreshFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_RECOVERY_REFRESH_CALLBACK_FAILED", error)
            }
    try { onPromotionFailure() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_RECOVERY_PROMOTION_CALLBACK_FAILED", error)
            }
}

class MonitorService : Service() {
    private val store by lazy(LazyThreadSafetyMode.NONE) { ModeStore(applicationContext) }
    private var stopReceiverRegistered = false
    private var startupInitializationFailed = false

    private val livenessHeartbeatHandler = Handler(Looper.getMainLooper())
    private val livenessHeartbeat = object : Runnable {
        override fun run() {
            if (MonitorLivenessStore.heartbeat()) {
                livenessHeartbeatHandler.postDelayed(
                    this,
                    MONITOR_LIVENESS_HEARTBEAT_INTERVAL_MS,
                )
            }
        }
    }

    private val notification: Notification by lazy(LazyThreadSafetyMode.NONE) { buildNotification() }

    private val stopActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_STOP) return
            MonitorLivenessStore.mark(MonitorLiveness.STOP_REQUESTED)
            stopMonitorTransition(
                setOff = { store.setIfCurrent(AsuMode.MONITOR, AsuMode.OFF) != false },
                stopService = {
                    try { stopForeground(STOP_FOREGROUND_REMOVE) } finally { stopSelf() }
                },
                refreshState = { AccessibilityModeControllerRegistry.refreshModeState() },
                onPersistenceFailure = { Log.e(TAG, "MODE_OFF_PERSIST_FAILED") },
                onStopFailure = { Log.e(TAG, "MONITOR_STOP_FAILED") },
                onRefreshFailure = { Log.e(TAG, "MODE_REFRESH_FAILED") },
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        MonitorLivenessStore.mark(MonitorLiveness.START_REQUESTED)
        try {
            ensureMonitorNotificationChannel(this)
        } catch (_: Exception) {
            startupInitializationFailed = true
            MonitorLivenessStore.mark(MonitorLiveness.FAILED)
            markOffIfStillMonitor()
            refreshModeSafely()
            Log.e(TAG, "MONITOR_CREATE_INITIALIZATION_FAILED")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            recoverStartupFailure(startId, "FOREGROUND_PROMOTION_FAILED")
            return START_NOT_STICKY
        }

        if (startupInitializationFailed) {
            MonitorLivenessStore.mark(MonitorLiveness.FAILED)
            safelyShutDown(startId)
            return START_NOT_STICKY
        }

        val currentMode = try {
            store.get()
        } catch (e: Exception) {
            Log.e(TAG, "MONITOR_MODE_READ_FAILED", e)
            MonitorLivenessStore.mark(MonitorLiveness.FAILED)
            safelyShutDown(startId)
            return START_NOT_STICKY
        }

        if (currentMode != AsuMode.MONITOR) {
            MonitorLivenessStore.mark(MonitorLiveness.STOPPED)
            safelyShutDown(startId)
            refreshModeSafely()
            return START_NOT_STICKY
        }

        try {
            registerStopActionReceiver()
        } catch (_: Exception) {
            MonitorLivenessStore.mark(MonitorLiveness.FAILED)
            recoverStartupFailure(startId, "MONITOR_STOP_RECEIVER_REGISTRATION_FAILED")
            return START_NOT_STICKY
        }

        refreshModeSafely()
        try {
            startShakeDetectorIfNeeded()
        } catch (error: Exception) {
            Log.e(TAG, "MONITOR_RUNTIME_INITIALIZATION_FAILED", error)
            recoverStartupFailure(startId, "MONITOR_RUNTIME_INITIALIZATION_FAILED")
            return START_NOT_STICKY
        }
        MonitorLivenessStore.mark(MonitorLiveness.ACTIVE)
        livenessHeartbeatHandler.removeCallbacks(livenessHeartbeat)
        livenessHeartbeatHandler.postDelayed(
            livenessHeartbeat,
            MONITOR_LIVENESS_HEARTBEAT_INTERVAL_MS,
        )
        return START_STICKY
    }

    private var shakeDetector: ShakeDetector? = null

    private fun startShakeDetectorIfNeeded() {
        if (store.get() != AsuMode.MONITOR) {
            stopShakeDetector()
            return
        }
        val userPrefs = UserPrefs(applicationContext)
        if (!userPrefs.shakeOn) {
            stopShakeDetector()
            return
        }
        if (AccessibilityModeControllerRegistry.isConnected()) {
            stopShakeDetector()
            return
        }
        if (shakeDetector == null) {
            val detector = ShakeDetector {
                onShakeTriggeredInMonitor()
            }
            try {
                detector.start(applicationContext)
                if (detector.isRunning()) shakeDetector = detector
            } catch (error: Exception) {
                try {
                    detector.stop(applicationContext)
                } catch (cleanupError: Exception) {
                    Log.w(TAG, "MONITOR_SHAKE_ROLLBACK_FAILED", cleanupError)
                }
                throw error
            }
        }
    }

    private fun stopShakeDetector() {
        val detector = shakeDetector ?: return
        shakeDetector = null
        try {
            detector.stop(applicationContext)
        } catch (error: Exception) {
            Log.w(TAG, "MONITOR_SHAKE_CLEANUP_FAILED", error)
        }
    }

    private fun onShakeTriggeredInMonitor() {
        if (store.get() == AsuMode.OFF) return
        val userPrefs = UserPrefs(applicationContext)
        if (userPrefs.vibrateOn) {
            try {
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION") vibrator.vibrate(120)
                    }
                }
            } catch (e: Exception) { Log.w(TAG, "MONITOR_VIBRATION_FAILED (${e.javaClass.simpleName})") }
        }
        if (!VoiceInteractionLauncherRegistry.launch(applicationContext)) {
            Log.e(TAG, "MONITOR_VOICE_INTERACTION_LAUNCH_UNAVAILABLE")
        }
    }

    private fun markOffIfStillMonitor() {
        val result = try { store.setIfCurrent(AsuMode.MONITOR, AsuMode.OFF) }
        catch (_: Exception) { false }
        if (result == false) Log.e(TAG, "MODE_OFF_PERSIST_FAILED")
    }

    private fun recoverStartupFailure(startId: Int, errorId: String) {
        livenessHeartbeatHandler.removeCallbacks(livenessHeartbeat)
        MonitorLivenessStore.mark(MonitorLiveness.FAILED)
        recoverFromForegroundPromotionFailure(
            setOff = {
                val result = store.setIfCurrent(AsuMode.MONITOR, AsuMode.OFF)
                result != false
            },
            shutDown = {
                unregisterStopActionReceiver()
                stopShakeDetector()
                try { stopForeground(STOP_FOREGROUND_REMOVE) } finally { stopSelfResult(startId) }
            },
            refreshState = { AccessibilityModeControllerRegistry.refreshModeState() },
            onPersistenceFailure = { Log.e(TAG, "MODE_OFF_PERSIST_FAILED") },
            onPromotionFailure = { Log.e(TAG, errorId) },
            onShutdownFailure = { Log.e(TAG, "MONITOR_SHUTDOWN_FAILED") },
            onRefreshFailure = { Log.e(TAG, "MODE_REFRESH_FAILED") },
        )
    }

    private fun safelyShutDown(startId: Int) {
        livenessHeartbeatHandler.removeCallbacks(livenessHeartbeat)
        try {
            unregisterStopActionReceiver()
            stopShakeDetector()
            try { stopForeground(STOP_FOREGROUND_REMOVE) } finally { stopSelfResult(startId) }
        } catch (_: Exception) {
            Log.e(TAG, "MONITOR_SHUTDOWN_FAILED")
            try { stopSelfResult(startId) } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuMonitor", "MONITOR_STOP_SELF_FAILED", error)
            }
        }
    }

    override fun onDestroy() {
        livenessHeartbeatHandler.removeCallbacks(livenessHeartbeat)
        val modeAtDestroy = try {
            store.get()
        } catch (error: Exception) {
            Log.e(TAG, "MONITOR_MODE_READ_FAILED_DURING_DESTROY", error)
            null
        }
        val previousLiveness = MonitorLivenessStore.snapshot().state
        MonitorLivenessStore.mark(
            when {
                modeAtDestroy == null -> MonitorLiveness.UNKNOWN
                previousLiveness == MonitorLiveness.FAILED -> MonitorLiveness.FAILED
                previousLiveness == MonitorLiveness.STOP_REQUESTED -> MonitorLiveness.STOPPED
                modeAtDestroy == AsuMode.MONITOR -> MonitorLiveness.DISCONNECTED
                else -> MonitorLiveness.STOPPED
            }
        )
        unregisterStopActionReceiver()
        stopShakeDetector()
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (error: Exception) {
            StructuredErrorLogger.warn("aSuMonitor", "MONITOR_FOREGROUND_CLEANUP_FAILED", error)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerStopActionReceiver() {
        if (stopReceiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            stopActionReceiver,
            IntentFilter(ACTION_STOP),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        stopReceiverRegistered = true
    }

    private fun unregisterStopActionReceiver() {
        if (!stopReceiverRegistered) return
        try {
            unregisterReceiver(stopActionReceiver)
            stopReceiverRegistered = false
        } catch (_: IllegalArgumentException) {
            stopReceiverRegistered = false
        } catch (_: Exception) {
            Log.e(TAG, "STOP_RECEIVER_CLEANUP_FAILED")
        }
    }

    private fun refreshModeSafely() = refreshAccessibilityStateSafely()

    private fun buildNotification(): Notification {
        val stopBroadcast = PendingIntent.getBroadcast(
            this,
            1,
            Intent(ACTION_STOP).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.example.asu.R.drawable.ic_notification)
            .setContentTitle("aSu — MONITOR")
            .setContentText("Memantau event; aksi otomatis nonaktif")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setAutoCancel(false)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "HENTIKAN", stopBroadcast)
            .build()
    }

    companion object {
        private const val TAG = "aSuMonitor"
        private const val CHANNEL_ID = "asu_monitor"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.example.asu.monitor.STOP"
        const val ACTION_REFRESH_SHAKE = "com.example.asu.monitor.REFRESH_SHAKE"
        internal const val CHANNEL_ID_FOR_TESTS = CHANNEL_ID

        /** Refresh only when MONITOR owns the sensor; ON is handled by AccessibilityService. */
        fun refreshShakeState(context: Context) {
            val appContext = context.applicationContext
            val currentMode = try { ModeStore(appContext).get() } catch (_: Exception) { AsuMode.OFF }
            if (currentMode != AsuMode.MONITOR) return
            try {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, MonitorService::class.java).setAction(ACTION_REFRESH_SHAKE)
                )
            } catch (error: Exception) {
                Log.w(TAG, "SHAKE_REFRESH_REQUEST_FAILED", error)
            }
        }

        fun start(context: Context): Boolean {
            val appContext = context.applicationContext
            val store = ModeStore(appContext)
            MonitorLivenessStore.mark(MonitorLiveness.START_REQUESTED)
            val modeBeforePreflight = try { store.get() } catch (_: Exception) { AsuMode.OFF }
            try {
                ensureMonitorNotificationChannel(appContext)
            } catch (_: Exception) {
                if (modeBeforePreflight != AsuMode.OFF) {
                    val result = try { store.setIfCurrent(modeBeforePreflight, AsuMode.OFF) }
                    catch (_: Exception) { false }
                    if (result == false) Log.e(TAG, "MODE_OFF_PERSIST_FAILED")
                }
                refreshAccessibilityStateSafely()
                MonitorLivenessStore.mark(MonitorLiveness.FAILED)
                Log.e(TAG, "MONITOR_CHANNEL_PREFLIGHT_FAILED")
                return false
            }

            val persisted = store.set(AsuMode.MONITOR)
            refreshAccessibilityStateSafely()
            if (!persisted) {
                MonitorLivenessStore.mark(MonitorLiveness.FAILED)
                return false
            }

            return try {
                ContextCompat.startForegroundService(appContext, Intent(appContext, MonitorService::class.java))
                true
            } catch (e: Exception) {
                Log.e(TAG, "MONITOR_START_REQUEST_FAILED, mengembalikan mode ke OFF", e)
                // PERBAIKAN POIN 7: Jangan bohongi pengguna. Jika gagal, kembalikan ke OFF.
                store.set(AsuMode.OFF)
                MonitorLivenessStore.mark(MonitorLiveness.FAILED)
                refreshAccessibilityStateSafely()
                false
            }
        }

        fun stopServiceOnly(context: Context) {
            val appContext = context.applicationContext
            MonitorLivenessStore.mark(MonitorLiveness.STOP_REQUESTED)
            try { appContext.stopService(Intent(appContext, MonitorService::class.java)) }
            catch (_: Exception) { Log.e(TAG, "MONITOR_STOP_SERVICE_FAILED") }
        }

        fun stop(context: Context): Boolean {
            val appContext = context.applicationContext
            MonitorLivenessStore.mark(MonitorLiveness.STOP_REQUESTED)
            return stopMonitorTransition(
                setOff = { ModeStore(appContext).set(AsuMode.OFF) },
                stopService = { appContext.stopService(Intent(appContext, MonitorService::class.java)) },
                refreshState = { AccessibilityModeControllerRegistry.refreshModeState() },
                onPersistenceFailure = { Log.e(TAG, "MODE_OFF_PERSIST_FAILED") },
                onStopFailure = { Log.e(TAG, "MONITOR_STOP_SERVICE_FAILED") },
                onRefreshFailure = { Log.e(TAG, "MODE_REFRESH_FAILED") },
            )
        }
    }
}
