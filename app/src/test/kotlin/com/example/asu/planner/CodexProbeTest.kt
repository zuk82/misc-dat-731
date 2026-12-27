package com.example.asu.planner

import android.app.Application
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.AsuMode
import com.example.asu.observe.ScreenDigest
import com.example.asu.policy.ActionApprovalManager
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class CodexProbeTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val name = "probe-" + System.nanoTime() + ".db"
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val calls = AtomicInteger()
    private val events = mutableListOf<String>()
    private fun report(id: String, vararg values: Pair<String, Any?>) {
        val o = JSONObject().put("case", id)
        values.forEach { (k,v) -> o.put(k, v ?: JSONObject.NULL) }
        println("WO003 " + o)
    }
    private fun row(id: String, status: String = "READY", step: String = "PLANNED") =
        PlannerEntity(id,"Tambah catatan",status,PlannerEntity.serializeSteps(listOf(
            PlanStep("append","Tambah catatan",ToolRegistry.APPEND_FILE,"~/workspace/sample.txt","catatan",status=step)
        )), updatedAt=123L)
    private fun planner(block: (Int)->Unit = {}): MultiStepPlanner {
        val executor = ActionExecutor().apply {
            screenObserverOverride = { ScreenDigest("com.whatsapp", listOf("[com.whatsapp] Sari","[com.whatsapp] Kirim")) }
        }
        return MultiStepPlanner(dao,actionExecutor=executor).apply {
            termuxProbeOverride = { _,_,_,_ -> null }
            observationWaitOverride = { _,_ -> }
            actionDispatchOverride = { a,t,_,_,_,_,_,_ ->
                block(calls.incrementAndGet())
                ActionResult(ActionStatus.RESULT_UNKNOWN,"fake",action=a,target=t)
            }
        }
    }
    @Before fun start() {
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        db = AppDatabase.create(ctx,name,allowMainThreadQueries=true)
        check(ModeStore(ctx).set(AsuMode.ON))
        StageChainStore.clearAllForTest()
        ActionApprovalManager.clearAll()
    }
    @After fun stop() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
        ActionApprovalManager.clearAll()
    }
    private fun race(queued: Boolean) = runBlocking {
        val id = if(queued) "queue-vs-resume" else "manual-vs-auto"
        val r = row(id)
        dao.insertOrUpdateTask(r)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val p = planner { entered.countDown(); check(release.await(20,TimeUnit.SECONDS)) }
        val event: (PlannerExecutionEvent)->Unit = { synchronized(events) { events.add(it.status) } }
        val job = async(Dispatchers.Default) {
            if (queued) p.executeQueuedPlan(r,ctx,onExecutionEvent=event)
            else p.resumeTask(id,ctx,onExecutionEvent=event)
        }
        check(entered.await(15,TimeUnit.SECONDS))
        val during = dao.getTask(id)!!
        val rival = try { withTimeout(10000) { planner().resumeTask(id,ctx,onExecutionEvent=event) } }
                    finally { release.countDown() }
        val first = job.await()
        report(id,"before" to r.status,"during" to during.status,"duringStep" to during.parseSteps().single().status,
            "after" to dao.getTask(id)!!.status,"dispatch" to calls.get(),"ownerStatus" to first.status,
            "rivalStatus" to rival.status,"verified" to (first.goalVerified || rival.goalVerified),
            "successEvents" to events.count { it=="SUCCEEDED" },"mode" to ModeStore(ctx).get().name)
        check(calls.get() == 1 && !first.goalVerified && !rival.goalVerified)
        check(events.none { it == "SUCCEEDED" })
    }
    @Test fun queueAgainstResume() = race(true)
    @Test fun twoDirectResumes() = race(false)

    @Test fun unfinishedSteps() = runBlocking {
        for (s in listOf("WAITING_RESULT","RUNNING","RESULT_UNKNOWN")) {
            val r = row(s,s,s)
            dao.insertOrUpdateTask(r)
            val before = calls.get()
            val res = planner().resumeTask(s,ctx)
            report("resume-"+s,"before" to s,"after" to dao.getTask(s)!!.status,
                "dispatch" to calls.get()-before,"verified" to res.goalVerified)
            check(calls.get() == before && !res.goalVerified)
        }
        val r = row("missing","WAITING_RESULT")
        dao.insertOrUpdateTask(r)
        val recovered = planner().recoverInterruptedTasks()
        report("missing-step","before" to r.status,"after" to dao.getTask(r.taskId)!!.status,
            "reported" to recovered.count { it.taskId==r.taskId })
        check(recovered.count { it.taskId == r.taskId } == 1)
        check(dao.getTask(r.taskId)!!.status == "RESULT_UNKNOWN")
        val retry = planner().resumeTask(r.taskId, ctx)
        check(calls.get() == 0 && !retry.goalVerified)
    }

    @Test fun evidenceOnResume() = runBlocking {
        val goal = "Kirim pesan halo ke Budi dari wa"
        val steps = listOf(PlanStep("s","Periksa",ToolRegistry.OBSERVE_SCREEN,"",status="SUCCEEDED"))
        for (origin in listOf("A","B")) {
            val chain = ChainState("final"+origin,goal,false,2,0,0,"",chainId="B",
                provenOutcomes=setOf("MESSAGE_SEND"),draftProven=true,recipientSelected=true,
                evidenceBinding=MandateEvidence.binding(goal,origin,1,steps,ctx))
            val r = PlannerEntity(chain.taskId,goal,"SUCCEEDED",PlannerEntity.serializeSteps(steps),
                stageChainState=StageChainStore.toJson(chain).toString()).ownedFixture(ctx)
            dao.insertOrUpdateTask(r)
            val result = planner().resumeTask(r.taskId,ctx)
            report("outer-B-inner-"+origin,"before" to r.status,"after" to dao.getTask(r.taskId)!!.status,
                "dispatch" to calls.get(),"verified" to result.goalVerified,
                "required" to GoalCoveragePolicy.requiredOutcomes(goal).toString())
            check(result.goalVerified == (origin == "B"))
        }
    }
    @Test fun changedConversation() = runBlocking {
        val goal = "Kirim pesan halo ke Budi dari wa"
        val steps = listOf(PlanStep("recipient","Pilih",ToolRegistry.CLICK_TEXT,"Budi",status="SUCCEEDED"),
            PlanStep("draft","Draf",ToolRegistry.TYPE_TEXT,"halo",status="SUCCEEDED"),
            PlanStep("send","Kirim pesan",ToolRegistry.CLICK_TEXT,"Kirim"))
        val r = PlannerEntity("changed",goal,"READY",PlannerEntity.serializeSteps(steps),currentStepIndex=2)
        dao.insertOrUpdateTask(r)
        val res=planner().resumeTask(r.taskId,ctx)
        report("changed-conversation","dispatch" to calls.get(),"before" to r.status,
            "after" to dao.getTask(r.taskId)!!.status,"verified" to res.goalVerified,"message" to res.message)
        check(calls.get() == 0 && !res.goalVerified)
    }

    @Test fun approvals() {
        fun request() = ActionApprovalManager.createRequest("clickText","Simpan","com.example.app","test",taskId="a",stepId="s")
        val one=request()
        val two=request()
        val approved=listOf(one,two).count { ActionApprovalManager.approve(it.requestId) }
        val consumed=(1..2).count { ActionApprovalManager.consumeApproval("clickText","Simpan","com.example.app",taskId="a",stepId="s") }
        report("approvals","distinct" to (one.requestId!=two.requestId),"approved" to approved,"consumed" to consumed)
        check(one.requestId == two.requestId && approved == 1 && consumed == 1)
    }

    @Test fun providerFreeHandling() = runBlocking {
        val adapter = LocalCapabilityAdapter()
        for (q in listOf("Buka WhatsApp", "Bukain WA dong", "Buka kamera tanpa mengambil foto",
            "Jam berapa sekarang?", "Putarkan lagu Bunga di Musicolet", "Cari Budi tanpa mengirim pesan")) {
            val available = adapter.canHandle(q)
            val result = adapter.execute(q, ctx)
            val action = result.actionJson?.let { JSONObject(it) }
            report("local", "input" to q, "available" to available, "handled" to result.handled,
                "action" to action?.optString("action"), "target" to action?.optString("target"),
                "answer" to result.responseText.isNotBlank(), "provider" to result.providerName)
            check(available == result.handled)
            if (q.startsWith("Buka")) check(available && action != null)
            if (q.startsWith("Jam")) check(available && result.responseText.isNotBlank() && action == null)
        }
    }

    @Test fun capability() {
        listOf("Buka WhatsApp","Bukain WA dong","Cari Budi tanpa mengirim pesan",
            "Jangan kirim dulu, tunjukkan drafnya","Jangan kirim tetapi cari Budi",
            "Jangan lupa kirim pesan ke Budi","Tampilkan daftar file tanpa mengubahnya",
            "Buka kamera tanpa mengambil foto","Putarkan lagu Bunga di Musicolet",
            "Bagaimana cara mengirim pesan?","Apakah pesan sudah terkirim?",
            "Kirim pesan \"jangan hapus file\" ke Budi dari WA","Jam berapa sekarang?").forEach { q ->
            val i=RequestIntentClassifier.classify(q)
            val local=LocalIntentClassifier.classify(q)
            val msg=SemanticMessageParser.parse(q)
            report("intent","input" to q,"type" to i.type.name,"action" to i.requestedAction.name,
                "app" to i.targetApplication,"effects" to i.permittedEffects.toString(),"negative" to i.negativeEffects.toString(),
                "local" to local?.type?.name,"target" to local?.argument,"recipient" to msg.recipient,
                "payload" to msg.payload,"outcomes" to GoalCoveragePolicy.requiredOutcomes(q).toString())
        }
    }
}
