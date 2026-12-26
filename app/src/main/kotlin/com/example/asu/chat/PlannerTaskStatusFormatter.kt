package com.example.asu.chat

import com.example.asu.planner.PlannerEntity

/** Pure presentation helper for planner history shown in chat; keeps display formatting out of orchestration. */
internal object PlannerTaskStatusFormatter {
    fun format(tasks: List<PlannerEntity>): String {
        if (tasks.isEmpty()) return "Belum ada riwayat rencana tugas bertahap."
        return "Riwayat Rencana Tugas (Planner):\n" + tasks.joinToString("\n---\n") { task ->
            val steps = task.parseSteps()
            "• ID: ${task.taskId} [${task.status}]\n" +
                "  Tujuan: ${task.userGoal}\n" +
                "  Checkpoint: ${task.checkpoint}\n" +
                "  Langkah: ${task.currentStepIndex}/${steps.size}"
        }
    }
}
