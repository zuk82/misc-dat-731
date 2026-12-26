package com.example.asu.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAccessStatusTest {
    @Test
    fun matchesExpectedListenerInColonSeparatedSetting() {
        val expected = "com.example.asu/com.example.asu.accessibility.ASuNotificationListenerService"
        val enabled = "other.package/.Listener:$expected:another.package/.Listener"

        assertTrue(NotificationAccessStatus.containsEnabledComponent(enabled, expected))
    }

    @Test
    fun doesNotAcceptPartialOrMissingComponentMatches() {
        val expected = "com.example.asu/com.example.asu.accessibility.ASuNotificationListenerService"

        assertFalse(NotificationAccessStatus.containsEnabledComponent(null, expected))
        assertFalse(NotificationAccessStatus.containsEnabledComponent("", expected))
        assertFalse(NotificationAccessStatus.containsEnabledComponent("com.example.asu/com.example.asu.accessibility.ASuNotificationListenerServiceExtra", expected))
        assertFalse(NotificationAccessStatus.containsEnabledComponent("other.package/.Listener", expected))
    }
}
