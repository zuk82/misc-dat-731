package com.example.asu.llm

/** Restrictions intersect at each boundary. No policy grants an API key or action. */
internal object TurnPolicy {
    val providers = setOf("gemini", "groq")
    private val privateOnly = Regex("""\b(?:offline|luring|lokal (?:aja|saja|doang)|mode lokal|di perangkat sendiri|(?:hanya|cukup) (?:lokal|di (?:hp|ponsel|perangkat))|di (?:hp|ponsel|perangkat)(?: ini)? (?:aja|saja)|rahasiakan|(?:jangan|tanpa|hindari|dilarang|cabut|(?:ga|gak|nggak|tidak|tak) (?:perlu|usah|boleh))\b[^.!?;]{0,65}\b(?:internet|online|daring|cloud|server|eksternal|unggah|upload|bagikan|teruskan|kirim(?:kan)? (?:data|isi|riwayat|dokumen|berkas|file|ke luar)|mengirim data|riwayat|memori|konteks|pihak luar))\b""")
    private val provider = Regex("""\b(gemini|groq)\b""")
    private val exclude = Regex("""\b(?:jangan|tanpa|hindari|kecuali|bukan|stop|blokir|larang|cabut|(?:ga|gak|nggak|tak|tidak) (?:boleh|usah|perlu)|dilarang)\b""")
    private val correction = Regex("""\b(?:ralat|maksudku|koreksi)\b""")
    fun allowed(text: String) = allowed(PayloadScope.of(text))
    fun allowed(payload: PayloadScope): Set<String> {
        if (payload.local) return emptySet()
        val line = payload.instruction
        if (privateOnly.containsMatchIn(line)) return emptySet()
        // A trailing prohibition has no unambiguous replacement destination.
        if (Regex("""\b(?:gemini|groq)\s+(?:jangan|tidak boleh|dilarang)\b""").containsMatchIn(line)) return emptySet()
        val selected = mutableSetOf<String>()
        val denied = mutableSetOf<String>()
        val corrected = correction.split(line).last()
        val instruction = if (provider.containsMatchIn(corrected)) corrected else line
        for (clause in instruction.split(Regex("""[,;.!?]|\b(?:tapi|namun|melainkan)\b"""))) {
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
        val result = (if (selected.isEmpty()) providers else selected) - denied
        return if (!payload.fallback && result.size > 1) setOf("gemini") else result
    }

    private val effect = Regex("""\b(?:sudah|udah|telah|berhasil|sukses|selesai|beres|terkirim|terhapus|terpasang|terverifikasi|tersimpan|terjadwal|terkoneksi|terunggah|terbuka|dikirim|disimpan|dihapus|dipasang|diaktifkan|dibatalkan|completed|sent|done|successfully|deleted|opened|saved|installed|delivered)\b""",RegexOption.IGNORE_CASE)
    private val qualified = Regex("""^(?:jika|kalau|bila|contoh|andaikan|pengguna mengatakan|menurut pengguna|cara|belum|(?:saya |aku |aplikasi )?(?:tidak|belum|gagal) |if |how to )\b""",RegexOption.IGNORE_CASE)
    private val context = Regex("""(?i)\b(?:saya|aku|kami|asu|anda|kamu|tugas|file|pesan\w*|email|aplikasi|berkas|alarm|jadwal|perintah|proses|langkah|permintaan|status|data|foto|dokumen|unggah\w*|pembayaran|transfer|draf|pengaturan|akun|kontak|tautan|kirim\w*|kusalin|kubatalkan|di\w{4,}|meng\w+|mem\w+)\b""")
    private val negated = Regex("""(?i)\b(?:belum|tidak|gagal|agar|supaya)\s+(?:pernah |bisa )?$""")
    fun unsupported(text: String, prompt: String = "") = ReplyEvidence.unsupported(prompt, text)
    fun unqualified(text: String): Boolean = text.split(Regex("""[.!?;\n]|\b(?:tetapi|namun|tapi)\b""")).any {
        val clause = it.trim().trimStart('✅',' ', '*')
        if (qualified.containsMatchIn(clause)) return@any false
        effect.findAll(clause).any { marker ->
            val generic = marker.value.lowercase() in setOf("telah","sudah","udah","berhasil","sukses")
            !negated.containsMatchIn(clause.take(marker.range.first)) &&
                (!generic || marker.value.length == clause.length || context.containsMatchIn(clause))
        }
    }
    fun display(text: String, prompt: String = "") = if (unsupported(text, prompt))
        "Penyedia tidak memberikan bukti tindakan. Hasil belum dapat dipastikan. Periksa tujuan sebelum mengulang."
        else if (ReplyEvidence.translated(prompt,text)) "Terjemahan • “$text”" else text
}
