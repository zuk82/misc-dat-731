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
}
