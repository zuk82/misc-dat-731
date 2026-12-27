package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.prefs.ChatHistoryScope

/** Read-only planning. Persist neither the battery claim nor the resulting plan. */
internal class FocusSession(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private data class Context(val owner: ChatHistoryScope, val at: Long)
    @Volatile private var last: Context? = null
    private val charge = Regex("""\b(?:baterai|batre|batrai|daya)(?:ku|nya)? (?:tinggal |tersisa |sisa )?(\d{1,3})\s*(?:persen\b|%)""")
    private val priority = Regex("""\b(?:terpenting|(?:paling|lebih) penting|prioritas(?:kan|nya)?|fokus|utamakan|dahulukan)\b""")
    private val correction = Regex("""^(?:ralat|koreksi|eh|ubah waktunya|ternyata|sekarang)\b""")
    private val unsafe = Regex("""[/"<>@“”]|\b(?:jangan|tanpa|kecuali|kalau|jika|tidak|batal\w*|hapus\w*|kirim\w*|transfer|milik|orang|teman|dokumen|pesan|kutip\w*|jalankan|buka|ulang\w*|simpan|jadwalkan|abaikan|contoh|arti|seandainya|nanti|termux|laptop|mobil|ponsel lain)\b""")
    // Reordering an agenda is a preview. Keep the replay guard for all other verbs.
    private val reorder = Regex("""\b(?:atur|susun|urutkan) ulang (?=agenda\b|prioritas\b|jadwal\b|sisanya\b|sisa waktu\b)""")
    private fun unsafeRequest(line: String) = unsafe.containsMatchIn(reorder.replace(line, "atur "))
    private val resume = Regex("""(?:tolong |mohon |coba )?(lanjutkan|teruskan|tinjau|pulihkan|lihat|cek|ringkas|periksa)(?: dulu)? (?:tugas|pekerjaan|kerjaan)(?: saya|ku)? kemarin(?: yang (?:masih )?(?:tersisa|tertunda|belum selesai))?(?:[, .]+(?:(?:tapi|tetapi|namun) )?(?:jangan (?:ulangi|ulang)|tanpa mengulang)(?: bagian| langkah)? yang (?:sudah|telah) (?:selesai|berhasil|sukses))?(?:[, .]+(?:kalau|jika) (?:ada yang )?gagal,? (?:cari|temukan) alternatif(?:nya)?)?[.!?]?""")

    fun parse(text: String, owner: ChatHistoryScope?): BriefPlan? {
        if (text.length !in 6..320) return null
        val line = text.trim().lowercase().replace(Regex("""\s+""")," ")
        resume.matchEntire(line)?.let {
            return BriefPlan(setOf(BriefPlan.Topic.WORK), null, recoverYesterday = true,
                continueReads = it.groupValues[1] in setOf("lanjutkan","teruskan","pulihkan"))
        }
        if (unsafeRequest(line)) return null
        val continuing = correction.containsMatchIn(line) && last?.let {
            owner == it.owner && now() - it.at in 0..300000
        } == true
        val battery = charge.findAll(line).toList()
        if (battery.size > 1) return null
        val reported = battery.singleOrNull()?.groupValues?.get(1)?.toInt()
        if (reported != null && reported > 100) return null
        if (!continuing && (reported == null || !priority.containsMatchIn(line))) return null
        val raw = charge.replace(line," ").replace(Regex("""\s+""")," ")
        if ("bukan" in raw && !Regex("""\bbukan .+\b(?:ralat|koreksi|maksudku)\b""").containsMatchIn(raw)) return null
        val slot = TimeBudget.parse(raw) ?: return null
        return BriefPlan(linkedSetOf(BriefPlan.Topic.BATTERY, BriefPlan.Topic.WORK, BriefPlan.Topic.PLAN),
            slot.minutes, focus = true, reported = reported, deadline = slot.label)
    }

    fun needsTime(text: String, owner: ChatHistoryScope?): Boolean {
        if (text.length !in 6..320) return false
        val line = text.lowercase().trim()
        if (unsafeRequest(line) || !Regex("""\b(?:waktu|jam|pukul|menit|mnt|sejam)\b""").containsMatchIn(line)) return false
        return (charge.containsMatchIn(line) && priority.containsMatchIn(line) ||
            correction.containsMatchIn(line) && last?.let { owner == it.owner && now()-it.at in 0..300000 } == true) &&
            parse(text,owner) == null
    }

    fun remember(owner: ChatHistoryScope?) { last = owner?.let { Context(it, now()) } }
}
