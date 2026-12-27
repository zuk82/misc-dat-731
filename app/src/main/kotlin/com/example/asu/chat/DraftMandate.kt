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
    companion object {
        private val editOnly = Regex("""(?i)(?:tolong )?(?:batal(?:kan)? (?:bagian )?pengiriman|jangan kirim(?: dulu)?)[, ]+(?:tapi |dan )?(?:lanjutkan|teruskan|edit|perbaiki) (?:penyusunan )?draf(?:nya)?(?: dan ringkas (?:pekerjaan yang tersisa|sisanya))?[.!]?""")
        fun localEdit(input: String) = input.length <= 160 && editOnly.matches(input.trim())
    }
    private var last: DraftMandate? = null
    private var whenMs = 0L
    private var session: com.example.asu.ExecutionControl.Ticket? = null
    fun remember(value: DraftMandate, now: Long, ticket: com.example.asu.ExecutionControl.Ticket? = null) {
        session = ticket
        last = value
        whenMs = now
    }
    fun get(now: Long, ticket: com.example.asu.ExecutionControl.Ticket? = null): DraftMandate? {
        if (ticket != session || now - whenMs !in 0L..120_000L) clear()
        return last
    }
    fun replace(expected: DraftMandate, edit: DraftMandate) {
        check(last === expected && edit.selected == null && expected.pkg == edit.pkg)
        last = edit
    }
    fun clear() { last = null; session = null }
}
