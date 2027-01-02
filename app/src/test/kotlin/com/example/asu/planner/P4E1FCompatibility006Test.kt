package com.example.asu.planner

import android.app.Application
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.*
import kotlinx.coroutines.*
import com.example.asu.policy.ActionApprovalManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class P4E1FCompatibility006Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val dbName = "ledger-" + System.nanoTime() + ".db"
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val app = "com.example.chat"
    private val goal = "Kirim pesan halo ke @budi"
    private val opened = PlanStep("open", "Buka", ToolRegistry.OPEN_APP, app, status = "SUCCEEDED")
    private val read = PlanStep("read", "Cek", ToolRegistry.OBSERVE_SCREEN, "", status = "SUCCEEDED")
    private val send = PlanStep("commit", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
    private fun proof() = MandateEvidence.binding(goal, "B", 1, listOf(opened), ctx)!!
    private fun stage(id: String) = ChainState(id, goal, false, 3, 1, 1, "", chainId = "B",
        provenOutcomes = setOf("MESSAGE_SEND"), draftProven = true, recipientSelected = true,
        evidenceBinding = proof(), application = app)
    private fun row(state: ChainState, steps: List<PlanStep> = listOf(read)) =
        PlannerEntity(state.taskId, state.goal, "SUCCEEDED", PlannerEntity.serializeSteps(steps),
            stageChainState = StageChainStore.toJson(state).toString())

    @Before fun start() {
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db = AppDatabase.create(ctx, dbName, allowMainThreadQueries = true)
        check(ModeStore(ctx).set(AsuMode.ON))
    }
    @After fun stop() {
        ScreenObservationStore.clearForTest()
        db.close()
        ctx.deleteDatabase(dbName)
        StageChainStore.clearAllForTest()
    }

    private fun node(id: String, text: String, edit: Boolean = false) = UiElementSnapshot(
        id, app, if (edit) "EDIT_TEXT" else "TEXT", "View", text = text, resourceId = "$app:id/$id",
        left = 10, top = 10, right = 50, bottom = 50, editable = edit)
    private val title = node("conversation_title", "@budi")
    private val draft = node("message_input", "halo", true)
    private fun screen(vararg nodes: UiElementSnapshot) = ScreenDigest(app,
        listOf("[$app] @budi", "[$app] halo", "[$app] Kirim"), nodes.toList())


    private val hits = AtomicInteger()
    private fun open(status: String = "READY", step: String = "PLANNED") =
        PlannerEntity("open", "Buka WhatsApp", status, PlannerEntity.serializeSteps(listOf(
            PlanStep("one", "Buka", ToolRegistry.OPEN_APP, "WhatsApp", status = step)
        )), updatedAt = 42L)

    private fun engine(onCall: () -> Unit = {}) = MultiStepPlanner(dao).apply {
        observationWaitOverride = { _, _ -> }
        actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
            hits.incrementAndGet()
            onCall()
            ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
        }
    }

    private suspend fun noReplay(status: String) {
        for (step in listOf("PLANNED", status)) {
            val task = open(status, step)
            dao.insertOrUpdateTask(task)
            val result = engine().resumeTask(task.taskId, ctx)
            assertEquals(status, result.status)
            assertFalse(result.goalVerified)
            assertEquals(task, dao.getTask(task.taskId))
            assertEquals(0, hits.get())
        }
    }

    private suspend fun compete(queued: Boolean) = coroutineScope {
        val task = open()
        dao.insertOrUpdateTask(task)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val owner = engine {
            entered.countDown()
            check(release.await(20, TimeUnit.SECONDS))
        }
        val job = async(Dispatchers.IO) {
            if (queued) owner.executeQueuedPlan(task, ctx)
            else owner.resumeTask(task.taskId, ctx)
        }
        try {
            assertTrue(entered.await(15, TimeUnit.SECONDS))
            val other = withTimeout(10000) { engine().resumeTask(task.taskId, ctx) }
            assertFalse(other.goalVerified)
            assertEquals("RUNNING", dao.getTask(task.taskId)!!.status)
        } finally {
            release.countDown()
        }
        job.await()
        assertEquals(1, hits.get())
    }

    private suspend fun trySend(snapshot: ScreenDigest?, count: Int) {
        val task = row(stage("send").copy(provenOutcomes = emptySet()), listOf(send)).copy(status = "READY").ownedFixture(ctx)
        dao.insertOrUpdateTask(task)
        val planner = MultiStepPlanner(dao, actionExecutor = ActionExecutor().apply {
            screenObserverOverride = { snapshot }
        }).apply {
            observationWaitOverride = { _, _ -> }
            actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
                hits.incrementAndGet()
                ActionResult(ActionStatus.RESULT_UNKNOWN, "fake", action = a, target = t)
            }
        }
        assertFalse(planner.resumeTask(task.taskId, ctx).goalVerified)
        assertEquals(count, hits.get())
        if (count == 0) assertEquals(false, dao.getTask(task.taskId)!!.parseSteps().single().dispatchStarted)
    }

    private suspend fun verifyOrigin(binding: EvidenceBinding?, allowed: Boolean) {
        val task = row(stage("source").copy(evidenceBinding = binding)).copy(createdAt = 1L).ownedFixture(ctx)
        dao.insertOrUpdateTask(task)
        val ledger = MandateEvidence.ledger(dao.getTask(task.taskId)!!, ctx)
        assertEquals(allowed, ledger.draftProven)
        assertEquals(allowed, ledger.recipientSelected)
        assertEquals(allowed, ledger.provenOutcomes.isNotEmpty())
        assertEquals(allowed, engine().resumeTask(task.taskId, ctx).goalVerified)
        assertEquals(0, hits.get())
    }

    @Test fun runningTaskCannotBeStolenByDirectResume() = runBlocking {
        noReplay("RUNNING")
    }

    @Test fun waitingAsyncResultIsNotReplayedByResume() = runBlocking {
        noReplay("WAITING_RESULT")
    }

    @Test fun twoConcurrentResumesDispatchExactlyOnce() = runBlocking {
        compete(false)
    }

    @Test fun cancellationRacingOwnershipAcquisitionPreventsDispatch() = runBlocking {
        val task = open()
        dao.insertOrUpdateTask(task)
        var stop: StopResult? = null
        val result = engine().resumeTask(task.taskId, ctx, onExecutionEvent = {
            if (it.status == "RUNNING" && stop == null) {
                stop = runBlocking { dao.cancelObserved(dao.getTask(task.taskId)!!) }
            }
        })
        assertEquals(StopResult.CANCELLED, stop)
        assertFalse(result.goalVerified)
        assertEquals("CANCELLED", dao.getTask(task.taskId)!!.status)
        assertEquals(0, hits.get())
    }

    @Test fun alreadyClaimedApprovalExecutionRunsOwnedTask() = runBlocking {
        ActionApprovalManager.clearAll()
        try {
            val task = open("WAITING_APPROVAL", "WAITING_APPROVAL")
            dao.insertOrUpdateTask(task)
            val step = task.parseSteps().single()
            val details = GoalCoveragePolicy.approvalDetailsFor(task.userGoal, step)
            val req = ActionApprovalManager.createRequest(step.action, step.target, "com.whatsapp",
                "test", details, task.taskId, step.stepId)
            check(ActionApprovalManager.approve(req.requestId))
            val valid = ApprovalLifecyclePolicy.validate(req, dao, ApprovalRequestStatus.APPROVED)
            assertTrue(ApprovalLifecyclePolicy.claimForDispatch(valid, dao))
            assertFalse(ApprovalLifecyclePolicy.claimForDispatch(valid, dao))
            val planner = engine().apply {
                actionDispatchOverride = { a, t, _, d, id, sid, _, _ ->
                    check(ActionApprovalManager.consumeApproval(a, t, "com.whatsapp", d, id, sid))
                    hits.incrementAndGet()
                    ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
                }
            }
            assertTrue(planner.resumeTask(task.taskId, ctx).goalVerified)
            assertEquals(1, hits.get())
        } finally {
            ActionApprovalManager.clearAll()
        }
    }

    @Test fun currentContextGateBlocksWrongRecipientWithoutDispatching() = runBlocking {
        trySend(screen(title.copy(text = "@sari"), draft), 0)
    }

    @Test fun currentContextGateBlocksAmbiguousContactWithoutInventingIdentity() = runBlocking {
        assertFalse(MessageContinuation.matches(app, "self", "halo", screen(title.copy(text = "self"), draft)))
        trySend(screen(title, title.copy(id = "second"), draft), 0)
    }

    @Test fun preparationBeforeSendIsNotBlockedByCurrentContextGate() = runBlocking {
        val body = PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "halo")
        val steps = listOf(opened, PlanStep("contact", "Pilih", ToolRegistry.CLICK_TEXT,
            "@budi", status = "SUCCEEDED"), body, send)
        // No screen blocks all UI. A visible empty editor permits typing but proves no final draft.
        for (visible in listOf(false, true)) {
            val task = PlannerEntity("prepare-$visible", goal, "READY", PlannerEntity.serializeSteps(steps),
                currentStepIndex = 2)
            dao.insertOrUpdateTask(task)
            val actions = mutableListOf<String>()
            val planner = MultiStepPlanner(dao, actionExecutor = ActionExecutor().apply {
                screenObserverOverride = { if (visible) screen(title, draft.copy(text = "")) else null }
            }).apply {
                observationWaitOverride = { _, _ -> }
                actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
                    actions.add(a)
                    ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
                }
            }
            assertFalse(planner.resumeTask(task.taskId, ctx).goalVerified)
            assertEquals(if (visible) listOf(ToolRegistry.TYPE_TEXT) else emptyList(), actions)
            assertTrue(dao.getTask(task.taskId)!!.parseSteps().last().dispatchStarted != true)
        }
    }

    @Test fun validCurrentContextAllowsConsequentialContinuation() = runBlocking {
        // A verified address replaces the legacy synthetic contact ID.
        trySend(screen(title, draft), 1)
    }

    @Test fun simpleOpenTaskIsNotGatedByMessageContext() = runBlocking {
        val task = open()
        dao.insertOrUpdateTask(task)
        engine().resumeTask(task.taskId, ctx)
        assertEquals(1, hits.get())
    }

    @Test fun evidenceFromAnotherChainIsNotTrusted() = runBlocking {
        verifyOrigin(proof().copy(chainId = "A"), false)
    }

    @Test fun evidenceFromEarlierStageOfSameChainIsTrusted() = runBlocking {
        verifyOrigin(proof(), true)
    }

    @Test fun missingOrFutureEvidenceOriginFailsClosed() = runBlocking {
        verifyOrigin(null, false)
        for (origin in listOf(-1, 0, 3, 4)) verifyOrigin(proof().copy(sourceStage = origin), false)
    }

    @Test fun changedRecipientPayloadOrApplicationInvalidatesEvidence() = runBlocking {
        val prior = stage("changed")
        val changes = listOf(row(prior.copy(goal = "Kirim pesan halo ke @sari")),
            row(prior.copy(goal = "Kirim pesan lain ke @budi")),
            row(prior, listOf(opened.copy(target = "com.other.chat"))))
        for (changed in changes) {
            dao.insertOrUpdateTask(changed)
            val ledger = MandateEvidence.ledger(dao.getTask(changed.taskId)!!, ctx)
            assertFalse(ledger.draftProven || ledger.recipientSelected || ledger.provenOutcomes.isNotEmpty())
        }
    }

    @Test fun ordinaryAndReadOnlyGoalsDoNotGainAnOutcomeGate() = runBlocking {
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Buka WhatsApp").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Cari lagu bunga").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Putar lagu bunga di musik").isEmpty())
        assertTrue(GoalCoveragePolicy.requiredOutcomes("Apa cuaca hari ini?").isEmpty())
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND),
            GoalCoveragePolicy.requiredOutcomes("Kirim pesan test ke self dari wa")
        )
        assertEquals(
            setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
            GoalCoveragePolicy.requiredOutcomes("Ambil foto")
        )
        assertTrue(
            GoalCoveragePolicy.isSingleActionSufficient(
                "Buka WhatsApp", ToolRegistry.OPEN_APP, "com.whatsapp"
            )
        )
    }

    @Test fun queueOwnershipPreventsManualResumeFromDispatching() = runBlocking {
        compete(true)
    }

    @Test fun cancellationApplyLosesToTerminalResult() = runBlocking {
        val stale = open()
        val done = stale.copy(status = "SUCCEEDED", checkpoint = "verified")
        dao.insertOrUpdateTask(done)
        assertEquals(StopResult.UNCHANGED, dao.cancelObserved(stale))
        assertEquals(done, dao.getTask(done.taskId))
    }

    @Test fun cancellationBeforeDispatchIsTerminalWithoutUncertainty() = runBlocking {
        val task = open()
        dao.insertOrUpdateTask(task)
        assertEquals(StopResult.CANCELLED, dao.cancelObserved(task))
        val saved = dao.getTask(task.taskId)!!
        assertEquals("CANCELLED", saved.status)
        assertEquals("PLANNED", saved.parseSteps().single().status)
        engine().resumeTask(task.taskId, ctx)
        assertEquals(0, hits.get())
    }

    @Test fun cancellationAfterDispatchPreservesUncertainOutcome() = runBlocking {
        // Retain the pending operation until the result arrives, never replay it.
        val task = open("WAITING_RESULT", "WAITING_RESULT")
        dao.insertOrUpdateTask(task)
        assertEquals(StopResult.PENDING, dao.cancelObserved(task))
        assertTrue(dao.getTask(task.taskId)!!.parseSteps().single().stopAfterResult)
        val planner = engine()
        assertFalse(planner.resumeTask(task.taskId, ctx).goalVerified)
        val result = ActionResult(ActionStatus.SUCCEEDED, "callback", action = ToolRegistry.OPEN_APP, target = "WhatsApp")
        val saved = planner.updateStepFromAsyncResult(task.taskId, 0, result, expectedStepId = "one")!!
        assertEquals("CANCELLED", saved.status)
        assertEquals("SUCCEEDED", saved.parseSteps().single().status)
        assertNull(planner.updateStepFromAsyncResult(task.taskId, 0, result, expectedStepId = "one"))
        assertEquals(0, hits.get())
    }

    @Test fun cancellationCannotOverwriteATerminalResult() = runBlocking {
        for (status in listOf("SUCCEEDED", "FAILED", "CANCELLED", "RESULT_UNKNOWN")) {
            val task = open(status)
            dao.insertOrUpdateTask(task)
            assertEquals(StopResult.UNCHANGED, dao.cancelObserved(task))
            assertEquals(task, dao.getTask(task.taskId))
        }
    }

    @Test fun fullSnapshotCasRejectsSameTimestampDifferentPlan() = runBlocking {
        val stale = open()
        val fresh = stale.copy(stepsJson = PlannerEntity.serializeSteps(listOf(opened)))
        dao.insertOrUpdateTask(fresh)
        assertEquals(0, dao.updateTaskIfActive(stale, stale.copy(status = "RUNNING")))
        assertEquals(fresh, dao.getTask(stale.taskId))
    }
}
