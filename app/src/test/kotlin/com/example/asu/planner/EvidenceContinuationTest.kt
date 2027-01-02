package com.example.asu.planner

import android.app.Application
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class EvidenceContinuationTest {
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

    @Test fun independentIdentityAndTerminalValidation() = runBlocking {
        val b = proof()
        val changes = mapOf("chain" to b.copy(chainId = "A"), "negative" to b.copy(sourceStage = -1),
            "same" to b.copy(sourceStage = 3), "future" to b.copy(sourceStage = 4),
            "recipient" to b.copy(recipientHash = "wrong"), "body" to b.copy(payloadHash = "wrong"),
            "app" to b.copy(appIdentity = "com.other"), "attachment" to b.copy(attachmentHash = "wrong"),
            "missing" to null, "valid" to b)
        for ((id, source) in changes) {
            val state = stage(id).copy(evidenceBinding = source)
            val expected = id == "valid"
            dao.insertOrUpdateTask(row(state).ownedFixture(ctx))
            val reloaded = dao.getTask(id)!!
            val ledger = MandateEvidence.ledger(reloaded, ctx)
            val result = MultiStepPlanner(dao).resumeTask(id, ctx)
            println("WO003 " + JSONObject().put("case", "evidence-$id").put("before", reloaded.status)
                .put("after", dao.getTask(id)!!.status).put("verified", result.goalVerified)
                .put("draft", ledger.draftProven).put("recipient", ledger.recipientSelected)
                .put("outcomes", ledger.provenOutcomes.toString()))
            assertEquals(id, expected, ledger.draftProven)
            assertEquals(id, expected, ledger.recipientSelected)
            assertEquals(id, expected, ledger.provenOutcomes.isNotEmpty())
            assertEquals(id, expected, result.goalVerified)
        }
    }

    @Test fun missingOuterAndChangedCurrentInputs() {
        val s = stage("final")
        val r = row(s)
        for (field in listOf("goal", "taskId", "stage", "chainId", "application")) {
            val outer = JSONObject(r.stageChainState).apply { remove(field) }
            val ledger = MandateEvidence.ledger(r.copy(stageChainState = outer.toString()), ctx)
            assertFalse(field, ledger.draftProven || ledger.recipientSelected || ledger.provenOutcomes.isNotEmpty())
        }
        for (changed in listOf(row(s.copy(goal = "Kirim pesan baru ke @budi")),
            row(s.copy(goal = "Kirim pesan halo ke @sari")),
            row(s, listOf(opened.copy(target = "com.example.other"))),
            row(s, listOf(read.copy(details = "content://photos/98"))))) {
            assertNull(MandateEvidence.ledger(changed, ctx).source)
        }
        val draftOnly = MandateEvidence.ledger(row(s.copy(recipientSelected = false, provenOutcomes = emptySet())), ctx)
        assertTrue(draftOnly.draftProven)
        assertFalse(draftOnly.recipientSelected)
        assertTrue(draftOnly.provenOutcomes.isEmpty())
        val recipientOnly = MandateEvidence.ledger(row(s.copy(draftProven = false, provenOutcomes = emptySet())), ctx)
        assertTrue(recipientOnly.recipientSelected)
        assertFalse(recipientOnly.draftProven)
        assertTrue(recipientOnly.provenOutcomes.isEmpty())
    }

    @Test fun roomHandoffAndBothCrashWindows() = runBlocking {
        val repository = StageChainCheckpointRepository(dao)
        val old = stage("two").copy(stage = 2, wantsContinue = true)
        val next = stage("three")
        val prior = row(old).copy(status = "RESULT_UNKNOWN")
        dao.insertOrUpdateTask(prior.ownedFixture(ctx))
        StageChainStore.save(ctx, old.copy(savedAt = old.savedAt + 100000))
        assertTrue(dao.advanceStage(prior, row(next).ownedFixture(ctx)))
        assertFalse(dao.advanceStage(prior, row(stage("duplicate"))))
        assertNull(dao.getTask("duplicate"))
        StageChainStore.clearAllForTest()
        assertEquals("three", repository.latest(ctx).single().taskId)
        assertTrue(MultiStepPlanner(dao).resumeTask("three", ctx).goalVerified)
        repository.clear(ctx, "B")
        StageChainStore.save(ctx, next)
        StageChainStore.clearAllForTest()
        val replay = repository.latest(ctx)
        println("WO003 " + JSONObject().put("case", "clear-crash").put("returned", replay.size))
        assertTrue(replay.isEmpty())
        assertTrue(MultiStepPlanner(dao).resumeTask("three", ctx).goalVerified)
    }

    private fun node(id: String, text: String, edit: Boolean = false) = UiElementSnapshot(
        id, app, if (edit) "EDIT_TEXT" else "TEXT", "View", text = text, resourceId = "$app:id/$id",
        left = 10, top = 10, right = 50, bottom = 50, editable = edit)
    private val title = node("conversation_title", "@budi")
    private val draft = node("message_input", "halo", true)
    private fun screen(vararg nodes: UiElementSnapshot) = ScreenDigest(app,
        listOf("[$app] @budi", "[$app] halo", "[$app] Kirim"), nodes.toList())

    @Test fun conflictingAccessibilityAddressStopsSend() {
        val other = node("thread_title", "").copy(contentDescription = "@sari")
        assertFalse(MessageContinuation.matches(app, "@budi", "halo", screen(title, other, draft)))
    }

    @Test fun conflictingAddressOnSameHeaderStopsSend() {
        val mixed = title.copy(contentDescription = "@sari")
        assertFalse(MessageContinuation.matches(app, "@budi", "halo", screen(mixed, draft)))
    }

    @Test fun clippedDraftMustNotProveFullPayload() {
        val expected = "a".repeat(160)
        for (text in listOf("a".repeat(159), expected, "a".repeat(158) + "😀")) {
            assertTrue(MessageContinuation.matches(app, "@budi", text, captured(text)))
        }
        assertFalse(MessageContinuation.matches(app, "@budi", expected, captured(expected + "X")))
        assertFalse(MessageContinuation.matches(app, "@budi", expected, captured(expected + "😀")))
        val changed = captured("token=abcdefgh12345")
        assertFalse(changed.elements.last().contentComplete)
        assertFalse(MessageContinuation.matches(app, "@budi", changed.elements.last().text, changed))
    }

    private fun captured(raw: String): ScreenDigest {
        val token = ScreenObservationStore.requestObservation()
        val editor = ScreenObservationStore.boundContent(draft.copy(text = raw))
        ScreenObservationStore.publish(app, listOf("[$app] Kirim"), rawElements = listOf(title, editor))
        val snapshot = requireNotNull(ScreenObservationStore.latestAfter(token))
        return ScreenDigest(snapshot.packageName, snapshot.lines, snapshot.elements)
    }

    @Test fun currentConversationThroughPlanner() = runBlocking {
        val cases = mapOf("absent" to null, "wrong-app" to screen(title, draft).copy(packageName = "com.other"),
            "changed" to screen(title.copy(text = "@sari"), draft), "duplicate" to screen(title, title.copy(id = "other"), draft),
            "missing" to screen(title), "altered" to screen(title, draft.copy(text = "halo!")),
            "different-thread" to screen(title, node("thread_title", "@sari"), draft),
            "description" to screen(title, node("thread_title", "").copy(contentDescription = "@sari"), draft),
            "mixed" to screen(title.copy(contentDescription = "@sari"), draft),
            "incomplete" to screen(title, draft.copy(contentComplete = false)),
            "history-not-editor" to screen(title, draft.copy(editable = false)), "valid" to screen(title, draft))
        assertFalse(MessageContinuation.matches(app, "Budi", "halo", screen(title.copy(text = "Budi"), draft)))
        for ((id, current) in cases) {
            val r = row(stage(id).copy(provenOutcomes = emptySet()), listOf(send)).copy(status = "READY")
            dao.insertOrUpdateTask(r.ownedFixture(ctx))
            var hits = 0
            var details = ""
            val engine = ActionExecutor().apply { screenObserverOverride = { current } }
            val planner = MultiStepPlanner(dao, actionExecutor = engine).apply {
                observationWaitOverride = { _, _ -> }
                actionDispatchOverride = { a, t, _, d, _, _, _, _ ->
                    hits++
                    details = d
                    ActionResult(ActionStatus.RESULT_UNKNOWN, "fake", action = a, target = t)
                }
            }
            val result = planner.resumeTask(id, ctx)
            val saved = dao.getTask(id)!!
            println("WO003 " + JSONObject().put("case", "screen-$id").put("dispatch", hits)
                .put("before", r.status).put("after", saved.status).put("verified", result.goalVerified)
                .put("step", saved.parseSteps().single().status).put("details", details))
            assertEquals(id, if (id == "valid") 1 else 0, hits)
            assertEquals(id, "RESULT_UNKNOWN", saved.status)
            assertFalse(result.goalVerified)
            if (id == "valid") {
                assertTrue(details.contains("@budi") && details.contains(app))
                planner.resumeTask(id, ctx)
                assertEquals(1, hits)
            } else {
                assertEquals("RESULT_UNKNOWN", saved.parseSteps().single().status)
                assertEquals(false, saved.parseSteps().single().dispatchStarted)
            }
        }
    }

    @Test fun afterApprovalRechecksScreenAndConsumesClaimOnce() = runBlocking {
        val valid = screen(title, draft)
        for ((id, current) in mapOf(
            "other" to valid.copy(packageName = "com.other"),
            "mixed" to screen(title.copy(contentDescription = "@sari"), draft),
            "two" to screen(title, node("thread_title", "").copy(contentDescription = "@sari"), draft),
            "changed" to screen(title, draft.copy(text = "beda")),
            "uncertain" to screen(title, draft.copy(contentComplete = false)),
            "ok" to valid
        )) {
            val r = row(stage(id).copy(provenOutcomes = emptySet()), listOf(send))
                .copy(status = PlannerStatus.WAITING_APPROVAL)
            dao.insertOrUpdateTask(r.ownedFixture(ctx))
            val request = ActionApprovalRequest(action = send.action, target = send.target, packageName = app,
                taskId = id, stepId = send.stepId, reason = "test",
                details = GoalCoveragePolicy.approvalDetailsFor(goal, send, app),
                status = ApprovalRequestStatus.APPROVED)
            val approval = ApprovalLifecyclePolicy.validate(request, dao, ApprovalRequestStatus.APPROVED)
            assertTrue(approval.reason, approval.valid)
            assertTrue(ApprovalLifecyclePolicy.claimForDispatch(approval, dao))
            assertFalse(ApprovalLifecyclePolicy.claimForDispatch(approval, dao))
            var hits = 0
            val engine = ActionExecutor().apply { screenObserverOverride = { current } }
            val planner = MultiStepPlanner(dao, actionExecutor = engine).apply {
                observationWaitOverride = { _, _ -> }
                actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
                    hits++
                    ActionResult(ActionStatus.RESULT_UNKNOWN, "fake", action = a, target = t)
                }
            }
            assertFalse(planner.resumeTask(id, ctx).goalVerified)
            if (id == "ok") planner.resumeTask(id, ctx)
            assertEquals(id, if (id == "ok") 1 else 0, hits)
        }
    }

    @Test fun approvalsAndConstraints() {
        val request = "Kirim pesan halo ke Budi dari WA"
        val tap = send.copy(action = ToolRegistry.TAP_AT, target = "30,30", description = "Ketuk", details = "")
        val button = node("button", "Kirim").copy(clickable = true)
        assertTrue(MessageContinuation.required(request, tap, screen(button)))
        assertFalse(MessageContinuation.required(request, tap, screen(button.copy(text = "Cari"))))
        for (action in listOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT)) {
            val target = if (action == ToolRegistry.TAP_AT) "100,200" else "Kirim"
            val single = GoalCoveragePolicy.approvalDetailsFor(request, action, target, "")
            val plan = GoalCoveragePolicy.approvalDetailsFor(request, send.copy(action = action, target = target))
            assertEquals(single, plan)
            assertTrue(single.contains("WhatsApp") && single.contains("Budi") && single.contains("Kirim"))
        }
        for (input in listOf("Cari Budi tanpa mengirim pesan", "Cari Sari tanpa membalas pesan")) {
            val intent = RequestIntentClassifier.classify(input)
            assertEquals(RequestedAction.SEARCH, intent.requestedAction)
            assertFalse(RequestedEffect.SEND in intent.permittedEffects)
            assertTrue(RequestedEffect.SEND in intent.negativeEffects)
        }
    }
}
