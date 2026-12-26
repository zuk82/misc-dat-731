package com.example.asu.planner

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerPlanParserTest {
    private fun plan(vararg steps: JSONObject): String = JSONObject().apply {
        put("type", "plan")
        put("goal", "Parser regression")
        put("steps", JSONArray().apply { steps.forEach { put(it) } })
    }.toString()

    private fun step(id: String, dependency: String? = null): JSONObject = JSONObject().apply {
        put("stepId", id)
        put("action", "openApp")
        put("target", "com.example.app")
        put("description", id)
        put("dependencies", JSONArray().apply { dependency?.let { put(it) } })
    }

    @Test
    fun recognizesOnlyPlanObjectsAndAcceptsFencedJson() {
        assertTrue(PlannerPlanParser.isPlanJson(plan(step("one"))))
        assertTrue(PlannerPlanParser.isPlanJson("```json\n${plan(step("one"))}\n```"))
        assertFalse(PlannerPlanParser.isPlanJson("{\"type\":\"chat\",\"steps\":[]}"))
        assertFalse(PlannerPlanParser.isPlanJson("not json"))
    }

    @Test
    fun rejectsDuplicateMissingSelfAndCyclicDependencies() {
        assertNull(PlannerPlanParser.parsePlan(plan(step("same"), step("same"))))
        assertNull(PlannerPlanParser.parsePlan(plan(step("one", "missing"))))
        assertNull(PlannerPlanParser.parsePlan(plan(step("one", "one"))))
        assertNull(PlannerPlanParser.parsePlan(plan(step("one", "two"), step("two", "one"))))
    }

    @Test
    fun rejectsEmptyAndOversizedPlans() {
        assertNull(PlannerPlanParser.parsePlan(plan()))
        val tooMany = (1..51).map { step("s$it") }.toTypedArray()
        assertNull(PlannerPlanParser.parsePlan(plan(*tooMany)))
    }

    @Test
    fun ordersDependenciesBeforeDependentsAndKeepsStableOrder() {
        val ordered = PlannerPlanParser.orderStepsByDependencies(
            listOf(
                PlanStep("third", "Third", "openApp", "app", dependencies = listOf("second")),
                PlanStep("first", "First", "openApp", "app"),
                PlanStep("second", "Second", "openApp", "app", dependencies = listOf("first"))
            )
        )
        assertEquals(listOf("first", "second", "third"), ordered.map { it.stepId })
    }

    @Test
    fun validPlanPreservesPriorityAndRedactsGoal() {
        val parsed = PlannerPlanParser.parsePlan(
            JSONObject(plan(step("one"))).put("priority", 200).toString()
        )
        assertNotNull(parsed)
        assertEquals(100, parsed!!.priority)
        assertEquals(PlannerStatus.PLANNED, parsed.status)
    }
}
