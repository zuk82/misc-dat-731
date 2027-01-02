package asu.sim

/** A synthetic draft for review. No attachment, send operation or external transport. */
class Draft internal constructor(val source: DocId, val recipient: String, val text: String) {
    val target = Target(Task.DRAFT_MESSAGE,"draft")
    init { require(recipient.isNotBlank() && text.isNotBlank()) }
}
class InvoicePlan private constructor(val pdf: Target, val draft: Draft) {
    val steps get() = listOf(Step("open",pdf),Step("draft",draft.target,setOf("open")))
    fun edit(recipient: String = draft.recipient, text: String = draft.text) =
        if (recipient == draft.recipient && text == draft.text) this
        else InvoicePlan(pdf,Draft(draft.source,recipient,text))
    companion object {
        fun from(selection: Selection, frame: Frame, recipient: String, chosen: DocId? = null): InvoicePlan? {
            if (!frame.canRead || recipient.isBlank()) return null
            val item = if (chosen != null) selection.pick(chosen)
                else selection.choices.singleOrNull()?.takeIf { selection.finding == Finding.READY }
            if (item == null || selection.finding !in setOf(Finding.READY,Finding.CHOOSE)) return null
            val row = frame.rows.filter { it.id === item.id }.distinct().singleOrNull() ?: return null
            if (row.copy(grantUntil=item.grantUntil) != item) return null
            val target = row.pdfTarget(frame.now) ?: return null
            return InvoicePlan(target,Draft(row.id,recipient,"Mohon bantu periksa invoice yang saya pilih. Terima kasih."))
        }
    }
}
class InvoiceRequest private constructor(val selection: Selection,val recipient: String) {
    fun prepare(frame: Frame, chosen: DocId? = null) = InvoicePlan.from(selection,frame,recipient,chosen)
    companion object {
        // The search clause goes through UCB-004. Unsupported combinations require clarification.
        private val pattern = Regex(
            """(.+?)\s+(?:buka|bukain|buka pdf) (?:lalu |terus |kemudian )?(?:siapin|siapkan|buat|buatin) (?:draf |draft )?pesan (?:buat dikirim ke|untuk dikirim ke|untuk|buat|ke) ([\p{L} ]+)"""
        )
        fun parse(text: String, frame: Frame, index: IntentIndex = IntentIndex()): InvoiceRequest? {
            val s = text.trim().lowercase().trimEnd('.','!','?').replace(Regex("[,\\s]+")," ")
            val m = pattern.matchEntire(s) ?: return null
            // In "bulan lalu, buka" the final lalu belongs to the date.
            val search = m.groupValues[1]
            val intent = index.parse(search)
                ?: index.parse(search.replace(Regex(" (?:lalu|terus|kemudian)$"),""))
                ?: return null
            if (intent.goal != Goal.FIND || intent.category != "invoice") return null
            val recipient = m.groupValues[2].trim()
            if (recipient.isBlank() || recipient.split(' ').any { it in setOf("kirim","hapus","lalu","terus","dan","atau","upload","send") }) return null
            return InvoiceRequest(index.select(intent,frame),recipient)
        }
    }
}
