package com.example.asu.chat

import android.content.Context
import com.example.asu.core.TermuxJobDispatchResult
import com.example.asu.core.TermuxJobDispatcher
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ToolRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.TermuxStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Exercises the real chat command -> approval -> executor path. The Termux
 * dispatcher is a local fake, so no command or external action is executed.
 */
@RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class K06K12ChatFinalizationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var database: AppDatabase
    private lateinit var databaseName: String
    private lateinit var orchestrator: AsuChatOrchestrator
    private var previousDispatcher: TermuxJobDispatcher? = null
    private var nextTermuxStatus: String = TermuxStatus.TIMED_OUT.name
    private var dispatchCount = 0

    private class Listener : ChatOrchestratorListener {
        val aiMessages = mutableListOf<String>()
        override fun onUserMessageAdded(text: String) {}
        override fun onAiMessageAdded(text: String) { if (text.isNotBlank()) aiMessages += text }
        override fun onAiMessageUpdated(text: String) { aiMessages += text }
        override fun onSpeechRequested(text: String) {}
        override fun onProcessingStateChanged(isProcessing: Boolean) {}
    }

    @Before
    fun setUp() {
        ModeStore(context).set(AsuMode.ON)
        ActionApprovalManager.clearAll()
        databaseName = "k06-chat-${System.nanoTime()}.db"
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        orchestrator = AsuChatOrchestrator(database, UserPrefs(context), ActionExecutor())
        previousDispatcher = TermuxJobDispatcherRegistry.dispatcher
        TermuxJobDispatcherRegistry.dispatcher = TermuxJobDispatcher { _, _, _, _, _, _ ->
            dispatchCount++
            TermuxJobDispatchResult(
                status = nextTermuxStatus,
                summary = "synthetic Termux result",
                exitCode = if (nextTermuxStatus == TermuxStatus.SUCCEEDED.name) 0 else null
            )
        }
    }

    @After
    fun tearDown() {
        TermuxJobDispatcherRegistry.dispatcher = previousDispatcher
        ActionApprovalManager.clearAll()
        database.close()
        context.deleteDatabase(databaseName)
    }

    private fun approval(target: String = "echo k06"): String =
        ActionApprovalManager.createRequest(
            action = ToolRegistry.RUN_TERMUX,
            target = target,
            packageName = "com.termux",
            reason = "K06/K12 synthetic test"
        ).requestId

    private fun send(command: String, listener: Listener) {
        val worker = Executors.newSingleThreadExecutor()
        try {
            val task = worker.submit {
                runBlocking { orchestrator.handleMessage(command, context, listener) }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (!task.isDone && System.nanoTime() < deadline) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            task.get(1, TimeUnit.SECONDS)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun chatTimeoutIsConsumedWithoutSuccessAndCannotBeReplayed() {
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        val listener = Listener()
        send("setuju $requestId", listener)

        assertEquals(1, dispatchCount)
        assertEquals(ApprovalRequestStatus.CONSUMED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))
        assertTrue(listener.aiMessages.any { it.contains("melewati batas waktu") })
        assertFalse(listener.aiMessages.any { it.contains("✅") })

        send("setuju $requestId", listener)
        assertEquals(1, dispatchCount)
        assertTrue(listener.aiMessages.any { it.contains("Tidak ada permintaan aksi aktif") })
    }

    @Test
    fun chatSuccessIsOneDispatchAndOneConsumption() {
        nextTermuxStatus = TermuxStatus.SUCCEEDED.name
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        val listener = Listener()
        send("setuju $requestId", listener)

        assertEquals(1, dispatchCount)
        assertEquals(ApprovalRequestStatus.CONSUMED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))
        assertTrue(listener.aiMessages.any { it.contains("✅") })
    }

    @Test
    fun chatDispatchFailureIsTerminalAndNotReplayed() {
        nextTermuxStatus = TermuxStatus.DISPATCH_FAILED.name
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        val listener = Listener()
        send("setuju $requestId", listener)

        assertEquals(1, dispatchCount)
        // com.termux is a declared local capability (Policy.ALLOW), so the executor
        // does not pre-consume the request; the shared finalizer owns this decision.
        assertEquals(ApprovalRequestStatus.REJECTED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))
        assertTrue(listener.aiMessages.any { it.contains("gagal dikirim") })
        assertFalse(listener.aiMessages.any { it.contains("✅") })

        send("setuju $requestId", listener)
        assertEquals(1, dispatchCount)
    }
}
