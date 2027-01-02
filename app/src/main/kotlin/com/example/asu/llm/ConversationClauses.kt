package com.example.asu.llm

import com.example.asu.llm.GoalFrame.Op
import com.example.asu.llm.GoalFrame.Task
import com.example.asu.policy.QuotedContent

/** A closed grammar for a single Chat turn. It cannot introduce device actions.
 * All ranges refer to the user's unnormalised UTF-16 string. */
internal object ConversationClauses {
    private val command = Regex("""(?i)\b(?:hitung(?:kan)?|berapa|jumlahkan|cat[ae]t(?:kan|in)?|cari(?:kan)?)\b""")
    private const val JOIN = """(?:[,;.!\n]\s*+(?:(?:dan|serta|sekalian|lalu|terus|kemudian)\b)?|\b(?:dan|serta|sekalian|lalu|terus|kemudian)\b)"""
    private val join = Regex("(?i)$JOIN")
    private val prefix = Regex("""(?i)^(?:tolong|mohon|coba)\s+""")
    private val suffix = Regex("""(?i)\s+(?:ya|dong|deh)$""")
    private val web = Regex("""(?i)^(jangan\s+)?cari(?:kan)?\s+(?:di|lewat|melalui|via)\s+web\s+""")
    private val note = Regex("""(?i)^cat[ae]t(?:kan|in)?\s+""")
    private val privacy = Regex("""(?i)(?:lokal (?:saja|aja)|hanya lokal|tanpa (?:riwayat|memori|konteks|internet|akses daring)|jangan (?:pakai|gunakan) internet)""")
    private const val PREVIEW = """(?:pratinjau(?:\s+saja)?|rencana\s+saja)"""
    private val localPreamble = Regex("""(?i)^(?:(?:(?:ini|data ini|pesan ini)\s+)?(?:privat|rahasia|lokal)|(?:jangan|jgn|tidak usah)\s+(?:di)?(?:kirim|bagikan|unggah)(?:kan)?(?:\s+(?:ke luar|ke internet|ke server))?)[,.!;]\s*""")
    private val preview = Regex("""(?i)^$PREVIEW$""")
    private val guard = Regex("""(?i)\b(?:wajib|jika|bila|kalau|kalo|hanya|sesuai|kecuali|asal(?:kan)?|sebelum|sesudah|setelah|lewat|via|aturan|pakai|gunakan|harus|tanpa|jangan|dilarang|bergantung|syarat|selama|ketika|dengan|koreksi|ralat|bukan|janganlah|tidak|atau|tapi|sambil|namun)\b""")
    private val unsafeQuery = Regex("""(?i)\b(?:hitung\w*|cat[ae]t\w*|buka|cari\w*|kirim\w*|hapus\w*|salin|tulis|simpan|terbitkan|jalankan|pasang|unduh|nyalakan|telepon|setel|ubah|atur|cek|baca|terus|sekalian|hasil\w*|riwayat|kontak|sandi|rahasia|memori|draf|data saya|ini|tadi|itu|saja|berdasarkan|jika|tergantung|apabila)\b""")
    private val price = Regex("""(?i)hitung(?:kan)?\s+(?:\d{1,9}|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|sepuluh)\s+kali\s+harga (?:itu|tersebut)""")
    private val query = Regex("""[\p{L}\p{N} ]{1,100}""")
    private val spaces = Regex("""\s+""")

    // Turn-level restriction. A partial or unparseable preview is still local.
    private const val LEAD = """\s*(?:(?:tolong|mohon|coba)\b[\s:;,.!]*)?"""
    private val salutation = Regex("(?i)^$LEAD")
    private val directive = Regex("""(?i)^${PREVIEW}\b[\s:;,.!]*""")
    private val laterDirective = Regex("""(?i)$JOIN$LEAD$PREVIEW\b""")
    // Keep the numeric guard anywhere. A non-numeric imperative must start a
    // clause, so a search topic such as "cara hitung diskon" stays searchable.
    private val calculation = Regex(
        """(?i)\b(?:hitung\p{L}*|berapa(?: hasil(?:nya)?)?|jumlahkan)\s+-?\d|(?:^|$JOIN)$LEAD\b(?:hitung\p{L}*|jumlahkan|berapa hasil(?:nya)?)\b"""
    )

    private fun previewOffset(text: String): Int? {
        val offset = salutation.find(text)?.value?.length ?: 0
        val instruction = text.substring(offset)
        directive.find(instruction)?.let { return offset + it.value.length }
        // Reuse the existing planning grammar only for a command in this pilot.
        GoalFrame.planningPrefix(instruction)?.let { n ->
            if (command.matchAt(instruction, n) != null) return offset + n
        }
        if (!laterDirective.containsMatchIn(text)) return null
        val quotes = QuotedContent.segments(text)
        return 0.takeIf {
            laterDirective.findAll(text).any { match ->
                quotes.none { match.range.first in it.start..it.end }
            }
        }
    }

