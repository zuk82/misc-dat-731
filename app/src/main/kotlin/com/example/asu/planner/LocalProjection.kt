package com.example.asu.planner

import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op

/** In-process projection only. These actions are never tool names or persisted grants. */
internal class LocalProjection(private val frame: GoalFrame) {
    data class Identity(val goal: String, val node: String, val objectId: String, val version: Long)
    data class Receipt(val identity: Identity, val operation: String, val observation: String,
                       val effect: String?, val verified: Boolean, val consumed: String? = null)
    data class Entry(val node: GoalFrame.Node, val step: PlanStep) {
        val writes = node.task.op !in setOf(Op.CALC,Op.NOTE,Op.READ,Op.WORK,Op.SHELL_STATUS,Op.POWER,Op.STORAGE,Op.MEDIA_LEVEL,
            Op.CHECK_SCHEDULE,Op.OTHER,Op.CHOICE,Op.ONLINE,Op.WEB,Op.DEPENDENT)
        val resource = when (node.task.op) {
            Op.START,Op.EXTEND,Op.READ,Op.REPLACE,Op.STOP -> "clock"
            Op.VOLUME,Op.MEDIA_LEVEL -> "media"
            Op.AT,Op.REMIND,Op.CANCEL_REMINDER,Op.RESCHEDULE,Op.CHECK_SCHEDULE ->
                if (node.task.qualifier=="persistent") "persistent" else "reminder"
            else -> node.task.op.name
        }
    }

    private fun stepId(id: Int) = "${frame.turn.id}/$id"
    val entries = frame.graph.map { node ->
        val sources = node.edges.filter { it.kind == GoalFrame.EdgeKind.EVIDENCE }.map { stepId(it.source) }
        Entry(node,PlanStep(stepId(node.id),node.task.op.completion,"local.${node.task.op}",
            node.task.recipient.ifBlank { node.task.value },node.task.qualifier,sources))
    }
    private val byStep = entries.associateBy { it.step.stepId }
    private val receipts = mutableMapOf<String,Receipt>()

    // Payload exists only for this invocation. Receipts retain opaque observation IDs.
    data class Input(val producer: Identity, val operation: String, val kind: Op,
                     val observation: String, val acquired: Long, val body: String)
    private val values = mutableMapOf<String,Input>()
    private val consumed = mutableMapOf<String,String>()
    fun publish(entry: Entry, proof: Receipt, body: String, acquired: Long) {
        val key = entry.step.stepId
        if (proof.verified && receipts[key] === proof && proof.operation==key &&
            proof.identity.goal==frame.turn.id && proof.identity.node==key &&
            entry.node.constraints.isEmpty() && body.isNotBlank())
            values[key] = Input(proof.identity,key,entry.node.task.op,proof.observation,acquired,body)
    }

    fun input(entry: Entry): Input? = entry.node.dataSource?.let { values[stepId(it)] }

    fun accept(entry: Entry, actual: Input, now: Long): Boolean {
        val expected = input(entry) ?: return false
        if (expected!=actual || blockedBy(entry)!=null || entry.node.constraints.isNotEmpty() ||
            actual.kind!=Op.CALC && now-actual.acquired !in 0L..3000L) return false
        consumed[entry.step.stepId] = actual.observation
        return true
    }

    fun blockedBy(entry: Entry): Int? = entry.step.dependencies.firstNotNullOfOrNull { id ->
        val source = byStep.getValue(id)
        val proof = receipts[id]
        source.node.id.takeUnless { proof?.verified == true && proof.operation == id &&
            (source.node.dataSource==null || proof.consumed!=null && proof.consumed==input(source)?.observation) }
    }

    fun record(entry: Entry, identity: Identity, verified: Boolean, attempted: Boolean): Receipt {
        val id = entry.step.stepId
        val proof = Receipt(identity,id,java.util.UUID.randomUUID().toString(),
            "effect/$id".takeIf { attempted && entry.writes },verified,consumed[id])
        check(receipts.put(id,proof) == null)
        entry.step.status = when {
            verified -> PlannerStatus.SUCCEEDED
            proof.effect != null -> PlannerStatus.RESULT_UNKNOWN
            else -> PlannerStatus.BLOCKED
        }
        return proof
    }
}
