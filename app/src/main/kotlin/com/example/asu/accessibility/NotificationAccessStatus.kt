package com.example.asu.accessibility

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

object NotificationAccessStatus {
    private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"

    fun isEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            ENABLED_NOTIFICATION_LISTENERS
        )
        val expected = ComponentName(context, ASuNotificationListenerService::class.java).flattenToString()
        return containsEnabledComponent(enabled, expected)
    }

    internal fun containsEnabledComponent(enabledComponents: String?, expected: String): Boolean {
        if (enabledComponents.isNullOrBlank() || expected.isBlank()) return false
        return enabledComponents.split(':').any { it.trim() == expected }
    }
}
