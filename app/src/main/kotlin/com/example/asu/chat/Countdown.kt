package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.ExecutionControl
import com.example.asu.llm.LocalGoal

/** One in-chat countdown. No alarm, notification or background polling. */
internal class Countdown(private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    private data class Clock(val owner: ExecutionControl.Ticket, val start: Long, val end: Long)
    private var clock: Clock? = null

    fun match(text: String): LocalGoal? {
        val input = text.trim().lowercase().trimEnd('?','.')
        if (input in listOf("sisa timer","berapa sisa timer","cek timer","sisa hitung mundur"))
            return LocalGoal("remaining","")
        if (input in listOf("batalkan timer chat","hentikan timer chat","stop timer chat"))
            return LocalGoal("stopClock","")
        return LocalGoal.parse(text)?.takeIf { it.capability in setOf("timer","extend") }
    }

    @Synchronized fun answer(owner: ExecutionControl.Ticket, goal: LocalGoal, enabled: Boolean): String {
        if (owner.owner == null || !enabled) return "Hitung mundur Chat perlu sesi aktif dan mode ON."
        val time = now()
        val prior = clock?.takeIf { it.owner == owner && time in it.start..it.end }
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
