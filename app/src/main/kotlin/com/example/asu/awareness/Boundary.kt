package com.example.asu.awareness
import java.util.UUID

// The operation ID is allocated here before dispatch. Never register a caller's old ID.
internal class Operation(
    val binding: Binding,
    val pin: ScopeGate.Pin,
    val started: Long,
    val id: UUID = UUID.randomUUID()
)

// Only D's adapter may eventually create a result. No public/internal issuer, data-class
// copy, user-supplied verifier, or Boolean receipt can authorize an experience.
internal class ActionResult private constructor(
    val operation: Operation,
    val outcome: Outcome,
    val elapsedMs: Long,
    private val evidenceAt: Long,
    private val expiresAt: Long,
    val retentionMs: Long
) {
    // No default payload retention policy. D must bind the configured duration.
    fun current(now: Long): Boolean = evidenceAt >= operation.started && now >= evidenceAt &&
        now < expiresAt && now - operation.started in 0L until 60_000_000_000L &&
        retentionMs in 1L..31_536_000_000L

    /**
     * Remaining decision validity as supplied by D's attestation. This is not
     * an E-selected retention duration; it bounds only the minimal replay tombstone.
     */
    fun replayTtlMillis(now: Long): Long? {
        if (!current(now)) return null
        val remainingNanos = expiresAt - now
        if (remainingNanos <= 0L) return null
        return (remainingNanos / 1_000_000L).coerceAtLeast(1L)
    }
}

internal enum class Admission { REJECTED, STORED, UNKNOWN }

internal data class AccessScope(val owner:Owner,val provider:ProviderKey,val need:Need,val permission:Long,val storageAllowed:Boolean=false)
internal class ScopeGate(private val invalidate:()->Unit) {
    private var current:AccessScope? = null
    private var generation = 0L
    internal class Pin(val scope:AccessScope,val generation:Long)
    private var activePin:Pin?=null
    @Synchronized fun bind(scope:AccessScope?) { current=scope; generation++; activePin=null; invalidate() }
    @Synchronized fun pin():Pin? = current?.let { activePin ?: Pin(it,generation).also { p -> activePin=p } }
    @Synchronized fun use(pin:Pin, requested:AccessScope, sink:()->Unit):Boolean {
        if (pin !== activePin || current != requested || pin.scope != requested || pin.generation != generation) return false
        sink(); return pin === activePin
    }
    // Only closed vocabulary, no raw memory, identity or notification text.
    @Synchronized fun ui(pin:Pin, requested:AccessScope, state:State, sink:(String)->Unit):Boolean =
        use(pin,requested) { sink(state.name) }
}

// Sinks must be synchronous, non-retaining, and must not re-enter storage.
internal class ScopedRead(
    private val gate: ScopeGate, private val pin: ScopeGate.Pin,
    private val scope: AccessScope, private val session: AdaptiveMemory.Session
) : AutoCloseable {
    private val preferences = session.view(Purpose.RESOLVE, setOf(scope.need.key))
    private val plans = session.view(Purpose.PLAN, setOf(scope.need.key), scope.provider.scope())

    @Synchronized fun find(query: String, sink: (String) -> Unit): Boolean {
        var sent = false
        gate.use(pin, scope) {
            if (session.profile != scope.owner.profile || !scope.storageAllowed) return@use
            preferences.find(query).singleOrNull()?.let { choice ->
                sent = session.deliver(choice) { sink(choice.value) }
            }
        }
        return sent
    }

    @Synchronized fun rank(sink: (List<Recommendation>) -> Unit): Boolean {
        var sent = false
        gate.use(pin, scope) {
            if (session.profile != scope.owner.profile || !scope.storageAllowed) return@use
            val result = plans.rank(scope.provider.name, scope.provider.scope(), scope.need.key)
            sent = session.deliver { sink(result) }
        }
        return sent
    }

    @Synchronized override fun close() { preferences.close(); plans.close() }
}
