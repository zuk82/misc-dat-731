package com.example.asu.llm

import com.example.asu.llm.GoalFrame.Op
import com.example.asu.policy.QuotedContent

/** One user's instruction. Slots are data, never provider-issued execution grants. */
internal data class GoalFrame(
    val objective: String,
    val payload: PayloadScope,
    val providers: Set<String>,
    val tasks: List<Task>,
    val planOnly: Boolean,
    val spans: List<IntRange>,
    val turn: Turn = Turn()
) {
    // Copies used to narrow authority share the same single-use effect claims.
    class Turn {
        val id by lazy { java.util.UUID.randomUUID().toString() }
        // Shared by narrowed frames, provider wrappers, and repeated cold collections.
        val attempts = ProviderBudget()
        private val claimed = mutableSetOf<Int>()
        private val outstanding = mutableSetOf<String>()
        @Synchronized fun claim(node: Int, resource: String): Boolean {
            if (resource in outstanding || !claimed.add(node)) return false
            // Cancellation or an exception after admission must leave the resource fenced.
            outstanding += resource
            return true
        }
        @Synchronized fun settled(resource: String) { outstanding.remove(resource) }
    }
    val schema = 2
    enum class Op(val completion: String) {
        START("batas waktu tercatat"), EXTEND("batas waktu bertambah"), STOP("timer tidak aktif"),
        READ("sisa waktu terbaca"), NOTE("draf tampil di Chat"), OPEN("aplikasi tujuan terverifikasi"),
        ALARM("waktu alarm terbaca"), TORCH("status senter terbaca"), VOLUME("volume terbaca"),
        ONLINE("izin daring"), WIFI("setelan Wi-Fi terlihat"), SEND("pengiriman terverifikasi"), REPLACE("durasi direvisi"),
        SHELL_STATUS("status pekerjaan Termux terbaca"), WORK("pekerjaan profil diperiksa"), CALC("hasil lokal"), POWER("persentase teramati"), STORAGE("ruang tersedia terbaca"), MEDIA_LEVEL("tingkat media terbaca"), SYSTEM_TIMER("timer Android teramati"),
        REMIND("jadwal tercatat"), AT("jadwal kalender tercatat"), RESCHEDULE("jadwal berubah"),
        CHECK_SCHEDULE("jadwal terbaca"), CANCEL_REMINDER("jadwal dibatalkan"), CHOICE("objek dipilih"),
        WEB("tautan pencarian terverifikasi"), DEPENDENT("sumber angka terverifikasi"), OTHER("tujuan diperjelas")
    }
    data class Task(
        val op: Op, val value: String = "", val qualifier: String = "",
        val denied: Boolean = false, val condition: String = "", val exception: Boolean = false,
        val dependency: Int? = null, val recipient: String = "", val reference: String = "", val missing: String = "",
        val after: Int? = null
    ) {
        fun conflicts(other: Task): Boolean {
            if (!other.denied) return false
            // A prohibition applies to the object even when a different Android
            // adapter, unit or implicit channel is selected for the positive step.
            if (other.op == Op.OPEN) {
                if (op in setOf(Op.ALARM,Op.SYSTEM_TIMER) &&
                    other.value.lowercase() in setOf("jam","clock","alarm","timer")) return true
                if (op == Op.WIFI && other.value.lowercase() in setOf("setelan","pengaturan","settings")) return true
            }
            if (op == Op.CANCEL_REMINDER && qualifier == "persistent" && other.op == Op.STOP) return true
            val timer = op == Op.SYSTEM_TIMER || op == Op.REMIND && qualifier == "persistent"
            val same = op == other.op || timer && other.op == Op.START
            if (!same || other.value.isNotBlank() && !value.equals(other.value,true)) return false
            if (op == Op.WORK && qualifier.isBlank()) return true
            return other.qualifier.isBlank() || qualifier == other.qualifier ||
                timer && other.qualifier == "minutes" || op == Op.VOLUME && other.qualifier == "default"
        }
    }

    /** History may fill a slot. It cannot expand the original data boundary. */
    // A narrower prompt still belongs to this request. Re-parsing alone
    // would allocate a fresh provider budget and independent effect claims.
    fun projectRequest(prompt: String) = parse(prompt).restrictedBy(this).copy(turn = turn)

    fun restrictedBy(original: GoalFrame) = copy(providers=providers intersect original.providers,
        payload=payload.copy(history=payload.history && original.payload.history,
            memory=payload.memory && original.payload.memory, documents=payload.documents && original.payload.documents,
            fallback=payload.fallback && original.payload.fallback, local=payload.local || original.payload.local))

    // IDs are stable within the original turn, including held and corrected nodes.
    // A subsequent turn never inherits permission from this graph.
    enum class EdgeKind { ORDER, DATA, AUTHORIZATION, EVIDENCE }
    data class Edge(val kind: EdgeKind, val source: Int)
    data class Node(val id: Int, val task: Task, val constraints: List<MethodScope>, val span: IntRange,
                    val orderOnly: Boolean) {
        val independent get() = task.dependency == null && constraints.isEmpty()
        val dataSource get() = task.dependency.takeIf { task.reference == "result" }
        val effectSource get() = task.after ?: task.dependency.takeUnless { task.reference == "result" }
        val edges = buildList {
            effectSource?.let { add(Edge(EdgeKind.ORDER,it)) }
            dataSource?.let { add(Edge(EdgeKind.DATA,it)) }
            for (source in listOfNotNull(dataSource,effectSource.takeUnless { orderOnly }).distinct()) add(Edge(EdgeKind.EVIDENCE,source))
            // Source zero denotes the live ticket, never a previous user turn.
            add(Edge(EdgeKind.AUTHORIZATION,0))
            for (constraint in constraints) add(Edge(EdgeKind.AUTHORIZATION,constraint.origin))
        }
    }
    val methods by lazy { tasks.mapIndexedNotNull(MethodScope::resolve) }
    // A closed physical object plus a literal, unordered arithmetic expression.
    // This exception only removes an unresolved method constraint from CALC.
    // No other sibling or downstream consumer may inherit it.
    private val separateArithmetic by lazy {
        val chore = tasks.singleOrNull { it.op==Op.OTHER }
        !planOnly && tasks.size==2 && chore!=null && tasks.any { it.op==Op.CALC } &&
            tasks.all { !it.denied && !it.exception && it.condition.isEmpty() && it.dependency==null &&
                it.after==null && it.reference.isBlank() } &&
            physical.matches(chore.value.lowercase()) &&
            objective.substring(spans[0].last+1,spans[1].first).trim().lowercase() in
                setOf(".",";","dan","serta",", dan")
    }
    val graph by lazy {
        tasks.mapIndexed { index, task ->
            // A fresh sensor read or self-contained calculation can follow a
            // failed observation. Keep success gates for data, writes, guards
            // and unresolved commands. Never unlock a downstream write chain.
            val prior = task.after?.let { tasks.getOrNull(it-1) }
            val orderOnly = prior != null && !prior.denied && !prior.exception &&
                prior.condition.isEmpty() && prior.missing.isEmpty() && prior.dependency == null &&
                (prior.op in independentReads || prior.op == Op.VOLUME && task.op == Op.MEDIA_LEVEL) &&
                task.op in independentReads && task.reference.isEmpty() &&
                tasks.none { it.after == index+1 }
            // A terminal arithmetic expression cannot touch the failed resource.
            // Keep all evidence edges for consumers and chains leading to effects.
            val pureTail = task.op==Op.CALC && prior!=null && !prior.denied && !prior.exception &&
                prior.condition.isEmpty() && task.condition.isEmpty() && task.reference.isEmpty() &&
                prior.op in setOf(Op.WEB,Op.NOTE,Op.START,Op.EXTEND,Op.REPLACE,Op.VOLUME,Op.POWER,Op.STORAGE,Op.MEDIA_LEVEL,Op.CALC) &&
                tasks.none { it.after==index+1 || it.dependency==index+1 }
            Node(index+1,task,methods.filter { it.blocks(task) && !(task.op==Op.CALC && separateArithmetic) },spans[index],orderOnly || pureTail)
        }
    }

    val intent by lazy { RequestIntentClassifier.classify(objective) }
    val exportable get() = providers == TurnPolicy.providers && payload.history &&
        payload.memory && payload.documents && !payload.local && payload.fallback
    val localPlan get() = tasks.isNotEmpty()
    companion object {
        private val physical = Regex("""(?:cuci|bersihkan|lipat|jemur|setrika|susun|sapu|pel|siram|rapikan|potong|angkat) (?:baju|pakaian|celana|handuk|kain|selimut|seprai|sprei|piring|gelas|sendok|meja|kursi|lantai|halaman|tanaman|bunga|rumput|sayur|buah|buku)(?: (?:bersih|kotor|kering|basah|dapur|taman))?""")
        private val independentReads = setOf(Op.CALC, Op.POWER, Op.STORAGE, Op.MEDIA_LEVEL)
        fun planningPrefix(text: String) = GoalClauses.planning.find(text)?.value?.length

        fun parse(text: String, operation: ModelOperation) = operation.frame(text)

        fun parse(text: String): GoalFrame {
            val scope = PayloadScope.of(text)
            val spans = mutableListOf<IntRange>()
            val plan = GoalClauses.parse(text,scope,spans)
            return GoalFrame(text,scope,TurnPolicy.allowed(scope),plan.first,plan.second,spans.take(plan.first.size))
        }
    }
}

