package com.example.asu.chat

import com.example.asu.llm.GoalFrame

/** Passive, per-orchestrator diagnostics. No logging or storage. */
internal interface LocalObserver {
    fun event(event: GoalEvent) = Unit
    fun frame(frame: GoalFrame)
    fun probe(method: ReadStrategy.Method, status: ReadStrategy.Status) = Unit
    fun history()
    fun timer(minutes: Int)
    fun media(level: Int)
    fun battery(method: String)
    fun scheduled(local: String, delay: Long)
}

/** No free text, slot values, package names, credentials or owner identifiers. */
internal data class GoalEvent(
    val phase: Phase, val schema: Int, val identity: com.example.asu.planner.LocalProjection.Identity,
    val position: Int, val op: GoalFrame.Op, val edges: List<GoalFrame.Edge>,
    val state: Countdown.State? = null, val reason: Hold? = null, val effects: Int = 0
) {
    enum class Phase { PARSER, GOAL, PLANNER, ADAPTER, EVIDENCE }
    enum class Hold { AUTHORITY, CONSTRAINT, MISSING, PREVIEW, DEPENDENCY, METHOD, DUPLICATE, UNAVAILABLE, UNKNOWN }
}
