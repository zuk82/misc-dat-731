package com.example.asu

import org.junit.Assert.*
import org.junit.Test

class HomeDragTest {
    @Test fun longDirectionalSwipesIncludeSparseMotion() {
        val drag = HomeDrag(910f, 900f, 1080, 20)
        assertTrue(drag.accepts(925f, 500))
        assertEquals(2, drag.destination(110f, false))
        assertEquals(0, drag.destination(110f, true))
        assertEquals(0, HomeDrag(80f, 450f, 720, 0).destination(650f, false))
    }

    @Test fun tapsVerticalScrollAndLongHoldsAreNeverForced() {
        val drag = HomeDrag(500f, 900f, 1080, 50)
        assertNull(drag.destination(500f, false))
        assertNull(drag.destination(180f, false))
        assertFalse(drag.accepts(600f, 100))
        assertFalse(drag.accepts(900f, 49))
        assertFalse(drag.accepts(900f, 2000))
    }
}
