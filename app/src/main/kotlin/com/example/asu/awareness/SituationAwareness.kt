package com.example.asu.awareness

import android.os.SystemClock
import java.util.ArrayDeque

/**
 * Correlation identity for one planner dispatch attempt. Observation metadata only:
 * this object is never authorization or proof of a successful action.
 */
data class OperationCorrelation(
    val taskId: String,
    val stepId: String,
    val operationId: String,
    val attemptId: String,
    val targetPackage: String = "",
    val authorizationGeneration: Long = 0L
) {
    init {
        require(taskId.isNotBlank() && taskId.length <= 128)
        require(stepId.isNotBlank() && stepId.length <= 128)
        require(operationId.isNotBlank() && operationId.length <= 128)
        require(attemptId.isNotBlank() && attemptId.length <= 128)
        require(targetPackage.isEmpty() || PACKAGE_NAME.matches(targetPackage))
        require(authorizationGeneration >= 0L)
    }

    companion object {
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_.]{0,159}")
    }
}

class AwarenessLease internal constructor(
    internal val serviceEpoch: Long,
    internal val operationGeneration: Long,
    internal val correlation: OperationCorrelation
)

data class AccessibilityPulse(
    val sequence: Long,
    val eventType: Int,
    val packageName: String,
    val windowId: Int,
    val contentChangeTypes: Int,
    val atUptimeMs: Long
)

data class FreshAwarenessObservation(
    val correlation: OperationCorrelation,
    val pulse: AccessibilityPulse,
    val ageMs: Long
)

enum class AwarenessAcceptStatus {
    ACCEPTED, NO_SERVICE, WRONG_SESSION, NO_ACTIVE_OPERATION, INVALID_EVENT,
    STALE_EVENT, DUPLICATE_EVENT, OUT_OF_ORDER_EVENT, TARGET_CHANGED
}

/**
 * Bounded, process-local event ledger. It retains only package/window/event metadata;
 * it never retains AccessibilityEvent, AccessibilityNodeInfo, text, URLs or payloads.
 * Callers must bind a new lease for every task/step/attempt and finish it after use.
 */
class AwarenessEventLedger(
    private val uptimeClock: () -> Long,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS
) {
    private data class Fingerprint(
        val eventType: Int, val packageName: String, val windowId: Int,
        val contentChangeTypes: Int, val atUptimeMs: Long
    )

    private var serviceEpoch = 0L
    private var operationGeneration = 0L
    private var sequence = 0L
    private var connected = false
    private var active: OperationCorrelation? = null
    private var pinnedTarget: String? = null
    private var operationStartedAtUptimeMs: Long? = null
    private var latest: AccessibilityPulse? = null
    private val recentFingerprints = ArrayDeque<Fingerprint>()
    private val fingerprintSet = HashSet<Fingerprint>()

    init { require(maxAgeMs in 1L..60_000L) }

    @Synchronized
    fun connect(): Long {
        serviceEpoch = next(serviceEpoch)
        connected = true
        clearOperation()
        sequence = 0L
        return serviceEpoch
    }

    @Synchronized
    fun disconnect(epoch: Long): Boolean {
        if (!connected || epoch != serviceEpoch) return false
        connected = false
        serviceEpoch = next(serviceEpoch)
        clearOperation()
        return true
    }

    @Synchronized
    fun interrupt(epoch: Long): Boolean {
        if (!connected || epoch != serviceEpoch) return false
        invalidateOperation()
        return true
    }

    @Synchronized
    fun bind(correlation: OperationCorrelation): AwarenessLease? {
        if (!connected) return null
        val startedAt = safeNow() ?: return null
        operationGeneration = next(operationGeneration)
        active = correlation
        pinnedTarget = correlation.targetPackage.takeIf { it.isNotBlank() }
        operationStartedAtUptimeMs = startedAt
        latest = null
        clearFingerprints()
        return AwarenessLease(serviceEpoch, operationGeneration, correlation)
    }

    @Synchronized
    fun observe(
        epoch: Long, eventType: Int, packageName: String?, windowId: Int,
        contentChangeTypes: Int, atUptimeMs: Long
    ): AwarenessAcceptStatus {
        if (!connected) return AwarenessAcceptStatus.NO_SERVICE
        if (epoch != serviceEpoch) return AwarenessAcceptStatus.WRONG_SESSION
        if (active == null) return AwarenessAcceptStatus.NO_ACTIVE_OPERATION
        val pkg = packageName?.takeIf { PACKAGE_NAME.matches(it) }
            ?: return AwarenessAcceptStatus.INVALID_EVENT
        if (eventType !in ACCEPTED_EVENT_TYPES || windowId < -1 || atUptimeMs < 0L)
            return AwarenessAcceptStatus.INVALID_EVENT

        val now = safeNow() ?: return AwarenessAcceptStatus.INVALID_EVENT
        val operationStart = operationStartedAtUptimeMs
            ?: return AwarenessAcceptStatus.NO_ACTIVE_OPERATION
        // A previous task/step's event is stale even if it fits the generic age window.
        if (atUptimeMs < operationStart) return AwarenessAcceptStatus.STALE_EVENT
        val age = now - atUptimeMs
        if (age !in 0L..maxAgeMs) return AwarenessAcceptStatus.STALE_EVENT

        val target = pinnedTarget
        if (target != null && target != pkg) {
            if (eventType == 32 && atUptimeMs >= (latest?.atUptimeMs ?: operationStart)) {
                latest = null
                operationStartedAtUptimeMs = atUptimeMs
            }
            return AwarenessAcceptStatus.TARGET_CHANGED
        }

        val fingerprint = Fingerprint(eventType, pkg, windowId, contentChangeTypes, atUptimeMs)
        if (fingerprint in fingerprintSet) return AwarenessAcceptStatus.DUPLICATE_EVENT
        val previous = latest
        if (previous != null && atUptimeMs < previous.atUptimeMs)
            return AwarenessAcceptStatus.OUT_OF_ORDER_EVENT

        if (pinnedTarget == null) pinnedTarget = pkg
        sequence = next(sequence)
        latest = AccessibilityPulse(sequence, eventType, pkg, windowId, contentChangeTypes, atUptimeMs)
        rememberFingerprint(fingerprint)
        return AwarenessAcceptStatus.ACCEPTED
    }

    @Synchronized
    fun snapshot(lease: AwarenessLease): FreshAwarenessObservation? {
        if (!isCurrent(lease)) return null
        val pulse = latest ?: return null
        val now = safeNow() ?: return null
        val age = now - pulse.atUptimeMs
        if (age !in 0L..maxAgeMs) {
            latest = null
            clearFingerprints()
            return null
        }
        return FreshAwarenessObservation(
            lease.correlation.copy(targetPackage = pinnedTarget ?: lease.correlation.targetPackage),
            pulse, age
        )
    }

    @Synchronized
    fun switchTarget(lease: AwarenessLease, packageName: String): Boolean {
        if (!isCurrent(lease) || !PACKAGE_NAME.matches(packageName)) return false
        operationStartedAtUptimeMs = safeNow() ?: return false
        pinnedTarget = packageName
        latest = null
        clearFingerprints()
        return true
    }

    @Synchronized
    fun finish(lease: AwarenessLease): Boolean {
        if (!isCurrent(lease)) return false
        invalidateOperation()
        return true
    }

    @Synchronized
    fun invalidateAuthorization(): Long {
        operationGeneration = next(operationGeneration)
        clearOperationFields()
        return operationGeneration
    }

    @Synchronized
    fun isConnected(): Boolean = connected

    private fun isCurrent(lease: AwarenessLease): Boolean =
        connected && lease.serviceEpoch == serviceEpoch &&
            lease.operationGeneration == operationGeneration && active == lease.correlation

    private fun invalidateOperation() {
        operationGeneration = next(operationGeneration)
        clearOperationFields()
    }

    private fun clearOperation() {
        operationGeneration = next(operationGeneration)
        clearOperationFields()
    }

    private fun clearOperationFields() {
        active = null
        pinnedTarget = null
        operationStartedAtUptimeMs = null
        latest = null
        clearFingerprints()
    }

    private fun rememberFingerprint(value: Fingerprint) {
        if (!fingerprintSet.add(value)) return
        recentFingerprints.addLast(value)
        while (recentFingerprints.size > MAX_RECENT_FINGERPRINTS) {
            fingerprintSet.remove(recentFingerprints.removeFirst())
        }
    }

    private fun clearFingerprints() {
        recentFingerprints.clear()
        fingerprintSet.clear()
    }

    private fun safeNow(): Long? = try { uptimeClock().takeIf { it >= 0L } }
    catch (_: RuntimeException) { null }

    private fun next(value: Long): Long = if (value == Long.MAX_VALUE) 1L else value + 1L

    companion object {
        const val DEFAULT_MAX_AGE_MS = 5_000L
        private const val MAX_RECENT_FINGERPRINTS = 64
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_.]{0,159}")
        // Android AccessibilityEvent constants, mirrored here to keep the ledger narrow.
        private val ACCEPTED_EVENT_TYPES = setOf(1, 8, 16, 32, 2048, 4096, 4194304)
    }
}

