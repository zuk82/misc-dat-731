package com.example.asu.planner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlannerCompletionPolicyTest {

    private fun step(status: String): PlanStep = PlanStep(
        stepId = "step_$status",
        description = "test",
        action = "openApp",
        target = "test",
        status = status
    )

    @Test
    fun blockedTakesPrecedenceOverFailed() {
        assertEquals(
            PlannerStatus.BLOCKED,
            PlannerCompletionPolicy.failureStatus(
                listOf(step(PlannerStatus.FAILED), step(PlannerStatus.BLOCKED))
            )
        )
    }

    @Test
    fun failedIsReturnedWhenNoStepIsBlocked() {
        assertEquals(
            PlannerStatus.FAILED,
            PlannerCompletionPolicy.failureStatus(
                listOf(step(PlannerStatus.SUCCEEDED), step(PlannerStatus.FAILED))
            )
        )
    }

    @Test
    fun failureStatusIsNullWhenNoStepFailedOrBlocked() {
        assertNull(
            PlannerCompletionPolicy.failureStatus(
                listOf(step(PlannerStatus.SUCCEEDED), step(PlannerStatus.RESULT_UNKNOWN))
            )
        )
    }

    @Test
    fun waitingResultHasHighestIncompletePriority() {
        assertEquals(
            PlannerStatus.WAITING_RESULT,
            PlannerCompletionPolicy.incompleteStatus(
                listOf(
                    step(PlannerStatus.WAITING_APPROVAL),
                    step(PlannerStatus.CANCELLED),
                    step(PlannerStatus.RESULT_UNKNOWN),
                    step(PlannerStatus.WAITING_RESULT)
                )
            )
        )
    }

    @Test
    fun waitingApprovalTakesPrecedenceOverCancelledAndUnknown() {
        assertEquals(
            PlannerStatus.WAITING_APPROVAL,
            PlannerCompletionPolicy.incompleteStatus(
                listOf(step(PlannerStatus.CANCELLED), step(PlannerStatus.RESULT_UNKNOWN), step(PlannerStatus.WAITING_APPROVAL))
            )
        )
    }

    @Test
    fun cancelledIsPreservedWhenNoWaitStateExists() {
        assertEquals(
            PlannerStatus.CANCELLED,
            PlannerCompletionPolicy.incompleteStatus(
                listOf(step(PlannerStatus.CANCELLED), step(PlannerStatus.RESULT_UNKNOWN))
            )
        )
    }

    @Test
    fun otherIncompleteStatusesRemainUnknown() {
        assertEquals(
            PlannerStatus.RESULT_UNKNOWN,
            PlannerCompletionPolicy.incompleteStatus(
                listOf(step(PlannerStatus.RUNNING), step(PlannerStatus.READY))
            )
        )
    }

    @Test
    fun emptyIncompleteStepsHaveNoUnresolvedStatus() {
        assertNull(PlannerCompletionPolicy.incompleteStatus(emptyList()))
    }

    @Test
    fun emptyPlanHasNoFailureStatus() {
        assertNull(PlannerCompletionPolicy.failureStatus(emptyList()))
    }
}
