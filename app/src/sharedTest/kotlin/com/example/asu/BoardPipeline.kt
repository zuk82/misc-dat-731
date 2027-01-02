package com.example.asu

import android.content.Context
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.memory.*
import com.example.asu.monitor.*
import com.example.asu.observe.ScreenDigest
import com.example.asu.planner.*
import com.example.asu.policy.AttestationAuthority
import com.example.asu.prefs.UserPrefs
import com.example.asu.verifier.VerifyTextResult
import kotlinx.coroutines.*
import org.json.*

/** Isolated planner adapter. Only the test board can receive the single permitted click. */
internal suspend fun boardPipeline(context: Context, scenario: String, read: () -> List<String>, click: (String) -> Boolean) {
    val prefs = UserPrefs(context)
    val scope = requireNotNull(prefs.currentChatHistoryScope())
    val store = ModeStore(context)
    val mode = store.get()
    val file = "board-" + java.util.UUID.randomUUID() + ".db"
    val db = AppDatabase.create(context, file, true)
    try {
        check(store.set(AsuMode.ON))
        ScreenObservationStore.clearForTest()
        val memory = ActiveMemoryManager.fromDatabase(db, { scenario != "disabled" }, { prefs.currentChatHistoryScope() })
        if (scenario != "disabled") check(memory.setMemoryEnabled(true))
        val pkg = context.packageName
        fun lines() = read().map { "[$pkg] $it" }
        val executor = ActionExecutor()
        executor.screenObserverOverride = {
            if (scenario == "missing") null else ScreenDigest(pkg, lines())
        }
        executor.verifyTextOverride = { expected, _, _, _ ->
            if (expected in read()) VerifyTextResult.FOUND else VerifyTextResult.NOT_FOUND
        }
        val planner = MultiStepPlanner(db.plannerDao(), memory, executor)
        val request = "Terbitkan artikel Kenari"
        check(GoalCoveragePolicy.RequiredOutcome.COMMIT in GoalCoveragePolicy.requiredOutcomes(request))
        val step = PlanStep("publish", request, ToolRegistry.CLICK_TEXT, "Terbitkan", verifyText = "Artikel Kenari terbit")
        val plan = requireNotNull(planner.parsePlan(JSONObject().put("type", "plan").put("goal", request)
            .put("steps", JSONArray().put(step.toJson())).toString(), request, context))
        val chain = ChainState(plan.taskId, request, false, 1, 0, 0, "")
        val row = plan.copy(stageChainState = StageChainStore.toJson(chain).toString())
        check(ManagedPlan.publish(db, context, row, scope))
        var count = 0
        planner.actionDispatchOverride = { action, target, _, _, task, id, _, _ ->
            check(action == step.action && task == row.taskId && id == step.stepId && target == step.target)
            if (scenario == "denied") ActionResult(ActionStatus.REJECTED, "Izin ditolak", action, target)
            else {
                check(++count == 1 && click(target))
                if (scenario == "rotate") check(prefs.rotateChatHistorySession())
                ActionResult(ActionStatus.SUCCEEDED, "Klik dikirim", action, target, packageName = pkg)
            }
        }
        planner.observationWaitOverride = { _, _ ->
            if (scenario == "delay") delay(300)
            ScreenObservationStore.publish(pkg, lines())
        }
        if (scenario == "cancel") TaskUiActions.cancelPlannerTask(context, db.plannerDao(), row)
        val result = planner.executePlan(row, context, onStepProgress = { _, _, _ ->
            if (scenario == "pause" || scenario == "stop") {
                ExecutionControl.change(context, ExecutionControl.State.ACTIVE,
                    if (scenario == "pause") ExecutionControl.State.PAUSED else ExecutionControl.State.STOPPED)
            }
        })
        val saved = requireNotNull(db.plannerDao().getTask(row.taskId))
        val success = scenario in setOf("success", "delay", "disabled", "delete")
        check(result.goalVerified == success) { "$scenario $result " + saved.parseSteps().last().result }
        check(count == if (scenario in setOf("cancel", "missing", "denied", "pause", "stop")) 0 else 1)
        if (scenario in setOf("pause", "stop")) {
            check(saved.status == PlannerStatus.PLANNED)
            check(!ExecutionControl.allowedTask(context, saved.taskId))
            ExecutionControl.change(context, ExecutionControl.state(context), ExecutionControl.State.ACTIVE)
            check(ExecutionControl.allowedTask(context, saved.taskId) == (scenario == "pause"))
        }
        if (success) {
            check(saved.status == PlannerStatus.SUCCEEDED)
            check(saved.parseSteps().last().dAttestationAttemptId.isNotBlank())
            check(planner.updateStepFromAsyncResult(row.taskId, 0, ActionResult(ActionStatus.SUCCEEDED,
                "late duplicate", step.action, step.target), step.stepId, context = context) == null)
            check(db.plannerDao().getTask(row.taskId) == saved)
            planner.resumeTask(row.taskId, context)
            check(count == 1)
        }
        val trusted = success && scenario != "disabled"
        check(memory.listDVerifiedExperiences(action = step.action).size == if (trusted) 1 else 0) { "projection $scenario" }
        val advice = LocalAdvice.parse("Langkah apa yang terakhir berhasil?") as LocalAdvice.Experience
        check(advice.recommend(memory).contains("Android Accessibility") == trusted)
        if (trusted) {
            check(memory.retrieveRelevantContext("Terbitkan", 4).contains("Terbitkan"))
            if (scenario == "delete") memory.clearMemories()
            else AttestationAuthority.revoke(context, row.taskId, "fixture")
            check(memory.listDVerifiedExperiences(action = step.action).isEmpty())
            check(advice.recommend(memory).startsWith("Belum ada"))
            check(!memory.retrieveRelevantContext("Terbitkan", 4).contains("Terbitkan"))
        }
        println("BOARD $scenario status=" + saved.status + " dispatch=" + count + " trusted=" + trusted)
    } finally {
        db.close()
        context.deleteDatabase(file)
        store.set(mode)
        ScreenObservationStore.clearForTest()
    }
}
