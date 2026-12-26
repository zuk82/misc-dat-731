package com.example.asu.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialRequestOrderingTest {

    @Test
    fun earlierInFlightRequestCanBeSupersededByLaterMessage() {
        assertTrue(InitialRequestOrdering.isOlder(candidateSequence = 1L, currentSequence = 2L))
    }

    @Test
    fun earlierMessageCannotSupersedeNewerInFlightRequest() {
        assertFalse(InitialRequestOrdering.isOlder(candidateSequence = 2L, currentSequence = 1L))
    }

    @Test
    fun persistedChainWithoutInMemorySequenceIsTreatedAsOlder() {
        assertTrue(InitialRequestOrdering.isOlder(candidateSequence = null, currentSequence = 1L))
    }

    @Test
    fun currentRequestDoesNotSupersedeItself() {
        assertFalse(InitialRequestOrdering.isOlder(candidateSequence = 7L, currentSequence = 7L))
    }

    @Test
    fun nextSequenceIncrementsForRequestsInTheSameMillisecond() {
        val base = InitialRequestOrdering.nextSequence(0L, 1_700_000_000_000L)
        val next = InitialRequestOrdering.nextSequence(base, 1_700_000_000_000L)

        assertTrue(next > base)
    }

    @Test
    fun nextSequenceAdvancesWhenWallClockMovesForward() {
        val previous = InitialRequestOrdering.nextSequence(0L, 1_700_000_000_000L)
        val next = InitialRequestOrdering.nextSequence(previous, 1_700_000_000_001L)

        assertTrue(next > previous)
    }

    @Test
    fun persistedSequenceFromPreviousProcessRemainsOlderThanCurrentEpoch() {
        val persisted = InitialRequestOrdering.nextSequence(0L, 1_700_000_000_000L)
        val current = InitialRequestOrdering.nextSequence(0L, 1_700_000_000_001L)

        assertTrue(InitialRequestOrdering.isOlder(persisted, current))
    }

    @Test
    fun legacyZeroSequenceIsAlwaysOlderThanLiveRequest() {
        assertTrue(InitialRequestOrdering.isOlder(0L, 1_700_000_000_000_000_000L))
    }
}
