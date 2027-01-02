package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import org.junit.Test

// Supplemental probe, outside frozen CH30. Does not authorize new routes.
class Clause30Test {
    @Test fun searchHoldBelongsToItsClause() {
        val ticket = ExecutionControl.Ticket("test", "session")
        for (query in listOf("Cari jadwal kapal", "Carikan jadwal kapal")) {
            for (other in listOf("susun layang-layang", "cetak dokumen")) {
                val input = "Hitung 12 kali 4 dan $query dan $other"
                val frame = GoalFrame.parse(input)
                val results = Countdown { 1L }.run(ticket, frame) { true }
                check(results.size == 3)
                check(results.drop(1).all { it.state == Countdown.State.HELD && !it.attempted && "ditahan" in it.text })
                check("Pencarian pada langkah 2" in results[1].text)
                check("pencarian" !in results[2].text.lowercase())
                // Only a known separate object passes the existing MethodScope gate.
                if (query.startsWith("Cari ") && other=="cetak dokumen") {
                    check(results[0].state == Countdown.State.VERIFIED && "= 48" in results[0].text)
                } else {
                    check(results[0].state == Countdown.State.HELD && !results[0].attempted)
                    check(frame.graph.first().constraints.isNotEmpty())
                }
                println(input + " => " + results.joinToString(" | ") { it.text })
            }
        }
    }
}
