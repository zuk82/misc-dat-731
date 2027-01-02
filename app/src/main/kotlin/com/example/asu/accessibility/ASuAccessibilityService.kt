package com.example.asu.accessibility

import com.example.asu.core.AccessibilityAwarenessRegistry

import com.example.asu.core.AccessibilityModeController
import com.example.asu.core.AccessibilityModeControllerRegistry
import com.example.asu.core.StructuredErrorLogger
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import com.example.asu.core.DiagnosticLog as Log
import android.accessibilityservice.GestureDescription
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.example.asu.glow.FloatingBubble
import com.example.asu.glow.GlowOverlay
import com.example.asu.glow.MarqueeOverlay
import com.example.asu.observe.UiElementSnapshot
import com.example.asu.observe.resolveUiElementRole
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.InteractionSession
import com.example.asu.core.ModeAction
import com.example.asu.monitor.ModeGate
import com.example.asu.core.ModeGateDecision
import com.example.asu.prefs.UserPrefs
import com.example.asu.trigger.ShakeDetector
import com.example.asu.trigger.ShakePolicy
import java.util.ArrayDeque
import java.util.Locale

internal fun isIndonesianLocale(locale: Locale?): Boolean {
    val lang = locale?.language ?: return false
    return lang == "id" || lang == "in"
}

internal fun mayStartExecutorTask(
    connected: Boolean,
    prefsInitialized: Boolean,
    mode: AsuMode,
    monitorSessionActive: Boolean = false,
    screenInteractive: Boolean = true,
): Boolean = connected && prefsInitialized &&
    ModeGate.evaluate(mode, ModeAction.UI_ACTION, monitorSessionActive, screenInteractive) == ModeGateDecision.ALLOW

/**
 * Keep this allowlist aligned with asu_accessibility_service.xml.
 * Screen snapshots are requested on demand; unrelated high-volume events are ignored.
 */
private val SCREEN_OBSERVATION_SYSTEM_PACKAGE_PRIORITY = listOf(
    "com.google.android.permissioncontroller",
    "com.android.permissioncontroller",
    "com.android.packageinstaller",
    "com.samsung.android.packageinstaller",
    "android",
    "com.android.systemui"
)

/** System blocker windows must be traversed before app windows under the shared node budget. */
internal fun prioritizeScreenObservationPackages(packageNames: Collection<String>): List<String> {
    val available = packageNames.toSet()
    return SCREEN_OBSERVATION_SYSTEM_PACKAGE_PRIORITY.filter { it in available } +
        packageNames.filterNot { it in SCREEN_OBSERVATION_SYSTEM_PACKAGE_PRIORITY }
}

/** Window traversal order must not override rootInActiveWindow foreground identity. */
internal fun resolveObservedScreenPackage(
    activePackage: String,
    orderedPackageNames: Collection<String>
): String = activePackage.takeIf { it.isNotBlank() }
    ?: orderedPackageNames.firstOrNull().orEmpty()

internal fun isScreenObservationEventType(eventType: Int): Boolean = when (eventType) {
    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
    AccessibilityEvent.TYPE_WINDOWS_CHANGED,
    AccessibilityEvent.TYPE_VIEW_SCROLLED,
    AccessibilityEvent.TYPE_VIEW_CLICKED,
    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
    AccessibilityEvent.TYPE_VIEW_FOCUSED -> true
    else -> false
}

