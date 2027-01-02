package com.example.asu.termux

import android.content.Intent
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TermuxProtocolTest {
    private fun parse(exit: Int?, error: Int = -1) = TermuxBridge.parseCallback(
        Intent().putExtra("exitCode", 0).putExtra("result", Bundle().apply {
            putInt("err", error)
            if (exit != null) putInt("exitCode", exit)
            putString("stdout", "ok")
        }))

    @Test fun officialEnvelope() {
        assertEquals(TermuxStatus.SUCCEEDED, parse(0).status)
        assertEquals("ok", parse(0).stdout)
        assertEquals(7, parse(7).exitCode)
        assertEquals(TermuxStatus.FAILED, parse(7).status)
    }
    @Test fun transportErrorOrMissingChildStatusCannotFallThrough() {
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(null).status)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(0, 0).status)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(0, 1).status)
    }

    @Test fun rotationAfterCreationInvalidatesSplitDispatchAndStatus() = kotlinx.coroutines.runBlocking {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = com.example.asu.prefs.UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val jobs = com.example.asu.data.TermuxJobManager
        val row = jobs.createJob(app, "echo hello")
        assertEquals("CREATED", row.status)
        assertFalse(jobs.latestStatus(app).contains("hello"))
        check(prefs.rotateChatHistorySession())
        assertTrue(jobs.latestStatus(app).startsWith("Belum ada"))
        assertEquals("REJECTED", jobs.dispatchJob(app, row.jobId).status)
        assertFalse(TermuxBridge.isCommandMonitored(row.token))
    }

    @Test fun maskedJournalCannotBecomeAnExecutableCommand() = kotlinx.coroutines.runBlocking {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        requireNotNull(com.example.asu.prefs.UserPrefs(app).currentChatHistoryScope())
        val secret = "fixtureCanary8391"
        val redactor = com.example.asu.policy.Redactor
        check(redactor.registerSecret(secret))
        try {
            val jobs = com.example.asu.data.TermuxJobManager
            val row = jobs.createJob(app, "echo $secret")
            assertFalse(row.command.contains(secret))
            assertEquals("REJECTED", jobs.dispatchJob(app, row.jobId).status)
            assertFalse(TermuxBridge.isCommandMonitored(row.token))
        } finally { redactor.unregisterSecret(secret) }
    }

    @Test fun missingProviderIsExplainedWithoutLaunching() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        assertTrue("tidak terlihat" in TermuxReadiness.inspect(app))
        assertNull(org.robolectric.Shadows.shadowOf(app).nextStartedService)
    }

    @Test fun staleSessionCannotDeliverEvenAnExitZeroCallback() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = com.example.asu.prefs.UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val callbacks = mutableListOf<TermuxResult>()
        // Install only a resolver declaration in Robolectric. No service runs.
        // AndroidX checks the app's signature permission before API 33.
        org.robolectric.Shadows.shadowOf(app).grantPermissions(
            app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val provider = android.content.pm.ApplicationInfo().apply {
            packageName = "com.termux"
            enabled = true
        }
        val component = android.content.pm.ServiceInfo().apply {
            name = "com.termux.app.RunCommandService"
            applicationInfo = provider
            packageName = provider.packageName
            exported = true
            enabled = true
            permission = "com.termux.permission.RUN_COMMAND"
        }
        org.robolectric.Shadows.shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = provider.packageName
            applicationInfo = provider
            services = arrayOf(component)
        })
        assertTrue(TermuxReadiness.inspect(app).contains("Izin RUN_COMMAND"))
        org.robolectric.Shadows.shadowOf(app).grantPermissions("com.termux.permission.RUN_COMMAND")
        assertTrue(TermuxReadiness.inspect(app).contains("allow-external-apps"))
        val token = "local_callback_rotation"
        try {
            val result = TermuxBridge.execute(app, "uptime", token) { callbacks.add(it) }
            assertEquals(result.message, TermuxStatus.DISPATCHED, result.status)
            val intent = requireNotNull(org.robolectric.Shadows.shadowOf(app).nextStartedService)
            assertEquals("com.termux.app.RunCommandService", intent.component?.className)
            val action = requireNotNull(TermuxBridge.actionForTest(token))
            check(prefs.rotateChatHistorySession())
            val response = Intent(action).setPackage(app.packageName).putExtra("result", Bundle().apply {
                putInt("err", -1)
                putInt("exitCode", 0)
                putString("stdout", "stale fixture")
            })
            repeat(2) {
                app.sendBroadcast(response)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            }
            assertEquals(TermuxStatus.RESULT_UNKNOWN, callbacks.single().status)
            assertTrue(callbacks.single().stdout.isEmpty())
            assertFalse(TermuxBridge.isCommandMonitored(token))
        } finally { TermuxBridge.cancelCommand(app, token) }
    }

    @Test fun cancellationBeforeIpcAndMalformedCodesCannotReportProcessExit() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        requireNotNull(com.example.asu.prefs.UserPrefs(app).currentChatHistoryScope())
        val shadow = org.robolectric.Shadows.shadowOf(app)
        shadow.grantPermissions(app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            "com.termux.permission.RUN_COMMAND")
        val replies = mutableListOf<TermuxResult>()
        var seen = false
        TermuxBridge.executeGuarded(app, "uptime", "held-before-ipc", 3000, {
            seen = true
            false
        }) { replies.add(it) }
        check(seen && replies.single().status == TermuxStatus.DISPATCH_FAILED)
        check(!TermuxBridge.isCommandMonitored("held-before-ipc") && shadow.nextStartedService == null)
        check(TermuxBridge.parseResultBundle(Bundle().apply { putString("exitCode","0") }).status ==
            TermuxStatus.RESULT_UNKNOWN)
    }
}
