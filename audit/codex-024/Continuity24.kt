package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op
import com.example.asu.chat.Countdown.State.*
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Separate JVM probe, without Android dispatch. Keep synthetic receipts out of production. */
class Continuity24 {
    @Test fun reviseAndReadBack() = runBlocking {
        val owner = ExecutionControl.Ticket("rev","session")
        val timer = Countdown { 100L }
        var volumeWrites = 0
        var volume = 4
        val operations = mutableListOf<Op>()
        suspend fun turn(input: String, vararg states: Countdown.State): List<Countdown.Outcome> {
            val frame = GoalFrame.parse(input)
            val result = timer.execute(owner,frame,{true}) { task ->
                operations.add(task.op)
                when (task.op) {
                    Op.VOLUME -> {
                        check(task.value == "up" && task.qualifier == "media")
                        volumeWrites++
                        volume++
                        Countdown.Outcome(UNKNOWN,"controlled",true)
                    }
                    Op.MEDIA_LEVEL -> Countdown.Outcome(VERIFIED,"controlled",true,"$volume/10")
                    else -> error("Unexpected dispatch")
                }
            }
            check(result.map { it.state } == states.toList())
            println(frame.graph.mapIndexed { i,n ->
                "${n.id}.${n.task.op}<${n.task.dependency ?: 0}=${result[i].state}"
            }.joinToString(",") + "\t" + volumeWrites)
            return result
        }
        turn("Pasang timer 9 menit. Naikkan volume media lalu catat hasilnya", VERIFIED,UNKNOWN,HELD)
        check(operations == listOf(Op.VOLUME))
        val revised = turn("Ralat timer jadi 6 menit", VERIFIED)
        check("6 menit" in revised.single().text && operations.size == 1)
        val readback = turn("Cek volume media dan catat hasilnya. Cek timer",VERIFIED,VERIFIED,VERIFIED)
        check("• 5/10" in readback[1].text && "6 menit" in readback.last().text)
        turn("Ralat timer jadi 8 menit. Gunakan aplikasi Komet",HELD,HELD)
        val literal = turn("Cek timer dan catat “hasilnya”", VERIFIED,VERIFIED)
        check("6 menit" in literal[0].text && "• hasilnya" in literal[1].text)
        val failed = turn("Hitung 6 tambah 4 lalu hitung 9 bagi 0 dan catat hasilnya. Cek timer",VERIFIED,HELD,HELD,VERIFIED)
        check("6 menit" in failed.last().text && failed[2].value == null)
        check(operations == listOf(Op.VOLUME, Op.MEDIA_LEVEL) && volumeWrites == 1)
    }
}
