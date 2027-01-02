package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Secondary checks after CH25. A missing Termux job must not certify an ordered successor. */
class Mixed25Test {
    @Test fun widerStatus() = runBlocking {
        val owner = ExecutionControl.Ticket("fixture","session")
        val queue = Countdown { 100L }
        val cases = listOf(
            "Hitung 6 kali 9 dan cek tugas aktif" to "VV",
            "Periksa tugas gagal dan hitung 6 kali 9" to "VV",
            "Status pekerjaan Termux terakhir dan hitung 6 kali 9" to "HV",
            "Status pekerjaan Termux terakhir lalu naikkan volume media. Hitung 6 kali 9" to "HHV",
            "Cek baterai saya sekarang dan hitung 6 kali 9" to "VV",
            "Lihat volume media dan catat hasil baterai" to "VH",
            "Cek tugas aktif dan naikkan volume media. Gunakan aplikasi Komet" to "HHH",
            "Jangan cek tugas aktif. Periksa tugas aktif dan hitung 6 kali 9" to "HHV",
            "Cek tugas aktif dan hitung 6 kali 9 tanpa internet" to "VVH"
        )
        val misses = mutableListOf<Int>()
        for ((i,pair) in cases.withIndex()) {
            val frame = GoalFrame.parse(pair.first)
            val observed = mutableListOf<String>()
            val outcomes = queue.execute(owner,frame,{true}) {
                observed += it.op.name
                when(it.op.name) {
                    "WORK","MEDIA_LEVEL","POWER" -> Countdown.Outcome(Countdown.State.VERIFIED,"fixture")
                    "SHELL_STATUS" -> Countdown.Outcome(Countdown.State.HELD,"fixture")
                    else -> error("unexpected dispatch")
                }
            }
            val expectedReads = listOf("WORK","WORK","SHELL_STATUS","SHELL_STATUS","POWER","MEDIA_LEVEL","","","WORK")
            val match = outcomes.joinToString("") { it.state.name.take(1) }==pair.second &&
                observed.joinToString(",")==expectedReads[i] &&
                ("V" !in pair.second || i==5 || outcomes.any { "= 54" in it.text })
            if (!match) misses += i+1
            println("MIX25|${i+1}|$match")
        }
        check(misses.isEmpty()) { "MIX25 $misses" }
    }
}
