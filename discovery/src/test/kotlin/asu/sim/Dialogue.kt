package asu.sim

/** One serial instance per conversation. No external side effects. */
class Frame(val now: Long, val since: Long, val rows: List<Download>,
            val apps: List<Reader>, val canRead: Boolean) {
    init { require(since in 0..now) }
}
enum class Cue { RESULTS, ASK_READER, UNCERTAIN, PICK, CLARIFY, NO_CONTEXT, EXPIRED, CANCELLED, MISSING, CONFLICT, ROUTE }
class Reply internal constructor(val cue: Cue, val choices: List<Download> = emptyList(),
                                 val doc: DocId? = null, val decision: Decision? = null) {
    val simulation get() = true
    val prompt get() = when (cue) {
        Cue.ASK_READER -> "Belum ada pembaca biasa yang tersimpan. Mau pakai aplikasi apa?"
        Cue.UNCERTAIN -> "Waktu unduh sebagian PDF belum jelas. PDF mana yang dimaksud?"
        Cue.ROUTE -> if (decision?.status == Status.PRIVACY_CHOICE) "Pakai pembaca PDF yang mana?" else null
        Cue.PICK -> "PDF yang mana yang mau dibuka?"
        Cue.CLARIFY -> "Maksudmu PDF yang mana? Sebut nama atau nomor di daftar."
        Cue.NO_CONTEXT, Cue.EXPIRED -> "PDF mana yang kamu maksud?"
        else -> null
    }
}
private fun clean(t: String) = t.lowercase().trim().trimEnd('.', '!', '?')
    .replace(Regex("[,\\s]+"), " ").trim()
    .replace(Regex("^(?:(?:brow?|tolong|please|coba|eh|sorry|maaf|maksudku|maksud saya) )+"), "")
    .replace(Regex("(?: (?:aja|saja|dong|ya|deh|brow?|please))+$"), "")

private val switchApp = Regex("(?:(?:buka |bukain )?(?:pakai|pake|gunakan|dengan|lewat|ganti(?: ke)?) (?:aplikasi|app|pembaca)(?: yang)? lain|(?:try|use) another app)")
private val reference = Regex("(?:(?:buka|bukain|pilih|open) )?(?:(?:yang|yg|the) )?(?:(?:nomor|no|number) )?(.+)")
private val numbers = listOf("pertama","kedua","ketiga","keempat","kelima","keenam","ketujuh","kedelapan","kesembilan","kesepuluh")
private val english = listOf("first","second","third","fourth","fifth")
private fun resolve(text: String, docs: List<Download>, pinned: Download?, now: Long): Download? {
    val correction = Regex("bukan (?:yang |yg )?(pertama|kedua|ketiga|[1-9]) (?:tapi |maksudku )?(?:yang |yg )?(pertama|kedua|ketiga|[1-9])").matchEntire(text)
    if (correction != null) {
        val rejected = resolve(correction.groupValues[1],docs,pinned,now) ?: return null
        return resolve(correction.groupValues[2],docs,pinned,now)?.takeUnless { it.id === rejected.id }
    }
    val key = reference.matchEntire(text)?.groupValues?.get(1) ?: return null
    if (key in setOf("satunya","satunya lagi","lainnya","other one"))
        return if (pinned == null) null else docs.singleOrNull { it.id !== pinned.id }
    if (key in setOf("itu","tadi","sama","itu lagi","sama lagi","it","same one"))
        return pinned ?: docs.singleOrNull()
    if (key in setOf("terakhir","paling bawah","last","last one")) return docs.lastOrNull()
    if (key in setOf("paling atas","atas")) return docs.firstOrNull()
    if (key in setOf("terbaru","paling baru")) {
        if (docs.any { it.at == null || it.at !in 0..now }) return null
        return docs.singleOrNull { it.at == docs.maxOfOrNull { d -> d.at!! } }
    }
    val digit = Regex("(?:ke[- ]?)?([0-9]+)").matchEntire(key)
    val ordinal = when {
        digit != null -> digit.groupValues[1].toIntOrNull() ?: return null
        key in numbers -> numbers.indexOf(key)+1
        key.removeSuffix(" one") in english -> english.indexOf(key.removeSuffix(" one"))+1
        else -> null
    }
    if (ordinal != null) return docs.getOrNull(ordinal-1)
    if (Regex("\\b(jangan|batal|bukan|hapus|kirim|edit|share|upload|lalu|dan|atau|delete|send|not)\\b").containsMatchIn(key)) return null
    fun words(s: String) = s.lowercase().removeSuffix(".pdf").replace(Regex("[_. -]+")," ").trim()
    val name = words(key)
    if (name.isEmpty()) return null
    val exact = docs.filter { words(it.name) == name }
    if (exact.isNotEmpty()) return exact.singleOrNull()
    if (!text.startsWith("yang ") && !text.startsWith("yg ")) return null
    return docs.singleOrNull { (" "+words(it.name)+" ").contains(" $name ") }
}

