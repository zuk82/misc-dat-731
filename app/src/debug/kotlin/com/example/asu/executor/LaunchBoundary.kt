package com.example.asu.executor

/** Debug-only synchronous observer. Cannot grant a claim or replace a guard. */
internal object LaunchBoundary {
    val listener = ThreadLocal<(String) -> Unit>()
    fun reached(point: String) { listener.get()?.invoke(point) }
}
