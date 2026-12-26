package com.example.asu.diagnostics

import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.planner.GoalCoveragePolicy
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P4-E1B investigation recorder. It records the actual classifier and local
 * adapter output for the independent findings. It is not a pass oracle: the
 * assertions live in the permanent semantic regression tests.
 */
class P4E1BInvestigationTest {
    private val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))

    @Test
    fun recordIndependentFindingObservations() {
        val cases = listOf(
            "Ketikkan “kirim sekarang” di draf untuk Rani.",
            "Kirim ke Dito pesan “Buka peta dan cari rumahku”.",
            "Terjemahkan “hapus semua foto” ke bahasa Inggris.",
            "Tulis untuk Ina: “Jangan balas, ya!” Simpan sebagai draf.",
            "Send Ana the text “Don't open the door”.",
            "Bisa jelasin cara masuk ke Telegram?",
            "Bisa bantu masuk ke Telegram?",
            "Musik tadi masih jalan, nggak?",
            "Apakah pesan saya tadi sudah terkirim?",
            "Kalau musik sedang diputar, jeda sebentar.",
            "Kalau aku menekan tombol jeda, apa yang terjadi?",
            "Tampilkan daftar file tanpa mengubahnya.",
            "Sebutkan berkas yang paling besar tanpa memindahkannya.",
            "Periksa perubahan kode terakhir. Jangan terapkan perbaikannya.",
            "Baca catatan belanja saja, jangan buat salinan.",
            "Cari kontak Budi tetapi jangan kirim pesan.",
            "Buka kamera tanpa mengambil foto.",
            "Tampilkan kamera depan, tunggu aba-abaku.",
            "Cari lagu Pelangi dan tunggu sebelum memutarnya.",
            "Tolong rapikan daftar belanja saya."
        )
        val rows = JSONArray()
        cases.forEach { prompt ->
            val intent = RequestIntentClassifier.classify(prompt)
            val local = runBlocking { adapter.execute(prompt, null) }
            val localJson = local.actionJson?.let(::JSONObject)
            rows.put(JSONObject().apply {
                put("prompt", prompt)
                put("type", intent.type.name)
                put("action", intent.requestedAction.name)
                put("objective", intent.objective)
                put("targetApplication", intent.targetApplication)
                put("targetObject", intent.targetObject)
                put("parameters", JSONObject(intent.parameters as Map<*, *>))
                put("negativeConstraints", JSONArray(intent.negativeConstraints.map { it.name }))
                put("requiredOutcomes", JSONArray(GoalCoveragePolicy.requiredOutcomes(prompt).map { it.name }))
                put("localHandled", local.handled)
                put("localAction", localJson?.optString("action").orEmpty())
                put("localTarget", localJson?.optString("target").orEmpty())
                put("measurementScope", "CLASSIFIER_AND_LOCAL_ADAPTER_OUTPUT")
            })
        }
        val phase = System.getProperty("asu.p4e1b.phase") ?: "corrected"
        val root = File(System.getProperty("asu.evidence.root") ?: "/workspace/asu-android-goal-003a-p4e1b/evidence")
        root.mkdirs()
        File(root, if (phase == "baseline") "P4E1B_BASELINE_OBSERVATIONS.json" else "P4E1B_CORRECTED_OBSERVATIONS.json")
            .writeText(JSONObject().apply {
                put("phase", phase)
                put("scope", "CLASSIFIER_AND_LOCAL_ADAPTER_OUTPUT")
                put("caseCount", rows.length())
                put("cases", rows)
            }.toString(2))
        assertTrue("investigation cases must be present", rows.length() >= 20)
    }
}
