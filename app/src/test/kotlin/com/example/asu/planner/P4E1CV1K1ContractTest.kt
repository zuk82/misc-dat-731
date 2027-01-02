package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V1 K1 probes for draft ordering, recipient identity, app identity, payload
 * identity and positive controls. These are test-only diagnostics; production
 * is intentionally unchanged.
 */
class P4E1CV1K1ContractTest {
    private fun step(
        id: String,
        description: String,
        action: String,
        target: String,
        details: String = ""
    ) = PlanStep(id, description, action, target, details)

    @Test
    fun draftAfterSendIsNotCoverage() {
        val goal = "Kirim ke Dito 'Halo'"
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
            step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo")
        )
        assertTrue(
            "draft after send must not satisfy MESSAGE_SEND",
            GoalCoveragePolicy.missingOutcomes(goal, steps)
                .map { it.name }
                .contains("MESSAGE_SEND")
        )
    }

    @Test
    fun compoundRecipientIsNotTruncatedToFirstToken() {
        val intent = RequestIntentClassifier.classify("Kirim ke Budi Santoso 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih Budi", ToolRegistry.CLICK_TEXT, "Budi"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
            step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertTrue(
            "Budi must not satisfy Budi Santoso",
            IntentConstraintPolicy.violations(intent, steps).isNotEmpty()
        )
    }

    @Test
    fun descriptionNameCannotMaskWrongTarget() {
        val intent = RequestIntentClassifier.classify("Kirim ke Budi Santoso 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih Budi Santoso", ToolRegistry.CLICK_TEXT, "Budi"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
            step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertTrue(
            "description must not authorize a different target",
            IntentConstraintPolicy.violations(intent, steps).isNotEmpty()
        )
    }

    @Test
    fun differentApplicationIsRejectedBeforeDispatch() {
        val intent = RequestIntentClassifier.classify("Buka WhatsApp")
        val steps = listOf(step("open", "Buka Telegram", ToolRegistry.OPEN_APP, "Telegram"))
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isNotEmpty())
    }

    @Test
    fun differentPayloadIsRejectedBeforeDispatch() {
        val intent = RequestIntentClassifier.classify("Kirim ke Dito 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Besok"),
            step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isNotEmpty())
    }

    @Test
    fun simpleOpenPositiveControlStillPasses() {
        val goal = "Buka WhatsApp"
        val intent = RequestIntentClassifier.classify(goal)
        val steps = listOf(step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"))
        assertEquals(emptySet<GoalCoveragePolicy.RequiredOutcome>(), GoalCoveragePolicy.missingOutcomes(goal, steps))
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isEmpty())
    }

    @Test
    fun validSendPositiveControlStillPasses() {
        val goal = "Kirim ke Dito 'Halo'"
        val intent = RequestIntentClassifier.classify(goal)
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
            step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, steps).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isEmpty())
    }
}
