package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import org.junit.Test

/** Separate, deterministic measurement of the production local executor.
 * The Chat run supplies the independent next-turn state check. */
class Observe21 {
    @Test fun effects() {
        val owner = ExecutionControl.Ticket("revision","scope")
        val rows = javaClass.getResourceAsStream("/challenge21.tsv")!!.bufferedReader().readLines().drop(1)
        var total = 0
        for (row in rows) {
            val (id, pre, text, _, post) = row.split('\t')
            if (!id.startsWith("T") && !id.startsWith("G")) continue
            val timer = Countdown { 1000L }
            fun say(q: String) = timer.run(owner,GoalFrame.parse(q)) { true }
            if (pre != "0") check(say("Pasang timer $pre menit").single().state == Countdown.State.VERIFIED)
            val results = say(text)
            val attempts = results.filter { it.attempted }
            val verified = attempts.count { it.state == Countdown.State.VERIFIED }
            check(verified == attempts.size)
            check(verified == when {
                row.endsWith("\trestart") -> 2
                pre != post -> 1
                else -> 0
            }) { id }
            val after = say("Cek timer").single()
            check(if (post == "0") "Tidak ada timer" in after.text else "sisa $post menit 0 detik" in after.text)
            println("OBS21|$id|${results.size}|${attempts.size}|$verified")
            total++
        }
        check(total == 32)
    }
}
