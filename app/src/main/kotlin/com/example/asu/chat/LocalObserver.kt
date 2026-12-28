package com.example.asu.chat

import com.example.asu.llm.GoalFrame

/** Passive, per-orchestrator diagnostics. No logging or storage. */
internal interface LocalObserver {
    fun frame(frame: GoalFrame)
    fun probe(method: ReadStrategy.Method, status: ReadStrategy.Status) = Unit
    fun history()
    fun timer(minutes: Int)
    fun media(level: Int)
    fun battery(method: String)
    fun scheduled(local: String, delay: Long)
}
