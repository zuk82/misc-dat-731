package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationObservationExecutorTest {
    private val executor = NotificationObservationExecutor()

    @Test
    fun refusesToReadWhenAndroidAccessHasNotBeenGranted() {
        var rendered = false
        val result = executor.execute("", accessEnabled = false, listenerConnected = true) {
            rendered = true
            "unexpected"
        }

        assertEquals(ActionStatus.FAILED, result.status)
        assertEquals(ToolRegistry.OBSERVE_NOTIFICATIONS, result.action)
        assertFalse(rendered)
        assertTrue(result.message.contains("belum diberikan"))
    }

    @Test
    fun refusesToClaimAReadWhenListenerIsNotConnected() {
        val result = executor.execute("", accessEnabled = true, listenerConnected = false) { "unexpected" }

        assertEquals(ActionStatus.RESULT_UNKNOWN, result.status)
        assertTrue(result.message.contains("belum tersambung"))
    }

    @Test
    fun defaultsToTenRecentNotificationsAndDoesNotPerformActions() {
        var requestedLimit = -1
        val result = executor.execute("", accessEnabled = true, listenerConnected = true) { limit ->
            requestedLimit = limit
            "Notifikasi terbaru"
        }

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals(NotificationObservationExecutor.DEFAULT_LIMIT, requestedLimit)
        assertEquals("Notifikasi terbaru", result.message)
        assertEquals(ToolRegistry.OBSERVE_NOTIFICATIONS, result.action)
    }

    @Test
    fun acceptsOnlyLimitsBetweenOneAndTwenty() {
        var requestedLimit = -1
        val result = executor.execute("20", accessEnabled = true, listenerConnected = true) { limit ->
            requestedLimit = limit
            "ok"
        }
        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals(20, requestedLimit)

        listOf("0", "21", "recent").forEach { invalid ->
            val rejected = executor.execute(invalid, accessEnabled = true, listenerConnected = true) { "unexpected" }
            assertEquals(ActionStatus.REJECTED, rejected.status)
        }
    }
}
