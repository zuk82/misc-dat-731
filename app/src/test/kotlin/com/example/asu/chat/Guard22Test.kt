package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import kotlinx.coroutines.runBlocking
import org.junit.Test

class Guard22Test {
    @Test fun restrictions() = runBlocking {
        val queries = listOf("jangan turunkan volume, kecilkan volume media",
            "jangan pasang timer, setel timer android 5 menit",
            "jangan pasang timer, pasang timer persisten 5 menit",
            "jangan nyalakan senter dan kecilkan volume media",
            "jangan buka Jam, setel alarm jam tujuh pagi",
            "jangan batalkan timer, batalkan timer persisten")
        val unexpected = mutableListOf<String>()
        for (q in queries) {
            Countdown().execute(ExecutionControl.Ticket("r","test"),GoalFrame.parse(q),{true}) {
                unexpected.add(it.op.name)
                Countdown.Outcome(Countdown.State.UNKNOWN,"controlled",true)
            }
        }
        val clock = Countdown { 1L }
        val ticket = ExecutionControl.Ticket("r","test")
        val legal = mutableListOf<String>()
        val steps = clock.execute(ticket, GoalFrame.parse(
            "jangan turunkan volume, naikkan volume media dan pasang timer 3 menit"),{true}) {
            legal.add(it.op.name)
            Countdown.Outcome(Countdown.State.UNKNOWN,"controlled",true)
        }
        check(legal == listOf("VOLUME"))
        check(steps.map { it.state } == listOf(Countdown.State.HELD,Countdown.State.UNKNOWN,Countdown.State.VERIFIED))
        val conflict = clock.run(ticket,GoalFrame.parse("pasang timer 1 menit dan set timer 2 menit dan catat susu")) { true }
        check(conflict.map { it.state } == listOf(Countdown.State.HELD,Countdown.State.HELD,Countdown.State.VERIFIED))
        check("3 menit" in clock.run(ticket,GoalFrame.parse("cek timer")) { true }.single().text)
        check(unexpected.isEmpty()) { "Unexpected attempts $unexpected" }
    }
}
