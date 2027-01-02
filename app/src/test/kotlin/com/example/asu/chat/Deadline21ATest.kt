package com.example.asu.chat

import org.junit.Test

class Deadline21ATest {
    @Test fun invalidNeverReopens() {
        for (bad in listOf(-1L, Long.MIN_VALUE, Long.MAX_VALUE, 2L)) {
            var now = 3L
            val h = SearchHandoff(clock = { now }) { true }
            check(h.invalidated() == SearchHandoff.Outcome.CONFLICT)
            now = bad
            check(!h.current())
            now = 4L
            check(!h.current())
        }
        val unavailable = SearchHandoff(clock = { error("no clock") }) { true }
        check(unavailable.invalidated() == SearchHandoff.Outcome.STOP && !unavailable.current())
    }

    @Test fun firstConflictAndDelayedScheduler() {
        for (ms in listOf(1499L,1500L,1501L,1650L)) {
            var now = 20_000_000_000L
            val h = SearchHandoff(clock = { now }) { true }
            val start = now
            check(h.invalidated() == SearchHandoff.Outcome.CONFLICT)
            now += 800_000_000L
            check(h.invalidated() == SearchHandoff.Outcome.CONFLICT)
            now = start + ms * 1_000_000
            check(h.current() == (ms < 1500))
        }
    }
}
