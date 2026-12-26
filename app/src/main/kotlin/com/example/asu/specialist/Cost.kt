package com.example.asu.specialist

/**
 * F-owned cost accounting for one trusted operation. One instance per operation; every dispatch
 * attempt is tracked separately so a late provider report for a previous attempt can never settle
 * against the active attempt. Values are micro-units owned by the provider adapter.
 *
 * Invariants:
 *  - null means "not yet known", 0 means "measured zero"; they are never conflated.
 *  - A report that arrives after a timeout is recorded for the same attempt, never triggers a replay.
 *  - A settled attempt cannot change value; equal repeats are DUPLICATE, different values CONFLICT.
 *  - Reports for unknown or refunded attempts are REJECTed.
 *  - Aggregation saturates instead of overflowing.
 */
class CostMeter(val estimate: Long?, val reserved: Long) {
    init {
        require(estimate == null || estimate >= 0)
        require(reserved >= 0)
    }

    enum class AttemptPhase { RESERVED, STARTED, TIMEOUT, CANCELLED, DONE, REFUNDED }

    private class Slot(var phase: AttemptPhase = AttemptPhase.RESERVED, var actual: Long? = null)
    private val attempts = LinkedHashMap<String, Slot>()

    private fun AttemptPhase.recordable() = this != AttemptPhase.REFUNDED

    /** Open exactly one attempt identity per dispatch; the primary owns the attempt numbering. */
    @Synchronized
    fun start(id: String) {
        require(id.isNotBlank() && id.noneControls() && !attempts.containsKey(id))
        attempts[id] = Slot(AttemptPhase.STARTED, null)
    }

    /** Close an attempt with its terminal dispatch state. Reports for the attempt may still arrive later. */
    @Synchronized
    fun end(id: String, state: String) {
        val s = attempts[id] ?: error("no attempt $id")
        require(s.phase == AttemptPhase.STARTED)
        s.phase = when (state) {
            "TIMEOUT", "CANCELLED", "DONE" -> AttemptPhase.valueOf(state)
            else -> error("state")
        }
    }

    /** Record the provider's actual charge. Returns REJECT / DUPLICATE / CONFLICT / RECORDED. */
    @Synchronized
    fun report(id: String, cost: Long): String {
        if (id !in attempts || !attempts.getValue(id).phase.recordable() || cost < 0) return "REJECT"
        val s = attempts.getValue(id)
        s.actual?.let { return if (it == cost) "DUPLICATE" else "CONFLICT" }
        s.actual = cost
        return "RECORDED"
    }

    /** Broker denied before dispatch: the reservation is released, later reports no longer apply. */
    @Synchronized
    fun refund(id: String): Boolean {
        val s = attempts[id] ?: return false
        if (s.phase != AttemptPhase.STARTED || s.actual != null) return false
        s.phase = AttemptPhase.REFUNDED
        return true
    }

    @Synchronized
    fun actualOf(id: String): Long? = attempts[id]?.actual

    /** Single-attempt convenience retained from the tested fixture: null when ambiguous. */
    @Synchronized
    fun actual(): Long? = attempts.values.map { it.actual }.singleOrNull()

    @Synchronized
    fun phase(): String = attempts.values.singleOrNull()?.phase?.name ?: "AMBIGUOUS"

    /** True when any opened attempt still has an unknown actual. */
    @Synchronized
    fun pending(): Boolean = attempts.values.any { it.phase.recordable() && it.actual == null }

    /**
     * Masked snapshot for the presentation layer: per-attempt phase and value, without provider
     * names or prompts. total is null while any active attempt is unknown ("not yet" ≠ "free").
     */
    @Synchronized
    fun snapshot(): List<String> {
        var total = 0L
        for ((_, s) in attempts) {
            if (s.phase == AttemptPhase.REFUNDED) continue
            val v = s.actual ?: return attempts.map { (_, x) -> encode(x) }
            total = if (total > Long.MAX_VALUE - v) Long.MAX_VALUE else total + v
        }
        return attempts.map { (_, x) -> encode(x) } + listOf("TOTAL", total.toString())
    }

    private fun encode(s: Slot) = s.phase.name + "\u0001" + (s.actual?.toString() ?: "null")
}


private fun String.noneControls() = none { it.isISOControl() }
