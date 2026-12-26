package com.example.asu.planner

import com.example.asu.chat.ChainState
import com.example.asu.chat.ResumePolicy
import com.example.asu.chat.StageChainStore
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.termux.TermuxJobEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerRecoveryPolicyTest {

    private fun task(
        status: String,
        steps: List<PlanStep>,
        id: String = "recovery"
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Pulihkan tugas",
        status = status,
        stepsJson = PlannerEntity.serializeSteps(steps),
        currentStepIndex = 0,
        updatedAt = 10L
    )

    private fun job(status: String, exitCode: Int? = null) = TermuxJobEntity(
        jobId = "job",
        token = "token",
        command = "deploy",
        status = status,
        exitCode = exitCode,
        summary = "ringkasan",
        taskId = "recovery",
        stepId = "step-1"
    )

    @Test
    fun interruptedRunningStepBecomesUnknownAndIsNotRetried() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.RUNNING))
        )
        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 500L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.parseSteps().single().status)
        assertEquals(0, updated.currentStepIndex)
        assertEquals(500L, updated.updatedAt)
        assertEquals(true, updated.errorSummary.contains("Tidak diulang otomatis"))
        assertEquals(PlannerStatus.RUNNING, source.parseSteps().single().status)
    }

    @Test
    fun crashBeforeFirstStepCheckpointRestoresUnstartedPlanAsReady() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(PlanStep("step-1", "Open app", "openApp", "Target"))
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 500L)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(0, updated.currentStepIndex)
        assertEquals(PlannerStatus.PLANNED, updated.parseSteps().single().status)
        assertEquals("", updated.errorSummary)
        assertEquals(source.updatedAt, updated.updatedAt)
    }

    @Test
    fun crashBetweenStepsRestoresNextPlannedStepAsReady() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Done", "openApp", "First", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Continue", "openApp", "Second")
            )
        ).copy(currentStepIndex = 1)

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 600L)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(1, updated.currentStepIndex)
        assertEquals(PlannerStatus.SUCCEEDED, updated.parseSteps()[0].status)
        assertEquals(PlannerStatus.PLANNED, updated.parseSteps()[1].status)
        assertEquals("", updated.errorSummary)
    }

    @Test
    fun allSucceededStepsPromoteInterruptedTaskToSucceeded() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Done", "openApp", "First", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Done", "openApp", "Second", status = PlannerStatus.SUCCEEDED)
            )
        ).copy(currentStepIndex = 2)

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.SUCCEEDED, updated.status)
        assertEquals(2, updated.currentStepIndex)
        assertEquals(700L, updated.updatedAt)
        assertEquals("", updated.errorSummary)
    }

    @Test
    fun interruptedPendingUiStepCannotRefreshExpiredUiCheckpoint() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Verify", "clickText", "Done")
            )
        )
        val now = 11 * 60_000L + source.updatedAt
        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, now)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(source.updatedAt, updated.updatedAt)
        assertFalse(ResumePolicy.shouldAutoResume(updated.parseSteps(), now - updated.updatedAt))
    }

    @Test
    fun interruptedPendingTermuxStepRetainsTwentyFourHourRecoveryWindow() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Run tests", "runTests", "tests")
            )
        )
        val now = 12 * 60 * 60_000L + source.updatedAt
        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, now)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(source.updatedAt, updated.updatedAt)
        assertTrue(ResumePolicy.shouldAutoResume(updated.parseSteps(), now - updated.updatedAt))
    }

    @Test
    fun unknownStepWithoutRunningMarkerRemainsUnknown() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep(
                    "step-1",
                    "Deploy",
                    "runTermux",
                    "deploy",
                    status = PlannerStatus.RESULT_UNKNOWN,
                    result = "Outcome unknown"
                )
            )
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 800L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.parseSteps().single().status)
        assertEquals("Outcome unknown", updated.errorSummary)
        assertNotEquals(PlannerStatus.READY, updated.status)
    }

    @Test
    fun inconsistentStepCheckpointBecomesUnknownInsteadOfReplaying() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(PlanStep("step-1", "Wait", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT))
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 900L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.parseSteps().single().status)
        assertEquals(true, updated.errorSummary.contains("tidak diulang otomatis"))
    }

    @Test
    fun emptyInterruptedPlanBecomesUnknownInsteadOfRemainingStuck() {
        val source = task(PlannerStatus.RUNNING, emptyList())

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 950L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals(10L, source.updatedAt)
        assertEquals(950L, updated.updatedAt)
    }

    @Test
    fun nonRunningTaskIsIgnoredByInterruptedRecovery() {
        val source = task(
            PlannerStatus.READY,
            listOf(PlanStep("step-1", "Pending", "openApp", "Target"))
        )

        assertNull(PlannerRecoveryPolicy.recoverInterruptedTask(source, 500L))
        assertEquals(10L, source.updatedAt)
    }

    @Test
    fun succeededTermuxJobCompletesWaitingStepAndReturnsTaskToReady() {
        val source = task(
            PlannerStatus.WAITING_RESULT,
            listOf(
                PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT),
                PlanStep("step-2", "Verify", "clickText", "Done")
            )
        )
        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(1, updated.currentStepIndex)
        assertEquals(PlannerStatus.SUCCEEDED, updated.parseSteps()[0].status)
        assertEquals(PlannerStatus.PLANNED, updated.parseSteps()[1].status)
        assertEquals("", updated.errorSummary)
        assertEquals(source.updatedAt, updated.updatedAt)
    }

    @Test
    fun recoveredTermuxCompletionCannotRefreshAnExpiredUiCheckpoint() {
        val source = task(
            PlannerStatus.WAITING_RESULT,
            listOf(
                PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT),
                PlanStep("step-2", "Verify", "clickText", "Done")
            )
        )
        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 11 * 60_000L)!!

        assertEquals(source.updatedAt, updated.updatedAt)
        assertFalse(ResumePolicy.shouldAutoResume(updated.parseSteps(), 11 * 60_000L - updated.updatedAt))
    }

    @Test
    fun recoveredTermuxOnlyTaskKeepsItsTwentyFourHourResumeWindow() {
        val source = task(
            PlannerStatus.WAITING_RESULT,
            listOf(
                PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT),
                PlanStep("step-2", "Run tests", "runTests", "tests")
            )
        )
        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 12 * 60 * 60_000L)!!

        assertEquals(source.updatedAt, updated.updatedAt)
        assertTrue(ResumePolicy.shouldAutoResume(updated.parseSteps(), 12 * 60 * 60_000L - updated.updatedAt))
    }

    @Test
    fun failedTermuxJobFailsTaskAndPreservesFailureSummary() {
        val source = task(
            PlannerStatus.WAITING_RESULT,
            listOf(PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT))
        )
        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("FAILED", 1), 800L)!!

        assertEquals(PlannerStatus.FAILED, updated.status)
        assertEquals(PlannerStatus.FAILED, updated.parseSteps().single().status)
        assertEquals("Pekerjaan Termux gagal: ringkasan", updated.errorSummary)
        assertEquals(800L, updated.updatedAt)
    }

    @Test
    fun missingOrUnknownTermuxJobBecomesUnknownWithoutRetry() {
        val source = task(
            PlannerStatus.WAITING_RESULT,
            listOf(PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT))
        )
        val missing = PlannerRecoveryPolicy.recoverWaitingResultTask(source, null, 900L)!!
        val unknown = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("RUNNING"), 901L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, missing.status)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, missing.parseSteps().single().status)
        assertEquals(true, missing.errorSummary.contains("Tidak diulang otomatis"))
        assertEquals(PlannerStatus.RESULT_UNKNOWN, unknown.status)
        assertNotEquals(PlannerStatus.READY, unknown.status)
    }

    @Test
    fun waitingRecoveryIgnoresTaskWithoutWaitingStepOrWrongTaskStatus() {
        val noWaitingStep = task(
            PlannerStatus.WAITING_RESULT,
            listOf(PlanStep("step-1", "Done", "runTermux", "deploy", status = PlannerStatus.SUCCEEDED))
        )
        val notWaitingTask = task(
            PlannerStatus.READY,
            listOf(PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT))
        )

        assertNull(PlannerRecoveryPolicy.recoverWaitingResultTask(noWaitingStep, job("SUCCEEDED"), 1_000L))
        assertNull(PlannerRecoveryPolicy.recoverWaitingResultTask(notWaitingTask, job("SUCCEEDED"), 1_000L))
    }

    // ================================================================
    // (F-1) Integritas struktur pada jalur pemulihan hasil Termux.
    // Parsing permisif TIDAK boleh menjadi dasar pemulihan; payload yang tidak
    // ter-decode PENUH tidak boleh diserialisasi ulang, menuju READY, atau
    // mengulang aksi. Data mentah WAJIB dipertahankan.
    // ================================================================

    private fun rawWaitingTask(id: String, stepsJson: String) = PlannerEntity(
        taskId = id,
        userGoal = "Pulihkan hasil Termux",
        status = PlannerStatus.WAITING_RESULT,
        stepsJson = stepsJson,
        currentStepIndex = 0,
        updatedAt = 1_000L
    )

    private fun validWaitingJson(): String = PlannerEntity.serializeSteps(
        listOf(
            PlanStep("step-1", "Deploy", "runTermux", "deploy", status = PlannerStatus.WAITING_RESULT),
            PlanStep("step-2", "Verifikasi", "clickText", "Selesai", dependencies = listOf("step-1"))
        )
    )

    @Test
    fun f1InvalidTrailingMemberIsRejectedWithoutRewritingRawPlan() {
        // Case A: langkah valid diikuti anggota array yang rusak (null).
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":[],"status":"WAITING_RESULT"},null]"""
        val source = rawWaitingTask("f1-trailing", raw)

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertNotEquals(PlannerStatus.READY, updated.status)
        assertEquals("Data mentah wajib dipertahankan", raw, updated.stepsJson)
        assertFalse(updated.checkpoint.contains("siap dilanjutkan"))
        assertFalse(updated.errorSummary.contains("selesai saat aSu tidak aktif"))
    }

    @Test
    fun f1InvalidMiddleMemberCannotEraseLaterEffectfulStepOrReachReady() {
        // Case B: langkah pertama valid, anggota tengah rusak, lalu langkah efek samping valid.
        // Parsing permisif lama akan menyimpan prefiks dan MENGHAPUS langkah efek samping.
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":[],"status":"WAITING_RESULT"},"corrupt",{"stepId":"step-3","action":"runTermuxScript","target":"rm -rf /tmp/x","dependencies":["step-1"]}]"""
        val source = rawWaitingTask("f1-middle", raw)

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertNotEquals(PlannerStatus.READY, updated.status)
        assertEquals("Langkah efek samping tidak boleh dihapus lewat erosi prefiks", raw, updated.stepsJson)
        assertTrue(
            "Langkah efek samping berikutnya harus tetap ada di data mentah",
            updated.stepsJson.contains("runTermuxScript")
        )
    }

    @Test
    fun f1TruncatedJsonIsRejectedWithoutRewritingRawPlan() {
        // Case C: dokumen JSON terpotong.
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":[],"status":"WAITING_RESULT"}"""
        val source = rawWaitingTask("f1-truncated", raw)

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals(raw, updated.stepsJson)
    }

    @Test
    fun f1WrongTypedDependenciesFieldIsRejectedWithoutBecomingEmptyList() {
        // Case D: `dependencies` bertipe salah (objek, bukan array). Tidak boleh diam-diam
        // menjadi daftar dependensi kosong (yang akan mengubah graf dan mengizinkan eksekusi).
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":{"bad":"type"},"status":"WAITING_RESULT"}]"""
        val source = rawWaitingTask("f1-deptype", raw)

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertNotEquals(PlannerStatus.READY, updated.status)
        assertEquals(raw, updated.stepsJson)
    }

    @Test
    fun f1RepeatedRecoveryNeverPromotesCorruptPlanAndPreservesRawData() {
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":[],"status":"WAITING_RESULT"},null]"""
        val source = rawWaitingTask("f1-repeat", raw)

        // Beberapa lintasan pemulihan atas snapshot rusak yang sama harus tetap gagal-tertutup.
        repeat(3) {
            val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!
            assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
            assertEquals(raw, updated.stepsJson)
            // Memasukkan kembali hasil RESULT_UNKNOWN tidak boleh menghasilkan transisi lanjutan.
            assertNull(PlannerRecoveryPolicy.recoverWaitingResultTask(updated, job("SUCCEEDED", 0), 700L))
        }
    }

    @Test
    fun f1ValidLegacyPlanStillRecoversToReady() {
        // Regresi: bentuk lama yang lengkap & struktural tetap boleh menuju READY.
        val source = rawWaitingTask("f1-valid", validWaitingJson())

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.READY, updated.status)
        assertEquals(PlannerStatus.SUCCEEDED, updated.parseSteps()[0].status)
    }

    @Test
    fun f1CorruptPlanCannotBecomeAutoResumeEligibleThroughPlanErosion() {
        // Case B + age boundary: erosi prefiks dapat membuat rencana rusak tampak seperti
        // rencana segar yang boleh dilanjutkan otomatis. Jalur auto-resume hanya mempertimbangkan
        // tugas PLANNED/READY, jadi proteksi sebenarnya adalah status: pemulihan rencana rusak
        // HARUS tetap RESULT_UNKNOWN dan tidak pernah READY.
        val raw = """[{"stepId":"step-1","action":"runTermux","target":"deploy","dependencies":[],"status":"WAITING_RESULT"},"corrupt",{"stepId":"step-3","action":"clickText","target":"Kirim","dependencies":["step-1"]}]"""
        val source = rawWaitingTask("f1-age", raw)

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(raw, updated.stepsJson)
        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertFalse(
            "Tugas rusak tidak boleh berada pada status yang dipertimbangkan auto-resume",
            updated.status == PlannerStatus.PLANNED || updated.status == PlannerStatus.READY
        )
    }

    // ================================================================
    // (P2-1) Gerbang bukti pemulihan: status langkah saja TIDAK cukup untuk SUCCEEDED.
    // ================================================================

    private fun playbackSteps(
        verifyStatus: String,
        verifyResult: String,
        binding: String
    ): List<PlanStep> = listOf(
        PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet", status = PlannerStatus.SUCCEEDED),
        PlanStep(
            "play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga",
            dependencies = listOf("open"), status = PlannerStatus.SUCCEEDED
        ),
        PlanStep(
            "mv", "Verifikasi MediaSession memutar lagu target",
            ToolRegistry.OBSERVE_SCREEN, "musicPlayback",
            dependencies = listOf("play"), status = verifyStatus,
            result = verifyResult, evidenceBinding = binding
        )
    )

    private fun boundPlaybackTask(taskId: String): PlannerEntity {
        val base = PlannerEntity(
            taskId = taskId,
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.RUNNING,
            stepsJson = PlannerEntity.serializeSteps(
                playbackSteps(
                    PlannerStatus.SUCCEEDED,
                    "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(
                        MusicPlaybackEvidence.PlaybackState.Playing(
                            MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"
                        )
                    ),
                    ""
                )
            ),
            currentStepIndex = 3,
            updatedAt = 10L
        )
        val binding = MediaPlaybackVerificationPolicy.buildEvidenceBinding(
            task = base,
            verifyStepId = "mv",
            expectedPackage = MusicPlaybackEvidence.MUSICOLET_PACKAGE,
            expectedTitle = "Bunga"
        )
        val bound = base.parseSteps().map { if (it.stepId == "mv") it.copy(evidenceBinding = binding) else it }
        return base.copy(stepsJson = PlannerEntity.serializeSteps(bound))
    }

    @Test
    fun allSucceededPlaybackStepsWithoutValidEvidenceRecoverAsUnknownNotSucceeded() {
        val source = PlannerEntity(
            taskId = "recovery_playback_noev",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.RUNNING,
            stepsJson = PlannerEntity.serializeSteps(
                playbackSteps(
                    PlannerStatus.SUCCEEDED,
                    "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(
                        MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(
                            MusicPlaybackEvidence.MUSICOLET_PACKAGE
                        )
                    ),
                    ""
                )
            ),
            currentStepIndex = 3,
            updatedAt = 10L
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertNotEquals(PlannerStatus.SUCCEEDED, updated.status)
        // Langkah yang sudah SUCCEEDED dipertahankan: tidak ada aksi non-idempoten yang diulang.
        assertTrue(updated.parseSteps().all { it.status == PlannerStatus.SUCCEEDED })
        assertEquals(700L, updated.updatedAt)
    }

    @Test
    fun allSucceededPlaybackStepsWithValidBoundEvidenceRecoverAsSucceeded() {
        val source = boundPlaybackTask("recovery_playback_valid")

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.SUCCEEDED, updated.status)
        assertEquals(700L, updated.updatedAt)
        assertEquals("", updated.errorSummary)
    }

    @Test
    fun allSucceededNonPlaybackStepsStillPromoteToSucceeded() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Done", "openApp", "First", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Done", "openApp", "Second", status = PlannerStatus.SUCCEEDED)
            ),
            id = "recovery_nonplayback"
        ).copy(currentStepIndex = 2)

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.SUCCEEDED, updated.status)
        assertEquals("", updated.errorSummary)
    }

    @Test
    fun allSucceededPreparationStageWithContinuationRecoversAsUnknown() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep("step-1", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", status = PlannerStatus.SUCCEEDED),
                PlanStep("step-2", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "", status = PlannerStatus.SUCCEEDED)
            ),
            id = "recovery_stage_continue"
        ).copy(
            currentStepIndex = 2,
            stageChainState = StageChainStore.toJson(
                ChainState(
                    taskId = "recovery_stage_continue",
                    goal = "Kirim pesan test ke self dari wa",
                    wantsContinue = true,
                    stage = 1,
                    repairsLeft = 1,
                    checksLeft = 1,
                    notes = ""
                )
            ).toString()
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertTrue(updated.checkpoint.contains("rantai tahap"))
        assertTrue(updated.errorSummary.contains("rantai tahap"))
        assertTrue(updated.parseSteps().all { it.status == PlannerStatus.SUCCEEDED })
    }

    @Test
    fun allSucceededMutatingStepsWithoutReadOnlyCheckRecoversAsUnknown() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(
                PlanStep(
                    "step-1",
                    "Deploy aplikasi",
                    ToolRegistry.RUN_TERMUX_SCRIPT,
                    "deploy",
                    status = PlannerStatus.SUCCEEDED,
                    result = "deploy selesai"
                )
            ),
            id = "recovery_mutating_no_check"
        ).copy(currentStepIndex = 1)

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertTrue(updated.checkpoint.contains("read-only"))
        assertTrue(updated.parseSteps().single().status == PlannerStatus.SUCCEEDED)
    }

    @Test
    fun structurallyCorruptInterruptedPlanFailsClosedWithoutRewritingRawJson() {
        val corrupt = """[{"stepId":"s1","action":"openApp","target":"x","dependencies":[]},null]"""
        val source = PlannerEntity(
            taskId = "recovery_corrupt",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.RUNNING,
            stepsJson = corrupt,
            updatedAt = 10L
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertEquals("Data mentah tidak boleh diubah saat penolakan", corrupt, updated.stepsJson)
        assertEquals(700L, updated.updatedAt)
    }

    @Test
    fun repeatedRecoveryNeverPromotesPlaybackTaskOnStatusesAlone() {
        val source = PlannerEntity(
            taskId = "recovery_playback_repeat",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.RUNNING,
            stepsJson = PlannerEntity.serializeSteps(
                playbackSteps(
                    PlannerStatus.SUCCEEDED,
                    "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(
                        MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(
                            MusicPlaybackEvidence.MUSICOLET_PACKAGE
                        )
                    ),
                    ""
                )
            ),
            currentStepIndex = 3,
            updatedAt = 10L
        )

        var current: PlannerEntity = source
        repeat(3) { round ->
            // Simulasikan resume/replan yang menormalkan status kembali ke RUNNING.
            current = current.copy(status = PlannerStatus.RUNNING)
            val updated = PlannerRecoveryPolicy.recoverInterruptedTask(current, 700L + round)
            assertNotNull(updated)
            assertEquals(
                "Pemulihan berulang tidak boleh mempromosikan sukses tanpa bukti",
                PlannerStatus.RESULT_UNKNOWN, updated!!.status
            )
            current = updated
        }
    }

    @Test
    fun recoveryProjectionKeepsNonPlaybackTaskUntouched() {
        val source = task(
            PlannerStatus.RUNNING,
            listOf(PlanStep("step-1", "Done", "openApp", "First", status = PlannerStatus.SUCCEEDED)),
            id = "recovery_projection_nonplayback"
        )

        val projected = MediaPlaybackVerificationPolicy.recoveryProjectionForInterruptedTask(source)

        assertEquals(PlannerStatus.RUNNING, projected.status)
        assertEquals(source.stepsJson, projected.stepsJson)
    }

    @Test
    fun recoveryDoesNotPromoteAllSucceededOutcomeTaskWithoutEvidence() {
        val steps = listOf(
            PlanStep("conversation", "Pilih chat", ToolRegistry.CLICK_TEXT, "Self", status = PlannerStatus.SUCCEEDED),
            PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test", status = PlannerStatus.SUCCEEDED),
            PlanStep(
                "send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim",
                verifyText = "Pesan terkirim", status = PlannerStatus.SUCCEEDED
            )
        )
        val source = PlannerEntity(
            taskId = "recovery_outcome",
            userGoal = "Kirim pesan test ke self dari wa",
            status = PlannerStatus.RUNNING,
            stepsJson = PlannerEntity.serializeSteps(steps),
            updatedAt = 10L
        )

        val updated = PlannerRecoveryPolicy.recoverInterruptedTask(source, 500L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        assertTrue(updated.checkpoint.contains("belum terbukti"))
        assertNotEquals(PlannerStatus.SUCCEEDED, updated.status)
    }

    @Test
    fun recoveredTermuxOutcomeWithoutPostconditionIsUnknown() {
        val step = PlanStep(
            "step-1", "Hapus file besar", ToolRegistry.RUN_TERMUX,
            "rm /storage/emulated/0/big.bin",
            verifyText = "big.bin terhapus",
            status = PlannerStatus.WAITING_RESULT
        )
        val source = PlannerEntity(
            taskId = "recovery",
            userGoal = "Hapus file besar",
            status = PlannerStatus.WAITING_RESULT,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            updatedAt = 10L
        )

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(source, job("SUCCEEDED", 0), 700L)!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        val recovered = updated.parseSteps().single()
        assertEquals(PlannerStatus.RESULT_UNKNOWN, recovered.status)
        assertTrue(recovered.outcomeEvidence.isNotBlank())
        assertTrue(updated.checkpoint.contains("outcome belum terbukti"))
    }

    @Test
    fun recoveredTermuxOutcomeWithStdoutOnlyStaysUnknown() {
        val step = PlanStep(
            "step-1", "Hapus file besar", ToolRegistry.RUN_TERMUX,
            "rm /storage/emulated/0/big.bin",
            verifyText = "big.bin terhapus",
            status = PlannerStatus.WAITING_RESULT
        )
        val source = PlannerEntity(
            taskId = "recovery",
            userGoal = "Hapus file besar",
            status = PlannerStatus.WAITING_RESULT,
            stepsJson = PlannerEntity.serializeSteps(listOf(step)),
            updatedAt = 10L
        )

        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(
            source,
            job("SUCCEEDED", 0).copy(stdout = "big.bin terhapus"),
            700L
        )!!

        assertEquals(PlannerStatus.RESULT_UNKNOWN, updated.status)
        val recovered = updated.parseSteps().single()
        assertEquals(PlannerStatus.RESULT_UNKNOWN, recovered.status)
        assertTrue(recovered.outcomeEvidence.isNotBlank())
    }

    @Test
    fun recoveryProjectionFailsClosedOnCorruptPlaybackPlanWithoutRewritingRawJson() {
        val corrupt = """[{"stepId":"s1","action":"openApp","target":"x","dependencies":[]},null]"""
        val source = PlannerEntity(
            taskId = "recovery_projection_corrupt",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.RUNNING,
            stepsJson = corrupt,
            updatedAt = 10L
        )

        val projected = MediaPlaybackVerificationPolicy.recoveryProjectionForInterruptedTask(source)

        assertEquals(PlannerStatus.RESULT_UNKNOWN, projected.status)
        assertEquals(corrupt, projected.stepsJson)
    }
}
