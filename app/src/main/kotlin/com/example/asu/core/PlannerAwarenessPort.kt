package com.example.asu.core

/**
 * Opaque planner-facing lease. The awareness feature owns its token and lifecycle;
 * planner code can only ask the registered port to switch target or finish it.
 */
class PlannerAwarenessLease internal constructor(internal val token: Any)

/** Narrow planner contract for bounded, observation-only accessibility correlation. */
interface PlannerAwarenessPort {
    fun bindOperation(
        taskId: String,
        stepId: String,
        operationId: String,
        attemptId: String,
        targetPackage: String
    ): PlannerAwarenessLease?

    fun switchTarget(lease: PlannerAwarenessLease, packageName: String): Boolean
    fun finishOperation(lease: PlannerAwarenessLease): Boolean
}

/** Registered by the application composition root; core never imports awareness. */
object PlannerAwarenessRegistry {
    @Volatile
    var current: PlannerAwarenessPort? = null
        private set

    fun register(port: PlannerAwarenessPort) {
        current = port
    }

    fun unregister(port: PlannerAwarenessPort) {
        if (current === port) current = null
    }
}
