package com.example.asu.llm

import com.example.asu.policy.QuotedContent

/** Read-only decision before a draft, shortcut, durable preference or provider
 * can observe the turn. Quoted examples never become executable operands. */
internal object TurnModality {
    private val directive = Regex("""(?i)\b(?:pra[ -]?tinj(?:au|u|ua)|preview|simul(?:asi|si|as)(?:kan)?|(?:buat(?:kan)?|bikin|susun(?:kan)?)\s+rencana|rencanakan|rencana\s+(?:saja|aja|untuk))\b""")
    private val leading = Regex("""(?i)^(?:(?:tolong|mohon|coba|tampilkan|tunjuk(?:kan|in)|minta|lihat|kasih|buat)\b[\s,:!-]*)*$""")
    private val informative = Regex("""(?i)^(?:apa (?:itu|arti|makna)|jelaskan|terangkan|definisi)\b""")
    private val prohibition = Regex("""(?i)^(?:tolong\s+)?(?:jangan|jgn|tidak usah|gak usah|nggak usah)\s+(?:cari(?:kan)?|jalankan|eksekusi)\b""")
    private val search = Regex("""(?i)\b(?:cari(?:kan)?|pencarian|web)\b""")
    private val calculate = Regex("""(?i)\b(?:hitung\w*|berapa|jumlahkan)\b""")
    private val draft = Regex("""(?i)\b(?:draf[t]?|pesan|kirim|catat\w*)\b""")
    private val action = Regex("""(?i)\b(?:buka|atur|pasang|hapus|simpan|nyalakan|jalankan|aktifkan|ubah|salin|unduh)\b""")

    fun localReply(raw: String): String? {
        val text = raw.trim()
        val instruction = QuotedContent.mask(text)
        val example = QuotedContent.segments(text).singleOrNull()
        if (example != null && informative.containsMatchIn(instruction) && search.containsMatchIn(example.content)) {
            return "Kalimat itu meminta pencarian informasi tentang “${example.content}”. Ini penjelasan kutipan. Pencarian belum dijalankan."
        }
        val web = search.containsMatchIn(instruction)
        val math = calculate.containsMatchIn(instruction)
        val note = draft.containsMatchIn(instruction)
        val effect = web || math || note || action.containsMatchIn(instruction)
        val preview = directive.findAll(instruction).any {
            val before = instruction.take(it.range.first).trim()
            leading.matches(before) || effect ||
                Regex("""(?i)\b(?:saja|aja|dulu|doang)\b""").containsMatchIn(instruction.drop(it.range.last + 1))
        } || ConversationClauses.requestsPreview(text)
        if (!preview) {
            if (prohibition.containsMatchIn(instruction) && !math)
                return "Larangan dipertahankan. Permintaan ini tidak dijalankan."
            return null
        }
        val steps = buildList {
            if (math) add("Periksa angka dan operasi, lalu hitung secara lokal.")
            if (web) add("Pisahkan topik publik, periksa izin web dan mesin pencari, lalu periksa tautan hasil.")
            if (note && instruction.contains("pilihan",true))
                add("Pilihan draf • tinjau teks asli atau sunting isi sebelum meninjau penerima.")
            if (note) add("Susun draf lokal dari isi yang dipilih. Untuk mengirim perlu penerima dan persetujuan terpisah.")
            if (isEmpty()) add("Pastikan sasaran dan rincian, periksa izin tindakan, lalu verifikasi hasil.")
        }
        return "Pratinjau • Rencana untuk “${text.take(320)}”.\n" +
            steps.mapIndexed { i, step -> "${i + 1}. $step" }.joinToString("\n") +
            "\nBelum dijalankan. Perlu perintah langsung untuk melanjutkan."
    }
}
