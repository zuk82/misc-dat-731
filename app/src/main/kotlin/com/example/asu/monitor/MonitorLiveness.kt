package com.example.asu.monitor

import android.os.SystemClock

/**
 * Status proses monitor yang dapat dibuktikan oleh proses aSu sendiri.
 * ACTIVE selalu bergantung pada heartbeat service yang masih segar.
 */
enum class MonitorLiveness {
    UNKNOWN,
    START_REQUESTED,
    ACTIVE,
    DISCONNECTED,
    STOP_REQUESTED,
    STOPPED,
    FAILED,
}

internal const val MONITOR_LIVENESS_HEARTBEAT_INTERVAL_MS = 5_000L
internal const val MONITOR_LIVENESS_HEARTBEAT_TIMEOUT_MS = 15_000L
internal const val MONITOR_LIVENESS_REQUEST_TIMEOUT_MS = 30_000L

data class MonitorLivenessSnapshot(
    val state: MonitorLiveness,
    val revision: Long,
    val changedAtElapsedMs: Long,
    val lastHeartbeatElapsedMs: Long?,
)

/**
 * Pure resolver for deterministic tests. A stale or clock-inconsistent state
 * is UNKNOWN; a request or heartbeat is never treated as permanent proof.
 */
internal fun resolveMonitorLivenessSnapshot(
    state: MonitorLiveness,
    changedAtElapsedMs: Long,
    lastHeartbeatElapsedMs: Long?,
    nowElapsedMs: Long,
): MonitorLiveness {
    if (nowElapsedMs < changedAtElapsedMs) return MonitorLiveness.UNKNOWN
    return when (state) {
        MonitorLiveness.ACTIVE -> {
            val heartbeat = lastHeartbeatElapsedMs
            if (heartbeat != null &&
                nowElapsedMs >= heartbeat &&
                nowElapsedMs - heartbeat <= MONITOR_LIVENESS_HEARTBEAT_TIMEOUT_MS
            ) MonitorLiveness.ACTIVE else MonitorLiveness.UNKNOWN
        }
        MonitorLiveness.START_REQUESTED,
        MonitorLiveness.STOP_REQUESTED -> {
            if (nowElapsedMs - changedAtElapsedMs <= MONITOR_LIVENESS_REQUEST_TIMEOUT_MS) {
                state
            } else {
                MonitorLiveness.UNKNOWN
            }
        }
        else -> state
    }
}

object MonitorLivenessStore {
    private val lock = Any()
    private var current = MonitorLivenessSnapshot(
        MonitorLiveness.UNKNOWN,
        0L,
        SystemClock.elapsedRealtime(),
        null,
    )

    fun snapshot(): MonitorLivenessSnapshot = synchronized(lock) {
        current.copy(
            state = resolveMonitorLivenessSnapshot(
                state = current.state,
                changedAtElapsedMs = current.changedAtElapsedMs,
                lastHeartbeatElapsedMs = current.lastHeartbeatElapsedMs,
                nowElapsedMs = SystemClock.elapsedRealtime(),
            )
        )
    }

    fun mark(state: MonitorLiveness): MonitorLivenessSnapshot = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        current = MonitorLivenessSnapshot(
            state = state,
            revision = current.revision + 1L,
            changedAtElapsedMs = now,
            lastHeartbeatElapsedMs = if (state == MonitorLiveness.ACTIVE) now else null,
        )
        current
    }

    /** Called only by the live MonitorService heartbeat runnable. */
    fun heartbeat(): Boolean = synchronized(lock) {
        if (current.state != MonitorLiveness.ACTIVE) return@synchronized false
        current = current.copy(lastHeartbeatElapsedMs = SystemClock.elapsedRealtime())
        true
    }

    /** Only tests may reset process-local state between independent scenarios. */
    internal fun resetForTests() = synchronized(lock) {
        current = MonitorLivenessSnapshot(
            MonitorLiveness.UNKNOWN,
            0L,
            SystemClock.elapsedRealtime(),
            null,
        )
    }
}

internal fun MonitorLiveness.userLabel(): String = when (this) {
    MonitorLiveness.UNKNOWN -> "Status layanan belum diketahui"
    MonitorLiveness.START_REQUESTED -> "Permintaan start layanan diajukan"
    MonitorLiveness.ACTIVE -> "Layanan monitor aktif"
    MonitorLiveness.DISCONNECTED -> "Layanan monitor terputus"
    MonitorLiveness.STOP_REQUESTED -> "Permintaan stop layanan diajukan"
    MonitorLiveness.STOPPED -> "Layanan monitor berhenti"
    MonitorLiveness.FAILED -> "Layanan monitor gagal dijalankan"
}
