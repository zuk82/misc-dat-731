package com.example.asu.monitor

import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeGateTest {
    @Test
    fun consultationAndLocalTasksRemainAvailableInEveryMode() {
        for (mode in AsuMode.values()) {
            assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(mode, ModeAction.CHAT))
            assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(mode, ModeAction.LOCAL_CAPABILITY))
            assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(mode, ModeAction.TASK_STATUS))
            assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(mode, ModeAction.SAVE_PREFERENCE))
        }
    }

    @Test
    fun allExternalToolsAreDeniedInOff() {
        for (name in toolNames) {
            assertEquals(name, ModeGateDecision.MODE_OFF, ModeGate.evaluate(AsuMode.OFF, ModeGate.forTool(name), true))
        }
    }

    @Test
    fun monitorRequiresLiveSessionForEveryExternalTool() {
        for (name in toolNames) {
            val action = ModeGate.forTool(name)
            assertEquals(name, ModeGateDecision.SESSION_REQUIRED, ModeGate.evaluate(AsuMode.MONITOR, action, false))
            assertEquals(name, ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.MONITOR, action, true))
        }
    }

    @Test
    fun onKeepsFullToolsetAndBackgroundExecution() {
        for (name in toolNames) {
            assertEquals(name, ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.ON, ModeGate.forTool(name)))
        }
        assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.ON, ModeAction.BACKGROUND_ACTION))
    }

    @Test
    fun monitorAllowsForegroundWorkButNotBackgroundWork() {
        assertEquals(ModeGateDecision.ON_REQUIRED, ModeGate.evaluate(AsuMode.MONITOR, ModeAction.BACKGROUND_ACTION))
        assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.MONITOR, ModeAction.MONITOR_SERVICE))
    }

    @Test
    fun monitorCannotRunExternalActionsWhenScreenIsOffButOnCan() {
        assertEquals(
            ModeGateDecision.SCREEN_REQUIRED,
            ModeGate.evaluate(AsuMode.MONITOR, ModeAction.TERMUX_COMMAND, true, screenInteractive = false)
        )
        assertEquals(
            ModeGateDecision.ALLOW,
            ModeGate.evaluate(AsuMode.ON, ModeAction.TERMUX_COMMAND, false, screenInteractive = false)
        )
    }

    @Test
    fun shakeAndMonitorServiceHaveModeSpecificBehavior() {
        assertEquals(ModeGateDecision.MODE_OFF, ModeGate.evaluate(AsuMode.OFF, ModeAction.SHAKE))
        assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.MONITOR, ModeAction.SHAKE))
        assertEquals(ModeGateDecision.ALLOW, ModeGate.evaluate(AsuMode.MONITOR, ModeAction.MONITOR_SERVICE))
        assertEquals(ModeGateDecision.MODE_NOT_ALLOWED, ModeGate.evaluate(AsuMode.ON, ModeAction.MONITOR_SERVICE))
    }

    @Test
    fun everyRegisteredToolHasAnExplicitModeGateMapping() {
        ToolRegistry.all().forEach { tool ->
            assertEquals("Tool " + tool.action + " must have a ModeGate mapping", false, ModeGate.forTool(tool.action) == ModeAction.UNKNOWN)
        }
    }

    @Test
    fun intentAndGestureToolsUseTheUiActionGate() {
        listOf("openApp", "openUri", "tapAt", "swipe", "clickText", "typeText", "scroll", "globalBack")
            .forEach { tool ->
                assertEquals(tool, ModeAction.UI_ACTION, ModeGate.forTool(tool))
            }
    }

    @Test
    fun notificationObservationRequiresExplicitAccessModeAndActiveMonitorSession() {
        val action = ModeAction.NOTIFICATION_OBSERVATION
        assertEquals(ModeGateDecision.MODE_OFF, ModeGate.evaluate(AsuMode.OFF, action))
        assertEquals(
            ModeGateDecision.SESSION_REQUIRED,
            ModeGate.evaluate(AsuMode.MONITOR, action, monitorSessionActive = false)
        )
        assertEquals(
            ModeGateDecision.ALLOW,
            ModeGate.evaluate(AsuMode.MONITOR, action, monitorSessionActive = true, screenInteractive = true)
        )
        assertEquals(
            ModeGateDecision.SCREEN_REQUIRED,
            ModeGate.evaluate(AsuMode.MONITOR, action, monitorSessionActive = true, screenInteractive = false)
        )
        assertEquals(
            ModeGateDecision.ALLOW,
            ModeGate.evaluate(AsuMode.ON, action, screenInteractive = false)
        )
    }

    @Test
    fun unknownToolsFailClosed() {
        assertEquals(ModeAction.UNKNOWN, ModeGate.forTool("unregisteredTool"))
        assertEquals(ModeGateDecision.UNSUPPORTED_ACTION, ModeGate.evaluate(AsuMode.ON, ModeAction.UNKNOWN))
    }

    private val toolNames = ToolRegistry.all().map { it.action }
}
