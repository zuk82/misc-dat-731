package com.example.asu.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalExpiryTest {
    private val ttl = ApprovalStore.TTL_MS
    private val now = 1_800_000_000_000L

    @Test fun timestampJustInside48HourTtlIsValid() {
        assertTrue(ApprovalStore.isTimestampApproved(now - ttl + 1L, now, ttl))
    }

    @Test fun exact48HourBoundaryIsExpired() {
        assertFalse(ApprovalStore.isTimestampApproved(now - ttl, now, ttl))
    }

    @Test fun futureTimestampFailsClosed() {
        assertFalse(ApprovalStore.isTimestampApproved(now + 1L, now, ttl))
    }

    @Test fun corruptOrWrongTypedPreferenceReadFailsClosed() {
        val fallback = ApprovalStore.readTimestamp { throw ClassCastException("synthetic corrupt preference") }
        assertEquals(0L, fallback)
        assertFalse(ApprovalStore.isTimestampApproved(fallback, now, ttl))
    }
}
