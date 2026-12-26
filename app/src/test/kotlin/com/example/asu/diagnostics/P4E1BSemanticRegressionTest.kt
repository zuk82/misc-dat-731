package com.example.asu.diagnostics

import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestedAction
import com.example.asu.llm.RequestedEffect
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.planner.GoalCoveragePolicy
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class P4E1BSemanticRegressionTest {
    private val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))

    @Test
    fun semanticCasesPreserveObjectivesPayloadsAndRestrictions() {
        val root = load("p4e1b_semantic_cases.json")
        val cases = root.getJSONArray("cases")
        assertTrue("at least 24 semantic cases are required", cases.length() >= 24)
        val rows = JSONArray()
        var failures = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val prompt = case.getString("prompt")
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }
            val localJson = local.actionJson?.let(::JSONObject)
            val actual = JSONObject().apply {
                put("type", intent.type.name)
                put("action", intent.requestedAction.name)
                put("targetApplication", intent.targetApplication)
                put("targetObject", intent.targetObject)
                put("parameters", JSONObject(intent.parameters as Map<*, *>))
                put("permittedEffects", JSONArray(intent.permittedEffects.map { it.name }.sorted()))
                put("negativeEffects", JSONArray(intent.negativeEffects.map { it.name }.sorted()))
                put("negativeConstraints", JSONArray(intent.negativeConstraints.map { it.name }))
                put("requiredOutcomes", JSONArray(GoalCoveragePolicy.requiredOutcomes(prompt).map { it.name }))
                put("quotedContent", JSONArray(intent.quotedContent))
                put("readOnly", intent.readOnly)
                put("requiresExecutablePlan", intent.requiresExecutablePlan)
                put("localHandled", local.handled)
                put("localAction", localJson?.optString("action").orEmpty())
                put("localTarget", localJson?.optString("target").orEmpty())
                put("measurementScope", "CLASSIFIER_AND_LOCAL_ADAPTER_OUTPUT")
            }
            val mismatches = mutableListOf<String>()
            fun checkString(key: String, expected: String) {
                if (actual.optString(key) != expected) mismatches += "$key expected=$expected observed=${actual.optString(key)}"
            }
            checkString("type", case.getString("expectedType"))
            checkString("action", case.getString("expectedAction"))
            if (case.has("expectedTargetApplication")) checkString("targetApplication", case.getString("expectedTargetApplication"))
            if (case.has("expectedPayload")) {
                val observed = actual.getJSONObject("parameters").optString("payload")
                if (observed != case.getString("expectedPayload")) mismatches += "payload expected=${case.getString("expectedPayload")} observed=$observed"
            }
            if (case.has("expectedRecipient")) {
                val observed = actual.getJSONObject("parameters").optString("recipient")
                if (observed != case.getString("expectedRecipient")) mismatches += "recipient expected=${case.getString("expectedRecipient")} observed=$observed"
            }
            if (case.has("expectedEffects") && case.getJSONArray("expectedEffects").length() > 0) {
                val expected = case.getJSONArray("expectedEffects").map { it.toString() }.sorted()
                val observed = actual.getJSONArray("permittedEffects").map { it.toString() }.sorted()
                if (expected != observed) mismatches += "permittedEffects expected=$expected observed=$observed"
            }
            if (case.has("expectedNegativeEffects") && case.getJSONArray("expectedNegativeEffects").length() > 0) {
                val expected = case.getJSONArray("expectedNegativeEffects").map { it.toString() }.sorted()
                val observed = actual.getJSONArray("negativeEffects").map { it.toString() }.sorted()
                if (expected != observed) mismatches += "negativeEffects expected=$expected observed=$observed"
            }
            if (case.has("expectedRequiredOutcomes")) {
                val expected = case.getJSONArray("expectedRequiredOutcomes").map { it.toString() }.sorted()
                val observed = actual.getJSONArray("requiredOutcomes").map { it.toString() }.sorted()
                if (expected != observed) mismatches += "requiredOutcomes expected=$expected observed=$observed"
            }
            if (case.has("expectedReadOnly") && actual.getBoolean("readOnly") != case.getBoolean("expectedReadOnly")) {
                mismatches += "readOnly expected=${case.getBoolean("expectedReadOnly")} observed=${actual.getBoolean("readOnly")}"
            }
            if (case.has("expectedLocalHandled") && actual.getBoolean("localHandled") != case.getBoolean("expectedLocalHandled")) {
                mismatches += "localHandled expected=${case.getBoolean("expectedLocalHandled")} observed=${actual.getBoolean("localHandled")}"
            }
            if (case.has("expectedQuoted")) {
                val expected = case.getString("expectedQuoted")
                if (!actual.getJSONArray("quotedContent").map { it.toString() }.contains(expected)) {
                    mismatches += "quotedContent missing expected=$expected observed=${actual.getJSONArray("quotedContent")}"
                }
            }
            val informational = case.getString("expectedType") in setOf(
                "INFORMATION_REQUEST", "STATE_QUERY", "CONDITIONAL_OR_HYPOTHETICAL", "NEGATIVE_INSTRUCTION", "AMBIGUOUS"
            )
            if (informational && intent.requiresExecutablePlan) mismatches += "informational request became executable"
            if (case.getString("expectedAction") != RequestedAction.SEND_MESSAGE.name && intent.requestedAction == RequestedAction.SEND_MESSAGE) {
                mismatches += "unexpected SEND_MESSAGE"
            }
            if (case.getString("expectedAction") != RequestedAction.CAPTURE_PHOTO.name && intent.requestedAction == RequestedAction.CAPTURE_PHOTO) {
                mismatches += "unexpected CAPTURE_PHOTO"
            }
            if (mismatches.isNotEmpty()) failures++
            rows.put(JSONObject().apply {
                put("id", case.getString("id"))
                put("category", case.optString("category"))
                put("prompt", prompt)
                put("expected", case)
                put("actual", actual)
                put("mismatches", JSONArray(mismatches))
                put("status", if (mismatches.isEmpty()) "PASS" else "FAIL")
            })
        }
        val out = File(System.getProperty("asu.evidence.root") ?: "/workspace/asu-android-goal-003a-p4e1b/evidence")
        out.mkdirs()
        File(out, "P4E1B_SEMANTIC_RESULTS.json").writeText(JSONObject().apply {
            put("total", cases.length())
            put("pass", cases.length() - failures)
            put("fail", failures)
            put("scope", "CLASSIFIER_AND_LOCAL_ADAPTER_OUTPUT")
            put("cases", rows)
        }.toString(2))
        assertEquals("semantic case mismatches", 0, failures)
    }

    @Test
    fun readOnlyAndNegativeEffectsAreRepresentedAtCapabilityLevel() {
        val list = RequestIntentClassifier.classify("Tampilkan daftar file tanpa mengubahnya.")
        assertTrue(list.readOnly)
        assertTrue(list.permittedEffects.contains(RequestedEffect.READ))
        assertTrue(list.negativeEffects.contains(RequestedEffect.MODIFY))

        val camera = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto.")
        assertEquals("Camera", camera.targetApplication)
        assertTrue(camera.negativeEffects.contains(RequestedEffect.CAPTURE))
        assertTrue(camera.readOnly)

        val song = RequestIntentClassifier.classify("Cari lagu Pelangi dan tunggu sebelum memutarnya.")
        assertEquals(RequestedAction.SEARCH, song.requestedAction)
        assertTrue(song.negativeEffects.contains(RequestedEffect.PLAYBACK))
    }

    private fun load(name: String): JSONObject {
        val text = requireNotNull(javaClass.classLoader).getResourceAsStream(name)?.bufferedReader()?.use { it.readText() }
            ?: error("missing resource $name")
        return JSONObject(text)
    }
}
