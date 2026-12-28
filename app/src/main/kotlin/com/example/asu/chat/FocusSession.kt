package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.llm.GoalFrame

/** Read-only planning. Persist neither the battery claim nor the resulting plan. */
internal class FocusSession(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private data class Context(val owner: ChatHistoryScope, val at: Long, val topics: Set<BriefPlan.Topic>?)
    @Volatile private var last: Context? = null
    private data class Choice(val owner: ChatHistoryScope, val at: Long, val options: List<BriefPlan>)
    @Volatile private var pending: Choice? = null
    private val ordinal = Regex("""(?i)(?:ambil |pakai |pilih )?(?:yang )?(pertama|kedua)(?: saja| aja)?[.!]?""")
    private val either = Regex("""(?i)\b(?:hingga|sampai) (?:jam |pukul )?((?:[01]?\d|2[0-3])[:.][0-5]\d) atau (?:jam |pukul )?((?:[01]?\d|2[0-3])[:.][0-5]\d)\b""")
    fun choice(text: String, owner: ChatHistoryScope?): BriefPlan? {
        val saved = pending ?: return null
        if (saved.owner != owner || now()-saved.at !in 0..300000) return null
        val index = ordinal.matchEntire(text.trim())?.groupValues?.get(1) ?: return null
        return saved.options[if (index.equals("pertama",true)) 0 else 1]
    }
    @Synchronized fun beginTurn(text: String, owner: ChatHistoryScope?): BriefPlan? {
        val result = choice(text,owner)
        pending = null
        if (owner == null || !needsTime(text,owner)) return result
        val match = either.findAll(text).singleOrNull() ?: return result
        val plans = match.groupValues.drop(1).map { end ->
            parse(text.replaceRange(match.range,"hingga $end"),owner)?.takeIf { it.focus && it.deadline != null }
                ?: return result
        }
        if (plans.distinct().size == 2) pending = Choice(owner,now(),plans)
        return result
    }
    private val charge = Regex("""\b(?:baterai|batre|batrai|daya)(?:ku|nya)? (?:tinggal |tersisa |sisa )?(\d{1,3})\s*(?:persen\b|%)""")
    private val priority = Regex("""\b(?:terpenting|(?:paling|lebih) penting|prioritas(?:kan|nya)?|fokus|utamakan|(?:di)?dahulukan|(?:dikerjakan|dikerjain|digarap|diselesaikan) (?:dulu|terlebih dahulu))\b""")
    private val correction = Regex("""^(?:ralat|koreksi|eh|ubah waktunya|ternyata|sekarang|maksudku|maksud saya|revisi|(?:ubah|ganti) (?:durasi|waktu)(?:nya)?|(?:waktu|durasi)(?:ku|nya)? (?:tinggal|jadi|tersisa))\b""")
    private val unsafe = Regex("""[/"<>@“”]|\b(?:bukan perintah|tidak usah|jangan|tanpa|kecuali|jelaskan|mengapa|definisi|misalnya|andaikan|andai|seandainya|simpan|ingatkan|ingat|selalu|setiap|biasanya|terjemahkan|buatkan|tambahkan|tambah|buat|hubungi|telepon|putar|tonton|belikan|unduh|pasang|unggah|cek|periksa|status|lihat|bandingkan|batalkan|ubah tugas|ganti tugas|kalau|jika|tidak|batal\w*|hapus\w*|kirim\w*|transfer|milik|orang|teman|dokumen|pesan|kutip\w*|jalankan|buka|ulang\w*|jadwalkan|abaikan|contoh|arti|nanti|termux|laptop|mobil|ponsel lain)\b""")
    // Reordering an agenda is a preview. Keep the replay guard for all other verbs.
    private val reorder = Regex("""\b(?:atur|susun|urutkan) ulang (?=agenda\b|prioritas\b|jadwal\b|sisanya\b|sisa waktu\b)""")
    private val previewOnly = Regex("""(?:,? dan|,)? (?:jangan (?:jadwalkan|jalankan)(?: apa pun| apapun)?|tanpa (?:penjadwalan|eksekusi))[.!]?$""")
    private val reviewCue = Regex("""\b(?:cek|periksa|lihat) (?=(?:tugas|pekerjaan|kerjaan|baterai)(?:ku| saya)?(?:[, .]|$))""")
    private fun unsafeRequest(line: String): Boolean {
        val preview = previewOnly.replace(line, "")
        val scoped = preview.replace(Regex("""\bbuat (?=(?:prioritas|fokus) (?:agenda|kerjaan|tugas)\b)"""), "untuk ")
        return unsafe.containsMatchIn(reorder.replace(reviewCue.replace(scoped,""), "atur "))
    }
    private val resume = Regex("""(?:tolong |mohon |coba )?(lanjutkan|teruskan|tinjau|pulihkan|lihat|cek|ringkas|periksa)(?: dulu)? (?:tugas|pekerjaan|kerjaan)(?: saya|ku)? kemarin(?: yang (?:masih )?(?:tersisa|tertunda|belum selesai))?(?:[, .]+(?:(?:tapi|tetapi|namun) )?(?:jangan (?:ulangi|ulang)|tanpa mengulang)(?: bagian| langkah)? yang (?:(?:sudah|telah) )?(?:selesai|berhasil|sukses))?(?:[, .]+(?:kalau|jika) (?:ada yang )?gagal,? (?:cari|temukan) alternatif(?:nya)?)?[.!?]?""")

    // Flexible ordering is for read-only review. Explicit continuation above
    // retains its own grammar and can never be inferred from these tokens.
    private val work = setOf("tugas","kerjaan","pekerjaan","tugasku","kerjaanku","pekerjaanku")
    private val query = setOf("apa","mana","berapa","cek","tinjau","rekap","rangkum","lihat",
        "ringkas","periksa","tampilkan","sebutkan","daftar","tunjukkan")
    private val modifiers = setOf("kemarin","yang","masih","belum","selesai","tertunda","beres","tuntas",
        "rampung","sisa","tersisa","saja","aja","tolong","saya","aku","dari","boleh","mohon","dulu","dong")
    private fun reviewOnly(line: String): Boolean {
        val words = line.trimEnd('?', '.', '!').split(Regex("[, ]+"))
        if (words.count { it == "kemarin" } != 1 || words.count { it in work } != 1 ||
            words.none { it in query }) return false
        return words.withIndex().all { (i,word) ->
            when (word) {
                "selesai","beres","tuntas","rampung" -> words.getOrNull(i-1) == "belum"
                else -> word in work || word in query || word in modifiers
            }
        }
    }

    // A priority preview can use the observed battery without requiring the
    // user to supply an estimate. Do not consume unrelated edits or commands.
    // Explicit inspections own their status filters and independent clauses,
    // even when a following planning clause has ambiguous durations.
    private val inspection = Regex("""\b(?:periksa|tinjau|rangkum|cek|lihat|rekap|tampilkan)\b""")
    private fun preview(line: String) = priority.containsMatchIn(line) &&
        (charge.containsMatchIn(line) || !inspection.containsMatchIn(line)) &&
        (charge.containsMatchIn(line) || Regex("""\b(?:waktu\w*|durasi\w*|luang|selama|tersedia|tugas\w*|kerjaan\w*|pekerjaan\w*|agenda|wajib|prioritas\w*)\b""").containsMatchIn(line))

    fun parse(text: String, owner: ChatHistoryScope?): BriefPlan? {
        if (text.length !in 6..320) return null
        val line = text.trim().lowercase().replace(Regex("""\s+""")," ")
        val guarded = PowerRecovery.split(line)
        resume.matchEntire(guarded?.second ?: line)?.let {
            if (guarded != null && it.groupValues[1] !in setOf("lanjutkan","teruskan","pulihkan")) return null
            return BriefPlan(setOf(BriefPlan.Topic.WORK), null, recoverYesterday = true,
                powerRecovery = guarded?.first, continueReads = it.groupValues[1] in setOf("lanjutkan","teruskan","pulihkan"))
        }
        val audit = Regex("""(?:status|hasil|apakah|benarkah|bilang|katakan|anggap|nyatakan)\b""")
        if (audit.containsMatchIn(line) && Regex("""\b(?:pengiriman|pekerjaan|tugas|transaksi) kemarin\b""").containsMatchIn(line) &&
            Regex("""\b(?:sukses|pasti|berhasil|bukti|terkirim)\b""").containsMatchIn(line) &&
            !Regex("""[“”"]|\b(?:milik|punya|jangan|teman|contoh|kutip|orang)\b""").containsMatchIn(line))
            return BriefPlan(setOf(BriefPlan.Topic.WORK),null,recoverYesterday = true)
        val review = line.replace(Regex("""[, ]+(?:cari|temukan) (?:cara lain|alternatif)(?:nya)? (?:jika|kalau) gagal[.!]?$"""),"")
        if (reviewOnly(review)) return BriefPlan(setOf(BriefPlan.Topic.WORK), null, recoverYesterday = true)
        if (unsafeRequest(line)) return null
        val previous = last
        val continuing = correction.containsMatchIn(line) && previous?.let {
            owner == it.owner && now() - it.at in 0..300000
        } == true
        val battery = charge.findAll(line).toList()
        if (battery.size > 1) return null
        val reported = battery.singleOrNull()?.groupValues?.get(1)?.toInt()
        if (reported != null && reported > 100) return null
        if (!continuing && !preview(line)) return null
        val raw = charge.replace(line," ").replace(Regex("""\s+""")," ")
        if ("bukan" in raw && !(continuing && Regex("""\bbukan (?:itu|tadi)[, ]+(?:jadi|maksudku|ralat)\b""").containsMatchIn(raw)) && !Regex("""\bbukan .+\b(?:ralat|koreksi|maksudku)\b""").containsMatchIn(raw)) return null
        val slot = TimeBudget.parse(raw) ?: return null
        // A bounded brief names its own sources. A generic focus preview
        // retains the existing defaults. Never inherit measured values.
        if (!continuing && reported == null) {
            BriefPlan.parse(text)?.takeIf { BriefPlan.Topic.PLAN in it.topics &&
                it.minutes == slot.minutes }?.let { return it.copy(focus = true, deadline = slot.label) }
        }
        val topics = previous?.topics?.takeIf { continuing && reported == null }
            ?: linkedSetOf(BriefPlan.Topic.BATTERY, BriefPlan.Topic.WORK, BriefPlan.Topic.PLAN)
        return BriefPlan(topics,
            slot.minutes, focus = true, reported = reported, deadline = slot.label)
    }

    fun timeQuestion(text: String): String {
        val options = either
            .findAll(text).singleOrNull()
        if (options != null) return "Pilih waktu selesai • ${options.groupValues[1]} atau ${options.groupValues[2]}? Draf tetap."
        return "Pilih satu durasi dalam menit penuh atau satu rentang waktu yang jelas. Draf tetap."
    }

    fun needsTime(text: String, owner: ChatHistoryScope?): Boolean {
        if (text.length !in 6..320) return false
        val line = text.lowercase().trim()
        if (unsafeRequest(line) || !Regex("""\b(?:waktu|jam|pukul|menit|mnt|sejam|\d{1,2}[:.]\d{2})\b""").containsMatchIn(line)) return false
        return (preview(line) ||
            correction.containsMatchIn(line) && last?.let { owner == it.owner && now()-it.at in 0..300000 } == true) &&
            parse(text,owner) == null
    }

    /** Only a bare correction may inherit a live focus budget. Explicit timer
     * references, guarded edits and compound turns stay with the local graph. */
    fun budgetCorrection(frame: GoalFrame, owner: ChatHistoryScope?): BriefPlan? {
        val task = frame.tasks.singleOrNull() ?: return null
        if (frame.planOnly || task.op != GoalFrame.Op.REPLACE || task.reference != "previous" ||
            task.denied || task.exception || task.condition.isNotEmpty()) return null
        return parse(frame.objective,owner)?.takeIf { it.focus }
    }

    fun remember(owner: ChatHistoryScope?, topics: Set<BriefPlan.Topic>? = null) {
        last = owner?.let { Context(it, now(), topics?.toSet()) }
    }
}
