package com.example.asu.chat

import android.app.Application
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class LinkSequenceControlTest {
    private val app = RuntimeEnvironment.getApplication()
    private val request = "Buka https://one.invalid/a lewat dev.one lalu buka https://two.invalid/b via dev.two"
    private val links = LinkSequence()
    private val approvals = ActionApprovalManager

    @Before fun setup() {
        approvals.clearAll()
        check(ModeStore(app).set(AsuMode.ON))
        checkNotNull(UserPrefs(app).currentChatHistoryScope())
    }
    @After fun clear() = approvals.clearAll()

    @Test fun neitherDispatchNorUnattestedSuccessUnlocksNextLeg() = runBlocking {
        for (status in listOf(ActionStatus.DISPATCHED, ActionStatus.RESULT_UNKNOWN, ActionStatus.SUCCEEDED)) {
            links.turn(app, request)
            val req = approvals.getPendingRequests().single()
            check(approvals.approve(req.requestId))
            links.approve(app, req) { _, _ -> ActionResult(status, "no proof") }
            check("Tidak ada rangkaian" in links.turn(app, "lanjutkan tautan"))
            check(approvals.getPendingRequests().isEmpty())
            approvals.clearAll()
        }
    }

    @Test fun pendingRequestCannotCrossSession() = runBlocking {
        links.turn(app, request)
        val req = approvals.getPendingRequests().single()
        check(approvals.approve(req.requestId))
        check(UserPrefs(app).rotateChatHistorySession())
        check(links.approve(app, req) { _, _ -> error("stale dispatch") }.status == ActionStatus.REJECTED)
        check("Tidak ada rangkaian" in links.turn(app, "lanjutkan tautan"))
    }

    @Test fun cancellationDoesNotDisturbIndependentPendingWork() {
        val prior = approvals.createRequest(ToolRegistry.OPEN_URI, "https://one.invalid/z", "dev.one", "independent")
        check("persetujuan lain" in links.turn(app, request))
        links.turn(app, "batalkan rangkaian tautan")
        check(approvals.getPendingRequests().single() === prior && prior.status == ApprovalRequestStatus.PENDING)
    }
}