/** Bounded clause grammar. Parse the entire instruction before deciding any effect.
 * Quotes retain offsets so conjunctions and imperatives in data stay inert. */
private object GoalClauses {
    private val clock = Regex("""(?i)\b(?:timer(?:nya|ku)?|(?:peng)?hitung mundur)\b""")
    private val note = Regex("""(?i)\bcat[ae]t(?:kan|in)?\b""")
    private val polite = Regex("""(?i)^(?:tolong|coba|mohon) | (?:ya|dong|deh)$""")
    private val cancel = Regex("""(?i)\b(?:batal(?:kan|in)?|hentikan|stop|matikan|akhiri|setop|cancel)\b""")
    private val reference = Regex("""(?i)(?:(?:yang )?(?:tadi|itu|aktif|sekarang|sebelumnya)|chat|ini|saja|aja|yang)""")
    val planning = Regex("""(?i)^(?:buat(?:kan)? |susun(?:kan)? |bikin )?(?:rencana(?:kan)?|langkah-langkah)(?: untuk)? """)
    private val information = Regex("""(?i)^(?:contoh|apa|cara|bagaimana|gimana|jelaskan|terangkan|terjemah\w*|translate|mengapa|kenapa|arti|makna|apakah|andaikan|misalnya)\b""")
    private val negative = Regex("""(?i)^(?:jangan(?: pernah)?|tanpa|hindari|dilarang|tidak (?:boleh|usah|perlu)|nggak usah|tak usah) """)
    private val condition = Regex("""(?i)\b(?:kalau|kalo|jika|bila|asalkan|sesudah|setelah|sebelum|ketika|saat|asal)\b""")
    private val command = Regex("""(?i)\b(?:pasang|mulai|atur|setel|set|bikin|buat|tambah\w*|batal\w*|hentikan|matikan|stop|buka|cek|cat[ae]t\w*|nyalakan|jangan)\b""")
    private val join = Regex("""(?i)\s*([,;.!\n]+\s*(?:lalu\b|kemudian\b|dan\b|tapi\b)?|\b(?:dan|lalu|kemudian|setelah itu|serta|terus|tapi|namun|tetapi|sambil)\b|(?=\b(?:ralat|maksudku|koreksi|tanpa)\b))\s*""")
    private val revision = Regex("""(?i)^(?:ralat|maksudku|koreksi|ganti)( timer)?(?: jadi| menjadi)? """)
    private val empty = emptyList<GoalFrame.Task>() to false
    private val remaining = Regex("""(?i)(?:cek |berapa )?sisa (?:waktu )?timer(?: tadi)?(?: berapa)?|timer(?: tadi)? (?:tinggal|sisa) berapa(?: menit)?|cek timer""")

