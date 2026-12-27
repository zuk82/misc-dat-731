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
        val before = System.currentTimeMillis()
        ModeStore(app).set(AsuMode.ON)
        control.change(app, State.ACTIVE, State.STOPPED)
        assertEquals(AsuMode.OFF, ModeStore(app).get())
        assertFalse(control.allowed(app.createConfigurationContext(app.resources.configuration)))
        control.change(app, State.ACTIVE, State.PAUSED)
        assertEquals(State.STOPPED, control.state(app))
        control.change(app, State.STOPPED, State.ACTIVE)
        assertFalse(control.allowed(app, before))
        assertTrue(control.allowed(app))
        assertEquals(AsuMode.OFF, ModeStore(app).get())
    }
}
