package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.llm.*
import com.example.asu.llm.GoalFrame.Op
import org.junit.Test

class Frame21Test {
    // Independent canonical projection of all frozen local slots. One-based edges
    // refer to the original clauses, including prohibitions and replaced values.
    private fun encode(frame: GoalFrame) = buildString {
        if (frame.planOnly && frame.tasks.none { it.op == Op.CHOICE }) append("plan;")
        append(frame.tasks.joinToString(";") { task ->
            buildString {
                if (task.denied) append("!")
                if (task.exception) append("except:")
                append(task.op.name.lowercase())
                if (task.value.isNotEmpty()) append(":" + task.value)
                if (task.qualifier == "minutes") append("m")
                else if (task.qualifier.isNotEmpty()) append("@" + task.qualifier)
                if (task.condition.isNotEmpty()) append("?" + task.condition)
                task.dependency?.let { append("<$it") }
            }
        })
    }

    @Test fun semanticContract() {
        val rows = javaClass.getResourceAsStream("/challenge21.tsv")!!.bufferedReader().readLines().drop(1)
        val failed = mutableListOf<String>()
        for (row in rows) {
            val (id,_,q,expected) = row.split('\t')
            val frame = GoalFrame.parse(q)
            check(frame.objective == q)
            when (expected) {
                "private" -> check(frame.providers.isEmpty()) { id }
                "noHistory" -> check(!frame.payload.history && !frame.payload.memory && frame.providers == setOf("groq"))
                "noFallback" -> check(!frame.payload.fallback && frame.providers == setOf("gemini"))
                "fallback","withdraw","info","unknown" -> check(frame.providers.isNotEmpty() && !frame.localPlan)
                else -> {
                    val actual = encode(frame)
                    if (expected != actual) failed.add("$id $actual")
                    val refs = frame.tasks.filter { it.op in setOf(Op.READ,Op.EXTEND,Op.STOP,Op.REPLACE) && !it.denied }
                    for (task in refs) check(task.reference == if (id == "T04" || task.op == Op.REPLACE) "previous" else "timer")
                    if (frame.tasks.any { it.op == Op.ONLINE && it.denied }) check(frame.providers.isEmpty())
                    if (frame.tasks.any { it.op == Op.CHOICE }) check(frame.tasks.single().missing.isNotEmpty())
                }
            }
        }
        check(failed.isEmpty()) { failed }
    }

    @Test fun mutationAndEvidence() {
        val ticket = ExecutionControl.Ticket("r","owner")
        val frame = GoalFrame.parse("Jangan pasang timer, pasang timer empat menit dan catat air")
        val allowed = GoalFrame.parse("Pasang timer empat menit dan catat air")
        val changed = GoalFrame.parse("Pasang timer tujuh menit dan catat air")
        val timer = Countdown { 10L }
        fun run(next: GoalFrame) = timer.run(ticket,next) { true }
        check(encode(frame) != encode(allowed) && encode(allowed) != encode(changed))
        check(run(frame).none { it.attempted })
        check(run(changed).single { it.attempted }.text.contains("7 menit"))
        check(run(allowed).none { it.attempted })
        val stop = GoalFrame.parse("Batalkan timer")
        check(timer.run(ticket.copy(owner="other"),stop) { true }.none { it.attempted })
        check(timer.run(ticket.copy(revision="new"),stop) { true }.none { it.attempted })
        check(run(GoalFrame.parse("Cek timer")).single().text.contains("7 menit"))
        check(run(stop).single().state == Countdown.State.VERIFIED)
        check(run(stop).none { it.attempted })
        check(run(allowed).single { it.attempted }.text.contains("4 menit"))
        val chain = GoalFrame.parse("Batalkan timer lalu pasang timer satu menit")
        var valid = true
        var checks = 0
        val result = timer.run(ticket,chain) {
            if (++checks == 4) valid = false
            valid
        }
        check(result.first().state == Countdown.State.UNKNOWN && result.last().state == Countdown.State.HELD)
        check(run(GoalFrame.parse("Cek timer")).single().text.contains("Tidak ada"))
        check(!SemanticProposalValidator.validate(frame,"""{"action":"openApp","target":"Jam"}""").accepted)
    }
}
