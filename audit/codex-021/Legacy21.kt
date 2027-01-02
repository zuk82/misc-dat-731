package com.example.asu.chat

import org.junit.Test

/** Compile on f790b13, where Countdown and LocalGoal are the WO-020 implementations.
 * Score only typed, complete executable slots. String previews do not supply edges. */
class Legacy21 {
    @Test fun oldSlots() {
        val timer = Countdown { 1L }
        val rows = javaClass.getResourceAsStream("/challenge21.tsv")!!.bufferedReader().readLines().drop(1)
        for (row in rows) {
            val (id, _, text, expected) = row.split('\t')
            if (!id.startsWith("T") && !id.startsWith("G")) continue
            val item = timer.match(text)
            val slots = when (item?.capability) {
                "remaining" -> "read"
                "stopClock" -> "stop"
                "timer" -> "start:${item.value}m"
                "extend" -> "extend:${item.value}m"
                "mixed" -> "start:${item.value}m;note:${item.qualifier}"
                else -> ""
            }
            val complete = slots == expected && item?.excluded.isNullOrEmpty()
            println("LEGACY21|$id|$complete")
        }
    }
}
