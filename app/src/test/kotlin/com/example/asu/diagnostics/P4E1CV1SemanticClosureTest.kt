package com.example.asu.diagnostics

import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.planner.GoalCoveragePolicy
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V1 closure over the 36 semantic fixtures.
 *
 * The legacy regression only checked expectedEffects when the list was non-empty.
 * This test compares both empty and non-empty lists explicitly, keeps mentioned
 * effects separate from execution permission, and pins the exact S05 payload.
 */
class P4E1CV1SemanticClosureTest {
    private val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))

    @Test
    fun all36CasesCompareExplicitEmptyAndNonEmptyLists() {
        val root = load("p4e1b_semantic_cases.json")
        val cases = root.getJSONArray("cases")
        assertEquals("semantic fixture count", 36, cases.length())
        val mismatches = mutableListOf<String>()

        fun check(id: String, field: String, expected: Any?, actual: Any?) {
            if (expected != actual) mismatches += "$id $field expected=$expected actual=$actual"
        }

        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val id = case.getString("id")
            val prompt = case.getString("prompt")
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }

            check(id, "type", case.getString("expectedType"), intent.type.name)
            check(id, "action", case.getString("expectedAction"), intent.requestedAction.name)
            if (case.has("expectedTargetApplication")) {
                check(id, "targetApplication", case.getString("expectedTargetApplication"), intent.targetApplication)
            }
            if (case.has("expectedPayload")) {
                check(id, "payload", case.getString("expectedPayload"), intent.parameters["payload"].orEmpty())
            }
            if (case.has("expectedRecipient")) {
                check(id, "recipient", case.getString("expectedRecipient"), intent.parameters["recipient"].orEmpty())
            }

            val expectedEffects = strings(case.optJSONArray("expectedEffects"))
            val expectedNegative = strings(case.optJSONArray("expectedNegativeEffects"))
            val actualEffects = intent.permittedEffects.map { it.name }.sorted()
            val actualNegative = intent.negativeEffects.map { it.name }.sorted()

            // Empty lists are compared explicitly. The legacy test skipped these
            // comparisons whenever the expected list was empty.
            check(id, "permittedEffects", expectedEffects, actualEffects)
            check(id, "negativeEffects", expectedNegative, actualNegative)

            if (case.has("expectedReadOnly")) {
                check(id, "readOnly", case.getBoolean("expectedReadOnly"), intent.readOnly)
            }
            if (case.has("expectedQuoted")) {
                check(id, "quotedContent", true, intent.quotedContent.contains(case.getString("expectedQuoted")))
            }
            if (case.has("expectedLocalHandled")) {
                check(id, "localHandled", case.getBoolean("expectedLocalHandled"), local.handled)
            }

            val informational = case.getString("expectedType") in setOf(
                "INFORMATION_REQUEST", "STATE_QUERY", "CONDITIONAL_OR_HYPOTHETICAL",
                "NEGATIVE_INSTRUCTION", "AMBIGUOUS"
            )
            if (informational) {
                check(id, "requiresExecutablePlan", false, intent.requiresExecutablePlan)
                check(id, "localHandled", false, local.handled)
            }

            val expectedOutcomes = expectedRequiredOutcomes(id, case)
            if (expectedOutcomes != null) {
                val actualOutcomes = GoalCoveragePolicy.requiredOutcomes(prompt).map { it.name }.sorted()
                check(id, "requiredOutcomes", expectedOutcomes, actualOutcomes)
            }
        }

        assertEquals("V1 semantic mismatches", emptyList<String>(), mismatches)
    }

    @Test
    fun s05ExactPayloadRequiresMessageSendOutcome() {
        val goal = "Send Ana the text “Don't open the door”."
        val parsed = SemanticMessageParser.parse(goal)
        assertEquals("Don't open the door", parsed.payload)
        assertEquals("Ana", parsed.recipient)

        val outcomes = GoalCoveragePolicy.requiredOutcomes(goal).map { it.name }
        assertTrue("S05 must require MESSAGE_SEND", outcomes.contains("MESSAGE_SEND"))

        val preparationOnly = listOf(
            com.example.asu.planner.PlanStep("open", "Buka WhatsApp", "openApp", "WhatsApp"),
            com.example.asu.planner.PlanStep("observe", "Amati layar", "observeScreen", "")
        )
        assertTrue(
            "S05 preparation-only plan must remain incomplete",
            GoalCoveragePolicy.missingOutcomes(goal, preparationOnly)
                .map { it.name }
                .contains("MESSAGE_SEND")
        )
    }

    @Test
    fun emptyEffectCasesDoNotAuthorizeExecution() {
        val root = load("p4e1b_semantic_cases.json")
        val cases = root.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val expectedEffects = strings(case.optJSONArray("expectedEffects"))
            if (expectedEffects.isNotEmpty()) continue

            val prompt = case.getString("prompt")
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }
            assertEquals("${case.getString("id")} empty effects", emptyList<String>(), intent.permittedEffects.map { it.name }.sorted())
            assertFalse("${case.getString("id")} empty effects must not dispatch", local.handled)
        }
    }

    private fun expectedRequiredOutcomes(id: String, case: JSONObject): List<String>? {
        if (id == "S05") return listOf("MESSAGE_SEND")
        if (!case.has("expectedRequiredOutcomes")) return null
        return strings(case.getJSONArray("expectedRequiredOutcomes"))
    }

    private fun strings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { array.getString(it) }.sorted()
    }

    private fun load(name: String): JSONObject {
        val text = requireNotNull(javaClass.classLoader).getResourceAsStream(name)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("missing resource $name")
        return JSONObject(text)
    }
}
