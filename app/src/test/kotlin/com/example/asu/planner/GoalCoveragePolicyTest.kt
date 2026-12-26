package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guard for the physical-device false success: a plan that only opens
 * WhatsApp and observes the screen must never satisfy "kirim pesan ...".
 */
class GoalCoveragePolicyTest {

    private fun step(
        action: String,
        target: String = "",
        description: String = "",
        details: String = ""
    ): PlanStep = PlanStep(
        stepId = "s_${action}_${target.hashCode()}_${description.hashCode()}",
        description = description,
        action = action,
        target = target,
        details = details
    )

    private val whatsappPrepPlan = listOf(
        step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
        step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp untuk mencari elemen pencarian dan kontak")
    )

    @Test
    fun messageSendGoalIsDetectedInIndonesianAndEnglish() {
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Kirim pesan test ke self dari wa")
            .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
        assertTrue(GoalCoveragePolicy.requiredOutcomes("balas pesan dari Ali")
            .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
        assertTrue(GoalCoveragePolicy.requiredOutcomes("send a message to Ali")
            .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
    }

    @Test
    fun simpleAndReadOnlyRequestsHaveNoOutcomeGate() {
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Buka WhatsApp").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Cari berita di Chrome").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Baca pesan dari Ali").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Putar lagu bunga di musik").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Jangan kirim pesan ke Ali").isEmpty())
    }

