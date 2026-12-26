package com.example.asu.trigger

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeSequenceTrackerTest {
    @Test
    fun threeDistinctShakesInsideTheWindowTriggerOnTheThird() {
        val tracker = ShakeSequenceTracker()
        assertFalse(tracker.add(5.4f, 900L))
        assertFalse(tracker.add(10.5f, 1_000L))
        assertFalse(tracker.add(11.0f, 1_000L))
        assertFalse(tracker.add(12.0f, 1_000L))
        assertFalse(tracker.add(12.0f, 1_400L))
        assertTrue(tracker.add(12.0f, 1_800L))
    }

    @Test
    fun debouncePreventsOneShakeFromBeingCountedMultipleTimes() {
        val tracker = ShakeSequenceTracker()
        assertFalse(tracker.add(12.0f, 1_000L))
        assertFalse(tracker.add(12.0f, 1_100L))
        assertFalse(tracker.add(12.0f, 1_400L))
        assertTrue(tracker.add(12.0f, 1_800L))
    }

    @Test
    fun shakesOutsideTheWindowDoNotAccumulate() {
        val tracker = ShakeSequenceTracker()
        assertFalse(tracker.add(12.0f, 1_000L))
        assertFalse(tracker.add(12.0f, 2_000L))
        assertFalse(tracker.add(12.0f, 4_000L))
        assertFalse(tracker.add(12.0f, 4_500L))
    }

    @Test
    fun cooldownPreventsImmediateSecondTrigger() {
        val tracker = ShakeSequenceTracker()
        tracker.add(12.0f, 1_000L)
        tracker.add(12.0f, 1_400L)
        assertTrue(tracker.add(12.0f, 1_800L))
        assertFalse(tracker.add(12.0f, 2_000L))
    }
}
