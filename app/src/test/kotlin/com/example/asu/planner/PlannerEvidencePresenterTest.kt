package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerEvidencePresenterTest {

    private val taskId = "task-evidence"
    private val goal = "Kirim pesan test ke self dari wa"

    private fun task(steps: List<PlanStep>, id: String = taskId) = PlannerEntity(
        taskId = id,
        userGoal = goal,
        status = PlannerStatus.SUCCEEDED,
        stepsJson = PlannerEntity.serializeSteps(steps),
        updatedAt = System.currentTimeMillis()
    )

    private fun verifiedStep(now: Long = System.currentTimeMillis()): PlanStep {
        val source = PlanStep(
            stepId = "send",
            description = "Kirim pesan",
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            verifyText = "Pesan terkirim"
        )
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = source,
            priorSteps = listOf(
                PlanStep("conversation", "Pilih chat", ToolRegistry.CLICK_TEXT, "Self"),
                PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test")
            ),
            preActionLines = listOf(
                "[com.whatsapp] Self",
                "[com.whatsapp] test",
                "[com.whatsapp] Kirim"
            ),
            postActionLines = listOf(
                "[com.whatsapp] Self",
                "[com.whatsapp] Self: test — Pesan terkirim"
            ),
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        check(evidence.valid) { evidence.reason }
        return source.copy(
            status = PlannerStatus.SUCCEEDED,
            outcomeEvidence = evidence.toJson().toString()
        )
    }

    @Test
    fun validVerifierRecordIsPresentedOnlyAfterCanonicalPlannerValidation() {
        val now = System.currentTimeMillis()
        val sourceStep = verifiedStep(now)
        val sourceRecord = OutcomeEvidence.fromJson(sourceStep.outcomeEvidence)!!
        val step = sourceStep.copy(
            outcomeEvidence = sourceRecord.copy(detail = "Terkirim ke private.contact@example.com").toJson().toString()
        )
        val presentation = PlannerEvidencePresenter.present(task(listOf(step)), step, now)

        assertEquals("TERVERIFIKASI OLEH VERIFIER", presentation.statusLabel)
        assertEquals("Teks status UI (post-condition)", presentation.sourceLabel)
        assertEquals(taskId, presentation.taskId)
        assertEquals("send", presentation.stepId)
        assertEquals(now - 1_000L, presentation.actionAt)
        assertEquals(now, presentation.observedAt)
        assertTrue(presentation.hasStoredRecord)
        assertFalse(presentation.detail.contains("private.contact@example.com"))
    }

    @Test
    fun taskIdentityMismatchCannotBePresentedAsVerified() {
        val now = System.currentTimeMillis()
        val step = verifiedStep(now)
        val presentation = PlannerEvidencePresenter.present(task(listOf(step), id = "another-task"), step, now)

        assertEquals("TIDAK TERVERIFIKASI", presentation.statusLabel)
        assertTrue(presentation.reason.contains("tidak cocok"))
    }

    @Test
    fun unknownSourceCannotBePresentedAsVerifiedEvenWhenRecordClaimsValid() {
        val now = System.currentTimeMillis()
        val step = verifiedStep(now)
        val evidence = OutcomeEvidence.fromJson(step.outcomeEvidence)!!
        val forgedSourceStep = step.copy(outcomeEvidence = evidence.copy(source = "CALLER_ASSERTED").toJson().toString())
        val presentation = PlannerEvidencePresenter.present(task(listOf(forgedSourceStep)), forgedSourceStep, now)

        assertEquals("TIDAK TERVERIFIKASI", presentation.statusLabel)
        assertTrue(presentation.reason.contains("Sumber bukti"))
    }

    @Test
    fun invalidTimestampOrderCannotBePresentedAsVerified() {
        val now = System.currentTimeMillis()
        val step = verifiedStep(now)
        val evidence = OutcomeEvidence.fromJson(step.outcomeEvidence)!!
        val invalidStep = step.copy(
            outcomeEvidence = evidence.copy(actionAt = now + 500L, observedAt = now).toJson().toString()
        )
        val presentation = PlannerEvidencePresenter.present(task(listOf(invalidStep)), invalidStep, now)

        assertEquals("TIDAK TERVERIFIKASI", presentation.statusLabel)
        assertTrue(presentation.reason.contains("Waktu aksi"))
    }

    @Test
    fun malformedStoredRecordIsReportedWithoutInferringSuccess() {
        val step = PlanStep(
            stepId = "send",
            description = "Kirim pesan",
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            status = PlannerStatus.SUCCEEDED,
            outcomeEvidence = "{"
        )
        val presentation = PlannerEvidencePresenter.present(task(listOf(step)), step)

        assertEquals("RECORD TIDAK DAPAT DIBACA", presentation.statusLabel)
        assertTrue(presentation.hasStoredRecord)
        assertNull(OutcomeEvidence.fromJson("{"))
    }

    @Test
    fun mediaSessionPlanBindingIsNotMisreportedAsAttestation() {
        val anchor = PlanStep(
            stepId = "play",
            description = "Mulai pemutaran",
            action = ToolRegistry.CLICK_TEXT,
            target = "Putar"
        )
        val verify = PlanStep(
            stepId = "verify",
            description = "Verifikasi MediaSession",
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "player"
        ).apply {
            evidenceBinding = JSONObject().apply {
                put("v", 1)
                put("generation", "generation-1")
                put("anchorStepId", anchor.stepId)
                put("anchorAction", anchor.action)
                put("anchorTarget", anchor.target)
                put("package", "com.example.player")
                put("title", "Lagu uji")
            }.toString()
        }
        val presentation = PlannerEvidencePresenter.present(task(listOf(anchor, verify)), verify)

        assertEquals("BINDING TERSIMPAN — BUKAN ATTESTATION", presentation.statusLabel)
        assertEquals("MediaSession plan binding", presentation.sourceLabel)
        assertNull(presentation.observedAt)
        assertTrue(presentation.reason.contains("tidak menerbitkan bukti"))
    }

    @Test
    fun missingEvidenceIsExplicitlyReportedAsNotAvailable() {
        val step = PlanStep(
            stepId = "inspect",
            description = "Periksa layar",
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "current"
        )
        val presentation = PlannerEvidencePresenter.present(task(listOf(step)), step)

        assertEquals("BELUM ADA RECORD BUKTI", presentation.statusLabel)
        assertFalse(presentation.hasStoredRecord)
        assertTrue(presentation.reason.contains("Belum ada record"))
    }
}
