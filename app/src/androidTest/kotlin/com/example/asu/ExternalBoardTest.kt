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
    private val second = "dev.asu.sandboxsecond"
    private val third = "dev.asu.sandboxthird"
    private lateinit var chat: AsuChatOrchestrator
    private suspend fun say(input: String): String {
        var reply = ""
        chat.handleMessage(input, ctx, object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) {}
            override fun onAiMessageAdded(text: String) { reply = text }
            override fun onAiMessageUpdated(text: String) { reply = text }
            override fun onProcessingStateChanged(isProcessing: Boolean) {}
            override fun onSpeechRequested(text: String) {}
        })
        return reply
    }
    private val stage = File(ctx.filesDir, "board-stage")
    private val ack = File(ctx.filesDir, "board-ack")
    private val progress = File(ctx.filesDir, "board-progress")
    private suspend fun barrier(key: String) {
        progress.writeText("waiting for host $key")
        check(withTimeoutOrNull(15000) {
            while (!ack.exists() || ack.readText().trim() != key) delay(80)
            true
        } == true) { "Host did not acknowledge $key" }
        progress.writeText("host confirmed $key")
    }
    private val ticket = File(ctx.filesDir, "board-ticket")
    private val executor = ActionExecutor()

    @Test fun exercise() = runBlocking {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        check(phase in listOf("external", "reopen", "loading"))
        val db = AppDatabase.create(ctx, "external-board.db")
        chat = AsuChatOrchestrator(db, prefs, executor)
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
            if (phase == "external") {
                check(ticket.readText().toInt() != Process.myPid())
                val mixed = say("Catat jeruk lalu set timer dua menit")
                check("jeruk" in mixed && "Belum disimpan" in mixed && "2 menit" in mixed)
                val before = android.os.SystemClock.elapsedRealtime()
                delay(1200)
                val remaining = say("Timer tadi tinggal berapa menit?")
                val elapsed = android.os.SystemClock.elapsedRealtime() - before
                check(elapsed >= 1000 && "1 menit" in remaining)
                check("dihentikan" in say("Hentikan timer Chat"))
                check("Tidak ada" in say("Cek sisa timer"))
                repeat(2) { check("belum pasti" in say("status peluncuran")) }
                check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI).isEmpty())
            }
            stage.writeText(if (phase == "loading") "enable-slow" else "enable")
            withTimeout(30000) { while (ASuAccessibilityService.instance?.isConnected() != true) delay(100) }

            launchRoutes(memory, phase == "loading")
            barrier("stopped")
            for (scenario in listOf("success", "none", "wrong", "delay", "cancel", "approval", "rotate", "disabled", "stop", "crash")) {
                stage.writeText(scenario)
                barrier(scenario)
                val goal = "Terbitkan artikel Kenari"
                val intent = requireNotNull(PublicationIntent.parse(goal))
                val screen = withTimeoutOrNull(25000) {
                    var digest = executor.observeScreen()
                    while (digest == null || digest.packageName != target ||
                        digest.lines.none { it.endsWith("Papan " + scenario) } || !intent.matches(digest)) {
                        progress.writeText("waiting $scenario target=${digest?.packageName == target} " +
                            "label=${digest?.lines?.any { it.endsWith("Papan $scenario") }} " +
                            "nodes=${digest?.elements?.size}")
                        delay(150)
                        digest = executor.observeScreen()
                    }
                    digest
                } ?: error(progress.readText())
                progress.writeText("observed $scenario")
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
    private suspend fun launchRoutes(memory: ActiveMemoryManager, loading: Boolean) {
        suspend fun request(input: String, pkg: String, action: String): ActionApprovalRequest {
            val answer = say(input)
            check("Aksi berhasil" !in answer)
            return requireNotNull(ActionApprovalManager.getPendingRequests().singleOrNull {
                it.packageName == pkg && it.action == action
            }) { "No pending request for $pkg $action, reply $answer" }
        }
        suspend fun verify(grant: ActionApprovalRequest, label: String) {
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            val reply = say("setuju " + grant.requestId)
            check(grant.status == ApprovalRequestStatus.CONSUMED && reply.startsWith("✅ Aksi selesai")) { reply }
            withTimeout(10000) {
                while (executor.observeScreen()?.let { screen ->
                    screen.packageName == grant.packageName && screen.lines.any { it.endsWith(label) } &&
                        (grant.action != ToolRegistry.OPEN_URI ||
                            GoalOutcomeGate.destinationVisible(screen, grant.packageName, grant.target))
                } != true) delay(120)
            }
            check(prefs.currentChatHistoryScope() == scope)
            check("Aksi selesai" !in say("setuju " + grant.requestId))
            check(memory.listDVerifiedExperiences(action = grant.action).single().targetPackage == grant.packageName)
            val advice = "Langkah apa yang terakhir berhasil?"
            check("terverifikasi melalui" in say(advice))
            check("dicabut" in say("cabut bukti peluncuran terakhir"))
            check(memory.listDVerifiedExperiences(action = grant.action).isEmpty())
            check("terverifikasi melalui" !in say(advice))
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
            if (loading) {
                ticket.writeText(Process.myPid().toString())
                val slow = request("Buka tautan https://second.invalid/slow lewat $second", second, ToolRegistry.OPEN_URI)
                val reply = say("setuju " + slow.requestId)
                check("Aksi selesai" !in reply)
                delay(20000)
                error("Host did not interrupt load")
            }
            val fallback = request("Buka aplikasi $missing, jika tidak tersedia gunakan $target", target, ToolRegistry.OPEN_APP)
            check(approvals.reject(fallback.requestId))
            verify(request("Tolong buka aplikasi $target", target, ToolRegistry.OPEN_APP), "Papan normal")
            check(view("kenari", second).status == ActionStatus.FAILED)
            check(view("kenari", missing).status == ActionStatus.FAILED)
            check(view("unsupported").status == ActionStatus.FAILED)
            check(view("private").status == ActionStatus.FAILED)
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            check(approvals.reject(pending(ToolRegistry.OPEN_URI).requestId))
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            val old = pending(ToolRegistry.OPEN_URI)
            check(prefs.rotateChatHistorySession())
            check(!approvals.approve(old.requestId))
            verify(request("Buka tautan https://board.invalid/kenari melalui $target",
                target, ToolRegistry.OPEN_URI), "Halaman Kenari")
            val sameUri = request("Buka https://board.invalid/kenari via $missing, jika tidak tersedia gunakan $second atau $target",
                target,ToolRegistry.OPEN_URI)
            check(sameUri.target == "https://board.invalid/kenari")
            check(approvals.reject(sameUri.requestId))
            // Exercise an actual approved substitution, including the exact
            // destination and D/E1, on top of the rejected grant above.
            val approvedFallback = request("Buka https://board.invalid/katalog via $missing, bila tidak tersedia pakai $second atau $target",
                target,ToolRegistry.OPEN_URI)
            check(approvedFallback.target == "https://board.invalid/katalog")
            verify(approvedFallback, "Halaman Katalog")
            verify(request("Bukakan https://second.invalid/merak via $second",
                second, ToolRegistry.OPEN_URI), "Halaman Merak")
            val itinerary = "Buka https://board.invalid/katalog via $target lalu " +
                "buka https://second.invalid/daftar lewat $second kemudian " +
                "buka https://third.invalid/arsip melalui $third"
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            val steps = listOf(target to "Halaman Katalog", second to "Halaman Daftar", third to "Arsip Kenari dan Merak")
            for ((index, item) in steps.withIndex()) {
                val (pkg, title) = item
                val grant = request(if (index == 0) itinerary else "lanjutkan tautan", pkg, ToolRegistry.OPEN_URI)
                check(grant.requestId in say("lanjutkan tautan"))
                val answer = say("setuju " + grant.requestId)
                check(grant.status == ApprovalRequestStatus.CONSUMED && answer.startsWith("✅ Aksi selesai")) { answer }
                check(prefs.currentChatHistoryScope() == scope)
                visible(pkg, title)
                check(GoalOutcomeGate.destinationVisible(requireNotNull(executor.observeScreen()), pkg, grant.target))
                check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI, targetPackage = pkg).single().targetPackage == pkg)
                progress.writeText("verified link ${index + 1}")
            }
            check("Tidak ada rangkaian" in say("lanjutkan tautan"))
            check("dicabut" in say("cabut bukti peluncuran terakhir"))
            check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI).isEmpty())
            val broken = itinerary.replace("https://second.invalid/daftar lewat $second", "https://third.invalid/ubah via $third")
            val first = request(broken, target, ToolRegistry.OPEN_URI)
            check(say("setuju " + first.requestId).startsWith("✅ Aksi selesai"))
            visible(target, "Halaman Katalog")
            check(memory.listDVerifiedExperiences(action=ToolRegistry.OPEN_URI,targetPackage=target).size == 1)
            val priorGeneration = com.example.asu.policy.AuthorizationGeneration.snapshot()
            val redirect = request("lanjutkan tautan", third, ToolRegistry.OPEN_URI)
            check("tidak dapat dipastikan" in say("setuju " + redirect.requestId))
            check("1 dari 3" in say("status rangkaian tautan"))
            check("Ganti tautan" in say("lanjutkan tautan") && approvals.getPendingRequests().isEmpty())
            val substitute = request("Ganti tautan berikutnya https://second.invalid/merak via $second", second, ToolRegistry.OPEN_URI)
            check(say("setuju " + substitute.requestId).startsWith("✅ Aksi selesai"))
            visible(second, "Halaman Merak")
            check("2 dari 3" in say("status rangkaian tautan"))
            // Approving the replacement advances authorization. Progress remains,
            // but a previous approval's memory must not be reusable in this generation.
            check(com.example.asu.policy.AuthorizationGeneration.snapshot() != priorGeneration)
            check(memory.listDVerifiedExperiences(action=ToolRegistry.OPEN_URI,targetPackage=target).isEmpty())
            check(memory.listDVerifiedExperiences(action=ToolRegistry.OPEN_URI).single().targetPackage == second)
            val remaining = request("lanjutkan tautan", third, ToolRegistry.OPEN_URI)
            check("dibatalkan" in say("batalkan rangkaian tautan"))
            check(remaining.status == ApprovalRequestStatus.REJECTED)
            check("dicabut" in say("cabut bukti peluncuran terakhir"))
            check(memory.clearMemoriesForScope(requireNotNull(prefs.currentChatHistoryScope())) != null)
            progress.writeText("verified replacement after changed destination, no prefix replay")
            val optional = itinerary.replace("Buka https://board.invalid/katalog via $target",
                "Buka https://unavailable.invalid/page via dev.fixture.absent, bila tidak tersedia gunakan https://board.invalid/katalog via $target")
            val alternative = request(optional, target, ToolRegistry.OPEN_URI)
            check(alternative.target == "https://board.invalid/katalog")
            check("dibatalkan" in say("batalkan rangkaian tautan"))
            check(alternative.status == ApprovalRequestStatus.REJECTED)
            val withFallback = itinerary.replace("via $target",
                "via dev.fixture.absent, bila tidak terpasang gunakan $target")
            val samePage = request(withFallback, target, ToolRegistry.OPEN_URI)
            check(samePage.target == "https://board.invalid/katalog")
            check("dibatalkan" in say("batalkan rangkaian tautan"))
            check(samePage.status == ApprovalRequestStatus.REJECTED)
            val cancelled = request(itinerary, target, ToolRegistry.OPEN_URI)
            check("dibatalkan" in say("batalkan rangkaian tautan"))
            check(cancelled.status == ApprovalRequestStatus.REJECTED)
            check("Aksi selesai" !in say("setuju " + cancelled.requestId))
            val changed = request("Buka https://third.invalid/ubah via $third lalu buka https://board.invalid/kenari via $target",
                third, ToolRegistry.OPEN_URI)
            check("tidak dapat dipastikan" in say("setuju " + changed.requestId))
            check("Tidak ada rangkaian" in say("lanjutkan tautan"))
            check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI).isEmpty())
            val interrupted = request("Buka https://second.invalid/crash via $second", second, ToolRegistry.OPEN_URI)
            val reply = say("setuju " + interrupted.requestId)
            check("tidak dapat dipastikan" in reply && "Aksi selesai" !in reply) { reply }
            check("belum pasti" in say("status peluncuran"))
            check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI).isEmpty())
            check(memory.clearMemoriesForScope(requireNotNull(prefs.currentChatHistoryScope())) != null)
            check(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_URI).isEmpty())
            check(view("kenari").status == ActionStatus.NEED_APPROVAL)
            check(approvals.reject(pending(ToolRegistry.OPEN_URI).requestId))
        } finally {
            instrumentation.runOnMainSync { source.finish() }
            instrumentation.waitForIdleSync()
        }
    }
}
