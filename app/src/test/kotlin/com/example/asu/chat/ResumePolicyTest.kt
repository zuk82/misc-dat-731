package com.example.asu.chat

import com.example.asu.executor.ToolRegistry
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePolicyTest {
    private fun step(action: String, status: String) =
        PlanStep("s_${action}_${status}", "x", action, "t", status = status)

    @Test
    fun remainingUiStepsAreLimitedToTenMinutes() {
        val steps = listOf(step(ToolRegistry.OPEN_APP, PlannerStatus.SUCCEEDED), step(ToolRegistry.CLICK_TEXT, PlannerStatus.PLANNED))
        assertTrue(ResumePolicy.shouldAutoResume(steps, 5 * 60_000L))
        assertFalse(ResumePolicy.shouldAutoResume(steps, ResumePolicy.UI_MAX_AGE_MS))
        assertFalse(ResumePolicy.shouldAutoResume(steps, 11 * 60_000L))
        assertFalse(ResumePolicy.shouldAutoResume(steps, -1L))
    }

    @Test
    fun termuxAndFileTasksAreLimitedToTwentyFourHours() {
        val termux = listOf(step(ToolRegistry.RUN_TERMUX_SCRIPT, PlannerStatus.PLANNED))
        val readFile = listOf(step(ToolRegistry.READ_FILE, PlannerStatus.PLANNED))
        assertTrue(ResumePolicy.shouldAutoResume(termux, 20 * 60 * 60_000L))
        for (action in listOf(ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT, ToolRegistry.READ_FILE)) {
            val pending = listOf(step(action, PlannerStatus.PLANNED))
            val day = ResumePolicy.TERMUX_MAX_AGE_MS
            assertTrue(ResumePolicy.shouldAutoResume(pending, day - 1))
            assertTrue(ResumePolicy.shouldAutoResume(pending, day))
            assertFalse(ResumePolicy.shouldAutoResume(pending, day + 1))
            assertFalse(ResumePolicy.shouldAutoResume(pending + step(ToolRegistry.OPEN_APP, PlannerStatus.READY),
                ResumePolicy.UI_MAX_AGE_MS))
        }
        assertFalse(ResumePolicy.shouldAutoResume(termux, 25 * 60 * 60_000L))
        assertTrue(ResumePolicy.shouldAutoResume(readFile, 12 * 60 * 60_000L))
        assertFalse(ResumePolicy.shouldAutoResume(readFile, -1L))
    }

    @Test
    fun developerWriteGitAndTestTasksUseTheTwentyFourHourTermuxLimit() {
        listOf(ToolRegistry.WRITE_FILE, ToolRegistry.GIT, ToolRegistry.RUN_TESTS).forEach { action ->
            val steps = listOf(step(action, PlannerStatus.PLANNED))
            assertTrue(ResumePolicy.shouldAutoResume(steps, 12 * 60 * 60_000L))
            assertFalse(ResumePolicy.shouldAutoResume(steps, 25 * 60 * 60_000L))
        }
    }

    @Test
    fun intentAndGestureUiTasksAreLimitedToTenMinutes() {
        listOf(ToolRegistry.OPEN_URI, ToolRegistry.TAP_AT, ToolRegistry.SWIPE).forEach { action ->
            val steps = listOf(step(action, PlannerStatus.PLANNED))
            assertTrue(ResumePolicy.isUiAction(action))
            assertTrue(ResumePolicy.hasRemainingUiSteps(steps))
            assertTrue(ResumePolicy.shouldAutoResume(steps, ResumePolicy.UI_MAX_AGE_MS - 1))
            assertFalse(ResumePolicy.shouldAutoResume(steps, ResumePolicy.UI_MAX_AGE_MS))
            assertFalse(ResumePolicy.shouldAutoResume(steps, ResumePolicy.UI_MAX_AGE_MS + 1))
        }
    }

    @Test
    fun mixedUiAndTermuxTasksUseTheStricterUiLimit() {
        val mixed = listOf(
            step(ToolRegistry.CLICK_TEXT, PlannerStatus.PLANNED),
            step(ToolRegistry.RUN_TERMUX, PlannerStatus.PLANNED)
        )
        assertTrue(ResumePolicy.shouldAutoResume(mixed, 5 * 60_000L))
        assertFalse(ResumePolicy.shouldAutoResume(mixed, 11 * 60_000L))
    }

    @Test
    fun queuedUiStageRecoveryUsesTheTenMinuteCheckpointBoundary() {
        val task = PlannerEntity(
            taskId = "queued_ui",
            userGoal = "Lanjutkan tugas UI",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(listOf(step(ToolRegistry.CLICK_TEXT, PlannerStatus.PLANNED))),
            currentStepIndex = 0,
            updatedAt = 1_000L
        )

        assertFalse(ResumePolicy.shouldAutoResume(task, 1_000L + ResumePolicy.UI_MAX_AGE_MS))
        assertFalse(ResumePolicy.shouldAutoResume(task, 1_001L + ResumePolicy.UI_MAX_AGE_MS))
    }

    @Test
    fun queuedTermuxStageRecoveryRetainsTheTwentyFourHourWindow() {
        val task = PlannerEntity(
            taskId = "queued_termux",
            userGoal = "Lanjutkan tugas Termux",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(listOf(step(ToolRegistry.RUN_TERMUX, PlannerStatus.PLANNED))),
            currentStepIndex = 0,
            updatedAt = 1_000L
        )

        assertTrue(ResumePolicy.shouldAutoResume(task, 1_000L + 12 * 60 * 60_000L))
        assertTrue(ResumePolicy.shouldAutoResume(task, 1_000L + ResumePolicy.TERMUX_MAX_AGE_MS))
        assertFalse(ResumePolicy.shouldAutoResume(task, 1_001L + ResumePolicy.TERMUX_MAX_AGE_MS))
    }

    @Test
    fun completedUiStepsDoNotExpireAReadOnlyOrFinishedTask() {
        val doneUi = listOf(
            step(ToolRegistry.CLICK_TEXT, PlannerStatus.SUCCEEDED),
            step(ToolRegistry.OPEN_URI, PlannerStatus.SUCCEEDED),
            step(ToolRegistry.TAP_AT, PlannerStatus.SUCCEEDED),
            step(ToolRegistry.SWIPE, PlannerStatus.SUCCEEDED)
        )
        assertTrue(ResumePolicy.shouldAutoResume(doneUi, 48 * 60 * 60_000L))
        assertTrue(ResumePolicy.shouldAutoResume(emptyList(), 48 * 60 * 60_000L))
    }
}
