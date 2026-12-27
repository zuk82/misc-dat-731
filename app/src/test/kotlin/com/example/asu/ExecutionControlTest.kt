package com.example.asu

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.asu.ExecutionControl.State
import com.example.asu.policy.TaskGrantStore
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
    @Test fun stoppedSearchCannotSendQueryToBackupEvenAfterUnlock() {
        val web = com.example.asu.web.WebSearchClient
        val original = web.fetcher
        var calls = 0
        try {
            web.fetcher = {
                calls++
                control.change(app, State.ACTIVE, State.STOPPED)
                control.change(app, State.STOPPED, State.ACTIVE)
                "<html></html>"
            }
            val result = WebActionExecutor({ _, _, _, _ -> null }).executeWebSearch("arsip", app)
            assertFalse(result.isSuccess)
            assertEquals(1, calls)
        } finally { web.fetcher = original }
    }

    @Test fun discardPageAfterProfileRotation() {
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val executor = WebActionExecutor({ _, _, _, _ -> null }, readPage = {
            check(prefs.rotateChatHistorySession())
            com.example.asu.web.WebPageContent("private", it, "late-private-body")
        })
        val result = executor.executeWebOpen("https://example.org", app)
        assertFalse(result.isSuccess)
        assertFalse(result.message.contains("late-private-body"))
    }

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

    private fun brokenControl(writes: Int) = object : ContextWrapper(app) {
        var remaining = writes
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val prefs = super.getSharedPreferences(name, mode)
            if (name != "dispatch_control") return prefs
            return object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    if (remaining-- > 0) throw IllegalStateException("unavailable storage")
                    return prefs.edit()
                }
            }
        }
    }

    @Test fun failedPausePersistsEmergencyFenceAndRejectsRestoredGrant() {
        val grant = OneShotGrantStore(app) { 5L }
        val id = requireNotNull(grant.issue(ToolRegistry.OPEN_APP, "Spotify"))
        val mode = app.getSharedPreferences("asu_mode", 0)
        val saved = mode.all
        val job = Job()
        assertTrue(control.attach(app, job))
        val old = control.ticket(app)
        control.change(brokenControl(1), State.ACTIVE, State.PAUSED)
        assertTrue(job.isCancelled)
        control.detach(job)
        assertFalse(mode.contains(OneShotGrantStore.KEY_ID))
        val recreated = app.createConfigurationContext(app.resources.configuration)
        assertEquals(State.STOPPED, control.state(recreated))
        assertNull(grant.issue(ToolRegistry.OPEN_APP, "Spotify"))
        control.change(recreated, State.STOPPED, State.ACTIVE)
        assertFalse(control.valid(app, old))
        val edit = mode.edit()
        saved.forEach { (key, value) ->
            if (value is Long) edit.putLong(key, value)
            if (value is String) edit.putString(key, value)
        }
        assertTrue(edit.commit())
        assertFalse(OneShotGrantStore(recreated) { 6L }.consume(id, ToolRegistry.OPEN_APP, "Spotify"))
        val fresh = requireNotNull(grant.issue(ToolRegistry.OPEN_APP, "Spotify"))
        assertTrue(grant.consume(fresh, ToolRegistry.OPEN_APP, "Spotify"))
        assertFalse(grant.consume(fresh, ToolRegistry.OPEN_APP, "Spotify"))
    }

    @Test fun doubleWriteFailureHoldsUntilFreshNamespaceCanBePersisted() {
        val old = requireNotNull(control.newTaskId(app, "plan_old"))
        val pkg = "com.spotify.music"
        assertEquals(1, TaskGrantStore.grant(app, old, listOf(pkg)))
        try {
            control.change(brokenControl(2), State.ACTIVE, State.STOPPED)
            assertFalse(control.allowed(app))
            assertFalse(TaskGrantStore.isGranted(app, old, pkg))
            control.change(app, State.ACTIVE, State.STOPPED)
            assertEquals(State.STOPPED, control.state(app))
        } finally {
            control.change(app, State.STOPPED, State.ACTIVE)
        }
        val fresh = requireNotNull(control.newTaskId(app, "plan_new"))
        assertFalse(control.allowedTask(app, old))
        assertFalse(TaskGrantStore.isGranted(app, old, pkg))
        assertEquals(0, TaskGrantStore.copyGrants(app, old, fresh))
        assertEquals(1, TaskGrantStore.grant(app, fresh, listOf(pkg)))
        assertTrue(TaskGrantStore.isGranted(app, fresh, pkg))
        TaskGrantStore.revokeTask(app, old)
        TaskGrantStore.revokeTask(app, fresh)
    }

    @Test fun oneShotCannotCrossSessionOrInheritedRapidResume() {
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val grants = OneShotGrantStore(app) { 100L }
        val id = requireNotNull(grants.issue(ToolRegistry.OPEN_APP, "Spotify"))
        assertTrue(prefs.rotateChatHistorySession())
        assertFalse(grants.consume(id, ToolRegistry.OPEN_APP, "Spotify"))
        val admission = control.ticket(app)
        repeat(3) {
            control.change(app, State.ACTIVE, State.PAUSED)
            control.change(app, State.PAUSED, State.ACTIVE)
        }
        control.bound(admission) {
            assertFalse(control.allowed(app))
            assertNull(grants.issue(ToolRegistry.OPEN_APP, "Spotify"))
            assertNull(control.newTaskId(app, "plan_late"))
        }
        assertTrue(control.allowed(app))
    }

    @Test fun failedResumeCannotExposeAnActiveInMemorySnapshot() {
        control.change(app, State.ACTIVE, State.PAUSED)
        val failing = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                val prefs = super.getSharedPreferences(name, mode)
                if (name != "dispatch_control") return prefs
                return object : SharedPreferences by prefs {
                    override fun edit(): SharedPreferences.Editor {
                        val delegate = prefs.edit()
                        val type = SharedPreferences.Editor::class.java
                        return java.lang.reflect.Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                            val value = method.invoke(delegate, *(args ?: emptyArray()))
                            when {
                                method.name == "commit" -> false // already visible in memory
                                value === delegate -> proxy
                                else -> value
                            }
                        } as SharedPreferences.Editor
                    }
                }
            }
        }
        try {
            control.change(failing, State.PAUSED, State.ACTIVE)
            assertEquals(State.STOPPED, control.state(app))
            assertFalse(control.allowed(app))
        } finally {
            control.change(app, State.STOPPED, State.ACTIVE)
        }
        assertTrue(control.allowed(app))
    }

    @Test fun independentHoldOverridesOldActiveRecordUntilExplicitReconfirmation() {
        val old = requireNotNull(control.newTaskId(app, "plan_previous"))
        val ticket = control.ticket(app)
        control.change(brokenControl(2), State.ACTIVE, State.STOPPED)
        val recreated = app.createConfigurationContext(app.resources.configuration)
        assertTrue(recreated.getSharedPreferences("dispatch_recovery", 0).getBoolean("hold", false))
        assertEquals(State.STOPPED, control.state(recreated))
        assertFalse(control.valid(recreated, ticket))
        control.change(recreated, State.STOPPED, State.ACTIVE)
        assertTrue(control.allowed(app))
        assertFalse(control.allowedTask(app, old))
        assertFalse(control.valid(app, ticket))
    }

    @Test fun staleSharedPreferencesOrMissingRevisionHoldDispatch() {
        val ticket = control.ticket(app)
        control.change(app, State.ACTIVE, State.STOPPED)
        control.change(app, State.STOPPED, State.ACTIVE)
        val valid = control.ticket(app)
        assertTrue(control.valid(app, valid))
        val stamp = java.io.File(app.noBackupFilesDir, "dispatch-revision")
        val revision = stamp.readText()
        stamp.writeText(java.util.UUID.randomUUID().toString())
        assertFalse(control.valid(app, valid))
        assertEquals(State.STOPPED, control.state(app))
        assertTrue(stamp.delete())
        assertFalse(control.allowed(app))
        control.change(app, State.STOPPED, State.ACTIVE)
        assertNotEquals(revision, stamp.readText())
        assertFalse(control.valid(app, ticket))
        assertFalse(control.valid(app, valid))
        assertTrue(control.allowed(app))
    }
}