class ASuAccessibilityService : AccessibilityService(), AccessibilityModeController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var awarenessServiceEpoch: Long? = null
    private var pendingScreenObservationGeneration: Long? = null
    private var pendingScreenObservationQuietPeriodMs = 0L
    private val screenObservationRunnable = Runnable {
        val generation = pendingScreenObservationGeneration
        pendingScreenObservationGeneration = null
        pendingScreenObservationQuietPeriodMs = 0L
        if (generation != null) captureRequestedScreen(generation)
    }

    private var glow: GlowOverlay? = null
    private var marquee: MarqueeOverlay? = null
    private var bubble: FloatingBubble? = null
    private var shake: ShakeDetector? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsGeneration = 0
    private var ttsRetryAfterElapsedMs = 0L

    private var pendingSpeech: String? = null
    private var pendingSpeechAtMs = 0L
    private val idleReleaseRunnable = Runnable { releaseTtsWhenIdle() }

    private var connected = false
    private var screenReceiverRegistered = false
    private var lastShakeShouldRun: Boolean? = null
    private lateinit var prefs: UserPrefs
    private lateinit var modeStore: ModeStore
    private lateinit var powerManager: PowerManager

    @Volatile
    private var taskRunning = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refreshShakeState()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connected) cleanupResources()

        ScreenObservationStore.invalidate()
        prefs = UserPrefs(this)
        modeStore = ModeStore(this)
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        try {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenReceiverRegistered = true
        } catch (e: Exception) {
            screenReceiverRegistered = false
            Log.w(TAG, "SCREEN_RECEIVER_REGISTER_FAILED", e)
        }
        connected = true
        awarenessServiceEpoch = AccessibilityAwarenessRegistry.current?.onServiceConnected()
        com.example.asu.policy.OpenClaim.change { instance = this }
        AccessibilityModeControllerRegistry.register(this)
        refreshModeState()
        Log.i(TAG, "service connected, screenInteractive=${isScreenOn()}")
    }

    override fun refreshModeState() {
        runOnMain {
            if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) return@runOnMain
            when (modeStore.get()) {
                AsuMode.OFF -> {
                    taskRunning = false
                    stopShakeOnMain()
                    bubble?.hide(); bubble = null
                    glow?.hide(); glow = null
                    marquee?.hide(); marquee = null
                    releaseTts()
                }
                AsuMode.ON, AsuMode.MONITOR -> refreshShakeStateOnMain()
            }
        }
    }

    private fun refreshShakeState() = runOnMain { refreshShakeStateOnMain() }

    private fun refreshShakeStateOnMain() {
        if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) return
        val mode = modeStore.get()
        val screenOn = isScreenOn()
        val shouldRun = ShakePolicy.shouldRun(mode, prefs.shakeOn, screenOn, taskRunning)
        if (shouldRun) {
            if (lastShakeShouldRun == true && shake?.isRunning() == true) return
            lastShakeShouldRun = true
            val detector = shake ?: ShakeDetector { onTriggered() }.also { shake = it }
            detector.start(this)
            lastShakeShouldRun = detector.isRunning()
            Log.i(TAG, "shake state changed: running=$lastShakeShouldRun")
        } else {
            if (lastShakeShouldRun == false && shake == null) return
            lastShakeShouldRun = false
            shake?.stop(this)
            shake = null
            Log.i(TAG, "shake state changed: running=false")
        }
    }

    private fun stopShakeOnMain() {
        shake?.stop(this)
        shake = null
        lastShakeShouldRun = false
    }

    private fun isScreenOn(): Boolean {
        return try {
            powerManager.isInteractive
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memeriksa powerManager.isInteractive", e)
            true
        }
    }

    override fun isConnected(): Boolean = connected

    fun setShakeEnabled(enabled: Boolean) {
        runOnMain {
            if (!connected || !::prefs.isInitialized) return@runOnMain
            prefs.shakeOn = enabled
            refreshModeState()
        }
    }

    fun setTaskRunning(running: Boolean) {
        runOnMain {
            if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) {
                if (running) Log.w(TAG, "TASK-STATE-REJECTED")
                taskRunning = false
                return@runOnMain
            }
            val mode = modeStore.get()
            val monitorSessionActive = if (mode == AsuMode.MONITOR) {
                try { InteractionSession(applicationContext).isActive() } catch (_: Exception) { false }
            } else false
            if (running && !mayStartExecutorTask(connected, true, mode, monitorSessionActive, ModeGate.isScreenInteractive(this))) {
                taskRunning = false
                Log.w(TAG, "TASK-STATE-REJECTED")
                refreshModeState()
                return@runOnMain
            }
            taskRunning = running
            Log.i(TAG, if (running) "TASK-STARTED" else "TASK-STOPPED")
            refreshModeState()
        }
    }

    fun triggerFromExternal() = onTriggered()

    fun toggleBubble(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { toggleBubble() }
            return true
        }
        if (!connected || !::modeStore.isInitialized || modeStore.get() == AsuMode.OFF) {
            bubble?.hide()
            return false
        }
        val current = bubble ?: FloatingBubble(this) { onTriggered() }.also { bubble = it }
        if (current.isVisible()) current.hide() else current.show()
        return true
    }

    fun isBubbleVisible(): Boolean = bubble?.isVisible() == true

    fun releaseSpeechEngineForSettings() {
        runOnMain {
            if (connected) releaseTts()
        }
    }

    fun applyPreferredVoiceFromSettings() {
        runOnMain {
            if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) return@runOnMain
            if (prefs.voiceOn && modeStore.get() != AsuMode.OFF) {
                if (ttsReady) applyPreferredVoiceInternal()
            } else {
                releaseTts()
            }
        }
    }

    private fun onTriggered() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onTriggered() }
            return
        }
        if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) return
        if (ModeGate.evaluate(modeStore.get(), ModeAction.SHAKE) != ModeGateDecision.ALLOW) return

        val message = "Aku mendengar."

        if (prefs.glowOn) {
            ensureGlow().showState(com.example.asu.glow.AsuVisualState.LISTENING)
        } else {
            glow?.hide()
        }

        if (prefs.vibrateOn) {
            try {
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                if (vibrator.hasVibrator()) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION") vibrator.vibrate(120)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Gagal menjalankan vibrator", e)
            }
        }

        if (prefs.voiceOn) {
            ensureTtsInitialized()
            val engine = tts
            if (ttsReady && engine != null) {
                if (!speakNow(engine, message)) {
                    ensureMarquee().show(message, 3_000L)
                    launchVoiceSession()
                }
            } else {
                pendingSpeech = message
                pendingSpeechAtMs = SystemClock.elapsedRealtime()
                ensureMarquee().show(message, 3_000L)
                launchVoiceSession()
            }
        } else {
            releaseTts()
            ensureMarquee().show(message, 3_000L)
            launchVoiceSession()
        }
    }

    private fun launchVoiceSession() {
        val intent = Intent(this, com.example.asu.chat.ChatActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(com.example.asu.chat.ChatActivity.EXTRA_START_VOICE, true)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Gagal meluncurkan ChatActivity untuk sesi suara", e)
        }
    }

    private fun speakNow(engine: TextToSpeech, message: String): Boolean {
        try {
            engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "trigger") {
                        mainHandler.post { launchVoiceSession() }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == "trigger") {
                        mainHandler.post { launchVoiceSession() }
                    }
                }
            })
        } catch (e: Exception) { Log.w(TAG, "TTS_UTTERANCE_LISTENER_SETUP_FAILED (${e.javaClass.simpleName})") }

        val status = try {
            engine.speak(message, TextToSpeech.QUEUE_FLUSH, null, "trigger")
        } catch (e: Exception) {
            Log.w(TAG, "DeadObject atau exception saat engine.speak", e)
            TextToSpeech.ERROR
        }
        if (status == TextToSpeech.ERROR) {
            releaseTtsAfterFailure(engine)
            return false
        }
        scheduleIdleRelease()
        return true
    }

    private fun speakPendingIfFresh(engine: TextToSpeech) {
        val message = pendingSpeech ?: return
        pendingSpeech = null
        if (SystemClock.elapsedRealtime() - pendingSpeechAtMs <= PENDING_SPEECH_MAX_AGE_MS) {
            speakNow(engine, message)
        }
    }

    private fun scheduleIdleRelease() {
        if (TTS_IDLE_RELEASE_MS <= 0L) return
        mainHandler.removeCallbacks(idleReleaseRunnable)
        mainHandler.postDelayed(idleReleaseRunnable, TTS_IDLE_RELEASE_MS)
    }

    private fun releaseTtsWhenIdle() {
        if (connected) releaseTts()
    }

    private fun ensureGlow(): GlowOverlay = glow ?: GlowOverlay(this).also { glow = it }
    private fun ensureMarquee(): MarqueeOverlay = marquee ?: MarqueeOverlay(this).also { marquee = it }

    private fun ensureTtsInitialized() {
        if (!connected || !::prefs.isInitialized || !::modeStore.isInitialized) return
        if (!prefs.voiceOn || modeStore.get() == AsuMode.OFF || tts != null) return
        if (SystemClock.elapsedRealtime() < ttsRetryAfterElapsedMs) return

        val generation = ++ttsGeneration
        val engineHolder = arrayOfNulls<TextToSpeech>(1)
        try {
            val engine = TextToSpeech(this) { status ->
                mainHandler.post {
                    val candidate = engineHolder[0] ?: return@post
                    if (generation != ttsGeneration || !connected || instance !== this || tts !== candidate) {
                        safeShutdown(candidate)
                        return@post
                    }
                    if (status != TextToSpeech.SUCCESS) {
                        failTtsInitialization(candidate, generation)
                        return@post
                    }
                    val languageStatus = try {
                        candidate.setLanguage(Locale.forLanguageTag("id-ID"))
                    } catch (e: Exception) {
                        Log.w(TAG, "Gagal setLanguage pada callback TTS", e)
                        TextToSpeech.LANG_NOT_SUPPORTED
                    }
                    if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                        languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        failTtsInitialization(candidate, generation)
                        return@post
                    }
                    applyPreferredVoiceInternal(candidate)
                    ttsReady = true
                    ttsRetryAfterElapsedMs = 0L
                    speakPendingIfFresh(candidate)
                    if (tts === candidate) scheduleIdleRelease()
                }
            }
            engineHolder[0] = engine
            tts = engine
            ttsReady = false
        } catch (e: Exception) {
            tts = null
            ttsReady = false
            ttsRetryAfterElapsedMs = SystemClock.elapsedRealtime() + TTS_RETRY_DELAY_MS
            Log.w(TAG, "TTS_CONSTRUCTOR_FAILED", e)
        }
    }

    private fun failTtsInitialization(engine: TextToSpeech, generation: Int) {
        if (generation == ttsGeneration && tts === engine) tts = null
        ttsReady = false
        ttsRetryAfterElapsedMs = SystemClock.elapsedRealtime() + TTS_RETRY_DELAY_MS
        safeShutdown(engine)
        Log.w(TAG, "TTS_INITIALIZATION_FAILED")
    }

    private fun releaseTtsAfterFailure(engine: TextToSpeech) {
        if (tts === engine) tts = null
        ttsGeneration++
        ttsReady = false
        ttsRetryAfterElapsedMs = SystemClock.elapsedRealtime() + TTS_RETRY_DELAY_MS
        safeShutdown(engine)
        Log.w(TAG, "TTS_SPEAK_FAILED")
    }

    private fun releaseTts() {
        pendingSpeech = null
        mainHandler.removeCallbacks(idleReleaseRunnable)
        val engine = tts
        if (engine == null && !ttsReady) {
            ttsRetryAfterElapsedMs = 0L
            return
        }
        ttsGeneration++
        tts = null
        ttsReady = false
        ttsRetryAfterElapsedMs = 0L
        if (engine != null) safeShutdown(engine)
    }

    private fun safeShutdown(engine: TextToSpeech) {
        try { engine.stop() } catch (e: Exception) { Log.w(TAG, "safeShutdown stop gagal", e) }
        try { engine.shutdown() } catch (e: Exception) { Log.w(TAG, "safeShutdown shutdown gagal", e) }
    }

    private fun applyPreferredVoiceInternal(engine: TextToSpeech? = tts) {
        val current = engine ?: return
        val voices = try { current.voices } catch (e: Exception) {
            Log.w(TAG, "Gagal mengambil current.voices", e)
            null
        } ?: return
        val stored = prefs.ttsVoiceName.take(128)
        val target = if (stored.isNotBlank()) {
            voices.firstOrNull { it.name == stored }
        } else {
            voices.firstOrNull {
                isIndonesianLocale(it.locale) &&
                    "male" in it.name.lowercase(Locale.ROOT) &&
                    "female" !in it.name.lowercase(Locale.ROOT)
            }
        }
        if (target != null) {
            try {
                current.voice = target
            } catch (e: Exception) {
                Log.w(TAG, "TTS_VOICE_SELECTION_FAILED", e)
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!connected || instance !== this || event == null) return

        // Feed only bounded event metadata to the active attempt ledger. Do this before
        // the screen-snapshot filter so click/focus/text/window signals are all correlated.
        // No AccessibilityEvent or AccessibilityNodeInfo escapes this callback.
        awarenessServiceEpoch?.let { epoch ->
            AccessibilityAwarenessRegistry.current?.onAccessibilityEvent(
                serviceEpoch = epoch,
                eventType = event.eventType,
                packageName = event.packageName?.toString(),
                windowId = event.windowId,
                contentChangeTypes = event.contentChangeTypes,
                eventTimeUptimeMs = event.eventTime
            )
        }

        if (!isScreenObservationEventType(event.eventType)) return
        val age = SystemClock.uptimeMillis() - event.eventTime
        if (age !in 0L until ScreenObservationStore.SNAPSHOT_TTL_MS) return
        val now = SystemClock.elapsedRealtime()
        val generation = ScreenObservationStore.event(now - age, now, event.eventType,
            event.windowId, event.packageName?.toString().orEmpty()) ?: return
        if (pendingScreenObservationGeneration != generation) {
            pendingScreenObservationQuietPeriodMs = 0L
        }
        pendingScreenObservationGeneration = generation
        val eventQuietPeriodMs = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> SCREEN_OBSERVATION_WINDOW_IDLE_MS
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> SCREEN_OBSERVATION_SCROLL_IDLE_MS
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> SCREEN_OBSERVATION_CONTENT_IDLE_MS
            else -> SCREEN_OBSERVATION_INTERACTION_IDLE_MS
        }
        // Keep the longest quiet period observed during this burst. Repeated content
        // events reset the trailing edge; state/window transitions get a little longer.
        pendingScreenObservationQuietPeriodMs = maxOf(pendingScreenObservationQuietPeriodMs, eventQuietPeriodMs)
        mainHandler.removeCallbacks(screenObservationRunnable)
        mainHandler.postDelayed(screenObservationRunnable, pendingScreenObservationQuietPeriodMs)
    }

    /**
     * Ambil snapshot hierarchy aktif hanya ketika planner meminta observasi.
     * Nilai password dan subtree-nya sengaja diabaikan; teks tidak ditulis ke log/database.
     */
    private fun captureRequestedScreen(expectedGeneration: Long) {
        if (!connected || instance !== this || ScreenObservationStore.currentObservationGeneration() != expectedGeneration) return

        // Ambil root dari setiap jendela interaktif yang bisa dibaca. Dialog izin/sistem
        // sering berada di window terpisah dari aplikasi yang sedang dibuka.
        val roots = linkedMapOf<String, android.view.accessibility.AccessibilityNodeInfo>()
        val activeRoot = try { rootInActiveWindow } catch (_: Exception) { null }
        val activePackage = try { activeRoot?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }

        try {
            val visibleWindows = try { windows } catch (_: Exception) { emptyList() }
            for (window in visibleWindows) {
                var node: android.view.accessibility.AccessibilityNodeInfo? = null
                try {
                    node = window.root
                    val packageName = try { node?.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
                    if (node != null && packageName.isNotBlank()) {
                        val previous = roots.putIfAbsent(packageName, node)
                        if (previous != null) {
                            try { node.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_WINDOW_NODE_RECYCLE_FAILED", error)
            }
                        }
                    } else {
                        try { node?.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_WINDOW_NODE_RECYCLE_FAILED", error)
            }
                    }
                } catch (_: Exception) {
                    try { node?.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_WINDOW_NODE_RECYCLE_FAILED", error)
            }
                } finally {
                    try { window.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_WINDOW_RECYCLE_FAILED", error)
            }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca daftar jendela interaktif", e)
        }

        if (activeRoot != null && activePackage.isNotBlank()) {
            val previous = roots.putIfAbsent(activePackage, activeRoot)
            if (previous != null) {
                try { activeRoot.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_ACTIVE_ROOT_RECYCLE_FAILED", error)
            }
            }
        } else {
            try { activeRoot?.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_ACTIVE_ROOT_RECYCLE_FAILED", error)
            }
        }

        if (roots.isEmpty()) return

        // Prioritaskan window blocker saat menentukan paket aktif DAN saat traversal.
        // Urutan traversal penting karena semua window berbagi batas node yang sama.
        val orderedPackageNames = prioritizeScreenObservationPackages(roots.keys)
        // Use the actual active root as the digest identity. System windows are still
        // traversed first for blocker detection, but must not masquerade as foreground app.
        val observedPackage = resolveObservedScreenPackage(activePackage, orderedPackageNames)

        val texts = mutableListOf<String>()
        val elements = mutableListOf<UiElementSnapshot>()
        var visited = 0
        try {
            for (packageName in orderedPackageNames) {
                val root = roots[packageName] ?: continue
                if (visited >= SCREEN_OBSERVATION_MAX_NODES || elements.size >= ScreenObservationStore.MAX_ELEMENTS) break
                val queue = ArrayDeque<Triple<android.view.accessibility.AccessibilityNodeInfo, Int, Boolean>>()
                queue.add(Triple(root, 0, false))
                while (queue.isNotEmpty() &&
                    visited < SCREEN_OBSERVATION_MAX_NODES &&
                    elements.size < ScreenObservationStore.MAX_ELEMENTS
                ) {
                    val (node, depth, clickableAncestor) = queue.removeFirst()
                    visited++
                    try {
                        val nodePackage = try { node.packageName?.toString().orEmpty() } catch (_: Exception) { "" }
                        if (nodePackage == packageName) {
                            val visible = try { node.isVisibleToUser } catch (_: Exception) { false }
                            val password = try { node.isPassword } catch (_: Exception) { true }
                            val nodeClickable = try { node.isClickable } catch (_: Exception) { false }
                            val nodeEditable = try { node.isEditable } catch (_: Exception) { false }
                            if (visible && !password) {
                                var readable = true
                                val nodeText = try { node.text?.toString().orEmpty() } catch (error: Exception) {
                                    readable = false
                                    StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_NODE_TEXT_READ_FAILED", error)
                                    ""
                                }
                                val nodeDescription = try { node.contentDescription?.toString().orEmpty() } catch (error: Exception) {
                                    readable = false
                                    StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_NODE_DESCRIPTION_READ_FAILED", error)
                                    ""
                                }
                                if (texts.size < ScreenObservationStore.MAX_LINES * 2) {
                                    if (nodeText.isNotBlank() && nodeText.length <= 500) {
                                        texts.add("[$packageName] $nodeText")
                                    }
                                    if (texts.size < ScreenObservationStore.MAX_LINES * 2 &&
                                        nodeDescription.isNotBlank() && nodeDescription.length <= 500
                                    ) {
                                        texts.add("[$packageName] $nodeDescription")
                                    }
                                }

                                // Keep semantic role, state and screen bounds before recycling the node.
                                if (elements.size < ScreenObservationStore.MAX_ELEMENTS) {
                                    val nodeClassName = try { node.className?.toString().orEmpty() } catch (_: Exception) { "" }
                                    val nodeResourceId = try { node.viewIdResourceName.orEmpty() } catch (_: Exception) { "" }
                                    val nodeBounds = android.graphics.Rect()
                                    try {
                                        node.getBoundsInScreen(nodeBounds)
                                    } catch (_: Exception) {
                                        nodeBounds.setEmpty()
                                    }
                                    elements.add(
                                        UiElementSnapshot(
                                            id = "e${elements.size + 1}",
                                            packageName = packageName,
                                            role = resolveUiElementRole(nodeClassName, nodeEditable),
                                            className = nodeClassName,
                                            text = nodeText,
                                            contentComplete = readable,
                                            progressPercent = if (nodeClassName == "android.widget.ProgressBar" && !nodeEditable)
                                                runCatching { node.rangeInfo?.let { range ->
                                                    com.example.asu.observe.ProgressVision.percent(range.min, range.max, range.current)
                                                } }.getOrNull() else null,
                                            contentDescription = nodeDescription,
                                            resourceId = nodeResourceId,
                                            left = nodeBounds.left,
                                            top = nodeBounds.top,
                                            right = nodeBounds.right,
                                            bottom = nodeBounds.bottom,
                                            visible = visible,
                                            clickable = nodeClickable,
                                            clickableAncestor = clickableAncestor,
                                            enabled = try { node.isEnabled } catch (_: Exception) { false },
                                            focused = try { node.isFocused } catch (_: Exception) { false },
                                            focusable = try { node.isFocusable } catch (_: Exception) { false },
                                            editable = nodeEditable,
                                            scrollable = try { node.isScrollable } catch (_: Exception) { false },
                                            longClickable = try { node.isLongClickable } catch (_: Exception) { false },
                                            checkable = try { node.isCheckable } catch (_: Exception) { false },
                                            checked = try { node.isChecked } catch (_: Exception) { false },
                                            selected = try { node.isSelected } catch (_: Exception) { false }
                                        ).let(ScreenObservationStore::boundContent)
                                    )
                                }
                            }
                            if (!password && depth < SCREEN_OBSERVATION_MAX_DEPTH &&
                                visited + queue.size < SCREEN_OBSERVATION_MAX_NODES
                            ) {
                                val childCount = try { node.childCount } catch (_: Exception) { 0 }
                                for (index in 0 until childCount) {
                                    if (visited + queue.size >= SCREEN_OBSERVATION_MAX_NODES) break
                                    val child = try { node.getChild(index) } catch (_: Exception) { null } ?: continue
                                    val parentAllowsClick = nodeClickable && try { node.isEnabled } catch (_: Exception) { false }
                                    queue.add(Triple(child, depth + 1, clickableAncestor || parentAllowsClick))
                                }
                            }
                        }
                    } finally {
                        try { node.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_NODE_RECYCLE_FAILED", error)
            }
                    }
                }
                while (queue.isNotEmpty()) {
                    try { queue.removeFirst().first.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_QUEUED_NODE_RECYCLE_FAILED", error)
            }
                }
            }
        } finally {
            // Root jendela yang belum sempat ditelusuri karena batas traversal tetap dilepas.
            roots.values.forEach { root -> try { root.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_ROOT_RECYCLE_FAILED", error)
            } }
            roots.clear()
        }

        ScreenObservationStore.publish(
            packageName = observedPackage,
            rawLines = texts,
            expectedGeneration = expectedGeneration,
            rawElements = elements
        )
    }

    /**
     * Dispatch a single coordinate tap. The callback reports Android's gesture
     * completion signal only; callers must still inspect the resulting UI state.
     */
    fun dispatchTapGesture(x: Float, y: Float, onResult: (Boolean) -> Unit): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return dispatchGestureStroke(path, 80L, onResult)
    }

    /**
     * Dispatch a coordinate swipe. The callback reports gesture completion,
     * not that the intended application-level outcome has been verified.
     */
    fun dispatchSwipeGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        onResult: (Boolean) -> Unit
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        return dispatchGestureStroke(path, durationMs, onResult)
    }

    private fun dispatchGestureStroke(path: Path, durationMs: Long, onResult: (Boolean) -> Unit): Boolean {
        if (!connected || durationMs <= 0L || !com.example.asu.ExecutionControl.allowed(this)) return false
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return try {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        try { onResult(true) } catch (e: Exception) {
                            Log.w(TAG, "GESTURE_RESULT_CALLBACK_FAILED")
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription) {
                        try { onResult(false) } catch (e: Exception) {
                            Log.w(TAG, "GESTURE_RESULT_CALLBACK_FAILED")
                        }
                    }
                },
                mainHandler
            )
        } catch (e: Exception) {
            Log.w(TAG, "GESTURE_DISPATCH_FAILED")
            false
        }
    }

    /** Mengambil snapshot layar sekarang juga (untuk observeScreen dan pemeriksaan sebelum aksi UI). */
    fun captureScreenNow() {
        val generation = ScreenObservationStore.currentObservationGeneration() ?: return
        captureRequestedScreen(generation)
    }

    override fun onInterrupt() {
        awarenessServiceEpoch?.let { AccessibilityAwarenessRegistry.current?.onInterrupt(it) }
        mainHandler.removeCallbacks(screenObservationRunnable)
        if (instance === this) ScreenObservationStore.invalidate()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupResources()
        Log.i(TAG, "service unbound")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupResources()
        Log.i(TAG, "service destroyed")
        super.onDestroy()
    }

    private fun cleanupResources() {
        awarenessServiceEpoch?.let { AccessibilityAwarenessRegistry.current?.onServiceDisconnected(it) }
        awarenessServiceEpoch = null
        com.example.asu.policy.OpenClaim.change { connected = false; if (instance === this) instance = null }
        AccessibilityModeControllerRegistry.unregister(this)
        ttsGeneration++

        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuAccessibility", "ACCESSIBILITY_SCREEN_RECEIVER_UNREGISTER_FAILED", error)
            }
            screenReceiverRegistered = false
        }
        mainHandler.removeCallbacksAndMessages(null)
        if (instance == null) ScreenObservationStore.invalidate()
        glow?.hide(); glow = null
        marquee?.hide(); marquee = null
        bubble?.hide(); bubble = null
        shake?.stop(this); shake = null
        lastShakeShouldRun = null
        pendingSpeech = null
        val engine = tts
        tts = null
        ttsReady = false
        ttsRetryAfterElapsedMs = 0L
        if (engine != null) safeShutdown(engine)
        taskRunning = false
    }

    companion object {
        private const val TAG = "aSuA11y"
        private const val TTS_RETRY_DELAY_MS = 30_000L
        private const val PENDING_SPEECH_MAX_AGE_MS = 4_000L
        private const val TTS_IDLE_RELEASE_MS = 60_000L
        private const val SCREEN_OBSERVATION_WINDOW_IDLE_MS = 320L
        private const val SCREEN_OBSERVATION_SCROLL_IDLE_MS = 220L
        private const val SCREEN_OBSERVATION_CONTENT_IDLE_MS = 180L
        private const val SCREEN_OBSERVATION_INTERACTION_IDLE_MS = 140L
        private const val SCREEN_OBSERVATION_MAX_NODES = 350
        private const val SCREEN_OBSERVATION_MAX_DEPTH = 24
        const val AUTO_SLEEP_AFTER_TASK = false

        @Volatile
        var instance: ASuAccessibilityService? = null
            private set
    }
}