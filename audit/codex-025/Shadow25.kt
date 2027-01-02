package com.example.asu.chat

import com.example.asu.llm.GoalFrame
import org.junit.Test

/** Local grammar comparison. Does not ask a provider, a device or a database. */
class Shadow25 {
    @Test fun routes() {
        for (version in (11..24)-14) {
            val file = if (version in 15..17) "ch$version" else "challenge$version"
            val lines = javaClass.getResourceAsStream("/$file.tsv")!!.bufferedReader().readLines()
            val header = if (version in setOf(21,22,24)) 1 else 0
            lines.drop(header).forEachIndexed { row,line ->
                val input = when (version) {
                    18,19,20,23 -> line.split('|')[1]
                    21,22,24 -> line.split('\t')[2]
                    else -> line.substringAfterLast('\t')
                }
                for ((turn,text) in input.split('~').withIndex()) {
                    val frame = GoalFrame.parse(text)
                    val ops = frame.tasks.joinToString(",") { (if (it.denied) "!" else "") + it.op.name }
                    println("SHADOW25|$version-${row+1}-$turn|${frame.planOnly}|$ops")
                }
            }
        }
    }
}
