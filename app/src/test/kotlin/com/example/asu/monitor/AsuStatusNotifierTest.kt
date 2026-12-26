package com.example.asu.monitor

import com.example.asu.glow.AsuVisualState
import com.example.asu.planner.PlannerStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class AsuStatusNotifierTest {
    @Test
    fun plannerStatusesMapToVisibleStates() {
        assertEquals(AsuVisualState.PLANNING, AsuStatusNotifier.visualStateFor(PlannerStatus.READY))
        assertEquals(AsuVisualState.EXECUTING, AsuStatusNotifier.visualStateFor(PlannerStatus.RUNNING))
        assertEquals(AsuVisualState.WAITING_APPROVAL, AsuStatusNotifier.visualStateFor(PlannerStatus.WAITING_APPROVAL))
        assertEquals(AsuVisualState.WAITING_RESULT, AsuStatusNotifier.visualStateFor(PlannerStatus.WAITING_RESULT))
        assertEquals(AsuVisualState.RESULT_UNKNOWN, AsuStatusNotifier.visualStateFor(PlannerStatus.RESULT_UNKNOWN))
        assertEquals(AsuVisualState.SUCCEEDED, AsuStatusNotifier.visualStateFor(PlannerStatus.SUCCEEDED))
        assertEquals(AsuVisualState.FAILED, AsuStatusNotifier.visualStateFor(PlannerStatus.FAILED))
    }
}
