package com.example.asu.monitor

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.core.AsuMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android framework integration test. This is emulator evidence, not Galaxy S9 evidence.
 * No external app or provider dispatch is performed.
 */
@RunWith(AndroidJUnit4::class)
class MonitorServiceLivenessInstrumentedTest {
    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    @After
    fun ensureServiceStopped() {
        val state = MonitorLivenessStore.snapshot().state
        if (state == MonitorLiveness.ACTIVE ||
            state == MonitorLiveness.START_REQUESTED ||
            state == MonitorLiveness.STOP_REQUESTED
        ) {
            MonitorService.stop(context)
            awaitState(MonitorLiveness.STOPPED, 10_000L)
        }
    }

    @Test
    fun foregroundServicePublishesActiveDisconnectAndStopped() {
        MonitorLivenessStore.mark(MonitorLiveness.UNKNOWN)
        ModeStore(context).set(AsuMode.OFF)

        assertTrue("Foreground start request should be accepted", MonitorService.start(context))
        assertEquals(MonitorLiveness.ACTIVE, awaitState(MonitorLiveness.ACTIVE, 15_000L))

        val serviceIntent = Intent(context, MonitorService::class.java)
        assertTrue("Service should be running before unexpected stop", context.stopService(serviceIntent))
        assertEquals(MonitorLiveness.DISCONNECTED, awaitState(MonitorLiveness.DISCONNECTED, 10_000L))

        assertTrue("Service should accept a fresh start after disconnect", MonitorService.start(context))
        assertEquals(MonitorLiveness.ACTIVE, awaitState(MonitorLiveness.ACTIVE, 15_000L))

        assertTrue("Explicit stop should persist OFF and request stop", MonitorService.stop(context))
        assertEquals(MonitorLiveness.STOPPED, awaitState(MonitorLiveness.STOPPED, 10_000L))
    }

    private fun awaitState(expected: MonitorLiveness, timeoutMs: Long): MonitorLiveness {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var observed = MonitorLivenessStore.snapshot().state
        while (SystemClock.elapsedRealtime() < deadline) {
            observed = MonitorLivenessStore.snapshot().state
            if (observed == expected) return observed
            SystemClock.sleep(50L)
        }
        assertEquals("Timed out waiting for $expected; last observed state was $observed", expected, observed)
        return observed
    }
}
