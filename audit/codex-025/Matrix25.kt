package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Optional Linux/JVM comparison. Same seven frozen singles and connector, both orders.
 * Copy into the test source set on disposable worktrees only. Not part of CI identity. */
class Matrix25 {
    private fun ticks(): Long {
        val fields = java.io.File("/proc/self/stat").readText().substringAfterLast(") ").split(" ")
        return fields[11].toLong()+fields[12].toLong()
    }
    private fun peakKb() = java.io.File("/proc/self/status").readLines().first { it.startsWith("VmHWM:") }
        .filter(Char::isDigit).toLong()

    @Test fun matrix() = runBlocking {
        val inputs = javaClass.getResourceAsStream("/challenge25.tsv")!!.bufferedReader()
            .readLines().drop(1).take(7).map { it.split('\t') }
        val ticket = ExecutionControl.Ticket("s","p")
        val pairs = inputs.flatMap { a -> inputs.filter { it!=a }.map { b -> listOf(a,b) } }
        val cases = inputs.map { listOf(it) }+pairs
        val samples = mutableListOf<Long>()
        val reference = mutableMapOf<String,Boolean>()
        var cpu = 0L
        repeat(12) { round ->
            if (round==2) cpu = ticks()
            for (pair in cases) {
                val id = pair.joinToString("+") { it[0] }
                val input = pair.joinToString(" dan ") { it[2] }
                val clock = Countdown { 100L }
                var writes = 0
                var reads = 0
                var volume = 4
                val start = System.nanoTime()
                val frame = GoalFrame.parse(input)
                val results = clock.execute(ticket,frame,{true}) { task ->
                    val mark = when(task.op.name) {
                        "VOLUME" -> {
                            check(task.qualifier=="media" && task.value=="up")
                            writes++
                            volume++
                            "4 → $volume"
                        }
                        "WORK" -> { reads++; "terbuka" }
                        "MEDIA_LEVEL" -> { reads++; "$volume/10" }
                        "POWER" -> { reads++; "68%" }
                        else -> error("unexpected")
                    }
                    Countdown.Outcome(Countdown.State.VERIFIED,mark,true,mark)
                }
                val elapsed = System.nanoTime()-start
                if (round>=2) samples += elapsed
                val success = !frame.planOnly && results.size==pair.size &&
                    pair.indices.all { i ->
                        val expected = if (id=="S7+S5" && i==1) "5/10" else pair[i][4]
                        val t = frame.tasks[i]
                        val signature = t.op.name+(if(t.value.isEmpty()) "" else ":"+t.value)+
                            (if(t.qualifier.isEmpty()) "" else "@"+t.qualifier)
                        signature==pair[i][3] && !t.denied && t.condition.isBlank() && t.dependency==null &&
                            results[i].state==Countdown.State.VERIFIED && expected in results[i].text
                    } && writes==pair.count { it[0]=="S7" } &&
                    reads==pair.count { it[0] in setOf("S3","S4","S5") }
                if (round==0) {
                    reference[id]=success
                    println("MATRIX25|$id|$success|$writes|$reads")
                } else check(reference[id]==success)
            }
        }
        val used = ticks()-cpu
        samples.sort()
        println("COST25|${samples.size}|${samples[samples.size/2]}|${samples[samples.size*95/100]}|$used|${peakKb()}")
    }
}