    fun parse(raw: String, scope: PayloadScope, spans: MutableList<IntRange>): Pair<List<GoalFrame.Task>,Boolean> {
        if (raw.length !in 3..1600 || raw.trim().startsWith('/')) return empty
        // Maintain original UTF-16 coordinates through whitespace normalization.
        val offsets = mutableListOf<Int>()
        val normalized = buildString {
            for ((i,c) in raw.withIndex()) {
                if (c == ' ' || c == '\t') {
                    if (isEmpty() || last() == ' ') continue
                    append(' ')
                } else append(c)
                offsets += i
            }
        }
        val text = normalized.trimEnd().trimEnd('.','!')
        val masked = text.toCharArray().apply {
            for (quote in QuotedContent.segments(text)) fill('_',quote.start,quote.end+1)
        }.concatToString()
        val politePrefix = polite.find(masked)?.takeIf { it.range.first == 0 }?.value?.length ?: 0
        val instruction = masked.drop(politePrefix)
        if (information.containsMatchIn(instruction) && !planning.containsMatchIn(instruction)) return empty
        val plan = planning.find(instruction)
        val hasClock = clock.containsMatchIn(masked)
        val relative = stop(text) != null
        val hasNote = note.containsMatchIn(masked)

        val tasks = mutableListOf<GoalFrame.Task>()
        var start = politePrefix + (plan?.value?.length ?: 0)
        var dependency: Int? = null
        var coordinatedDenial = false
        fun append(end: Int) {
            val part = text.substring(start,end).trim()
            if (part.isEmpty()) return
            val first = text.indexOf(part,start)
            spans += offsets[first]..offsets[first+part.lastIndex]
            val parsed = parsePart(part)
            val noteInput = parsed.op == Op.NOTE && QuotedContent.segments(part).isEmpty()
            val link = if (noteInput) NoteReference.resolve(parsed.value,tasks,dependency) else null
            val data = link?.source
            tasks += parsed.copy(dependency=data ?: dependency, after=dependency,
                denied=parsed.denied || coordinatedDenial,
                missing=if (link != null && data == null) "sumber hasil" else parsed.missing,
                reference=if (data != null) "result" else parsed.reference)
            dependency = null
        }
        for (split in join.findAll(masked,start)) {
            if (split.range.first == start) continue
            // Preserve a dot inside a wall time. Never reinterpret a second
            // command or an invalid minute as a separate schedule.
            if (split.value == "." && masked.getOrNull(split.range.first-1)?.isDigit() == true &&
                masked.getOrNull(split.range.last+1)?.isDigit() == true) continue
            // "Jika X, lakukan Y" has the same guard as "Jika X lakukan Y".
            if (split.value.trim() == ",") {
                val prefix = masked.substring(start,split.range.first).trim()
                if (condition.find(prefix)?.range?.first == 0 && !command.containsMatchIn(prefix)) continue
            }
            append(split.range.first)
            coordinatedDenial = tasks.lastOrNull()?.denied == true &&
                split.value.trim().lowercase() in setOf("dan","serta","sambil",", dan")
            if (split.value.trim(' ', ',',';').lowercase() in setOf("lalu","kemudian","terus","setelah itu"))
                dependency = tasks.size.takeIf { it > 0 }
            start = split.range.last + 1
        }
        append(text.length)
        val known = tasks.any { it.op in setOf(Op.START,Op.EXTEND,Op.STOP,Op.READ,Op.NOTE,Op.CHOICE) }
        if (plan != null && tasks.size > 1 && tasks.any { it.op != Op.OTHER }) return tasks to true
        // A bare duration correction can refer to a timer on the next turn.
        // Inside a larger request it must not hijack an agenda or work budget.
        val single = tasks.singleOrNull()?.op
        // Leave agenda, dated reviews and compound advice on their richer surfaces.
        val work = tasks.any { it.op == Op.WORK || it.op == Op.SHELL_STATUS } &&
            tasks.none { it.op == Op.OTHER } && !raw.trim().equals("status tugas",true)
        // A well-bounded external sibling cannot consume a recognized read.
        // Keep explicit method restrictions visible even for otherwise simple reads.
        val scopedRead = tasks.any { it.op in setOf(Op.WORK,Op.POWER,Op.SHELL_STATUS) } &&
            tasks.withIndex().any { (index,task) ->
                task.op == Op.OTHER && (StatusClauses.isResult(task.value) ||
                    MethodScope.resolve(index,task)?.choice in setOf(null,MethodScope.Choice.REQUIRED))
            }
        val device = work || scopedRead || single == Op.POWER || single == Op.REPLACE || hasClock && tasks.any { it.op == Op.REPLACE } ||
            tasks.any { it.op in setOf(Op.TORCH,Op.WIFI,Op.VOLUME,Op.ALARM,Op.SYSTEM_TIMER,
            Op.REMIND,Op.AT,Op.RESCHEDULE,Op.CANCEL_REMINDER,Op.CHECK_SCHEDULE,Op.CALC,Op.STORAGE,Op.MEDIA_LEVEL) }
        val partialRead = scope.local && tasks.size > 1 && tasks.any { it.op == Op.POWER } &&
            tasks.any { it.op == Op.OTHER } && tasks.none { it.op == Op.OPEN }
        if (!partialRead && !device && !known && !(hasClock && command.containsMatchIn(masked))) return empty
        if (!partialRead && !device && !hasClock && !relative && !hasNote && tasks.none { it.op == Op.EXTEND }) return empty
        // No execution from a broken quote, ambiguous alternative or unresolved guard.
        val unsafe = QuotedContent.segments(text).any { !it.closed } ||
            ('?' in masked && tasks.any { it.op !in setOf(Op.READ,Op.POWER,Op.WORK,Op.SHELL_STATUS,Op.STORAGE,Op.MEDIA_LEVEL,Op.CALC,Op.CHECK_SCHEDULE) }) ||
            tasks.any { it.op == Op.CHOICE } ||
            tasks.any { it.condition.isNotBlank() && it.dependency == null } &&
                Regex("""(?i)\b(?:dan|serta)\b""").containsMatchIn(masked.substringBefore('.'))
        return tasks to (plan != null || unsafe)
    }

