package com.example.asu.core

/**
 * Inversion boundary for the accessibility service's bounded awareness event feed.
 * The core contract deliberately exposes metadata only and has no dependency on
 * the awareness implementation package.
 */
interface AccessibilityAwarenessPort {
    fun onServiceConnected(): Long

    fun onAccessibilityEvent(
        serviceEpoch: Long,
        eventType: Int,
        packageName: String?,
        windowId: Int,
        contentChangeTypes: Int,
        eventTimeUptimeMs: Long
    )

    fun onInterrupt(serviceEpoch: Long)
    fun onServiceDisconnected(serviceEpoch: Long)
}

/** Process-level adapter registry populated by the application composition root. */
object AccessibilityAwarenessRegistry {
    @Volatile
    var current: AccessibilityAwarenessPort? = null
        private set

    fun register(port: AccessibilityAwarenessPort) {
        current = port
    }

    fun unregister(port: AccessibilityAwarenessPort) {
        if (current === port) current = null
    }
}
