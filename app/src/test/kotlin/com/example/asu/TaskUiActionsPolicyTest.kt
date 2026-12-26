package com.example.asu

import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskUiActionsPolicyTest {
    private fun task(
        status: String = PlannerStatus.READY,
        stepStatus: String = PlannerStatus.PLANNED,
        currentStepIndex: Int = 0,
        stopAfterResult: Boolean = false
    ): PlannerEntity {
        val step = PlanStep(
            stepId = "s1",
            description = "Safe task action",
            action = "openApp",
            target = "com.example.target",
            status = stepStatus,
            stopAfterResult = stopAfterResult
        )
        return PlannerEntity(
            taskId = "task-ui-resume-policy",
            userGoal = "Open target",
            status = status,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            currentStepIndex = currentStepIndex
        )
    }

    @Test
    fun resumeIsLimitedToQueuedRowsWithAnExistingCurrentStep() {
        assertTrue(TaskUiActions.resumable(task(status = PlannerStatus.PLANNED)))
        assertTrue(TaskUiActions.resumable(task(status = PlannerStatus.READY)))
        assertFalse(TaskUiActions.resumable(task(status = PlannerStatus.RUNNING)))
        assertFalse(TaskUiActions.resumable(task(status = PlannerStatus.WAITING_RESULT)))
        assertFalse(TaskUiActions.resumable(task(status = PlannerStatus.RESULT_UNKNOWN)))
        assertFalse(TaskUiActions.resumable(task(currentStepIndex = 1)))
    }

    @Test
    fun resumeRejectsApprovalInFlightUnknownAndStopAfterResultSteps() {
        for (state in listOf(
            PlannerStatus.WAITING_APPROVAL,
            PlannerStatus.RUNNING,
            PlannerStatus.RESULT_UNKNOWN,
            PlannerStatus.WAITING_RESULT
        )) {
            assertFalse("A $state step must be inspected or resolved, not resumed blindly",
                TaskUiActions.resumable(task(stepStatus = state)))
        }
        assertFalse(TaskUiActions.resumable(task(stopAfterResult = true)))
    }
}
