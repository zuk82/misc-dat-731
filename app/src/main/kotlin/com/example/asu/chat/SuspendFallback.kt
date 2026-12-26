package com.example.asu.chat

import kotlinx.coroutines.CancellationException

/**
 * Uses a fallback for ordinary failures while preserving structured coroutine cancellation.
 */
internal suspend fun <T> withCancellationSafeFallback(
    fallback: T,
    block: suspend () -> T
): T = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    fallback
}
