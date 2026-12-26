package com.example.asu.core

/** Narrow boundary from monitor orchestration to the optional accessibility service. */
interface AccessibilityModeController {
    fun refreshModeState()
    fun isConnected(): Boolean
}

object AccessibilityModeControllerRegistry {
    @Volatile
    var current: AccessibilityModeController? = null
        private set

    fun register(controller: AccessibilityModeController) {
        current = controller
    }

    fun unregister(controller: AccessibilityModeController) {
        if (current === controller) current = null
    }

    fun refreshModeState() {
        current?.refreshModeState()
    }

    fun isConnected(): Boolean = current?.isConnected() == true
}
