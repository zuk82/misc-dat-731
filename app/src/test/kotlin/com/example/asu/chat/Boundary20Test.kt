package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.*
import org.junit.Test

class Boundary20Test {
    @Test fun mixedContinuation() {
        var time = 0L
        val timer = Countdown { time }
        val owner = ExecutionControl.Ticket("r", "one")
        fun say(q: String, ticket: ExecutionControl.Ticket = owner, enabled: Boolean = true) =
            timer.answer(ticket, requireNotNull(timer.match(q)), enabled)
        check("mode ON" in say("Bikin timer tiga menit", enabled = false))
        check("Tidak ada" in say("cek timer"))
        val start = say("Catat air hangat lalu bikin timer tiga menit")
        check("air hangat" in start && "3 menit" in start && "Belum disimpan" in start)
        time = 59001
        val partial = say("Bikin timer tiga menit dan catat susu")
        check("susu" in partial && "masih aktif" in partial)
        check("Tidak ada" in say("Tambah enam menit", owner.copy(owner="two")))
        check("Tidak ada" in say("cek timer", owner.copy(revision="next")))
        check("2 menit 1 detik" in say("Timer tadi sisa berapa?"))
        time = 180000
        check("Tidak ada" in say("Tambah empat menit"))
        check("Tidak ada" in say("cek timer"))
        for (q in listOf("Jangan pasang timer lima menit dan catat buah",
            "Catat “teh dan pasang timer tiga menit”", "Catat kopi kalau siap lalu set timer tiga menit",
            "Bikin timer dua menit dan kirim uang")) check(timer.match(q) == null)
    }

    @Test fun privacyBoundary() {
        check(TurnPolicy.allowed("Apa makna “tanpa cloud”?") == TurnPolicy.providers)
        check(TurnPolicy.allowed("Jelaskan “tanpa cloud” lalu gunakan Gemini").isEmpty())
        check(TurnPolicy.allowed("Terjemahkan “jangan pakai cloud").isEmpty())
        check(TurnPolicy.allowed("Jangan gunakan internet, jelaskan “Gemini”").isEmpty())
        check(!PayloadScope.of("Jelaskan frasa “tanpa dokumen”").documents)
        check(TurnPolicy.allowed("Jelaskan istilah “hanya lokal” via Gemini") == setOf("gemini"))
    }
}
