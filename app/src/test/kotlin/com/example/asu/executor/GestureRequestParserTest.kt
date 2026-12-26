package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureRequestParserTest {
    @Test
    fun parsesTapWithinDisplayBounds() {
        assertEquals(GestureRequest.Tap(120f, 800f), GestureRequestParser.parseTap("120,800", 1080, 2400))
        assertNull(GestureRequestParser.parseTap("1080,800", 1080, 2400))
        assertNull(GestureRequestParser.parseTap("120,-1", 1080, 2400))
    }

    @Test
    fun parsesDirectionalSwipeWithinDisplayBounds() {
        val directional = GestureRequestParser.parseSwipe("up", "", 1080, 2400)
        assertEquals(350L, directional?.durationMs)
        assertTrue(kotlin.math.abs(directional!!.startX - 540f) < 0.01f)
        assertTrue(kotlin.math.abs(directional.startY - 1872f) < 0.01f)
        assertTrue(kotlin.math.abs(directional.endX - 540f) < 0.01f)
        assertTrue(kotlin.math.abs(directional.endY - 528f) < 0.01f)
        assertEquals(
            GestureRequest.Swipe(100f, 200f, 900f, 200f, 500L),
            GestureRequestParser.parseSwipe("100,200,900,200", "durationMs=500", 1080, 2400)
        )
    }

    @Test
    fun rejectsOutOfBoundsCoordinatesAndInvalidDurations() {
        assertNull(GestureRequestParser.parseSwipe("0,200,1200,200", "", 1080, 2400))
        assertNull(GestureRequestParser.parseSwipe("up", "durationMs=20", 1080, 2400))
        assertNull(GestureRequestParser.parseSwipe("up", "durationMs=2501", 1080, 2400))
        assertNull(GestureRequestParser.parseSwipe("diagonal-ish", "", 1080, 2400))
    }
}
