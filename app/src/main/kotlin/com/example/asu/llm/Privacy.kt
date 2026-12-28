package com.example.asu.llm

/** Maximum payload for this turn. It can only narrow the profile consent. */
internal data class PayloadScope(
    val instruction: String, val history: Boolean, val memory: Boolean,
    val documents: Boolean, val fallback: Boolean, val local: Boolean
) {
    companion object {
        private val restrict = Regex("""(?i)\b(?:tanpa|jangan|hindari|kecuali|tidak usah|nggak usah|jangan pernah)(?: (?:ikut|ikutkan|pakai|gunakan|kirim|bawa|lampirkan|sertakan|menyertakan|memakai|membawa|mengirim|melihat|akses|membaca|melampirkan|memasukkan|memanfaatkan|isi|data|dari|juga|semua|ke))* ((?:riwayat|obrolan|percakapan|chat|konteks|memori|ingatan|lampiran|dokumen|berkas|file|fallback|cadangan|penyedia lain|layanan lain)\b(?: (?:dan|atau|maupun) (?:riwayat|obrolan|percakapan|chat|konteks|memori|ingatan|lampiran|dokumen|berkas|file)\b)*)""")
        private val onDevice = Regex("""(?i)\b(?:tetap|tinggal|simpan|biarkan|cukup|hanya)\b[^.!?;]{0,45}\bdi (?:hp|ponsel|perangkat|gawai)(?:ku| saya| ini)?\b""")
        private val minimal = Regex("""(?i)\b(?:hanya|cuma) (?:pesan|pertanyaan|permintaan) (?:ini|sekarang)\b""")
        fun of(raw: String): PayloadScope {
            val text = raw.lowercase().replace(Regex("""\s+""")," ")
            val only = minimal.containsMatchIn(text)
            val limits = restrict.findAll(text).joinToString(" ") { it.groupValues[1] }
            fun permits(terms: String) = !only && !Regex(terms).containsMatchIn(limits)
            val history = permits("riwayat|obrolan|percakapan|chat|konteks")
            return PayloadScope(restrict.replace(text, " "), history,
                history && permits("memori|ingatan"), permits("lampiran|dokumen|berkas|file"),
                !Regex("fallback|cadangan|lain").containsMatchIn(limits), onDevice.containsMatchIn(text))
        }
    }
}
