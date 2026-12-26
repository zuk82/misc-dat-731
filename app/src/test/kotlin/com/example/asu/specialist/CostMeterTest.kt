package com.example.asu.specialist

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors

class CostMeterTest {
    // Stage-F cost reconciliation on the public CostMeter (production shape of the tested fixture).

    // P05-11 equivalent: timeout does not replay; late reports settle the same attempt only.
    @Test fun lateReportAfterTimeoutNoReplay() {
        val m = CostMeter(estimate = 8, reserved = 10)
        m.start("A1")
        assertNull(m.actualOf("A1"))
        m.end("A1", "TIMEOUT")
        assertNull(m.actual())
        assertEquals("RECORDED", m.report("A1", 6))
        assertEquals(6L, m.actual())
        assertEquals("DUPLICATE", m.report("A1", 6))
        assertEquals("CONFLICT", m.report("A1", 7))
        assertEquals(6L, m.actual())
    }

    // P05-12a: a late report for attempt A1 must never settle against the active attempt A2,
    // and measured zero stays distinguishable from unknown.
    @Test fun attemptIsolationAcrossReplacement() {
        val a1 = CostMeter(null, 10)
        a1.start("A1"); a1.end("A1", "TIMEOUT")
        val m = CostMeter(estimate = 6, reserved = 10)
        m.start("A1"); m.end("A1", "TIMEOUT")
        m.start("A2")
        // A2 has no data yet: unknown, not zero.
        assertNull(m.actualOf("A2"))
        assertTrue(m.pending())
        assertEquals("REJECT", m.report("A3", 6))
        assertEquals("RECORDED", m.report("A1", 6))
        assertEquals("RECORDED", m.report("A2", 0))
        assertEquals(6L, m.actualOf("A1"))
        assertEquals(0L, m.actualOf("A2"))
        assertNull(m.actual())
        assertEquals("AMBIGUOUS", m.phase())
        assertFalse(m.pending())
        assertEquals(listOf("TIMEOUT\u00016", "STARTED\u00010", "TOTAL", "6"), m.snapshot())
    }

    @Test fun unknownVersusExplicitZero() {
        val m = CostMeter(null, 10)
        m.start("A1")
        assertFalse(m.snapshot().contains("TOTAL"))
        m.end("A1", "DONE")
        assertEquals("REJECT", m.report("A1", -1))
        assertEquals("RECORDED", m.report("A1", 0))
        assertEquals(0L, m.actual())
        assertEquals(listOf("DONE\u00010", "TOTAL", "0"), m.snapshot())
    }

    // Reservation is released when the broker provably denied before dispatch;
    // an arriving report for a refunded attempt cannot charge.
    @Test fun refundBlocksLateChargeAndRestart() {
        val m = CostMeter(null, 10)
        m.start("A1")
        assertTrue(m.refund("A1"))
        assertEquals("REJECT", m.report("A1", 5))
        assertNull(m.actualOf("A1"))
        assertFalse(m.refund("A1"))
        assertThrows(IllegalArgumentException::class.java) { m.start("A1") }
        assertTrue(m.snapshot().first().startsWith("REFUNDED"))
    }

    @Test fun concurrentSettlementSingleRecord() {
        val m = CostMeter(null, 10)
        m.start("A1")
        val pool = Executors.newFixedThreadPool(4)
        try {
            val results = (1..16).map { pool.submit<String> { m.report("A1", 7) } }.map { it.get() }
            assertEquals(1, results.count { it == "RECORDED" })
            assertEquals(15, results.count { it == "DUPLICATE" })
            assertEquals("CONFLICT", m.report("A1", 9))
            assertEquals(7L, m.actualOf("A1"))
        } finally { pool.shutdownNow() }
    }

    @Test fun aggregationSaturatesNoOverflow() {
        val m = CostMeter(null, 0)
        m.start("A1"); m.end("A1", "DONE"); m.report("A1", Long.MAX_VALUE / 2 + 1)
        m.start("A2"); m.end("A2", "DONE"); m.report("A2", Long.MAX_VALUE / 2 + 1)
        assertEquals("TOTAL", m.snapshot().takeLast(2).first())
        assertEquals(Long.MAX_VALUE, m.snapshot().last().toLong())
        assertTrue(m.snapshot().last().toLong() > 0)
    }

    @Test fun rejectBadInput() {
        val m = CostMeter(null, 10)
        assertEquals("REJECT", m.report("nope", 0))
        assertThrows(IllegalArgumentException::class.java) { m.start(" ") }
        assertThrows(IllegalArgumentException::class.java) { m.start("a\nb") }
        assertThrows(IllegalArgumentException::class.java) { CostMeter(-1, 10) }
        assertThrows(IllegalArgumentException::class.java) { CostMeter(null, -1) }
        m.start("A1")
        assertThrows(IllegalStateException::class.java) { m.end("missing", "DONE") }
        assertThrows(IllegalArgumentException::class.java) { m.end("A1", "DONE"); m.end("A1", "DONE") }
    }
}

class BudgetTest {
    private fun agent(id: String, cost: Long? = null, remote: Boolean = false) =
        Agent(id, "read", "ins", "m", if (remote) Location.REMOTE else Location.LOCAL,
            support = ModelSupport(estimateMicros = cost))

    @Test fun refundRestoresReservation() {
        val b = Budget(Limits(totalChars = 60, outputChars = 10))
        val a = agent("a")
        assertTrue(b.reserve(a, 12))     // 12 + 3 + 10 = 25
        assertTrue(b.reserve(a, 12))     // 50
        assertFalse(b.reserve(a, 12))    // 75 > 60
        b.refund(a, 12)
        assertTrue(b.reserve(a, 12))     // slot reclaimed
    }

    @Test fun microsAndNetworkGuards() {
        val b = Budget(Limits(totalChars = 1000, outputChars = 10, estimatedMicros = 10, networkCalls = 0))
        assertFalse(b.reserve(agent("r1", 5L, remote = true), 1))
        val l = agent("l1", 6L)
        assertTrue(b.reserve(l, 1))
        assertFalse(b.reserve(l, 1))
        assertFalse(b.reserve(agent("u", null), 1))
    }

    @Test fun reservationCeilingIsMonotonic() {
        val b = Budget(Limits(totalChars = 100, outputChars = 10, estimatedMicros = null, networkCalls = 1))
        val remote = agent("r2", 1000000000L, remote = true)
        assertTrue(b.reserve(remote, 10))
        assertFalse(b.reserve(remote, 10))   // network cap stays; overflow math never wraps
    }
}
