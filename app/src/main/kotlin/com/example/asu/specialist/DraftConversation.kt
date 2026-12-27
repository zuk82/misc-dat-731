package com.example.asu.specialist

import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.core.SpecialistAnswer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One volatile draft per orchestrator. Parsing is side-effect free, including UI previews. */
internal class DraftConversation(private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    data class Task(val label: String, val minutes: Int?, val weight: Int = 3, val required: Boolean = false)
    data class Draft(val budget: Int? = null, val tasks: List<Task> = emptyList(), val ranking: Boolean = false)
    enum class Outcome { UPDATED, CLARIFY, CANCELLED, READ_ONLY, INVALID, TIMEOUT, FAILED, STALE }
    data class Turn(val reply: String = "", val commands: List<String> = emptyList(), val next: Draft? = null,
                    val outcome: Outcome = if (next == null) Outcome.READ_ONLY else Outcome.UPDATED,
                    val revision: Long = 0, val scope: ChatHistoryScope? = null, val opened: Long = 0)
    data class Result(val outcome: Outcome, val text: String)
    private data class Snapshot(val scope: ChatHistoryScope, val draft: Draft, val at: Long)
    private var current: Snapshot? = null
    private var revision = 0L

    @Synchronized fun finish(scope: ChatHistoryScope?, turn: Turn, result: Result): Result {
        if (turn.revision != revision || scope != turn.scope || now() - turn.opened !in 0..900_000)
            return Result(Outcome.STALE, "Profil, sesi atau draf berubah. Hasil dibuang. Kirim ulang jika masih diperlukan.")
        if (result.outcome != turn.outcome) return result
        when (result.outcome) {
            Outcome.UPDATED, Outcome.CLARIFY -> {
                if (scope == null || turn.next == null) return result
                current = Snapshot(scope, turn.next, now())
            }
            Outcome.CANCELLED -> current = null
            else -> return result
        }
        revision++
        return result
    }

    suspend fun evaluate(turn: Turn, timeout: Long = 4000L, route: suspend (String) -> SpecialistAnswer): Result {
        return try {
            withTimeoutOrNull(timeout) {
                val replies = mutableListOf<String>()
                for ((index, command) in turn.commands.withIndex()) {
                    val answer = route(command)
                    currentCoroutineContext().ensureActive()
                    if (!answer.valid || answer.text.isBlank()) return@withTimeoutOrNull Result(Outcome.INVALID,
                        answer.text.ifBlank { "Usulan tidak tersedia. Draf lama dipertahankan." })
                    val label = if (turn.commands.size == 1) "" else if (index == 0) "Prioritas\n" else "Jumlah tugas\n"
                    replies += label + answer.text
                }
                Result(turn.outcome, turn.reply + replies.joinToString("\n\n"))
            } ?: Result(Outcome.TIMEOUT, "Batas waktu konsultasi tercapai. Draf lama dipertahankan.")
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { Result(Outcome.FAILED, "Konsultasi gagal. Draf lama dipertahankan.") }
    }

    private val duration = Regex("""\b(\d+|satu|dua|tiga|setengah)\s*(jam|menit|mnt)\b|\bsejam\b""")
    private fun minutes(match: MatchResult): Int {
        if (match.value == "sejam") return 60
        val n = match.groupValues[1]
        if (n == "setengah") return if (match.groupValues[2] == "jam") 30 else 0
        val number = n.toIntOrNull() ?: listOf("", "satu", "dua", "tiga").indexOf(n)
        return if (number !in 1..1440) 0 else if (match.groupValues[2] == "jam") number * 60 else number
    }
    private val request = Regex("""\b(susun\w*|atur\w*|bagi\w*|buat\w*|rencana\w*|urut\w*)\b.{0,40}\b(prioritas\w*|jadwal\w*|agenda\w*|waktu\w*|tugas\w*)\b""")
    private val review = Regex("""\b(cek|periksa|tinjau|perbaiki|rapikan)\s+(?:ulang\s+)?(teks|tulisan|pesan|kalimat|surat)\w*\b""")
    private val attribute = Regex("""\b(tidak wajib|gak wajib|wajib|harus|penting|mendesak|bisa nanti|bisa ditunda|opsional|prioritas [1-5])\b""")
    private val prefix = Regex("""^(?:(?:ada|aku|saya|punya|sama|dan|tambah(?:kan)?|masukkan|hapus|buang|coret|ubah|tolong|untuk)\s+)+""")
    private val suffix = Regex("""\s+(?:jadi|menjadi|selama|butuh|perlu|juga|aja|saja)$""")

    @Synchronized fun interpret(input: String, scope: ChatHistoryScope?): Turn? {
        val time = now()
        if (current?.let { time - it.at !in 0..900_000 } == true) {
            current = null
            revision++
        }
        return parse(input, scope)?.copy(revision = revision, scope = scope, opened = time)
    }

    private fun parse(input: String, scope: ChatHistoryScope?): Turn? {
        val raw = input.trim()
        val text = raw.lowercase()
        if (text.startsWith("/agenda") || text.startsWith("/cek-teks")) return Turn(commands = listOf(raw))
        if (text.startsWith("/") || text.length > 4096) return null
        val previous = current?.takeIf { it.scope == scope && now() - it.at in 0..900_000 }?.draft
        if (review.containsMatchIn(text.substringBefore(':'))) {
            if (text.startsWith("jangan")) return Turn("Teks tidak diperiksa.", next = previous)
            val body = raw.substringAfter(':', "").trim()
            if (body.isEmpty()) return Turn("Teks mana yang perlu diperiksa? Tulis “cek tulisan: …” beserta isinya.", next = previous)
            val rewrite = if (Regex("sopan|tegas|perbaiki|rapikan").containsMatchIn(text.substringBefore(':'))) {
                val sentence = body.replace(Regex("""(?i)^(hei[ ,!]+|tolong\s+|mohon\s+)+"""), "")
                    .replace(Regex("""!+"""), ".").trim()
                "Usulan pembuka untuk permintaan tegas dan sopan (periksa lagi maksudnya)\nMohon " +
                    sentence.replaceFirstChar { it.lowercase() }.trimEnd('.') + ". Terima kasih.\n"
            } else ""
            return Turn(rewrite, listOf("/cek-teks " + body), previous)
        }
        if (previous != null && Regex("""^(?:tolong )?batal(?:kan)? (?:draf|agenda|jadwal|yang tadi)\b""").containsMatchIn(text))
            return Turn("Draf agenda dibatalkan. Tugas lain tidak berubah.", outcome = Outcome.CANCELLED)
        val ranking = Regex("""\b(paling penting|urutan prioritas|tanpa jadwal|jangan (?:buat|susun) jadwal)\b""").containsMatchIn(text)
        val preview = Regex("""jangan (?:jalan|laku|eksekusi)|(?:lihat|tampilkan) (?:dulu )?rencana""").containsMatchIn(text)
        val fresh = request.containsMatchIn(text) && !ranking && !preview
        val mentionsTask = previous?.tasks?.any {
            Regex("""\b""" + Regex.escape(it.label) + """(?:nya)?\b""").containsMatchIn(text)
        } == true
        val explain = Regex("""^(kenapa|mengapa)(\??$|.*\b(agenda|jadwal|dipilih|ditunda|prioritas)\b)""").containsMatchIn(text)
        val standaloneTime = duration.matches(text)
        val follow = previous != null && (ranking || explain || standaloneTime ||
            duration.containsMatchIn(text) && (previous.tasks.isEmpty() ||
                Regex("""\b(tambah\w*|tinggal|sisa\w*|waktu\w*)\b""").containsMatchIn(text)) ||
            Regex("""^(bandingkan (?:alternatif|agenda|rencana)|alternatif\??$|kembali ke (?:agenda|draf)|lihat agenda|tambah(?:kan)? )""").containsMatchIn(text) ||
            mentionsTask && (attribute.containsMatchIn(text) || duration.containsMatchIn(text) ||
                Regex("""^(hapus |coret |buang )""").containsMatchIn(text)))
        if (!fresh && !follow && !preview && !(ranking && request.containsMatchIn(text))) return null
        if (Regex("""\b(jangan|tidak usah|gak usah)\b""").containsMatchIn(text) && !ranking && !preview) return Turn("Agenda tidak diubah.", next = previous)
        val base = if (fresh) Draft() else previous ?: Draft()
        fun clarify(message: String) = Turn(message, outcome = Outcome.CLARIFY)
        if (text.contains('|') || Regex("""\d[.,]\d|-\d|atau\s+\d""").containsMatchIn(text))
            return clarify("Gunakan satu durasi dalam menit penuh untuk tiap tugas dan waktu tersedia.")
        val tasks = base.tasks.toMutableList()
        var budget = base.budget
        val awaiting = tasks.indexOfFirst { it.minutes == null }
        val fillsTask = standaloneTime && budget != null && awaiting >= 0
        var specified = false
        val changed = mutableSetOf<String>()
        val clauses = text.split(Regex("""[,;.!?\n]+|\s+(?:dan|sama|lalu)\s+"""))
        for (part in clauses) {
            val clause = part.trim()
            val times = duration.findAll(clause).toList()
            if (times.size > 1) return clarify("Pisahkan waktu tersedia dan tiap tugas dengan koma.")
            val time = times.singleOrNull()?.let(::minutes)
            if (time != null && time !in 1..1440) return clarify("Durasi harus 1 sampai 1.440 menit.")
            if (time != null && fillsTask) {
                tasks[awaiting] = tasks[awaiting].copy(minutes = time)
                continue
            }
            if (time != null && (duration.matches(clause) || Regex("""\b(waktu\w*|tinggal|sisa\w*|luang|tersedia|punya)\b""").containsMatchIn(clause))) {
                if (specified && time != budget) return clarify("Berapa menit yang tersedia untuk seluruh agenda?")
                budget = time
                specified = true
                continue
            }
            if (request.containsMatchIn(clause) || clause.contains("paling penting")) continue
            val attrs = attribute.findAll(clause).map { it.value }.toList()
            val remove = Regex("""^(hapus|coret|buang)\b""").containsMatchIn(clause)
            if (time == null && attrs.isEmpty() && !remove && !clause.startsWith("tambah")) continue
            val label = attribute.replace(duration.replace(clause, ""), "").trim().replace(prefix, "").trim()
                .replace(suffix, "").trim().removeSuffix("nya").trim()
            if (label.length !in 1..80 || label.startsWith("!") || label.any(Char::isISOControl))
                return clarify("Tugas mana yang dimaksud?")
            val index = tasks.indexOfFirst { it.label == label }
            if (!changed.add(label)) return clarify("Ada dua keterangan untuk " + label + ". Mana yang benar?")
            if (remove) {
                if (index < 0) return clarify("Nama tugas itu belum ada dalam draf.")
                tasks.removeAt(index)
                continue
            }
            val old = tasks.getOrNull(index) ?: Task(label, null)
            val must = attrs.any { it == "wajib" || it == "harus" }
            val optional = attrs.any { it.endsWith(" wajib") || it.startsWith("bisa") || it == "opsional" }
            if (must && optional) return clarify("Apakah " + label + " wajib atau boleh ditunda?")
            val weight = when {
                attrs.any { it.startsWith("prioritas ") } -> attrs.first { it.startsWith("prioritas ") }.last().digitToInt()
                attrs.any { it == "penting" || it == "mendesak" } -> 5
                attrs.any { it.startsWith("bisa") } -> 1
                else -> old.weight
            }
            val item = old.copy(minutes = time ?: old.minutes, weight = weight, required = must || old.required && !optional)
            if (index < 0) tasks.add(item) else tasks[index] = item
        }
        if (tasks.size > 24) return clarify("Maksimal 24 tugas per draf.")
        val draft = Draft(budget, tasks, ranking || base.ranking && !preview)
        fun answer(value: String) = Turn(value, next = draft, outcome = Outcome.CLARIFY)
        if (tasks.isEmpty()) return answer("Apa saja tugas dan durasinya?" + if (budget == null) " Berapa menit waktu yang tersedia?" else "")
        if (draft.ranking) return answer("Urutan prioritas tanpa jadwal (wajib dahulu, lalu bobot tertinggi)\n" +
            tasks.sortedWith(compareByDescending<Task> { it.required }.thenByDescending { it.weight })
                .joinToString("\n") { it.label + if (it.required) " • wajib" else " • " + it.weight + "/5" })
        if (budget == null) return answer("Berapa menit waktu yang tersedia?")
        tasks.firstOrNull { it.minutes == null }?.let { return answer("Berapa menit untuk " + it.label + "?") }
        fun command(mode: String) = "/agenda " + budget + mode + tasks.joinToString("") {
            "; " + (if (it.required) "!" else "") + it.label + "|" + it.minutes + "|" + it.weight
        }
        val compare = text.startsWith("bandingkan") || text.startsWith("alternatif")
        val reason = if (explain) "Setelah tugas wajib, aSu memilih kombinasi dengan total bobot tertinggi yang muat. Jika seri, lebih banyak tugas lalu durasi lebih singkat diutamakan.\n" else ""
        return Turn(reason + "Tugas wajib didahulukan. Bobot standar 3/5, penting 5/5, bisa nanti 1/5.\n",
            if (compare) listOf(command(" prioritas"), command(" jumlah")) else listOf(command("")), draft)
    }
}
