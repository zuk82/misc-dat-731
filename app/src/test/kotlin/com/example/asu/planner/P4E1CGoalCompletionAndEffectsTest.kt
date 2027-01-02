package com.example.asu.planner

import com.example.asu.executor.ShellCommandPolicy
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestIntentType
import com.example.asu.llm.RequestedAction
import com.example.asu.llm.RequestedEffect
import com.example.asu.llm.SemanticConstraintPolicy
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.llm.SemanticProposalValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P4E1CGoalCompletionAndEffectsTest {
    private val taskId = "p4e1c-task"
    private val actionAt = 10_000L
    private val observedAt = 11_000L

    private fun step(
        id: String,
        description: String,
        action: String,
        target: String,
        details: String = "",
        verifyText: String = ""
    ) = PlanStep(id, description, action, target, details, verifyText = verifyText)

    private fun sendStep() = step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim", verifyText = "Pesan terkirim")

    private fun validSendSteps() = listOf(
        step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
        step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
        step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
        sendStep()
    )

    private fun assessSend(
        goal: String,
        typed: String = "Halo",
        post: List<String> = listOf("[com.whatsapp] Dito: Halo — Pesan terkirim")
    ): OutcomeEvidence = OutcomeEvidencePolicy.assess(
        taskId = taskId,
        goal = goal,
        step = sendStep(),
        priorSteps = listOf(
            step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, typed)
        ),
        preActionLines = listOf("[com.whatsapp] Dito"),
        postActionLines = post,
        actionStartedAt = actionAt,
        observedAt = observedAt
    )!!

    @Test
    fun sendGoalWithTextKeywordStillRequiresMessageOutcome() {
        val goal = "Send Ana the text “Halo”"
        val parsed = SemanticMessageParser.parse(goal)
        assertEquals("Halo", parsed.payload)
        assertEquals("Ana", parsed.recipient)
        assertTrue(GoalCoveragePolicy.requiredOutcomes(goal).contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
        val missing = GoalCoveragePolicy.missingOutcomes(
            goal,
            listOf(
                step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
                step("observe", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "")
            )
        )
        assertTrue(missing.contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
    }

    @Test
    fun quotedSendGoalPreservesPayloadAndRecipient() {
        val goal = "Kirim ke Dito pesan “Buka peta dan cari rumahku”."
        val parsed = SemanticMessageParser.parse(goal)
        assertEquals("Buka peta dan cari rumahku", parsed.payload)
        assertEquals("Dito", parsed.recipient)
        assertTrue(GoalCoveragePolicy.requiredOutcomes(goal).contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
    }

    @Test
    fun finalSendPlanWithoutMessageDraftIsIncomplete() {
        val goal = "Kirim pesan test ke self dari wa"
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat self", ToolRegistry.CLICK_TEXT, "self"),
            sendStep()
        )
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, steps).contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND))
    }

    @Test
    fun completeSendPlanPassesCoverageAndMandateChecks() {
        val goal = "Kirim ke Dito 'Halo'"
        val intent = RequestIntentClassifier.classify(goal)
        val steps = validSendSteps()
        assertTrue(GoalCoveragePolicy.missingOutcomes(goal, steps).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isEmpty())
    }

    @Test
    fun changedTypedPayloadIsRejectedBeforeDispatch() {
        val intent = RequestIntentClassifier.classify("Kirim ke Dito 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Besok"),
            sendStep()
        )
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isNotEmpty())
    }

    @Test
    fun changedRecipientIsRejectedBeforeDispatch() {
        val intent = RequestIntentClassifier.classify("Kirim ke Dito 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Budi", ToolRegistry.CLICK_TEXT, "Budi"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
            sendStep()
        )
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isNotEmpty())
    }

    @Test
    fun compoundRecipientMustNotBeTruncatedToTheFirstToken() {
        val intent = RequestIntentClassifier.classify("Kirim ke Budi Santoso 'Halo'")
        val full = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Budi Santoso", ToolRegistry.CLICK_TEXT, "Budi Santoso"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Halo"),
            sendStep()
        )
        val truncated = full.toMutableList().also { it[1] = step("contact", "Pilih chat Budi", ToolRegistry.CLICK_TEXT, "Budi") }
        assertTrue(IntentConstraintPolicy.violations(intent, full).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(intent, truncated).isNotEmpty())
    }

    @Test
    fun changedApplicationIsRejectedBeforeDispatch() {
        val intent = RequestIntentClassifier.classify("Kirim pesan test ke self dari wa")
        val steps = listOf(
            step("open", "Buka Notes", ToolRegistry.OPEN_APP, "Notes"),
            step("contact", "Pilih chat self", ToolRegistry.CLICK_TEXT, "self"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test"),
            sendStep()
        )
        assertTrue(IntentConstraintPolicy.violations(intent, steps).isNotEmpty())
    }

    @Test
    fun preparationStageCanContinueWithoutFinalMessageDraft() {
        val intent = RequestIntentClassifier.classify("Kirim ke Dito 'Halo'")
        val steps = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("observe", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "")
        )
        assertTrue(IntentConstraintPolicy.violations(intent, steps, finalPlan = false).isEmpty())
    }

    @Test
    fun organizeGoalRequiresACommitOutcome() {
        val goal = "Tolong rapikan daftar belanja saya"
        assertTrue(GoalCoveragePolicy.requiredOutcomes(goal).contains(GoalCoveragePolicy.RequiredOutcome.COMMIT))
        val missing = GoalCoveragePolicy.missingOutcomes(
            goal,
            listOf(
                step("open", "Buka Notes", ToolRegistry.OPEN_APP, "Notes"),
                step("observe", "Amati daftar", ToolRegistry.OBSERVE_SCREEN, "")
            )
        )
        assertTrue(missing.contains(GoalCoveragePolicy.RequiredOutcome.COMMIT))
        assertTrue(GoalCoveragePolicy.isFinalPlanIncomplete(goal, emptyList(), wantsContinue = false))
    }

    @Test
    fun simpleOpenGoalDoesNotRequireComplexVerification() {
        val goal = "Buka WhatsApp"
        assertTrue(GoalCoveragePolicy.requiredOutcomes(goal).isEmpty())
        assertTrue(GoalCoveragePolicy.missingOutcomes(
            goal,
            listOf(step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"))
        ).isEmpty())
        assertFalse(GoalCoveragePolicy.isFinalPlanIncomplete(goal, emptyList(), wantsContinue = false))
    }

    @Test
    fun evidenceForDifferentTypedPayloadIsRejected() {
        val evidence = assessSend("Kirim ke Dito 'Halo'", typed = "Besok")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason.contains("berbeda dari mandat"))
    }

    @Test
    fun evidenceForCorrectPayloadIsAccepted() {
        val evidence = assessSend("Kirim ke Dito 'Halo'")
        assertTrue(evidence.reason, evidence.valid)
        val completed = sendStep().copy(
            status = PlannerStatus.SUCCEEDED,
            result = "aksi selesai (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertTrue(OutcomeEvidencePolicy.hasVerifiedEvidence("Kirim ke Dito 'Halo'", completed, taskId, observedAt + 1_000L))
    }

    @Test
    fun messageEvidenceWithoutADraftStepCannotProveTheGoal() {
        val goal = "Kirim ke Dito 'Halo'"
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = sendStep(),
            priorSteps = listOf(step("contact", "Pilih chat Dito", ToolRegistry.CLICK_TEXT, "Dito")),
            preActionLines = listOf("[com.whatsapp] Dito"),
            postActionLines = listOf("[com.whatsapp] Dito: Halo — Pesan terkirim"),
            actionStartedAt = actionAt,
            observedAt = observedAt
        )!!
        assertTrue(evidence.valid)
        val completed = sendStep().copy(
            status = PlannerStatus.SUCCEEDED,
            result = "aksi selesai (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertTrue(GoalCoveragePolicy.provenOutcomes(goal, listOf(completed), taskId).isEmpty())
    }

    @Test
    fun legacyEvidenceWithoutGoalFingerprintCannotCloseTheGoal() {
        val evidence = assessSend("Kirim ke Dito 'Halo'")
        val legacy = evidence.copy(version = 1).toJson().toString()
        val completed = sendStep().copy(
            status = PlannerStatus.SUCCEEDED,
            result = "aksi selesai (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = legacy
        )
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence("Kirim ke Dito 'Halo'", completed, taskId, observedAt + 1_000L))
    }

    @Test
    fun evidenceCannotCloseAChangedPayloadOrRecipient() {
        val evidence = assessSend("Kirim ke Dito 'Halo'")
        val completed = sendStep().copy(
            status = PlannerStatus.SUCCEEDED,
            result = "aksi selesai (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence("Kirim ke Dito 'Besok'", completed, taskId, observedAt + 1_000L))
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence("Kirim ke Ana 'Halo'", completed, taskId, observedAt + 1_000L))
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence("Kirim ke Dito 'Halo' dari telegram", completed, taskId, observedAt + 1_000L))
    }

    @Test
    fun semanticProposalRejectsChangedPayloadBeforePlanAdmission() {
        val prompt = "Kirim ke Dito 'Halo'"
        val json = """
            {"type":"plan","steps":[
              {"stepId":"open","description":"Buka WhatsApp","action":"openApp","target":"WhatsApp"},
              {"stepId":"contact","description":"Pilih chat Dito","action":"clickText","target":"Dito"},
              {"stepId":"body","description":"Ketik pesan","action":"typeText","target":"Besok"},
              {"stepId":"send","description":"Kirim pesan","action":"clickText","target":"Kirim"}
            ]}
        """.trimIndent()
        assertFalse(SemanticProposalValidator.validate(prompt, json).accepted)
    }

    @Test
    fun readOnlyMandateRejectsWholeCommandWithLateMutation() {
        val prompt = "Tampilkan isi file tanpa mengubahnya."
        val accepted = """
            {"type":"plan","steps":[{"stepId":"read","description":"Baca file","action":"runTermux","target":"cat file.txt"}]}
        """.trimIndent()
        val rejected = """
            {"type":"plan","steps":[{"stepId":"read","description":"Baca file","action":"runTermux","target":"cat file.txt; rm file.txt"}]}
        """.trimIndent()
        assertTrue(SemanticProposalValidator.validate(prompt, accepted).accepted)
        assertFalse(SemanticProposalValidator.validate(prompt, rejected).accepted)
    }

    @Test
    fun readOnlyMandateRejectsConsequentialControlsButKeepsNavigationAndSearch() {
        val prompt = "Tampilkan isi file tanpa mengubahnya."
        val blocked = listOf("Kirim sekarang", "Simpan perubahan", "Bayar", "Delete permanently", "Kontrol tanpa label")
        blocked.forEach { label ->
            val json = """
                {"type":"plan","steps":[{"stepId":"tap","description":"Ketuk kontrol","action":"clickText","target":"$label"}]}
            """.trimIndent()
            assertFalse("label=$label", SemanticProposalValidator.validate(prompt, json).accepted)
        }
        val allowed = listOf("Cari", "Kembali")
        allowed.forEach { label ->
            val json = """
                {"type":"plan","steps":[{"stepId":"tap","description":"Navigasi","action":"clickText","target":"$label"}]}
            """.trimIndent()
            assertTrue("label=$label", SemanticProposalValidator.validate(prompt, json).accepted)
        }
        val gitRead = """
            {"type":"plan","steps":[{"stepId":"git","description":"Status repo","action":"git","target":"","details":"status"}]}
        """.trimIndent()
        val gitWrite = """
            {"type":"plan","steps":[{"stepId":"git","description":"Push repo","action":"git","target":"","details":"push"}]}
        """.trimIndent()
        assertTrue(SemanticProposalValidator.validate(prompt, gitRead).accepted)
        assertFalse(SemanticProposalValidator.validate(prompt, gitWrite).accepted)
    }

    @Test
    fun shellClassifierEvaluatesEverySegmentAndRedirection() {
        assertTrue(ShellCommandPolicy.analyze("cat file.txt").effect == ShellCommandPolicy.Effect.READ_ONLY)
        assertTrue(ShellCommandPolicy.analyze("git -C repo status").effect == ShellCommandPolicy.Effect.READ_ONLY)
        assertTrue(ShellCommandPolicy.analyze("find . -name '*.kt'").effect == ShellCommandPolicy.Effect.READ_ONLY)
        assertTrue(ShellCommandPolicy.analyze("cat file.txt; rm file.txt").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("cat file.txt | tee out.txt").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("git status; git push").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("echo hi > out.txt").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("find . -delete").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("sed -i s/a/b/ file.txt").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("python -c 'print(1)'").effect == ShellCommandPolicy.Effect.MUTATING)
        assertTrue(ShellCommandPolicy.analyze("cat \"$(rm -rf x)\"").effect == ShellCommandPolicy.Effect.UNKNOWN)
        assertTrue(ShellCommandPolicy.analyze("cat safe.txt\nrm safe.txt").effect == ShellCommandPolicy.Effect.MUTATING)
    }

    @Test
    fun controlLabelsUseEffectSemanticsNotVocabularyOnly() {
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.CLICK_TEXT, "Kirim sekarang", "").contains(RequestedEffect.SEND))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.CLICK_TEXT, "Delete permanently", "").contains(RequestedEffect.DELETE))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.CLICK_TEXT, "Bayar", "").contains(RequestedEffect.PAYMENT))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.CLICK_TEXT, "Cari", "").contains(RequestedEffect.SEARCH))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.CLICK_TEXT, "Kontrol tanpa label", "").contains(RequestedEffect.OTHER))
        assertTrue(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.CLICK_TEXT, "Kembali"))
        assertTrue(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.CLICK_TEXT, "Cari"))
        assertFalse(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.CLICK_TEXT, "Kirim"))
        assertFalse(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.CLICK_TEXT, "Bayar"))
        assertFalse(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.CLICK_TEXT, "Kontrol tanpa label"))
        assertFalse(SemanticConstraintPolicy.isReadOnlyAction(ToolRegistry.TAP_AT, "cameraShutter"))
    }

    @Test
    fun k4MixedNegationKeepsSearchAllowedAndBlocksOnlySend() {
        val negative = RequestIntentClassifier.classify("Jangan kirim pesan itu")
        assertTrue(negative.negativeEffects.contains(RequestedEffect.SEND))
        assertEquals(RequestIntentType.NEGATIVE_INSTRUCTION, negative.type)

        val mixed = RequestIntentClassifier.classify("Jangan kirim tetapi cari Budi")
        assertTrue(mixed.negativeEffects.contains(RequestedEffect.SEND))
        assertFalse(mixed.negativeEffects.contains(RequestedEffect.SEARCH))
        assertTrue(mixed.permittedEffects.contains(RequestedEffect.SEARCH))
        val search = listOf(step("search", "Cari Budi", ToolRegistry.CLICK_TEXT, "Cari"))
        val send = listOf(step("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim"))
        assertTrue(IntentConstraintPolicy.violations(mixed, search).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(mixed, send).isNotEmpty())

        val reversed = RequestIntentClassifier.classify("Cari Budi tetapi jangan kirim")
        assertTrue(reversed.permittedEffects.contains(RequestedEffect.SEARCH))
        assertTrue(IntentConstraintPolicy.violations(reversed, search).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(reversed, send).isNotEmpty())

        val sequenced = RequestIntentClassifier.classify("Jangan kirim lalu cari Budi")
        assertTrue(sequenced.permittedEffects.contains(RequestedEffect.SEARCH))
        assertTrue(IntentConstraintPolicy.violations(sequenced, search).isEmpty())
        assertTrue(IntentConstraintPolicy.violations(sequenced, send).isNotEmpty())

        val reminder = RequestIntentClassifier.classify("Jangan lupa kirim pesan ke Budi")
        assertFalse(reminder.negativeEffects.contains(RequestedEffect.SEND))
        assertEquals(RequestIntentType.ACTION_REQUEST, reminder.type)

        val quoted = RequestIntentClassifier.classify("Kirim pesan 'jangan kirim' ke Budi")
        assertFalse(quoted.negativeEffects.contains(RequestedEffect.SEND))
        assertTrue(quoted.permittedEffects.contains(RequestedEffect.SEND))

        val draft = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
        assertTrue(draft.negativeEffects.contains(RequestedEffect.SEND))
        assertTrue(draft.permittedEffects.contains(RequestedEffect.PREPARE_DRAFT))
        assertTrue(draft.readOnly)
    }

    @Test
    fun k5OrganizeNotesRemainsActionableButRequiresOutcome() {
        val organize = RequestIntentClassifier.classify("Tolong rapikan daftar belanja saya")
        assertEquals(RequestIntentType.ACTION_REQUEST, organize.type)
        assertEquals(RequestedAction.OTHER, organize.requestedAction)
        assertFalse(organize.blocksConsequentialAction)
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Tolong rapikan daftar belanja saya")
            .contains(GoalCoveragePolicy.RequiredOutcome.COMMIT))
    }

    @Test
    fun k5StateQueryAndConditionalRemainNonExecutable() {
        val state = RequestIntentClassifier.classify("Musik masih berjalan?")
        assertEquals(RequestIntentType.STATE_QUERY, state.type)
        assertFalse(state.requiresExecutablePlan)

        val conditional = RequestIntentClassifier.classify("Kalau musik sedang diputar, jeda")
        assertEquals(RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL, conditional.type)
        assertFalse(conditional.requiresExecutablePlan)
    }

    @Test
    fun k5DraftRequestDoesNotAuthorizeSend() {
        val draft = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
        assertEquals(RequestedAction.SHOW_DRAFT, draft.requestedAction)
        assertTrue(draft.negativeEffects.contains(RequestedEffect.SEND))
        assertTrue(draft.readOnly)
    }
    @Test
    fun recipientStopsBeforeTransportAndPreservesCompoundNames() {
        val transports = listOf("lewat WhatsApp", "via WA", "di WhatsApp", "pakai WhatsApp", "dengan WhatsApp")
        transports.forEach { transport ->
            val parsed = SemanticMessageParser.parse("Kirim pesan test ke Budi $transport")
            assertEquals("Budi", parsed.recipient)
            assertEquals("test", parsed.payload)
        }
        val compound = SemanticMessageParser.parse("Kirim pesan test ke Budi Santoso")
        assertEquals("Budi Santoso", compound.recipient)
        val quotedTransport = SemanticMessageParser.parse("Kirim pesan “Budi lewat WhatsApp” ke Ana")
        assertEquals("Ana", quotedTransport.recipient)
        assertEquals("Budi lewat WhatsApp", quotedTransport.payload)
    }

    @Test
    fun quotedPayloadWithEmojiAndApostropheIsPreservedExactly() {
        val goal = "Kirim ke Dito pesan “Halo 👋 Don't open the door”."
        val parsed = SemanticMessageParser.parse(goal)
        assertEquals("Halo 👋 Don't open the door", parsed.payload)
        assertEquals("Dito", parsed.recipient)
        val intent = RequestIntentClassifier.classify(goal)
        assertEquals("Halo 👋 Don't open the door", intent.parameters["payload"])
    }

    @Test
    fun missingMessageBodyAllowsSafePreparationButNeverSending() {
        val goal = "Buka WhatsApp lalu kirim pesan ke Budi"
        val prep = """
            {"type":"plan","goal":"$goal","steps":[
              {"stepId":"open","action":"openApp","target":"WhatsApp","description":"Buka WhatsApp"},
              {"stepId":"contact","action":"clickText","target":"Budi","description":"Pilih chat Budi"}
            ]}
        """.trimIndent()
        val prepValidation = SemanticProposalValidator.validate(goal, prep)
        assertTrue(prepValidation.message, prepValidation.accepted)

        val invented = """
            {"type":"plan","goal":"$goal","steps":[
              {"stepId":"open","action":"openApp","target":"WhatsApp","description":"Buka WhatsApp"},
              {"stepId":"body","action":"typeText","target":"Halo","description":"Ketik pesan"}
            ]}
        """.trimIndent()
        assertFalse(SemanticProposalValidator.validate(goal, invented).accepted)

        val send = """
            {"type":"plan","goal":"$goal","steps":[
              {"stepId":"send","action":"clickText","target":"Kirim","description":"Kirim pesan"}
            ]}
        """.trimIndent()
        assertFalse(SemanticProposalValidator.validate(goal, send).accepted)
        assertTrue(GoalCoveragePolicy.isFinalPlanIncomplete(goal, listOf(sendStep()), wantsContinue = false))
    }

    @Test
    fun recipientAndApplicationIdentityAreExactAcrossStages() {
        val intent = RequestIntentClassifier.classify("Kirim pesan test ke Budi dari wa")
        val wrongSurname = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Budi Santoso", ToolRegistry.CLICK_TEXT, "Budi Santoso"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test"),
            sendStep()
        )
        assertTrue(IntentConstraintPolicy.violations(intent, wrongSurname).isNotEmpty())

        val full = listOf(
            step("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            step("contact", "Pilih chat Budi", ToolRegistry.CLICK_TEXT, "Budi"),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test"),
            sendStep()
        )
        assertTrue(IntentConstraintPolicy.violations(intent, full).isEmpty())

        val wrongApp = full.toMutableList().also {
            it[0] = step("open", "Buka Notes", ToolRegistry.OPEN_APP, "Notes")
        }
        assertTrue(IntentConstraintPolicy.violations(intent, wrongApp).isNotEmpty())

        val finalSendOnly = listOf(sendStep())
        assertTrue(IntentConstraintPolicy.violations(intent, finalSendOnly).isNotEmpty())
        assertTrue(
            IntentConstraintPolicy.violations(
                intent,
                finalSendOnly,
                priorDraftAvailable = true,
                priorRecipientAvailable = true
            ).isEmpty()
        )
    }

    @Test
    fun draftMustPrecedeSendWithinTheSameStage() {
        val goal = "Kirim pesan test ke self dari wa"
        val reversed = listOf(
            sendStep(),
            step("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test")
        )
        assertFalse(GoalCoveragePolicy.hasMessageDraftStep(goal, reversed))
        assertTrue(
            GoalCoveragePolicy.missingOutcomes(goal, reversed)
                .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
        assertFalse(
            GoalCoveragePolicy.provenOutcomes(goal, reversed.map { it.copy(status = PlannerStatus.SUCCEEDED) })
                .contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND)
        )
    }

}
