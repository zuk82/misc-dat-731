package com.example.asu.executor

import java.util.Locale

internal sealed class GestureRequest {
    data class Tap(val x: Float, val y: Float) : GestureRequest()
    data class Swipe(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Long
    ) : GestureRequest()
}

/**
 * Parses bounded coordinate gestures. Directional swipes use the current
 * display bounds; explicit coordinates are accepted for screen-aware plans.
 */
internal object GestureRequestParser {
    private val tapPattern = Regex("^\\s*(\\d{1,5})\\s*,\\s*(\\d{1,5})\\s*$")
    private val swipePattern = Regex(
        "^\\s*(\\d{1,5})\\s*,\\s*(\\d{1,5})\\s*,\\s*(\\d{1,5})\\s*,\\s*(\\d{1,5})\\s*$"
    )
    private val durationPattern = Regex("(?:^|\\s)durationMs=(\\d{2,4})(?:\\s|$)", RegexOption.IGNORE_CASE)

    fun parseTap(target: String, width: Int, height: Int): GestureRequest.Tap? {
        if (width <= 0 || height <= 0) return null
        val match = tapPattern.matchEntire(target) ?: return null
        val x = match.groupValues[1].toIntOrNull() ?: return null
        val y = match.groupValues[2].toIntOrNull() ?: return null
        if (x !in 0 until width || y !in 0 until height) return null
        return GestureRequest.Tap(x.toFloat(), y.toFloat())
    }

    fun parseSwipe(target: String, details: String, width: Int, height: Int): GestureRequest.Swipe? {
        if (width < 2 || height < 2) return null
        val duration = parseDuration(details) ?: return null
        val direction = target.trim().lowercase(Locale.ROOT)

        val points = when (direction) {
            "up" -> listOf(width * 0.5f, height * 0.78f, width * 0.5f, height * 0.22f)
            "down" -> listOf(width * 0.5f, height * 0.22f, width * 0.5f, height * 0.78f)
            "left" -> listOf(width * 0.82f, height * 0.5f, width * 0.18f, height * 0.5f)
            "right" -> listOf(width * 0.18f, height * 0.5f, width * 0.82f, height * 0.5f)
            else -> {
                val match = swipePattern.matchEntire(target) ?: return null
                val values = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
                if (values[0] !in 0 until width || values[2] !in 0 until width ||
                    values[1] !in 0 until height || values[3] !in 0 until height
                ) return null
                values.map { it.toFloat() }
            }
        }

        return GestureRequest.Swipe(points[0], points[1], points[2], points[3], duration)
    }

    private fun parseDuration(details: String): Long? {
        val match = durationPattern.find(details) ?: return if (details.isBlank()) DEFAULT_DURATION_MS else null
        val duration = match.groupValues[1].toLongOrNull() ?: return null
        return duration.takeIf { it in MIN_DURATION_MS..MAX_DURATION_MS }
    }

    const val DEFAULT_DURATION_MS = 350L
    const val MIN_DURATION_MS = 80L
    const val MAX_DURATION_MS = 2_000L
}
