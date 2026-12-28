package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.chat.ReadStrategy.Goal
import com.example.asu.chat.ReadStrategy.Method.*
import com.example.asu.chat.ReadStrategy.Sample
import com.example.asu.chat.ReadStrategy.Status
import kotlinx.coroutines.CancellationException
import org.junit.Test

class ReadStrategyTest {
    private val ticket = ExecutionControl.Ticket("revision","scope")
    private val power = setOf(PROPERTY,BROADCAST)

    @Test fun permissionAndCapabilityBoundaries() {
        val strategy = ReadStrategy { 12 }
        val log = mutableListOf<ReadStrategy.Status>()
        for ((failure, expected) in listOf(SecurityException() to Status.DENIED,
            UnsupportedOperationException() to Status.UNAVAILABLE, IllegalStateException() to Status.FAILED)) {
            val result = strategy.read<Int>(Goal.BATTERY,ticket,{ true },setOf(PROPERTY,SETTINGS),
                { _, status -> log.add(status) }) {
                check(it == PROPERTY)
                throw failure
            }
            check(result == null && log.last() == expected)
        }
        check(strategy.read(Goal.BATTERY,ticket,{ true },power) {
            if (it == PROPERTY) Sample(Status.TEMPORARY) else Sample(Status.VERIFIED,9)
        } == 9)
        check(strategy.read(Goal.BATTERY,ticket,{ true },setOf(PROPERTY)) {
            check(it == PROPERTY)
            Sample(Status.VERIFIED,2)
        } == 2)
    }

    @Test fun correctionBelongsToItsObject() {
        val budget = "Lihat tugas aktif dan susun agenda 40 menit, koreksi 25 menit."
        check(!GoalFrame.parse(budget).localPlan)
        check(WorkReview().parse(budget,null)?.minutes == 25)
        val owner = com.example.asu.prefs.ChatHistoryScope("p","s",1)
        var time = 1L
        val focus = FocusSession { time }
        val edit = GoalFrame.parse("Ralat jadi 38 menit")
        check(focus.budgetCorrection(edit,owner) == null)
        focus.remember(owner)
        check(focus.budgetCorrection(edit,owner)?.minutes == 38)
        check(focus.budgetCorrection(edit,owner.copy(sessionId="other")) == null)
        check(focus.budgetCorrection(GoalFrame.parse("Ralat timer jadi 8 menit"),owner) == null)
        time += 300001
        check(focus.budgetCorrection(edit,owner) == null)
        val clock = Countdown { 1L }
        fun say(input: String) = clock.run(ticket,GoalFrame.parse(input)) { true }
        check(say("Pasang timer 14 menit").single().attempted)
        check(say(budget).isEmpty())
        check("14 menit" in say("Cek timer").single().text)
        check("8 menit" in say("Ralat jadi 8 menit").single().text)
    }

    @Test fun cancellationAndRevocation() {
        val strategy = ReadStrategy { 0 }
        var attempts = 0
        var authorized = true
        check(strategy.read(Goal.BATTERY,ticket,{ authorized },power) {
            attempts++
            authorized = false
            Sample(Status.VERIFIED,78)
        } == null)
        check(attempts == 1)
        check(runCatching {
            strategy.read<Int>(Goal.BATTERY,ticket,{ true },power) {
                attempts++
                throw CancellationException()
            }
        }.exceptionOrNull() is CancellationException)
        check(attempts == 2)
    }
}
