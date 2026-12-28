package com.example.asu.chat

import com.example.asu.llm.GoalFrame
import com.example.asu.llm.StatusClauses
import com.example.asu.llm.GoalFrame.Op
import kotlinx.coroutines.*

/** A bounded local fan-out. No specialist gets an executor or a free-form instruction. */
internal data class BriefPlan(val topics: Set<Topic>, val minutes: Int?, val unclearBudget: Boolean = false,
                              val needsSubject: Boolean = false, val deadline: String? = null,
                              val filters: Set<WorkFilter> = setOf(WorkFilter.ALL), val yesterday: Boolean = false,
                              val recoverYesterday: Boolean = false, val continueReads: Boolean = false, val focus: Boolean = false, val reported: Int? = null,
                              val powerRecovery: PowerRecovery? = null) {
    enum class Topic(val title: String) {
        BATTERY("Baterai"), WORK("Pekerjaan"), SHELL("Termux"), PLAN("Prioritas"), EXPERIENCE("Pengalaman")
    }

    suspend fun compose(timeout: Long = 3000, read: suspend (Topic) -> String): String = coroutineScope {
        topics.map { topic ->
            async(Dispatchers.IO) {
                try {
                    withTimeoutOrNull(timeout) { read(topic) } ?: (topic.title + " belum tersedia dalam batas waktu.")
                } catch (e: CancellationException) {
                    // An upstream read may cancel its own request. Parent cancellation
                    // still stops the entire report and suppresses delivery.
                    currentCoroutineContext().ensureActive()
                    topic.title + " dibatalkan. Bagian lain tetap diperiksa."
                }
                catch (_: Exception) { topic.title + " belum dapat diperiksa." }
            }
        }.awaitAll().joinToString("\n\n")
    }

    companion object {
        private val clock = Regex("""\b(?:sebelum|paling lambat) (?:jam |pukul )?([01]?\d|2[0-3])(?::([0-5]\d))?\b""")
        private val excluded = Regex("""\b(jangan|tanpa|kecuali|lewati|skip|(?:tak|tidak|nggak|enggak|gak|ga) (?:usah|perlu))\b""")
        private val boundary = Regex("""[,;.!?&]|\b(lalu|kemudian|dan|tapi|serta|terus|sambil|sekalian|plus|namun|beserta|sekaligus|sama)\b|(?=\b(?:tanpa|kecuali)\b)""")
        // Do not consume a command, quoted instruction, future automation or another person's data.
        private val other = Regex("""[:/@|\x60"<>]|\b(?:atau|jika|kalau|bila|andai|seandainya|kapan|contoh|arti|sinonim|istilah|cara|kutipkan|terjemahkan|punya teman|teman saya|bukan|jangan pernah|tidak jadi|belikan|hapus\w*|kirim\w*|bagikan|unggah|upload|bayar\w*|transfer|jalankan|eksekusi|ulangi|batal\w*|hentikan|lanjutkan|stop|instal\w*|unduh|buka\w*|pasang|ubah|tambahkan|buatkan tugas|simpan|jadwalkan|ingatkan|sembunyikan|milik|siapa|mobil|laptop|motor|sepeda|headset|kamera|tablet|jam tangan|jam pintar|dokumen|artikel|pesan|abaikan|lupakan|besok|nanti|sudah cek|sudah periksa)\b""")
        private val battery = Regex("""\b(?:bat(?:erai|ere|rei|rai|re|erei)(?:ku|nya)?|(?:sisa )?daya (?:hp|ponsel|perangkat)(?:ku|nya)?)\b""")
        private val work = Regex("""\b(?:pekerjaan|kerjaan|tugas|task)(?:ku|nya)?\b""")
        private val pending = Regex("""\b(?:macet|antre|antri|tersendat|menggantung|terbengkalai|tertahan|diproses|gagal|terhambat|nunggu|butuh persetujuan|lagi jalan|belum|blm|tertunda|pending|aktif|berjalan|tersisa|sisa tugas|terhenti|terputus|mandek|nyangkut|menunggu|perlu dilanjutkan|tak selesai)\b""")
        private val result = Regex("""\b(?:hasil|status|sukses|berhasil|keluaran|gagal|tercapai)\b""")
        private val past = Regex("""\b(?:terakhir(?:ku)?|tadi|barusan|sebelumnya)\b""")
        private val priority = Regex("""\b(?:prioritas(?:nya|kan)?|urutkan|fokus|didahulukan|dahulukan|(?:susun|atur|buat|bikin) (?:ulang )?(?:agenda|rencana|jadwal))\b""")
        private val advice = Regex("""\b(?:pengalaman|langkah|tindakan)\b.*\b(?:valid|berhasil|terverifikasi)\b""")
        private val inspect = Regex("""\b(?:cek\w*|lihat|periksa|berapa|brp|tampilkan|info|bagaimana|gimana|aman|kondisi|status|persen\w*|tinggal|sisa|ringkas\w*|rangkum)\b""")

        // An experience request can look like a mandatory tool ("gunakan …").
        // Transfer only a closed, read-only report. Keep unknown siblings and
        // explicit app requirements in the coordinator, including their holds.
        private val experience = Regex("""(?:gunakan|lihat|periksa|tampilkan) (?:pengalaman|langkah|tindakan) (?:terakhir|sebelumnya)(?: yang)?(?: masih)? (?:valid|berhasil|terverifikasi)""")
        fun coversRemainder(frame: GoalFrame): Boolean {
            if (frame.planOnly || frame.tasks.none { it.op == Op.OTHER }) return false
            if (frame.tasks.any { it.denied || it.exception || it.condition.isNotEmpty() ||
                    it.op !in setOf(Op.POWER, Op.WORK, Op.SHELL_STATUS, Op.OTHER) }) return false
            val plan = parse(frame.objective) ?: return false
            return frame.tasks.all { task ->
                when (task.op) {
                    Op.WORK -> Topic.WORK in plan.topics
                    Op.SHELL_STATUS -> Topic.SHELL in plan.topics
                    Op.POWER -> Topic.BATTERY in plan.topics
                    Op.OTHER -> with(task.value.lowercase()) {
                        Topic.EXPERIENCE in plan.topics && experience.matches(this) ||
                            Topic.SHELL in plan.topics && StatusClauses.isResult(this)
                    }
                    else -> false
                }
            }
        }

        fun parse(raw: String): BriefPlan? {
            if (raw.length !in 6..320) return null
            val clean = raw.lowercase().trim().replace(Regex("""\s+"""), " ")
            val scoped = clean.replace(Regex("""\babaikan (?=(?:tugas|pekerjaan|kerjaan|baterai|termux)\b)"""), "lewati ")
            .replace(Regex(""",\s*bukan (?=(?:baterai|batre|daya |tugas|pekerjaan|kerjaan|termux))"""), ", tanpa ")
            val deadline = clock.findAll(scoped).singleOrNull()
            val line = if (deadline == null) scoped else scoped.removeRange(deadline.range)
            if (Regex("""\b(?:seandainya|andaikan|misalnya|hipotesis)\b""").containsMatchIn(line)) return null
            if (other.containsMatchIn(line)) return null
            val parts = java.util.EnumSet.noneOf(Topic::class.java)
            val omitted = mutableSetOf<Topic>()
            var unknownShell = false
            var yesterday = false
            val filters = linkedSetOf<WorkFilter>()
            var correcting = false
            // A negated list stays negated across conjunctions. Only a contrast
            // or a new, explicitly requested clause can reopen inspection.
            var negative = false
            var offset = 0
            for (separator in boundary.findAll(line).toList() + listOf(null)) {
                val clause = line.substring(offset, separator?.range?.first ?: line.length).trim()
                offset = separator?.let { it.range.last + 1 } ?: line.length
                negative = negative || excluded.containsMatchIn(clause)
                val targets = if (negative) omitted else parts
                if (separator?.value in setOf("tapi", "namun") ||
                    (separator?.value in setOf("dan", "lalu", "kemudian") &&
                        Regex("""^(?:cek\w*|periksa|rangkum|tampilkan|ringkas)\b""").containsMatchIn(line.substring(offset).trimStart()) &&
                        Regex("""^(?:tolong )?(?:skip|lewati)\b""").containsMatchIn(clause)) ||
                    separator?.value in setOf(",", ";", ".") &&
                    Regex("""^(?:cek\w*|lihat|periksa|ringkas|rangkum|tampilkan|cukup|tolong)\b""")
                        .containsMatchIn(line.substring(offset).trimStart())) negative = false
                if (clause.isBlank()) continue
                if ("kemarin" in clause) {
                    // Never substitute today's readings for a dated request.
                    if ("termux" !in clause || battery.containsMatchIn(clause) || work.containsMatchIn(clause)) return null
                    yesterday = true
                }
                if (battery.containsMatchIn(clause)) targets += Topic.BATTERY
                if ("termux" in clause) {
                    if (targets === omitted || (past.containsMatchIn(clause) || "kemarin" in clause) && result.containsMatchIn(clause))
                        targets += Topic.SHELL
                    else unknownShell = true
                }
                if (Regex("""\b(?:ralat|koreksi|maksudku)\b""").containsMatchIn(clause)) correcting = true
                val explicitWork = work.containsMatchIn(clause) && (pending.containsMatchIn(clause) || targets === omitted ||
                    (Topic.BATTERY in parts && inspect.containsMatchIn(line) &&
                        Regex("""(?:pekerjaan|kerjaan|tugas)(?:ku| saya| aku)?""").matches(clause)))
                val moreWork = Topic.WORK in parts && "termux" !in clause && !battery.containsMatchIn(clause) &&
                    Regex("""^(?:(?:cek|lihat|periksa|tampilkan|rangkum) )?(?:juga )?yang """).containsMatchIn(clause)
                if (explicitWork || moreWork) {
                    targets += Topic.WORK
                    if (targets === parts) {
                        val requested = WorkFilter.matches(clause)
                        if (correcting && requested.isNotEmpty()) filters.clear()
                        filters.addAll(requested)
                        correcting = false
                    }
                }
                if (priority.containsMatchIn(clause)) targets += Topic.PLAN
                if (advice.containsMatchIn(clause) && past.containsMatchIn(clause)) targets += Topic.EXPERIENCE
            }
            if (unknownShell || parts.any { it in omitted } || parts.isEmpty()) return null
            val minutes = (DurationId.parse(TimeBudget.normalized(line) ?: return null) ?: return null).minutes
            if (minutes != null && Topic.PLAN !in parts) return null
            if (parts == setOf(Topic.PLAN) || parts == setOf(Topic.EXPERIENCE)) return null
            if (parts == setOf(Topic.BATTERY)) {
                // Retain preference-aware responses and clarification for precise battery requests.
                if (!inspect.containsMatchIn(line) || LocalAdvice.parse(raw) != null) return null
            }
            if (deadline != null && (minutes == null || Topic.PLAN !in parts)) return null
            return BriefPlan(parts, minutes, deadline = deadline?.value, filters = filters.ifEmpty { setOf(WorkFilter.ALL) }, yesterday = yesterday)
        }
    }
}
