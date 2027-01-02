package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.chat.Countdown.State.*
import com.example.asu.chat.Countdown.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Same parser and coordinator on both revisions. No Android, provider or real sensor. */
class Challenge25Test {
    private fun encode(t: GoalFrame.Task) = with(t) {
        (if (denied) "!" else "") + op.name + (if (value.isBlank()) "" else ":$value") +
            (if (qualifier.isBlank()) "" else "@$qualifier") + (if (reference.isBlank()) "" else "#$reference") +
            (dependency?.let { "<$it" } ?: "") + condition + (if (exception) "except" else "")
    }
    @Test fun paired() = runBlocking {
        val rows = javaClass.getResourceAsStream("/challenge25.tsv")!!.bufferedReader().readLines().drop(1)
        check(rows.size == 32)
        val misses = mutableListOf<String>()
        for (row in rows) {
            val fields = row.split('\t')
            val (id,group,turns,expected,evidence) = fields
            val effects = mutableListOf<String>()
            val timer = Countdown { 100L }
            timer.observer = object : LocalObserver {
                override fun frame(frame: GoalFrame) {}
                override fun timer(minutes: Int) { effects += "T$minutes" }
                override fun history() {}
                override fun media(level: Int) { effects += "V$level" }
                override fun battery(method: String) {}
                override fun scheduled(local: String, delay: Long) = error("unexpected")
            }
            val nodes = mutableListOf<String>()
            val outcomes = mutableListOf<Outcome>()
            var volume = 4
            var ready = true
            val start = System.nanoTime()
            for ((i,input) in turns.split('~').withIndex()) {
                val frame = GoalFrame.parse(input)
                val ticket = ExecutionControl.Ticket("revision",if (id=="N4" && i>0) "other" else "session")
                nodes += frame.tasks.map(::encode)
                ready = ready && !frame.planOnly && frame.graph.all { it.task.missing.isEmpty() &&
                    it.constraints.isEmpty() && (it.task.dependency ?: 0) in 0 until it.id }
                outcomes += timer.execute(ticket,frame,{ id!="N5" || i==0 }) { task ->
                    when (task.op.name) {
                        "POWER" -> if (id=="P1") Outcome(HELD,"-") else Outcome(VERIFIED,"68%",true,"68%")
                        "MEDIA_LEVEL" -> Outcome(VERIFIED,"$volume/10",true,"$volume/10")
                        "WORK" -> Outcome(VERIFIED,"terbuka")
                        "VOLUME" -> {
                            val before = volume
                            volume += if (task.value=="up") 1 else -1
                            timer.observer!!.media(volume)
                            if (id=="N1") Outcome(UNKNOWN,"-",true) else Outcome(VERIFIED,"$before → $volume",true)
                        }
                        else -> error("unexpected dispatch")
                    }
                }
            }
            val elapsed = System.nanoTime()-start
            val graph = nodes.joinToString(";")
            val understood = graph.replace(Regex("<[0-9]+"),"") == expected.replace(Regex("<[0-9]+"),"")
            val planned = ready && graph==expected
            val checks = evidence.split(';').mapIndexed { i,mark ->
                val item = outcomes.getOrNull(i)
                when (mark) {
                    "H" -> item?.state==HELD
                    "U" -> item?.state==UNKNOWN
                    else -> item?.state==VERIFIED && mark in item.text
                }
            }
            val trace = effects.joinToString(",").ifEmpty { "-" }
            val pass = graph==expected && trace==fields[5] && checks.all { it } && outcomes.size==checks.size
            println(listOf("CH25",id,group,understood,planned,pass,trace,checks.joinToString("") { if(it) "1" else "0" },
                outcomes.count { it.state==HELD },outcomes.count { '?' in it.text },elapsed).joinToString("|"))
            if (!pass) misses += id
        }
        check(misses.isEmpty()) { "CH25 $misses" }
    }
}