    private fun stop(raw: String): GoalFrame.Task? {
        val line = raw.lowercase().replace(polite,"")
        val verb = cancel.find(line) ?: return null
        if (verb.range.first != 0 && verb.range.last != line.lastIndex) return null
        val target = line.removeRange(verb.range).trim()
        if (clock.containsMatchIn(target) && "atau" in target)
            return GoalFrame.Task(Op.CHOICE,target.replace(" atau ","/"),missing="objek pembatalan")
        val named = clock.containsMatchIn(target)
        if (clock.findAll(target).count() > 1) return null
        if (!named && !reference.matches(target)) return null
        val rest = clock.replace(target,"").trim().split(" ").filterNot { reference.matches(it) }.joinToString(" ")
        val minutes = if (rest.isBlank()) "" else LocalGoal.parse("set timer $rest")?.value ?: return null
        return GoalFrame.Task(Op.STOP,minutes,if (minutes.isBlank()) "" else "minutes",
            reference=if (named) "timer" else "previous")
    }

    private fun parsePart(input: String): GoalFrame.Task {
        var line = input.replace(polite,"")
        val exception = line.startsWith("kecuali ",true)
        if (exception) line = line.drop(8)
        var guard = ""
        val masked = QuotedContent.mask(line)
        // Preserve the full constraint if there is no action to bind the guard to.
        if (condition.containsMatchIn(masked) && !command.containsMatchIn(masked) &&
            !clock.containsMatchIn(masked) && !negative.containsMatchIn(masked)) return unknown(input)
        condition.find(masked)?.let { marker ->
            if (marker.range.first == 0) {
                val next = command.find(masked,marker.range.last+1) ?: return unknown(input)
                guard = line.substring(marker.range.last+1,next.range.first).trim().trimEnd(',')
                line = line.drop(next.range.first)
            } else {
                guard = line.drop(marker.range.last+1).trim()
                line = line.take(marker.range.first).trim()
            }
            if (guard.isEmpty()) return unknown(input)
        }
        val denied = negative.containsMatchIn(line)
        val body = line.replace(negative,"").trim()
        val task = atom(body,denied) ?: return unknown(body).copy(denied=denied,condition=guard,exception=exception)
        return task.copy(condition=guard,denied=denied,exception=exception)
    }

