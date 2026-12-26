package com.example.asu.awareness

import com.example.asu.chat.ChatHistoryContextBuilder
import com.example.asu.memory.MessageEntity
import com.example.asu.policy.Redactor
import java.util.UUID

internal data class Owner(val profile: Profile, val session: UUID)
internal enum class Stage { ROUTER, PLANNER, SPECIALIST, PUBLICATION, STORAGE }
internal data class Input(val effective: String, val history: String)
internal sealed interface EntryPoint {
    class Local(val answer: String) : EntryPoint
    object ReservedForF : EntryPoint
    object Clarify : EntryPoint
    class Ticket : EntryPoint
}

/** One host instance per active conversation. Only synchronous, non-retaining sinks under lock. */
internal class ContextGate(private val memory: (Profile) -> AdaptiveMemory, private val now: () -> Long) {
    private val turns = RecentTurns(now)
    private var owner: Owner? = null
    private var consent = false
    private var active: EntryPoint.Ticket? = null
    private var generation = 0L
    private var input = Input("", "")
    private var current = ""
    private var expires = 0L
    private var published = false

    private fun discard() {
        active = null
        input = Input("", "")
        current = ""
        published = false
    }

    @Synchronized fun bind(next: Owner, historyAllowed: Boolean) {
        clear()
        owner = next
        consent = historyAllowed
    }

    @Synchronized fun clear() {
        discard()
        turns.clear()
    }

    @Synchronized fun start(who: Owner, raw: String, typed: Boolean,
                            needsPrior: Boolean, standalone: Boolean = false): EntryPoint {
        if (who != owner || raw.isBlank()) return EntryPoint.Clarify
        discard()
        val command = raw.trimStart().takeWhile { !it.isWhitespace() }.lowercase()
        if (command.startsWith("/memori")) {
            clear()
            return EntryPoint.Local(LocalMemory(memory(who.profile)).command(raw, typed))
        }
        if (command.startsWith("/cek-teks")) return EntryPoint.ReservedForF
        if (standalone) turns.clear()
        generation = turns.ticket()
        val pairs = if (consent && !standalone) turns.pairs(generation) else emptyList()
        val messages = mutableListOf<MessageEntity>()
        fun add(role: String, text: String) {
            messages += MessageEntity(role = role, content = text, timestamp = messages.size.toLong())
        }
        for (pair in pairs) {
            add("user", pair.user)
            add("ai", pair.assistant)
        }
        current = Redactor.redactLarge(raw)
        add("user", current)
        val resolved = ChatHistoryContextBuilder.resolveFollowUp(messages, current)
        if (needsPrior && resolved == current) {
            discard()
            return EntryPoint.Clarify
        }
        input = Input(resolved, ChatHistoryContextBuilder.build(messages, current).take(3200))
        expires = (pairs.firstOrNull()?.at ?: now()) + 300_000
        return EntryPoint.Ticket().also { active = it }
    }

    @Synchronized fun owns(who: Owner, ticket: EntryPoint.Ticket): Boolean =
        who == owner && valid(ticket) && !published

    private fun valid(ticket: EntryPoint.Ticket): Boolean =
        active === ticket && turns.ticket() == generation && expires - now() in 1L..300_000L

    @Synchronized fun use(ticket: EntryPoint.Ticket, stage: Stage, sink: (Input) -> Unit): Boolean {
        if (!valid(ticket) || published || stage == Stage.STORAGE) return false
        sink(input)
        if (!valid(ticket)) return false
        if (stage == Stage.PUBLICATION) published = true
        return true
    }

    // Only opted-in, non-private completed local or online text is eligible.
    @Synchronized fun complete(ticket: EntryPoint.Ticket, reply: String, reusable: Boolean): Boolean {
        if (!valid(ticket) || !published) return false
        val keep = consent && reusable && reply.isNotBlank()
        if (keep) turns.record(current, reply, generation) else turns.clear()
        discard()
        return keep
    }

    @Synchronized fun eligibleFact(factOwner: Profile?, expected: Profile, permitted: Boolean): Boolean =
        permitted && factOwner == expected && owner?.profile == expected
}

internal fun preferred(explicit: String?, saved: String): String = explicit ?: saved
