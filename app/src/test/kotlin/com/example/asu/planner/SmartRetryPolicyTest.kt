package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRetryPolicyTest {
    private fun step(
        action: String = ToolRegistry.OPEN_APP,
        retryCount: Int = 0,
        maxRetries: Int = 2
    ) = PlanStep(
        stepId = "retry-step",
        description = "Buka aplikasi target",
        action = action,
        target = "Target",
        retryCount = retryCount,
        maxRetries = maxRetries
    )

    private fun lockTimeout() = ActionResult(
        ActionStatus.FAILED,
        "Antrean eksekusi sibuk (timeout lock) setelah menunggu."
    )

    @Test
    fun retriesOnlyOpenAppWhenAnIdempotentActionHitsKnownLockTimeout() {
        assertTrue(SmartRetryPolicy.shouldRetry(step(), lockTimeout()))
        assertTrue(SmartRetryPolicy.shouldRetry(step(retryCount = 1), lockTimeout()))
        assertFalse(SmartRetryPolicy.shouldRetry(step(retryCount = 2), lockTimeout()))
        assertFalse(SmartRetryPolicy.shouldRetry(step(maxRetries = 0), lockTimeout()))
    }

    @Test
    fun retryBudgetIsClampedToPolicyMaximum() {
        assertTrue(SmartRetryPolicy.shouldRetry(step(maxRetries = 99), lockTimeout()))
        assertFalse(SmartRetryPolicy.shouldRetry(step(retryCount = 2, maxRetries = 99), lockTimeout()))
    }

    @Test
    fun idempotentMetadataDoesNotExpandRetryBeyondExplicitOpenAppAllowlist() {
        listOf(
            ToolRegistry.WEB_SEARCH,
            ToolRegistry.WEB_OPEN,
            ToolRegistry.OBSERVE_SCREEN,
            ToolRegistry.READ_FILE,
            ToolRegistry.LIST_DIR
        ).forEach { action ->
            assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, ToolRegistry.find(action)?.retrySafety)
            assertFalse(action, SmartRetryPolicy.shouldRetry(step(action), lockTimeout()))
        }
    }

    @Test
    fun stateDependentAndSideEffectingActionsAreNeverRetried() {
        listOf(
            ToolRegistry.CLICK_TEXT,
            ToolRegistry.TYPE_TEXT,
            ToolRegistry.SCROLL,
            ToolRegistry.GLOBAL_BACK,
            ToolRegistry.RUN_TERMUX,
            ToolRegistry.RUN_TERMUX_SCRIPT,
            ToolRegistry.WRITE_FILE,
            ToolRegistry.GIT,
            ToolRegistry.RUN_TESTS
        ).forEach { action ->
            assertFalse(action, SmartRetryPolicy.shouldRetry(step(action), lockTimeout()))
        }
    }

    @Test
    fun retriesOnlyExplicitFailedStatus() {
        listOf(
            ActionStatus.SUCCEEDED,
            ActionStatus.DISPATCHED,
            ActionStatus.RESULT_UNKNOWN,
            ActionStatus.NEED_APPROVAL,
            ActionStatus.TIMED_OUT,
            ActionStatus.REJECTED
        ).forEach { status ->
            assertFalse(status.name, SmartRetryPolicy.shouldRetry(
                step(),
                ActionResult(status, "Antrean eksekusi sibuk (timeout lock)")
            ))
        }
    }

    @Test
    fun ordinaryFailuresAndPolicyErrorsAreNotRetried() {
        listOf(
            "Aplikasi tidak ditemukan.",
            "Target tidak tersedia.",
            "Izin ditolak oleh sistem.",
            "Aksi diblokir oleh Policy.",
            "Accessibility node tidak ditemukan."
        ).forEach { message ->
            assertFalse(message, SmartRetryPolicy.shouldRetry(
                step(),
                ActionResult(ActionStatus.FAILED, message)
            ))
        }
    }

    @Test
    fun onlyKnownLockTimeoutPhraseIsRetryableAndCaseInsensitive() {
        assertTrue(SmartRetryPolicy.shouldRetry(
            step(),
            ActionResult(ActionStatus.FAILED, "ANTREAN EKSEKUSI SIBUK (TIMEOUT LOCK)")
        ))
        assertFalse(SmartRetryPolicy.shouldRetry(
            step(),
            ActionResult(ActionStatus.FAILED, "Lock timeout biasa tanpa penanda antrean")
        ))
    }

    @Test
    fun retryBackoffIsBoundedAndMonotonicallyIncreasing() {
        assertEquals(350L, SmartRetryPolicy.delayBeforeRetry(1))
        assertEquals(700L, SmartRetryPolicy.delayBeforeRetry(2))
        assertEquals(1_200L, SmartRetryPolicy.delayBeforeRetry(3))
        assertEquals(1_200L, SmartRetryPolicy.delayBeforeRetry(4))
        assertEquals(350L, SmartRetryPolicy.delayBeforeRetry(0))
        assertTrue(
            SmartRetryPolicy.delayBeforeRetry(1) < SmartRetryPolicy.delayBeforeRetry(2)
        )
    }
}
