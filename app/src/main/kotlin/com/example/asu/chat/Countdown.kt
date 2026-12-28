package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.ExecutionControl
import com.example.asu.llm.LocalGoal

/** One in-chat countdown. No alarm, notification or background polling. */
internal class Countdown(private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    private data class Clock(val owner: ExecutionControl.Ticket, val start: Long, val end: Long)
    private var clock: Clock? = null

    private val remaining = Regex("""(?:cek |berapa )?sisa (?:waktu )?(?:timer|hitung mundur)(?: tadi)?(?: berapa)?|timer(?: tadi)? (?:tinggal|sisa) berapa(?: menit)?""")
    private val join = Regex("""(?i)\s+(?:dan|lalu|kemudian)\s+""")
    private val conditional = Regex("""(?i)\b(?:bila|asal|asalkan|seandainya|andaikan|sesudah|sehabis|kalo|kalau|jika|jangan|belum|gagal|batal|tunda|kecuali)\b""")

    fun match(text: String): LocalGoal? {
        val input = text.trim().lowercase().trimEnd('?','.')
        if (input == "cek timer" || remaining.matches(input))
            return LocalGoal("remaining","")
        if (input in listOf("batalkan timer chat","hentikan timer chat","stop timer chat"))
            return LocalGoal("stopClock","")
        // Only combine complete independent Chat goals. Never split a condition,
        // a quoted note or a negation into an executable suffix.
        if (text.length <= 240 && text.all { it.isLetterOrDigit() || it == ' ' }) {
            val parts = join.split(text, limit = 3)
            if (parts.size == 2 && !conditional.containsMatchIn(text)) {
                val goals = parts.map { LocalGoal.parse(it) ?: return null }
                val timer = goals.singleOrNull { it.capability == "timer" } ?: return null
                val note = goals.singleOrNull { it.capability == "note" } ?: return null
                return LocalGoal("mixed", timer.value, qualifier = note.value)
            }
        }
        return LocalGoal.parse(text)?.takeIf { it.capability in setOf("timer","extend") }
    }

    @Synchronized fun answer(owner: ExecutionControl.Ticket, goal: LocalGoal, enabled: Boolean): String {
        if (owner.owner == null || !enabled) return "Hitung mundur Chat perlu sesi aktif dan mode ON."
        if (goal.capability == "mixed") {
            val result = answer(owner, LocalGoal("timer", goal.value), enabled)
            return result + "\nDraf di Chat saja • " + goal.qualifier +
                "\nBelum disimpan ke aplikasi catatan atau dikirim."
        }
        val time = now()
        val prior = clock?.takeIf { it.owner == owner && time >= it.start && time < it.end }
        if (goal.capability == "timer" && prior != null && prior.end > time)
            return "Timer Chat masih aktif. Cek timer, tambah menit, atau batalkan timer Chat terlebih dahulu."
        if (goal.capability != "timer" && prior == null)
            return "Tidak ada timer Chat aktif di sesi ini. Sebutkan durasi untuk timer baru."
        when (goal.capability) {
            "stopClock" -> {
                clock = null
                return "Timer Chat dihentikan. Alarm perangkat tidak berubah."
            }
            "timer","extend" -> {
                val duration = goal.value.toLong() * 60_000L
                val deadline = (prior?.end ?: time) + duration
                if (deadline - time > 86400000L) return "Batas timer Chat 24 jam. Durasi tidak berubah."
                clock = Clock(owner,time,deadline)
            }
        }
        val seconds = (requireNotNull(clock).end - time + 999) / 1000
        return "Timer Chat · sisa " + (seconds / 60) + " menit " + (seconds % 60) +
            " detik. Ketik “cek timer”. Tanpa bunyi atau notifikasi. Berakhir saat proses ditutup."
    }
}
