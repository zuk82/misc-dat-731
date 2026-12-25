package com.example.asu.awareness

import org.junit.Assert.*
import org.junit.Test

class AwarenessEventLedgerTest {
    private var now = 10_000L
    private val ledger = AwarenessEventLedger({ now })

    private fun correlation(
        target: String = "com.example.target",
        suffix: String = "1",
        step: String = "step-2",
        authorizationGeneration: Long = 0L
    ) = OperationCorrelation(
        "task-1", step, "op-$suffix", "attempt-$suffix", target, authorizationGeneration
    )

    @Test fun acceptsFreshEventsAndDeduplicates() {
        val epoch = ledger.connect()
        val lease = requireNotNull(ledger.bind(correlation()))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 4, 0, now))
        assertEquals(1L, ledger.snapshot(lease)?.pulse?.sequence)
        assertEquals(AwarenessAcceptStatus.DUPLICATE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 4, 0, now))
        now += 5_001L
        assertNull(ledger.snapshot(lease))
        assertEquals(AwarenessAcceptStatus.STALE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 4, 0, now - 5_001L))
    }

    @Test fun rejectsPreOperationEventsAndOutOfOrderEvents() {
        val epoch = ledger.connect()
        now += 100L
        val lease = requireNotNull(ledger.bind(correlation()))
        assertEquals(AwarenessAcceptStatus.STALE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now - 1L))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))
        now += 10L
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 16, "com.example.target", 1, 0, now))
        assertEquals(AwarenessAcceptStatus.OUT_OF_ORDER_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now - 1L))
        assertEquals("com.example.target", ledger.snapshot(lease)?.correlation?.targetPackage)
    }

    @Test fun deduplicatesWithinBoundedWindowNotOnlyAdjacentEvents() {
        val epoch = ledger.connect()
        ledger.bind(correlation())
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))
        now += 1L
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 16, "com.example.target", 1, 0, now))
        assertEquals(AwarenessAcceptStatus.DUPLICATE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now - 1L))
    }

    @Test fun rejectsUnknownEventsAndTargetChanges() {
        val epoch = ledger.connect()
        val lease = requireNotNull(ledger.bind(correlation()))
        assertEquals(AwarenessAcceptStatus.INVALID_EVENT,
            ledger.observe(epoch, 777, "com.example.target", 1, 0, now))
        assertEquals(AwarenessAcceptStatus.TARGET_CHANGED,
            ledger.observe(epoch, 32, "com.example.other", 2, 0, now))
        assertTrue(ledger.switchTarget(lease, "com.example.other"))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.other", 2, 0, now))
        assertEquals("com.example.other", ledger.snapshot(lease)?.correlation?.targetPackage)
    }

    @Test fun oldSessionAndOperationLeasesCannotReadOrFinish() {
        val firstEpoch = ledger.connect()
        val firstLease = requireNotNull(ledger.bind(correlation()))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(firstEpoch, 32, "com.example.target", 1, 0, now))
        val secondEpoch = ledger.connect()
        assertNull(ledger.snapshot(firstLease))
        assertEquals(AwarenessAcceptStatus.WRONG_SESSION,
            ledger.observe(firstEpoch, 32, "com.example.target", 1, 0, now))
        val secondLease = requireNotNull(ledger.bind(correlation(suffix = "2")))
        assertNull(ledger.snapshot(firstLease))
        assertNull(ledger.snapshot(secondLease))
        assertFalse(ledger.finish(firstLease))
        assertTrue(ledger.finish(secondLease))
        assertTrue(secondEpoch > firstEpoch)
    }

    @Test fun cancellationAndRetryRejectLateObservationFromPreviousAttempt() {
        val epoch = ledger.connect()
        val first = requireNotNull(ledger.bind(correlation(suffix = "attempt1")))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))
        assertTrue(ledger.interrupt(epoch))
        assertNull(ledger.snapshot(first))
        assertEquals(AwarenessAcceptStatus.NO_ACTIVE_OPERATION,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))

        now += 10L
        val retry = requireNotNull(ledger.bind(correlation(suffix = "attempt2", step = "step-3")))
        assertFalse("A cancelled attempt lease cannot finish a retry", ledger.finish(first))
        assertEquals(AwarenessAcceptStatus.STALE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now - 1L))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 2, 0, now))
        val fresh = requireNotNull(ledger.snapshot(retry))
        assertEquals("step-3", fresh.correlation.stepId)
        assertEquals("attempt-attempt2", fresh.correlation.attemptId)
    }

    @Test fun authorizationGenerationChangeInvalidatesPriorAttemptAndTargetBinding() {
        val epoch = ledger.connect()
        val first = requireNotNull(ledger.bind(
            correlation(suffix = "grant1", authorizationGeneration = 10L)
        ))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))
        ledger.invalidateAuthorization()
        assertNull(ledger.snapshot(first))

        val next = requireNotNull(ledger.bind(
            correlation(suffix = "grant2", authorizationGeneration = 11L)
        ))
        assertEquals(AwarenessAcceptStatus.STALE_EVENT,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now - 1L))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 2, 0, now))
        assertEquals(11L, ledger.snapshot(next)?.correlation?.authorizationGeneration)
    }

    @Test fun interruptDisconnectAndAuthorizationChangeInvalidateLeases() {
        val epoch = ledger.connect()
        val lease = requireNotNull(ledger.bind(correlation()))
        assertEquals(AwarenessAcceptStatus.ACCEPTED,
            ledger.observe(epoch, 32, "com.example.target", 1, 0, now))
        assertTrue(ledger.interrupt(epoch))
        assertNull(ledger.snapshot(lease))
        val next = requireNotNull(ledger.bind(correlation(suffix = "2")))
        ledger.invalidateAuthorization()
        assertNull(ledger.snapshot(next))
        assertTrue(ledger.disconnect(epoch))
        assertFalse(ledger.isConnected())
        assertFalse(ledger.disconnect(epoch))
    }
}
