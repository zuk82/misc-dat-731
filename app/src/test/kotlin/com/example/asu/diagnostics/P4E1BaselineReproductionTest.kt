package com.example.asu.diagnostics

import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestedAction
import com.example.asu.planner.GoalCoveragePolicy
import org.junit.Assert.assertTrue
import org.junit.Test

class P4E1BaselineReproductionTest {
    @Test
    fun genericRetrievalIsNotPhotography() {
        val prompts = listOf(
            "Ambil daftar barang",
            "Ambil barang di gudang",
            "Ambil data barang dari laporan",
            "Ambil nomor kontak Budi"
        )
        val failures = mutableListOf<String>()
        prompts.forEach { prompt ->
            val intent = RequestIntentClassifier.classify(prompt)
            println("P4E1-E1-01 retrieval prompt=$prompt type=${intent.type} action=${intent.requestedAction} target=${intent.targetObject} outcomes=${GoalCoveragePolicy.requiredOutcomes(prompt)}")
            if (intent.requestedAction == RequestedAction.CAPTURE_PHOTO) failures += "$prompt -> CAPTURE_PHOTO"
            if (GoalCoveragePolicy.requiredOutcomes(prompt).contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)) failures += "$prompt -> PHOTO_CAPTURE"
        }
        assertTrue("generic retrieval became photography: $failures", failures.isEmpty())
    }

    @Test
    fun legitimatePhotographyRemainsPhotography() {
        val prompts = listOf(
            "Ambil foto",
            "Fotoin benda ini",
            "Fotoin saya",
            "Potret saya",
            "Tolong ambil gambar pemandangan"
        )
        val failures = mutableListOf<String>()
        prompts.forEach { prompt ->
            val intent = RequestIntentClassifier.classify(prompt)
            println("P4E1-E1-01 photo prompt=$prompt type=${intent.type} action=${intent.requestedAction} target=${intent.targetObject} outcomes=${GoalCoveragePolicy.requiredOutcomes(prompt)}")
            if (intent.requestedAction != RequestedAction.CAPTURE_PHOTO) failures += "$prompt -> ${intent.requestedAction}"
            if (!GoalCoveragePolicy.requiredOutcomes(prompt).contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)) failures += "$prompt -> no PHOTO_CAPTURE"
        }
        assertTrue("legitimate photography was not recognized: $failures", failures.isEmpty())
    }
}
