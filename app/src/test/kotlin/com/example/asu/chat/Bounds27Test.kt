package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.planner.LocalProjection.Input
import com.example.asu.chat.Countdown.State.*
import kotlinx.coroutines.runBlocking
import org.junit.Test

class Bounds27Test {
    private val owner=ExecutionControl.Ticket("27","fixture")
    @Test fun wrongInputCannotReleaseTimer() {
        val mutations = listOf<(Input)->Input>(
            { it }, { it.copy(body="25") }, { it.copy(operation="other") },
            { it.copy(producer=it.producer.copy(version=2)) },
            { it.copy(producer=it.producer.copy(node="other")) },
            { it.copy(kind=GoalFrame.Op.POWER) }, { it.copy(observation="other") },
            { it.copy(producer=it.producer.copy(objectId="other")) }
        )
        mutations.forEachIndexed { n,change ->
            val timer=Countdown { 22L }
            var called=0
            timer.draftAdapter={ check(it.body=="24" && it.kind==GoalFrame.Op.CALC); called++; change(it) }
            val frame=GoalFrame.parse("Hitung 8 kali 3 lalu catat hasilnya lalu pasang timer 3 menit dan hitung 21 tambah 5")
            val out=timer.run(owner,frame){true}
            val actual=timer.run(owner,GoalFrame.parse("Cek timer")){true}.single()
            check(called==1 && out.size==4 && out.last().value=="26")
            if (n==0) {
                check(out[1].receipt!!.consumed==out[0].receipt!!.observation && "• 24" in out[1].text)
                check(out.all { it.state==VERIFIED } && "3 menit" in actual.text)
            } else {
                check(out[1].state==HELD && out[2].state==HELD && !out[2].attempted && actual.state==HELD)
                check(out[1].receipt!!.consumed==null && "•" !in out[1].text)
            }
            println("MUT27|$n|$called|${out.map{it.state}}|${actual.state}")
        }
    }

    @Test fun authorityAndFreshness() = runBlocking {
        val frame=GoalFrame.parse("Cek baterai lalu catat hasil daya tadi lalu pasang timer 3 menit")
        for (delay in listOf(3000L,3001L)) {
            var clock=10L
            val timer=Countdown { clock }
            timer.draftAdapter={ clock+=delay; it }
            val out=timer.execute(owner,frame.copy(turn=GoalFrame.Turn()),{true}) {
                Countdown.Outcome(VERIFIED,"88%",true,"88%")
            }
            check(out.size==3 && out[1].state==(if(delay==3000L) VERIFIED else HELD))
            check((timer.reference(owner)!=null)==(delay==3000L))
        }
        val wrong=Countdown { 1 }.execute(owner,frame.copy(turn=GoalFrame.Turn()),{true}) {
            Countdown.Outcome(VERIFIED,"49%",true,"50%")
        }
        check(wrong[1].state==HELD && wrong[2].state==HELD)
        val flow=GoalFrame.parse("Naikkan volume media lalu hitung 12 tambah 5")
        val uncertain=Countdown { 10 }
        var calls=0
        repeat(2) {
            val states=uncertain.execute(owner,flow,{true}) {
                calls++
                Countdown.Outcome(UNKNOWN,"?",true)
            }
            check(states.last().value=="17" && states.first().state==(if(it==0) UNKNOWN else HELD))
        }
        check(calls==1)
        val t=Countdown { 1 }
        t.run(owner,GoalFrame.parse("Pasang timer 9 menit")) { true }
        val initial=t.reference(owner)!!
        check(t.execute(owner,GoalFrame.parse("Ralat timer jadi 7 menit"),{false},initial){null}.single().state==HELD)
        check(t.reference(owner)==initial)
        check(t.run(owner,GoalFrame.parse("Ralat timer jadi 7 menit")) { true }.single().state==VERIFIED)
        check(t.reference(owner)==initial.copy(version=2))
    }
}
