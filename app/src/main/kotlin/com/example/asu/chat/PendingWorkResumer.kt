package com.example.asu.chat

import android.content.Context
import com.example.asu.AsuApplication
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Startup has no visible recipient and cannot grant permission to write history. */
object NoopChatListener : ChatOrchestratorListener {
    override fun readyForResult() = false
    override fun onSearchReady(speech: Boolean, take: () -> String?) = false
    override fun onUserMessageAdded(text: String) {}
    override fun onAiMessageAdded(text: String) {}
    override fun onAiMessageUpdated(text: String) {}
    override fun onSpeechRequested(text: String) {}
    override fun onProcessingStateChanged(isProcessing: Boolean) {}
}

/**
 * Dipanggil sekali per proses (MainActivity atau MonitorService): memulihkan tugas terputus, lalu melanjutkan
 * tugas READY yang sudah berprogres dan rantai tahap otonom tanpa menunggu tombol Resume.
 */
object PendingWorkResumer {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val TAG = "PendingWorkResumer"

    /** Wait for the already launched recovery scan. Never start, cancel or claim work here. */
    internal suspend fun awaitCurrentScan() {
        requireNotNull(scope.coroutineContext[Job]).children.toList().joinAll()
    }

    fun runOnce(appContext: Context) {
        if (!com.example.asu.ExecutionControl.allowed(appContext)) return
        if (!started.compareAndSet(false, true)) return
        val ticket = com.example.asu.ExecutionControl.ticket(appContext)
        scope.launch(com.example.asu.ExecutionControl.element(ticket)) {
            var completed = false
            try {
                val db = AppDatabase.getInstance(appContext)
                val orchestrator = (appContext.applicationContext as? AsuApplication)?.chatOrchestrator
                    ?: AsuChatOrchestrator(db, UserPrefs(appContext))
                com.example.asu.data.TermuxJobManager.reconcileDanglingJobs(appContext)
                if (!com.example.asu.ExecutionControl.valid(appContext, ticket)) return@launch
                val recovered = orchestrator.recoverInterruptedTasks(appContext)
                if (recovered.isNotEmpty()) Log.w(TAG, "Pemulihan planner: ${recovered.size} tugas dipulihkan")
                // Reuse the chat-time outbox path so a D-verified experience that was
                // consumed before process death is projected once at startup instead of
                // waiting for the next chat turn. Already-PERSISTED claims are not pending,
                // so a repeated startup cannot duplicate memory; a failure stays PENDING
                // and is reported as deferred, never as success.
                try {
                    val projected = orchestrator.memoryManager.recoverDVerifiedExperienceOutbox(appContext)
                    if (projected > 0) Log.w(TAG, "Proyeksi D→E dipulihkan saat startup: $projected")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e(TAG, "D_EXPERIENCE_OUTBOX_RECOVERY_DEFERRED", error)
                }
                if (!com.example.asu.ExecutionControl.valid(appContext, ticket)) return@launch
                orchestrator.resumePendingWork(appContext, NoopChatListener)
                completed = com.example.asu.ExecutionControl.valid(appContext, ticket)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pemulihan pekerjaan tertunda gagal", e)
            } finally {
                // Kegagalan sementara (mis. DB belum siap) boleh dicoba lagi pada proses yang sama.
                if (!completed) started.set(false)
            }
        }
    }
}
