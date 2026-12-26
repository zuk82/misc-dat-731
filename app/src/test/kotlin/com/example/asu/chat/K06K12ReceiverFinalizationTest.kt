package com.example.asu.chat

import android.content.Context
import com.example.asu.AsuApplication
import com.example.asu.core.TermuxJobDispatchResult
import com.example.asu.core.TermuxJobDispatcher
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.executor.ToolRegistry
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.termux.TermuxStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Exercises the notification receiver's real approval finalization path with a
 * fake Termux transport. No external command is run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = AsuApplication::class, sdk = [33])
@LooperMode(LooperMode.Mode.LEGACY)
class K06K12ReceiverFinalizationTest {
    private val application: AsuApplication = RuntimeEnvironment.getApplication() as AsuApplication
    private val context: Context = application
    private var previousDispatcher: TermuxJobDispatcher? = null
    private var nextTermuxStatus: String = TermuxStatus.TIMED_OUT.name
    private var dispatchCount = 0

    @Before
    fun setUp() {
        ModeStore(context).set(AsuMode.ON)
        ActionApprovalManager.clearAll()
        previousDispatcher = TermuxJobDispatcherRegistry.dispatcher
        TermuxJobDispatcherRegistry.dispatcher = TermuxJobDispatcher { _, _, _, _, _, _ ->
            dispatchCount++
            TermuxJobDispatchResult(
                status = nextTermuxStatus,
                summary = "synthetic receiver result",
                exitCode = if (nextTermuxStatus == TermuxStatus.SUCCEEDED.name) 0 else null
            )
        }
    }

    @After
    fun tearDown() {
        TermuxJobDispatcherRegistry.dispatcher = previousDispatcher
        ActionApprovalManager.clearAll()
    }

    private fun approval(target: String = "echo receiver"): String =
        ActionApprovalManager.createRequest(
            action = ToolRegistry.RUN_TERMUX,
            target = target,
            packageName = "com.termux",
            reason = "K06/K12 synthetic receiver test"
        ).requestId

    private fun invokeReceiver(requestId: String) {
        val receiver = com.example.asu.integration.ActionApprovalReceiver()
        val method = receiver.javaClass.declaredMethods.single { it.name == "processApproval" }
            .apply { isAccessible = true }
        runBlocking(Dispatchers.IO) {
            kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Unit> { continuation ->
                method.invoke(receiver, application, context, requestId, continuation)
            }
        }
    }

    @Test
    fun receiverTimeoutConsumesOnceWithoutSuccess() {
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        invokeReceiver(requestId)

        assertEquals(1, dispatchCount)
        assertEquals(ApprovalRequestStatus.CONSUMED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))

        invokeReceiver(requestId)
        assertEquals(1, dispatchCount)
    }

    @Test
    fun receiverSuccessIsOneDispatchAndOneConsumption() {
        nextTermuxStatus = TermuxStatus.SUCCEEDED.name
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        invokeReceiver(requestId)

        assertEquals(1, dispatchCount)
        assertEquals(ApprovalRequestStatus.CONSUMED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))

        invokeReceiver(requestId)
        assertEquals(1, dispatchCount)
    }

    @Test
    fun receiverDispatchFailureRejectsAndDoesNotReplay() {
        nextTermuxStatus = TermuxStatus.DISPATCH_FAILED.name
        val requestId = approval()
        val request = ActionApprovalManager.getRequest(requestId)!!
        invokeReceiver(requestId)

        assertEquals(1, dispatchCount)
        assertEquals(ApprovalRequestStatus.REJECTED, request.status)
        assertNull(ActionApprovalManager.getRequest(requestId))

        invokeReceiver(requestId)
        assertEquals(1, dispatchCount)
    }
}
