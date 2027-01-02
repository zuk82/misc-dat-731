package com.example.asu.planner

import com.example.asu.chat.AsuChatOrchestrator
import com.example.asu.chat.ChainState
import com.example.asu.chat.StageFollowUp
import com.example.asu.chat.NoopChatListener
import com.example.asu.chat.StageChainStore
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.SemanticConstraintPolicy
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.llm.RequestedEffect
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class P4E1EFocusedRegressionTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "p4e1e-focused-${System.nanoTime()}.db"
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        context.getSharedPreferences("asu_stage_chains", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        StageChainStore.clearAllForTest()
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(databaseName)
        StageChainStore.clearAllForTest()
    }

    private fun step(action: String, target: String, description: String = "") =
        PlanStep(stepId = "s-${action.hashCode()}-${target.hashCode()}", description = description, action = action, target = target)

    private fun row(
        id: String,
        status: String = PlannerStatus.READY,
        updatedAt: Long = 111L,
        steps: List<PlanStep> = listOf(step(ToolRegistry.OPEN_APP, "WhatsApp")),
        stageChainState: String = ""
    ) = PlannerEntity(
        taskId = id,
        userGoal = "Buka WhatsApp",
        status = status,
        stepsJson = PlannerEntity.serializeSteps(steps),
        currentStepIndex = 0,
        checkpoint = "checkpoint-lama",
        errorSummary = "error-lama",
        createdAt = 42L,
        updatedAt = updatedAt,
        priority = 5,
        queuedAt = 43L,
        stageChainState = stageChainState
    )

    @Test
    fun messageObjectIsNotMistakenForARecipient() {
        assertTrue(SemanticMessageParser.parse("Buka WhatsApp lalu kirim pesan").recipient.isBlank())
        assertEquals("self", SemanticMessageParser.parse("Kirim pesan test ke self dari wa").recipient)
        assertEquals("Budi", SemanticMessageParser.parse("Kirim Budi pesan halo").recipient)
        assertEquals("halo", SemanticMessageParser.parse("Kirim Budi pesan halo").payload)
    }

    @Test
    fun readOnlyMandateRejectsUnidentifiedTypingButAllowsExplicitSearch() {
        val intent = RequestIntentClassifier.classify("Cari lagu bunga")
        assertNull(
            IntentConstraintPolicy.violation(
                intent, ToolRegistry.TYPE_TEXT, "bunga", "kolom pencarian", "Cari lagu"
            )
        )
        assertNotNull(
            IntentConstraintPolicy.violation(
                intent, ToolRegistry.TYPE_TEXT, "halo", "isi pesan", "Ketik pesan"
            )
        )
    }

    @Test
    fun approvalDetailsCarryRecipientAndApplication() {
        val recipientDetails = GoalCoveragePolicy.approvalDetailsFor(
            "Kirim pesan test ke self dari wa", ToolRegistry.CLICK_TEXT, "Kirim", ""
        )
        assertTrue(recipientDetails.contains("Penerima: self"))
        val appDetails = GoalCoveragePolicy.approvalDetailsFor(
            "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", ""
        )
        assertTrue(appDetails.contains("Aplikasi: WhatsApp"))
    }

    @Test
    fun effectMappingDistinguishesOpenUriTestsCommitAndPush() {
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.OPEN_URI, "https://example.com", "")
            .contains(RequestedEffect.OTHER))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.RUN_TESTS, "~/projects/a", "confirm: pytest")
            .contains(RequestedEffect.OTHER))
        assertFalse(SemanticConstraintPolicy.planEffects(ToolRegistry.GIT, "~/projects/a", "confirm: commit test")
            .contains(RequestedEffect.PUBLISH))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.GIT, "~/projects/a", "confirm: push")
            .contains(RequestedEffect.PUBLISH))
        assertTrue(SemanticConstraintPolicy.planEffects(ToolRegistry.WRITE_FILE, "~/projects/a/x.txt", "x")
            .containsAll(setOf(RequestedEffect.WRITE, RequestedEffect.MODIFY)))
    }

    @Test
    fun evidenceBindingChangesWhenRecipientPayloadApplicationOrChainChanges() {
        val steps = listOf(step(ToolRegistry.OPEN_APP, "WhatsApp"))
        val base = MandateEvidence.binding("Kirim pesan test ke self dari wa", "chain-a", 1, steps)
        val same = MandateEvidence.binding("Kirim pesan test ke self dari wa", "chain-a", 2, steps)
        val otherRecipient = MandateEvidence.binding("Kirim pesan test ke Budi dari wa", "chain-a", 1, steps)
        val otherPayload = MandateEvidence.binding("Kirim pesan lain ke self dari wa", "chain-a", 1, steps)
        val otherApp = MandateEvidence.binding(
            "Kirim pesan test ke self dari wa", "chain-a", 1,
            listOf(step(ToolRegistry.OPEN_APP, "Telegram"))
        )
        val otherChain = MandateEvidence.binding("Kirim pesan test ke self dari wa", "chain-b", 1, steps)
        assertTrue(MandateEvidence.matches(base, same))
        assertFalse(MandateEvidence.matches(base, otherRecipient))
        assertFalse(MandateEvidence.matches(base, otherPayload))
        assertFalse(MandateEvidence.matches(base, otherApp))
        assertFalse(MandateEvidence.matches(base, otherChain))
        assertNotEquals(base?.mandateHash, otherPayload?.mandateHash)
    }

    @Test
    fun chainStatePersistsAndReloadsEvidenceBinding() {
        val binding = MandateEvidence.binding("Kirim pesan test ke self dari wa", "chain-a", 1, emptyList())!!
        val state = ChainState(
            taskId = "task-a", goal = "Kirim pesan test ke self dari wa", wantsContinue = true,
            stage = 1, repairsLeft = 1, checksLeft = 2, notes = "", chainId = "chain-a",
            evidenceBinding = binding
        )
        val restored = StageChainStore.fromJson(StageChainStore.toJson(state))
        assertTrue(MandateEvidence.matches(binding, restored.evidenceBinding))
    }

    @Test
    fun queueClaimRejectsRevisionCommittedAfterTheQueueSnapshot() = runBlocking {
        val dao = database.plannerDao()
        dao.insertOrUpdateTask(row("queue-race", steps = listOf(step(ToolRegistry.OPEN_APP, "WhatsApp"))))
        var firstRead = true
        val racingDao = object : PlannerDao by dao {
            override suspend fun getAllTasks(): List<PlannerEntity> {
                val observed = dao.getAllTasks()
                if (firstRead) {
                    firstRead = false
                    // Same timestamp, different plan: timestamp-only CAS would claim stale work.
                    dao.updateTaskIfActive(observed.first(), observed.first().copy(
                        status = PlannerStatus.READY,
                        stepsJson = PlannerEntity.serializeSteps(listOf(step(ToolRegistry.OPEN_APP, "Telegram"))),
                        currentStepIndex = 0,
                        checkpoint = observed.first().checkpoint,
                        errorSummary = observed.first().errorSummary,
                        retryCount = 0,
                        updatedAt = observed.first().updatedAt,
                        priority = observed.first().priority,
                        queuedAt = observed.first().queuedAt,
                        stageChainState = observed.first().stageChainState
                    ))
                }
                return observed
            }
        }
        val executedTargets = mutableListOf<String>()
        val coordinator = PlannerQueueCoordinator(
            plannerDao = racingDao,
            queueExecutionMutex = Mutex(),
            validateTerminalSuccess = null
        ) { task, _, _, _, _, _ ->
            executedTargets += task.parseSteps().first().target
            PlanExecutionResult(task.taskId, PlannerStatus.SUCCEEDED, "ok", 1, 1)
        }

        coordinator.executeQueuedPlan(dao.getTask("queue-race")!!, context)

        assertEquals(listOf("Telegram"), executedTargets)
    }

    @Test
    fun snapshotClaimIsExactlyOnce() = runBlocking {
        val dao = database.plannerDao()
        dao.insertOrUpdateTask(row("claim-once"))
        val observed = dao.getTask("claim-once")!!
        assertEquals(
            1,
            dao.claimQueuedTaskIfUnchanged(
                taskId = observed.taskId,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedCurrentStepIndex = observed.currentStepIndex,
                expectedStageChainState = observed.stageChainState,
                checkpoint = "claim-1",
                updatedAt = 555L
            )
        )
        assertEquals(
            0,
            dao.claimQueuedTaskIfUnchanged(
                taskId = observed.taskId,
                expectedUpdatedAt = observed.updatedAt,
                expectedStepsJson = observed.stepsJson,
                expectedCurrentStepIndex = observed.currentStepIndex,
                expectedStageChainState = observed.stageChainState,
                checkpoint = "claim-2",
                updatedAt = 666L
            )
        )
    }

    @Test
    fun recoveryCannotResurrectAStageCheckpointClearedAfterItsSnapshot() = runBlocking {
        val dao = database.plannerDao()
        dao.insertOrUpdateTask(
            row(
                "recovery-race",
                status = PlannerStatus.RESULT_UNKNOWN,
                steps = listOf(
                    step(ToolRegistry.CLICK_TEXT, "Kirim", "Kirim pesan").copy(status = PlannerStatus.RESULT_UNKNOWN)
                )
            )
        )
        val observed = dao.getTask("recovery-race")!!
        val inspectionChain = ChainState(
            taskId = observed.taskId, goal = observed.userGoal, wantsContinue = false,
            stage = 1, repairsLeft = 0, checksLeft = StageFollowUp.MAX_CHECKS, notes = "",
            chainId = "recovery-chain"
        )
        dao.updateCheckpoint("recovery-race", PlannerStatus.CANCELLED, "dibatalkan", 222L)
        val changed = dao.persistExpiredInspectionIfUnchanged(
            expectedCurrentStepIndex = observed.currentStepIndex,
            taskId = observed.taskId,
            expectedStatus = observed.status,
            expectedUpdatedAt = observed.updatedAt,
            expectedStepsJson = observed.stepsJson,
            expectedStageChainState = observed.stageChainState,
            status = observed.status,
            stepsJson = observed.stepsJson,
            currentStepIndex = observed.currentStepIndex,
            checkpoint = observed.checkpoint,
            errorSummary = observed.errorSummary,
            updatedAt = observed.updatedAt,
            stageChainState = StageChainStore.toJson(inspectionChain).toString()
        )
        assertEquals(0, changed)
        val saved = dao.getTask("recovery-race")!!
        assertEquals(PlannerStatus.CANCELLED, saved.status)
        assertEquals("", saved.stageChainState)
        assertTrue(StageChainStore.all(context).none { it.taskId == "recovery-race" })
        val orchestrator = AsuChatOrchestrator(database, UserPrefs(context))
        orchestrator.resumePendingWork(context, NoopChatListener)
        assertEquals(PlannerStatus.CANCELLED, dao.getTask("recovery-race")!!.status)
        assertEquals("", dao.getTask("recovery-race")!!.stageChainState)
        assertTrue(StageChainStore.all(context).none { it.taskId == "recovery-race" })
    }
}
