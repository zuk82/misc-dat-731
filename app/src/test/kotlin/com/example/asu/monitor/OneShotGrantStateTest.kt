package com.example.asu.monitor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneShotGrantStateTest {
    private val state = OneShotGrantState(
        grantId = "grant-123",
        action = "openApp",
        inputFingerprint = "sha256-input",
        issuedAtElapsedMs = 50_000L,
        expiresAtElapsedMs = 50_000L + OneShotGrantStore.TTL_MS
    )

    @Test
    fun grantExpiresAtTenSeconds() {
        assertTrue(state.matches("grant-123", "openApp", "sha256-input", 50_000L))
        assertTrue(state.matches("grant-123", "openApp", "sha256-input", 59_999L))
        assertFalse(state.matches("grant-123", "openApp", "sha256-input", 60_000L))
    }

    @Test
    fun grantIsBoundToExactActionAndParameters() {
        assertFalse(state.matches("grant-123", "clickText", "sha256-input", 50_001L))
        assertFalse(state.matches("grant-123", "openApp", "different-input", 50_001L))
        assertFalse(state.matches("different-grant", "openApp", "sha256-input", 50_001L))
    }

    @Test
    fun backwardsMonotonicClockFailsClosed() {
        assertFalse(state.matches("grant-123", "openApp", "sha256-input", 49_999L))
    }

    @Test
    fun malformedTtlFailsClosed() {
        val malformed = state.copy(expiresAtElapsedMs = state.expiresAtElapsedMs + 1L)
        assertFalse(malformed.matches("grant-123", "openApp", "sha256-input", 50_001L))
    }
}
