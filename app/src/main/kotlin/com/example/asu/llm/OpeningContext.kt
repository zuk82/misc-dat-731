package com.example.asu.llm

/** Separate a predicate about business hours from an imperative with an app object. */
internal object OpeningContext {
    private val meaning = Regex("""^(?:apa (?:arti|maksud)(?:nya)?|artinya apa|jelaskan (?:arti|maksud))\b.*\bbuka(?:kan|in)?\b""")
    private val hours = Regex("""\b(?:jam|waktu|jadwal|pukul) buka\b|\bbuka(?:nya)? (?:jam|pukul) (?:berapa|brp)\b|\b(?:kapan|jam berapa|pukul berapa) (?:\w+ ){0,6}buka\b""")
    private val state = Regex("""^(?:apakah |apa |apa benar )?.+ (?:sudah|udah|masih|belum|akan) buka(?:\b.*)?$""")
    private val another = Regex("""\b(?:lalu|kemudian|serta|dan|terus) (?:tolong )?(?:buka|kirim|jalankan|cari|putar)\w*\b""")

    private val range = Regex("""\bbuka (?:pukul |jam )?([01]?\d|2[0-3])[:.]([0-5]\d)\s*(?:sampai|hingga|[-–])\s*([01]?\d|2[0-3])[:.]([0-5]\d)\b""")
    private val visit = Regex("""\b(?:pukul|jam) ([01]?\d|2[0-3])[:.]([0-5]\d) (?:masih|sudah) buka\b""")

    // Handle pure questions before launching, superseding a pending chain or calling a model.
    fun reply(text: String): String? {
        if (text.length !in 4..320 || !information(text)) return null
        val line = text.trim().lowercase().replace(Regex("""\s+"""), " ")
        if (meaning.containsMatchIn(line))
            return "Perintah buka aplikasi meminta ponsel menampilkan aplikasi yang disebut. Tidak ada aplikasi yang dibuka."
        val schedule = range.findAll(line).singleOrNull()
        val time = visit.findAll(line).singleOrNull()
        if (schedule != null && time != null && schedule.range.last < time.range.first) {
            fun minute(m: MatchResult, i: Int) = 60 * m.groupValues[i].toInt() + m.groupValues[i+1].toInt()
            val start = minute(schedule,1)
            val end = minute(schedule,3)
            val at = minute(time,1)
            if (start != end) {
                val open = if (start < end) at in start until end else at >= start || at < end
                val verdict = if (open) "masuk jam buka" else "di luar jam buka"
                return "Menurut jadwal yang kamu tulis, waktu itu $verdict. Perubahan jadwal di lokasi belum diperiksa."
            }
        }
        return "Jam buka belum terverifikasi. Periksa jadwal resmi cabang dan hari yang dimaksud. Jika ada rentang jam, aku bisa mencocokkannya dengan waktu kunjungan."
    }

    fun information(input: String): Boolean {
        val s = input.trim().lowercase().replace(Regex("""\s+"""), " ")
        if ("buka" !in s || another.containsMatchIn(s)) return false
        if (meaning.containsMatchIn(s)) return true
        if (Regex("""^(?:(?:tolong|mohon|coba) )?(?:cari(?:kan)?|telusuri|kirim(?:kan)?|catat|ingatkan|buat|tulis|buka(?:kan|in)? (?!jam berapa|pukul berapa))\b""").containsMatchIn(s)) return false
        if (s.startsWith("buka aplikasi ") || s.startsWith("buka app ")) return false
        return hours.containsMatchIn(s) || state.matches(s)
    }
}
