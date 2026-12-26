package com.example.asu.awareness

import java.util.UUID

internal enum class Change { FOREGROUND, DIALOG, NOTIFICATION, ACCESSIBILITY, INTERRUPTION }
internal data class Incoming(val seq: Long, val at: Long, val packageName: String,
    val change: Change, val privateText: String)
internal data class Notice(val kind: Kind, val at: Long, val seq: Long)
internal enum class Consumer { VERIFY, RECOVER, OTHER }

/** A single subscription for one host-authorized operation. No command or dispatch capability. */
internal class Projection(private val observations: Observations, private val binding: Binding,
                          private val audit: (Kind) -> Unit) {
    private var active: Lease? = null
    var transitions = 0
        private set

    @Synchronized fun connect(): Lease {
        check(binding.route == Route.ACC)
        return observations.bind(binding).also { active = it }
    }

    @Synchronized fun disconnect(lease: Lease) {
        if (active !== lease) return
        active = null
        observations.disconnect(binding.route, lease)
    }

    @Synchronized fun event(lease: Lease, value: Incoming): Boolean {
        if (active !== lease || value.packageName != binding.targetPackage) return false
        val kind = when (value.change) {
            Change.FOREGROUND, Change.ACCESSIBILITY -> Kind.WINDOW
            Change.DIALOG -> Kind.DIALOG
            Change.NOTIFICATION -> Kind.NOTICE
            Change.INTERRUPTION -> Kind.INTERRUPT
        }
        val signal = SignalMeta(binding,value.at,value.seq,kind,
            DResult(false,Effect.UNKNOWN,Outcome.UNKNOWN))
        if (!observations.accept(lease,signal)) return false
        transitions++
        if (kind == Kind.INTERRUPT) disconnect(lease)
        audit(kind)
        return true
    }

    @Synchronized fun read(lease: Lease, role: Consumer, sink: (Notice) -> Unit): State {
        if (active !== lease || role == Consumer.OTHER) return State.UNAVAILABLE
        return observations.read(lease,binding) { sink(Notice(it.kind,it.at,it.sequence)) }
    }
}

internal enum class Need(val key: String) { MUSIC("player"), ANSWER("style") }
internal data class ProviderKey(val name: String, val version: Long, val install: UUID) {
    fun scope(): UUID = UUID.nameUUIDFromBytes("$name/$version/$install".toByteArray())
}
internal data class Expected(val op: UUID, val provider: ProviderKey, val need: Need)
internal data class Receipt(val operation: Expected, val outcome: Outcome, val verified: Boolean,
    val draft: Boolean = false, val timeout: Boolean = false, val privatePayload: String = "")

/** Host receives the D verdict separately from raw content. Only closed vocabulary can enter experience. */
internal fun remember(session: AdaptiveMemory.Session, expected: Expected, receipt: Receipt,
                      elapsedMs: Long): Boolean {
    // Legacy untrusted entry point: no authority token.
    return false
}

/** Host grants exactly one purpose. The specialist never receives a session, a view or raw history. */
internal class ScopedPreference(private val need: Need, private val session: AdaptiveMemory.Session,
                                private val issued: EntryPoint.Ticket, private val scopeGate:ScopeGate, private val pin:ScopeGate.Pin, private val scope:AccessScope) : AutoCloseable {
    private val view = session.view(Purpose.RESOLVE,setOf(need.key))
    @Synchronized override fun close() = view.close()

    @Synchronized fun deliver(gate: ContextGate, ticket: EntryPoint.Ticket, requested: Need, sink: (String) -> Unit): Boolean {
        if (!gate.owns(scope.owner, ticket) || !scope.storageAllowed || scope.owner.profile != session.profile || need != requested || scope.need != need || issued !== ticket) return false
        var sent = false
        val valid = scopeGate.use(pin,scope) { gate.use(ticket, Stage.SPECIALIST) inner@{ input ->
            val choice = view.find(input.effective).singleOrNull() ?: return@inner
            if (choice.key == need.key) {
                sent = session.deliver(choice) { sink(choice.value) }
            }
        }
        }
        return valid && sent
    }
}
