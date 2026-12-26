package com.example.asu.policy

/** Serialize local revocation commits with the right to issue one explicit Intent.
 * Policy, discovery and binder calls must stay outside this monitor. */
internal object OpenClaim {
    private var revision = 0L
    @Synchronized fun snapshot() = revision
    @Synchronized fun <T> change(write: () -> T): T {
        revision++
        return try { write() } finally { revision++ }
    }
    /** Compatibility overload for callers with no installation identity to revalidate. */
    fun acquire(expected: Long, consume: () -> Boolean): Boolean =
        acquire(expected, { true }, consume)
    /**
     * Claim the right to issue one Intent. Identity validation happens before the final
     * revision check and approval consumption so a replacement cannot reuse a stale grant.
     * Validation stays outside the monitor; the final revision recheck closes revocation races.
     */
    fun acquire(expected: Long, validate: () -> Boolean, consume: () -> Boolean): Boolean {
        synchronized(this) { if (revision != expected) return false }
        if (!validate()) return false
        return synchronized(this) {
            if (revision != expected || !consume()) false
            else {
                revision++
                true
            }
        }
    }
}
