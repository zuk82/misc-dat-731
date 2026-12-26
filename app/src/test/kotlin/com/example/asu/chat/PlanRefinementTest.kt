package com.example.asu.chat

import com.example.asu.planner.PlanStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRefinementTest {
    @Test
    fun selectsOnlyStepsFlaggedByPredicate() {
        val steps = listOf(
            PlanStep("s1", "buka", "openApp", "WhatsApp"),
            PlanStep("s2", "kirim", "clickText", "Kirim")
        )
        val missing = PlanRefinement.unverified(steps) { it.stepId == "s2" }
        assertEquals(listOf("s2"), missing.map { it.stepId })
    }

    @Test
    fun promptListsMissingStepsAndKeepsPlan() {
        val json = """{"type":"plan","continue":true,"steps":[]}"""
        val prompt = PlanRefinement.buildPrompt(json, listOf(PlanStep("s2", "kirim", "clickText", "Kirim")))
        assertTrue(prompt.contains("s2 clickText 'Kirim'"))
        assertTrue(prompt.contains("jangan mengarang"))
        assertTrue(prompt.contains(json))
    }
}
