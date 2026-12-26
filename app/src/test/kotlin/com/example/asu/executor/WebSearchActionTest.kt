package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.Policy
import com.example.asu.web.WebSearchClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchActionTest {
    private val originalFetcher = WebSearchClient.fetcher
    private val ctx: Context = object : ContextWrapper(null) {}

    @After
    fun restore() {
        WebSearchClient.fetcher = originalFetcher
    }

    private fun executor(mode: AsuMode) = ActionExecutor(
        serviceProvider = { null },
        modeProvider = { mode },
        policyChecker = { _, _ -> Policy.Decision.Allowed("Aman") }
    )

    private val html = """<a class="result__a" href="https://h.example/">Hotel Murah</a><a class="result__snippet" href="x">Rp 150.000</a>"""

    @Test
    fun webSearchReturnsFormattedResults() {
        WebSearchClient.fetcher = { html }
        val result = executor(AsuMode.ON).executeAction(ToolRegistry.WEB_SEARCH, "hotel murah malang", ctx)
        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertTrue(result.message.contains("Hotel Murah"))
        assertTrue(result.message.contains("https://h.example/"))
    }

    @Test
    fun webSearchFailsCleanlyOnNetworkErrorAndEmptyResults() {
        WebSearchClient.fetcher = { throw java.io.IOException("offline") }
        assertEquals(ActionStatus.FAILED, executor(AsuMode.ON).executeAction(ToolRegistry.WEB_SEARCH, "x", ctx).status)
        WebSearchClient.fetcher = { "<html></html>" }
        assertEquals(ActionStatus.FAILED, executor(AsuMode.ON).executeAction(ToolRegistry.WEB_SEARCH, "x", ctx).status)
    }

    @Test
    fun webSearchRejectedWhenAsuOffOrQueryBlank() {
        WebSearchClient.fetcher = { html }
        assertEquals(ActionStatus.REJECTED, executor(AsuMode.OFF).executeAction(ToolRegistry.WEB_SEARCH, "x", ctx).status)
        assertEquals(ActionStatus.REJECTED, executor(AsuMode.ON).executeAction(ToolRegistry.WEB_SEARCH, "   ", ctx).status)
    }
}
