package com.example.asu.chat

import com.example.asu.planner.PlannerExecutionEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerExecutionEventFormatterTest {
    @Test
    fun formatsStepProgressAndCheckpoint() {
        val event = PlannerExecutionEvent(
            taskId = "task-123",
            status = "RUNNING",
            currentStepIndex = 1,
            completedSteps = 2,
            totalSteps = 5,
            checkpoint = "Membuka aplikasi"
        )

        assertEquals(
            "🔄 Tugas task-123 [RUNNING] — 2/5 langkah: Membuka aplikasi",
            PlannerExecutionEventFormatter.format(event)
        )
    }

    @Test
    fun usesCheckpointLabelWhenThereAreNoSteps() {
        val event = PlannerExecutionEvent(
            taskId = "task-empty",
            status = "RESULT_UNKNOWN",
            currentStepIndex = 0,
            completedSteps = 0,
            totalSteps = 0,
            checkpoint = "Perlu inspeksi"
        )

        assertEquals(
            "🔄 Tugas task-empty [RESULT_UNKNOWN] — checkpoint: Perlu inspeksi",
            PlannerExecutionEventFormatter.format(event)
        )
    }
}
