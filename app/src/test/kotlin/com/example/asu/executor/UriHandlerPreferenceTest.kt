package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UriHandlerPreferenceTest {
    @Test
    fun explicitViaBrowserChoiceIsExtractedFromCompoundGoal() {
        assertEquals(
            "Via",
            UriHandlerPreference.requestedApp("", "Buka gsmarena di web lewat Via Browser")
        )
        assertEquals(
            "Via",
            UriHandlerPreference.requestedApp("", "Bukan lewat browser Samsung tapi lewat app Via Browser")
        )
    }

    @Test
    fun explicitOtherBrowserNamesArePreserved() {
        assertEquals("Chrome", UriHandlerPreference.requestedApp("", "Buka situs itu lewat Chrome"))
        assertEquals("Firefox", UriHandlerPreference.requestedApp("", "Gunakan Firefox untuk membuka URL"))
        assertEquals("Samsung Internet", UriHandlerPreference.requestedApp("", "Buka lewat Samsung Internet"))
    }

    @Test
    fun absentExplicitBrowserDoesNotForceAHandler() {
        assertNull(UriHandlerPreference.requestedApp("", "Buka gsmarena.com"))
        assertNull(UriHandlerPreference.requestedApp("", "Buka situs via browser"))
        assertNull(UriHandlerPreference.requestedApp("", "Buka gsmarena lewat browser"))
    }

    @Test
    fun structuredPlannerDetailCanSpecifyPreferredApp() {
        assertEquals(
            "Via Browser",
            UriHandlerPreference.requestedApp("preferredApp=Via Browser", "Buka https://gsmarena.com")
        )
    }
}
