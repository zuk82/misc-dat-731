package com.example.asu.chat

import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerTaskStatusFormatterTest {
    @Test
    fun formatsEmptyHistory() {
        assertEquals(
            "Belum ada riwayat rencana tugas bertahap.",
            PlannerTaskStatusFormatter.format(emptyList())
        )
    }

    @Test
    fun formatsTaskAndStepCountWithoutChangingOrder() {
        val first = PlannerEntity(
            taskId = "task-1",
            userGoal = "Buka aplikasi",
            status = PlannerStatus.SUCCEEDED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(PlanStep("step-1", "Buka", "openApp", "Kamera", status = PlannerStatus.SUCCEEDED))
            ),
            currentStepIndex = 1,
            checkpoint = "Selesai"
        )
        val second = PlannerEntity(
            taskId = "task-2",
            userGoal = "Cari informasi",
            status = PlannerStatus.RUNNING,
            stepsJson = "[]",
            currentStepIndex = 0,
            checkpoint = "Mencari"
        )

        assertEquals(
            "Riwayat Rencana Tugas (Planner):\n" +
                "• ID: task-1 [SUCCEEDED]\n" +
                "  Tujuan: Buka aplikasi\n" +
                "  Checkpoint: Selesai\n" +
                "  Langkah: 1/1\n" +
                "---\n" +
                "• ID: task-2 [RUNNING]\n" +
                "  Tujuan: Cari informasi\n" +
                "  Checkpoint: Mencari\n" +
                "  Langkah: 0/0",
            PlannerTaskStatusFormatter.format(listOf(first, second))
        )
    }
}