class Dialogue(private val base: Request, private val idleSeconds: Long, private val index: IntentIndex = IntentIndex()) {
    init { require(idleSeconds > 0) }
    private var searching = false
    private var docs = emptyList<Download>()
    private var pinned: Download? = null
    private var last = -1L
    private var proposed: Component? = null
    private var previous: Component? = null
    private var excluded: String? = null
    private var explicit = base.explicit
    private var plannedReader: Reader? = null
    private var ticket: Reply? = null
    private var active: PdfSession? = null
    private var pending = false
    private var inFlight: Attempt? = null

    private fun clear() {
        searching = false
        plannedReader = null
        docs = emptyList()
        pinned = null
        excluded = null
        previous = null
        proposed = null
        explicit = base.explicit
        inFlight = null
        active = null
        pending = false
        ticket = null
    }
    private fun expired(now: Long) = now < last || (last >= 0 && now-last >= idleSeconds)
    private fun readers(f: Frame) = f.apps.filter { it.id.pkg != excluded }
    private fun session(f: Frame) = PdfSession(pinned!!,base.copy(readable=f.canRead && base.readable, explicit=explicit))
    private fun route(f: Frame): Reply {
        val result = (if (pending) active!! else session(f)).evaluate(f.rows,f.now,readers(f))
        if (result.status == Status.PLANNED) {
            proposed = result.options.single()
            plannedReader = f.apps.first { it.id == proposed }
        }
        return Reply(Cue.ROUTE,doc=pinned!!.id,decision=result).also {
            if (result.status == Status.PLANNED || result.status == Status.PRIVACY_CHOICE) ticket = it
        }
    }
    fun turn(raw: String, f: Frame): Reply {
        val openChoice = ticket?.takeIf { it.decision?.status == Status.PRIVACY_CHOICE }
        val s = clean(raw)
        if (s in setOf("batal","batalkan","gak jadi","nggak jadi","ga jadi","lupakan","cancel","stop")) {
            clear()
            return Reply(Cue.CANCELLED)
        }
        val intent = index.parse(raw)
        val fresh = intent != null
        val usual = Regex("(?:(?:buka|bukain) )?(?:pakai|pake|gunakan|lewat) (?:aplikasi |app |pembaca )?(?:yang )?(?:biasa|biasanya)").matches(s)
        val alternate = switchApp.matches(s) || s in setOf("yang itu kurang enak coba cara lain","coba cara lain","cara lain","ganti pembaca")
        if (expired(f.now)) {
            clear()
            last = -1
            if (!fresh) return Reply(Cue.EXPIRED)
        }
        if (pending) return route(f)
        if (!fresh && index.unsafeAsReference(raw)) {
            ticket = null
            return Reply(Cue.CLARIFY,docs.toList())
        }
        if (!fresh && !usual && openChoice != null) {
            val options = openChoice.decision!!.options
            val token = reference.matchEntire(s)?.groupValues?.get(1)
            val i = token?.let { numbers.indexOf(it).takeIf { n -> n >= 0 } ?: it.toIntOrNull()?.minus(1) }
            val target = i?.let { options.getOrNull(it) }
            if (target != null) return chooseReader(openChoice,target,f)!!
            if (!s.startsWith("pdf ")) return openChoice
        }
        ticket = null
        if (fresh) {
            clear()
            val query = requireNotNull(intent)
            searching = query.goal == Goal.FIND
            val found = index.select(query,f)
            docs = found.choices.toList()
            last = f.now
            if (docs.isNotEmpty()) {
                val uncertain = query.period != Period.ALL && docs.any { it.at == null || it.at !in 0..f.now }
                if (uncertain) return Reply(Cue.UNCERTAIN,docs.toList())
                if (searching) {
                    pinned = docs.singleOrNull()
                    return Reply(Cue.RESULTS,docs.toList(),pinned?.id)
                }
            }
            when (found.finding) {
                Finding.CONFLICT -> return Reply(Cue.CONFLICT)
                Finding.CHOOSE -> return Reply(Cue.PICK,docs.toList())
                Finding.READY -> pinned = docs.single()
                else -> return Reply(Cue.MISSING)
            }
        } else {
            if (docs.isEmpty()) return Reply(Cue.NO_CONTEXT)
            if (usual) {
                if (pinned == null) return Reply(Cue.PICK,docs.toList())
                explicit = base.preferred ?: return Reply(Cue.ASK_READER)
                excluded = null
                searching = false
            } else if (alternate) {
                if (pinned == null) return Reply(Cue.PICK,docs.toList())
                val prior = proposed ?: previous ?: explicit
                    ?: return Reply(Cue.CLARIFY,docs.toList())
                searching = false
                excluded = prior.pkg
                explicit = null
            } else {
                val opening = Regex("^(?:buka|bukain|bukakan|open|tampilkan|lihat)(?: |$)").find(s)
                val ref = if (opening == null) s else s.removePrefix(opening.value).ifBlank { "itu" }
                val selected = resolve(ref.removePrefix("pdf ").removePrefix("file "),docs,pinned,f.now)
                    ?: return Reply(Cue.CLARIFY,docs.toList())
                if (opening != null) searching = false
                if (selected.id !== pinned?.id) {
                    previous = null
                    proposed = null
                    excluded = null
                    explicit = base.explicit
                }
                pinned = selected
            }
            last = f.now
            if (searching) return Reply(Cue.RESULTS,listOfNotNull(pinned),pinned?.id)
        }
        return route(f)
    }
    fun chooseReader(reply: Reply, id: Component, f: Frame): Reply? {
        if (reply !== ticket || reply.decision?.status != Status.PRIVACY_CHOICE ||
            id !in reply.decision.options || expired(f.now)) return null
        ticket = null
        explicit = id
        last = f.now
        return route(f)
    }
    fun simulateSend(reply: Reply, f: Frame): Attempt? {
        if (reply !== ticket || reply.decision?.status != Status.PLANNED || pending) return null
        ticket = null
        if (expired(f.now)) return null
        val current = session(f)
        val apps = readers(f)
        if (current.evaluate(f.rows,f.now,apps).options.singleOrNull() != reply.decision.options.single()) return null
        val replanned = apps.first { it.id == reply.decision.options.single() }
        if (plannedReader?.effect != replanned.effect || plannedReader?.proof != replanned.proof) return null
        val attempt = current.simulateSend(f.rows,f.now,apps) ?: return null
        previous = attempt.target
        inFlight = attempt
        active = current
        pending = true
        last = f.now
        return attempt
    }
    // Only for a trusted fixture that positively confirms no action took place.
    fun confirmNotDispatched(attempt: Attempt): Boolean {
        if (!pending || attempt !== inFlight) return false
        pending = false
        active = null
        inFlight = null
        return true
    }
    fun observe(attempt: Attempt, component: Component, visible: DocId?): Boolean {
        if (!pending || active?.observe(attempt,component,visible) != true) return false
        pending = false
        inFlight = null
        return true
    }
}
