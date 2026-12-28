package com.example.asu.llm

/** Restrictions intersect at each boundary. No policy grants an API key or action. */
internal object TurnPolicy {
    val providers = setOf("gemini", "groq")
    private val privateOnly = Regex("""\b(?:offline|luring|lokal (?:aja|saja)|(?:hanya|cukup) (?:lokal|di (?:hp|ponsel|perangkat))|di (?:hp|ponsel|perangkat)(?: ini)? (?:aja|saja)|rahasiakan|(?:jangan|tanpa|hindari|dilarang|nggak usah|gak perlu|tidak boleh)\b[^.!?;]{0,65}\b(?:internet|online|daring|cloud|server|eksternal|unggah|upload|bagikan|teruskan|kirim(?:kan)? ke luar|pihak luar))\b""")
    private val provider = Regex("""\b(gemini|groq)\b""")
    private val exclude = Regex("""\b(?:jangan|tanpa|hindari|kecuali|bukan|stop|blokir|larang|cabut|tidak boleh|gak usah|nggak usah)\b""")
    private val correction = Regex("""\b(?:ralat|maksudku|koreksi)\b""")
    fun allowed(text: String): Set<String> {
        val line = text.lowercase().replace(Regex("""\s+"""), " ")
        if (privateOnly.containsMatchIn(line)) return emptySet()
        val selected = mutableSetOf<String>()
        val denied = mutableSetOf<String>()
        for (clause in correction.split(line).last().split(Regex("""[,;.!?]|\b(?:tapi|namun|melainkan)\b"""))) {
            var start = 0
            var negative = false
            for (match in provider.findAll(clause)) {
                val prefix = clause.substring(start,match.range.first)
                negative = exclude.containsMatchIn(prefix) || negative && !Regex("""\b(?:pakai|gunakan|lewat)\b""").containsMatchIn(prefix)
                (if (negative) denied else selected).add(match.value)
                start = match.range.last + 1
            }
        }
        if (selected.size > 1) return emptySet()
        return (if (selected.isEmpty()) providers else selected) - denied
    }

    private val effect = Regex("""\b(?:sudah|telah|berhasil|sukses|selesai|beres|terkirim|terhapus|terpasang|terverifikasi|completed|sent|done|successfully|deleted|opened)\b""",RegexOption.IGNORE_CASE)
    private val qualified = Regex("""^(?:jika|kalau|bila|contoh|andaikan|pengguna mengatakan|menurut pengguna|cara|belum|(?:saya |aku |aplikasi )?(?:tidak|belum|gagal) |if |how to )\b""",RegexOption.IGNORE_CASE)
    fun unsupported(text: String): Boolean = text.split(Regex("""[.!?;\n]|\b(?:tetapi|namun|tapi)\b""")).any {
        val clause = it.trim().trimStart('✅',' ', '*')
        effect.containsMatchIn(clause) && !qualified.containsMatchIn(clause)
    }
    fun display(text: String) = if (unsupported(text))
        "Penyedia tidak memberikan bukti tindakan. Hasil belum dapat dipastikan. Periksa tujuan sebelum mengulang."
        else text
}
