package com.example.asu.awareness

import java.util.UUID

internal enum class Route { AF, API_F, API_X, INT, URI, MCP, ACC, WEB }
internal enum class State { FRESH, STALE, UNAVAILABLE }
internal enum class Kind { CATALOG, READING, WINDOW, DIALOG, INTERRUPT, NOTICE, RECEIPT }
internal enum class Effect { NONE, POSSIBLE, UNKNOWN }

// Host-minted opaque IDs, not free-form tool strings. D owns the final verdict.
internal data class Binding(val owner: Owner, val route: Route, val source: UUID, val version: Long,
    val permission: Long, val task: UUID, val step: UUID, val attempt: UUID,
    val goal: UUID, val targetPackage: String)
internal data class DResult(val accepted: Boolean, val effect: Effect, val outcome: Outcome)
internal data class SignalMeta(val binding: Binding, val at: Long, val sequence: Long, val kind: Kind,
                               val result: DResult)
internal class Lease
internal class Observations(private val clock: () -> Long) {
    private data class Slot(val key: Binding, val lease: Lease, val since: Long,
                            var latest: SignalMeta? = null)
    private val slots = mutableMapOf<Route, Slot>()
    private var active: Owner? = null

    @Synchronized fun switch(owner: Owner) {
        slots.clear()
        active = owner
    }

    // Only the account controller installs grants. Rebinding drops all old evidence for this route.
    @Synchronized fun bind(key: Binding): Lease {
        require(key.owner == active && key.targetPackage.matches(Regex("[a-zA-Z0-9_.]{1,160}")))
        val slot = Slot(key, Lease(), clock())
        slots[key.route] = slot
        return slot.lease
    }

    @Synchronized fun disconnect(route: Route, lease: Lease) {
        if (slots[route]?.lease === lease) slots.remove(route)
    }

    // No slot for arguments, URLs, credentials, tool content or screen text.
    @Synchronized fun accept(lease: Lease, meta: SignalMeta): Boolean {
        val slot = slots[meta.binding.route] ?: return false
        val last = slot.latest
        if (slot.lease !== lease || meta.binding != slot.key || meta.at < slot.since ||
            clock() - meta.at !in 0L until 5000L || meta.sequence < 0 ||
            last != null && (meta.sequence <= last.sequence || meta.at < last.at)) return false
        slot.latest = meta
        return true
    }

    @Synchronized fun read(lease: Lease, key: Binding, sink: (SignalMeta) -> Unit): State {
        val slot = slots[key.route] ?: return State.UNAVAILABLE
        if (slot.lease !== lease || slot.key != key) return State.UNAVAILABLE
        val event = slot.latest ?: return State.UNAVAILABLE
        if (clock() - event.at !in 0L until 5000L) return State.STALE
        sink(event)
        return State.FRESH
    }

    @Synchronized fun size() = slots.values.count { it.latest != null }

    fun sample(engine: SituationEngine, lease: Lease, key: Binding, sequence: Long): Boolean {
        require(key.route == Route.API_F)
        val name = key.source.toString()
        val sample = engine.collect(setOf(Topic.BATTERY)) {
            synchronized(this) {
                if (slots[key.route]?.lease === lease) setOf(name) else emptySet()
            }
        }.known[Topic.BATTERY] ?: return false
        if (sample.reading.ttl < 5000 || sample.source != name) return false
        return accept(lease, SignalMeta(key, sample.reading.at, sequence, Kind.READING,
            DResult(true, Effect.NONE, Outcome.UNKNOWN)))
    }
}
