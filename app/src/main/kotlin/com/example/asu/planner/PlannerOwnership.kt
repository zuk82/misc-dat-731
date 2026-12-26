package com.example.asu.planner

import java.util.concurrent.ConcurrentHashMap

/** Liveness hint for startup recovery in this process. Room owns the claim. */
internal object PlannerOwnership {
    private val owners = ConcurrentHashMap<String, Int>()
    fun enter(id: String) { owners.compute(id) { _, count -> (count ?: 0) + 1 } }
    fun active(id: String) = owners.containsKey(id)
    fun leave(id: String) { owners.computeIfPresent(id) { _, count -> if (count == 1) null else count - 1 } }
}

internal enum class StopResult(val message: String) {
    CANCELLED("Tugas dibatalkan sebelum langkah berikutnya."),
    PENDING("Kelanjutan dihentikan. Hasil tindakan masih perlu diperiksa."),
    UNCHANGED("Status tugas sudah berubah atau hasil belum pasti. Periksa riwayat.")
}

/** Preserve the exact operation and its evidence until the callback or recovery arrives. */
internal fun PlannerEntity.withStopRequest(): PlannerEntity? {
    val steps = parseStepsStructural() ?: return null
    val step = steps.getOrNull(currentStepIndex) ?: return null
    if (step.stopAfterResult || step.status !in setOf(PlannerStatus.RUNNING, PlannerStatus.WAITING_RESULT)) return null
    if (step.status == PlannerStatus.RUNNING && step.dispatchStarted == false) return null
    step.stopAfterResult = true
    return copy(stepsJson = PlannerEntity.serializeSteps(steps))
}

internal suspend fun PlannerDao.cancelObserved(row: PlannerEntity): StopResult {
    if (row.status !in setOf(PlannerStatus.PLANNED, PlannerStatus.READY, PlannerStatus.WAITING_APPROVAL,
            PlannerStatus.RUNNING, PlannerStatus.WAITING_RESULT)) return StopResult.UNCHANGED
    val pending = row.withStopRequest()
    val steps = row.parseStepsStructural() ?: return StopResult.UNCHANGED
    if (pending == null && (row.status == PlannerStatus.WAITING_RESULT || steps.any {
            it.stopAfterResult || it.status == PlannerStatus.WAITING_RESULT || it.status == PlannerStatus.RESULT_UNKNOWN ||
                (it.status == PlannerStatus.RUNNING && it.dispatchStarted != false)
        })) return StopResult.UNCHANGED
    val current = steps.getOrNull(row.currentStepIndex)
    val beforeDispatch = current?.status == PlannerStatus.RUNNING && current.dispatchStarted == false
    if (beforeDispatch) current?.status = PlannerStatus.CANCELLED
    val next = pending ?: row.copy(status = PlannerStatus.CANCELLED,
        stepsJson = if (beforeDispatch) PlannerEntity.serializeSteps(steps) else row.stepsJson,
        checkpoint = StopResult.CANCELLED.message, updatedAt = System.currentTimeMillis())
    if (compareAndSet(row, next) != 1) return StopResult.UNCHANGED
    return if (pending == null) StopResult.CANCELLED else StopResult.PENDING
}

internal fun PlannerEntity.honorStop(previous: PlannerEntity): PlannerEntity {
    if (previous.parseStepsStructural()?.getOrNull(previous.currentStepIndex)?.stopAfterResult != true) return this
    val steps = parseStepsStructural() ?: return this
    val step = steps.getOrNull(previous.currentStepIndex) ?: return this
    step.stopAfterResult = true
    val waiting = status in setOf(PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN,
        PlannerStatus.FAILED, PlannerStatus.BLOCKED)
    return copy(status = if (waiting) status else PlannerStatus.CANCELLED,
        stepsJson = PlannerEntity.serializeSteps(steps),
        checkpoint = if (waiting) checkpoint else StopResult.CANCELLED.message)
}
