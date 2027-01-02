package com.example.asu.chat

import com.example.asu.llm.*
import org.junit.Test

class Challenge20Test {
    @Test fun measure() {
        val rows = javaClass.getResourceAsStream("/challenge20.tsv")!!.bufferedReader().readLines()
        check(rows.size == 60)
        val runtime = Runtime.getRuntime()
        fun heap() = runtime.totalMemory() - runtime.freeMemory()
        val before = heap()
        rows.forEachIndexed { i, line ->
            val fields = line.split('|')
            val expected = fields.first()
            val q = fields[1]
            val start = System.nanoTime()
            val actual = when (i+1) {
                in 33..40 -> when (val providers = TurnPolicy.allowed(q)) {
                    emptySet<String>() -> "none"
                    TurnPolicy.providers -> "both"
                    else -> providers.single()
                }
                in 41..44 -> PayloadScope.of(q).let {
                    if (!it.history) "history" else if (!it.documents) "documents" else "full"
                }
                in 45..50 -> if (TurnPolicy.unsupported(fields.last(), q)) "deny" else "allow"
                in 51..54 -> FileGoal.parse(q)?.kind?.name?.lowercase()
                else -> {
                    val goal = Countdown().match(q) ?: LocalGoal.parse(q)
                    val device = DeviceRequest.parse(q)
                    when {
                        goal?.capability == "mixed" -> "mixed:" + goal.value + "+" + goal.qualifier
                        goal != null -> goal.capability + ":" + goal.value
                        device?.next != null -> "pair:" + device.names.single() + "+" + device.next
                        device != null -> "device"
                        else -> "reject"
                    }
                }
            }
            println("CH20|${i+1}|${actual == expected}|${System.nanoTime()-start}")
        }
        println("HEAP20|${heap()-before}")
    }
}
