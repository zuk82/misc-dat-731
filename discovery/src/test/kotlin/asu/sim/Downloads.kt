package asu.sim

// The synthetic provider issues a new identity for every new document revision.
data class Download(val id: DocId, val name: String, val at: Long?,
                    val mime: String = "application/pdf", val complete: Boolean = true,
                    val grantUntil: Long = Long.MAX_VALUE) {
    override fun toString() = "Download(redacted)"
}
enum class Query { RECENT, LATEST }
fun parsePdf(text: String): Query? {
    val s = text.trim().lowercase().replace(Regex("[,!? .\\s]+"), " ").trim()
    if (s.matches(Regex("(?:please )?open (?:the )?(?:latest|last downloaded) pdf"))) return Query.LATEST
    val body = s.replaceFirst(Regex("^(?:bro(?:w)? |tolong |please )*(?:bukain|buka|bukakan|open) (?:file |the )?pdf "), "")
    if (body == s) return null
    return when {
        body.matches(Regex("(?:yang )?(?:tadi|baru saja|barusan) (?:aku |saya |gue |ku)?(?:download|unduh|diunduh)")) -> Query.RECENT
        body.matches(Regex("(?:yang )?(?:terakhir|terbaru)(?: (?:yang )?(?:aku |saya |gue |ku)?(?:download|unduh|diunduh))?")) -> Query.LATEST
        else -> null
    }
}

enum class Finding { UNSUPPORTED, MISSING, CONFLICT, CHOOSE, READY }
data class Selection(val finding: Finding, val choices: List<Download> = emptyList()) {
    val simulation get() = true
    val question get() = if (finding == Finding.CHOOSE) "PDF yang mana yang mau dibuka?" else null
    fun pick(id: DocId): Download? = choices.singleOrNull { it.id === id }
}

// All timestamps are epoch seconds. The caller supplies the conversation's recent window.
fun findPdf(text: String, downloads: List<Download>, since: Long, now: Long): Selection {
    val query = parsePdf(text) ?: return Selection(Finding.UNSUPPORTED)
    require(since in 0..now)
    val records = downloads.distinct()
    val pdf = records.filter { it.complete && it.mime.equals("application/pdf", true) }
    val ids = pdf.map { it.id }.toSet()
    if (records.filter { it.id in ids }.groupBy { it.id }.any { it.value.size > 1 })
        return Selection(Finding.CONFLICT)
    val unknown = pdf.filter { it.at == null || it.at !in 0..now }
    val known = (pdf - unknown.toSet()).sortedByDescending { it.at }
    val candidates = when (query) {
        Query.RECENT -> known.filter { it.at!! >= since }
        Query.LATEST -> known.takeWhile { it.at == known.first().at }
    } + unknown
    return when {
        candidates.isEmpty() -> Selection(Finding.MISSING)
        candidates.size > 1 || unknown.isNotEmpty() -> Selection(Finding.CHOOSE, candidates)
        else -> Selection(Finding.READY, candidates)
    }
}

// Serial, in-memory only. Recheck the pinned revision before simulating a send.
class PdfSession(private val chosen: Download, private val request: Request) {
    private val broker = Simulation(request.copy(selected = true, readable = false))
    private var sent = false
    private fun validate(rows: List<Download>, now: Long): Status? {
        require(now >= 0)
        val matches = rows.filter { it.id === chosen.id }.distinct()
        if (matches.isEmpty()) return Status.SELECT_DOCUMENT
        val row = matches.singleOrNull() ?: return Status.CONFLICT
        if (!row.complete || !row.mime.equals("application/pdf",true) ||
            row.copy(grantUntil=chosen.grantUntil) != chosen) return Status.CONFLICT
        if (!request.readable || now >= row.grantUntil) return Status.NEED_READ
        return null
    }
    fun evaluate(rows: List<Download>, now: Long, apps: List<Reader>): Decision {
        if (!sent) validate(rows,now)?.let { return Decision(it) }
        return broker.evaluate(apps, true)
    }
    fun simulateSend(rows: List<Download>, now: Long, apps: List<Reader>): Attempt? {
        if (sent || validate(rows,now) != null) return null
        return broker.simulateSend(apps,true)?.also { sent = true }
    }
    fun observe(receipt: Attempt, component: Component, visibleDocument: DocId?): Boolean =
        visibleDocument === chosen.id && broker.observe(receipt, component, true)
}

fun Selection.start(request: Request, answer: DocId? = null): PdfSession? {
    val doc = when {
        answer != null -> pick(answer)
        finding == Finding.READY -> choices.singleOrNull()
        else -> null
    }
    return doc?.let { PdfSession(it, request) }
}
