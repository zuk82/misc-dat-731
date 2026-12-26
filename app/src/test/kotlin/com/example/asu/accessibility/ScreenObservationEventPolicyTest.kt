package com.example.asu.accessibility

import android.view.accessibility.AccessibilityEvent
import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.UiElementSnapshot
import com.example.asu.observe.resolveUiElementRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenObservationEventPolicyTest {
    @Test
    fun acceptsEveryEventRequiredByOnDemandScreenSnapshots() {
        val requiredEvents = listOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
        )

        requiredEvents.forEach { eventType ->
            assertTrue("Event $eventType must trigger a requested screen observation", isScreenObservationEventType(eventType))
        }
    }

    @Test
    fun ignoresEventsOutsideTheScreenObservationAllowlist() {
            assertFalse(isScreenObservationEventType(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED))
    }

    @Test
    fun activeWindowPackageWinsOverSystemWindowTraversalPriority() {
        assertEquals(
            "in.krosbits.musicolet",
            resolveObservedScreenPackage(
                "in.krosbits.musicolet",
                listOf("com.android.systemui", "in.krosbits.musicolet")
            )
        )
        assertEquals(
            "com.android.systemui",
            resolveObservedScreenPackage("com.android.systemui", listOf("com.android.systemui", "in.krosbits.musicolet"))
        )
    }

    @Test
    fun roleMappingDistinguishesCommonInteractiveAndroidNodes() {
        assertEquals("EDIT_TEXT", resolveUiElementRole("android.widget.EditText"))
        assertEquals("BUTTON", resolveUiElementRole("android.widget.Button"))
        assertEquals("IMAGE_BUTTON", resolveUiElementRole("android.widget.ImageButton"))
        assertEquals("TEXT", resolveUiElementRole("android.widget.TextView"))
    }

    @Test
    fun structuredJsonOnlyExposesForegroundElementsAsActionTargets() {
        val foreground = UiElementSnapshot(
            id = "e1",
            packageName = "com.example.foreground",
            role = "IMAGE_BUTTON",
            className = "android.widget.ImageButton",
            contentDescription = "Cari",
            left = 10,
            top = 20,
            right = 50,
            bottom = 60,
            clickable = true,
            enabled = true
        )
        val background = foreground.copy(
            id = "e2",
            packageName = "com.example.background",
            contentDescription = "Hapus"
        )
        val json = ScreenDigest(
            packageName = "com.example.foreground",
            lines = listOf(
                "[com.example.foreground] Halaman utama",
                "[com.example.background] Tombol Hapus"
            ),
            elements = listOf(foreground, background)
        ).structuredJson()

        assertTrue(json.contains("Cari"))
        assertTrue(json.contains("\"centerX\":30"))
        assertTrue(json.contains("\"centerY\":40"))
        assertTrue(json.contains("\"actionable\":true"))
        assertFalse(json.contains("\"contentDescription\":\"Hapus\""))
        assertTrue(json.contains("com.example.background"))
    }


    @Test
    fun structuredJsonRemainsValidWhenTheCharacterBudgetIsReached() {
        val elements = (1..40).map { index ->
            UiElementSnapshot(
                id = "e$index",
                packageName = "com.example.foreground",
                role = "BUTTON",
                className = "android.widget.Button",
                text = "Button label ".repeat(8),
                contentDescription = "Action description ".repeat(6),
                left = index,
                top = index,
                right = index + 80,
                bottom = index + 40,
                clickable = true,
                enabled = true
            )
        }
        val json = ScreenDigest(
            packageName = "com.example.foreground",
            lines = emptyList(),
            elements = elements
        ).structuredJson(maxChars = 1_000)

        assertTrue(json.length <= 1_000)
        assertTrue(json.startsWith("{\"packageName\":"))
        assertTrue(json.endsWith("}"))
        assertTrue(json.contains("\"elements\":["))
        assertTrue(json.contains("\"otherWindowPackages\":[]"))
    }

}
