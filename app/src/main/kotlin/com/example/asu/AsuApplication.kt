package com.example.asu

import android.app.Application
import android.content.Intent
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.chat.ChatActivity
import com.example.asu.chat.PendingWorkResumer
import com.example.asu.chat.AsuChatOrchestrator
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import com.example.asu.core.VoiceInteractionLauncher
import com.example.asu.core.VoiceInteractionLauncherRegistry
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.core.AccessibilityAwarenessRegistry
import com.example.asu.core.PlannerAwarenessRegistry
import com.example.asu.core.DeviceAwarenessRegistry
import com.example.asu.awareness.AndroidAwarenessBridge
import com.example.asu.awareness.DeviceAwareness
import com.example.asu.data.TermuxJobManagerAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AsuApplication : Application() {
    /** Process-owned scope for work that must outlive a receiver or UI component. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One process-wide coordinator for Home voice, Chat and pending-work recovery. */
    val chatOrchestrator: AsuChatOrchestrator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AsuChatOrchestrator(
            AppDatabase.getInstance(applicationContext),
            UserPrefs(applicationContext)
        )
    }

    override fun onCreate() {
        super.onCreate()
        if (!ChatOwner.primary(this)) return
        CrashLogger.install(this)
        com.example.asu.policy.AttestationAuthority.initialize(this)
        AccessibilityAwarenessRegistry.register(AndroidAwarenessBridge)
        PlannerAwarenessRegistry.register(AndroidAwarenessBridge)
        DeviceAwarenessRegistry.register { context -> DeviceAwareness(context) }
        TermuxJobDispatcherRegistry.dispatcher = TermuxJobManagerAdapter
        VoiceInteractionLauncherRegistry.launcher = VoiceInteractionLauncher { context ->
            val launchIntent = Intent(context, ChatActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(ChatActivity.EXTRA_START_VOICE, true)
            }
            try {
                context.startActivity(launchIntent)
                true
            } catch (error: Exception) {
                Log.e(TAG, "MONITOR_VOICE_INTERACTION_LAUNCH_FAILED", error)
                false
            }
        }
        applicationScope.launch {
            if (!ChatOwner.acquire(applicationContext)) return@launch
            PendingWorkResumer.runOnce(applicationContext)
            runCatching { com.example.asu.chat.Reminders.reconcile(applicationContext) }
        }
    }

    override fun onTerminate() {
        applicationScope.cancel()
        super.onTerminate()
    }

    companion object {
        private const val TAG = "aSuApplication"
    }
}
