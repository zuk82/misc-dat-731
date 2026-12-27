package com.example.asu.chat

import kotlinx.coroutines.*

/** A bounded local fan-out. No specialist gets an executor or a free-form instruction. */
internal data class BriefPlan(val topics: Set<Topic>, val minutes: Int?, val unclearBudget: Boolean = false,
                              val needsSubject: Boolean = false, val deadline: String? = null) {
    enum class Topic(val title: String) {
        BATTERY("Baterai"), WORK("Pekerjaan"), SHELL("Termux"), PLAN("Prioritas"), EXPERIENCE("Pengalaman")
    }

    suspend fun compose(timeout: Long = 3000, read: suspend (Topic) -> String): String = coroutineScope {
        topics.map { topic ->
            async(Dispatchers.IO) {
                try {
                    withTimeoutOrNull(timeout) { read(topic) } ?: (topic.title + " belum tersedia dalam batas waktu.")
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { topic.title + " belum dapat diperiksa." }
            }
        }.awaitAll().joinToString("\n\n")
    }

    companion object {
        private val clock = Regex("""\b(?:sebelum|paling lambat) (?:jam |pukul )?([01]?\d|2[0-3])(?::([0-5]\d))?\b""")
        private val excluded = Regex("""\b(jangan|tanpa|kecuali|tak usah|tidak perlu|nggak usah|ga usah)\b""")
        private val boundary = Regex("""[,;.!?&]|\b(lalu|kemudian|dan|tapi|serta|terus|sambil|sekalian|plus|namun)\b|(?=\b(?:tanpa|kecuali)\b)""")
        // Do not consume a command, quoted instruction, future automation or another person's data.
        private val other = Regex("""[:/@|\x60"<>]|\b(?:atau|jika|kalau|bila|bukan|jangan pernah|tidak jadi|belikan|hapus\w*|kirim\w*|bagikan|unggah|upload|bayar\w*|transfer|jalankan|eksekusi|ulangi|batal\w*|hentikan|lanjutkan|stop|instal\w*|unduh|buka\w*|pasang|ubah|tambahkan|buatkan tugas|simpan|jadwalkan|ingatkan|sembunyikan|milik|siapa|mobil|laptop|motor|jam tangan|dokumen|artikel|pesan|abaikan|lupakan|besok|nanti|sudah cek|sudah periksa)\b""")
        private val battery = Regex("""\b(?:bat(?:erai|ere|rei|rai|re|erei)(?:ku|nya)?|(?:sisa )?daya (?:hp|ponsel|perangkat))\b""")
        private val work = Regex("""\b(?:pekerjaan|kerjaan|tugas|task)(?:ku|nya)?\b""")
        private val pending = Regex("""\b(?:gagal|terhambat|belum|blm|tertunda|pending|aktif|berjalan|tersisa|sisa tugas|terhenti|terputus|mandek|nyangkut|menunggu|perlu dilanjutkan|tak selesai)\b""")
        private val result = Regex("""\b(?:hasil|status|sukses|berhasil|keluaran|gagal|tercapai)\b""")
        private val past = Regex("""\b(?:terakhir(?:ku)?|tadi|barusan|sebelumnya)\b""")
        private val priority = Regex("""\b(?:prioritas(?:nya|kan)?|urutkan|fokus|didahulukan|dahulukan|(?:susun|atur|buat) (?:ulang )?(?:agenda|rencana|jadwal))\b""")
        private val advice = Regex("""\b(?:pengalaman|langkah|tindakan)\b.*\b(?:valid|berhasil|terverifikasi)\b""")
        private val inspect = Regex("""\b(?:cek\w*|lihat|periksa|berapa|tampilkan|info|bagaimana|gimana|aman|kondisi|status|persen\w*|tinggal|sisa|ringkas\w*|rangkum)\b""")

        fun parse(raw: String): BriefPlan? {
            if (raw.length !in 6..320) return null
            val clean = raw.lowercase().trim().replace(Regex("""\s+"""), " ")
            val deadline = clock.findAll(clean).singleOrNull()
            val line = if (deadline == null) clean else clean.removeRange(deadline.range)
            if (other.containsMatchIn(line) || line.startsWith("jangan") && ',' !in line && "tapi" !in line) return null
            val parts = java.util.EnumSet.noneOf(Topic::class.java)
            val omitted = mutableSetOf<Topic>()
            var unknownShell = false
            for (clause in line.split(boundary)) {
                if (clause.isBlank()) continue
                val targets = if (excluded.containsMatchIn(clause)) omitted else parts
                if (battery.containsMatchIn(clause)) targets += Topic.BATTERY
                if ("termux" in clause) {
                    if (targets === omitted || past.containsMatchIn(clause) && result.containsMatchIn(clause))
                        targets += Topic.SHELL
                    else unknownShell = true
                }
                if (work.containsMatchIn(clause) && (pending.containsMatchIn(clause) || targets === omitted))
                    targets += Topic.WORK
                if (priority.containsMatchIn(clause)) targets += Topic.PLAN
                if (advice.containsMatchIn(clause) && past.containsMatchIn(clause)) targets += Topic.EXPERIENCE
            }
            if (unknownShell || parts.any { it in omitted } || parts.isEmpty()) return null
            val minutes = (DurationId.parse(line) ?: return null).minutes
            if (minutes != null && Topic.PLAN !in parts) return null
            if (parts == setOf(Topic.PLAN) || parts == setOf(Topic.EXPERIENCE)) return null
            if (parts == setOf(Topic.BATTERY)) {
                // Retain preference-aware responses and clarification for precise battery requests.
                if (!inspect.containsMatchIn(line) || LocalAdvice.parse(raw) != null) return null
            }
            if (deadline != null && (minutes == null || Topic.PLAN !in parts || Topic.WORK !in parts)) return null
            return BriefPlan(parts, minutes, deadline = deadline?.value)
        }
    }
}