/** Narrow Android adapter used by AccessibilityService and the planner. */
object AndroidAwarenessBridge : com.example.asu.core.AccessibilityAwarenessPort, com.example.asu.core.PlannerAwarenessPort {
    private val ledger = AwarenessEventLedger({ SystemClock.uptimeMillis() })

    override fun onServiceConnected(): Long = ledger.connect()

    override fun onAccessibilityEvent(
        serviceEpoch: Long, eventType: Int, packageName: String?, windowId: Int,
        contentChangeTypes: Int, eventTimeUptimeMs: Long
    ) {
        ledger.observe(serviceEpoch, eventType, packageName, windowId, contentChangeTypes, eventTimeUptimeMs)
    }

    fun bindOperation(correlation: OperationCorrelation): AwarenessLease? = ledger.bind(correlation)

    override fun bindOperation(
        taskId: String, stepId: String, operationId: String, attemptId: String, targetPackage: String
    ): com.example.asu.core.PlannerAwarenessLease? {
        val lease = ledger.bind(OperationCorrelation(taskId, stepId, operationId, attemptId, targetPackage))
            ?: return null
        return com.example.asu.core.PlannerAwarenessLease(lease)
    }
    fun current(lease: AwarenessLease): FreshAwarenessObservation? = ledger.snapshot(lease)
    fun switchTarget(lease: AwarenessLease, packageName: String): Boolean = ledger.switchTarget(lease, packageName)
    fun finishOperation(lease: AwarenessLease): Boolean = ledger.finish(lease)

    override fun switchTarget(lease: com.example.asu.core.PlannerAwarenessLease, packageName: String): Boolean =
        (lease.token as? AwarenessLease)?.let { ledger.switchTarget(it, packageName) } ?: false

    override fun finishOperation(lease: com.example.asu.core.PlannerAwarenessLease): Boolean =
        (lease.token as? AwarenessLease)?.let(ledger::finish) ?: false
    override fun onInterrupt(serviceEpoch: Long) { ledger.interrupt(serviceEpoch) }
    override fun onServiceDisconnected(serviceEpoch: Long) { ledger.disconnect(serviceEpoch) }
    fun invalidateForAuthorizationChange(): Long = ledger.invalidateAuthorization()
}
