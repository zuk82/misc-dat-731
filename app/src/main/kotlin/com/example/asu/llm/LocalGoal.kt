package com.example.asu.llm

/** Closed slots, not executable commands. Only an explicit launch enters the device resolver. */
internal data class LocalGoal(val capability: String, val value: String, val excluded: String = "",
    val qualifier: String = "") {
    fun intent(input: String): RequestIntent {
        val launch = capability == "open"
        val cancelled = capability == "cancel"
        val need = capability == "missing" || capability == "extend"
        return RequestIntent(
            when {
                cancelled -> RequestIntentType.NEGATIVE_INSTRUCTION
                need -> RequestIntentType.AMBIGUOUS
                else -> RequestIntentType.ACTION_REQUEST
            }, input, if (launch) RequestedAction.OPEN_APP else RequestedAction.OTHER,
            targetApplication = if (launch) value else "", targetObject = value,
            parameters = mapOf("capability" to capability, "value" to value, "qualifier" to qualifier, "excluded" to excluded),
            ambiguity = if (need) "Perlu sasaran yang masih aktif" else "",
            negativeConstraints = if (excluded.isEmpty()) emptyList() else listOf(
                when {
                    excluded.contains("kirim",true) -> RequestedAction.SEND_MESSAGE
                    excluded.contains("buka",true) -> RequestedAction.OPEN_APP
                    else -> RequestedAction.OTHER
                }),
            permittedEffects = if (launch) setOf(RequestedEffect.OPEN_APP) else emptySet()
        )
    }

    companion object {
        private const val NAME = """([\p{L}\p{N}]+(?: [\p{L}\p{N}]+){0,2}?)"""
        private const val N = """(\d{1,2}|sebelas|sepuluh|[a-z]+(?: belas| puluh(?: [a-z]+)?)?)"""
        private val forbidden = Regex("""(?i)\b(?:jangan|tanpa|kecuali|dan|atau|serta|sama|lalu|kalau|jika|nanti|tapi|hanya|batal\w*|kirim|hapus|kemudian|terus|bukan|kecuali|tidak|sambil|setelah|sebelum)\b""")
        private val digits = "nol satu dua tiga empat lima enam tujuh delapan sembilan sepuluh sebelas".split(" ")
        private fun number(raw: String): Int? {
            val text = raw.lowercase()
            text.toIntOrNull()?.let { return it }
            val unit = digits.indexOf(text.substringBefore(' '))
            if (unit < 0) return null
            if (' ' !in text) return unit
            if (unit !in 2..9) return null
            val tail = text.substringAfter(' ')
            return when {
                tail == "belas" -> 10 + unit
                tail == "puluh" -> 10 * unit
                tail.startsWith("puluh ") -> digits.indexOf(tail.drop(6)).takeIf { it in 1..9 }?.plus(unit*10)
                else -> null
            }
        }
        private val revise = Regex("""(?i)^buka $NAME (?:sama|dan|serta) $NAME,? (?:batalkan|batalin|lewati) (?:yang )?(pertama|kedua)$""")
        private val omit = Regex("""(?i)^jangan ([^,.]{1,64})[,.] (.+)$""")
        private val open = Regex("""(?i)(?:boleh(?:in)? (?:aku |saya )?lihat aplikasi|bukain(?: aplikasi)?|buka(?: aplikasi)?) $NAME(?: saja)?""")
        private val alarm = Regex("""(?i)(?:bangun(?:kan|in)(?: aku| gue| saya)?|(?:atur|pasang|setel|buat) alarm) (?:jam|pukul) $N(?: (subuh|pagi|siang|sore|malam))?(?:,? (?:eh )?(?:ganti|ralat|maksudku) (?:jam )?$N)?""")
        private val duration = Regex("""(?i)(?:atur|setel|pasang|mulai|buat|set|bikin) (?:timer|hitung mundur) $N menit""")
        private val extend = Regex("""(?i)tambah(?:kan|in)? $N menit(?: (?:ke |untuk )?(?:timer|yang)(?: tadi)?)?""")
        // Normalize exact whole-minute durations only. No rounding or implicit units.
        private val units = Regex("""(?i)((?:atur|setel|pasang|mulai|buat|set|bikin) (?:timer|hitung mundur)|tambah(?:kan|in)?) (.+)""")
        private val hours = Regex("""(\d{1,2}|[a-z]+) jam(?: (\d{1,2}|[a-z]+) menit)?""")
        private val seconds = Regex("""(\d{1,4}) detik""")
        private fun normalizedDuration(line: String): String {
            val (verb,raw) = units.matchEntire(line)?.destructured ?: return line
            val value = raw.lowercase()
            val minutes = when (value) {
                "seperempat jam" -> 15
                "setengah jam" -> 30
                "sejam" -> 60
                else -> hours.matchEntire(value)?.destructured?.let { (h,m) ->
                    val extra = if (m.isEmpty()) 0 else number(m)?.takeIf { it in 0..59 } ?: return line
                    (number(h) ?: return line)*60 + extra
                } ?: seconds.matchEntire(value)?.groupValues?.get(1)?.toInt()
                    ?.takeIf { it % 60 == 0 }?.div(60) ?: return line
            }
            return if (minutes in 1..99) "$verb $minutes menit" else line
        }
        fun parse(input: String): LocalGoal? {
            if (input.length !in 4..240) return null
            val line = input.trim().replace(Regex("""\s+"""), " ").trimEnd('.','!','?')
                .replace(Regex("(?i)^(?:tolong|mohon|coba) "), "")
                .replace(Regex("(?i) (?:dong|ya|nih|deh)$"), "")
            if (Regex("""(?i).+, (?:eh )?(?:jangan jadi|nggak jadi|batal saja)""").matches(line))
                return LocalGoal("cancel","",line.substringBefore(','))
            revise.matchEntire(line)?.destructured?.let { (first,second,ordinal) ->
                if (forbidden.containsMatchIn(first+" "+second) || first.equals(second,true)) return null
                return if (ordinal.equals("pertama",true)) LocalGoal("open",second,"buka $first")
                    else LocalGoal("open",first,"buka $second")
            }
            val split = omit.matchEntire(line)
            val excluded = split?.groupValues?.get(1).orEmpty()
            val task = split?.groupValues?.get(2) ?: line
            if (excluded.isEmpty() && task.equals("kirim",true)) return LocalGoal("missing","penerima dan isi")
            if (forbidden.containsMatchIn(task)) return null
            if (Regex("(?i)^cat[ae]t").containsMatchIn(task)) {
                val body = task.substringAfter(' ',"")
                if (Regex("(?i)cat[ae]t(?:in|kan)? .+").matches(task) && body.isNotBlank())
                    return LocalGoal("note",if (body.lowercase() in listOf("aja","saja"))
                        com.example.asu.policy.QuotedContent.quotedTexts(excluded).singleOrNull() ?: return null else body,excluded)
            }
            open.matchEntire(task)?.let {
                val name = it.groupValues[1]
                if (excluded.contains(name,true) || name.contains(" saja",true)) return null
                return LocalGoal("open",name,excluded)
            }
            alarm.matchEntire(task)?.destructured?.let { (a,period,b) ->
                val hour = number(b.ifBlank { a })?.takeIf { it in 0..23 } ?: return null
                return LocalGoal("alarm",hour.toString(),excluded,period.lowercase())
            }
            for ((regex,kind) in listOf(duration to "timer",extend to "extend")) {
                regex.matchEntire(normalizedDuration(task))?.let {
                    val mins = number(it.groupValues[1])?.takeIf { it in 1..99 } ?: return null
                    return LocalGoal(kind,mins.toString(),excluded,"minutes")
                }
            }
            val lower = task.lowercase()
            if (Regex("""(?:nyalain|nyalakan|hidupkan|matikan) (?:senter|flash|lampu kilat)|(?:(?:gue|aku|saya) )?(?:butuh|perlu) penerangan dari (?:flash|senter)(?: hp| ponsel)?""").matches(lower))
                return LocalGoal("torch",if (lower.startsWith("mati")) "off" else "on",excluded)
            if (Regex("""(?:kecilkan|besarkan|turunkan|turunin|naikkan|naikin) (?:suara|volume)(?: media)?(?: sedikit| dikit)?""").matches(lower))
                return LocalGoal("volume",if (Regex("^(kecil|turun)").containsMatchIn(lower)) "down" else "up",excluded,if ("media" in lower) "media" else "default")
            if (Regex("""(?:boleh )?(?:lihat|tampilkan|bukakan) (?:setelan|pengaturan) wi-?fi""").matches(lower))
                return LocalGoal("wifi","settings",excluded)
            return null
        }
    }
}
