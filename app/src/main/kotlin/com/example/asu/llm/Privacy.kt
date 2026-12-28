package com.example.asu.llm

/** Maximum payload for this turn. It can only narrow the profile consent. */
internal data class PayloadScope(
    val instruction: String, val history: Boolean, val memory: Boolean,
    val documents: Boolean, val fallback: Boolean, val local: Boolean
) {
    companion object {
        private val restrict = Regex("""(?i)\b(?:tanpa|jangan|hindari|kecuali|tidak usah|nggak usah|jangan pernah)(?: (?:ikut|ikutkan|pakai|gunakan|kirim|bawa|lampirkan|sertakan|menyertakan|memakai|membawa|mengirim|melihat|akses|membaca|melampirkan|memasukkan|memanfaatkan|isi|data|dari|juga|semua|ke))* ((?:riwayat|obrolan|percakapan|chat|konteks|memori|ingatan|lampiran|dokumen|berkas|file|fallback|cadangan|penyedia lain|layanan lain)\b(?: (?:dan|atau|maupun) (?:riwayat|obrolan|percakapan|chat|konteks|memori|ingatan|lampiran|dokumen|berkas|file)\b)*)""")
        private val onDevice = Regex("""(?i)\b(?:tetap|tinggal|simpan|biarkan|cukup|hanya)\b[^.!?;]{0,45}\bdi (?:hp|ponsel|perangkat|gawai)(?:ku| saya| ini)?\b""")
        // Resolve scope over words within each instruction, before removing payload
        // modifiers. A prohibition can precede or follow the channel it limits.
        private val device = setOf("perangkat","hp","gawai","ponsel","telepon","device","handset")
        private val remote = setOf("internet","jaringan","network","server","cloud","daring","online",
            "model","llm","bot","chatbot","api","remote","pemroses","mesin","ai","web","eksternal","keluar","luar","unggah","upload","bagikan","teruskan","provider","penyedia","dibagikan","disebarkan","sebarkan","diunggah","diteruskan","share","koneksi")
        private val limit = setOf("jangan","tanpa","dilarang","hindari","larang","stop","blokir","batasi",
            "bukan","jauhi","tolak","menolak","kecuali","cegah","pantang","tidak","tak","nggak","gak","ga","never","no","without","jgn","usah","enggak","ngga","janganlah")
        private val process = setOf("proses","olah","pemrosesan","diproses","diolah","kerjakan","jawab",
            "jalankan","gunakan","pakai","tetap","cukup","sebatas","hanya","khusus","cuma","saja","aja",
            "doang","only","batasi","biarkan","secara","mode","keep")
        private val boundaries = Regex("""[.!?;\n]""")
        private val token = Regex("""[\p{L}\p{N}]+""")
        private fun localInstruction(command: String): Boolean = boundaries.split(command).any { clause ->
            val words = token.findAll(clause).map { it.value.removeSuffix("ku") }.toSet()
            val processing = words.any(process::contains)
            val excluded = words.any(limit::contains)
            val boundary = words.any(device::contains) &&
                words.any { it.startsWith("meninggalkan") || it in setOf("keluar","keluarin","lepas","keluarkan","pergi","leave") }
            val thirdParty = "pihak" in words && words.any { it == "ketiga" || it == "lain" || it == "3" } ||
                "jarak" in words && "jauh" in words
            val confined = words.any(device::contains) && processing &&
                words.any { it in setOf("di","ke","pada","dalam","on","ini","sini") }
            val local = words.any { it in setOf("lokal","local","ondevice","offline","luring","locally") }
            confined || "sini" in words && processing && "di" in words ||
                words.any { it in setOf("rahasiakan","offline","luring") } ||
                local && (processing || words.size == 1) ||
                excluded && (words.any(remote::contains) || boundary || thirdParty ||
                    words.any { it.startsWith("kirim") || it.startsWith("mengirim") || it.startsWith("dikirim") } &&
                    words.any { it in setOf("data","pertanyaan","informasi","percakapan","konten","teks","mana","manapun","prompt") })
        }
        // Detect restrictions before stripping data-class modifiers. A ban on a
        // destination may share a verb with a ban on a data source.
        private val unclear = Regex("""\b(?:jangan|tanpa|dilarang|jgn|hindari|tidak boleh|tak boleh|bukan|nggak boleh)\b[^.!?;]*\b(?:kirim\w*|dikirim\w*|ditransfer|transfer|unggah|koneksi|akses|terhubung|bagikan|memakai|pakai|gunakan|melibatkan|libatkan|lewat|melalui|layanan)\b""")
        private val unrecognizedProvider = Regex("""\b(?:pakai|gunakan|lewat|via|hanya) (?:model|penyedia|provider|ai|llm) (?!gemini\b|groq\b)\w+""")
        private val minimal = Regex("""(?i)\b(?:hanya|cuma) (?:pesan|pertanyaan|permintaan) (?:ini|sekarang)\b""")
        // Only a single, closed language example can be data. Keep payload
        // limits on the full text even when provider selection ignores the example.
        private val language = Regex("""(?:tolong )?(?:(?:pakai|gunakan|lewat) (?:gemini|groq) (?:untuk )?)?(?:apa arti|apa makna|jelaskan|menjelaskan|terjemahkan)(?: kata| istilah| kalimat| frasa)?""")
        private fun instruction(text: String): String {
            val sample = com.example.asu.policy.QuotedContent.segments(text).singleOrNull() ?: return text
            if (!sample.closed || !language.matches(text.take(sample.start).trim())) return text
            val tail = text.drop(sample.end + 1).trim().trimEnd('.', '?', '!')
            if (tail.isNotEmpty() && !Regex("""(?:lewat|via|pakai|gunakan) (?:gemini|groq)""").matches(tail)) return text
            return com.example.asu.policy.QuotedContent.mask(text)
        }

        fun of(raw: String): PayloadScope {
            val text = raw.lowercase().replace(Regex("""\s+""")," ")
            val only = minimal.containsMatchIn(text)
            val limits = restrict.findAll(text).joinToString(" ") { it.groupValues[1] }
            fun permits(terms: String) = !only && !Regex(terms).containsMatchIn(limits)
            val history = permits("riwayat|obrolan|percakapan|chat|konteks")
            val command = instruction(text)
            val stripped = restrict.replace(command, " ")
            // Removing a data restriction must never erase a ban on transmission.
            val transferBan = Regex("""\b(?:jangan|jgn|dilarang|tanpa|tidak boleh|gak usah|nggak usah|hindari)\s+(?:pernah |sampai )?(?:(?:dikirim|kirim|ngirim|mengirim)\w*(?!\w| (?:pesan|sms|email|wa|dulu|ke [a-z]+ (?:via|lewat)))|(?:di)?(?:bagikan|sebar|unggah|upload|share)\w*)\b""")
            val ambiguous = boundaries.split(stripped).any { clause ->
                unclear.containsMatchIn(clause) &&
                    !Regex("""\b(?:gemini|groq|pesan|sms|wa|email|dulu)\b""").containsMatchIn(clause)
            }
            val local = onDevice.containsMatchIn(command) ||
                localInstruction(stripped) || ambiguous || unrecognizedProvider.containsMatchIn(command) ||
                transferBan.containsMatchIn(command) ||
                Regex("""\b(?:jangan|tanpa) (?:mengirim|kirim)(?:kan)? (?:pesan|sms|email) ke (?:server|cloud|internet)\b""").containsMatchIn(command)
            if (local) return PayloadScope(stripped,false,false,false,false,true)
            return PayloadScope(stripped, history,
                history && permits("memori|ingatan"), permits("lampiran|dokumen|berkas|file"),
                !Regex("fallback|cadangan|lain").containsMatchIn(limits), false)
        }
    }
}
