package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import java.io.File

/** Supplementary projections of the frozen E/R/H states. Does not change eligibility. */
fun main(args: Array<String>) {
    val ticket = ExecutionControl.Ticket("test","scope")
    val cases = File("app/src/test/resources/challenge22.tsv").readLines().drop(1)
    val labels = cases.map { it.split('\t') }.filter { it[1] != "D" }
    // Measure the first clock read of an initial timer start separately from
    // verification, simulated elapsed time and whole-turn latency.
    val samples = mutableMapOf<String,MutableList<Long>>()
    repeat(11) { pass ->
        for ((id,group,input,expected,effect) in labels) {
            var probe = -1L
            val start = System.nanoTime()
            val timer = Countdown {
                if (probe < 0) probe = System.nanoTime() - start
                1000L
            }
            val frame = GoalFrame.parse(input)
            val result = timer.run(ticket,frame) { true }
            if (pass > 0 && expected.startsWith("START:") && effect.startsWith('V') && probe >= 0 &&
                result.firstOrNull()?.attempted == true) samples.getOrPut(id) { mutableListOf() }.add(probe)
            if (pass == 0) {
                val states = result.joinToString("") { it.state.name.take(1) }
                val overAsk = result.any { '?' in it.text } && "CHOICE" !in expected
                val blocked = effect.indices.any { effect[it]=='V' && states.getOrNull(it)=='H' }
                val extraSuccess = states.indices.any { states[it]=='V' && effect.getOrNull(it)!='V' }
                val forbidden = result.indices.any { result[it].attempted && effect.getOrNull(it)=='H' }
                println("ROW\t$id\t$group\t${states.isEmpty()}\t$overAsk\t$blocked\t$extraSuccess\t$forbidden")
            }
        }
    }
    for ((id,values) in samples) {
        check(values.size == 10)
        println("TIME\t$id\t${values.sorted().let { (it[4]+it[5])/2 }}")
    }
}
