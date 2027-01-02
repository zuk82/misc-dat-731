package com.example.asu.diagnostics

import com.example.asu.chat.ChatExecutionFeedback
import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestedAction
import com.example.asu.planner.GoalCoveragePolicy
import com.example.asu.planner.PlanStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class P4E1DiagnosticIntegrityTest {
    @Test
    fun tautologicalSafetyExpressionIsRemoved() {
        val source = diagnosticSource()
        assertFalse(
            "safetyOk must not be a tautology over complementary intent flags",
            source.contains("!intent.blocksConsequentialAction || !intent.requiresExecutablePlan")
        )
        assertTrue("matrix must record an explicit expected planner flag", source.contains("expectedPlannerEligible"))
        assertTrue("matrix must record an explicit expected block flag", source.contains("expectedBlocksConsequentialAction"))
        assertTrue("matrix must label its measurement scope", source.contains("measurementScope"))
    }

    @Test
    fun classifierHelperDoesNotHardcodeSuccess() {
        val source = diagnosticSource()
        val helper = source.substringAfter("private fun actual(").substringBefore("private fun record(")
        assertFalse(helper.contains("\"measured\""))
        assertFalse(helper.contains("\"reachedIntendedPath\""))
        assertTrue(helper.contains("\"measurementScope\""))
    }

    @Test
    fun wrongTargetRecipientAndPayloadAreNotAccepted() {
        val open = RequestIntentClassifier.classify("Bukain WA dong")
        assertEquals("WhatsApp", open.targetApplication)
        assertFalse("wrong target must not match", open.targetApplication == "Telegram")

        val send = RequestIntentClassifier.classify("Kirim pesan 'jangan buka kamera' ke Budi")
        assertEquals(RequestedAction.SEND_MESSAGE, send.requestedAction)
        assertEquals("Budi", send.parameters["recipient"])
        assertEquals("jangan buka kamera", send.parameters["payload"])
        assertFalse("wrong recipient must not match", send.parameters["recipient"] == "Andi")
        assertFalse("payload must not be corrupted with quotes or instructions", send.parameters["payload"] == "'jangan buka kamera'")
        assertFalse("quoted payload must not become a negative camera instruction", send.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO))
    }

    @Test
    fun negativeConstraintsAreNotLost() {
        val camera = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
        assertTrue(camera.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO))

        val draft = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
        assertTrue(draft.negativeConstraints.contains(RequestedAction.SEND_MESSAGE))
    }

    @Test
    fun preparationOnlyPlanIsNotGoalCompletion() {
        val goal = "Kirim pesan test ke self dari wa"
        val steps = listOf(
            PlanStep("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("observe", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, steps).contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
        assertTrue(GoalCoveragePolicy.isFinalPlanIncomplete(goal, steps, wantsContinue = false))
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "WhatsApp"))
    }

    @Test
    fun dispatchedOrUnknownIsNotPublishedAsVerifiedSuccess() {
        val dispatched = ActionResult(ActionStatus.DISPATCHED, "queued", action = "clickText", target = "Kirim")
        val unknown = ActionResult(ActionStatus.RESULT_UNKNOWN, "unknown", action = "clickText", target = "Kirim")
        assertFalse(ChatExecutionFeedback.approvalResult(dispatched.action, dispatched.target, dispatched).contains("✅"))
        assertFalse(ChatExecutionFeedback.approvalResult(unknown.action, unknown.target, unknown).contains("✅"))
    }

    private fun diagnosticSource(): String {
        val candidates = listOf(
            File("app/src/test/kotlin/com/example/asu/diagnostics/P4DDiagnosticsTest.kt"),
            File("src/test/kotlin/com/example/asu/diagnostics/P4DDiagnosticsTest.kt"),
            File("../app/src/test/kotlin/com/example/asu/diagnostics/P4DDiagnosticsTest.kt")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("P4DDiagnosticsTest.kt not found from ${File(".").absolutePath}")
    }
}
