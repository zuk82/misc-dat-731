package com.example.asu.monitor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InteractionSessionStateTest {
    @Test
    fun sessionExpiresAtExactlyFiveMinutes() {
        val state = InteractionSessionState(lastActivityElapsedMs = 10_000L)
        assertTrue(state.isActive(10_000L))
        assertTrue(state.isActive(10_000L + InteractionSession.SESSION_TIMEOUT_MS - 1L))
        assertFalse(state.isActive(10_000L + InteractionSession.SESSION_TIMEOUT_MS))
    }

    @Test
    fun backwardsMonotonicClockFailsClosedAfterReboot() {
        val state = InteractionSessionState(lastActivityElapsedMs = 90_000L)
        assertFalse(state.isActive(1_000L))
    }

    @Test
    fun monitorAllowsOnlyOneWebPagePerChatRequest() {
        val state = InteractionSessionState(lastActivityElapsedMs = 1L, monitorWebPagesRead = 0)
        assertTrue(state.canReadMonitorWebPage())
        assertFalse(state.copy(monitorWebPagesRead = 1).canReadMonitorWebPage())
    }

    @Test
    fun missingSessionIsInactive() {
        assertFalse(InteractionSessionState(lastActivityElapsedMs = null).isActive(100L))
    }
}
