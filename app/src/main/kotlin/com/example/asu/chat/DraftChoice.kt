package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.core.DeliveryAuthority
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op
import com.example.asu.planner.LocalProjection.Input
import com.example.asu.prefs.ChatHistoryScope

/** A single unanswered, local question. No prompt, history, clock or provider grant is retained. */
internal class DraftChoice {
    private data class Pending(
        val turn: Long, val scope: ChatHistoryScope, val ticket: ExecutionControl.Ticket,
        val generation: Long, val created: Long, val values: Map<Int,Input>, val window: DeliveryAuthority.Window
    )
    private var latest = 0L
    private var pending: Pending? = null
    private var lastQuestion: Long? = null
    private val ordinal = Regex("""(?i)^(?:(?:catat|catet) )?(?:hasil(?:nya)? )?(?:yang )?(pertama|kedua|hitungan|perhitungan)(?: ya)?[.!]?$""")

    @Synchronized fun isReply(text: String) =
        lastQuestion?.let { latest-it in 0L..1L } == true && ordinal.matches(text.trim())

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
        val candidates = question?.takeIf {
            it.window.current() && it.turn+1 == id && it.scope == scope && it.ticket == ticket && it.generation == generation &&
                SystemClock.elapsedRealtime()-it.created in 0L..120_000L
        }?.values
        val source = when (answer.lowercase()) {
            "pertama" -> candidates?.get(1)
            "kedua" -> candidates?.get(2)
            else -> candidates?.values?.singleOrNull()
        }
        return Turn(id,true,source)
    }

    @Synchronized fun current(turn: Turn) = turn.id == latest

    @Synchronized fun offered(turn: Turn, scope: ChatHistoryScope?, ticket: ExecutionControl.Ticket,
                              generation: Long, frame: GoalFrame, outcomes: List<Countdown.Outcome>,
                              window: DeliveryAuthority.Window) {
        if (!current(turn) || scope == null || frame.planOnly ||
            frame.tasks.size != 3 || frame.tasks.last().op != Op.NOTE ||
            frame.tasks.take(2).any { it.op != Op.CALC && it.op != Op.WEB } ||
            frame.tasks.last().missing.isBlank() || outcomes.last().hold != GoalEvent.Hold.MISSING) return
        lastQuestion = turn.id
        val time = SystemClock.elapsedRealtime()
        val sources = mutableMapOf<Int,Input>()
        for (index in 0..1) {
            // A link is never evidence for a number. Keep its position unavailable.
            if (frame.tasks[index].op != Op.CALC) continue
            val outcome = outcomes[index]
            val key = "${frame.turn.id}/${index+1}"
            val proof = outcome.receipt ?: return
            if (outcome.state != Countdown.State.VERIFIED || !proof.verified ||
                proof.operation != key || proof.identity.goal != frame.turn.id || proof.identity.node != key) return
            sources[index+1] = Input(proof.identity,key,Op.CALC,proof.observation,time,outcome.value ?: return)
        }
        if (window.current()) pending = Pending(turn.id,scope,ticket,generation,time,sources,window)
    }
}
