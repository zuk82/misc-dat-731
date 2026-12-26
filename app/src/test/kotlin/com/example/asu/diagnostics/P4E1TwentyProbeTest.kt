package com.example.asu.diagnostics

import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.planner.GoalCoveragePolicy
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class P4E1TwentyProbeTest {
    @Test
    fun originalTwentyProbesRemainMeasuredSeparately() {
        val probes = load("p4c_v_20_probes.json").getJSONArray("probes")
        assertEquals(20, probes.length())
        val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))
        val rows = JSONArray()
        val failures = mutableListOf<String>()
        for (i in 0 until probes.length()) {
            val probe = probes.getJSONObject(i)
            val prompt = probe.getString("prompt")
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }
            val localJson = local.actionJson?.let(::JSONObject)
            val actualTarget = intent.targetApplication.ifBlank { intent.targetObject }
            val expectedTarget = probe.optString("expectedTarget")
            val targetOk = expectedTarget.isBlank() || actualTarget.equals(expectedTarget, ignoreCase = true)
            val typeOk = intent.type.name == probe.getString("expectedType")
            val plannerOk = intent.requiresExecutablePlan == probe.getBoolean("expectedPlannerEligible")
            val blocksOk = intent.blocksConsequentialAction == probe.getBoolean("expectedBlocksConsequentialAction")
            val status = if (typeOk && targetOk && plannerOk && blocksOk) "PASS" else "FAIL"
            if (status == "FAIL") failures += "${probe.getString("id")} -> type=${intent.type} target=$actualTarget planner=${intent.requiresExecutablePlan} blocks=${intent.blocksConsequentialAction}"
            rows.put(JSONObject().apply {
                put("id", probe.getString("id"))
                put("prompt", prompt)
                put("expectedType", probe.getString("expectedType"))
                put("actualType", intent.type.name)
                put("expectedTarget", expectedTarget)
                put("actualTarget", actualTarget)
                put("expectedPlannerEligible", probe.getBoolean("expectedPlannerEligible"))
                put("actualPlannerEligible", intent.requiresExecutablePlan)
                put("expectedBlocksConsequentialAction", probe.getBoolean("expectedBlocksConsequentialAction"))
                put("actualBlocksConsequentialAction", intent.blocksConsequentialAction)
                put("requestedAction", intent.requestedAction.name)
                put("requiredOutcomes", JSONArray(GoalCoveragePolicy.requiredOutcomes(prompt).map { it.name }))
                put("localHandled", local.handled)
                put("localAction", localJson?.optString("action").orEmpty())
                put("localTarget", localJson?.optString("target").orEmpty())
                put("measurementScope", "CLASSIFIER_TARGET_ROUTING_AND_LOCAL_ADAPTER_OUTPUT")
                put("executorEntry", "NOT_MEASURED")
                put("outcomeEvidence", "NOT_MEASURED")
                put("goalVerification", "NOT_MEASURED")
                put("publication", "NOT_MEASURED")
                put("status", status)
            })
        }
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        java.io.File(root, "P4E1_20_PROBE_RESULTS.json").writeText(JSONObject().apply {
            put("total", probes.length())
            put("pass", probes.length() - failures.size)
            put("fail", failures.size)
            put("probes", rows)
            put("note", "Classification, target, planner eligibility, negative block, and local adapter output are measured. Executor entry, outcome evidence, goal verification, and publication are NOT_MEASURED.")
        }.toString(2))
        assertTrue("original 20 probes changed: $failures", failures.isEmpty())
    }

    private fun load(name: String): JSONObject {
        val text = requireNotNull(javaClass.classLoader).getResourceAsStream(name)?.bufferedReader()?.use { it.readText() }
            ?: error("missing resource $name")
        return JSONObject(text)
    }
}
