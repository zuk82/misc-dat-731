package com.example.asu.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspendFallbackTest {

    @Test
    fun ordinaryFailureUsesConfiguredFallback() = runBlocking {
        val result = withCancellationSafeFallback(fallback = "fallback") {
            throw IllegalStateException("temporary history lookup failure")
        }

        assertEquals("fallback", result)
    }

    @Test
    fun callerCancellationPropagatesInsteadOfReturningFallback() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        var fallbackReturned = false
        val execution = async {
            val result = withCancellationSafeFallback(fallback = "fallback") {
                entered.complete(Unit)
                awaitCancellation()
            }
            fallbackReturned = result == "fallback"
        }

        withTimeout(2_000L) { entered.await() }
        execution.cancel(CancellationException("cancel chat operation"))

        var cancellationPropagated = false
        try {
            execution.await()
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }

        assertTrue("Caller cancellation must propagate", cancellationPropagated)
        assertFalse("Cancellation must not be converted into a normal fallback result", fallbackReturned)
    }
}
