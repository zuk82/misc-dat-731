package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {
    @Test
    fun webOpenIsRegisteredAsReadOnlyIdempotentTool() {
        val open = ToolRegistry.find(ToolRegistry.WEB_OPEN)
        assertNotNull(open)
        assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, open!!.retrySafety)
        assertTrue(open.purpose.contains("HTTPS"))
        assertTrue(ToolRegistry.promptSection().contains("webOpen"))
    }

    @Test
    fun registryContainsExactlyTheActionsSupportedByExecutor() {
        val expected = setOf(
            ToolRegistry.OPEN_APP, ToolRegistry.OPEN_URI, ToolRegistry.TAP_AT, ToolRegistry.SWIPE,
            ToolRegistry.CLICK_TEXT, ToolRegistry.TYPE_TEXT, ToolRegistry.SCROLL,
            ToolRegistry.GLOBAL_BACK, ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT,
            ToolRegistry.WEB_SEARCH, ToolRegistry.WEB_OPEN, ToolRegistry.OBSERVE_SCREEN, ToolRegistry.OBSERVE_NOTIFICATIONS,
            ToolRegistry.READ_FILE, ToolRegistry.LIST_DIR, ToolRegistry.WRITE_FILE,
            ToolRegistry.APPEND_FILE, ToolRegistry.GIT, ToolRegistry.RUN_TESTS
        )
        assertEquals(expected, ToolRegistry.all().map { it.action }.toSet())
        assertEquals(ToolRegistry.all().size, ToolRegistry.all().map { it.action }.toSet().size)
    }

    @Test
    fun webSearchIsRegisteredAsIdempotentAndListedInPrompt() {
        assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, ToolRegistry.find(ToolRegistry.WEB_SEARCH)?.retrySafety)
        assertTrue(ToolRegistry.promptSection().contains("webSearch"))
    }

    @Test
    fun termuxRemainsAvailableAndScriptIsMarkedAsynchronous() {
        assertTrue(ToolRegistry.supports(ToolRegistry.RUN_TERMUX))
        val script = ToolRegistry.find(ToolRegistry.RUN_TERMUX_SCRIPT)
        assertNotNull(script)
        assertTrue(script!!.asynchronous)
        assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, script.retrySafety)
    }

    @Test
    fun sideEffectingActionsAreNeverMarkedSafeForAutomaticRetry() {
        assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, ToolRegistry.find(ToolRegistry.TYPE_TEXT)!!.retrySafety)
        assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, ToolRegistry.find(ToolRegistry.CLICK_TEXT)!!.retrySafety)
        assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, ToolRegistry.find(ToolRegistry.RUN_TERMUX)!!.retrySafety)
        assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, ToolRegistry.find(ToolRegistry.OPEN_APP)!!.retrySafety)
        assertEquals(ToolRegistry.RetrySafety.STATE_DEPENDENT, ToolRegistry.find(ToolRegistry.GLOBAL_BACK)!!.retrySafety)
    }

    @Test
    fun developerActionsAreRegisteredAndNeverAutoRetried() {
        listOf(ToolRegistry.WRITE_FILE, ToolRegistry.GIT, ToolRegistry.RUN_TESTS).forEach { action ->
            assertTrue(ToolRegistry.supports(action))
            assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, ToolRegistry.find(action)?.retrySafety)
            assertTrue(ToolRegistry.promptSection().contains(action))
        }
        assertTrue(ToolRegistry.find(ToolRegistry.WRITE_FILE)!!.asynchronous)
        assertTrue(ToolRegistry.find(ToolRegistry.GIT)!!.asynchronous)
        assertTrue(ToolRegistry.find(ToolRegistry.RUN_TESTS)!!.asynchronous)
    }

    @Test
    fun termuxBackedClassificationIncludesDeveloperActionsButNotUiOrWeb() {
        listOf(
            ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT, ToolRegistry.READ_FILE,
            ToolRegistry.LIST_DIR, ToolRegistry.WRITE_FILE, ToolRegistry.GIT, ToolRegistry.RUN_TESTS
        ).forEach { assertTrue(ToolRegistry.isTermuxBacked(it)) }
        assertFalse(ToolRegistry.isTermuxBacked(ToolRegistry.CLICK_TEXT))
        assertFalse(ToolRegistry.isTermuxBacked(ToolRegistry.WEB_SEARCH))
    }

    @Test
    fun promptDoesNotAdvertiseToolsThatAreNotImplemented() {
        val prompt = ToolRegistry.promptSection()
        assertTrue(prompt.contains("runTermux"))
        assertTrue(prompt.contains("runTermuxScript"))
        assertTrue(prompt.contains("Jangan mengarang action"))
        assertFalse(prompt.contains("browserSearch"))
        assertFalse(prompt.contains("placeOrder"))
    }
}
