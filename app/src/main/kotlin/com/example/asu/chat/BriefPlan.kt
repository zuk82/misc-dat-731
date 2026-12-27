package com.example.asu.chat

import kotlinx.coroutines.*

/** A bounded local fan-out. No specialist gets an executor or a free-form instruction. */
internal data class BriefPlan(val topics: Set<Topic>, val minutes: Int?) {
    enum class Topic(val title: String) {
        BATTERY("Baterai"), WORK("Pekerjaan"), SHELL("Termux"), PLAN("Prioritas")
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
        private val span = Regex("""\b(\d{1,4}|satu|dua|setengah) (jam|menit)\b""")
        private val words = ("tolong coba mohon bantu aku saya dulu dong ya sekalian sambil lalu dan terus setelah itu " +
            "kemudian juga untuk ke depan berikutnya ini sekarang di dalam selama waktu masih punya ada " +
            "periksa cek lihat tinjau bagaimana gimana berapa status sisa daya baterai bateraiku baterainya " +
            "ponsel hp pekerjaan pekerjaanmu kerjaan tugas agenda rencana yang belum selesai tersisa tertunda aktif " +
            "terhenti apa saja belum beres daftar tampilkan rangkum ringkas prioritas prioritasnya prioritaskan " +
            "susun atur urutkan buat rekomendasikan rekomendasi fokus harus dikerjakan mana lebih dahulu " +
            "hasil job perintah termux terakhir tadi sebelumnya jelaskan benar benar-benar berhasil sudah").split(" ").toSet()
        fun parse(raw: String): BriefPlan? {
            if (raw.length !in 6..320) return null
            val line = raw.lowercase().trim().trimEnd('!', '.', '?').replace(Regex("""[,\s]+"""), " ")
                .replace(Regex("""\bsejam\b"""), "satu jam")
            val times = span.findAll(line).toList()
            val tokens = span.replace(line, "").split(" ").filter(String::isNotEmpty).toSet()
            if (tokens.any { it !in words } || times.size > 1) return null
            fun mentions(vararg candidates: String) = candidates.any(tokens::contains)
            val parts = linkedSetOf<Topic>()
            if (mentions("baterai", "bateraiku", "baterainya")) parts += Topic.BATTERY
            if (mentions("termux") && mentions("terakhir", "tadi", "sebelumnya") &&
                mentions("hasil", "status", "berhasil")) parts += Topic.SHELL
            else if ("termux" in tokens) return null
            if (mentions("pekerjaan", "tugas", "kerjaan") &&
                mentions("tertunda", "belum", "aktif", "tersisa", "terhenti")) parts += Topic.WORK
            if (mentions("prioritas", "prioritasnya", "prioritaskan", "urutkan", "fokus") ||
                mentions("susun", "atur") && mentions("agenda", "rencana")) parts += Topic.PLAN
            val minutes = times.singleOrNull()?.let {
                val unit = if (it.groupValues[2] == "jam") 60 else 1
                when (val number = it.groupValues[1]) {
                    "satu" -> unit
                    "dua" -> unit * 2
                    "setengah" -> unit / 2
                    else -> number.toInt() * unit
                }
            }
            if (minutes != null && (minutes !in 1..1440 || Topic.PLAN !in parts)) return null
            if (parts.size < 2 && parts != setOf(Topic.SHELL) && parts != setOf(Topic.WORK)) return null
            return BriefPlan(parts, minutes)
        }
    }
}
