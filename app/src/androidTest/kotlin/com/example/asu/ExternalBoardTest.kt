package com.example.asu

import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.*
import com.example.asu.policy.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File

/** The host drives only setup and crash timing. All effects use the app's production executor. */
class ExternalBoardTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = UserPrefs(ctx)
    private val target = "dev.asu.sandboxboard"
    private val stage = File(ctx.filesDir, "board-stage")
    private val ticket = File(ctx.filesDir, "board-ticket")
    private val executor = ActionExecutor()

    @Test fun exercise() = runBlocking {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        check(phase in listOf("external", "reopen"))
        val db = AppDatabase.create(ctx, "external-board.db")
        val dao = db.plannerDao()
        val memory = ActiveMemoryManager.fromDatabase(db, { prefs.activeMemoryEnabled }, { prefs.currentChatHistoryScope() })
        val planner = MultiStepPlanner(dao, memory, executor)
        try {
            if (phase == "reopen") {
                val (pid, id) = ticket.readLines()
                check(pid.toInt() != Process.myPid())
                val before = requireNotNull(dao.getTask(id))
                check(before.status == PlannerStatus.RUNNING && before.parseSteps().single().dispatchStarted == true)
                planner.recoverInterruptedTasks()
                val recovered = requireNotNull(dao.getTask(id))
                check(recovered.status == PlannerStatus.RESULT_UNKNOWN && recovered.parseSteps().single().dispatchStarted == true)
                check(planner.recoverInterruptedTasks().isEmpty())
                check(!TaskUiActions.resumable(recovered))
                check(memory.listDVerifiedExperiences(action = ToolRegistry.CLICK_TEXT).isEmpty())
                check(ActionApprovalManager.getPendingRequests().isEmpty())
                return@runBlocking
            }
            check(ModeStore(ctx).set(AsuMode.ON))
            requireNotNull(prefs.currentChatHistoryScope())
            check(memory.setMemoryEnabled(true))
            check(ASuAccessibilityService.instance == null && executor.observeScreen() == null)
            val absent = executor.executeActionAfterScreenGuard(ToolRegistry.CLICK_TEXT, "Terbitkan", ctx)
            check(!absent.isSuccess)
            stage.writeText("enable")
            withTimeout(30000) { while (ASuAccessibilityService.instance?.isConnected() != true) delay(100) }

            launchRoutes(memory)
            for (scenario in listOf("success", "none", "wrong", "delay", "cancel", "approval", "rotate", "disabled", "stop", "crash")) {
                stage.writeText(scenario)
                val goal = "Terbitkan artikel Kenari"
                val intent = requireNotNull(PublicationIntent.parse(goal))
                val screen = withTimeout(25000) {
                    var digest = executor.observeScreen()
                    while (digest == null || digest.packageName != target ||
                        digest.lines.none { it.endsWith("Papan " + scenario) } || !intent.matches(digest)) {
                        delay(150)
                        digest = executor.observeScreen()
                    }
                    digest
                }
                val scope = requireNotNull(prefs.currentChatHistoryScope())
                val plan = requireNotNull(intent.plan(ctx, planner, screen))
                val chain = ChainState(plan.taskId, goal, false, 1, 0, 0, "")
                val row = plan.copy(stageChainState = StageChainStore.toJson(chain).toString())
                check(ManagedPlan.publish(db, ctx, row, scope))
                val step = row.parseSteps().single()
                val approvals = ActionApprovalManager
                val request = approvals.createRequest(step.action, step.target, target, "Kontrol emulator",
                    GoalCoveragePolicy.approvalDetailsFor(goal, step), row.taskId, step.stepId)
                if (scenario == "approval") {
                    check(prefs.rotateChatHistorySession())
                    check(!approvals.approve(request.requestId))
                    continue
                }
                check(approvals.approve(request.requestId))
                if (scenario == "cancel") {
                    TaskUiActions.cancelPlannerTask(ctx, dao, row)
                    check(!planner.executePlan(row, ctx).goalVerified)
                    check(dao.getTask(row.taskId)?.status == PlannerStatus.CANCELLED)
                    approvals.clearAll()
                    continue
                }
                if (scenario == "stop") {
                    ExecutionControl.change(ctx, ExecutionControl.State.ACTIVE, ExecutionControl.State.STOPPED)
                    check(planner.executePlan(row, ctx).status == PlannerStatus.BLOCKED)
                    ExecutionControl.change(ctx, ExecutionControl.State.STOPPED, ExecutionControl.State.ACTIVE)
                    check(!ExecutionControl.allowedTask(ctx, row.taskId))
                    check(ModeStore(ctx).set(AsuMode.ON))
                    continue
                }
                if (scenario == "disabled") check(memory.setMemoryEnabled(false))
                if (scenario == "crash") {
                    check(memory.setMemoryEnabled(true))
                    ticket.writeText(Process.myPid().toString() + "\n" + row.taskId)
                }
                val rotate = if (scenario == "rotate") launch(Dispatchers.IO) {
                    withTimeout(15000) {
                        while (ASuAccessibilityService.instance?.rootInActiveWindow
                                ?.findAccessibilityNodeInfosByText("Memproses artikel").isNullOrEmpty()) delay(30)
                        check(prefs.rotateChatHistorySession())
                    }
                } else null
                val result = planner.executePlan(row, ctx)
                rotate?.join()
                check(scenario != "crash") { "Expected host termination during pending effect" }
                val saved = requireNotNull(dao.getTask(row.taskId))
                val success = scenario in setOf("success", "delay", "disabled")
                check(request.status == ApprovalRequestStatus.CONSUMED) { "approval $scenario " + request.status + " " + saved.checkpoint }
                check(result.goalVerified == success) { "result $scenario " + saved.checkpoint + " " + saved.parseSteps().single().result }
                if (!success) check(saved.status != PlannerStatus.SUCCEEDED)
                if (success) {
                    check(planner.updateStepFromAsyncResult(row.taskId, 0, result.lastStepResult!!, step.stepId, context = ctx) == null)
                    check(planner.resumeTask(row.taskId, ctx).goalVerified)
                }
                val trusted = success && scenario != "disabled"
                check(memory.listDVerifiedExperiences(action = step.action).size == if (trusted) 1 else 0) { "memory $scenario" }
                if (trusted) {
                    val query = "Apa hasil tindakan Terbitkan tadi?"
                    check(memory.retrieveRelevantContext(query, 4).contains("Terbitkan"))
                    AttestationAuthority.revoke(ctx, row.taskId, "emulator")
                    check(!memory.retrieveRelevantContext(query, 4).contains("Terbitkan"))
                }
            }
        } finally { db.close() }
    }

    /** Real Android resolver, approval, dispatcher and live observation. The host
     * checks the other APK's append-only receipt for exact order and duplicates. */
    private suspend fun launchRoutes(memory: ActiveMemoryManager) {
        suspend fun verify(grant: ActionApprovalRequest, label: String, dispatch: () -> com.example.asu.core.ActionResult) {
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            val id = java.util.UUID.randomUUID().toString()
            val step = GoalOutcomeGate.SINGLE_ACTION_STEP_ID
            val generation = AuthorizationGeneration.snapshot()
            val goal = "Buka " + grant.target
            val consent = requireNotNull(memory.captureMemoryConsentGeneration())
            val attempt = requireNotNull(AttestationAuthority.beginAttempt(ctx, AttemptRequest(id, id, step,
                grant.action, grant.target, target, grant.requestId, generation,
                scope.profileId, scope.sessionId, scope.generation)))
            check(memory.registerDExperienceConsentSnapshot(attempt.attemptId, consent))
            val result = dispatch()
            check(grant.status == ApprovalRequestStatus.CONSUMED && result.packageName == target) { result.toString() }
            val screen = withTimeout(10000) {
                var seen = executor.observeScreen()
                while (seen == null || seen.packageName != target || seen.lines.none { it.endsWith(label) } ||
                    (grant.action == ToolRegistry.OPEN_URI && !GoalOutcomeGate.destinationVisible(seen, target, grant.target))) {
                    delay(120)
                    seen = executor.observeScreen()
                }
                seen
            }
            check(prefs.currentChatHistoryScope() == scope)
            val verdict = GoalOutcomeGate.assessSingleAction(goal, grant.action, grant.target, grant.details, result, screen)
            check(verdict.goalVerified) { verdict.toString() }
            val proof = requireNotNull(GoalOutcomeGate.verifiedSingleActionProof(goal, grant.action, grant.target,
                target, attempt.attemptId, id, verdict))
            val issued = requireNotNull(AttestationAuthority.issue(ctx, attempt, proof, goal))
            check(AttestationAuthority.issue(ctx, attempt, proof, goal) == null)
            check(memory.persistDVerifiedExperience(ctx, com.example.asu.core.DVerifiedExperienceRequest(
                issued.handle, id, id, step, grant.action, grant.target, target, grant.requestId, generation,
                scope.profileId, scope.sessionId, scope.generation)))
            check(memory.listDVerifiedExperiences(action = grant.action).single().targetPackage == target)
            check(LocalAdvice.Experience(false).recommend(memory).contains("terverifikasi melalui"))
            AttestationAuthority.revoke(ctx, id, "fixture")
            check(memory.listDVerifiedExperiences(action = grant.action).isEmpty())
        }

        suspend fun visible(pkg: String, label: String) = withTimeout(10000) {
            while (executor.observeScreen()?.let { screen ->
                    screen.packageName == pkg && screen.lines.any { it.endsWith(label) }
                } != true) delay(120)
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = instrumentation.startActivitySync(android.content.Intent(ctx, BoardFixture::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            visible(ctx.packageName, "Draf artikel Kenari")
            val approvals = ActionApprovalManager
            val missing = "dev.asu.missingboard"
            fun open(pkg: String) = executor.executeAction(ToolRegistry.OPEN_APP, pkg, ctx)
            fun view(path: String, pkg: String = target) = executor.executeAction(
                ToolRegistry.OPEN_URI, "https://board.invalid/$path", ctx, "preferredApp=$pkg")
            fun pending(action: String) = approvals.getPendingRequests().single {
                it.packageName == target && it.action == action
            }
            check(open("KendaraanNila").status == ActionStatus.FAILED)
            check(open(target).status == ActionStatus.NEED_APPROVAL)
            val grant = pending(ToolRegistry.OPEN_APP)
            check(approvals.approve(grant.requestId))
            verify(grant, "Papan normal") { open(target) }
            check(view("kenari", missing).status == ActionStatus.FAILED)
            check(view("unsupported").status == ActionStatus.FAILED)
            check(view("private").status == ActionStatus.FAILED)
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            check(approvals.reject(pending(ToolRegistry.OPEN_URI).requestId))
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            val old = pending(ToolRegistry.OPEN_URI)
            check(prefs.rotateChatHistorySession())
            check(!approvals.approve(old.requestId))
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            val fresh = pending(ToolRegistry.OPEN_URI)
            check(approvals.approve(fresh.requestId))
            verify(fresh, "Halaman Kenari") { view("kenari") }
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            check(approvals.reject(pending(ToolRegistry.OPEN_URI).requestId))
        } finally {
            instrumentation.runOnMainSync { source.finish() }
        }
    }
}