    fun requestsPreview(text: String) = previewOffset(text) != null

    fun previewFrame(text: String): GoalFrame? {
        val start = previewOffset(text) ?: return null
        val body = text.substring(start)
        val original = GoalFrame.parse(body)
        val frame = parse(original) ?: original
        return frame.copy(objective = text, providers = emptySet(), planOnly = true,
            spans = frame.spans.map { it.first + start..it.last + start })
    }

    // A failed parse is not permission to copy a private calculation into
    // a general prompt. This check cannot create executable tasks.
    fun containsCalculation(text: String): Boolean {
        if (!calculation.containsMatchIn(text)) return false
        val quotes = QuotedContent.segments(text)
        return calculation.findAll(text).any { match ->
            quotes.none { match.range.first in it.start..it.end }
        }
    }

    fun parse(original: GoalFrame): GoalFrame? {
        val raw = original.objective
        if (raw.length !in 3..1600 || raw.trimStart().startsWith('/')) return null
        val quotes = QuotedContent.segments(raw)
        val body = if (original.payload.local) raw.replaceFirst(localPreamble, "").replaceFirst(localPreamble, "") else raw
        val single = body.trim().trimEnd('?', '.', '!').replaceFirst(prefix,"").replace(suffix,"")
        ArithmeticClause.parse(single.lowercase(), conversational=true)?.let {
            val start = raw.indexOf(single)
            return original.copy(tasks=listOf(it), spans=listOf(start until start+single.length))
        }
        val visible = raw.toCharArray().apply {
            for (quote in quotes) fill('_',quote.start,quote.end+1)
        }.concatToString()
        if (!command.containsMatchIn(visible)) return null
        val spans = mutableListOf<IntRange>()
        val tasks = mutableListOf<Task>()
        var ordered = false
        var hold = '?' in visible || quotes.any { !it.closed }
        var plan = false
        var start = 0
        fun append(end: Int) {
            var part = raw.substring(start,end).trim()
            if (part.isBlank()) return
            if (privacy.matches(part)) return
            if (preview.matches(part)) {
                plan = true
                return
            }
            if (tasks.isEmpty() && guard.containsMatchIn(part) && !command.containsMatchIn(part)) {
                hold = true
                return
            }
            part = part.replaceFirst(prefix,"")
            val bare = part.replace(suffix,"")
            // Do not trim possible payload words from a query or an unquoted literal draft.
            val noteBody = note.find(bare)?.let { bare.drop(it.value.length) }
            if (!web.containsMatchIn(part) && (noteBody == null ||
                QuotedContent.segments(noteBody).isNotEmpty() || NoteReference.resolve(noteBody,tasks) != null))
                part = bare
            val offset = raw.indexOf(part,start)
            spans += offset until offset+part.length
            val after = tasks.size.takeIf { ordered && it > 0 }
            val normal = part.replace(spaces," ").lowercase()
            val search = web.find(part)
            val label = note.find(part)
            val calc = ArithmeticClause.parse(normal,conversational=true,elided=tasks.lastOrNull()?.op == Op.CALC)
            val task = when {
                normal.matches(Regex("""cari(?:kan)? (?:hasilnya|hasil itu) di web""")) &&
                    tasks.lastOrNull()?.op == Op.CALC ->
                    Task(Op.WEB,dependency=tasks.size,reference="result",missing="izin ekspor")
                calc != null -> calc
                search != null -> {
                    val value = part.drop(search.value.length)
                    val denied = search.groupValues[1].isNotEmpty()
                    // Conditions can govern the whole instruction. A malformed
                    // query alone cannot veto an independent, literal calculation.
                    val guarded = guard.containsMatchIn(value)
                    if (!denied && guarded) hold = true
                    val isolated = !denied && !guarded && (!query.matches(value) ||
                        unsafeQuery.containsMatchIn(value) || !OnlineProjection.publicTurn("Cari $value"))
                    if (isolated) Task(Op.WEB,missing="kueri publik")
                    else Task(Op.WEB,value,denied=denied)
                }
                label != null -> {
                    val value = part.drop(label.value.length)
                    val quoted = QuotedContent.segments(value).singleOrNull()
                    if (quoted != null && quoted.closed && quoted.start == 0 && quoted.end == value.lastIndex) {
                        Task(Op.NOTE,quoted.content)
                    } else {
                        val link = NoteReference.resolve(value,tasks,after)
                        // The local resolver cannot disambiguate an untyped reference
                        // between a link and a calculation. Never draft the nearest number.
                        val mixedSource = tasks.any { it.op == Op.WEB && !it.denied } &&
                            !Regex("""(?i)\b(?:hitung(?:an)?|perhitungan|perkalian|pembagian|penjumlahan|pengurangan)\b""").containsMatchIn(value)
                        when {
                            link != null && mixedSource -> Task(Op.NOTE,value,missing="sumber hasil")
                            link != null -> Task(Op.NOTE,value,dependency=link.source,
                                missing=if (link.source == null) "sumber hasil" else "",
                                reference=if (link.source == null) "" else "result")
                            LocalGoal.parse(part)?.capability == "note" && !guard.containsMatchIn(value) &&
                                QuotedContent.segments(value).isEmpty() -> Task(Op.NOTE,value)
                            else -> Task(Op.OTHER,part)
                        }
                    }
                }
                price.matches(normal) && tasks.lastOrNull()?.op == Op.WEB ->
                    Task(Op.DEPENDENT,missing="harga",dependency=tasks.size,reference="result")
                else -> Task(Op.OTHER,part)
            }
            tasks += task.copy(after=after,dependency=task.dependency ?: after)
            if (task.op == Op.OTHER && guard.containsMatchIn(part)) hold = true
            if (task.denied && tasks.size == 1) hold = true
        }
        for (separator in join.findAll(visible)) {
            val i = separator.range.first
            if (i < start) continue
            if (separator.value in setOf(".",",") && raw.getOrNull(i-1)?.isDigit() == true &&
                raw.getOrNull(i+1)?.isDigit() == true) continue
            val end = separator.range.last+1
            val word = separator.value.trimStart(',', ';', '.', '!', '\n', ' ', '\t').lowercase()
            if (word in setOf("dan","serta") && separator.value.equals(word,true)) {
                // A conjunction in a web object stays inside that object unless a new instruction starts.
                val left = visible.substring(start,i).trim().replaceFirst(prefix,"")
                val right = visible.substring(end).trimStart().replaceFirst(prefix,"")
                if (word == "dan" && left.startsWith("jumlahkan ", true) &&
                    !left.contains(" dan ", true) && !command.containsMatchIn(right.substringBefore(' '))) continue
                if (web.containsMatchIn(left) && command.find(right)?.range?.first != 0 &&
                    !guard.containsMatchIn(right.substringBefore(' '))) continue
            }
            append(i)
            ordered = word in setOf("lalu","terus","kemudian")
            start = end
        }
        append(raw.length)
        if (tasks.size !in 2..3 || tasks.none { it.op == Op.CALC || it.op == Op.DEPENDENT }) return null
        val hasWeb = tasks.any { it.op == Op.WEB }
        // A local pilot must not replace a richer legacy plan with a generic hold.
        // Keep its device guards, corrections and scoped privacy constraints intact.
        if (!hasWeb && (original.tasks.any { it.op !in setOf(Op.CALC, Op.NOTE, Op.OTHER) } ||
            original.methods.any { it.choice == MethodScope.Choice.PRIVACY })) return null
        if (tasks.any { it.op == Op.OTHER } && !hold && !hasWeb) return null
        if (tasks.any { it.op == Op.WEB && it.missing=="kueri publik" } &&
            (tasks.size != 2 || tasks.count { it.op == Op.CALC } != 1)) hold = true
        if (tasks.count { it.op == Op.WEB } > 1 || tasks.any { it.op == Op.OTHER }) hold = true
        return original.copy(tasks=tasks,spans=spans,planOnly=hold || plan)
    }
}

