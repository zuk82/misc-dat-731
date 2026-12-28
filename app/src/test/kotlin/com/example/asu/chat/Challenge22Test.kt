package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import org.junit.Test

class Challenge22Test {
    @Test fun frozen() {
        val cases = javaClass.getResourceAsStream("/challenge22.tsv")!!.bufferedReader().readLines().drop(1)
        check(cases.size == 54)
        val misses = mutableListOf<String>()
        for (row in cases) {
            val (id, group, input, expected, effect) = row.split('\t')
            val start = System.nanoTime()
            val frame = GoalFrame.parse(input)
            val plan = (if (frame.planOnly) "~" else "") + frame.tasks.joinToString(" ") {
                (if (it.denied) "!" else "") + it.op.name +
                    (if (it.value.isEmpty()) "" else ":" + it.value) +
                    (if (it.qualifier in listOf("","minutes")) "" else "@" + it.qualifier) +
                    (if (it.condition.isEmpty()) "" else "?" + it.condition) +
                    (it.dependency?.let { d -> "<$d" } ?: "")
            }
            var first = -1L
            val results = Countdown {
                if (first < 0) first = System.nanoTime() - start
                1000L
            }.run(ExecutionControl.Ticket("test","scope"),frame) { true }
            val actual = results.joinToString("") { it.state.name.take(1) }
            val ok = plan == expected && (group == "D" || actual == effect)
            println("CH22|$id|$group|$plan|$actual|${results.count { it.attempted }}|$first|$ok")
            if (!ok) misses.add(id)
        }
        check(misses.isEmpty()) { "CH22 misses $misses" }
    }
}
