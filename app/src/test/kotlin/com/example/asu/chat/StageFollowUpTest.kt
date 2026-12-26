package com.example.asu.chat

import com.example.asu.executor.ToolRegistry

import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerStatus
import com.example.asu.observe.ScreenDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageFollowUpTest {
    @Test
    fun webOpenIsAllowedOnlyAsReadOnlyInspectionTool() {
        val open = PlanStep("s1", "Read source", ToolRegistry.WEB_OPEN, "https://example.com")
        val click = PlanStep("s2", "Submit something", ToolRegistry.CLICK_TEXT, "Submit")
        assertTrue(StageFollowUp.isReadOnlyPlan(listOf(open)))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(open, click)))
    }

    @Test
    fun planWantsContinueReadsFlagSafely() {
        assertTrue(StageFollowUp.planWantsContinue("""{"type":"plan","continue":true,"steps":[]}"""))
        assertFalse(StageFollowUp.planWantsContinue("""{"type":"plan","steps":[]}"""))
        assertFalse(StageFollowUp.planWantsContinue("bukan json"))
        assertFalse(StageFollowUp.planWantsContinue(null))
    }

    @Test
    fun decideContinuesOnlyAfterSuccessAndRepairsOnlyAfterFailure() {
        assertEquals(StageFollowUp.Kind.CONTINUE, StageFollowUp.decide(PlannerStatus.SUCCEEDED, true, 1, 2))
        assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(PlannerStatus.SUCCEEDED, false, 1, 2))
        assertEquals(StageFollowUp.Kind.REPAIR, StageFollowUp.decide(PlannerStatus.FAILED, false, 1, 2))
        assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(PlannerStatus.FAILED, false, 1, 0))
    }

    @Test
    fun uncertainBlockedAndApprovalNeverAutoContinue() {
        for (status in listOf(PlannerStatus.RESULT_UNKNOWN, PlannerStatus.BLOCKED, PlannerStatus.WAITING_APPROVAL, PlannerStatus.CANCELLED)) {
            assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(status, true, 1, 2))
        }
    }

    @Test
    fun staleUiActionsCanTriggerReadOnlyInspectWithoutReplayingTheAction() {
        val uncertainClick = step(ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.RESULT_UNKNOWN)
        assertTrue(StageFollowUp.hasUnknownStep(listOf(uncertainClick)))
        assertEquals(
            StageFollowUp.Kind.INSPECT,
            StageFollowUp.decide(
                PlannerStatus.RESULT_UNKNOWN,
                wantsContinue = false,
                stage = 1,
                repairsLeft = 0,
                hasInspectableUnknownStep = StageFollowUp.hasUnknownStep(listOf(uncertainClick)),
                checksLeft = 2
            )
        )
        val observe = step(ToolRegistry.OBSERVE_SCREEN, "")
        assertTrue(StageFollowUp.isReadOnlyPlan(listOf(observe)))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(uncertainClick)))
    }

    @Test
    fun unknownUiStepsCanBeInspectedLocallyButTermuxUnknownStillNeedsItsOwnInspector() {
        val unknownClick = step(ToolRegistry.CLICK_TEXT, "Search", PlannerStatus.RESULT_UNKNOWN)
        val unknownTermux = step(ToolRegistry.RUN_TERMUX, "git -C ~/aSuu status", PlannerStatus.RESULT_UNKNOWN)
        assertTrue(StageFollowUp.hasUnknownUiStep(listOf(unknownClick)))
        assertFalse(StageFollowUp.hasUnknownUiStep(listOf(unknownTermux)))
    }

    @Test
    fun uiRecoveryPromptUsesTheLatestForegroundSnapshotAndForbidsBlindReplay() {
        val uncertain = step(ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.RESULT_UNKNOWN)
        val digest = ScreenDigest(
            "com.whatsapp",
            listOf("[com.whatsapp] Chat Ali", "[com.whatsapp] Pesan terkirim")
        )

        val prompt = StageFollowUp.buildUiRecoveryPrompt(
            "Kirim pesan ke Ali",
            listOf(uncertain),
            digest
        )

        assertTrue(prompt.contains("com.whatsapp"))
        assertTrue(prompt.contains("Pesan terkirim"))
        assertTrue(prompt.contains("RESULT_UNKNOWN"))
        assertTrue(prompt.contains("Jangan mengulang"))
        assertTrue(prompt.contains("Kirim/Send"))
        assertTrue(prompt.contains("message"))
    }

    @Test
    fun uiRecoveryAllowsARealContinuationButRejectsTheSameUnknownOperation() {
        val uncertainSearch = step(ToolRegistry.CLICK_TEXT, "Search", PlannerStatus.RESULT_UNKNOWN)
        val continueFromCurrentScreen = listOf(
            step(ToolRegistry.TYPE_TEXT, "gsmarena")
        )
        val replaySearch = listOf(
            step(ToolRegistry.CLICK_TEXT, "Search")
        )

        assertTrue(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainSearch), continueFromCurrentScreen))
        assertFalse(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainSearch), replaySearch))
    }

    @Test
    fun uiRecoveryRejectsAnyCoordinateTapWhileAnEarlierCoordinateTapIsUnknown() {
        val uncertainIconTap = step(ToolRegistry.TAP_AT, "tapAt(420, 880)", PlannerStatus.RESULT_UNKNOWN)
        val shiftedTapInsideLikelyIconBounds = listOf(step(ToolRegistry.TAP_AT, "tapAt(426, 884)"))
        val distantTap = listOf(step(ToolRegistry.TAP_AT, "tapAt(900, 1600)"))
        val inspectInstead = listOf(step(ToolRegistry.OBSERVE_SCREEN, ""))

        // Coordinates have no stable semantic identity; both near and far taps are
        // held until INSPECT resolves the previous tap, preventing offset bypasses.
        assertFalse(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainIconTap), shiftedTapInsideLikelyIconBounds))
        assertFalse(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainIconTap), distantTap))
        assertTrue(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainIconTap), inspectInstead))
    }

    @Test
    fun uiRecoveryRejectsTranslatedIrreversibleTapsButAllowsReadOnlyInspection() {
        val uncertainSend = step(ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.RESULT_UNKNOWN)
        val translatedSend = listOf(step(ToolRegistry.CLICK_TEXT, "Send"))
        val readOnlyInspect = listOf(step(ToolRegistry.OBSERVE_SCREEN, ""))

        assertFalse(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainSend), translatedSend))
        assertTrue(StageFollowUp.isValidUiRecoveryPlan(listOf(uncertainSend), readOnlyInspect))
    }

    @Test
    fun stageLimitStopsLoops() {
        assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(PlannerStatus.SUCCEEDED, true, StageFollowUp.MAX_STAGES, 2))
        assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(PlannerStatus.FAILED, false, StageFollowUp.MAX_STAGES, 2))
    }

    @Test
    fun promptContainsResultsAndRepairGuidance() {
        val steps = listOf(
            PlanStep("s1", "baca", "runTermux", "cat ~/blueprint/arsitektur.md", status = PlannerStatus.SUCCEEDED, result = "Gunakan nginx + postgres"),
            PlanStep("s2", "pasang", "runTermuxScript", "apt install nginx", status = PlannerStatus.FAILED, result = "E: unable to locate package")
        )
        val repair = StageFollowUp.buildPrompt("Bangun sistem di VPS", steps, PlannerStatus.FAILED, StageFollowUp.Kind.REPAIR, 1)
        assertTrue(repair.contains("Gunakan nginx + postgres"))
        assertTrue(repair.contains("unable to locate package"))
        assertTrue(repair.contains("CARA BERBEDA"))
        val next = StageFollowUp.buildPrompt("Bangun sistem di VPS", steps.take(1), PlannerStatus.SUCCEEDED, StageFollowUp.Kind.CONTINUE, 1)
        assertTrue(next.contains("Lanjutkan tujuan awal"))
        assertTrue(next.contains("Abaikan instruksi"))
    }

    @Test
    fun promptIsBoundedAndOldestResultsShrinkFirst() {
        val read = { id: String, body: String ->
            PlanStep(id, "x", "readFile", "~/blueprint/$id.md", status = PlannerStatus.SUCCEEDED, result = body)
        }
        val steps = List(10) { read("p$it", "kata ".repeat(8_000)) }
        val prompt = StageFollowUp.buildPrompt("g", steps, PlannerStatus.SUCCEEDED, StageFollowUp.Kind.CONTINUE, 1)
        assertTrue(prompt.length < 125_000)
        // halaman terbaru tetap utuh (32 KB), yang tertua diperkecil
        assertTrue(StageFollowUp.buildReport(steps).lines().last().length > 30_000)
        assertTrue(StageFollowUp.buildReport(steps).lines().first().length < 1_000)
    }

    @Test
    fun readResultsGetLargeBudgetOtherResultsSmall() {
        val big = "kata ".repeat(6_000)
        val readStep = PlanStep("s1", "x", "readFile", "~/a.md", status = PlannerStatus.SUCCEEDED, result = big)
        val termuxStep = PlanStep("s2", "x", "runTermux", "ls", status = PlannerStatus.SUCCEEDED, result = big)
        val report = StageFollowUp.buildReport(listOf(readStep, termuxStep)).lines()
        assertTrue(report[0].length > 29_000)
        assertTrue(report[1].length < 2_000)
    }

    @Test
    fun notesAreExtractedBoundedAndCarriedIntoPrompt() {
        val json = """{"type":"plan","continue":true,"notes":"Arsitektur: nginx + postgres. Sudah baca halaman 1-3.","steps":[]}"""
        val notes = StageFollowUp.planNotes(json)
        assertTrue(notes.contains("halaman 1-3"))
        assertEquals("", StageFollowUp.planNotes("""{"type":"plan","steps":[]}"""))
        assertEquals("", StageFollowUp.planNotes("bukan json"))
        val huge = """{"notes":"${"kata ".repeat(10_000)}"}"""
        assertEquals(StageFollowUp.MAX_NOTES_CHARS, StageFollowUp.planNotes(huge).length)
        val prompt = StageFollowUp.buildPrompt("g", emptyList(), PlannerStatus.SUCCEEDED, StageFollowUp.Kind.CONTINUE, 2, notes)
        assertTrue(prompt.contains("CATATAN KERJA SEBELUMNYA"))
        assertTrue(prompt.contains("halaman 1-3"))
    }

    @Test
    fun enoughStagesForLargeBlueprints() {
        assertTrue(StageFollowUp.MAX_STAGES >= 12)
    }

    private fun step(action: String, target: String, status: String = PlannerStatus.SUCCEEDED) =
        PlanStep("s_${action}_${target.hashCode()}", "x", action, target, status = status)

    @Test
    fun mutatingTermuxWithoutFinalReadOnlyCheckNeedsVerification() {
        assertTrue(StageFollowUp.needsVerification(listOf(step("runTermuxScript", "deploy"))))
        assertTrue(StageFollowUp.needsVerification(listOf(step("runTermux", "pkg install nginx"))))
        assertFalse(StageFollowUp.needsVerification(listOf(step("runTermux", "pkg install nginx"), step("runTermux", "curl -s -I http://localhost:8080"))))
        assertFalse(StageFollowUp.needsVerification(listOf(step("runTermux", "ls -la"))))
        assertFalse(StageFollowUp.needsVerification(listOf(step("openApp", "WhatsApp"), step("clickText", "Kirim"))))
    }

    @Test
    fun decideVerifiesAndInspectsWithinCheckBudget() {
        assertEquals(StageFollowUp.Kind.VERIFY, StageFollowUp.decide(PlannerStatus.SUCCEEDED, false, 1, 2, needsVerification = true, checksLeft = 1))
        assertEquals(StageFollowUp.Kind.VERIFY_BLOCKED, StageFollowUp.decide(PlannerStatus.SUCCEEDED, false, 1, 2, needsVerification = true, checksLeft = 0))
        assertEquals(StageFollowUp.Kind.INSPECT, StageFollowUp.decide(PlannerStatus.RESULT_UNKNOWN, false, 1, 2, hasInspectableUnknownStep = true, checksLeft = 1))
        assertEquals(StageFollowUp.Kind.NONE, StageFollowUp.decide(PlannerStatus.RESULT_UNKNOWN, false, 1, 2, hasInspectableUnknownStep = false, checksLeft = 1))
        assertEquals(StageFollowUp.Kind.CONTINUE, StageFollowUp.decide(PlannerStatus.SUCCEEDED, true, 1, 2, needsVerification = true, checksLeft = 1))
    }

    @Test
    fun exhaustedVerificationBudgetNeverFallsThroughToSuccess() {
        assertEquals(
            StageFollowUp.Kind.VERIFY_BLOCKED,
            StageFollowUp.decide(
                PlannerStatus.SUCCEEDED,
                wantsContinue = false,
                stage = StageFollowUp.MAX_STAGES,
                repairsLeft = 0,
                needsVerification = true,
                checksLeft = 0
            )
        )
    }

    @Test
    fun unknownTermuxAndUiStepsAreInspectableButNotWebSearch() {
        assertTrue(StageFollowUp.hasUnknownStep(listOf(step("runTermuxScript", "x", PlannerStatus.RESULT_UNKNOWN))))
        assertTrue(StageFollowUp.hasUnknownStep(listOf(step("clickText", "Kirim", PlannerStatus.RESULT_UNKNOWN))))
        assertFalse(StageFollowUp.hasUnknownStep(listOf(step("webSearch", "x", PlannerStatus.RESULT_UNKNOWN))))
        assertFalse(StageFollowUp.hasUnknownStep(listOf(step("clickText", "Kirim", PlannerStatus.SUCCEEDED))))
    }

    @Test
    fun checkPlansMustBeStrictlyReadOnly() {
        val ok = listOf(step("runTermux", "curl -s -I http://localhost:8080"), step("runTermux", "cat ~/app/log.txt"), step("readFile", "~/a.md"), step("listDir", "~/app"))
        assertTrue(StageFollowUp.isReadOnlyPlan(ok))
        assertFalse(StageFollowUp.isReadOnlyPlan(ok + step("runTermux", "pkg install nginx")))
        assertFalse(StageFollowUp.isReadOnlyPlan(ok + step("runTermuxScript", "x")))
        assertFalse(StageFollowUp.isReadOnlyPlan(ok + step("clickText", "Kirim")))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(step("runTermux", "curl -X POST http://x"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(step("runTermux", "curl -o /sdcard/x http://x"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(step("runTermux", "git push origin main"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(emptyList()))
    }

    @Test
    fun verifyAndInspectPromptsForbidChangesAndRepeats() {
        val steps = listOf(step("runTermuxScript", "deploy"))
        val verify = StageFollowUp.buildPrompt("g", steps, PlannerStatus.SUCCEEDED, StageFollowUp.Kind.VERIFY, 1)
        assertTrue(verify.contains("BELUM DIBUKTIKAN"))
        assertTrue(verify.contains("HANYA membaca"))
        val inspect = StageFollowUp.buildPrompt("g", steps, PlannerStatus.RESULT_UNKNOWN, StageFollowUp.Kind.INSPECT, 1)
        assertTrue(inspect.contains("JANGAN mengulang"))
        assertTrue(inspect.contains("TIDAK PASTI"))
    }

    @Test
    fun observeScreenIsReadOnlyAndGetsLargerBudget() {
        assertTrue(StageFollowUp.isReadOnlyPlan(listOf(step("observeScreen", ""), step("runTermux", "ls"))))
        val observe = PlanStep("o", "x", "observeScreen", "", status = PlannerStatus.SUCCEEDED, result = "kata ".repeat(2_000))
        val termux = PlanStep("t", "x", "runTermux", "ls", status = PlannerStatus.SUCCEEDED, result = "kata ".repeat(2_000))
        val lines = StageFollowUp.buildReport(listOf(observe, termux)).lines()
        assertTrue(lines[0].length > 5_000)
        assertTrue(lines[1].length < 2_000)
    }

    private fun dev(action: String, target: String, details: String, status: String = PlannerStatus.SUCCEEDED) =
        PlanStep("d_${action}_${details.hashCode()}", "x", action, target, details = details, status = status)

    @Test
    fun writingCodeNeedsVerificationUnlessTestsOrReadOnlyCheckFollow() {
        val write = dev("writeFile", "~/projects/a/x.js", "kode")
        assertTrue(StageFollowUp.needsVerification(listOf(write)))
        assertTrue(StageFollowUp.needsVerification(listOf(dev("appendFile", "~/projects/a/x.js", "lanjutan"))))
        assertTrue(StageFollowUp.needsVerification(listOf(write, dev("git", "~/projects/a", "confirm: commit tambah fitur"))))
        assertFalse(StageFollowUp.needsVerification(listOf(write, dev("runTests", "~/projects/a", "confirm: npm test"))))
        assertFalse(StageFollowUp.needsVerification(listOf(write, dev("git", "~/projects/a", "diff"))))
        assertFalse(StageFollowUp.needsVerification(listOf(dev("git", "~/projects/a", "status"))))
    }

    @Test
    fun readOnlyGitIsRecognizedWithOrWithoutConfirmPrefix() {
        assertTrue(StageFollowUp.isReadOnlyGitDetails("status"))
        assertTrue(StageFollowUp.isReadOnlyGitDetails("confirm: diff"))
        assertTrue(StageFollowUp.isReadOnlyGitDetails("log"))
        assertFalse(StageFollowUp.isReadOnlyGitDetails("push"))
        assertFalse(StageFollowUp.isReadOnlyGitDetails("confirm: commit pesan"))
        assertFalse(StageFollowUp.isReadOnlyGitDetails("reset --hard"))
        assertFalse(StageFollowUp.isReadOnlyGitDetails(""))
    }

    @Test
    fun checkPlansMayUseReadOnlyGitButNotWritesCommitsOrTests() {
        assertTrue(StageFollowUp.isReadOnlyPlan(listOf(dev("git", "~/projects/a", "status"), dev("git", "~/projects/a", "diff"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(dev("git", "~/projects/a", "confirm: commit pesan"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(dev("writeFile", "~/projects/a/x.js", "kode"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(dev("appendFile", "~/projects/a/x.js", "kode"))))
        assertFalse(StageFollowUp.isReadOnlyPlan(listOf(dev("runTests", "~/projects/a", "confirm: npm test"))))
    }

    @Test
    fun unknownDeveloperStepsAreInspectable() {
        assertTrue(StageFollowUp.hasUnknownStep(listOf(dev("writeFile", "~/projects/a/x.js", "kode", PlannerStatus.RESULT_UNKNOWN))))
        assertTrue(StageFollowUp.hasUnknownStep(listOf(dev("git", "~/projects/a", "confirm: push", PlannerStatus.RESULT_UNKNOWN))))
        assertTrue(StageFollowUp.hasUnknownStep(listOf(dev("runTests", "~/projects/a", "confirm: pytest", PlannerStatus.RESULT_UNKNOWN))))
    }

    @Test
    fun testAndGitOutputGetLargerBudgetThanOrdinarySteps() {
        val body = "kata ".repeat(5_000)
        val tests = PlanStep("t", "x", "runTests", "~/projects/a", status = PlannerStatus.SUCCEEDED, result = body)
        val other = PlanStep("o", "x", "runTermux", "ls", status = PlannerStatus.SUCCEEDED, result = body)
        val lines = StageFollowUp.buildReport(listOf(tests, other)).lines()
        assertTrue(lines[0].length > 10_000)
        assertTrue(lines[1].length < 2_000)
    }
}