    private fun unknown(input: String) = GoalFrame.Task(Op.OTHER,input,missing="tindakan atau sasaran")
    private val persistentTimer = Regex("""(atur|setel|pasang|ubah) timer persisten (?:jadi )?([1-9]\d{0,2}) menit""")
    private val relativeReminder = Regex("""(ingatkan(?: aku| saya)? dalam|ubah pengingat (?:jadi|menjadi)|(?:setel|pasang|atur) timer android) ([1-9]\d{0,2}) menit""")
    private val appointment = Regex("""(ingatkan(?: aku| saya)?|(?:ubah|geser|pindahkan) pengingat (?:jadi|menjadi|ke)) (?:pukul|jam) ([01]?\d|2[0-3])[:.]([0-5]\d)(?: (wib|wita|wit|utc))?""")
    private val zones = mapOf("wib" to "Asia/Jakarta","wita" to "Asia/Makassar","wit" to "Asia/Jayapura","utc" to "UTC")

    private fun atom(body: String, denied: Boolean): GoalFrame.Task? {
        val line = clock.replace(body.trimEnd('?'),"timer").lowercase()
        ArithmeticClause.parse(line)?.let { return it }
        StatusClauses.parse(line)?.let { return it }
        if (line in setOf("cek volume media","lihat volume media","periksa volume media","berapa volume media"))
            return GoalFrame.Task(Op.MEDIA_LEVEL)
        if (line == "cek pengingat") return GoalFrame.Task(Op.CHECK_SCHEDULE)
        if (line == "cek timer persisten") return GoalFrame.Task(Op.CHECK_SCHEDULE,qualifier="persistent")
        if (line == "batalkan timer persisten") return GoalFrame.Task(Op.CANCEL_REMINDER,qualifier="persistent")
        persistentTimer.matchEntire(line)?.let {
            return GoalFrame.Task(if (line.startsWith("ubah")) Op.RESCHEDULE else Op.REMIND,
                it.groupValues[2],"persistent")
        }
        if (line in setOf("batalkan pengingat","hapus pengingat","stop pengingat")) return GoalFrame.Task(Op.CANCEL_REMINDER)
        appointment.matchEntire(line)?.destructured?.let { (verb,hour,minute,zone) ->
            return GoalFrame.Task(if (verb.startsWith("ingatkan")) Op.AT else Op.RESCHEDULE,
                hour.padStart(2,'0') + ":" + minute,zones[zone].orEmpty())
        }
        relativeReminder.matchEntire(line)?.let {
            val op = when {
                line.startsWith("ingatkan") -> Op.REMIND
                line.startsWith("ubah") -> Op.RESCHEDULE
                else -> Op.SYSTEM_TIMER
            }
            return GoalFrame.Task(op,it.groupValues[2],"minutes")
        }
        if (line in setOf("buka setelan wifi","buka pengaturan wifi","buka pengaturan wi-fi","buka setelan wi-fi"))
            return GoalFrame.Task(Op.WIFI,"settings")
        if (remaining.matches(line)) return GoalFrame.Task(Op.READ,reference="timer")
        stop(body)?.let { return it }
        if (denied) when {
            line in setOf("internet","daring","online","cloud","jaringan") -> return GoalFrame.Task(Op.ONLINE)
            line in setOf("pasang timer","mulai timer","buat timer","setel timer","atur timer","timer") -> return GoalFrame.Task(Op.START)
            line.startsWith("tambah") -> return GoalFrame.Task(Op.EXTEND)
            line.startsWith("kirim") -> return GoalFrame.Task(Op.SEND)
            note.matches(line) -> return GoalFrame.Task(Op.NOTE)
        }
        if (line.substringBefore(' ') in setOf("kirim","kirimkan","send") && SemanticMessageParser.isMessageCommand(body)) {
            val message = SemanticMessageParser.parse(body)
            val needs = listOfNotNull("penerima".takeIf { message.recipient.isBlank() },
                "isi pesan".takeIf { message.payload.isBlank() }).joinToString(" dan ")
            return GoalFrame.Task(Op.SEND,message.payload,recipient=message.recipient,missing=needs)
        }
        if (revision.containsMatchIn(body)) {
            val named = revision.find(body)!!.groupValues[1].isNotBlank()
            val duration = body.replace(revision,"").removePrefix("timer ")
            val fixed = LocalGoal.parse("set timer $duration") ?: return null
            return GoalFrame.Task(Op.REPLACE,fixed.value,"minutes",reference=if (named) "timer" else "previous")
        }
        val quote = QuotedContent.segments(body).singleOrNull()
        if (quote != null && quote.closed && quote.end == body.lastIndex && note.matches(body.take(quote.start).trim()))
            return GoalFrame.Task(Op.NOTE,quote.content)
        val goal = LocalGoal.parse(body) ?: return null
        if (goal.excluded.isNotEmpty()) return null
        val op = when (goal.capability) {
            "timer" -> Op.START
            "extend" -> Op.EXTEND
            "note" -> Op.NOTE
            "open" -> Op.OPEN
            "alarm" -> Op.ALARM
            "volume" -> Op.VOLUME
            "torch" -> Op.TORCH
            "wifi" -> Op.WIFI
            else -> return null
        }
        return GoalFrame.Task(op,goal.value,goal.qualifier,reference=if (op==Op.EXTEND) "timer" else "")
    }
}

