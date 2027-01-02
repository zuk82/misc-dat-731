package com.example.asu.specialist

import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.core.SpecialistAnswer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One volatile draft per orchestrator. Parsing is side-effect free, including UI previews. */
internal class DraftConversation(private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    data class Task(val label: String, val minutes: Int?, val weight: Int = 3, val required: Boolean = false, val fixed: Int? = null)
    data class Draft(val budget: Int? = null, val tasks: List<Task> = emptyList(), val ranking: Boolean = false,
                     val deadline: Int? = null, val day: String = "agenda",
                     val starts: Map<String, Int> = emptyMap(), val focus: String? = null,
                     val tomorrow: List<Task> = emptyList(), val deferred: List<Task> = emptyList())
    enum class Outcome { UPDATED, CLARIFY, CANCELLED, READ_ONLY, INVALID, TIMEOUT, FAILED, STALE }
    data class Turn(val reply: String = "", val commands: List<String> = emptyList(), val next: Draft? = null,
                    val outcome: Outcome = if (next == null) Outcome.READ_ONLY else Outcome.UPDATED,
                    val revision: Long = 0, val scope: ChatHistoryScope? = null, val opened: Long = 0)
    data class Result(val outcome: Outcome, val text: String, val starts: Map<String, Int>? = null)
    private data class Snapshot(val scope: ChatHistoryScope, val draft: Draft, val at: Long, val response: String)
    private var current: Snapshot? = null
    private var undo: Snapshot? = null

    private fun expire(time: Long) {
        if (current?.let { time - it.at !in 0..900_000 } == true) {
            current = null
            undo = null
            revision++
        }
        if (undo?.let { time - it.at !in 0..900_000 } == true) {
            undo = null
            revision++
        }
    }
    private var revision = 0L

    @Synchronized fun finish(scope: ChatHistoryScope?, turn: Turn, result: Result): Result {
        val time = now()
        expire(time)
        if (turn.revision != revision || scope != turn.scope || time - turn.opened !in 0..900_000)
            return Result(Outcome.STALE, "Profil, sesi atau draf berubah. Hasil dibuang. Kirim ulang jika masih diperlukan.")
        if (result.outcome != turn.outcome) return result
        when (result.outcome) {
            Outcome.UPDATED, Outcome.CLARIFY -> {
                if (scope == null || turn.next == null) return result
                val draft = result.starts?.let { turn.next.copy(starts = it) } ?: turn.next
                val prior = current?.takeIf { it.scope == scope }
                // Viewing or explaining a plan must not replace the undo point or extend its TTL.
                if (prior?.draft == draft) return result
                undo = prior
                current = Snapshot(scope, draft, time, result.text)
            }
            Outcome.CANCELLED -> { current = null; undo = null }
            else -> return result
        }
        revision++
        return result
    }

    suspend fun evaluate(turn: Turn, timeout: Long = 4000L, route: suspend (String) -> SpecialistAnswer): Result {
        return try {
            withTimeoutOrNull(timeout) {
                val replies = mutableListOf<String>()
                var starts: Map<String, Int>? = null
                for ((index, command) in turn.commands.withIndex()) {
                    val answer = route(command)
                    currentCoroutineContext().ensureActive()
                    if (!answer.valid || answer.text.isBlank()) return@withTimeoutOrNull Result(Outcome.INVALID,
                        answer.text.ifBlank { "Usulan tidak tersedia. Draf lama dipertahankan." })
                    val label = if (turn.commands.size == 1) "" else if (index == 0) "Prioritas\n" else "Jumlah tugas\n"
                    if (index == 0) starts = answer.starts
                    replies += label + answer.text
                }
                Result(turn.outcome, turn.reply + replies.joinToString("\n\n"), starts)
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
    private val deadlinePattern = Regex("""\b(?:sebelum|paling lambat|sampai|hingga)\s+(?:jam |pukul )?(\d{1,2})(?::(\d\d))?\b""")
    private val ordinal = Regex("""\b(?:tugas|urusan|kegiatan|langkah|pekerjaan)\s+(?:ke-?)?(pertama|satu|dua|tiga|empat|lima|\d+)\b""")
    private val request = Regex("""\b(susun\w*|atur\w*|bagi\w*|buat\w*|rencana\w*|urut\w*)\b.{0,40}\b(prioritas\w*|jadwal\w*|agenda\w*|waktu\w*|tugas\w*)\b""")
    private val review = Regex("""\b(cek|periksa|tinjau|perbaiki|rapikan|rapihin|benahi|sunting)\s+(?:ulang\s+)?(teks|tulisan|pesan|kalimat|surat)\w*\b""")
    private val attribute = Regex("""\b(tidak wajib|gak wajib|wajib|harus|penting|mendesak|bisa nanti|bisa ditunda|opsional|prioritas [1-5])\b""")
    private val prefix = Regex("""^(?:(?:ada|aku|saya|punya|sama|dan|tambah(?:kan)?|masukkan|hapus|buang|coret|ubah|tolong|untuk)\s+)+""")
    private val suffix = Regex("""\s+(?:jadi|menjadi|selama|butuh|perlu|juga|aja|saja)$""")

    /** Read-only projection. Do not extend the draft TTL or change undo. */
    @Synchronized fun preview(scope: ChatHistoryScope?, minutes: Int?): Turn {
        val at = now()
        expire(at)
        val draft = current?.takeIf { it.scope == scope }?.draft
        val result = when {
            draft == null -> Turn((minutes?.let {
                val review = (it / 10).coerceIn(1,5)
                if (it < 3) "Anggaran $it menit. Periksa satu tenggat dahulu. "
                else "Anggaran $it menit. Agenda sementara untuk satu tugas wajib yang muat • " +
                    "menit 0–${it-review} kerjakan prioritas terdekat, sisakan $review menit untuk memeriksa hasil. "
            } ?: "") +
                "Sebutkan tugas dan durasi agar prioritas bisa disusun.")
            draft.day == "besok" -> Turn("Draf untuk besok disimpan terpisah. Sebutkan tugas hari ini.")
            minutes != null && (draft.deadline != null || draft.tasks.any { it.fixed != null }) ->
                Turn("Ada jam tetap. Periksa agenda sebelum mengubah rentang waktu.")
            minutes != null && draft.tasks.all { it.minutes != null } &&
                draft.tasks.filter { it.required }.sumOf { it.minutes ?: 0 } > minutes -> {
                val need = draft.tasks.filter { it.required }.sumOf { it.minutes ?: 0 }
                Turn("Kegiatan wajib perlu $need menit, kurang ${need - minutes} menit. Draf tetap. Tambah waktu atau pilih kegiatan wajib yang dapat dipecah.")
            }
            else -> present(draft.copy(budget = minutes ?: draft.budget, starts = emptyMap(),
                ranking = minutes == null && draft.budget == null), false, true)
        }
        return result.copy(scope = scope, revision = revision, opened = at)
    }

    @Synchronized fun fresh(turn: Turn): Boolean {
        val time = now()
        expire(time)
        return revision == turn.revision && time - turn.opened in 0..900_000
    }

    @Synchronized fun interpret(input: String, scope: ChatHistoryScope?): Turn? {
        val time = now()
        expire(time)
        return parse(input, scope)?.copy(revision = revision, scope = scope, opened = time)
    }

    private fun taskIndex(reference: MatchResult): Int {
        val token = reference.groupValues[1]
        return token.toIntOrNull()?.minus(1) ?: listOf("pertama", "dua", "tiga", "empat", "lima")
            .indexOf(if (token == "satu") "pertama" else token)
    }

    private fun parse(input: String, scope: ChatHistoryScope?): Turn? {
        val raw = input.trim()
        var text = raw.lowercase()
        if (text.startsWith("/agenda") || text.startsWith("/cek-teks")) return Turn(commands = listOf(raw))
        if (text.startsWith("/") || text.length > 4096) return null
        val previous = current?.takeIf { it.scope == scope && now() - it.at in 0..900_000 }?.draft
        DependencyPreview.plan(raw)?.let { return Turn(it) }
        if (review.containsMatchIn(text.substringBefore(':'))) {
            if (text.startsWith("jangan")) return Turn("Teks tidak diperiksa.")
            val body = raw.substringAfter(':', "").trim()
            if (body.isEmpty()) return Turn("Teks mana yang perlu diperiksa? Tulis “cek tulisan: …” beserta isinya.")
            val instruction = text.substringBefore(':')
            val rewrite = if (Regex("sopan|tegas|perbaiki|rapi|benahi|sunting|formal").containsMatchIn(instruction))
                DraftReasoning.edit(instruction, body) else ""
            return Turn(rewrite, listOf("/cek-teks " + body))
        }
        fun clarify(message: String) = Turn(message, outcome = Outcome.CLARIFY)
        if (previous != null && Regex("""(?:balik|balikkan|balikin) urutan(?:nya)?(?: ya)?[.!]?""").matches(text)) {
            if (previous.tasks.any { it.fixed != null || it.required } || previous.deadline != null)
                return clarify("Ada batas tetap atau tugas wajib. Bagian mana yang boleh dipindah?")
            return present(previous.copy(tasks = previous.tasks.reversed(), starts = emptyMap()),false,false)
        }
        val resize = Regex("""(?:pendekin|persingkat|pendekkan|pangkas|kurangi)(?: waktunya| durasinya)? (?:jadi|menjadi|ke) (.+?)(?:, (\p{L}+) tetap)?[.!]?""").matchEntire(text)
        if (previous != null && resize != null) {
            val budget = com.example.asu.chat.TimeBudget.parse(resize.groupValues[1])?.minutes
                ?: return clarify("Berapa menit waktu yang baru?")
            val keep = resize.groupValues[2].removeSuffix("nya")
            val match = previous.tasks.singleOrNull { it.label == keep || keep.length >= 4 && it.label.endsWith(keep) }
            if (keep.isNotEmpty() && match == null) return clarify("Kegiatan mana yang perlu dipertahankan?")
            if (previous.deadline != null || previous.tasks.any { it.fixed != null }) return clarify("Ada jam tetap. Periksa agenda dahulu.")
            return present(previous.copy(budget = budget, starts = emptyMap(), tasks = previous.tasks.map {
                if (keep.isNotEmpty() && it == match) it.copy(required = true) else it
            }),false,false)
        }
        // A budget correction changes only this session's draft. Require an explicit
        // deferral instruction. Keep fixed appointments and ambiguous changes out of it.
        if (Regex("""\b(?:sisa waktu|waktu(?:nya)? (?:tinggal|tersisa|cuma)|tinggal|hanya punya)\b""").containsMatchIn(text) &&
            Regex("""\b(?:wajib|harus)\b""").containsMatchIn(text) &&
            Regex("""\b(?:tunda|pindahkan|geser|undur) (?:yang lain|(?:tugas )?sisanya|selebihnya|yang opsional)\b""").containsMatchIn(text)) {
            val plan = previous ?: return clarify("Draf mana yang perlu disesuaikan?")
            val budget = com.example.asu.chat.TimeBudget.parse(text.removeSuffix(" besok"))?.minutes
                ?: return clarify("Berapa menit yang masih tersedia?")
            val instruction = text.replace(Regex("""jangan (?:ubah|sentuh) (?:tugas )?yang (?:sudah|telah) (?:selesai|beres)"""), "")
            if (plan.day == "besok" || plan.tasks.any { it.fixed != null || it.minutes == null } ||
                plan.deadline != null || !Regex("""\b(?:pertahankan|sisakan|utamakan|tetap|jaga)\b""").containsMatchIn(text) ||
                Regex("""\b(?:kecuali|tanpa|jangan|batal|hapus|bukan|tidak|lusa|pekan|minggu|kirim|pukul|sekarang juga)\b""").containsMatchIn(instruction))
                return clarify("Pastikan durasi, tugas wajib dan waktu penundaan. Draf tetap.")
            val (kept, moved) = plan.tasks.partition { it.required }
            if (kept.isEmpty()) return clarify("Tugas mana yang wajib dipertahankan?")
            val needed = kept.sumOf { requireNotNull(it.minutes) }
            if (needed > budget) return clarify("Yang wajib perlu $needed menit. Kurang ${needed - budget} menit. Draf tetap.")
            val tomorrow = "besok" in text
            val updated = plan.copy(tasks = kept, budget = budget, ranking = false, starts = emptyMap(), focus = null,
                tomorrow = plan.tomorrow + if (tomorrow) moved else emptyList(),
                deferred = plan.deferred + if (!tomorrow) moved else emptyList())
            val turn = present(updated, false, true)
            return turn.copy(reply = "Tugas wajib perlu $needed dari $budget menit. Riwayat selesai tetap.\n" + turn.reply)
        }
        val except = Regex("""^(?:tolong )?(?:gunakan|pakai|pulihkan|kembalikan) (?:lagi )?(?:rencana|agenda|jadwal|draf) (?:yang )?sebelumnya,? (?:kecuali|tanpa) (.+?)[.!?]*$""").matchEntire(text)
        if (except != null) {
            val saved = undo?.takeIf { previous != null && it.scope == scope }?.draft
                ?: return clarify("Belum ada versi sebelumnya dalam sesi ini.")
            val defer = Regex("""[,]? (?:lalu|kemudian|dan) (?:pindahkan|geser|tunda) (?:(?:tugas|pekerjaan) )?yang (?:bisa|boleh|dapat) ditunda (?:ke |hingga )?besok$""")
            val tail = except.groupValues[1]
            val ref = ordinal.matchEntire(tail.replace(defer, "")) ?: return clarify("Sebutkan satu nomor tugas.")
            val item = saved.tasks.getOrNull(taskIndex(ref)) ?: return clarify("Nomor tidak ada di versi sebelumnya.")
            if (saved.tasks.size == 1) return clarify("Itu satu-satunya tugas. Batalkan draf?")
            val restored = saved.copy(tasks = saved.tasks - item, starts = emptyMap(), focus = null)
            if (!defer.containsMatchIn(tail)) return present(restored, false, true)
            if (saved.day == "besok" || restored.tasks.any { it.minutes == null } || saved.deadline != null)
                return clarify("Pastikan durasi dan tenggat sebelum menggeser tugas ke besok.")
            val (keep, move) = restored.tasks.partition { it.required || it.fixed != null || it.weight >= 5 }
            return present(restored.copy(tasks = keep, tomorrow = saved.tomorrow + move), false, true)
        }
        // Only defer tasks the last successful solver actually left out.
        if (Regex("""^(?:tolong )?(?:jika|kalau|bila) waktu(?:nya)? (?:kurang|tidak cukup),? (?:pindahkan|geser|tunda) (?:pekerjaan|tugas)(?: yang (?:bisa ditunda|tidak muat|tersisa))? (?:ke |hingga )?besok[.!?]*$""").matches(text)) {
            val plan = previous ?: return clarify("Agenda mana yang ingin disesuaikan?")
            if (plan.starts.isEmpty() || plan.day == "besok" || plan.ranking || plan.tasks.any { it.minutes == null })
                return clarify("Perlu jadwal hari ini dengan durasi dan alokasi waktu yang jelas.")
            val (kept, moved) = plan.tasks.partition { it.label in plan.starts }
            if (moved.isEmpty()) return Turn("Semua tugas muat. Agenda tetap.")
            if (moved.any { it.required || it.fixed != null }) return clarify("Ada tugas wajib atau berjam tetap yang belum muat.")
            return present(plan.copy(tasks = kept, tomorrow = plan.tomorrow + moved, focus = null), false, true)
        }
        if (Regex("""\b(?:gunakan|pakai|kembalikan|kembali ke|pulihkan) (?:lagi )?(?:rencana|agenda|jadwal|draf) (?:yang )?sebelumnya[.!?]*$""").containsMatchIn(text)) {
            if (Regex("""\b(jangan|tidak|bukan|tanpa)\b""").containsMatchIn(text)) return Turn("Agenda tidak diubah.")
            val saved = undo?.takeIf { previous != null && it.scope == scope }
                ?: return clarify("Belum ada versi draf sebelumnya dalam sesi ini.")
            return Turn("Versi sebelumnya dipulihkan.\n" + saved.response.removePrefix("Versi sebelumnya dipulihkan.\n"), next = saved.draft)
        }
        val reference = ordinal.find(text)
        if (previous != null && reference != null) {
            if (ordinal.findAll(text).count() > 1) return clarify("Pilih satu nomor tugas untuk diubah.")
            val task = previous.tasks.getOrNull(taskIndex(reference)) ?: return clarify("Nomor tugas tidak ditemukan. Sebutkan namanya.")
            val action = text.split(Regex("""[.!?;]|\btapi\b""")).first { reference.value in it }
            if (Regex("""\b(hapus|batal\w*|coret|buang|hentikan)\b""").containsMatchIn(action)) {
                if (Regex("""\b(jangan|tidak|bukan|usah|tanpa)\b""").containsMatchIn(action))
                    return clarify("Tugas tetap ada. Perubahan apa yang dimaksud?")
                text = "hapus " + task.label
            } else text = text.replace(reference.value, task.label)
        }
        if (previous != null && "besok" in text && Regex("""\b(?:pindah|geser|tunda|undur)\w*\b""").containsMatchIn(text)) {
            val moved = DraftReasoning.defer(previous, text) ?: return clarify(
                "Pilih satu tugas bebas tanpa jam tetap untuk besok. Sebutkan namanya dan pastikan durasinya jelas.")
            return present(moved, compare = false, explain = false)
        }
        if (previous != null && "yang tadi" in text && Regex("pindah|geser|mundur").containsMatchIn(text)) {
            if (previous.focus == null) return clarify("Tugas mana yang ingin dipindahkan?")
            if (!duration.containsMatchIn(text))
                return clarify("Tugas " + previous.focus + " tetap ada. Berapa menit pergeserannya?")
            text = previous.focus + " mundur " + duration.find(text)!!.value
        }
        val boundary = deadlinePattern.find(text)
        val inferred = boundary != null && duration.findAll(text).take(2).count() >= 2
        val planOnly = DraftReasoning.preview(raw)
        if (planOnly != null && !request.containsMatchIn(text) && !inferred)
            return Turn(if (previous == null) planOnly else planOnly +
                "\nRisiko agenda: waktu perpindahan belum dihitung. Periksa benturan sebelum membuat acara.")
        if (previous != null && Regex("""^(?:tolong )?batal(?:kan)? (?:draf|agenda|jadwal|yang tadi)\b""").containsMatchIn(text))
            return Turn("Draf agenda dibatalkan. Tugas lain tidak berubah.", outcome = Outcome.CANCELLED)
        val ranking = Regex("""\b(paling penting|urutan prioritas|tanpa jadwal|jangan (?:buat|susun) jadwal)\b""").containsMatchIn(text)
        val preview = Regex("""jangan (?:jalan|laku|eksekusi)|(?:lihat|tampilkan) (?:dulu )?rencana""").containsMatchIn(text)
        val fresh = inferred || request.containsMatchIn(text) && !ranking && !preview
        val mentionsTask = previous?.tasks?.any {
            Regex("""\b""" + Regex.escape(it.label) + """(?:nya)?\b""").containsMatchIn(text)
        } == true
        val explain = Regex("""^(kenapa|mengapa)(\??$|.*\b(agenda|jadwal|dipilih|ditunda|prioritas)\b)""").containsMatchIn(text)
        val standaloneTime = duration.matches(text)
        val follow = previous != null && (ranking || explain || standaloneTime || boundary != null ||
            text.startsWith("bandingkan") && ("pilihan" in text || "tadi" in text) ||
            text.contains("prioritaskan yang wajib") ||
            duration.containsMatchIn(text) && (previous.tasks.isEmpty() ||
                Regex("""\b(tambah\w*|tinggal|sisa\w*|waktu\w*)\b""").containsMatchIn(text)) ||
            Regex("""^(bandingkan (?:alternatif|agenda|rencana)|alternatif\??$|kembali ke (?:agenda|draf)|lihat agenda|tambah(?:kan)? )""").containsMatchIn(text) ||
            mentionsTask && (attribute.containsMatchIn(text) || duration.containsMatchIn(text) ||
                Regex("""^(hapus |coret |buang )""").containsMatchIn(text)))
        if (!fresh && !follow && !preview && !(ranking && request.containsMatchIn(text))) return null
        if (Regex("""\b(jangan|tidak usah|gak usah)\b""").containsMatchIn(text) && !ranking && !preview) return Turn("Agenda tidak diubah.")
        val base = if (fresh) Draft() else previous ?: Draft()
        val deadline = if (boundary == null) base.deadline else {
            val h = boundary.groupValues[1].toInt()
            val m = boundary.groupValues[2].toIntOrNull() ?: 0
            if (h !in 0..23 || m !in 0..59 || deadlinePattern.findAll(text).count() != 1)
                return clarify("Berikan satu batas waktu, misalnya pukul 16:30.")
            text = text.replace(boundary.value, "").trim()
            h * 60 + m
        }
        val day = when {
            "besok" in text -> "besok"
            "hari ini" in text -> "hari ini"
            else -> base.day
        }
        if (text.contains('|') || Regex("""\d[.,]\d|-\d|atau\s+\d""").containsMatchIn(text))
            return clarify("Gunakan satu durasi dalam menit penuh untuk tiap tugas dan waktu tersedia.")
        val tasks = base.tasks.toMutableList()
        var budget = base.budget
        val awaiting = tasks.indexOfFirst { it.minutes == null }
        val fillsTask = standaloneTime && budget != null && awaiting >= 0
        var specified = false
        val changed = mutableSetOf<String>()
        val clauses = text.replace(Regex("""[,;]\s+(?:dan|sama)\s+"""), ",").split(Regex("""[,;.!?\n]+|\s+(?:dan|sama|lalu)\s+"""))
        for (part in clauses) {
            var clause = part.trim()
            if (clause.isBlank() || clause.startsWith("bandingkan") || clause.startsWith("jelaskan") ||
                clause.startsWith("prioritaskan yang wajib") || clause.startsWith("kalau waktunya tidak cukup")) continue
            val existing = tasks.filter { Regex("""\b""" + Regex.escape(it.label) + """(?:nya)?\b""").containsMatchIn(clause) }
            if (existing.size > 1 && attribute.containsMatchIn(clause))
                return clarify("Sebutkan perubahan tiap tugas secara terpisah.")
            val mentioned = existing.singleOrNull()
            if (mentioned != null && Regex("""\b(mundur|geser|maju|undur\w*)\b""").containsMatchIn(clause)) {
                val shift = duration.findAll(clause).singleOrNull()?.let(::minutes)
                    ?: return clarify("Bergeser berapa menit?")
                val original = base.starts[mentioned.label] ?: return clarify("Waktu mulai sebelumnya belum pasti. Kapan tugas ini dimulai?")
                if (shift !in 1..1440) return clarify("Pergeseran harus antara 1 dan 1.440 menit.")
                if (!changed.add(mentioned.label)) return clarify("Pilih satu perubahan waktu untuk " + mentioned.label + ".")
                tasks[tasks.indexOf(mentioned)] = mentioned.copy(fixed = original + if ("maju" in clause) -shift else shift)
                continue
            }
            if (mentioned != null && Regex("""\b(?:selesai|dikerjakan|kerjakan|harus|wajib)\s+(?:lebih )?dulu\b""").containsMatchIn(clause)) {
                tasks[tasks.indexOf(mentioned)] = mentioned.copy(required = true, fixed = 0)
                continue
            }
            val times = duration.findAll(clause).toList()
            if (times.size > 1) return clarify("Pisahkan waktu tersedia dan tiap tugas dengan koma.")
            val time = times.singleOrNull()?.let(::minutes)
            if (time != null && time !in 1..1440) return clarify("Durasi harus 1 sampai 1.440 menit.")
            if (time != null && fillsTask) {
                tasks[awaiting] = tasks[awaiting].copy(minutes = time)
                continue
            }
            val heading = request.containsMatchIn(clause) && Regex("""\b(?:agenda|jadwal|waktu|rencana)(?:ku|nya)?(?: lokal)?(?: selama| untuk)?$""")
                .containsMatchIn(clause.substringBefore(times.singleOrNull()?.value ?: clause).trimEnd())
            if (time != null && (heading || duration.matches(clause) || Regex("""\b(waktu\w*|tinggal|sisa\w*|luang|tersedia|punya)\b""").containsMatchIn(clause))) {
                if (specified && time != budget) return clarify("Berapa menit yang tersedia untuk seluruh agenda?")
                budget = time
                specified = true
                continue
            }
            if (request.containsMatchIn(clause) || clause.contains("paling penting")) continue
            val attrs = attribute.findAll(clause).map { it.value }.toList()
            val remove = Regex("""^(hapus|coret|buang)\b""").containsMatchIn(clause)
            val unsized = fresh && clause.startsWith("beberapa ")
            if (time == null && attrs.isEmpty() && !remove && !clause.startsWith("tambah") && !unsized) continue
            val label = mentioned?.label ?: attribute.replace(duration.replace(clause, ""), "").trim().replace(prefix, "").trim()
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
            if (base.deferred.any { it.label == label }) return clarify("Tugas $label ditunda. Pulihkan versi sebelumnya sebelum mengubahnya.")
            if (base.tomorrow.any { it.label == label }) return clarify("Tugas $label sudah ditunda ke besok. Pulihkan versi sebelumnya untuk mengubahnya.")
            if (index < 0) tasks.add(item) else tasks[index] = item
        }
        if (tasks.size + base.tomorrow.size + base.deferred.size > 24) return clarify("Maksimal 24 tugas per draf.")
        val draft = Draft(budget, tasks, ranking || base.ranking && !preview, deadline, day,
            focus = (if (changed.isEmpty()) base.focus else changed.singleOrNull())?.takeIf { label -> tasks.any { it.label == label } },
            tomorrow = base.tomorrow, deferred = base.deferred)
        if (day == "besok" && draft.tomorrow.isNotEmpty())
            return clarify("Sudah ada tugas yang ditunda ke besok. Tentukan dulu agenda yang ingin diubah.")
        return present(draft, text.startsWith("bandingkan") || text.startsWith("alternatif"), explain)
    }

    private fun present(draft: Draft, compare: Boolean, explain: Boolean): Turn {
        val result = schedule(draft, compare, explain)
        val turn = if (draft.deferred.isEmpty()) result else result.copy(reply =
            "Ditunda tanpa tanggal • " + draft.deferred.joinToString { "${it.label} (${it.minutes} menit)" } + ".\n" + result.reply)
        if (draft.tomorrow.isEmpty() || turn.next == null) return turn
        val deferred = draft.tomorrow.joinToString { "${it.label} (${it.minutes} menit)" }
        return turn.copy(reply = "Besok • belum dijadwalkan: $deferred.\n" + turn.reply)
    }

    private fun schedule(draft: Draft, compare: Boolean, explain: Boolean): Turn {
        val tasks = draft.tasks
        val budget = draft.budget
        if (tasks.isEmpty() && draft.tomorrow.isNotEmpty()) return Turn("Tidak ada tugas tersisa hari ini.", next = draft)
        fun answer(value: String) = Turn(value, next = draft, outcome = Outcome.CLARIFY)
        if (tasks.isEmpty()) return answer("Apa saja tugas dan durasinya?" + if (budget == null) " Berapa menit waktu yang tersedia?" else "")
        if (draft.ranking) return Turn("Urutan prioritas tanpa jadwal (wajib dahulu, lalu bobot tertinggi)\n" +
            tasks.sortedWith(compareByDescending<Task> { it.required }.thenByDescending { it.weight })
                .joinToString("\n") { it.label + if (it.required) " • wajib" else " • " + it.weight + "/5" }, next = draft)
        if (budget == null) return answer("Berapa menit waktu yang tersedia?")
        tasks.firstOrNull { it.minutes == null }?.let { return answer("Berapa menit untuk " + it.label + "?") }
        if (draft.deadline != null || tasks.any { it.fixed != null }) return DraftReasoning.timetable(draft)
        fun command(mode: String) = "/agenda " + budget + mode + tasks.joinToString("") {
            "; " + (if (it.required) "!" else "") + it.label + "|" + it.minutes + "|" + it.weight
        }
        val reason = if (explain || compare) "Setelah tugas wajib, aSu memilih kombinasi dengan total bobot tertinggi yang muat. Jika seri, lebih banyak tugas lalu durasi lebih singkat diutamakan.\n" else ""
        return Turn(reason + "Tugas wajib didahulukan. Bobot standar 3/5, penting 5/5, bisa nanti 1/5.\n",
            if (compare) listOf(command(" prioritas"), command(" jumlah")) else listOf(command("")), draft)
    }
}