/** Only the conversational grammar supplies an elided verb or decimal separators. */
internal object ArithmeticClause {
    private val arithmetic = mapOf("dibagi" to "bagi", "dikali" to "kali",
        "plus" to "+", "minus" to "-", "ditambah" to "tambah", "dikurangi" to "kurang")
    private const val number = """-?\d{1,9}(?:[.,]\d{1,9})?"""
    private const val operand = """(?:$number|[a-z]+(?: belas| puluh(?: [a-z]+)?)?)"""
    private val sum = Regex("""jumlahkan ($operand) dan ($operand)""")
    private fun numeric(value: String) = value.takeIf { it.matches(Regex(number)) } ?: LocalGoal.number(value)?.toString()
    private val expression = Regex("""(?:hitung(?:kan)?|berapa(?: hasil(?:nya)?)?) ($operand) *([+*/-]|kali|bagi|tambah|kurang|${arithmetic.keys.joinToString("|")}) *($operand)""")

    fun parse(line: String, conversational: Boolean = false, elided: Boolean = false): Task? {
        if (!conversational && ('.' in line || ',' in line)) return null
        val amount = conversational && line.endsWith(" rupiah")
        val body = if (amount) line.removeSuffix(" rupiah") else line
        val text = if (elided && line.firstOrNull()?.let { it.isDigit() || it == '-' } == true)
            "hitung $body" else body
        val values = sum.matchEntire(text)?.let { listOf(it.groupValues[1],"+",it.groupValues[2]) }
            ?: expression.matchEntire(text)?.groupValues?.drop(1) ?: return null
        val a = numeric(values[0]) ?: return null
        val op = values[1]
        val b = numeric(values[2]) ?: return null
        return Task(Op.CALC,"$a ${arithmetic[op] ?: op} $b".replace(',','.'),qualifier=if (amount) "rupiah" else "")
    }
}
