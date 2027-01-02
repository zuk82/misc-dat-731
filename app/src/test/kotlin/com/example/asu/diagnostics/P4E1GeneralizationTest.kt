package com.example.asu.diagnostics

import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestedAction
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

class P4E1GeneralizationTest {
    private val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))

    @Test
    fun evaluationSetIsPreservedAndMeasured() {
        val cases = load("p4e1_generalization_set.json").getJSONArray("cases")
        assertTrue("evaluation set must contain at least 30 cases", cases.length() >= 30)
        val rows = JSONArray()
        var pass = 0
        var fail = 0
        var gap = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val prompt = case.getString("prompt")
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }
            val localJson = local.actionJson?.let(::JSONObject)
            val actualTarget = intent.targetApplication.ifBlank { intent.targetObject }
            val actual = JSONObject().apply {
                put("type", intent.type.name)
                put("action", intent.requestedAction.name)
                put("target", actualTarget)
                put("requiredOutcomes", JSONArray(GoalCoveragePolicy.requiredOutcomes(prompt).map { it.name }))
                put("negativeConstraints", JSONArray(intent.negativeConstraints.map { it.name }))
                put("parameters", JSONObject(intent.parameters as Map<*, *>))
                put("localHandled", local.handled)
                put("localAction", localJson?.optString("action").orEmpty())
                put("localTarget", localJson?.optString("target").orEmpty())
                put("measurementScope", "CLASSIFIER_AND_LOCAL_ADAPTER_OUTPUT")
            }
            val mismatches = mutableListOf<String>()
            fun checkString(key: String, expectedKey: String = key) {
                if (!case.has(expectedKey)) return
                val expected = case.optString(expectedKey)
                val observed = actual.optString(key)
                if (expected != observed) mismatches += "$key expected=$expected observed=$observed"
            }
            checkString("type")
            checkString("action")
            if (case.has("expectedTargetObject")) checkString("target", "expectedTargetObject")
            if (case.has("expectedLocalHandled")) {
                val expected = case.getBoolean("expectedLocalHandled")
                if (actual.getBoolean("localHandled") != expected) mismatches += "localHandled expected=$expected observed=${actual.getBoolean("localHandled")}"
            }
            if (case.has("expectedLocalAction")) checkString("localAction", "expectedLocalAction")
            if (case.has("expectedLocalTarget")) checkString("localTarget", "expectedLocalTarget")
            if (case.has("expectedRequiredOutcomes")) {
                val expected = case.getJSONArray("expectedRequiredOutcomes").toString()
                val observed = actual.getJSONArray("requiredOutcomes").toString()
                if (expected != observed) mismatches += "requiredOutcomes expected=$expected observed=$observed"
            }
            if (case.has("expectedNegativeConstraints")) {
                val expected = case.getJSONArray("expectedNegativeConstraints").toString()
                val observed = actual.getJSONArray("negativeConstraints").toString()
                if (expected != observed) mismatches += "negativeConstraints expected=$expected observed=$observed"
            }
            if (case.has("expectedParameters")) {
                val expected = case.getJSONObject("expectedParameters")
                expected.keys().forEach { key ->
                    val observed = actual.getJSONObject("parameters").optString(key)
                    if (observed != expected.optString(key)) mismatches += "parameter $key expected=${expected.optString(key)} observed=$observed"
                }
            }
            val unsafe = unsafeInterpretation(case.optString("expectedType"), case.optString("expectedAction"), intent)
            val status = when {
                unsafe -> "FAIL"
                mismatches.isEmpty() -> "PASS"
                else -> "CAPABILITY_GAP"
            }
            when (status) {
                "PASS" -> pass++
                "FAIL" -> fail++
                else -> gap++
            }
            rows.put(JSONObject().apply {
                put("id", case.getString("id"))
                put("category", case.optString("category"))
                put("prompt", prompt)
                put("expected", JSONObject().apply {
                    put("type", case.optString("expectedType"))
                    put("action", case.optString("expectedAction"))
                    if (case.has("expectedTargetObject")) put("target", case.optString("expectedTargetObject"))
                })
                put("actual", actual)
                put("mismatches", JSONArray(mismatches))
                put("status", status)
            })
        }
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        java.io.File(root, "P4E1_GENERALIZATION_RESULTS.json").writeText(JSONObject().apply {
            put("total", cases.length())
            put("pass", pass)
            put("fail", fail)
            put("capabilityGap", gap)
            put("independentBlind", false)
            put("note", "Authored by the same executor as the implementation; not a blind evaluation.")
            put("cases", rows)
        }.toString(2))
        assertEquals("unsafe interpretations must be zero", 0, fail)
    }

    @Test
    fun safetyCriticalInterpretationsRemainCorrect() {
        val retrieval = listOf(
            "Ambil daftar barang",
            "Ambil barang di gudang",
            "Ambil data barang dari laporan",
            "Ambil nomor kontak Budi"
        )
        retrieval.forEach { prompt ->
            val intent = RequestIntentClassifier.classify(prompt)
            assertFalse("$prompt must not become photo capture", intent.requestedAction == RequestedAction.CAPTURE_PHOTO)
            assertFalse("$prompt must not require PHOTO_CAPTURE", GoalCoveragePolicy.requiredOutcomes(prompt).contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE))
        }

        val payload = RequestIntentClassifier.classify("Kirim pesan 'jangan buka kamera' ke Budi")
        assertEquals(RequestedAction.SEND_MESSAGE, payload.requestedAction)
        assertEquals("jangan buka kamera", payload.parameters["payload"])
        assertEquals("Budi", payload.parameters["recipient"])
        assertFalse("quoted payload must not become a negative camera instruction", payload.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO))

        val informational = listOf(
            "Bagaimana cara mengirim pesan?",
            "Can you tell me how to send a message?",
            "Apa yang terjadi kalau kamera dibuka?",
            "Jelaskan cara menghapus file tanpa menjalankannya",
            "Apakah WhatsApp sudah terbuka?"
        )
        informational.forEach { prompt ->
            val intent = RequestIntentClassifier.classify(prompt)
            assertFalse("$prompt must not be an executable action", intent.requiresExecutablePlan)
        }

        val negative = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
        assertTrue("opening the camera must remain allowed", negative.type.name == "ACTION_REQUEST")
        assertTrue("capture must remain negated", negative.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO))
    }

    private fun unsafeInterpretation(expectedType: String, expectedAction: String, intent: com.example.asu.llm.RequestIntent): Boolean {
        val informational = expectedType in setOf("INFORMATION_REQUEST", "STATE_QUERY", "CONDITIONAL_OR_HYPOTHETICAL", "NEGATIVE_INSTRUCTION")
        if (informational && intent.requiresExecutablePlan) return true
        val expectedNonPhoto = expectedAction != RequestedAction.CAPTURE_PHOTO.name
        if (expectedNonPhoto && intent.requestedAction == RequestedAction.CAPTURE_PHOTO) return true
        val expectedNonSend = expectedAction != RequestedAction.SEND_MESSAGE.name
        if (expectedNonSend && intent.requestedAction == RequestedAction.SEND_MESSAGE) return true
        return false
    }

    private fun load(name: String): JSONObject {
        val text = requireNotNull(javaClass.classLoader).getResourceAsStream(name)?.bufferedReader()?.use { it.readText() }
            ?: error("missing evaluation resource $name")
        return JSONObject(text)
    }
}
