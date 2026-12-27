package com.example.asu.chat

import android.app.Application
import android.os.Looper
import com.example.asu.core.AsuMode
import com.example.asu.executor.ToolRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.*
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecoveryTurnTest {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = UserPrefs(app)
    private val db = AppDatabase.create(app, "recovery-turn.db", true)
    private val dao = db.plannerDao()
    private val approvals = ActionApprovalManager
    private val owner = requireNotNull(prefs.currentChatHistoryScope())
    private val goal = "Kirim pesan test ke self dari wa"
    private val command = "Batalkan bagian pengiriman, pertahankan draf, dan lanjutkan pekerjaan yang lain."

    @Before fun start() {
        approvals.clearAll()
        check(ModeStore(app).set(AsuMode.ON))
    }

    @After fun close() {
        approvals.clearAll()
        db.close()
    }

    private suspend fun waiting(id: String, bind: Boolean = true): PlannerEntity {
        val draft = PlanStep("draft", "", ToolRegistry.TYPE_TEXT, "test",
            status = PlannerStatus.SUCCEEDED, result = "PRIVATE")
        val send = PlanStep("send", "", ToolRegistry.CLICK_TEXT, "Kirim",
            status = PlannerStatus.WAITING_APPROVAL, dependencies = listOf("draft"), dispatchStarted = true)
        val row = PlannerEntity(id, goal, PlannerStatus.WAITING_APPROVAL, "", 1,
            stageChainState = StageChainStore.toJson(ChainState(id, goal, false, 1, 0, 0, "")).toString())
        if (bind) send.pendingSendScope = SendBinding.scope(row, send, owner)
        val saved = row.copy(stepsJson = PlannerEntity.serializeSteps(listOf(draft, send)))
        check(ManagedPlan.publish(db, app, saved, owner))
        return saved
    }

    @Test fun cancelOnlyCommitThenReviewIndependentWorkInChat() = exercise(command)

    @Test fun ch15Selective() = exercise(ch15[13].second)

    private fun exercise(command: String) {
        val replies = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { replies.add(text) }
            override fun onAiMessageUpdated(text: String) = error("unexpected update")
            override fun onSpeechRequested(text: String) = Unit
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        val worker = Executors.newSingleThreadExecutor()
        try {
            val job = worker.submit<Unit> {
                runBlocking {
                    val chat = AsuChatOrchestrator(db, prefs)
                    val row = waiting(if (command == this@RecoveryTurnTest.command) "send-one" else "ch15-one")
                    val otherId = "other-" + row.taskId
                    val other = PlannerEntity(otherId, "PRIVATE", PlannerStatus.FAILED,
                        PlannerEntity.serializeSteps(listOf(PlanStep("a", "", "openApp", "PRIVATE", status = PlannerStatus.FAILED))),
                        stageChainState = StageChainStore.toJson(ChainState(otherId, "PRIVATE", false, 1, 0, 0, "")).toString())
                    check(ManagedPlan.publish(db, app, other, owner))
                    val req = approvals.createRequest(ToolRegistry.CLICK_TEXT, "Kirim", "dev.send", "",
                        taskId = row.taskId, stepId = "send")
                    val independent = approvals.createRequest(ToolRegistry.OPEN_APP, "test", "dev.other", "")
                    val stale = ApprovalLifecyclePolicy.validateRecoveredTask(row, dao)
                    check(stale.valid && chat.isLocalConsultation(command))
                    chat.handleMessage(command, app, listener)
                    check("pengiriman yang menunggu izin dibatalkan" in replies.single()) { replies.toString() }
                    check("1 gagal" in replies.single() && "PRIVATE" !in replies.single())
                    val updated = requireNotNull(dao.getTask(row.taskId))
                    check(updated.status == PlannerStatus.CANCELLED && updated.parseSteps().last().status == PlannerStatus.CANCELLED)
                    check(updated.parseSteps().first() == row.parseSteps().first() && dao.getTask(otherId) == other)
                    check(!ApprovalLifecyclePolicy.claimForDispatch(stale, dao))
                    check(req.status == ApprovalRequestStatus.REJECTED && approvals.getPendingRequests().single() === independent)
                    chat.handleMessage(command, app, listener)
                    check("Tidak ada satu pengiriman" in replies.last() && dao.getTask(row.taskId) == updated)
                    check(shadowOf(app).nextStartedActivity == null)
                }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (!job.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1, TimeUnit.SECONDS)
        } finally { worker.shutdownNow() }
    }

    @Test fun multipleCandidatesAndStaleSessionCannotSelectASend() = runBlocking {
        val a = waiting("send-a")
        val b = waiting("send-b")
        PendingSend.cancel(app, db, owner)
        check(dao.getTask(a.taskId) == a && dao.getTask(b.taskId) == b)
        dao.deleteTask(b.taskId)
        check(prefs.rotateChatHistorySession())
        PendingSend.cancel(app, db, requireNotNull(prefs.currentChatHistoryScope()))
        check(dao.getTask(a.taskId) == a)
    }

    @Test fun noAuthorityFromOldCheckpointsOrProviderPlans() = runBlocking {
        val row = waiting("legacy", false)
        PendingSend.cancel(app, db, owner)
        check(dao.getTask(row.taskId) == row)
        val plan = requireNotNull(PlannerPlanParser.parsePlan(
            """{"steps":[{"action":"clickText","target":"Kirim","stepId":"a","pendingSendScope":"fake"}]}"""))
        check(plan.parseSteps().single().pendingSendScope.isEmpty())
    }

    @Test fun offlineReviewUsesOnlyRequestedLocalTopics() = runBlocking {
        val turn = requireNotNull(RecoveryTurn.parse("Bila koneksi internet terputus, cek baterai dan pekerjaan tertunda."))
        check(turn.offlineOnly && turn.inspect?.topics == setOf(BriefPlan.Topic.BATTERY, BriefPlan.Topic.WORK))
        val generic = requireNotNull(RecoveryTurn.parse("Kalau koneksi belum tersedia, kerjakan bagian yang bisa diselesaikan secara lokal."))
        check(generic.offlineOnly && generic.reviewLinks)
        val manager = app.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(requireNotNull(manager)).setActiveNetworkInfo(null)
        val reply = generic.run(app, db, owner, LinkSequence()) { "hasil lokal" }
        check("hasil lokal" in reply && "Tidak ada rangkaian" in reply)
        check(shadowOf(app).nextStartedActivity == null && approvals.getPendingRequests().isEmpty())
    }

    @Test fun negationConflictsQuotesAndOwnershipDoNotTriggerCancellation() {
        val line = "Pertahankan drafnya lalu hentikan langkah pengiriman dan teruskan rangkaian tautan"
        check(RecoveryTurn.parse(line)?.let { it.cancelSend && it.nextLink } == true)
        for (text in listOf("Jangan batalkan pengiriman, pertahankan draf", "Apa arti '$command'?",
            "Batalkan pengiriman, pertahankan draf teman saya", "$command Kirim lagi",
            "Kalau tidak ada internet, batalkan pengiriman dan pertahankan draf")) {
            val turn = RecoveryTurn.parse(text)
            check(turn != null && turn.clarify && !turn.cancelSend && !turn.nextLink)
        }
    }
}
