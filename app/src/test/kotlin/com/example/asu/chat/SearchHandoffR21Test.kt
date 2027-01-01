package com.example.asu.chat

import com.example.asu.core.SearchPublication
import kotlinx.coroutines.runBlocking
import org.junit.Test

class SearchHandoffR21Test {
    @Test fun nanosecondBoundaryAndSharedDeadline() {
        for (delta in listOf(-1L,1_499_999_999L,1_500_000_000L,1_500_000_001L)) {
            var now = 2_000_000_000L
            val handoff = SearchHandoff(clock = { now }) { true }
            check(handoff.invalidated() == SearchHandoff.Outcome.CONFLICT)
            now += delta
            val eligible = delta == 1_499_999_999L
            check(handoff.current() == eligible)
            if (eligible) {
                handoff.invalidated()
                now++
                check(!handoff.current())
            }
        }
    }

    @Test fun disjointPriorityCannotExhaustTheOffer() = runBlocking {
        repeat(3) {
            val handoff = SearchHandoff(sources = setOf("A","A0")) { true }
            var attempts = 0
            val accepted = handoff.send { unchanged ->
                attempts++
                SearchPublication.priorityWrite("B") {}
                SearchPublication.priorityWrite("C") {}
                if (unchanged()) SearchHandoff.Outcome.ACCEPTED else handoff.invalidated()
            }
            check(accepted && attempts == 1)
        }
    }

    @Test fun noThirdAttemptForPriorStageOrUnclassifiedSql() = runBlocking {
        repeat(3) {
            val handoff = SearchHandoff(sources = setOf("A","A0")) { true }
            var attempts = 0
            check(!handoff.send { unchanged ->
                if (++attempts == 1) SearchPublication.priorityWrite("A0") {}
                else SearchPublication.plannerWrite {}
                check(!unchanged())
                handoff.invalidated()
            })
            check(attempts == 2)
        }
    }
}
