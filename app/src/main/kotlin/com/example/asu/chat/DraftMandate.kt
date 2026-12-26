package com.example.asu.chat

import com.example.asu.llm.WhatsAppDraft
import com.example.asu.identity.RecipientAddress

internal enum class Origin { EXPLICIT, CONTACT, PICKER, MANUAL, RECENT }
internal class ContactRow(val contactId: String, val name: String, val number: String)
internal class Destination(val name: String, val digits: String, val origin: Origin)

/** Ephemeral identity. Object identity is the mandate token. An edit never changes the destination. */
internal class DraftMandate(initial: WhatsAppDraft, val pkg: String) {
    var draft = initial
        private set
    var selected: Destination? = null
        private set
    private var closed = false

    fun candidates(rows: List<ContactRow>, picked: Boolean): List<Destination> {
        if (closed) return emptyList()
        val seen = mutableSetOf<Pair<String, String>>()
        return rows.mapNotNull { row ->
            if (!picked && !row.name.trim().equals(draft.recipient, true)) return@mapNotNull null
            val digits = RecipientAddress.phone(row.number) ?: return@mapNotNull null
            if (!seen.add(row.contactId to digits)) return@mapNotNull null
            Destination(row.name, digits, if (picked) Origin.PICKER else Origin.CONTACT)
        }
    }

    fun select(choice: Destination): Boolean {
        val explicit = RecipientAddress.phone(draft.recipient)
        if (closed || choice.digits != RecipientAddress.phone(choice.digits) ||
            (explicit != null && explicit != choice.digits)) return false
        selected = choice
        return true
    }

    fun edit(body: String) {
        if (!closed) draft = draft.edit(body)
    }

    fun cancel() {
        closed = true
        selected = null
    }

    fun open(reviewed: Destination, body: String, target: String, launcher: WhatsAppDraft.Launcher): Boolean {
        if (closed || reviewed !== selected || target != pkg || body.isBlank() || body != draft.payload) return false
        closed = true
        return draft.openReviewed(pkg, reviewed.digits, launcher)
    }
}

/** Only an explicit reference can reuse the last reviewed destination. Never authorizes sending. */
internal class RecentDraft {
    private var last: DraftMandate? = null
    private var whenMs = 0L
    fun remember(value: DraftMandate, now: Long) {
        last = value
        whenMs = now
    }
    fun get(now: Long): DraftMandate? {
        if (now - whenMs !in 0L..120_000L) clear()
        return last
    }
    fun clear() { last = null }
}
