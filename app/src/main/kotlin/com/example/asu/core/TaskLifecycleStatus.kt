package com.example.asu.core

/** Stable persisted task status vocabulary shared without depending on Planner. */
object TaskLifecycleStatus {
    const val PLANNED = "PLANNED"
    const val READY = "READY"
    const val RUNNING = "RUNNING"
    const val WAITING_APPROVAL = "WAITING_APPROVAL"
    const val WAITING_RESULT = "WAITING_RESULT"
    const val SUCCEEDED = "SUCCEEDED"
    const val FAILED = "FAILED"
    const val BLOCKED = "BLOCKED"
    const val CANCELLED = "CANCELLED"
    const val RESULT_UNKNOWN = "RESULT_UNKNOWN"

    fun isTerminal(status: String): Boolean =
        status == SUCCEEDED || status == FAILED || status == BLOCKED || status == CANCELLED
}
