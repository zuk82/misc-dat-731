package com.example.asu.chat

import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.BrainResponse
import com.example.asu.llm.BrainSource
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.MandateEvidence
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Regression guard for the second false-success path: a plain-text follow-up
 * conclusion must not close a chain whose requested outcome was never executed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class StageFollowUpConclusionGateTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "stage-conclusion-${System.nanoTime()}.db"
    private lateinit var database: AppDatabase
    private lateinit var orchestrator: AsuChatOrchestrator

    private val goal = "Kirim pesan test ke self dari wa"
    private val chainId = "chain-conclusion-test"
    private val taskId = "task-conclusion-test"

    private class RecordingListener : ChatOrchestratorListener {
        val aiMessages = mutableListOf<String>()
        val aiUpdates = mutableListOf<String>()
        val speechRequests = mutableListOf<String>()
        override fun onUserMessageAdded(text: String) {}
        override fun onAiMessageAdded(text: String) { aiMessages += text }
        override fun onAiMessageUpdated(text: String) { aiUpdates += text }
        override fun onSpeechRequested(text: String) { speechRequests += text }
        override fun onProcessingStateChanged(isProcessing: Boolean) {}
    }

    @Before
    fun setUp() {
        com.example.asu.policy.AttestationAuthority.resetForTest(context)
        context.getSharedPreferences("asu_stage_chains", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        StageChainStore.clearAllForTest()
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        orchestrator = AsuChatOrchestrator(database, UserPrefs(context))
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "Pesan test sudah terkirim ke diri sendiri.",
                isPlan = false
            )
        }
    }

    @After
    fun tearDown() {
        orchestrator.followUpBrainOverride = null
        database.close()
        context.deleteDatabase(databaseName)
        StageChainStore.clearAllForTest()
    }

    private fun step(
        action: String,
        target: String = "",
        description: String = "",
        status: String = PlannerStatus.PLANNED,
        result: String = "",
        verifyText: String = ""
    ) = PlanStep(
        stepId = "s_${action}_${target.hashCode()}_${description.hashCode()}",
        description = description,
        action = action,
        target = target,
        status = status,
        result = result,
        verifyText = verifyText
    )

    private fun evidencedSendStep(goalText: String = goal): PlanStep {
        val base = step(
            ToolRegistry.CLICK_TEXT,
            "Kirim",
            "Kirim pesan",
            verifyText = "Pesan terkirim"
        )
        val now = System.currentTimeMillis()
        val evidence = com.example.asu.planner.OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goalText,
            step = base,
            priorSteps = listOf(
                step(ToolRegistry.CLICK_TEXT, "Self", "Pilih chat"),
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan")
            ),
            preActionLines = listOf("[com.whatsapp] Self", "[com.whatsapp] test", "[com.whatsapp] Kirim"),
            postActionLines = listOf("[com.whatsapp] Self: test — Pesan terkirim"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = now - 1_000L,
            observedAt = now
        )!!
        return base.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Klik telah dikirim (${com.example.asu.planner.OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )
    }

    private fun seedTask(
        steps: List<PlanStep>,
        status: String = PlannerStatus.SUCCEEDED,
        goalText: String = goal
    ) {
        val now = System.currentTimeMillis()
        runBlocking {
            database.plannerDao().insertOrUpdateTask(
                PlannerEntity(
                    taskId = taskId,
                    userGoal = goalText,
                    status = status,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = steps.size,
                    checkpoint = "",
                    errorSummary = "",
                    createdAt = now,
                    updatedAt = now,
                    queuedAt = now
                )
            )
        }
    }

    private fun taskStatus(): String? = runBlocking { database.plannerDao().getTask(taskId)?.status }

    private fun persistedAiMessages(): List<String> = runBlocking {
        database.chatDao().getRecentMessages(100).filter { it.role == "ai" }.map { it.content }
    }

    private fun assertUnverifiedClaimAbsent(listener: RecordingListener, claim: String) {
        val chatOutput = listener.aiMessages + listener.aiUpdates
        assertFalse(
            "Unverified provider claim reached chat: $chatOutput",
            chatOutput.any { it.contains(claim) }
        )
        assertFalse(
            "Unverified provider claim reached speech: ${listener.speechRequests}",
            listener.speechRequests.any { it.contains(claim) }
        )
        assertFalse(
            "Unverified provider claim reached persisted history: ${persistedAiMessages()}",
            persistedAiMessages().any { it.contains(claim) }
        )
        assertTrue(
            "Application-owned uncertainty must remain visible: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") || it.contains("belum diverifikasi") }
        )
    }

    private fun seedChain(goalText: String = goal, wantsContinue: Boolean = true) {
        StageChainStore.save(
            context,
            ChainState(
                taskId = taskId,
                goal = goalText,
                wantsContinue = wantsContinue,
                stage = 1,
                repairsLeft = StageFollowUp.MAX_REPAIRS,
                checksLeft = StageFollowUp.MAX_CHECKS,
                notes = "",
                chainId = chainId,
                requestSequence = 1L
            )
        )
    }

    private fun runFollowUp(
        listener: RecordingListener,
        stage: Int = 1,
        wantsContinue: Boolean = true,
        checksLeft: Int = StageFollowUp.MAX_CHECKS,
        provenOutcomes: Set<String> = emptySet(),
        goalText: String = goal,
        priorDraftProven: Boolean = false,
        priorRecipientSelected: Boolean = false,
        priorEvidenceGoal: String = goalText
    ) = runBlocking {
        orchestrator.withCurrentConversationScope {
            val bindingSteps = database.plannerDao().getTask(taskId)?.parseSteps().orEmpty()
            if (stage > 1) {
                val row = database.plannerDao().getTask(taskId)!!
                check(com.example.asu.policy.AttestationAuthority.bindNewTask(context, row,
                    requireNotNull(UserPrefs(context).recoveryScope()).profileId, chainId))
                val persisted = ChainState(taskId, goalText, wantsContinue, stage, StageFollowUp.MAX_REPAIRS,
                    checksLeft, "", chainId = chainId, requestSequence = 1L, provenOutcomes = provenOutcomes,
                    draftProven = priorDraftProven, recipientSelected = priorRecipientSelected,
                    evidenceBinding = MandateEvidence.binding(priorEvidenceGoal, chainId, stage - 1, bindingSteps, context))
                database.plannerDao().insertOrUpdateTask(row.copy(stageChainState = StageChainStore.toJson(persisted).toString()))
            }
            orchestrator.runStageFollowUp(
                chainId = chainId,
                requestSequence = 1L,
                taskId = taskId,
                initialStatus = PlannerStatus.SUCCEEDED,
                goal = goalText,
                wantsContinue = wantsContinue,
                stage = stage,
                repairsLeft = StageFollowUp.MAX_REPAIRS,
                checksLeft = checksLeft,
                notes = "",
                context = context,
                listener = listener
            )
        }
    }

    @Test
    fun plainTextConclusionAfterPreparationIsRejectedAndKeepsCheckpoint() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp")
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener)

        assertTrue(
            "Kesimpulan setelah persiapan harus ditolak: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(
            "Status tidak boleh tetap SUCCEEDED",
            PlannerStatus.RESULT_UNKNOWN,
            taskStatus()
        )
        assertTrue(
            "Checkpoint harus dipertahankan agar tugas dapat dilanjutkan",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun clickedSendWithoutOutcomeEvidenceIsRejectedAndKeepsCheckpoint() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
                step(ToolRegistry.CLICK_TEXT, "Self", "Pilih chat diri sendiri"),
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test"),
                step(ToolRegistry.CLICK_TEXT, "Kirim", "Kirim pesan")
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener)

        assertTrue(
            "Klik Kirim tanpa bukti terkirim tidak boleh menutup tujuan: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan saat bukti hasil belum ada",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun evidencedSendStageIsAcceptedAndClearsCheckpoint() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.CLICK_TEXT, "Self", "Pilih chat diri sendiri", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test", status = PlannerStatus.SUCCEEDED),
                evidencedSendStep()
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener, wantsContinue = false)

        assertTrue(
            "Bukti terkirim yang relevan harus diterima: ${listener.aiMessages}",
            listener.aiMessages.none { it.contains("belum terbukti") }
        )
        assertTrue(
            "Verified completion must remain reportable: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("✅") }
        )
        assertTrue(
            "Verified completion must be persisted: ${persistedAiMessages()}",
            persistedAiMessages().any { it.contains("✅") }
        )
        assertEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(
            "Checkpoint boleh dibersihkan setelah bukti hasil terverifikasi",
            StageChainStore.all(context).none { it.chainId == chainId }
        )
    }

    @Test
    fun exhaustedVerificationBudgetCannotCloseTermuxMutationAsSuccess() {
        seedTask(
            listOf(
                step(
                    ToolRegistry.RUN_TERMUX_SCRIPT,
                    "deploy",
                    "Deploy aplikasi",
                    status = PlannerStatus.SUCCEEDED,
                    result = "deploy selesai"
                )
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener, wantsContinue = false, checksLeft = 0)

        assertTrue(
            "Verifikasi yang tidak tersedia tidak boleh dilewati: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("verifikasi") || it.contains("belum") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan saat verifikasi belum selesai",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun threeStageLedgerAcceptsFinalSendAfterEarlierPhotoWasProven() {
        val compoundGoal = "Ambil foto lalu kirim pesan test ke self dari wa"
        seedTask(
            listOf(
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test", status = PlannerStatus.SUCCEEDED),
                evidencedSendStep(compoundGoal)
            ),
            goalText = compoundGoal
        )
        seedChain(compoundGoal)
        val listener = RecordingListener()

        runFollowUp(
            listener,
            stage = 3,
            wantsContinue = false,
            provenOutcomes = setOf(com.example.asu.planner.GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE.name),
            goalText = compoundGoal
        )

        assertEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(
            "Ledger tiga tahap harus menutup tujuan yang seluruh hasilnya terbukti: ${listener.aiMessages}",
            listener.aiMessages.none { it.contains("belum terbukti") }
        )
        assertFalse(
            "Safe autonomous continuation must not demand extra confirmation: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("setuju") || it.contains("konfirmasi") }
        )
        assertTrue(
            StageChainStore.all(context).none { it.chainId == chainId }
        )
    }

    @Test
    fun threeStageLedgerRejectsFinalStageWhenEarlierPhotoIsStillUnproven() {
        val compoundGoal = "Ambil foto lalu kirim pesan test ke self dari wa"
        seedTask(
            listOf(
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test", status = PlannerStatus.SUCCEEDED),
                evidencedSendStep(compoundGoal)
            ),
            goalText = compoundGoal
        )
        seedChain(compoundGoal)
        val listener = RecordingListener()

        runFollowUp(listener, stage = 3, provenOutcomes = emptySet(), goalText = compoundGoal)

        assertTrue(
            "Hasil tahap awal yang belum terbukti tidak boleh hilang: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun transientProviderFailureCannotLeavePreparationStageSucceeded() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp")
            )
        )
        seedChain()
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.LOCAL,
                providerName = "test",
                content = "Otak Online tidak tersedia saat ini. Kemampuan lokal aSu tetap dapat menangani perintah perangkat langsung; tugas kompleks belum dijalankan.",
                isPlan = false
            )
        }

        runFollowUp(listener)

        assertTrue(
            "Provider tidak tersedia tidak boleh mempertahankan SUCCEEDED persiapan: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan saat provider tidak tersedia",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun transientProviderFailureCannotLeaveAnIncompleteNonOutcomeChainSucceeded() {
        val goalText = "Baca daftar berkas proyek"
        seedTask(
            listOf(
                step(
                    ToolRegistry.RUN_TERMUX,
                    "ls",
                    "Baca daftar berkas",
                    status = PlannerStatus.SUCCEEDED,
                    result = "daftar berkas"
                )
            ),
            goalText = goalText
        )
        seedChain(goalText)
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.LOCAL,
                providerName = "test",
                content = "Otak Online tidak tersedia saat ini. Tugas kompleks belum dijalankan.",
                isPlan = false
            )
        }

        runFollowUp(listener, goalText = goalText)

        assertTrue(
            "Chain yang masih ingin lanjut tidak boleh tetap SUCCEEDED: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun malformedFollowUpPlanCannotLeavePreparationStageSucceeded() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp")
            )
        )
        seedChain()
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "plan rusak",
                isPlan = true,
                planJson = "bukan json plan"
            )
        }

        runFollowUp(listener)

        assertTrue(
            "Rencana lanjutan tidak valid harus ditolak: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("tidak valid") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan agar tujuan dapat dilanjutkan",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun mutatingVerificationPlanCannotLeaveTermuxMutationSucceeded() {
        seedTask(
            listOf(
                step(
                    ToolRegistry.RUN_TERMUX_SCRIPT,
                    "deploy",
                    "Deploy aplikasi",
                    status = PlannerStatus.SUCCEEDED,
                    result = "deploy selesai"
                )
            )
        )
        seedChain()
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "verifikasi keliru",
                isPlan = true,
                planJson = """{"type":"plan","steps":[{"stepId":"s1","action":"runTermux","target":"rm -rf /sdcard/hasil","description":"Hapus hasil"}]}"""
            )
        }

        runFollowUp(listener, wantsContinue = false)

        assertTrue(
            "Rencana verifikasi non-read-only harus ditolak: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("mengubah keadaan") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan agar verifikasi dapat diulang",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun plainTextConclusionCannotCloseNonOutcomeUnfinishedChain() {
        val nonOutcomeGoal = "Baca daftar berkas proyek"
        seedTask(
            listOf(
                step(
                    ToolRegistry.RUN_TERMUX,
                    "ls -la",
                    "Baca daftar berkas",
                    status = PlannerStatus.SUCCEEDED,
                    result = "daftar berkas"
                )
            ),
            goalText = nonOutcomeGoal
        )
        seedChain(nonOutcomeGoal)
        val listener = RecordingListener()

        runFollowUp(listener, wantsContinue = true, goalText = nonOutcomeGoal)

        assertEquals(
            "Tahap persiapan non-outcome yang masih ingin lanjut tidak boleh tetap SUCCEEDED",
            PlannerStatus.RESULT_UNKNOWN,
            taskStatus()
        )
        assertFalse(
            "Tidak boleh ada klaim sukses: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("✅") }
        )
        assertTrue(
            "Checkpoint harus dipertahankan agar rantai dapat dilanjutkan",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun stageBudgetExhaustionCannotClosePreparationOnlyChainAsSuccess() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp"),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp")
            )
        )
        val listener = RecordingListener()
        seedChain()

        runFollowUp(listener, stage = StageFollowUp.MAX_STAGES, wantsContinue = true)

        assertTrue(
            "Batas tahap tidak boleh menutup tujuan yang belum terbukti: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Checkpoint harus dipertahankan saat batas tahap tercapai: chains=${StageChainStore.all(context)} " +
                "msgs=${listener.aiMessages}",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun preparationOnlyWhatsAppPlanIsNeverReportedAsGoalVerified() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp", status = PlannerStatus.SUCCEEDED)
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener)

        assertNotEquals(
            "Rencana buka+amati tidak boleh tetap SUCCEEDED untuk tujuan mengirim pesan: ${listener.aiMessages}",
            PlannerStatus.SUCCEEDED,
            taskStatus()
        )
        assertTrue(
            "Tujuan yang belum terbukti harus dilaporkan jujur: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertFalse(
            "Tidak boleh ada klaim sukses: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("✅") }
        )
        assertTrue(
            "Checkpoint harus dipertahankan agar pengiriman dapat dilanjutkan",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun simpleOpenAppGoalStillCompletesAfterVerifiedLaunch() {
        val simpleGoal = "Buka WhatsApp"
        seedTask(
            listOf(step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED)),
            goalText = simpleGoal
        )
        seedChain(simpleGoal, wantsContinue = false)
        val listener = RecordingListener()

        runFollowUp(listener, wantsContinue = false, goalText = simpleGoal)

        assertEquals(
            "Tugas sederhana yang buktinya cukup harus tetap selesai: ${listener.aiMessages}",
            PlannerStatus.SUCCEEDED,
            taskStatus()
        )
        assertFalse(
            "Tugas sederhana tidak boleh dipaksa menunggu verifikasi tujuan kompleks: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertTrue(
            "Checkpoint tugas sederhana yang selesai boleh dibersihkan",
            StageChainStore.all(context).none { it.chainId == chainId }
        )
    }

    @Test
    fun unverifiedWhatsAppClaimIsAbsentFromChatSpeechAndHistory() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp", status = PlannerStatus.SUCCEEDED)
            )
        )
        seedChain()
        val listener = RecordingListener()

        runFollowUp(listener)

        assertUnverifiedClaimAbsent(listener, "Pesan test sudah terkirim ke diri sendiri.")
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(StageChainStore.all(context).any { it.chainId == chainId })
    }

    @Test
    fun unverifiedClaimWithoutEmojiIsAbsentFromAllChannels() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp", status = PlannerStatus.SUCCEEDED)
            )
        )
        seedChain()
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "Pesan test sudah terkirim.",
                isPlan = false
            )
        }

        runFollowUp(listener)

        assertUnverifiedClaimAbsent(listener, "Pesan test sudah terkirim.")
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
    }

    @Test
    fun alternativeLanguageClaimIsAbsentFromAllChannels() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp", status = PlannerStatus.SUCCEEDED)
            )
        )
        seedChain()
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "The message has been delivered successfully.",
                isPlan = false
            )
        }

        runFollowUp(listener)

        assertUnverifiedClaimAbsent(listener, "The message has been delivered successfully.")
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
    }

    @Test
    fun unverifiedPhotoClaimIsAbsentFromAllChannels() {
        val photoGoal = "Ambil foto"
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "Kamera", "Buka kamera", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati kamera", status = PlannerStatus.SUCCEEDED)
            ),
            goalText = photoGoal
        )
        seedChain(photoGoal)
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "Foto berhasil disimpan.",
                isPlan = false
            )
        }

        runFollowUp(listener, goalText = photoGoal)

        assertUnverifiedClaimAbsent(listener, "Foto berhasil disimpan.")
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
    }

    @Test
    fun unverifiedMutationClaimWhileVerificationPendingIsAbsentFromAllChannels() {
        val deployGoal = "Deploy aplikasi"
        seedTask(
            listOf(
                step(
                    ToolRegistry.RUN_TERMUX_SCRIPT,
                    "deploy",
                    "Deploy aplikasi",
                    status = PlannerStatus.SUCCEEDED,
                    result = "deploy selesai"
                )
            ),
            goalText = deployGoal
        )
        seedChain(deployGoal)
        val listener = RecordingListener()
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.ONLINE,
                providerName = "test",
                content = "Deploy berhasil.",
                isPlan = false
            )
        }

        runFollowUp(listener, wantsContinue = false, goalText = deployGoal)

        assertUnverifiedClaimAbsent(listener, "Deploy berhasil.")
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(StageChainStore.all(context).any { it.chainId == chainId })
    }

    @Test
    fun providerUnavailableTextIsNotPublishedAsProviderClaim() {
        seedTask(
            listOf(
                step(ToolRegistry.OPEN_APP, "WhatsApp", "Buka WhatsApp", status = PlannerStatus.SUCCEEDED),
                step(ToolRegistry.OBSERVE_SCREEN, "", "Amati layar WhatsApp", status = PlannerStatus.SUCCEEDED)
            )
        )
        seedChain()
        val listener = RecordingListener()
        val providerText = "Otak Online tidak tersedia saat ini. Tugas kompleks belum dijalankan."
        orchestrator.followUpBrainOverride = {
            BrainResponse(
                source = BrainSource.LOCAL,
                providerName = "test",
                content = providerText,
                isPlan = false
            )
        }

        runFollowUp(listener)

        assertUnverifiedClaimAbsent(listener, providerText)
        assertNotEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(StageChainStore.all(context).any { it.chainId == chainId })
    }


    @Test
    fun threeStageRejectsEvidenceFingerprintedToADifferentGoal() {
        val compoundGoal = "Ambil foto lalu kirim pesan test ke self dari wa"
        seedTask(
            listOf(
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test", status = PlannerStatus.SUCCEEDED),
                evidencedSendStep(goal)
            ),
            goalText = compoundGoal
        )
        seedChain(compoundGoal)
        val listener = RecordingListener()

        runFollowUp(
            listener,
            stage = 3,
            wantsContinue = false,
            provenOutcomes = setOf(com.example.asu.planner.GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE.name),
            goalText = compoundGoal
        )

        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(listener.aiMessages.any { it.contains("belum terbukti") })
    }

    @Test
    fun threeStageRejectsFinalSendWithoutAnyValidDraft() {
        val compoundGoal = "Ambil foto lalu kirim pesan test ke self dari wa"
        seedTask(listOf(evidencedSendStep(compoundGoal)), goalText = compoundGoal)
        seedChain(compoundGoal)
        val listener = RecordingListener()

        runFollowUp(
            listener,
            stage = 3,
            wantsContinue = false,
            provenOutcomes = setOf(com.example.asu.planner.GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE.name),
            goalText = compoundGoal
        )

        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(listener.aiMessages.any { it.contains("belum terbukti") })
    }

    @Test
    fun changedRecipientOrPayloadCannotReuseEarlierStageEvidence() {
        val changedGoal = "Kirim pesan lain ke Budi dari wa"
        seedTask(
            listOf(
                step(ToolRegistry.TYPE_TEXT, "test", "Ketik pesan test", status = PlannerStatus.SUCCEEDED),
                evidencedSendStep(goal)
            ),
            goalText = changedGoal
        )
        seedChain(goal)
        val listener = RecordingListener()

        runFollowUp(
            listener,
            stage = 3,
            wantsContinue = false,
            goalText = changedGoal,
            priorEvidenceGoal = goal,
            priorDraftProven = true,
            priorRecipientSelected = true
        )

        assertEquals(PlannerStatus.RESULT_UNKNOWN, taskStatus())
        assertTrue(
            "Bukti dari mandat lama tidak boleh menutup mandat baru: ${listener.aiMessages}",
            listener.aiMessages.any { it.contains("belum terbukti") }
        )
        assertTrue(
            "Checkpoint harus dipertahankan untuk mandat baru",
            StageChainStore.all(context).any { it.chainId == chainId }
        )
    }

    @Test
    fun threeStageAcceptsDraftCarriedFromEarlierStage() {
        val compoundGoal = "Ambil foto lalu kirim pesan test ke self dari wa"
        seedTask(listOf(evidencedSendStep(compoundGoal)), goalText = compoundGoal)
        seedChain(compoundGoal)
        val listener = RecordingListener()

        runFollowUp(
            listener,
            stage = 3,
            wantsContinue = false,
            provenOutcomes = setOf(com.example.asu.planner.GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE.name),
            goalText = compoundGoal,
            priorDraftProven = true
        )

        assertEquals(PlannerStatus.SUCCEEDED, taskStatus())
        assertTrue(listener.aiMessages.none { it.contains("belum terbukti") })
    }
}
