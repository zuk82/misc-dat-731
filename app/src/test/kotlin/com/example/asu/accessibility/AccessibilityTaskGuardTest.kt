package com.example.asu.accessibility

import com.example.asu.monitor.AsuMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityTaskGuardTest {
    @Test fun onlyConnectedInitializedOnModeCanStartTask() {
        assertTrue(mayStartExecutorTask(connected = true, prefsInitialized = true, mode = AsuMode.ON))
        assertFalse(mayStartExecutorTask(connected = true, prefsInitialized = true, mode = AsuMode.MONITOR))
        assertFalse(mayStartExecutorTask(connected = true, prefsInitialized = true, mode = AsuMode.OFF))
    }

    @Test fun disconnectedOrUninitializedServiceCannotStartTask() {
        assertFalse(mayStartExecutorTask(connected = false, prefsInitialized = true, mode = AsuMode.ON))
        assertFalse(mayStartExecutorTask(connected = true, prefsInitialized = false, mode = AsuMode.ON))
    }
}
