package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.prefs.ChatHistoryScope

/** Read-only planning. Persist neither the battery claim nor the resulting plan. */
internal class FocusSession(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private data class Context(val owner: ChatHistoryScope, val at: Long)
    @Volatile private var last: Context? = null
    private val duration = Regex("""\b(satu|setengah|\d{1,4})\s*(jam|menit|mnt)\b""")
    private val charge = Regex("""\b(?:baterai|batre|batrai|daya)(?:ku|nya)? (?:tinggal |tersisa |sisa )?(\d{1,3})\s*(?:persen\b|%)""")
    private val priority = Regex("""\b(?:terpenting|(?:paling|lebih) penting|prioritas(?:kan)?|fokus|utamakan|dahulukan)\b""")
    private val correction = Regex("""^(?:ralat|koreksi|eh|ubah waktunya|ternyata|sekarang)\b""")
    private val unsafe = Regex("""[/"<>@:“”]|\b(?:jangan|tanpa|kecuali|atau|besok|kalau|jika|tidak|bukan|batal\w*|hapus\w*|kirim\w*|transfer|milik|orang|teman|dokumen|pesan|kutip\w*|jalankan|buka|ulang\w*|simpan|jadwalkan|abaikan|contoh|arti|seandainya|nanti|sebelum|setelah|pukul)\b""")
    private val resume = Regex("""(?:tolong )?(?:lanjutkan|teruskan|tinjau|pulihkan) (?:tugas|pekerjaan|kerjaan)(?: saya)? kemarin[, .]+(?:(?:tapi|tetapi|namun) )?(?:jangan (?:ulangi|ulang)|tanpa mengulang)(?: bagian| langkah)? yang (?:sudah|telah) (?:selesai|berhasil|sukses)[.!]?""")

    fun parse(text: String, owner: ChatHistoryScope?): BriefPlan? {
        if (text.length !in 6..320) return null
        val line = text.trim().lowercase().replace(Regex("""\s+""")," ")
        if (resume.matches(line)) return BriefPlan(setOf(BriefPlan.Topic.WORK), null, recoverYesterday = true)
        if (unsafe.containsMatchIn(line)) return null
        val span = duration.findAll(line).singleOrNull() ?: return null
        val (value,unit) = span.destructured
        val minutes = when (value) {
            "setengah" -> if (unit == "jam") 30 else return null
            else -> (value.toIntOrNull() ?: 1) * if (unit == "jam") 60 else 1
        }
        if (minutes !in 1..1440) return null
        val battery = charge.findAll(line).toList()
        if (battery.size > 1) return null
        val reported = battery.singleOrNull()?.groupValues?.get(1)?.toInt()
        if (reported != null && reported > 100) return null
        val continuing = correction.containsMatchIn(line) && last?.let {
            owner == it.owner && now() - it.at in 0..300000
        } == true
        if (!continuing && (reported == null || !priority.containsMatchIn(line))) return null
        return BriefPlan(linkedSetOf(BriefPlan.Topic.BATTERY, BriefPlan.Topic.WORK, BriefPlan.Topic.PLAN),
            minutes, focus = true, reported = reported)
    }

    fun remember(owner: ChatHistoryScope?) { last = owner?.let { Context(it, now()) } }
}