    @Test
    fun photoAndCommitGoalsAreDetected() {
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Ambil foto")
            .contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE))
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Hapus akun")
            .contains(GoalCoveragePolicy.RequiredOutcome.COMMIT))
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Beli tiket bioskop")
            .contains(GoalCoveragePolicy.RequiredOutcome.COMMIT))
    }

    @Test
    fun openingTheCameraIsNotATakePhotoGoal() {
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Buka kamera").isEmpty())
    }

    @Test
    fun developerGoalsWithOutcomesAreNotExempt() {
        assertTrue(
            GoalCoveragePolicy.requiredOutcomes("Hapus file di termux")
                .contains(GoalCoveragePolicy.RequiredOutcome.COMMIT)
        )
        assertTrue(
            GoalCoveragePolicy.requiredOutcomes("Kirim pesan test lewat termux")
                .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
        assertTrue(
            GoalCoveragePolicy.requiredOutcomes("git push repo")
                .contains(GoalCoveragePolicy.RequiredOutcome.COMMIT)
        )
        assertTrue(GoalCoveragePolicy.requiredOutcomes("kirim file ke laptop lewat terminal").isEmpty())
    }

    @Test
    fun openAppPlusObservationDoesNotCoverASendMessageGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND),
            GoalCoveragePolicy.missingOutcomes(goal, whatsappPrepPlan)
        )
        assertTrue(GoalCoveragePolicy.isFinalPlanIncomplete(goal, whatsappPrepPlan, wantsContinue = false))
    }

    @Test
    fun aStagedPlanMayObserveFirstButTheFinalPlanMayNot() {
        val goal = "Kirim pesan test ke self dari wa"
        assertFalse(GoalCoveragePolicy.isFinalPlanIncomplete(goal, whatsappPrepPlan, wantsContinue = true))
    }

    @Test
    fun planWithARealSendControlCoversTheGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        val plan = whatsappPrepPlan + listOf(
            step(ToolRegistry.CLICK_TEXT, "Cari", "Buka pencarian"),
            step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan"),
            step(ToolRegistry.CLICK_TEXT, "Kirim", "Kirim pesan")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, plan).isEmpty())
    }

    @Test
    fun tapWithSendIntentCoversTheGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        val tapSend = listOf(
            step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
            step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan"),
            step(ToolRegistry.TAP_AT, "540,2100", description = "Kirim pesan")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, tapSend).isEmpty())
    }

    @Test
    fun tapWithSendIntentWithoutDraftIsStillIncomplete() {
        val goal = "Kirim pesan test ke self dari wa"
        val tapSend = listOf(
            step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
            step(ToolRegistry.TAP_AT, "540,2100", description = "Kirim pesan")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, tapSend)
            .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
    }

    @Test
    fun photoGoalNeedsTheGroundedShutterAction() {
        val goal = "Ambil foto"
        val openOnly = listOf(step(ToolRegistry.OPEN_APP, "Kamera", "Buka kamera"))
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
            GoalCoveragePolicy.missingOutcomes(goal, openOnly)
        )
        val withShutter = openOnly + step(ToolRegistry.TAP_AT, "cameraShutter", "Tekan rana")
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, withShutter).isEmpty())
    }

    @Test
    fun destructiveGoalNeedsACommitControl() {
        val goal = "Hapus akun"
        val openOnly = listOf(step(ToolRegistry.OPEN_APP, "Pengaturan", "Buka pengaturan"))
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.COMMIT),
            GoalCoveragePolicy.missingOutcomes(goal, openOnly)
        )
        val withDelete = openOnly + step(ToolRegistry.CLICK_TEXT, "Hapus akun", "Hapus akun")
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, withDelete).isEmpty())
    }

    @Test
    fun termuxStepCanBeTheRequestedTerminalActionButStillNeedsPostconditionEvidence() {
        val goal = "hapus file besar"
        val plan = listOf(
            step(
                ToolRegistry.RUN_TERMUX,
                "rm /storage/emulated/0/big.bin",
                description = "Hapus file besar"
            )
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, plan).isEmpty())
        assertTrue(
            "Exit code alone must not prove the requested outcome",
            GoalCoveragePolicy.provenOutcomes(
                goal,
                plan.map { it.copy(status = PlannerStatus.SUCCEEDED) },
                "task"
            ).isEmpty()
        )
    }

    @Test
    fun allTermuxPlanWithOnlyExitCodeCannotProveAnUnrelatedMessageGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        val plan = listOf(
            step(ToolRegistry.RUN_TERMUX, "pwd", description = "Cek direktori")
        )
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND),
            GoalCoveragePolicy.missingOutcomes(goal, plan)
        )
        assertTrue(GoalCoveragePolicy.provenOutcomes(goal, plan, "task").isEmpty())
    }

    @Test
    fun termuxStepWithConcretePostconditionCoversAndProvesTheOutcome() {
        val goal = "Hapus file besar"
        val now = System.currentTimeMillis()
        val base = PlanStep(
            stepId = "termux",
            description = "Hapus file besar",
            action = ToolRegistry.RUN_TERMUX,
            target = "rm /storage/emulated/0/big.bin",
            verifyText = "big.bin terhapus"
        )
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = "task",
            goal = goal,
            step = base,
            actionEvidence = com.example.asu.core.ActionEvidence.TermuxTargetState(
                taskId = "task",
                stepId = base.stepId,
                targetIdentity = "/storage/emulated/0/big.bin",
                probeKind = TermuxOutcomeObservationPolicy.Kind.DELETE_FILE.name,
                before = com.example.asu.core.TermuxProbeSnapshot(true, "/storage/emulated/0/big.bin", 0, now - 900L),
                after = com.example.asu.core.TermuxProbeSnapshot(false, "", 1, now - 800L),
                actionAt = now - 1_000L,
                observedAt = now - 800L
            ),
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        val completed = base.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Termux selesai",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.COMMIT),
            GoalCoveragePolicy.provenOutcomes(goal, listOf(completed), "task")
        )
    }

    @Test
    fun singleActionCannotStandInForAMessageGoal() {
        val goal = "Kirim pesan test ke self dari wa"
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "WhatsApp"))
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.CLICK_TEXT, "Kirim"))
    }

    @Test
    fun singleActionRulesPreserveSimpleAndPhotoFlows() {
        assertTrue(GoalCoveragePolicy.isSingleActionSufficient("Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"))
        assertTrue(GoalCoveragePolicy.isSingleActionSufficient("Ambil foto", ToolRegistry.TAP_AT, "cameraShutter"))
        assertFalse(GoalCoveragePolicy.isSingleActionSufficient("Ambil foto", ToolRegistry.OPEN_APP, "Kamera"))
    }

    @Test
    fun sendApprovalDetailsNameTheRecipient() {
        val detail = GoalCoveragePolicy.approvalDetailsFor(
            "Kirim pesan test ke self dari wa",
            step(ToolRegistry.CLICK_TEXT, "Kirim", "Kirim pesan")
        )
        assertTrue(detail.contains("Penerima: self"))
    }

    @Test
    fun refinementPromptRequiresTheTerminalActionAndThePlan() {
        val json = """{"type":"plan","goal":"Kirim pesan","steps":[]}"""
        val prompt = GoalCoveragePolicy.buildRefinementPrompt(
            json,
            "Kirim pesan test ke self dari wa",
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
        assertTrue(prompt.contains("Kirim pesan test ke self dari wa"))
        assertTrue(prompt.contains("kirim"))
        assertTrue(prompt.contains("verifyText"))
        assertTrue(prompt.contains("HANYA JSON plan"))
        assertTrue(prompt.contains(json))
    }

    @Test
    fun compoundOutcomeSplitAcrossTwoStagesIsCovered() {
        val goal = "Ambil foto lalu kirim pesan test ke Ali"
        val stage1 = listOf(step(ToolRegistry.OPEN_APP, "Kamera", "Buka kamera"), step(ToolRegistry.TAP_AT, "cameraShutter"))
        val stage2 = listOf(
            step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
            step(ToolRegistry.CLICK_TEXT, "Ali", "Pilih chat Ali"),
            step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test").copy(status = PlannerStatus.SUCCEEDED),
            evidencedSend(goal, "Ali")
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, stage1).isNotEmpty())
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, stage1 + stage2).isEmpty())
    }

    @Test
    fun rejectionMessageStatesThatNothingWasExecuted() {
        val message = GoalCoveragePolicy.rejectionMessage(
            "Kirim pesan test ke self dari wa",
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
        assertTrue(message.contains("tidak memuat tindakan akhir"))
        assertTrue(message.contains("Tidak ada tindakan yang dijalankan"))
    }

    @Test
    fun plainTextConclusionAfterPreparationStageIsUnproven() {
        val gap = GoalCoveragePolicy.unprovenConclusionOutcomes(
            "Kirim pesan test ke self dari wa",
            emptySet()
        )
        assertEquals(setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND), gap)
    }

    @Test
    fun plainTextConclusionAfterEvidencedSendStageIsProven() {
        val fullPlan = whatsappPrepPlan + listOf(
            step(ToolRegistry.CLICK_TEXT, "Self", "Pilih chat diri sendiri"),
            step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test").copy(status = PlannerStatus.SUCCEEDED),
            evidencedSend()
        )
        val proven = GoalCoveragePolicy.provenOutcomes("Kirim pesan test ke self dari wa", fullPlan, "task")
        assertTrue(
            GoalCoveragePolicy.unprovenConclusionOutcomes(
                "Kirim pesan test ke self dari wa", proven
            ).isEmpty()
        )
    }

    @Test
    fun clickedSendWithoutEvidenceIsNotAProvenOutcome() {
        val clickedOnly = whatsappPrepPlan + listOf(
            step(ToolRegistry.CLICK_TEXT, "Self", "Pilih chat diri sendiri"),
            step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test"),
            step(ToolRegistry.CLICK_TEXT, "Kirim", "Kirim pesan")
        )
        assertTrue(
            GoalCoveragePolicy.provenOutcomes("Kirim pesan test ke self dari wa", clickedOnly, "task").isEmpty()
        )
    }

    @Test
    fun verificationAndRecoveryConclusionsStillRequireProvenOutcomes() {
        val goal = "Kirim pesan test ke self dari wa"
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND),
            GoalCoveragePolicy.unprovenConclusionOutcomes(goal, emptySet())
        )
        assertTrue(
            GoalCoveragePolicy.unprovenConclusionOutcomes(
                goal,
                setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
            ).isEmpty()
        )
    }

    @Test
    fun threeStageGoalUsesTheChainLedgerInsteadOfATwoStageWindow() {
        val goal = "Ambil foto lalu kirim pesan test ke Ali"
        val finalSend = listOf(
            evidencedSend(goal, "Ali")
        )
        assertTrue(
            GoalCoveragePolicy.missingOutcomes(
                goal,
                finalSend,
                alreadyProven = setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
                priorDraftAvailable = true
            ).isEmpty()
        )
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
            GoalCoveragePolicy.missingOutcomes(
                goal,
                finalSend,
                alreadyProven = emptySet(),
                priorDraftAvailable = true
            )
        )
    }

    @Test
    fun cameraMediaStoreEvidenceProvesPhotoCaptureWithoutText() {
        val camera = evidencedCamera()
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
            GoalCoveragePolicy.provenOutcomes("Ambil foto", listOf(camera), "task")
        )
    }

    private fun evidencedSend(
        goalText: String = "Kirim pesan test ke self dari wa",
        recipient: String = "Self"
    ): PlanStep {
        val step = PlanStep(
            stepId = "send",
            description = "Kirim pesan",
            action = ToolRegistry.CLICK_TEXT,
            target = "Kirim",
            verifyText = "Pesan terkirim"
        )
        val now = System.currentTimeMillis()
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = "task",
            goal = goalText,
            step = step,
            priorSteps = listOf(
                PlanStep("conversation", "Pilih chat", ToolRegistry.CLICK_TEXT, recipient),
                PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test")
            ),
            preActionLines = listOf("[com.whatsapp] $recipient", "[com.whatsapp] test", "[com.whatsapp] Kirim"),
            postActionLines = listOf("[com.whatsapp] $recipient: test — Pesan terkirim"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        return step.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Klik telah dikirim (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
    }

    private fun evidencedCamera(): PlanStep {
        val step = PlanStep(
            stepId = "camera",
            description = "Tekan rana",
            action = ToolRegistry.TAP_AT,
            target = "cameraShutter"
        )
        val now = System.currentTimeMillis()
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = "task",
            goal = "Ambil foto",
            step = step,
            preActionLines = listOf("[camera] Rana"),
            actionEvidence = ActionEvidence.CameraCapture(
                taskId = "task",
                stepId = "camera",
                mediaStoreRowId = 42L,
                actionAt = now - 1_000L,
                observedAt = now
            ),
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        return step.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Foto tersimpan",
            outcomeEvidence = evidence.toJson().toString()
        )
    }

    @Test
    fun conclusionMessageSaysCheckpointIsRetained() {
        val message = GoalCoveragePolicy.conclusionNotProvenMessage(
            "Kirim pesan test ke self dari wa",
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
        assertTrue(message.contains("belum terbukti"))
        assertTrue(message.contains("Ringkasan teks bukan bukti"))
        assertTrue(message.contains("Checkpoint dipertahankan"))
    }
}
