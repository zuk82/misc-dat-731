package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Observe committed changes. The stop signal is independent of Room invalidation. */
internal object TaskWatch {
    suspend fun await(rows: Flow<PlannerEntity?>, stop: () -> Boolean): String? = coroutineScope {
        if (stop()) return@coroutineScope null
        val started = SystemClock.elapsedRealtime()
        val terminal = async {
            rows.map { it?.status ?: PlannerStatus.RESULT_UNKNOWN }
                .firstOrNull(StageFollowUp::isFinished) ?: PlannerStatus.RESULT_UNKNOWN
        }
        try {
            withTimeoutOrNull(900_000L) {
                while (SystemClock.elapsedRealtime()-started in 0L until 900_000L) {
                    if (stop()) return@withTimeoutOrNull null
                    val result = withTimeoutOrNull(200L) { terminal.await() }
                    if (result != null) return@withTimeoutOrNull result
                }
                PlannerStatus.RESULT_UNKNOWN
            }.let { if (stop()) null else it ?: PlannerStatus.RESULT_UNKNOWN }
        } finally { terminal.cancel() }
    }
}
