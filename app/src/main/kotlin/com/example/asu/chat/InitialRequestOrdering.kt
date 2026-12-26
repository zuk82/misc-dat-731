package com.example.asu.chat

/**
 * Orders overlapping user requests, including checkpoints restored after an app restart.
 */
internal object InitialRequestOrdering {
    fun isOlder(candidateSequence: Long?, currentSequence: Long): Boolean =
        candidateSequence == null || candidateSequence <= 0L || candidateSequence < currentSequence

    /**
     * Reserve a millisecond-based epoch range and increment monotonically within that range.
     * Persisted sequence values remain comparable after the in-memory counter is recreated.
     */
    fun nextSequence(previousSequence: Long, nowMillis: Long): Long =
        maxOf(previousSequence + 1L, nowMillis * 1_000_000L)
}