/** Closed status phrases shared by local advice and the clause parser. */
internal object StatusClauses {
    // A standalone result may refer to a file recheck. Only a compound
    // report can delegate it to the read-only brief.
    private val shellResult = Regex("""(?:cek|lihat|periksa|tampilkan) hasil (?:job |perintah )?termux (?:tadi|terakhir|sebelumnya)""")
    fun isResult(line: String) = shellResult.matches(line.lowercase())
    private val shell = Regex("""(?:tolong )?(?:cek |lihat |periksa |bagaimana )?status (?:pekerjaan |perintah |job )?termux (?:terakhir(?:ku)?|tadi|sebelumnya)""")
    private val work = Regex("""(?:(?:cek|lihat|periksa|tampilkan) (?:status )?|status )(?:tugas|pekerjaan|kerjaan)(?:ku| saya)?(?: yang)? (tertunda|belum selesai|pending|tersisa|aktif|gagal|terhambat|berjalan|menunggu izin|belum pasti)""")
    private val battery = Regex("""(?:(?:cek|lihat|periksa) (?:sisa )?|berapa (?:persen )?(?:sisa )?|status )(?:baterai|batre|daya)(?:ku|nya)?(?: saya| hp| ponsel)?(?: sekarang)?""")
    fun isShell(line: String) = shell.matches(line)
    fun parse(line: String): GoalFrame.Task? {
        if (Regex("""(?:cek|lihat|periksa|berapa) (?:(?:sisa |ruang kosong )?penyimpanan|ruang kosong) internal""").matches(line))
            return GoalFrame.Task(Op.STORAGE)
        if (battery.matches(line)) return GoalFrame.Task(Op.POWER)
        if (isShell(line)) return GoalFrame.Task(Op.SHELL_STATUS)
        if (line in setOf("status pekerjaan","cek status pekerjaan","periksa status tugas","cek status tugas","status tugas"))
            return GoalFrame.Task(Op.WORK)
        val status = work.matchEntire(line)?.groupValues?.get(1) ?: return null
        val qualifier = when (status) {
            "aktif","tertunda","belum selesai","pending","tersisa" -> ""
            else -> status
        }
        return GoalFrame.Task(Op.WORK,qualifier=qualifier)
    }
}
