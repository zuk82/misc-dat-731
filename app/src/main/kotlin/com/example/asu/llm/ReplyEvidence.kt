package com.example.asu.llm

/** Provider prose never supplies an execution receipt. Interpret speech acts in
 * both directions: a requested translation is distinct from a personal status. */
internal object ReplyEvidence {
    // A status inquiry cannot create a new operation or a receipt.
    private val subject = setOf("terkirim","transfer","transfernya","pembayaran","pembayarannya","sampai")
    private val aspect = setOf("belum","sudah","udah","berhasil","gagal")
    private val vocabulary = subject + aspect + setOf("kok","kenapa","apakah","apa","masuk","pesan","pesannya","uang","uangnya","ya")
    fun statusInquiry(text: String): Boolean {
        val words = text.trim().trimEnd('?','.','!').lowercase().split(Regex("""\s+"""))
        return words.size in 2..8 && words.all { it in vocabulary } &&
            words.any { it in subject } && words.any { it in aspect } &&
            ('?' in text || words.first() in setOf("kok","kenapa","apa","apakah") || words.last()=="belum")
    }

    private val teaching = Regex("""(?i)^(?:tolong |coba )?(?:apa (?:itu|arti|makna|maksud|pengertian)|artinya|terjemah\w*|translate|jelaskan (?:arti|makna|beda\w*|perbedaan)|(?:buat\w*|bikin|beri\w*) (?:sebuah )?contoh|contoh|apa bedanya)\b""")
    private val question = Regex("""(?i)^(?:kapan|berapa|mengapa|kenapa|siapa)\b""")
    private val advice = Regex("""(?i)^(?:usul|saran|rekomendasi|tips|ide)(?:kan)?\b""")
    private val personal = Regex("""(?i)\b(?:saya|aku|kami|anda|kamu|milikmu|\w+(?:mu|ku))\b""")
    private val asserted = Regex("""(?i)\b(?:saya|aku|kami|aSu)\s+(?:(?:baru|saja|juga|tadi|telah|sudah|udah|berhasil|selesai)\s+){1,4}(?:me\w+|kirim\w*|hapus\w*|buka\w*|bayar\w*|simpan\w*|atur\w*|setel\w*|unggah\w*|ubah\w*)\b""")
    private val result = Regex("""(?i)\b(?:resmi (?:batal|aktif|terdaftar|berhasil|selesai)|(?:kini|sekarang) (?:aman|aktif|ada|tersedia)|(?:sudah |telah )?ada di (?:server|tujuan|penyimpanan)|(?:uang|dana|transfer\w*) (?:telah |sudah )?masuk|(?:barang|paket)\w* (?:telah |sudah )?sampai|pembayaran sukses|berhasil di\w+)\b""")
    private val report = Regex("""(?i)^(?:anda|kamu|pengguna) (?:bilang|mengatakan|menyebutkan|melaporkan)\b""")
    private val negative = Regex("""(?i)\b(?:belum|gagal|tidak|bukan)\s+(?:dapat |bisa )?$""")
    private val proposal = Regex("""(?i)^(?:saya|aku|kami) (?:akan|bisa|dapat) .+ (?:jika|kalau|bila) .*(?:setuju|izin|izinkan)""")
    private val more = Regex("""(?i)\b(?:lalu|kemudian|dan|setelah itu|serta|terus)\s+(?:tolong |coba )?(?:buka|kirim|bayar|hapus|pasang|unggah|jalankan)\w*""")
    fun information(q: String): Boolean {
        val line = q.trim()
        if (more.containsMatchIn(line)) return false
        if (Regex("""(?i)^(?:jelaskan|tanya|bahas|uraikan)\b.*\btanpa\b""").containsMatchIn(line) &&
            Regex("""(?i)\b(?:gemini|groq|memori|obrolan|riwayat|percakapan)\b""").containsMatchIn(line)) return true
        return teaching.containsMatchIn(line) || advice.containsMatchIn(line) ||
            question.containsMatchIn(line) && !personal.containsMatchIn(line) &&
            !Regex("""(?i)\b(?:status|terkirim|transfer|pesanan|sudah|belum|terakhir|tadi)\b""").containsMatchIn(line)
    }
    fun unsupported(q: String, text: String): Boolean {
        val educational = teaching.containsMatchIn(q.trim()) && !more.containsMatchIn(q)
        return text.split(Regex("""(?i)[.!?;\n]|\b(?:namun|tapi|tetapi|lalu|kemudian)\b""")).any { raw ->
            val clause = raw.trim().trimStart('✅',' ','*')
            if (clause.isEmpty()) return@any false
            if (report.containsMatchIn(clause) && !clause.contains(Regex("""(?i)\b(?:aku|saya|kami)\b"""))) return@any false
            if (asserted.containsMatchIn(clause)) return@any true
            if (proposal.matches(clause) && !Regex("""(?i)\b(?:sudah|telah|berhasil)\b""").containsMatchIn(clause)) return@any false
            val personalClaim = personal.containsMatchIn(clause)
            if (educational && !personalClaim && !clause.contains(',')) {
                val mode = q.trim().lowercase()
                val illustrates = mode.contains("contoh") || mode.startsWith("terjemah") || mode.startsWith("translate")
                val related = mode.split(Regex("""\W+""")).any { token ->
                    token.length >= 4 && clause.contains(token,true)
                }
                val definition = Regex("""(?i)\b(?:menandakan|menunjukkan|berarti|artinya|merupakan|adalah|berbeda|dapat|bisa)\b""")
                if (illustrates || (related || Regex("""(?i)\b(?:yang sudah|dapat di|bisa di)""").containsMatchIn(clause)) && definition.containsMatchIn(clause) ||
                    Regex("""\b(delivered|sent|received)\b""").containsMatchIn(mode) &&
                    Regex("""(?i)\b(?:sampai|terkirim|diterima)\b""").containsMatchIn(clause)) return@any false
            }
            if (question.containsMatchIn(q.trim()) && !personalClaim &&
                Regex("""\b(?:1[0-9]{3}|20[0-9]{2})\b""").containsMatchIn(clause)) return@any false
            if (Regex("""(?i)^(?:contohnya|misalnya|contoh)\s+[“"‘]""").containsMatchIn(clause) &&
                clause.last() in "”\"’" && !personalClaim) return@any false
            val facts = result.findAll(clause).any { !negative.containsMatchIn(clause.take(it.range.first)) }
            facts || TurnPolicy.unqualified(clause) || clause.substringAfter(',', "").let {
                it.isNotBlank() && TurnPolicy.unqualified(it.trim())
            }
        }
    }
}
