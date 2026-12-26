package com.example.asu.planner

import org.junit.Assert.assertEquals
import org.junit.Test

class PlannerRiskContextTest {
    @Test
    fun combinesOnlyUserGoalAndStepDescription() {
        val step = PlanStep(
            stepId = "s1",
            description = "Kirim pesan kepada Alex",
            action = "clickText",
            target = "Lanjutkan",
            details = "Isi pesan rahasia yang akan diketik"
        )
        assertEquals(
            "Hubungi Alex melalui WhatsApp Kirim pesan kepada Alex",
            PlannerRiskContext.forStep("Hubungi Alex melalui WhatsApp", step)
        )
    }

    @Test
    fun omitsBlankContextPartsWithoutAddingNoise() {
        val step = PlanStep("s1", "  ", "clickText", "Lanjutkan")
        assertEquals("Tujuan", PlannerRiskContext.forStep("Tujuan", step))
        assertEquals("", PlannerRiskContext.forStep("", step))
    }
}
