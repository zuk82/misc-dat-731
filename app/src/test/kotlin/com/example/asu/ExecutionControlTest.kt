package com.example.asu

import com.example.asu.ExecutionControl.State
import com.example.asu.executor.*
import com.example.asu.monitor.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExecutionControlTest {
    private val app = RuntimeEnvironment.getApplication()
    private val control = ExecutionControl
    @Test fun pauseAndRotationRequireNewIntent() {
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val job = Job()
        assertTrue(control.attach(app, job))
        control.change(app, State.ACTIVE, State.PAUSED)
        assertTrue(job.isCancelled)
        control.detach(job)
        assertFalse(control.allowed(app))
        assertTrue(prefs.rotateChatHistorySession())
        control.change(app, State.PAUSED, State.ACTIVE)
        assertEquals(State.PAUSED, control.state(app))
        assertEquals(ActionStatus.REJECTED, ActionExecutor().executeActionAfterScreenGuard("clickText", "ok", app).status)
    }
    @Test fun stopPersistsAndFencesOldQueueAfterExplicitUnlock() {
        val before = requireNotNull(control.newTaskId(app, "plan_12345678"))
        ModeStore(app).set(AsuMode.ON)
        control.change(app, State.ACTIVE, State.STOPPED)
        assertEquals(AsuMode.OFF, ModeStore(app).get())
        assertFalse(control.allowed(app.createConfigurationContext(app.resources.configuration)))
        control.change(app, State.ACTIVE, State.PAUSED)
        assertEquals(State.STOPPED, control.state(app))
        control.change(app, State.STOPPED, State.ACTIVE)
        assertFalse(control.allowedTask(app, before))
        val after = requireNotNull(control.newTaskId(app, "plan_12345678"))
        assertNotEquals(before, after)
        assertTrue(control.allowedTask(app, after))
        assertTrue(control.allowed(app))
        assertEquals(AsuMode.OFF, ModeStore(app).get())
    }

    @Test fun pauseResumeCannotRenewAnInflightTicket() {
        requireNotNull(UserPrefs(app).currentChatHistoryScope())
        val old = control.ticket(app)
        control.change(app, State.ACTIVE, State.PAUSED)
        control.change(app, State.PAUSED, State.ACTIVE)
        assertFalse(control.valid(app, old))
        assertTrue(control.valid(app, control.ticket(app)))
    }

    @Test fun rotatingSessionRevokesApprovalAndDispatchTicket() {
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val old = control.ticket(app)
        val manager = com.example.asu.policy.ActionApprovalManager
        val request = manager.createRequest("clickText", "Terbitkan", "dev.asu.sandboxboard", "test")
        assertTrue(manager.approve(request.requestId))
        assertTrue(prefs.rotateChatHistorySession())
        assertFalse(request.isValid)
        assertFalse(manager.consumeApproval("clickText", "Terbitkan", "dev.asu.sandboxboard", "", "", ""))
        assertFalse(control.valid(app, old))
    }

    @Test fun legacyCutoffCannotReauthorizeFutureDatedTasks() {
        app.getSharedPreferences("dispatch_control", 0).edit().putLong("cutoff", 1).commit()
        assertFalse(control.allowedTask(app, "plan_old"))
        val fresh = requireNotNull(control.newTaskId(app, "plan_fresh"))
        assertTrue(control.allowedTask(app, fresh))
        control.change(app, State.ACTIVE, State.STOPPED)
        control.change(app, State.STOPPED, State.ACTIVE)
        assertFalse(control.allowedTask(app, fresh))
    }
}
