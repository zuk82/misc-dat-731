package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op
import com.example.asu.planner.LocalProjection.Input
import com.example.asu.prefs.ChatHistoryScope

/** A single unanswered, local question. No prompt, history, clock or provider grant is retained. */
internal class DraftChoice {
    private data class Pending(
        val turn: Long, val scope: ChatHistoryScope, val ticket: ExecutionControl.Ticket,
        val generation: Long, val created: Long, val values: List<Input>
    )
    private var latest = 0L
    private var pending: Pending? = null
    private var lastQuestion: Long? = null
    private val ordinal = Regex("""(?i)^(?:(?:catat|catet) )?(?:hasil(?:nya)? )?(?:yang )?(pertama|kedua)(?: ya)?[.!]?$""")

    data class Turn(val id: Long, val reply: Boolean, val selected: Input?)
    @Synchronized fun begin(text: String, scope: ChatHistoryScope?, ticket: ExecutionControl.Ticket,
                            generation: Long): Turn {
        val id = ++latest
        val question = pending
        pending = null
        val answer = ordinal.matchEntire(text.trim())?.groupValues?.get(1)
        // A stale ordinal after an intervening turn or a duplicate answer stays local.
        val recent = lastQuestion?.let { id-it in 1L..2L } == true
        if (answer == null || !recent) return Turn(id,false,null)
        val source = question?.takeIf {
            it.turn+1 == id && it.scope == scope && it.ticket == ticket && it.generation == generation &&
                SystemClock.elapsedRealtime()-it.created in 0L..120_000L
        }?.values?.get(if (answer.equals("pertama",true)) 0 else 1)
        return Turn(id,true,source)
    }

    @Synchronized fun current(turn: Turn) = turn.id == latest

    @Synchronized fun offered(turn: Turn, scope: ChatHistoryScope?, ticket: ExecutionControl.Ticket,
                              generation: Long, frame: GoalFrame, outcomes: List<Countdown.Outcome>) {
        if (!current(turn) || scope == null || frame.planOnly ||
            frame.tasks.map { it.op } != listOf(Op.CALC,Op.CALC,Op.NOTE) ||
            frame.tasks.last().missing.isBlank() || outcomes.last().hold != GoalEvent.Hold.MISSING) return
        lastQuestion = turn.id
        val time = SystemClock.elapsedRealtime()
        val sources = outcomes.take(2).mapIndexed { index,outcome ->
            val key = "${frame.turn.id}/${index+1}"
            val proof = outcome.receipt ?: return
            if (outcome.state != Countdown.State.VERIFIED || !proof.verified ||
                proof.operation != key || proof.identity.goal != frame.turn.id || proof.identity.node != key) return
            Input(proof.identity,key,Op.CALC,proof.observation,time,outcome.value ?: return)
        }
        pending = Pending(turn.id,scope,ticket,generation,time,sources)
    }
}
