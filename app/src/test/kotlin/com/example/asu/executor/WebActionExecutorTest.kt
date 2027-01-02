package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.web.WebPageContent
import com.example.asu.web.WebSearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebActionExecutorTest {
    private val context: Context = ContextWrapper(null)

    @Test
    fun blankPageUrlIsRejectedBeforeModeGateOrNetwork() {
        var gateCalls = 0
        var readerCalls = 0
        val executor = WebActionExecutor(
            modeGateResult = { _, _, _, _ -> gateCalls++; null },
            readPage = { readerCalls++; WebPageContent("Title", it, "Body") }
        )

        val result = executor.executeWebOpen("  ", context)

        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals(0, gateCalls)
        assertEquals(0, readerCalls)
    }

    @Test
    fun webOpenUsesModeGateBeforeReadingPage() {
        var readerCalls = 0
        val blocked = ActionResult(ActionStatus.REJECTED, "Mode gate blocked", action = ToolRegistry.WEB_OPEN)
        val executor = WebActionExecutor(
            modeGateResult = { _, action, target, consume ->
                assertEquals(ToolRegistry.WEB_OPEN, action)
                assertEquals("https://docs.example/guide", target)
                assertTrue(consume)
                blocked
            },
            readPage = { readerCalls++; WebPageContent("Title", it, "Body") }
        )

        val result = executor.executeWebOpen("https://docs.example/guide", context)

        assertEquals(blocked, result)
        assertEquals(0, readerCalls)
    }

    @Test
    fun webOpenReturnsReadContentAndPreservesActionResultFields() {
        val executor = WebActionExecutor(
            modeGateResult = { _, _, _, _ -> null },
            readPage = { WebPageContent("Docs", it, "Readable content") }
        )

        val result = executor.executeWebOpen("https://docs.example/guide", context)

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals("https://docs.example/guide", result.target)
        assertTrue(result.message.contains("Judul: Docs"))
        assertTrue(result.message.contains("Readable content"))
        assertEquals(result.message, result.stdout)
    }

    @Test
    fun blankSearchQueryIsRejectedBeforeModeGateOrSearch() {
        var gateCalls = 0
        var searchCalls = 0
        val executor = WebActionExecutor(
            modeGateResult = { _, _, _, _ -> gateCalls++; null },
            searchWeb = { searchCalls++; emptyList() }
        )

        val result = executor.executeWebSearch("   ", context)

        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals(0, gateCalls)
        assertEquals(0, searchCalls)
    }

    @Test
    fun webSearchPreservesModeGateAndLimitsQueryAndResult() {
        var capturedQuery = ""
        var capturedGateTarget = ""
        val executor = WebActionExecutor(
            modeGateResult = { _, action, target, consume ->
                assertEquals(ToolRegistry.WEB_SEARCH, action)
                assertFalse(consume)
                capturedGateTarget = target
                null
            },
            searchWeb = { query ->
                capturedQuery = query
                listOf(WebSearchHit("Result", "https://result.example", "Snippet"))
            },
            formatSearchResults = { query, _ -> "formatted:$query" + "z".repeat(3_000) }
        )

        val result = executor.executeWebSearch("x".repeat(250), context)

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals(200, capturedQuery.length)
        assertEquals(capturedQuery, capturedGateTarget)
        assertTrue(result.message.startsWith("formatted:$capturedQuery"))
        assertEquals(2_000, result.message.length)
    }

    @Test
    fun emptySearchResultsDoNotBecomeSuccess() {
        val executor = WebActionExecutor(
            modeGateResult = { _, _, _, _ -> null },
            searchWeb = { emptyList() }
        )

        val result = executor.executeWebSearch("nothing found", context)

        assertEquals(ActionStatus.FAILED, result.status)
        assertFalse(result.isSuccess)
    }

    @Test
    fun providerExceptionsBecomeFailedResults() {
        val executor = WebActionExecutor(
            modeGateResult = { _, _, _, _ -> null },
            readPage = { throw IllegalStateException("page unavailable") },
            searchWeb = { throw IllegalStateException("search unavailable") }
        )

        val pageResult = executor.executeWebOpen("https://docs.example", context)
        val searchResult = executor.executeWebSearch("query", context)

        assertEquals(ActionStatus.FAILED, pageResult.status)
        assertEquals(ActionStatus.FAILED, searchResult.status)
    }
}
