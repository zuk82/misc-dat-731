package com.example.asu.executor

import android.os.SystemClock
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.accessibility.ScreenSnapshot
import com.example.asu.observe.UiElementSnapshot
import com.example.asu.observe.ScreenDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenObservationExecutorTest {
    @Test
    fun observationOverrideReturnsDeterministicSnapshotWithoutAccessibilityService() {
        val expected = ScreenDigest("com.example.target", listOf("Halaman utama"))
        val executor = ScreenObservationExecutor { null }
        executor.observationOverride = { expected }

        assertEquals(expected, executor.observeScreen())
    }

    @Test
    fun unavailableAccessibilityServiceReturnsUnknownSnapshot() {
        val executor = ScreenObservationExecutor { null }

        assertNull(executor.observeScreen())
    }

    @Test
    fun currentScreenTextsPreferFreshPublishedSnapshotWithoutRequiringService() {
        ScreenObservationStore.clearForTest()
        try {
            val now = SystemClock.elapsedRealtime()
            ScreenObservationStore.requestObservation(now)
            ScreenObservationStore.publish(
                packageName = "com.example.target",
                rawLines = listOf("[com.example.target] Halaman utama", "[com.example.target] Tombol Kirim", "[com.example.background] Tombol Kirim"),
                nowElapsedMs = now
            )

            val executor = ScreenObservationExecutor { null }

            assertEquals(listOf("[com.example.target] Halaman utama", "[com.example.target] Tombol Kirim"), executor.getCurrentScreenTexts())
        } finally {
            ScreenObservationStore.clearForTest()
        }
    }

    @Test
    fun currentScreenTextsReturnEmptyWhenSnapshotAndServiceAreUnavailable() {
        ScreenObservationStore.clearForTest()
        try {
            val executor = ScreenObservationExecutor { null }

            assertEquals(emptyList<String>(), executor.getCurrentScreenTexts())
        } finally {
            ScreenObservationStore.clearForTest()
        }
    }

    @Test
    fun coordinateTapRequiresFreshActionableForegroundElementCenter() {
        val element = UiElementSnapshot(
            id = "e1",
            packageName = "com.example.foreground",
            role = "IMAGE_BUTTON",
            className = "android.widget.ImageButton",
            contentDescription = "Search",
            left = 10,
            top = 20,
            right = 50,
            bottom = 60,
            clickable = true,
            enabled = true
        )
        val snapshot = ScreenSnapshot(
            sequence = 2L,
            capturedAtElapsedMs = 1_000L,
            packageName = "com.example.foreground",
            lines = emptyList(),
            elements = listOf(element)
        )

        assertEquals(true, isGroundedCoordinateTap(snapshot, "com.example.foreground", 30, 40, 1_100L))
        assertEquals(false, isGroundedCoordinateTap(snapshot, "com.example.background", 30, 40, 1_100L))
        assertEquals(false, isGroundedCoordinateTap(snapshot, "com.example.foreground", 31, 40, 1_100L))
        assertEquals(false, isGroundedCoordinateTap(snapshot, "com.example.foreground", 30, 40, 6_001L))
    }

    @Test
    fun coordinateTapRejectsNonActionableOrInvalidBounds() {
        val nonClickable = UiElementSnapshot(
            id = "e2",
            packageName = "com.example.foreground",
            role = "TEXT",
            className = "android.widget.TextView",
            text = "10",
            left = 0,
            top = 0,
            right = 100,
            bottom = 40,
            clickable = false,
            clickableAncestor = false
        )
        val snapshot = ScreenSnapshot(
            sequence = 3L,
            capturedAtElapsedMs = 2_000L,
            packageName = "com.example.foreground",
            lines = emptyList(),
            elements = listOf(nonClickable)
        )

        assertEquals(false, isGroundedCoordinateTap(snapshot, "com.example.foreground", 50, 20, 2_100L))
    }

}
