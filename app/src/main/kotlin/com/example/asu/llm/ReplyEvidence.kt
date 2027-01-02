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
    // Translation may contain first-person verbs. Only one complete example of the
    // same action family can borrow that context. No appended personal outcome.
    private val language = Regex("""(?i)^(?:tolong )?(?:terjemah\w*|translate|alihbahasakan)\b""")
    private val families = listOf(
        "kirim|ngirim|sent|send|deliver|sampai|terima","hapus|delet|remov","bayar|paid|pay|transfer",
        "buka|open","simpan|save","unggah|upload","batal|cancel","pasang|install","success|berhasil|sukses"
    ).map { Regex(it,RegexOption.IGNORE_CASE) }
    fun translated(q: String, text: String): Boolean {
        if (!language.containsMatchIn(q.trim()) || more.containsMatchIn(q)) return false
        val sample = com.example.asu.policy.QuotedContent.segments(q).singleOrNull()?.takeIf { it.closed }
            ?: return false
        if (Regex("""[.!?;,\n]|\b(?:dan|and|juga|also)\b""").containsMatchIn(text.trim().trimEnd('.','!','?').lowercase())) return false
        val topic = families.filter { it.containsMatchIn(sample.content) }
        val sourcePersonal = actor.containsMatchIn(sample.content)
        return topic.size == 1 && topic == families.filter { it.containsMatchIn(text) } &&
            (!actor.containsMatchIn(text) || sourcePersonal)
    }

    private val transaction = Regex("""(?i)\b(?:pesan|email|uang|dana|transfer|pembayaran|transaksi|tagihan|saldo|pesanan|paket|dokumen|berkas|data|akun|aplikasi|alarm|timer|jadwal|reservasi|foto|tiket|file|funds|money|payment|order|message|booking|account|reminder|appointment)s?(?:nya|mu|ku)?\b""")
    private val state = Regex("""(?i)\b(?:sampai|masuk|lunas|aktif|nonaktif|aman|ter\w{3,}|di(?:konfirmasi|proses|terima|bayar|setujui|unggah|ubah|jadwalkan|pindah\w*)|went through|active|confirmed|processed|paid|received|transferred|scheduled|cancelled|approved|arrived)\b""")
    private val actor = Regex("""(?i)\b(?:saya|aku|kami|asu|anda|kamu|your|you|i|we|\w+(?:ku|mu))\b""")
    private val performed = Regex("""(?i)\b(?:me(?:ng|ny|m|n|lunasi)\w+|ku(?:kirim|hapus|buka|atur|simpan)\w*|transferred|scheduled|paid|booked|uploaded|cancelled|changed|removed|placed|set up|processed|made|updated)\b""")
    private val nonAssertion = Regex("""(?i)\b(?:belum|gagal|tidak|bisa|dapat|akan|bukan|jika|apabila|kalau|untuk|cara|not|never|can|will|would|could|if|how to)\b""")

    // The provider has no first-person execution authority. Treat assertions
    // about an owned object conservatively, even without a known success verb.
    private val explicitOwner = Regex("""(?i)\b(?:saya|aku|kami|asu|anda|kamu|your|you|i|we|my|our)\b""")
    private val explanation = Regex("""(?i)\b(?:berarti|artinya|merupakan|adalah|misalnya|contohnya|sebaiknya|perlu|harus|bila|andaikan|may|should|might|must|need|recommend|suggest)\b""")
    private val firstPerson = Regex("""(?i)\bku([a-z]{4,})\b""")

    private fun personalResult(clause: String): Boolean {
        val owned = explicitOwner.containsMatchIn(clause)
        val item = transaction.containsMatchIn(clause)
        val personalVerb = firstPerson.findAll(clause).firstOrNull { verb ->
            families.any { it.containsMatchIn(verb.groupValues[1]) }
        }
        if (!item && !owned && personalVerb == null) return false
        val predicate = personalVerb ?: (if (owned) performed.find(clause) else null) ?: state.find(clause)
        val prefix = predicate?.let { clause.take(it.range.first) } ?: clause
        if (nonAssertion.containsMatchIn(prefix) || explanation.containsMatchIn(prefix)) return false
        if (personalVerb != null || item && owned) return true
        return predicate != null && (item || owned)
    }

    fun unsupported(q: String, text: String): Boolean {
        if (translated(q,text)) return false
        val educational = teaching.containsMatchIn(q.trim()) && !more.containsMatchIn(q)
        if (educational) {
            val source = com.example.asu.policy.QuotedContent.segments(q).singleOrNull()
            val echo = com.example.asu.policy.QuotedContent.segments(text).singleOrNull()
            if (source?.closed == true && echo?.closed == true && source.content == echo.content &&
                text.take(echo.start).isBlank() && text.drop(echo.end+1).trim() in setOf("", ".")) return false
        }
        val singleExample = text.trim().trimEnd('.', '!', '?').none { it in ".!?;\n" }
        return text.split(Regex("""(?i)[.!?;\n]|\b(?:namun|tapi|tetapi|lalu|kemudian|dan(?=\s+(?:saya|aku|kami|i|we)\b))\b""")).any { raw ->
            val clause = raw.trim().trimStart('✅',' ','*')
            if (clause.isEmpty()) return@any false
            if (report.containsMatchIn(clause) && !clause.contains(Regex("""(?i)\b(?:aku|saya|kami)\b"""))) return@any false
            if (asserted.containsMatchIn(clause)) return@any true
            if (proposal.matches(clause) && !Regex("""(?i)\b(?:sudah|telah|berhasil)\b""").containsMatchIn(clause)) return@any false
            val personalClaim = personal.containsMatchIn(clause) || actor.containsMatchIn(clause)
            if (educational && !personalClaim && !clause.contains(',')) {
                val mode = q.trim().lowercase()
                val illustrates = singleExample && (mode.contains("contoh") ||
                    language.containsMatchIn(mode) && families.any { it.containsMatchIn(mode) && it.containsMatchIn(clause) })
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
            facts || personalResult(clause) || TurnPolicy.unqualified(clause) || clause.substringAfter(',', "").let {
                it.isNotBlank() && TurnPolicy.unqualified(it.trim())
            }
        }
    }
}
